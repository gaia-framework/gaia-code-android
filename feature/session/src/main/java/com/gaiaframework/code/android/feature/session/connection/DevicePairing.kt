package com.gaiaframework.code.android.feature.session.connection

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.android.core.domain.DeviceKeyLost
import com.gaiaframework.code.android.core.domain.DeviceLocked
import com.gaiaframework.code.android.core.domain.VerificationRequired
import com.gaiaframework.code.android.core.domain.WorkspaceConnections
import com.gaiaframework.code.android.core.model.Grant
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.android.feature.session.WorkbenchState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.time.Duration
import java.time.Instant

/** Handles remembered devices separately from the legacy expiring grant and its renewal clock. */
internal class DevicePairing(
    private val store: SessionStore,
    private val connections: WorkspaceConnections,
    private val pairing: PairingActions,
) {
    private val vault get() = store.vault?.device
    private var temporary: Grant? = null
    private var latest: TrustedConnection? = null
    private var expiration: Job? = null
    private var pending: Job? = null
    private var delivering: Job? = null
    private var refresh: Job? = null
    private var deadline: Instant? = null
    private var interaction: Instant? = null
    private var retryAfter: Instant? = null

    init {
        store.trustFailure = ::interrupted
    }

    suspend fun enroll(
        server: String,
        grant: Grant,
        resume: String?,
    ) {
        temporary = grant
        store.pendingSelection = resume
        try {
            val device = requireNotNull(vault)
            val client = requireNotNull(connections.open(server, grant).sessions.devices)
            val approval = client.enroll(device.createKey(), device.label)
            require(Instant.parse(approval.expiresAt) > store.now())
            device.enroll(server, approval.id)
            store.ui = WorkbenchState(server = server, trusted = true, approval = approval, canRetryPairing = true, busy = true)
            pending =
                store.scope.launch {
                    delay(Duration.between(store.now(), Instant.parse(approval.expiresAt)).toMillis().coerceIn(1, 300000))
                    if (store.ui.approval === approval) {
                        store.ui =
                            store.ui.copy(
                                approval = null,
                                error = "The matching code has expired. Retry to check for approval or cancel and reconnect.",
                            )
                    }
                }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            vault?.discardUnregisteredKey()
            store.ui =
                WorkbenchState(
                    server = server,
                    temporaryAvailable = true,
                    busy = true,
                    error = "Couldn’t secure a trusted connection. Use this pairing temporarily or cancel and try again.",
                )
        }
    }

    fun takeTemporary(): Grant? {
        val grant = temporary
        temporary = null
        pending?.cancel()
        return grant
    }

    fun restore(
        server: String,
        selection: String?,
    ) {
        if (store.ui.busy || store.api != null) return
        val device = vault ?: return
        if (!device.enrolled) return
        store.pendingSelection = selection
        store.ui = store.ui.copy(server = server, trusted = true, restoring = true)
        store.once {
            val owner = store.generation
            try {
                val root = connections.normalize(server)
                require(root == server)
                val current = TrustedConnection(connections, device, server, store.now, { store.generation == owner }, ::recentInput, ::arm)
                latest = current
                current.grant(true)
                pairing.signIn(connections.trusted(server, current::grant), server, selection)
                takeTemporary()
                interaction = store.now()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (owner == store.generation) failed(server, error)
            }
        }
    }

    private fun failed(
        server: String,
        error: Exception,
    ) {
        reset()
        if (error is RemovedDevice || error is DeviceKeyLost) {
            if (temporary != null) {
                store.vault?.forget()
                store.ui =
                    WorkbenchState(server = server, temporaryAvailable = true, error = "Approval ended. Continue temporarily or cancel.")
            } else {
                store.clear(if (error is DeviceKeyLost) "The device key was lost. Pair again." else RECONNECT)
            }
            deliverRemovals()
            return
        }
        val status = (error as? CodeFailure)?.status
        val retry =
            error is IOException &&
                error !is VerificationRequired &&
                (status == null || status == 408 || status == 429 || status >= 500)
        val approval = store.ui.approval?.takeIf { Instant.parse(it.expiresAt) > store.now() }
        val message =
            when {
                error is DeviceLocked -> "Unlock this device to reconnect."
                status == 409 && approval != null -> "Waiting for approval. Check the matching code in Assistant."
                status == 409 -> "Approval is pending or the challenge expired. Check Paired devices in Assistant and retry."
                status == 403 || error is VerificationRequired -> VERIFY
                retry -> "Offline. Your device and encrypted drafts are saved. Retrying when available."
                else -> "Couldn’t verify this device. Check Paired devices in GAIA Assistant and retry."
            }
        store.ui =
            WorkbenchState(
                server = server,
                trusted = true,
                canRetryPairing = true,
                approval = approval,
                error = message,
                autoRetry = retry && approval == null,
                temporaryAvailable = temporary != null && approval == null,
            )
    }

    // A running task and its automatic reads never count as activity on the device.
    private fun recentInput() = interaction?.let { it > store.now().minusSeconds(300) } == true

    private fun interrupted(error: Exception) {
        val status = (error as? CodeFailure)?.status
        val rejected = status == 401 || status == 403
        val retry = rejected && recentInput()
        val message =
            when {
                retry -> "Reconnecting…"
                rejected -> "Tap to reconnect."
                else -> VERIFY
            }
        lock(message, status != 403)
        if (error is RemovedDevice || error is DeviceKeyLost || error is DeviceLocked) {
            failed(store.ui.server, error)
        } else if (retry) {
            // Only rediscover authorized tasks. A rejected repository must never be reopened implicitly.
            restore(store.ui.server, store.pendingSelection)
        }
    }

    private fun lock(
        message: String,
        resume: Boolean,
    ) {
        val before = store.ui
        val selected = before.selected?.id
        reset()
        store.clear(forget = false)
        store.pendingSelection = selected.takeIf { resume }
        store.ui =
            WorkbenchState(
                server = before.server,
                trusted = true,
                canRetryPairing = true,
                error = message,
            )
    }

    private fun arm(end: Instant) {
        deadline = end
        retryAfter = null
        expiration?.cancel()
        expiration =
            store.scope.launch {
                delay(Duration.between(store.now(), end).toMillis().coerceAtLeast(1))
                if (deadline == end && store.ui.trusted) lock("Unlock or tap to reconnect.", true)
            }
    }

    fun visible(input: Boolean) {
        if (store.api == null) return
        if (input) interaction = store.now()
        val connection = latest ?: return
        val end = deadline ?: return
        val now = store.now()
        if (now >= end) {
            lock("Reconnect to see your latest workspace.", true)
            if (input) restore(store.ui.server, store.pendingSelection)
            return
        }
        if (store.ui.busy || refresh?.isActive == true || now.plusSeconds(300) < end || retryAfter?.let { now < it } == true) return
        if (!recentInput()) return
        refresh =
            store.scope.launch {
                try {
                    connection.grant(true)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (connection != latest) return@launch
                    if (error is RemovedDevice ||
                        error is DeviceKeyLost ||
                        error is DeviceLocked ||
                        (error as? CodeFailure)?.status == 403
                    ) {
                        interrupted(error)
                    } else {
                        retryAfter = store.now().plusSeconds(30)
                    }
                }
            }
    }

    private fun reset() {
        expiration?.cancel()
        refresh?.cancel()
        latest = null
        deadline = null
        interaction = null
    }

    fun forget() {
        reset()
        val server = store.ui.server
        val grant = takeTemporary()
        store.clear()
        deliverRemovals()
        if (grant != null) {
            store.scope.launch {
                runCatching { withTimeoutOrNull(8000) { connections.open(server, grant).revoke() } }
            }
        }
    }

    fun deliverRemovals() {
        val device = vault ?: return
        if (!device.removalPending || delivering?.isActive == true) return
        store.ui = store.ui.copy(removalPending = true)
        delivering =
            store.scope.launch {
                device.sendRemovals(connections)
                store.ui = store.ui.copy(removalPending = device.removalPending)
            }
    }

    private companion object {
        const val VERIFY = "Access changed. Open Assistant → Code → Pair → Paired devices, verify again and reconnect."
    }
}
