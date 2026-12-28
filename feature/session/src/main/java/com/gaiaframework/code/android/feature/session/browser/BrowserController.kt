package com.gaiaframework.code.android.feature.session.browser

import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.browser.BrowserActivity
import com.gaiaframework.code.browser.BrowserCatalog
import com.gaiaframework.code.browser.BrowserCommand
import com.gaiaframework.code.browser.BrowserSession
import com.gaiaframework.code.browser.BrowserTarget
import com.gaiaframework.code.browser.CodeBrowser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class BrowserState(
    val catalog: BrowserCatalog? = null,
    val busy: Boolean = false,
    val paused: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
) {
    val page get() = catalog?.session
    val target get() = catalog?.targets?.firstOrNull { it.id == page?.targetId }
    val ready get() = !busy && !paused && error == null
    val canManage get() = !busy && error == null
}

/** A new frame alone should not dismiss the keyboard. A change of input destination must. */
data class BrowserInputTarget(
    val id: String,
    val version: Long,
    val owner: String,
    val tab: String?,
    val address: String,
    val viewport: BrowserViewport,
    val sharedTabs: List<String>,
)

val BrowserSession.inputTarget: BrowserInputTarget
    get() =
        BrowserInputTarget(
            id,
            version,
            controller,
            activeTab?.id,
            address,
            viewport,
            if (kind == "chrome") tabs.map { it.id } else emptyList(),
        )

/** Owned by the resumed Browser tab. Frames and addresses are never written to saved state. */
class BrowserController internal constructor(
    private val store: SessionStore,
) {
    private val value = MutableStateFlow(BrowserState())
    val state = value.asStateFlow()
    private val card = MutableStateFlow<BrowserActivity?>(null)
    val activity = card.asStateFlow()
    private var owner: CoroutineScope? = null
    private var request: Job? = null

    internal fun updateCard(activity: BrowserActivity?) {
        card.value = activity
    }

    internal fun hide() {
        owner = null
        request?.cancel()
        request = null
        value.value = BrowserState()
    }

    suspend fun watch(taskId: String) =
        coroutineScope {
            hide()
            owner = this
            try {
                refresh()
                while (owner === this && store.ui.selected?.id == taskId) {
                    delay(1500)
                    val current = value.value
                    if (!current.paused && request?.isActive != true && current.page != null && current.error == null) {
                        execute()
                    }
                }
            } finally {
                if (owner === this) hide()
            }
        }

    fun pause() {
        val current = value.value
        if (!current.ready || current.page == null) return
        request?.cancel()
        value.value = current.copy(paused = true)
    }

    fun refresh() {
        if (value.value.busy) return
        execute(force = true)
    }

    fun open(
        target: BrowserTarget,
        address: String?,
        viewport: BrowserViewport,
    ) {
        val current = value.value
        if (!current.ready || current.page != null || current.catalog?.targets?.contains(target) != true) return
        if (target.kind == "workspace" && store.ui.workspacePreviewBlocker != null) return
        execute(open = Open(target, address, viewport))
    }

    fun send(
        observed: BrowserSession,
        action: BrowserCommand,
    ) {
        val current = value.value
        val page = current.page ?: return
        if (!current.canManage || !page.allows(action.op)) return
        if (current.paused && action.op != "takeover" && action.op != "close") return
        // An agent navigating during takeover must not block the user from regaining control.
        val controlOnly = action.op == "takeover" || action.op == "close"
        if (page.id != observed.id || page.version != observed.version || !controlOnly && page.inputTarget != observed.inputTarget) {
            value.value = current.copy(notice = "The page changed. Check the current view before trying again.")
            return
        }
        execute(command = action)
    }

    private class Open(
        val target: BrowserTarget,
        val address: String?,
        val viewport: BrowserViewport,
    )

    private fun execute(
        force: Boolean = false,
        open: Open? = null,
        command: BrowserCommand? = null,
    ) {
        val scope = owner ?: return
        val service = store.api?.sessions?.browser ?: return
        val ui = store.ui
        val access = ui.access ?: return
        val task = ui.selected ?: return
        if (!ui.canBrowse || ui.panel != Panel.BROWSER) return
        val current = value.value
        val previous = request
        val mutating = open != null || command != null
        value.value = current.copy(busy = mutating || force, paused = false, notice = if (mutating || force) null else current.notice)
        // A workspace may need to stage a guest before Chromium's launch window starts.
        val timeout =
            when {
                open?.target?.kind == "workspace" -> 140_000L
                mutating -> 65_000L
                else -> 18_000L
            }
        request =
            scope.launch {
                // Gestures take precedence over background reads. Never overlap or retry a mutation.
                previous?.cancelAndJoin()
                try {
                    val result =
                        withTimeoutOrNull(timeout) {
                            withContext(Dispatchers.IO) {
                                val page = current.page
                                val catalog = current.catalog
                                when {
                                    open != null ->
                                        requireNotNull(
                                            catalog,
                                        ).copy(session = service.open(task, access, open.target, open.address, open.viewport))
                                    command != null ->
                                        requireNotNull(
                                            catalog,
                                        ).copy(session = service.send(task, access, requireNotNull(page), command))
                                    page == null -> service.list(task, access)
                                    else -> requireNotNull(catalog).copy(session = service.read(task, access, page))
                                }
                            }
                        } ?: throw CodeFailure(408)
                    ensureActive()
                    if (owner === scope) apply(result, value.value.notice, current.page)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    ensureActive()
                    if (owner !== scope) return@launch
                    recover(service, task, access, current, (failure as? CodeFailure)?.status, mutating)
                }
            }
    }

    private fun apply(
        catalog: BrowserCatalog,
        notice: String?,
        previous: BrowserSession?,
    ) {
        // A Chrome share is one-use. Never offer a cached desktop after Stop or a lost connection.
        val endedShare = previous?.takeIf { it.kind == "chrome" && catalog.session == null }
        value.value =
            if (endedShare == null) {
                BrowserState(catalog = catalog, notice = notice)
            } else {
                BrowserState(
                    catalog = catalog.copy(targets = catalog.targets.filterNot { it.id == endedShare.targetId }),
                    notice = notice ?: "Sharing ended. To reconnect, share the tabs in Chrome and refresh.",
                )
            }
        card.value =
            catalog.session?.let { page ->
                val title =
                    page.activeTab?.title?.takeIf { it.isNotBlank() } ?: page.events.lastOrNull()?.title
                        ?: if (page.kind == "computer") "Desktop open" else "Browser open"
                BrowserActivity(page.label, page.controller, title, page.events.size)
            }
    }

    private suspend fun recover(
        service: CodeBrowser,
        task: CodeSession,
        access: CodeCapabilities,
        current: BrowserState,
        status: Int?,
        mutating: Boolean,
    ) {
        if (status == 401) {
            store.handle(CodeFailure(status))
            return
        }
        val message =
            when (status) {
                403 -> "Browser access denied. Check the destination and server permissions."
                409 ->
                    if (current.page == null) {
                        "The task or browser changed. Check for an open session and refresh the task before trying again."
                    } else {
                        "Browser control changed. Review the current view before trying again."
                    }
                404, 410 ->
                    if (mutating) {
                        "Browser disconnected. Check the last action before reopening."
                    } else {
                        "Browser closed. Choose a destination to reopen."
                    }
                400, 422 -> "The browser rejected this action. Check the address or input."
                429 -> "Browser is busy. Wait a moment and refresh."
                else ->
                    if (mutating) {
                        "Action unconfirmed. Refresh before trying again."
                    } else {
                        "Couldn’t update the browser. Refresh to reconnect."
                    }
            }

        if (status in listOf(404, 410, 409) && current.catalog != null) {
            try {
                val result =
                    withTimeoutOrNull(18_000L) {
                        withContext(Dispatchers.IO) {
                            if (status == 409 && current.page != null) {
                                current.catalog.copy(session = service.read(task, access, requireNotNull(current.page)))
                            } else {
                                service.list(task, access)
                            }
                        }
                    }
                if (result != null) {
                    apply(result, message, current.page)
                    return
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (failure is CodeFailure) {
                    if (failure.status == 401) {
                        store.handle(failure)
                        return
                    }
                    if (failure.status in listOf(403, 404, 410)) {
                        card.value = null
                        value.value = BrowserState(error = "Browser access changed. Refresh to check available destinations.")
                        return
                    }
                }
            }
        }
        if (status == 403 || status == 404 || status == 410 || mutating && current.page == null) {
            card.value = null
            value.value = BrowserState(error = message)
        } else {
            value.value = current.copy(error = message, busy = false, paused = false, notice = null)
        }
    }
}
