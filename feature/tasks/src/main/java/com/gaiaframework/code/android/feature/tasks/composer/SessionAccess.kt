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
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BugReport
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.SessionPermissions
import com.gaiaframework.code.android.feature.session.conversation.PermissionOptions
import com.gaiaframework.code.android.feature.tasks.questions.DebugApproval

private enum class DebugScope(
    val title: String,
) {
    OFF("Off"),
    TURN("This turn"),
    SESSION("Session"),
}

@Composable internal fun SessionAccess(
    options: PermissionOptions,
    permissions: SessionPermissions,
    oneTurn: Boolean,
    enabled: Boolean,
    compact: Boolean,
    change: (Boolean, SessionPermissions) -> Unit,
) {
    if (!options.available) return
    if (!options.session) {
        DebugApproval(oneTurn, enabled, compact) { change(it, SessionPermissions.Off) }
        return
    }
    val focus = LocalFocusManager.current
    var open by remember(options, permissions, oneTurn, enabled) { mutableStateOf(false) }
    val debug = oneTurn || permissions.debug
    val title =
        when {
            permissions.autoApprove -> "Auto"
            debug -> "Debug on"
            options.tools.isNotEmpty() -> "Ask"
            compact -> null
            else -> "Debug off"
        }
    val detail =
        when {
            permissions.debug -> "Session debugging"
            oneTurn -> "Debug this turn"
            else -> "Debugging off"
        }
    TextButton(
        {
            focus.clearFocus()
            open = true
        },
        enabled = enabled,
        modifier =
            (if (compact) Modifier else Modifier.fillMaxWidth()).semantics {
                contentDescription =
                    when {
                        permissions.autoApprove -> "Permissions, automatic approvals, $detail"
                        options.tools.isNotEmpty() -> "Permissions, ask when required, $detail"
                        else -> "Permissions, $detail"
                    }
            },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(if (debug) Icons.Outlined.BugReport else Icons.Outlined.Shield, null, Modifier.size(18.dp))
            if (!compact) Text("Permissions", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            if (title != null) Text(title, style = MaterialTheme.typography.labelMedium)
            if (!compact) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp))
        }
    }
    if (open) {
        AccessDialog(options, permissions, oneTurn, { open = false }) { turn, selected ->
            open = false
            change(turn, selected)
        }
    }
}

@Composable private fun AccessDialog(
    options: PermissionOptions,
    initial: SessionPermissions,
    oneTurn: Boolean,
    cancel: () -> Unit,
    apply: (Boolean, SessionPermissions) -> Unit,
) {
    var scope by remember {
        mutableStateOf(
            when {
                initial.debug -> DebugScope.SESSION
                oneTurn -> DebugScope.TURN
                else -> DebugScope.OFF
            },
        )
    }
    var auto by remember { mutableStateOf(initial.autoApprove) }
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text("Permissions") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (options.supportsDebug) {
                    Text("Isolated debugging", style = MaterialTheme.typography.titleSmall)
                    Text("GAIA can run code in an isolated copy and inspect variables, output and page text.")
                    Column(Modifier.selectableGroup()) {
                        DebugScope.entries.forEach { level ->
                            PermissionChoice(level.title, scope == level) { scope = level }
                        }
                    }
                }
                if (options.tools.isNotEmpty()) {
                    if (options.supportsDebug) HorizontalDivider()
                    Text("Tool approvals", style = MaterialTheme.typography.titleSmall)
                    Column(Modifier.selectableGroup()) {
                        PermissionChoice("Ask when required", !auto) { auto = false }
                        PermissionChoice("Auto", auto) { auto = true }
                    }
                    Text("Your server allows Auto only for these tools.", style = MaterialTheme.typography.bodyMedium)
                    options.tools.forEach { Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                    if ("code_workspace" in options.tools) {
                        Text("This includes file edits and checks in this task’s checkout.", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        "Mandatory approvals still need your decision. Auto cannot grant access to GitHub.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                HorizontalDivider()
                Text(
                    "Applies when you send. Session settings include queued follow-ups. Pending requests still need a decision.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            Button({ apply(scope == DebugScope.TURN, SessionPermissions(scope == DebugScope.SESSION, auto)) }) { Text("Apply") }
        },
        dismissButton = { TextButton(cancel) { Text("Cancel") } },
    )
}

@Composable private fun PermissionChoice(
    label: String,
    selected: Boolean,
    choose: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected, role = Role.RadioButton, onClick = choose)
            .heightIn(min = 48.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RadioButton(selected, onClick = null)
        Text(label)
    }
}

@Composable internal fun SavedPermissions(
    grant: SessionPermissions,
    enabled: Boolean,
    revoke: () -> Unit,
) {
    var confirm by remember(grant) { mutableStateOf(false) }
    val description =
        when {
            grant.debug && grant.autoApprove -> "Debugging and Auto"
            grant.debug -> "Debugging"
            else -> "Auto approvals"
        }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("$description · Session", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
        TextButton({ confirm = true }, enabled = enabled) { Text("Revoke") }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Revoke session permissions?") },
            text = { Text("Turn off session debugging and automatic approvals now. Actions already taken cannot be undone.") },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
            confirmButton = {
                Button({
                    confirm = false
                    revoke()
                }, enabled = enabled) { Text("Revoke now") }
            },
        )
    }
}
