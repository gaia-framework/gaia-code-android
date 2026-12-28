package com.gaiaframework.code.android.feature.editor.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Confirm
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.browser.BrowserController
import com.gaiaframework.code.android.feature.session.browser.BrowserState
import com.gaiaframework.code.browser.BrowserTarget

@Composable
internal fun BrowserDestinations(
    state: BrowserState,
    controller: BrowserController,
    viewport: BrowserViewport,
    workspaceBlocker: String?,
) {
    val targets = state.catalog?.targets.orEmpty()
    var selected by remember(targets) { mutableStateOf(targets.firstOrNull()?.id) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Open browser", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Tool(Icons.Outlined.Refresh, "Refresh destinations", state.ready, controller::refresh)
            }
            if (targets.isEmpty()) {
                Text("No browser destinations are available for this task.")
                return@Column
            }
            Caption("Choose where to browse. You stay in control until you give the agent access.")
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (item in targets) {
                    Destination(item, item.id == selected, state.ready) { selected = item.id }
                }
            }
            val target = targets.singleOrNull { it.id == selected } ?: return@Column
            key(target) {
                val blocker = workspaceBlocker.takeIf { target.kind == "workspace" }
                var address by remember {
                    mutableStateOf(if (target.kind == "workspace") "index.html" else target.origins.firstOrNull().orEmpty())
                }
                var confirm by remember { mutableStateOf(false) }
                if (!target.connected) {
                    AddressField(target, address, state.ready) { address = it }
                }
                if (blocker != null) Caption(blocker)
                Button(
                    {
                        if (target.connected) confirm = true else controller.open(target, address, viewport)
                    },
                    enabled = state.ready && blocker == null && (target.connected || target.accepts(address)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (target.connected) "Connect" else "Open page")
                }
                if (confirm) {
                    Confirm(
                        "Open ${target.label}?",
                        "The connected view may contain signed-in pages or personal information. Check what is visible first. " +
                            "The agent can’t interact until you give control." +
                            if (target.kind == "chrome") " Tabs can stay shared in the background. Stop sharing in Chrome." else "",
                        "Connect now",
                        { confirm = false },
                    ) {
                        confirm = false
                        controller.open(target, null, viewport)
                    }
                }
            }
        }
    }
}

@Composable
private fun Destination(
    target: BrowserTarget,
    selected: Boolean,
    enabled: Boolean,
    pick: () -> Unit,
) {
    val (icon, help) =
        when (target.kind) {
            "workspace" -> Icons.Outlined.Description to "A saved page in the task workspace."
            "private" -> Icons.Outlined.Lock to "A private session on an approved site."
            "chrome" -> Icons.Outlined.Language to "An existing browser on a connected device."
            else -> Icons.Outlined.Computer to "A view shared by a connected computer."
        }
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (selected) colors.secondaryContainer else colors.surfaceContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = pick).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, null)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(target.label, style = MaterialTheme.typography.titleSmall)
                Caption(target.hint?.takeIf { it.isNotBlank() } ?: help)
            }
            RadioButton(selected, null, enabled = enabled)
        }
    }
}

@Composable
internal fun AddressField(
    target: BrowserTarget,
    address: String,
    enabled: Boolean,
    edit: (String) -> Unit,
) {
    val workspace = target.kind == "workspace"
    val invalid = address.isNotBlank() && !target.accepts(address)
    OutlinedTextField(
        address,
        edit,
        Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(if (workspace) "Saved file path" else "Web address") },
        singleLine = true,
        isError = invalid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        shape = MaterialTheme.shapes.medium,
    )
    if (invalid) {
        val prompt = if (workspace) "Choose a saved HTML, JavaScript or TypeScript entry file." else "Enter an approved HTTPS address."
        Text(prompt, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    if (!workspace && target.origins.isNotEmpty()) {
        Caption("Approved sites")
        for (site in target.origins) {
            TextButton({ edit(site) }, enabled = enabled) { Text(site) }
        }
    }
}
