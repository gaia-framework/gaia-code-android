package com.gaiaframework.code.android.feature.editor.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.DebugAction
import com.gaiaframework.code.DebugPoint
import com.gaiaframework.code.DebugRequest
import com.gaiaframework.code.DebugRuntime
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.model.Shell

@Composable internal fun LaunchOptions(
    runtimes: List<DebugRuntime>,
    runtime: DebugRuntime,
    ready: Boolean,
    script: String,
    mode: String?,
    onRuntime: (DebugRuntime) -> Unit,
    onScript: (String) -> Unit,
    onMode: (String) -> Unit,
) {
    Caption("Launch inside this snapshot. Set breakpoints first to pause on a line.")
    if (runtimes.size <= 3) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (item in runtimes) {
                FilterChip(runtime == item, { onRuntime(item) }, label = { Text(item.label) }, enabled = ready)
            }
        }
    } else {
        var expanded by remember { mutableStateOf(false) }
        Box {
            OutlinedButton({ expanded = true }, enabled = ready) { Text("Runtime · " + runtime.label) }
            DropdownMenu(expanded, { expanded = false }) {
                runtimes.forEach { item ->
                    DropdownMenuItem(text = { Text(item.label) }, onClick = {
                        expanded = false
                        onRuntime(item)
                    })
                }
            }
        }
    }
    if ("test" in runtime.modes) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            runtime.modes.filter { it == "run" || it == "test" }.forEach {
                FilterChip(mode == it, { onMode(it) }, label = { Text(if (it == "run") "Run" else "Test") }, enabled = ready)
            }
        }
    }
    OutlinedTextField(
        script,
        { if (it.length <= 511) onScript(it) },
        Modifier.fillMaxWidth(),
        singleLine = true,
        enabled = ready,
        label = { Text("Script path") },
        placeholder = { Text(runtime.extensions.joinToString(" · ")) },
        keyboardOptions =
            KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
            ),
    )
}

@Composable internal fun DebugControls(
    lease: Shell,
    runtime: DebugRuntime,
    ready: Boolean,
    send: (DebugRequest) -> Unit,
    breakpointControls: @Composable () -> Unit,
) {
    val debug = lease.debug ?: return
    val actions =
        listOf(
            DebugAction.CONTINUE,
            DebugAction.PAUSE,
            DebugAction.NEXT,
            DebugAction.STEP_IN,
            DebugAction.STEP_OUT,
            DebugAction.STOP,
            DebugAction.RESTART,
        )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        actions.filter { DebugRequest(it).allowed(debug, lease.adapters) }.forEach { action ->
            OutlinedButton({ send(DebugRequest(action)) }, enabled = ready) { Text(action.title) }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        breakpointControls()
        if ("exceptions" in runtime.features) {
            FilterChip(debug.breakOnExceptions, {
                send(DebugRequest(DebugAction.EXCEPTIONS, enabled = !debug.breakOnExceptions))
            }, enabled = ready && DebugAction.EXCEPTIONS.available(debug), label = { Text("Pause on exceptions") })
        }
    }
}

@Composable internal fun Breakpoints(
    line: String,
    input: (String) -> Unit,
    points: Set<Int>,
    enabled: Boolean,
    conditional: Boolean,
    update: (Set<Int>, String) -> Unit,
) {
    var condition by remember(line, conditional) { mutableStateOf("") }
    val n = line.toIntOrNull()
    val exists = n in points
    val valid = n != null && n in 1..DebugRequest.MAX_LINE && (exists || points.size < DebugRequest.MAX_BREAKPOINTS)
    OutlinedTextField(
        line,
        { if (it.length <= 7 && it.all(Char::isDigit)) input(it) },
        Modifier.fillMaxWidth(),
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        label = { Text("Breakpoint line") },
        trailingIcon = {
            TextButton({
                if (n != null) update(if (exists) points - n else points + n, if (exists) "" else condition.trim())
            }, enabled = enabled && valid && (exists || condition.isBlank() || DebugRequest.validCondition(condition.trim()))) {
                Text(if (exists) "Remove" else "Set breakpoint")
            }
        },
    )
    if (conditional && !exists) {
        OutlinedTextField(
            condition,
            { if (it.length <= 120) condition = it },
            Modifier.fillMaxWidth(),
            label = { Text("Condition (optional)") },
            placeholder = { Text("count == 3") },
            singleLine = true,
            enabled = enabled,
            isError = condition.isNotBlank() && !DebugRequest.validCondition(condition.trim()),
        )
    }
    if (points.isNotEmpty()) {
        Caption("Breakpoints · " + points.sorted().joinToString())
        TextButton({ update(emptySet(), "") }, enabled = enabled) { Text("Clear breakpoints") }
    }
}

/** Switching the visible file never submits a breakpoint change. */
@Composable
internal fun BreakpointFiles(
    points: List<DebugPoint>,
    current: String,
    select: (String) -> Unit,
) {
    val grouped =
        remember(points) {
            points.filter { DebugRuntime.safePath(it.path) }.groupingBy { it.path }.eachCount()
        }
    if (grouped.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton({ expanded = true }) { Text("Files with breakpoints · " + grouped.size) }
        DropdownMenu(expanded, { expanded = false }) {
            for ((path, count) in grouped) {
                DropdownMenuItem(
                    text = { Text("$path · $count") },
                    enabled = path != current,
                    onClick = {
                        select(path)
                        expanded = false
                    },
                )
            }
        }
    }
}
