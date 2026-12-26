package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.domain.GrantVault
import com.gaiaframework.code.android.core.domain.WorkspaceRepository
import com.gaiaframework.code.android.core.model.DebugLaunch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant

/** Main-thread owner of the authenticated workspace and its one mutation at a time. */
internal class SessionStore(
    val scope: CoroutineScope,
    now: () -> Instant = Instant::now,
) {
    private val value = MutableStateFlow(WorkbenchState())
    val state = value.asStateFlow()
    var ui: WorkbenchState
        get() = value.value
        set(v) {
            value.value = v
        }
    var api: WorkspaceRepository? = null
    private var operation: Job? = null
    var fileRead: Job? = null
    val lifetime = PairingLifetime(this, now)
    var vault: GrantVault? = null
    var pendingSelection: String? = null
    var generation = 0L
    val drafts = DraftRecovery(this)
    val launches = mutableMapOf<String, DebugLaunch>()

    fun clear(message: String? = null) {
        generation++
        drafts.cancel()
        launches.clear()
        pendingSelection = null
        vault?.forget()
        lifetime.cancel()
        operation?.cancel()
        fileRead?.cancel()
        api = null
        ui = WorkbenchState(error = message)
    }

    fun once(
        onFailure: (Exception) -> Unit = ::handle,
        block: suspend () -> Unit,
    ) {
        if (ui.busy) return
        val owner = generation
        ui = ui.copy(busy = true, error = null)
        operation =
            scope.launch {
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (owner == generation) onFailure(e)
                } finally {
                    if (owner == generation) ui = ui.copy(busy = false)
                }
            }
    }

    fun handle(e: Exception) {
        val status = (e as? CodeFailure)?.status
        if (status == 401) {
            clear(
                if (ui.access == null) {
                    "That code is invalid or expired. Request a new code."
                } else {
                    RECONNECT
                },
            )
            return
        }
        if (status == 403) {
            clear("Access was denied. Pair again with an authorized account.")
            return
        }
        ui =
            ui.copy(
                error =
                    when {
                        status == 409 -> "State changed or the checkout is busy. Refresh before trying again."
                        status == 404 -> "This item is no longer available. Refresh to see current data."
                        status == 429 -> "Too many requests. Try again in a moment."
                        status != null && status in 400..499 -> "Request declined. Review the current task and permissions."
                        ui.access == null -> "Check the server address and pairing code."
                        else -> "Couldn’t confirm the request. Refresh before repeating it."
                    },
            )
    }

    fun clearSelection() {
        fileRead?.cancel()
        ui =
            WorkbenchState(
                access = ui.access,
                pairingEnds = ui.pairingEnds,
                server = ui.server,
                sessions = ui.sessions,
                projects = ui.projects,
                busy = ui.busy,
                browser = ui.browser,
            )
    }

    suspend fun select(session: CodeSession?) {
        clearSelection()
        if (session != null) {
            update(session)
            drafts.load()
        }
    }

    suspend fun update(next: CodeSession) {
        val service = api ?: return
        val verification = service.sessions.checkout(next, ui.access)
        if (api == service) applySnapshot(next, verification)
    }

    fun applySnapshot(
        next: CodeSession,
        verification: Checkout,
    ) {
        val updated = ui.withSession(next, verification)
        if (ui.selected?.version != next.version) fileRead?.cancel()
        ui = updated
    }
}
