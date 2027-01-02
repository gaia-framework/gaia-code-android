package com.gaiaframework.code.android.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.gaiaframework.code.android.core.designsystem.GaiaMark
import com.gaiaframework.code.android.feature.session.WorkbenchState

@Composable fun PairScreen(
    ui: WorkbenchState,
    openingTask: Boolean,
    form: PairingForm,
    changeServer: (String) -> Unit,
    rememberDeviceChanged: (Boolean) -> Unit,
    retry: () -> Unit,
    forget: () -> Unit,
    temporary: () -> Unit,
    discover: suspend (String) -> Unit,
    onConnect: (String, String, Boolean) -> Unit,
) {
    val server = form.server
    var code by remember { mutableStateOf("") }
    val rememberDevice = form.rememberDevice
    var editingServer by remember { mutableStateOf(false) }
    LaunchedEffect(server, editingServer, ui.canRetryPairing, ui.temporaryAvailable) {
        if (!editingServer && !ui.canRetryPairing && !ui.temporaryAvailable && server.isNotBlank() && form.policy == null) discover(server)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { code = "" }
    val canConnect = !ui.busy && server.isNotBlank() && code.isNotBlank()

    fun submit() {
        if (canConnect) {
            onConnect(server, code, rememberDevice)
            code = ""
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val compact = maxHeight < 480.dp
        Column(
            Modifier
                .widthIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = if (compact) 8.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GaiaMark(Modifier.size(40.dp))
                Text(
                    "GAIA Code",
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (ui.removalPending) Text("Device removal pending. Retry online or remove the device in Assistant.")
            if (ui.restoring && ui.approval == null) {
                Text("Restoring your connection…")
                return@Column
            }
            if (ui.canRetryPairing || ui.temporaryAvailable) {
                Text(ui.server, style = MaterialTheme.typography.bodySmall)
                ui.approval?.let {
                    Text("Approve this device", style = MaterialTheme.typography.titleLarge)
                    Text("In GAIA Assistant, open Code → Pair → Paired devices. Approve ${form.label} only if the numbers match.")
                    Text(it.verificationCode, style = MaterialTheme.typography.headlineLarge)
                    val end =
                        java.time.Instant
                            .parse(it.expiresAt)
                            .atZone(java.time.ZoneId.systemDefault())
                    Text("Request expires ${end.toLocalTime().withNano(0)}")
                }
                ui.error?.let { ConnectionError(it) }
                if (ui.canRetryPairing) {
                    Button(retry, enabled = !ui.busy) { Text(if (ui.approval == null) "Retry saved connection" else "I’ve approved") }
                }
                if (ui.temporaryAvailable) {
                    Button(temporary, enabled = !ui.busy) { Text("Use a temporary connection") }
                }
                TextButton(forget, enabled = !ui.busy) {
                    Text(
                        when {
                            ui.approval != null || ui.temporaryAvailable -> "Cancel"
                            ui.trusted -> "Sign out and forget this device"
                            else -> "Forget saved connection"
                        },
                    )
                }
                return@Column
            }
            if (openingTask) Text("Connect to the same GAIA server and account to open the requested session.")
            PairingInstructions()
            OutlinedTextField(
                server,
                changeServer,
                Modifier.fillMaxWidth().onFocusChanged { editingServer = it.isFocused },
                shape = MaterialTheme.shapes.medium,
                singleLine = true,
                enabled = !ui.busy,
                label = {
                    Text("Server URL")
                },
                placeholder = { Text("https://gaia.example") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                code,
                { code = it },
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                singleLine = true,
                enabled = !ui.busy,
                label = {
                    Text("Pairing code")
                },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(value = rememberDevice, role = Role.Checkbox, enabled = !ui.busy, onValueChange = rememberDeviceChanged),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(rememberDevice, null, enabled = !ui.busy)
                val label = if (form.policy != null) "Stay signed in on this device" else "Stay connected until this pairing expires"
                Text(label, Modifier.padding(start = 10.dp))
            }
            val policy = form.policy
            if (policy != null) {
                Text(
                    "Use only on a trusted device. ${form.label} will stay signed in for ${policy.idleDays} days after last use. " +
                        "Approve or remove it in GAIA Assistant.",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else if (rememberDevice) {
                Text(
                    "Unsaved file edits are encrypted here until you disconnect or the pairing expires.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!ui.canRetryPairing) ui.error?.let { ConnectionError(it) }
            Button(::submit, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = canConnect) {
                Text(if (ui.busy) "Connecting…" else "Connect")
            }
        }
    }
}

@Composable private fun PairingInstructions() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Get a one-time code in GAIA Assistant", style = MaterialTheme.typography.titleSmall)
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        val style = MaterialTheme.typography.bodyMedium
        Text("Android · More → Code → Pair", color = color, style = style)
        Text("Web · Code → Devices → Pair GAIA Code", color = color, style = style)
    }
}

@Composable private fun ConnectionError(message: String) {
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
}
