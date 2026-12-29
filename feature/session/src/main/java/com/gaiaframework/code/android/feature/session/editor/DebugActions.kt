package com.gaiaframework.code.android.feature.session.editor

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.DebugAction
import com.gaiaframework.code.DebugRequest
import com.gaiaframework.code.DebugRuntime
import com.gaiaframework.code.android.core.domain.WorkspaceRepository
import com.gaiaframework.code.android.core.model.DebugLaunch
import com.gaiaframework.code.android.core.model.FileBrowser
import com.gaiaframework.code.android.core.model.Shell
import com.gaiaframework.code.android.core.model.Source
import com.gaiaframework.code.android.feature.session.SessionStore
import kotlinx.coroutines.CancellationException

class DebugActions internal constructor(
    private val store: SessionStore,
) {
    private val ui get() = store.ui

    /** Recheck visibility and sequence on the main thread just before consuming a command slot. */
    fun refreshBrowser(lease: Shell) {
        if (lease == ui.refreshableBrowser) send(lease, DebugRequest(DebugAction.CAPTURE))
    }

    /** Bind every action to the exact lease and sequence shown by the controls. Never replay a lost step. */
    fun send(
        lease: Shell,
        request: DebugRequest,
    ) {
        val service = store.api ?: return
        val task = ui.selected ?: return
        if (!ui.canDebug || ui.busy || lease != ui.shell || !request.allowed(lease.debug, lease.adapters)) return
        val gesture = request.action == DebugAction.CLICK || request.action == DebugAction.BROWSER_INPUT
        if (ui.browserNeedsCapture && gesture) return
        store.once {
            try {
                val result = service.debug(task, lease, request)
                if (store.api !== service) return@once
                applyResult(service, task.id, request, result)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (store.api !== service || (error as? CodeFailure)?.denied == true) throw error
                recover(service, task, lease, request, gesture, error)
            }
        }
    }

    private suspend fun applyResult(
        service: WorkspaceRepository,
        taskId: String,
        request: DebugRequest,
        result: Shell,
    ) {
        val freshFrame = request.action == DebugAction.CAPTURE && !result.debug?.screenshot.isNullOrBlank()
        val reset = freshFrame || request.action == DebugAction.START || request.action == DebugAction.STOP
        store.ui = ui.copy(shell = result, unconfirmedBrowserLease = ui.unconfirmedBrowserLease.takeUnless { reset })
        if (request.action == DebugAction.START && result.debug?.state != "error") {
            rememberLaunch(service, taskId, request)
        }
    }

    private suspend fun rememberLaunch(
        service: WorkspaceRepository,
        taskId: String,
        request: DebugRequest,
    ) {
        // Saving a conditional line without its private expression would change its behavior.
        val launch =
            DebugLaunch(
                requireNotNull(request.runtime).id,
                requireNotNull(request.path),
                request.mode,
                request.lines.filterNot(request.conditions::containsKey),
                request.breakpointPath,
            )
        store.launches[taskId] = launch
        try {
            store.vault?.rememberLaunch(taskId, launch)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (store.api === service) store.ui = ui.copy(error = "Launch preferences saved for this session only.")
        }
    }

    private suspend fun recover(
        service: WorkspaceRepository,
        task: CodeSession,
        lease: Shell,
        request: DebugRequest,
        gesture: Boolean,
        error: Exception,
    ) {
        try {
            val reconciled = service.shell(task, "read", lease)
            if (store.api !== service) return
            store.ui = ui.copy(shell = reconciled)
            if (needsFreshFrame(reconciled, request, gesture)) return
            if (launchConfirmed(reconciled, lease, request)) return
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (readError: Exception) {
            if (store.api === service) store.ui = ui.copy(shell = null, reconnect = true)
            throw readError
        }
        if (request.action != DebugAction.START || (error as? CodeFailure)?.status != 503) throw error
        store.ui =
            ui.copy(
                error = "The debugger is unavailable on this host. Check the runtime image and host capacity before retrying.",
            )
    }

    // A lease read does not refresh the image. Never replay a tap, key or scroll after a missing acknowledgment.
    private fun needsFreshFrame(
        reconciled: Shell,
        request: DebugRequest,
        gesture: Boolean,
    ): Boolean {
        val current = reconciled.debug
        if ((!gesture && request.action != DebugAction.CAPTURE) || current?.runtime != "browser" || !current.active) return false
        val message =
            if (gesture) {
                "The page may have received your input. Refresh the view to check what happened."
            } else {
                "The browser is still open. Refresh the view to get a current image."
            }
        store.ui = ui.copy(unconfirmedBrowserLease = reconciled.id, error = message)
        return true
    }

    // The host consumes a sequence even if startup fails. Require the new process to be visible.
    private fun launchConfirmed(
        reconciled: Shell,
        lease: Shell,
        request: DebugRequest,
    ): Boolean {
        val current = reconciled.debug
        return request.action == DebugAction.START &&
            reconciled.sequence > lease.sequence &&
            current?.active == true &&
            current.runtime == request.runtime?.id &&
            current.path == request.path
    }

    suspend fun savedLaunch(): DebugLaunch? {
        val task = ui.selected ?: return null
        val generation = store.generation
        return try {
            val launch = store.launches[task.id] ?: store.vault?.savedLaunch(task.id)
            launch?.takeIf { store.generation == generation && ui.selected?.id == task.id }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    /** Keep debugger browsing separate from the editor's search, history and pending draft. */
    suspend fun files(
        lease: Shell,
        browser: FileBrowser,
    ): FileBrowser? {
        val service = store.api ?: return null
        val task = ui.selected ?: return null

        fun current() =
            store.api === service &&
                ui.canDebug &&
                ui.verified &&
                ui.selected?.version == task.version &&
                ui.selected?.id == task.id &&
                ui.shell?.id == lease.id &&
                lease.revision == ui.selected?.review?.revision

        if (!current()) return null
        return try {
            val page = browser.legacy?.window(browser) ?: service.tree(task, browser)
            browser.received(page).takeIf { current() }
        } catch (error: CodeFailure) {
            if (current() && error.status in setOf(401, 403)) store.handle(error)
            null
        } catch (_: java.io.IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    suspend fun source(path: String): Source? {
        val service = store.api ?: return null
        val task = ui.selected ?: return null
        val lease = ui.shell ?: return null
        if (!ui.canShell || !ui.verified || !DebugRuntime.safePath(path) || lease.revision != task.review?.revision) return null
        return try {
            service.source(task, path).takeIf {
                store.api === service &&
                    ui.shell?.id == lease.id &&
                    ui.selected?.version == task.version &&
                    ui.verified &&
                    ui.selected?.review?.revision == lease.revision
            }
        } catch (e: CodeFailure) {
            if (e.status == 401 || e.status == 403) store.handle(e)
            null
        } catch (_: java.io.IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
