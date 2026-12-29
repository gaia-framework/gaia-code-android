package com.gaiaframework.code.android.feature.editor.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.code.DebugAction
import com.gaiaframework.code.DebugRequest
import com.gaiaframework.code.DebugRuntime
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.editor.DebugActions
import kotlinx.coroutines.delay

@Composable internal fun Debugger(
    ui: WorkbenchState,
    actions: DebugActions,
) {
    val lease = ui.shell ?: return
    val debug = lease.debug
    val active = debug?.active == true
    var focused by remember(lease.id, active) { mutableStateOf(false) }
    var open by remember(lease.id) { mutableStateOf(false) }
    val runtimes = lease.runtimes
    if (runtimes.isEmpty() && !active) return
    val initial = runtimes.find { it.id == debug?.runtime } ?: runtimes.firstOrNull() ?: return
    var runtime by remember(lease.id, debug?.runtime) { mutableStateOf(initial) }
    var mode by remember(lease.id) { mutableStateOf(runtime.modes.firstOrNull()) }
    var script by remember(lease.id) {
        mutableStateOf(
            debug?.path?.takeIf(runtime::valid) ?: ui.opened
                ?.path
                ?.takeIf(runtime::valid)
                .orEmpty(),
        )
    }
    var initialSource by remember(lease.id) { mutableStateOf("") }
    var pending by remember(lease.id) { mutableStateOf(emptySet<Int>()) }
    var pendingConditions by remember(lease.id) { mutableStateOf(emptyMap<Int, String>()) }
    var edited by remember(lease.id) { mutableStateOf(false) }

    LaunchedEffect(lease.id) {
        val saved = actions.savedLaunch() ?: return@LaunchedEffect
        if (edited || debug != null) return@LaunchedEffect
        val match = runtimes.find { it.id == saved.runtime && it.valid(saved.path) } ?: return@LaunchedEffect
        val savedSource = saved.breakpointPath.orEmpty()
        if (savedSource.isNotEmpty() && !match.validSource(saved.path, savedSource)) return@LaunchedEffect
        initialSource = savedSource
        runtime = match
        script = saved.path
        mode = saved.mode?.takeIf { it in match.modes } ?: match.modes.firstOrNull()
        pending =
            saved.lines
                .filter { it in 1..DebugRequest.MAX_LINE }
                .take(DebugRequest.MAX_BREAKPOINTS)
                .toSet()
    }

    val ready = !ui.busy && ui.canDebug
    OutlinedButton({ open = true }, enabled = ui.canDebug) { Text("Debugger") }
    if (!open) return

    val framePath = debug?.selectedFrame?.path?.takeIf(DebugRuntime::safePath)
    val pausedLine = debug?.sourceLine
    val projectEntry = runtime.initialSources(script).isNotEmpty()
    val sourceFile = initialSource.trim().takeIf { projectEntry && it.isNotEmpty() }
    val validSource = sourceFile == null || runtime.validSource(script, sourceFile)
    val location = framePath ?: sourceFile ?: script
    var file by remember(lease.id, location, active) { mutableStateOf(location) }
    val path = if (active) file else sourceFile ?: script
    val sourceMatches = lease.revision == ui.selected?.review?.revision && ui.verified
    var source by remember(lease.id, path, sourceMatches) { mutableStateOf<List<String>?>(null) }
    var line by remember(lease.id, path) { mutableStateOf("") }
    val verified = debug?.points?.filter { it.path == path }.orEmpty()
    val conditions = if (active) verified.mapNotNull { point -> point.condition?.let { point.line to it } }.toMap() else pendingConditions
    val points =
        when {
            !active -> pending
            debug.points != null -> verified.map { it.line }.toSet()
            path == debug.path -> debug.breakpoints.toSet()
            else -> emptySet()
        }
    val sourceReady = if (active) DebugRuntime.safePath(path) else runtime.valid(script) && validSource && !path.endsWith(".dll")
    LaunchedEffect(lease.id, path, runtime, sourceReady, sourceMatches) {
        if (!sourceReady || !sourceMatches) return@LaunchedEffect
        delay(300)
        source =
            actions
                .source(path)
                ?.content
                ?.lines()
                .orEmpty()
    }

    fun selectEntry(value: String) {
        if (value == script) return
        edited = true
        script = value
        initialSource = ""
        pending = emptySet()
        pendingConditions = emptyMap()
    }

    fun selectSource(value: String) {
        if (value.length > 511 || value == initialSource) return
        edited = true
        initialSource = value
        pending = emptySet()
        pendingConditions = emptyMap()
    }

    val send: (DebugRequest) -> Unit = { request -> actions.send(lease, request) }

    fun update(
        next: Set<Int>,
        condition: String,
    ) {
        val nextConditions = conditions.filter { (n, value) -> n in next && DebugRequest.validCondition(value) }.toMutableMap()
        if (condition.isNotEmpty()) line.toIntOrNull()?.let { nextConditions[it] = condition }
        if (!active) {
            edited = true
            pending = next
            pendingConditions = nextConditions
            return
        }
        send(
            DebugRequest(
                DebugAction.BREAKPOINTS,
                path = path.takeIf { lease.adapters != null },
                lines = next,
                conditions = nextConditions,
            ),
        )
    }

    Dialog({ open = false }, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 1180.dp).fillMaxSize()) {
            BoxWithConstraints(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 14.dp)) {
                val wide = maxWidth >= 720.dp
                var editingPoints by remember(lease.id, active) { mutableStateOf(false) }
                val showPoints = !active || wide || editingPoints
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Debugger", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        if (active) {
                            IconButton({ focused = !focused }) {
                                Icon(
                                    if (focused) Icons.Outlined.CloseFullscreen else Icons.Outlined.OpenInFull,
                                    if (focused) "Show debugger controls" else "Expand inspector",
                                )
                            }
                        }
                        TextButton({ open = false }) { Text("Back to terminal") }
                    }
                    if (debug != null) {
                        val status =
                            if (lease.awaitingInspection) {
                                "Loading stack…"
                            } else if (debug.paused && pausedLine != null) {
                                "Paused at line " + pausedLine
                            } else {
                                debug.state.replaceFirstChar { it.uppercase() }
                            }
                        Text(status, style = MaterialTheme.typography.titleMedium)
                        Caption(listOfNotNull(runtime.label, framePath ?: debug.path, debug.reason).joinToString(" · ").take(140))
                    }
                    if (!sourceMatches) {
                        Caption(
                            "The checkout no longer matches the debug snapshot. Close and reopen the snapshot for current source.",
                        )
                    }
                    ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    val controls: @Composable () -> Unit = {
                        val focus = LocalFocusManager.current
                        val scroll = rememberScrollState()
                        LaunchedEffect(active) {
                            focus.clearFocus()
                            scroll.scrollTo(0)
                        }
                        Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (!active) {
                                LaunchOptions(
                                    runtimes,
                                    runtime,
                                    ready,
                                    script,
                                    mode,
                                    {
                                        edited = true
                                        runtime = it
                                        if (!it.valid(script)) script = ""
                                        mode = it.modes.firstOrNull()
                                        initialSource = ""
                                        pending = emptySet()
                                        pendingConditions = emptyMap()
                                    },
                                    ::selectEntry,
                                    {
                                        edited = true
                                        mode = it
                                    },
                                )
                                if (sourceMatches) {
                                    DebugFilePicker(runtime, lease, actions, ready, select = ::selectEntry)
                                }
                            } else {
                                DebugControls(lease, runtime, ready, send) {
                                    if (!wide) {
                                        FilterChip(
                                            editingPoints,
                                            { editingPoints = !editingPoints },
                                            label = { Text(if (points.isEmpty()) "Breakpoints" else "Breakpoints · ${points.size}") },
                                        )
                                    }
                                }
                                if (showPoints && lease.adapters != null) {
                                    BreakpointFiles(debug.points.orEmpty(), file) { file = it }
                                    OutlinedTextField(
                                        file,
                                        { if (it.length <= 511) file = it },
                                        Modifier.fillMaxWidth(),
                                        singleLine = true,
                                        label = { Text("Breakpoint file") },
                                        keyboardOptions =
                                            KeyboardOptions(
                                                autoCorrectEnabled = false,
                                                keyboardType = KeyboardType.Ascii,
                                            ),
                                        trailingIcon = {
                                            if (file != location) TextButton({ file = location }) { Text("Current") }
                                        },
                                    )
                                }
                            }
                            if (!active && projectEntry) {
                                OutlinedTextField(
                                    initialSource,
                                    ::selectSource,
                                    Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text("Breakpoint file (optional)") },
                                    placeholder = { Text(if (runtime.id == "browser") "src/App.tsx" else "Program.cs") },
                                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                                    isError = !validSource,
                                    supportingText = {
                                        if (!validSource) {
                                            Text(
                                                "Choose a repository file ending in " + runtime.initialSources(script).joinToString(),
                                            )
                                        }
                                    },
                                )
                                if (sourceMatches) {
                                    DebugFilePicker(runtime, lease, actions, ready, script, ::selectSource)
                                }
                            }
                            if (showPoints) {
                                Breakpoints(
                                    line,
                                    { line = it },
                                    points,
                                    ready &&
                                        (active || validSource) &&
                                        (!active || (DebugAction.BREAKPOINTS.available(debug) && DebugRuntime.safePath(path))),
                                    "conditional" in runtime.features,
                                    { next, condition -> update(next, condition) },
                                )
                                if (conditions.isNotEmpty()) {
                                    conditions.forEach { (number, condition) -> Caption("Line $number · $condition") }
                                }
                            }
                            if (!active) {
                                Button(
                                    {
                                        edited = true
                                        send(
                                            DebugRequest(
                                                DebugAction.START,
                                                runtime,
                                                script,
                                                points,
                                                mode.takeIf { lease.adapters != null },
                                                conditions = conditions,
                                                breakpointPath = sourceFile.takeIf { points.isNotEmpty() },
                                            ),
                                        )
                                    },
                                    enabled = ready && validSource && runtime.valid(script) && mode in setOf("run", "test"),
                                ) { Text("Start debugger") }
                            }
                        }
                    }
                    val inspector: @Composable () -> Unit = {
                        val cursor = if (debug?.paused == true && location == path) pausedLine else null
                        DebugInspector(
                            debug,
                            if (sourceMatches) source else emptyList(),
                            sourceReady,
                            points,
                            cursor,
                            runtime.features,
                            ui.browserNeedsCapture,
                            ready,
                            send,
                        ) {
                            line = it.toString()
                            editingPoints = true
                            focused = false
                        }
                    }
                    if (wide) {
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (!focused) Column(Modifier.weight(0.85f)) { controls() }
                            Column(Modifier.weight(1.15f)) { inspector() }
                        }
                    } else {
                        val controlLimit = this@BoxWithConstraints.maxHeight * (if (active) 0.46f else 0.55f)
                        if (!focused) {
                            Column(Modifier.heightIn(max = controlLimit)) { controls() }
                            HorizontalDivider()
                        }
                        Column(Modifier.weight(1f)) { inspector() }
                    }
                }
            }
        }
    }
}
