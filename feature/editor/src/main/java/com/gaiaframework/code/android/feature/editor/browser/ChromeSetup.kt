package com.gaiaframework.code.android.feature.editor.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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

private const val CHROME_SETUP_GUIDE =
    "https://github.com/gaia-framework/gaia-framework/blob/ed090444aec8774d08f864c7023dea616edb78f0/" +
        "apps/local-agent/docs/chrome.md#install-a-development-build"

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
                Text("Install GAIA Code in Chrome on your paired desktop, in the profile with your tabs.")
                Caption(
                    "Sharing sends sites, tab titles, screenshots, controls and page text, including off-screen text, " +
                        "to GAIA Code. Your model may receive this data and it may be saved with the run.",
                )
                if (BuildConfig.CHROME_LISTING.isNotEmpty()) {
                    Text("Open the link on that computer. Choose Add to Chrome and review the permissions before confirming.")
                    CopyText("Copy Chrome Web Store link", BuildConfig.CHROME_LISTING, showLabel = true)
                    Caption("To build locally or set up the desktop bridge, open the developer guide on your computer.")
                } else {
                    SetupSection("Build on your desktop") {
                        Text("For Connect from chat, follow the developer guide to prepare a new extension folder.")
                        Caption(
                            "For toolbar sharing only, run yarn workspace @gaia-framework/local-agent-app browser:build " +
                                "at the root of your GAIA Framework checkout. Use apps/local-agent/dist/browser/extension.",
                        )
                    }
                    Text("Open chrome://extensions, enable Developer mode and choose Load unpacked. Select the generated folder.")
                }
                CopyText("Copy developer guide link", CHROME_SETUP_GUIDE, showLabel = true)
                Text("Register the extension ID with the desktop bridge and pair it with your Code server.")

                SetupSection("Connect from chat") {
                    Text(
                        "If available, enable Connect from chat in the extension. In a task, try " +
                            "“Use my open YouTube tab and summarize it” or “@chrome youtube.com Summarize this page”.",
                    )
                    Caption("Your desktop matches one tab for this turn. Chrome may ask for permission.")
                    Caption("“List my open Chrome tabs” or @chrome tabs shares eligible tab titles and sites with your model.")
                }

                SetupSection("Or share tabs manually") {
                    Text("Enable Toolbar sharing if prompted. Click GAIA Code on each tab from one site in one window.")
                    Text("Refresh here, choose your computer and tap Connect. Review the tabs before giving control.")
                }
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
private fun SetupSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        content()
    }
}
