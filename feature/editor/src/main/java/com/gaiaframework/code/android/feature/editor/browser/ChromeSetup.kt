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
import com.gaiaframework.code.android.core.designsystem.CopyText
import com.gaiaframework.code.android.feature.editor.BuildConfig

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
    }) { Text("Install Chrome extension") }
    if (!show) return

    AlertDialog(
        onDismissRequest = { show = false },
        icon = { Icon(Icons.Outlined.Computer, null) },
        title = { Text("Share Chrome tabs") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Step("1", "Install GAIA Code in Chrome on your paired desktop, in the profile with your tabs.")
                if (BuildConfig.CHROME_LISTING.isNotEmpty()) {
                    Caption(
                        "Sharing sends sites, tab titles, screenshots, controls and page text, including off-screen text, " +
                            "to GAIA Code. Your model may receive this data and it may be saved with the run.",
                    )
                    Text("Open the link on that computer. Review the permissions and confirm in Chrome.")
                    CopyText("Copy Chrome Web Store link", BuildConfig.CHROME_LISTING, showLabel = true)
                } else {
                    Text("Open chrome://extensions on that computer, enable Developer mode and choose Load unpacked.")
                    Caption(
                        "For toolbar sharing only, choose apps/local-agent/browser/extension in a trusted framework checkout. " +
                            "For Connect from chat, prepare the folder as described in apps/local-agent/docs/chrome.md.",
                    )
                }
                Text("Register the extension ID with the desktop bridge and pair it with your Code server.")
                Step("2", "If prompted, enable Toolbar sharing in Chrome access. Click GAIA Code on each tab from one site in one window.")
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
