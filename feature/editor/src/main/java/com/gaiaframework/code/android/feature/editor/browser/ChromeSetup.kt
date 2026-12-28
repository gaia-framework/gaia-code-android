package com.gaiaframework.code.android.feature.editor.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption

@Composable
internal fun ChromeSetup(
    ready: Boolean,
    refresh: () -> Unit,
) {
    var show by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    TextButton({
        focus.clearFocus()
        show = true
    }) { Text("Chrome setup") }
    if (!show) return

    AlertDialog(
        onDismissRequest = { show = false },
        icon = { Icon(Icons.Outlined.Computer, null) },
        title = { Text("Share Chrome tabs") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Step("1", "Set up the GAIA Code extension and bridge in your desktop Chrome profile.")
                Step("2", "Click GAIA Code on each tab to share from one approved site in the same window.")
                Step("3", "Refresh here, choose your computer and tap Connect. Review the tabs before giving control.")
                Text("If direct access is enabled, try a task prompt like “@chrome youtube.com describe this tab”.")
                Caption("Tabs can stay shared in the background. Stop sharing from a shared tab or choose Stop browser here.")
            }
        },
        confirmButton = {
            Button(
                {
                    show = false
                    refresh()
                },
                enabled = ready,
            ) { Text("Refresh destinations") }
        },
        dismissButton = { TextButton({ show = false }) { Text("Close") } },
    )
}

@Composable
private fun Step(
    number: String,
    text: String,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(number, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
        Text(text)
    }
}
