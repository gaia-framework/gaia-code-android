package com.gaiaframework.code.android.feature.editor.preview

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.BrowserInput
import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.android.core.designsystem.Tool

@Composable
internal fun BrowserNavigation(
    viewport: BrowserViewport,
    enhanced: Boolean,
    enabled: Boolean,
    input: (BrowserInput) -> Unit,
    capture: Boolean = false,
    refresh: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (enhanced) {
            Tool(Icons.AutoMirrored.Outlined.ArrowBack, "Go back", enabled) { input(BrowserInput.Back) }
            Tool(Icons.AutoMirrored.Outlined.ArrowForward, "Go forward", enabled) { input(BrowserInput.Forward) }
            Tool(Icons.Outlined.Refresh, "Reload page", enabled) { input(BrowserInput.Reload) }
            val step = (viewport.height * 5 / 6).coerceAtMost(1200)

            fun scroll(delta: Int) = input(BrowserInput.Scroll(viewport.width / 2, viewport.height / 2, 0, delta, viewport))
            Tool(Icons.Outlined.ArrowUpward, "Scroll up", enabled) { scroll(-step) }
            Tool(Icons.Outlined.ArrowDownward, "Scroll down", enabled) { scroll(step) }
        }
        if (refresh != null) TextButton(refresh, enabled = capture) { Text("Refresh view") }
    }
}

@Composable
internal fun BrowserKeyboard(
    enabled: Boolean,
    input: (BrowserInput) -> Unit,
    updates: BrowserRefresh?,
    paused: Boolean,
) {
    // Deliberately ephemeral. Keep browser input out of saved state, draft storage and launch preferences.
    var value by remember { mutableStateOf("") }
    // Keep unsent text in memory while the user verifies a lost response.
    if (paused) return
    var focused by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    DisposableEffect(updates, focused, value.isNotEmpty(), open) {
        updates?.composing = focused || value.isNotEmpty()
        updates?.choosingKey = open
        onDispose {
            updates?.composing = false
            updates?.choosingKey = false
        }
    }
    val focus = LocalFocusManager.current
    val canSend = enabled && BrowserInput.validText(value)
    val submit = {
        if (canSend) {
            input(BrowserInput.Text(value))
            value = ""
            focus.clearFocus()
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value,
            { value = it },
            Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
            label = { Text("Text for focused field") },
            singleLine = true,
            isError = value.isNotEmpty() && !BrowserInput.validText(value),
            supportingText =
                if (value.isNotEmpty() && !BrowserInput.validText(value)) {
                    { Text("Use up to ${BrowserInput.MAX_TEXT} printable characters.") }
                } else {
                    null
                },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { submit() }),
        )
        Button(submit, enabled = canSend) { Text("Send text") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val primary = listOf("Enter", "Tab")
        for (key in primary) {
            OutlinedButton({ input(BrowserInput.Key(key)) }, enabled = enabled) { Text(key) }
        }
        Box {
            TextButton({ open = true }, enabled = enabled) { Text("More keys") }
            DropdownMenu(open, { open = false }) {
                for (key in BrowserInput.supportedKeys() - primary) {
                    DropdownMenuItem(
                        text = { Text(key) },
                        enabled = enabled,
                        onClick = {
                            open = false
                            input(BrowserInput.Key(key))
                        },
                    )
                }
            }
        }
    }
}
