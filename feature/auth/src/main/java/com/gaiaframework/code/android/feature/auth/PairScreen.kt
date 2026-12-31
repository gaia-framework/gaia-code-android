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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    onConnect: (String, String, Boolean) -> Unit,
) {
    val server = form.server
    var code by remember { mutableStateOf("") }
    val rememberDevice = form.rememberDevice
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
            if (ui.canRetryPairing) {
                ConnectionError(ui.error.orEmpty())
                Text(ui.server, style = MaterialTheme.typography.bodySmall)
                Button(retry, enabled = !ui.busy) { Text("Retry saved connection") }
                TextButton(forget, enabled = !ui.busy) { Text("Forget saved connection") }
            }
            if (openingTask) Text("Connect to the same GAIA server and account to open the requested session.")
            PairingInstructions()
            OutlinedTextField(
                server,
                changeServer,
                Modifier.fillMaxWidth(),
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
                Text("Stay connected until this pairing expires", Modifier.padding(start = 10.dp))
            }
            if (rememberDevice) {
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
