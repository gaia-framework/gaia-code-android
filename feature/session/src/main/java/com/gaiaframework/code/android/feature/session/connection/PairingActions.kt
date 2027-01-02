package com.gaiaframework.code.android.feature.session.connection

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.domain.GrantVault
import com.gaiaframework.code.android.core.domain.WorkspaceConnections
import com.gaiaframework.code.android.core.domain.WorkspaceRepository
import com.gaiaframework.code.android.core.model.Grant
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.projects.NavigationActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.Instant

class PairingActions internal constructor(
    private val store: SessionStore,
    private val connections: WorkspaceConnections,
    private val navigation: NavigationActions,
) {
    private val device = DevicePairing(store, connections, this)

    fun initialize(
        grantVault: GrantVault,
        server: String,
        resume: String?,
    ) {
        if (store.vault != null) return
        store.vault = grantVault
        device.deliverRemovals()
        if (grantVault.device?.enrolled == true) {
            device.restore(server, resume)
        } else if (grantVault.present) {
            restorePairing(grantVault, server, resume)
        }
    }

    fun retryPairing() {
        if (store.ui.access == null &&
            store.ui.canRetryPairing
        ) {
            if (store.ui.trusted) {
                device.restore(store.ui.server, store.pendingSelection)
            } else {
                store.vault?.let { restorePairing(it, store.ui.server, store.pendingSelection) }
            }
        }
    }

    fun forgetPairing() {
        if (!store.ui.busy && store.ui.access == null) device.forget()
    }

    private fun restorePairing(
        grantVault: GrantVault,
        server: String,
        resume: String?,
    ) {
        store.pendingSelection = resume
        store.once {
            try {
                val root = connections.normalize(server)
                val grant = grantVault.restore(root)
                useGrant(root, grant, resume)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val status = (e as? CodeFailure)?.status
                if (e is java.io.IOException && (status == null || status == 429 || status >= 500)) {
                    store.ui =
                        WorkbenchState(
                            canRetryPairing = true,
                            server = server,
                            error = "Couldn’t reach your server. Retry or forget this pairing before using a new code.",
                        )
                    return@once
                }
                val message =
                    when (status) {
                        401, 403 -> RECONNECT
                        else -> "Couldn’t verify the saved pairing. Connect with a new code."
                    }
                store.clear(message)
            }
        }
    }

    fun temporary() {
        if (store.ui.busy || !store.ui.temporaryAvailable) return
        val grant = device.takeTemporary() ?: return
        val server = store.ui.server
        val selection = store.pendingSelection
        device.forget()
        store.once { useGrant(server, grant, selection) }
    }

    fun interaction() {
        if (store.ui.trusted) device.visible(true) else store.lifetime.interaction()
    }

    fun visible() {
        if (store.ui.trusted) device.visible(false) else store.lifetime.visible()
    }

    val expiresAt get() = store.lifetime.expiresAt

    fun retryRemovals() = device.deliverRemovals()

    fun foreground() {
        device.deliverRemovals()
        if (store.ui.trusted && store.ui.canRetryPairing && store.ui.approval == null && !store.ui.busy) {
            retryPairing()
            return
        }
        if (store.ui.trusted) device.visible(true) else visible()
        if (store.ui.access != null && !store.ui.busy) navigation.reconcile(null, foreground = true)
    }

    fun connect(
        url: String,
        code: String,
        resume: String?,
        remember: Boolean = false,
        trust: Boolean = false,
    ) {
        if (store.ui.access != null || code.isBlank() || store.ui.busy || store.ui.canRetryPairing || store.ui.temporaryAvailable) return
        store.once {
            val root = connections.normalize(url)
            if (store.vault?.present == true) return@once
            store.vault?.forget()
            store.pendingSelection = null
            store.ui = store.ui.copy(canRetryPairing = false, server = "")
            val grant = connections.open(root).pair(code)
            if (trust) {
                device.enroll(root, grant, resume)
                return@once
            }
            useGrant(root, grant, resume)
            if (remember) {
                try {
                    store.vault?.remember(root, grant)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    store.vault?.forget()
                    store.ui = store.ui.copy(error = "Connected for this session only. This device couldn’t store the pairing securely.")
                }
            }
        }
    }

    private suspend fun useGrant(
        root: String,
        grant: Grant,
        resume: String?,
    ) {
        store.lifetime.arm(Instant.parse(grant.expiresAt), grant.renewable)
        try {
            signIn(connections.open(root, grant), root, resume)
        } catch (e: Exception) {
            store.lifetime.cancel()
            store.api = null
            throw e
        }
    }

    suspend fun signIn(
        service: WorkspaceRepository,
        server: String,
        resume: String?,
    ) {
        val access = service.sessions.capabilities()
        if (!access.supported) throw CodeFailure(403)
        val sessions = service.sessions.sessions()
        val projects =
            try {
                if (access.projects) service.sessions.projects() else null
            } catch (error: java.io.IOException) {
                if (!access.archive || (error as? CodeFailure)?.denied == true) throw error
                currentCoroutineContext().ensureActive()
                store.api = service
                store.ui =
                    WorkbenchState(
                        access = access,
                        server = server,
                        busy = store.ui.busy,
                        sidebarStale = true,
                        trusted = store.vault?.device?.enrolled == true,
                    )
                return
            }
        val entry = sessions.singleOrNull { it.id == resume }?.takeUnless { access.archive && projects?.archived(it) == true }
        val task = entry?.let { service.resumeTask(it) }?.takeUnless { access.archive && projects?.archived(it) == true }
        val verified = task?.let { service.sessions.checkout(it, access) }
        currentCoroutineContext().ensureActive()
        store.pendingSelection = null
        store.api = service
        store.ui =
            WorkbenchState(
                access = access,
                server = server,
                busy = store.ui.busy,
                sessions = sessions,
                projects = projects,
                trusted = store.vault?.device?.enrolled == true,
            )
        if (task != null) {
            store.applySnapshot(task, requireNotNull(verified))
            store.drafts.load()
        }
        store.speech?.refresh()
    }

    // Restoring a selection is optional. A stale or removed task must not invalidate a fresh pairing.
    private suspend fun WorkspaceRepository.resumeTask(entry: CodeSession): CodeSession? =
        try {
            sessions.detail(entry.id).takeIf {
                it.version >= entry.version && it.targetId == entry.targetId && it.host == entry.host
            }
        } catch (failure: CodeFailure) {
            if (failure.status != 404 && !(failure.status == 403 && store.ui.trusted)) throw failure
            null
        }

    fun disconnect() {
        if (store.ui.trusted) return device.forget()
        val service = store.api
        val current = store.ui.selected
        val shell = store.ui.shell
        store.clear()
        if (service != null) {
            store.scope.launch {
                if (current != null && shell != null) runCatching { withTimeout(3000) { service.close(current, shell) } }
                try {
                    withTimeout(8000) { service.revoke() }
                } catch (_: Exception) {
                    if (store.ui.access == null) store.ui = store.ui.copy(error = "Signed out here. Could not verify server revocation.")
                }
            }
        }
    }
}
