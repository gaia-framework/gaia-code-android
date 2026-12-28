package com.gaiaframework.code.android.feature.tasks.questions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp

@Composable internal fun DebugApproval(
    approved: Boolean,
    enabled: Boolean,
    compact: Boolean = false,
    onChange: (Boolean) -> Unit,
) {
    var open by remember(enabled, approved) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val show = {
        focus.clearFocus()
        open = true
    }
    val mark = if (approved) Icons.Outlined.BugReport else Icons.Outlined.Shield
    if (compact && !approved) {
        IconButton(show, enabled = enabled) {
            Icon(mark, "Permissions", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        TextButton(show, enabled = enabled) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(mark, null, Modifier.size(18.dp))
                Text(if (approved) "Debug on" else "Permissions", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Permissions") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Isolated debugging", style = MaterialTheme.typography.titleMedium)
                    Text("For this turn only, GAIA can run code in an isolated copy and inspect variables, program output and page text.")
                    Text("Browser screenshots stay in this task. Other actions that need your approval remain separate.")
                }
            },
            confirmButton = {
                Button({
                    open = false
                    onChange(!approved)
                }) { Text(if (approved) "Turn off" else "Allow this turn") }
            },
            dismissButton = { TextButton({ open = false }) { Text("Cancel") } },
        )
    }
}
