package com.gaiaframework.code.android.feature.auth

import androidx.lifecycle.ViewModel
import com.gaiaframework.code.DevicePolicy
import com.gaiaframework.code.android.core.domain.GrantVault
import com.gaiaframework.code.android.core.domain.WorkspaceConnections
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.connection.PairingActions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PairingForm(
    val server: String,
    val rememberDevice: Boolean = false,
    val policy: DevicePolicy? = null,
    val label: String = "",
)

/** Keeps the non-secret form state over configuration changes. The code only lives in the active screen. */
class PairingViewModel(
    private val vault: GrantVault,
    private val connections: WorkspaceConnections,
) : ViewModel() {
    private val form = MutableStateFlow(PairingForm(vault.server))
    val state = form.asStateFlow()

    fun changeServer(server: String) {
        if (form.value.server != server) form.value = PairingForm(server)
    }

    /** Query the normalized endpoint only once the user has finished editing it. Never send the pairing code. */
    suspend fun discover(server: String) {
        val device = vault.device ?: return
        if (server != form.value.server || device.enrolled) return
        val policy =
            try {
                connections
                    .open(connections.normalize(server))
                    .sessions.devices
                    ?.policy()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        if (form.value.server == server && policy?.enabled == true) {
            form.value = PairingForm(server, policy = policy, label = device.label)
        }
    }

    fun rememberDevice(enabled: Boolean) {
        form.value = form.value.copy(rememberDevice = enabled)
    }

    fun initialize(
        pairing: PairingActions,
        openingTask: Boolean,
    ) {
        pairing.initialize(vault, vault.server, vault.selected.takeUnless { openingTask })
    }

    fun resumeSelection(openingTask: Boolean): String? {
        if (openingTask) return null
        val origin = runCatching { connections.normalize(form.value.server) }.getOrNull()
        return vault.selected.takeIf { origin == vault.server }
    }

    fun rememberSelection(workspace: WorkbenchState) {
        if (workspace.access == null || workspace.server.isBlank() || workspace.busy) return
        vault.saveSelection(workspace.server, workspace.selected?.id)
        form.value = PairingForm(workspace.server)
    }
}
