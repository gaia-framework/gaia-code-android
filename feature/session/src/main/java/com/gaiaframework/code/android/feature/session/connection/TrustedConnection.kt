package com.gaiaframework.code.android.feature.session.connection

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.android.core.domain.DeviceVault
import com.gaiaframework.code.android.core.domain.WorkspaceConnections
import com.gaiaframework.code.android.core.model.Grant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Duration
import java.time.Instant

internal class RemovedDevice : IOException()

/** All transports for one signed-in workbench share this lease. No response is retried as a workspace write. */
internal class TrustedConnection(
    private val connections: WorkspaceConnections,
    private val device: DeviceVault,
    private val server: String,
    private val now: () -> Instant,
    private val current: () -> Boolean,
    private val recentInput: () -> Boolean,
    private val renewed: (Instant) -> Unit,
) {
    private val lock = Mutex()
    private var access: Grant? = null
    private var renewAfter: Instant = Instant.MIN

    suspend fun grant(active: Boolean): Grant =
        withContext(Dispatchers.Main.immediate) {
            lock.withLock {
                checkOwner()
                val prior = access
                if (prior != null) {
                    val deadline = Instant.parse(prior.expiresAt)
                    val canRenew = active && recentInput()
                    if (deadline > now() && (!canRenew || now() < renewAfter)) return@withLock prior
                    if (!canRenew) throw CodeFailure(401)
                }
                val fresh = requestGrant()
                checkOwner()
                val deadline = Instant.parse(fresh.expiresAt)
                val remaining = Duration.between(now(), deadline).toMillis()
                require(remaining > 0)
                renewAfter = deadline.minusMillis(minOf(300_000L, remaining / 2))
                access = fresh
                renewed(deadline)
                fresh
            }
        }

    private fun checkOwner() {
        if (!current() || !device.enrolled) throw CancellationException("Connection changed")
    }

    private suspend fun requestGrant(): Grant {
        val id = device.identity(server)
        val devices = requireNotNull(connections.open(server).sessions.devices)
        val reply =
            try {
                devices.resume(id) { challenge ->
                    checkOwner()
                    device.sign(server, id, challenge).also { checkOwner() }
                }
            } catch (failure: CodeFailure) {
                if (failure.status == 401) throw RemovedDevice()
                throw failure
            }
        return Grant(reply.token, reply.expiresAt)
    }
}
