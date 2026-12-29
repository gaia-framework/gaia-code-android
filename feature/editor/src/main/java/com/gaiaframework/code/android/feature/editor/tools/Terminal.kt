package com.gaiaframework.code.android.feature.editor.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.editor.debug.Debugger
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.editor.EditorActions

@Composable fun Terminal(
    ui: WorkbenchState,
    model: EditorActions,
) {
    val shell = ui.shell
    val scroll = rememberScrollState()
    val debugging = shell?.debug?.active == true
    val content = if (debugging) shell.debug?.output.orEmpty() else shell?.output ?: ui.output
    LaunchedEffect(content) { scroll.scrollTo(scroll.maxValue) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // A landscape keyboard can leave less space than the terminal actions alone.
        val compact = maxHeight < 424.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val controls = if (compact) Modifier.fillMaxWidth().verticalScroll(rememberScrollState()) else Modifier.fillMaxSize()
        Column(controls.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                when {
                    ui.debugOnly -> "Isolated debugger"
                    ui.canShell -> "Snapshot terminal"
                    else -> "Run a command"
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Caption(
                if (ui.debugOnly) {
                    "Run a debugger in an isolated snapshot. Shell commands are disabled."
                } else if (ui.canShell) {
                    "Isolated scratch copy. No network. File changes are discarded."
                } else {
                    "One command in an isolated snapshot. No network. Times out after 30 seconds."
                },
            )
            if (shell != null) Caption("Snapshot · " + shell.revision.take(12))
            if (shell == null && ui.extensions.isNotEmpty()) Extensions(ui, model.tools)
            Surface(
                Modifier.fillMaxWidth().then(if (compact) Modifier.height(144.dp) else Modifier.weight(1f)),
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
                    Text(
                        when {
                            ui.reconnect -> "Reconnect"
                            ui.debugOnly -> "Open snapshot"
                            else -> "Open terminal"
                        },
                    )
                }
            } else {
                if (shell != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (shell.dap) Debugger(ui, model.debugger)
                        if (!debugging &&
                            !ui.debugOnly
                        ) {
                            OutlinedButton({ model.terminal("interrupt") }, enabled = !ui.busy) { Text("Interrupt") }
                        }
                        OutlinedButton(
                            { model.terminal("close") },
                            enabled = !ui.busy,
                        ) { Text(if (ui.debugOnly) "Close snapshot" else "Close terminal") }
                    }
                }
                if (debugging) {
                    Caption("Debugger active. Use Debugger to pause, step or stop.")
                    return@Column
                }
                if (ui.debugOnly) return@Column
                val submit = if (shell != null) "line" else "run"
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
}
