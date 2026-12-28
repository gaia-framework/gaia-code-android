package com.gaiaframework.code.android.feature.editor.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.DebugAction
import com.gaiaframework.code.DebugRequest
import com.gaiaframework.code.DebugSnapshot
import com.gaiaframework.code.DebugVariable
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.editor.preview.BrowserPreview

private enum class Inspector(
    val title: String,
) {
    SOURCE("Source"),
    VARIABLES("Variables"),
    STACK("Stack"),
    OUTPUT("Output"),
    BROWSER("Browser"),
}

@Composable internal fun DebugInspector(
    debug: DebugSnapshot?,
    source: List<String>?,
    sourceReady: Boolean,
    points: Set<Int>,
    cursor: Int?,
    features: List<String>,
    needsCapture: Boolean,
    ready: Boolean,
    send: (DebugRequest) -> Unit,
    choose: (Int) -> Unit,
) {
    var pane by remember { mutableStateOf(Inspector.SOURCE) }
    LaunchedEffect(debug?.state) {
        if (debug?.state in setOf("ended", "error")) pane = Inspector.OUTPUT
        if (debug?.state == "starting") pane = Inspector.SOURCE
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Inspector.entries.filter { it != Inspector.BROWSER || "browser" in features }.forEach { item ->
            FilterChip(pane == item, { pane = item }, label = { Text(item.title, style = MaterialTheme.typography.labelMedium) })
        }
    }
    if (!debug?.exception.isNullOrBlank() && pane != Inspector.OUTPUT) {
        Text(debug.exception.orEmpty(), color = MaterialTheme.colorScheme.error, maxLines = 2)
    }
    when (pane) {
        Inspector.SOURCE -> SourceView(source, sourceReady, cursor, points, choose)
        Inspector.OUTPUT -> {
            SelectionContainer {
                Text(
                    listOfNotNull(debug?.exception, debug?.output).joinToString("\n").ifBlank { "No program output yet." },
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
        Inspector.STACK -> Stack(debug, "threads" in features, ready, send)
        Inspector.VARIABLES -> Variables(debug, features, ready, send)
        Inspector.BROWSER ->
            BrowserPreview(
                debug,
                ready && "browser" in features,
                send,
                "browserInput" in features,
                needsCapture = needsCapture,
            )
    }
}

@Composable private fun Stack(
    debug: DebugSnapshot?,
    threads: Boolean,
    ready: Boolean,
    send: (DebugRequest) -> Unit,
) {
    if (debug == null || !debug.paused) {
        Caption("Pause the program to inspect the stack.")
        return
    }
    // Server runtimes can report dozens of threads. Keep the paused frame visible.
    var showThreads by remember(debug.threadId) { mutableStateOf(false) }
    val compact = debug.threads.size > 4
    LazyColumn {
        if (threads && debug.threads.isNotEmpty()) {
            item {
                if (compact) {
                    TextButton(onClick = { showThreads = !showThreads }) {
                        Text(if (showThreads) "Hide threads" else "Show ${debug.threads.size} threads")
                    }
                } else {
                    Caption("Threads")
                }
            }
            items(if (compact && !showThreads) emptyList() else debug.threads) { thread ->
                FilterChip(
                    thread.id == debug.threadId,
                    { send(DebugRequest(DebugAction.THREAD, threadId = thread.id)) },
                    label = { Text(thread.name) },
                    enabled = ready && thread.id >= 0,
                )
            }
            item { Caption("Stack frames") }
        }
        if (debug.frames.isEmpty()) item { Caption("No stack frames reported.") }
        items(debug.frames) { frame ->
            val id = frame.id
            val selected = id != null && id == debug.frameId
            val background = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .background(background, MaterialTheme.shapes.small)
                    .clickable(enabled = ready && id != null && id >= 0, onClickLabel = "Inspect frame") {
                        send(DebugRequest(DebugAction.FRAME, frameId = id))
                    }.padding(8.dp),
            ) {
                Text(frame.name, style = MaterialTheme.typography.titleSmall)
                Caption(frame.path + " · Line " + frame.line)
            }
        }
    }
}

@Composable private fun Variables(
    debug: DebugSnapshot?,
    features: List<String>,
    ready: Boolean,
    send: (DebugRequest) -> Unit,
) {
    if (debug == null || !debug.paused) {
        Caption("Pause the program to inspect variables.")
        return
    }
    val focus = LocalFocusManager.current
    var expression by remember(debug.path) { mutableStateOf("") }
    val groups = listOf("Inspector" to debug.expanded, "Watches" to debug.watches, "Locals" to debug.variables)
    LazyColumn {
        if ("watches" in features) {
            item {
                OutlinedTextField(
                    expression,
                    { if (it.length <= 120) expression = it },
                    Modifier.fillMaxWidth(),
                    label = { Text("Variable path") },
                    singleLine = true,
                    placeholder = { Text("cart.total") },
                    trailingIcon = {
                        TextButton(
                            {
                                focus.clearFocus()
                                send(DebugRequest(DebugAction.WATCH, expression = expression.trim()))
                                expression = ""
                            },
                            enabled = ready && DebugRequest.validWatch(expression.trim()),
                        ) { Text("Watch") }
                    },
                )
            }
        }
        if (debug.runtime == "dotnet-release" && debug.variables.isEmpty()) {
            item {
                Caption(
                    "No locals are available for this frame. Release builds can optimize variables away. " +
                        "Inspect the stack or restart with .NET Debug to see more detail.",
                )
            }
        } else if (groups.all { it.second.isEmpty() }) {
            item { Caption("No variables reported.") }
        }
        for ((label, values) in groups) {
            if (values.isNotEmpty()) {
                item { Caption(label) }
                items(values) { variable ->
                    Variable(variable, ready, "variables" in features, label == "Watches", send)
                }
            }
        }
    }
}

@Composable private fun Variable(
    variable: DebugVariable,
    ready: Boolean,
    expandable: Boolean,
    watch: Boolean,
    send: (DebugRequest) -> Unit,
) {
    val reference = variable.reference
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(variable.name, style = MaterialTheme.typography.titleSmall)
            SelectionContainer { Text(variable.value, fontFamily = FontFamily.Monospace) }
        }
        if (watch && DebugRequest.validWatch(variable.name)) {
            TextButton({ send(DebugRequest(DebugAction.WATCH, expression = variable.name)) }, enabled = ready) {
                Text("Remove")
            }
        }
        if (expandable && reference != null && reference > 0) {
            TextButton({ send(DebugRequest(DebugAction.EXPAND, reference = reference)) }, enabled = ready) {
                Text("Inspect")
            }
        }
    }
}

@Composable private fun SourceView(
    lines: List<String>?,
    sourceReady: Boolean,
    paused: Int?,
    points: Set<Int>,
    choose: (Int) -> Unit,
) {
    if (lines == null || !sourceReady) {
        Caption(if (sourceReady) "Loading source…" else "Enter a supported repository path to see its source.")
        return
    }
    if (lines.isEmpty()) {
        Caption("Source unavailable for this snapshot. Enter the breakpoint line above.")
        return
    }
    Caption("Tap a source line to select it.")
    val list = rememberLazyListState()
    LaunchedEffect(lines, paused) {
        if (paused != null && paused in 1..lines.size) list.scrollToItem((paused - 3).coerceAtLeast(0))
    }
    val colors = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxWidth(), state = list) {
        itemsIndexed(lines) { index, content ->
            val number = index + 1
            val fill = if (paused == number) colors.primaryContainer else colors.surfaceContainer
            val marker =
                if (number in points) {
                    "● "
                } else if (paused == number) {
                    "▶ "
                } else {
                    "  "
                }
            Text(
                marker + number + "  " + content,
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .background(fill)
                    .clickable { choose(number) }
                    .horizontalScroll(rememberScrollState())
                    .padding(8.dp),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}
