package com.gaiaframework.code.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.code.android.feature.auth.PairScreen
import com.gaiaframework.code.android.feature.auth.PairingViewModel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun CodeApp(
    model: WorkbenchViewModel,
    pairing: PairingViewModel,
) {
    val ui by model.state.collectAsStateWithLifecycle()
    val hint by PendingHandoff.inbox.collectAsStateWithLifecycle()

    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(model) {
        pairing.initialize(model.pairing, hint != null)
        initialized = true
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var backoff = 2000L
            while (true) {
                model.state.first { it.autoRetry || it.removalPending }
                delay(backoff + kotlin.random.Random.nextLong(1000))
                val current = model.state.value
                if (current.autoRetry) model.pairing.retryPairing()
                if (current.removalPending) model.pairing.retryRemovals()
                backoff = if (current.autoRetry || current.removalPending) (backoff * 2).coerceAtMost(60000) else 2000
            }
        }
    }
    LaunchedEffect(hint, model) {
        val request = hint ?: return@LaunchedEffect
        // ON_RESUME can start a refresh before Compose has observed its busy state.
        val available = withTimeoutOrNull(request.remaining) { model.state.first { it.access != null && !it.busy } }
        if (PendingHandoff.inbox.compareAndSet(request, null) && available != null && request.remaining > 0) {
            if (request.route == null) {
                model.navigation.openSessionLink(request.sessionId)
            } else {
                model.navigation.openHandoff(request.route)
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.pairing.foreground() }
    LaunchedEffect(ui.server, ui.selected?.id, ui.busy) { pairing.rememberSelection(ui) }
    if (!initialized) return
    if (ui.access == null) {
        val form by pairing.state.collectAsStateWithLifecycle()
        PairScreen(
            ui,
            hint != null,
            form,
            pairing::changeServer,
            pairing::rememberDevice,
            model.pairing::retryPairing,
            {
                PendingHandoff.inbox.value = null
                pairing.rememberDevice(false)
                model.pairing.forgetPairing()
            },
            model.pairing::temporary,
            pairing::discover,
        ) { server, code, keep ->
            val trusted = keep && form.policy != null
            model.pairing.connect(server, code, pairing.resumeSelection(hint != null), keep && !trusted, trusted)
        }
    } else {
        Workbench(ui, model) {
            PendingHandoff.inbox.value = null
            model.pairing.disconnect()
        }
    }
}
