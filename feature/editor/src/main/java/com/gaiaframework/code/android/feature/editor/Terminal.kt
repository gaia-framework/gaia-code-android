package com.gaiaframework.code.android.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.EditorActions
import com.gaiaframework.code.android.feature.session.WorkbenchState

@Composable fun Terminal(
    ui: WorkbenchState,
    model: EditorActions,
) {
    val shell = ui.shell
    val scroll = rememberScrollState()
    val content = shell?.output ?: ui.output
    LaunchedEffect(content) { scroll.scrollTo(scroll.maxValue) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (ui.canShell)"Snapshot terminal" else "Run a command", style = MaterialTheme.typography.titleMedium)
        Caption(
            if (ui.canShell) {
                "Five-minute scratch copy. No network. File changes are discarded."
            } else {
                "One command in an isolated snapshot. No network. Times out after 30 seconds."
            },
        )
        if (shell != null) Caption("Snapshot · " + shell.revision.take(12))
        Surface(
            Modifier.fillMaxWidth().weight(1f),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.medium,
        ) {
            SelectionContainer(Modifier.verticalScroll(scroll).padding(12.dp)) {
                Text(
                    content.ifBlank {
                        if (shell != null) {
                            "Ready."
                        } else {
                            "Output appears here."
                        }
                    },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (ui.canShell && shell == null) {
            Button({ model.terminal("open") }, enabled = !ui.busy && !ui.dirty) {
                Text(if (ui.reconnect)"Reconnect" else "Open terminal")
            }
        } else {
            if (shell != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ model.terminal("interrupt") }, enabled = !ui.busy) { Text("Interrupt") }
                    OutlinedButton({ model.terminal("close") }, enabled = !ui.busy) { Text("Close terminal") }
                }
            }
            val submit = if (shell != null)"line" else "run"
            val ready = !ui.busy && ui.line.isNotBlank() && ui.line.none { it.isISOControl() }
            OutlinedTextField(
                ui.line,
                model::input,
                Modifier.fillMaxWidth().onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && it.key == Key.Enter && ready) {
                        model.terminal(submit)
                        true
                    } else {
                        false
                    }
                },
                singleLine = true,
                enabled = !ui.busy,
                label = {
                    Text("Command")
                },
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                trailingIcon = { Tool(Icons.Outlined.PlayArrow, "Run", ready) { model.terminal(submit) } },
            )
        }
    }
}
