package com.gaiaframework.code.android.feature.session.connection

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.android.core.domain.WorkspaceRepository
import com.gaiaframework.code.android.feature.session.SessionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.Duration
import java.time.Instant

internal const val RECONNECT = "This pairing ended. Reconnect with a new code to continue. Your task history is saved on the server."

/** The original deadline stays armed until a foreground renewal has been confirmed. */
internal class PairingLifetime(
    private val store: SessionStore,
    private val now: () -> Instant,
) {
    private var deadline: Instant? = null
    val expiresAt get() = deadline
    private var renewAfter: Instant? = null
    private var expiry: Job? = null
    private var renewal: Job? = null
    private var interaction: Instant? = null
    private var transientFailures = 0

    fun cancel() {
        renewal?.cancel()
        expiry?.cancel()
        interaction = null
        transientFailures = 0
        deadline = null
        renewAfter = null
    }

    fun interaction() {
        if (store.ui.access == null) return
        val time = now()
        interaction = time
        // Check immediately on return from idle, even if the next scheduled poll is a minute away.
        if (renewAfter?.let { time >= it } == true) visible()
    }

    fun arm(
        end: Instant,
        renewable: Boolean,
    ) {
        val remaining = Duration.between(now(), end).toMillis()
        if (remaining <= 0) throw CodeFailure(401)
        deadline = end
        transientFailures = 0
        renewAfter = if (renewable) end.minusMillis(minOf(300_000L, remaining / 2)) else null
        expiry?.cancel()
        expiry =
            store.scope.launch {
                delay(remaining)
                if (deadline == end) store.clear(RECONNECT)
            }
    }

    /** Called only by the resumed workbench. Poll traffic itself never counts as interaction. */
    fun visible() {
        val end = deadline ?: return
        val api = store.api ?: return
        val time = now()
        if (time >= end) {
            store.clear(RECONNECT)
            return
        }
        if (renewal?.isActive == true || store.ui.busy) return
        val recent = interaction?.let { it <= time && it >= time.minusSeconds(300) } == true
        val eligible = renewAfter?.let { time >= it } == true && (recent || store.ui.selected?.active == true)
        if (!eligible) {
            if (time >= end.minusSeconds(120) && store.ui.pairingEnds != end) store.ui = store.ui.copy(pairingEnds = end)
            return
        }
        // Keep at most one renewal in flight. The backend can only extend this same grant up to its original horizon.
        renewAfter = null
        val owner = store.generation
        renewal = store.scope.launch { renew(api, owner, end) }
    }

    private suspend fun renew(
        api: WorkspaceRepository,
        owner: Long,
        end: Instant,
    ) {
        fun current() = store.api === api && store.generation == owner
        try {
            val response = api.renew()
            if (!current() || deadline != end) return
            val updated = Instant.parse(response.expiresAt)
            if (now() >= end || updated <= now()) {
                store.clear(RECONNECT)
                return
            }
            arm(updated, response.renewable && updated > end)
            store.ui = store.ui.copy(pairingEnds = updated.takeIf { it <= now().plusSeconds(120) })
            store.vault?.takeIf { it.present }?.updateValidity(store.ui.server, response)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            if (current()) renewalFailed(e, end)
        }
    }

    private fun renewalFailed(
        error: Exception,
        end: Instant,
    ) {
        val status = (error as? CodeFailure)?.status
        when {
            status in setOf(401, 403) -> store.clear(RECONNECT)
            deadline != end -> store.ui = store.ui.copy(error = "Connected here. Reopening the app may require a new pairing code.")
            else -> {
                if (error is IOException && (status == null || status >= 500 || status == 408)) {
                    val seconds = listOf(10L, 30L, 60L).getOrNull(transientFailures++)
                    renewAfter = seconds?.let { now().plusSeconds(it) }?.takeIf { it < end }
                }
                if (renewAfter == null) store.ui = store.ui.copy(pairingEnds = end)
            }
        }
    }
}
