package com.gaiaframework.code.android.feature.tasks.composer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeTarget
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.githubSettingsLink
import com.gaiaframework.code.android.feature.session.taskModes

private fun String.label() =
    when (this) {
        "read" -> "Read only"
        "workspace" -> "Workspace access"
        "full" -> "Full access"
        else -> "Choose access"
    }

private fun CodeTarget.scope(mode: String) =
    when (mode) {
        "read" -> "Inspect approved files without editing or running commands."
        "workspace" -> "Edit approved worktrees and run configured checks."
        else ->
            if (local) {
                "Commands run as the signed-in user on this computer. They can access files outside the checkout and use saved credentials."
            } else {
                "Run commands in the disposable container for this task."
            }
    }

@Composable
internal fun WorkspaceAccess(
    target: CodeTarget,
    selected: String,
    enabled: Boolean,
    server: String,
    links: UriHandler,
    change: (String) -> Unit,
) {
    val modes = target.taskModes
    val focus = LocalFocusManager.current
    var open by remember(target, enabled) { mutableStateOf(false) }
    if (modes.isEmpty()) {
        Text("No access is available for this repository.", color = MaterialTheme.colorScheme.error)
        return
    }
    TextButton(
        {
            focus.clearFocus()
            open = true
        },
        Modifier.fillMaxWidth(),
        enabled = enabled,
    ) {
        Icon(Icons.Outlined.Shield, null, Modifier.size(18.dp))
        Text(
            if (selected in modes) selected.label() else "Choose access",
            Modifier.weight(1f).padding(horizontal = 8.dp),
            color = if (selected == "full") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
        Icon(Icons.Outlined.ExpandMore, null)
    }
    if (open) {
        var choice by remember { mutableStateOf(selected.takeIf { it in modes }) }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Workspace permissions") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Caption("${target.name} · ${target.host}")
                    Column(Modifier.selectableGroup()) {
                        modes.forEach { mode ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .selectable(choice == mode, role = Role.RadioButton) { choice = mode }
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                RadioButton(choice == mode, null)
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(mode.label(), style = MaterialTheme.typography.titleSmall)
                                    Caption(target.scope(mode))
                                }
                            }
                        }
                    }
                    if (choice == "full") {
                        Text(
                            "Type your request. Voice can’t start a full-access task.",
                            Modifier.padding(bottom = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (githubSettingsLink(server) != null) {
                        HorizontalDivider()
                        GitHubSettings(server, links)
                    }
                }
            },
            confirmButton = {
                Button({
                    choice?.let(change)
                    open = false
                }, enabled = choice != null) { Text(if (choice == "full") "Use full access" else "Apply") }
            },
            dismissButton = { TextButton({ open = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun GitHubSettings(
    server: String,
    handler: UriHandler = LocalUriHandler.current,
) {
    val link = githubSettingsLink(server) ?: return
    var failed by remember(link) { mutableStateOf(false) }
    TextButton({
        try {
            handler.openUri(link)
        } catch (_: IllegalArgumentException) {
            failed = true
        }
    }) {
        Text("Manage GitHub connection")
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.padding(start = 6.dp).size(16.dp))
    }
    if (failed) Caption("Open GitHub settings in GAIA Assistant on this server.")
}
