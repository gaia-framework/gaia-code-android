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
import androidx.compose.runtime.MutableState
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
import com.gaiaframework.code.DebugPoint
import com.gaiaframework.code.DebugRequest
import com.gaiaframework.code.DebugRuntime
import com.gaiaframework.code.DebugSnapshot
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.model.Shell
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
    val launch = rememberLaunch(ui, actions, lease, initial)
    OutlinedButton({ open = true }, enabled = ui.canDebug) { Text("Debugger") }
    if (!open) return

    DebugSession(ui, actions, lease, launch, focused, { focused = it }, { open = false })
}

/** Runtime selection follows the host. Pending edits and source choices belong to the lease. */
private class LaunchEditor(
    runtime: MutableState<DebugRuntime>,
    mode: MutableState<String?>,
    script: MutableState<String>,
    initialSource: MutableState<String>,
    pending: MutableState<Set<Int>>,
    pendingConditions: MutableState<Map<Int, String>>,
    edited: MutableState<Boolean>,
) {
    var runtime by runtime
    var mode by mode
    var script by script
    var initialSource by initialSource
    var pending by pending
    var pendingConditions by pendingConditions
    var edited by edited

    fun selectRuntime(next: DebugRuntime) {
        edited = true
        runtime = next
        if (!next.valid(script)) script = ""
        mode = next.modes.firstOrNull()
        initialSource = ""
        pending = emptySet()
        pendingConditions = emptyMap()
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
}

@Composable
private fun rememberLaunch(
    ui: WorkbenchState,
    actions: DebugActions,
    lease: Shell,
    initial: DebugRuntime,
): LaunchEditor {
    val debug = lease.debug
    val runtimes = lease.runtimes
    val runtimeState = remember(lease.id, debug?.runtime) { mutableStateOf(initial) }
    val runtime = runtimeState.value
    val modeState = remember(lease.id) { mutableStateOf(runtime.modes.firstOrNull()) }
    val scriptState =
        remember(lease.id) {
            mutableStateOf(
                debug?.path?.takeIf(runtime::valid) ?: ui.opened
                    ?.path
                    ?.takeIf(runtime::valid)
                    .orEmpty(),
            )
        }
    val initialSourceState = remember(lease.id) { mutableStateOf("") }
    val pendingState = remember(lease.id) { mutableStateOf(emptySet<Int>()) }
    val pendingConditionsState = remember(lease.id) { mutableStateOf(emptyMap<Int, String>()) }
    val editedState = remember(lease.id) { mutableStateOf(false) }
    val launch = LaunchEditor(runtimeState, modeState, scriptState, initialSourceState, pendingState, pendingConditionsState, editedState)
    LaunchedEffect(lease.id) {
        val saved = actions.savedLaunch() ?: return@LaunchedEffect
        if (launch.edited || debug != null) return@LaunchedEffect
        val match = runtimes.find { it.id == saved.runtime && it.valid(saved.path) } ?: return@LaunchedEffect
        val savedSource = saved.breakpointPath.orEmpty()
        if (savedSource.isNotEmpty() && !match.validSource(saved.path, savedSource)) return@LaunchedEffect
        launch.initialSource = savedSource
        launch.runtime = match
        launch.script = saved.path
        launch.mode = saved.mode?.takeIf { it in match.modes } ?: match.modes.firstOrNull()
        launch.pending =
            saved.lines
                .filter { it in 1..DebugRequest.MAX_LINE }
                .take(DebugRequest.MAX_BREAKPOINTS)
                .toSet()
    }
    return launch
}

@Composable
private fun DebugSession(
    ui: WorkbenchState,
    actions: DebugActions,
    lease: Shell,
    launch: LaunchEditor,
    focused: Boolean,
    focus: (Boolean) -> Unit,
    close: () -> Unit,
) {
    val debug = lease.debug
    val active = debug?.active == true
    val runtime = launch.runtime
    val script = launch.script
    val ready = !ui.busy && ui.canDebug
    val framePath = debug?.selectedFrame?.path?.takeIf(DebugRuntime::safePath)
    val pausedLine = debug?.sourceLine
    val projectEntry = runtime.initialSources(script).isNotEmpty()
    val sourceFile = launch.initialSource.trim().takeIf { projectEntry && it.isNotEmpty() }
    val validSource = sourceFile == null || runtime.validSource(script, sourceFile)
    val location = framePath ?: sourceFile ?: script
    var file by remember(lease.id, location, active) { mutableStateOf(location) }
    val path = if (active) file else sourceFile ?: script
    val sourceMatches = lease.revision == ui.selected?.review?.revision && ui.verified
    var source by remember(lease.id, path, sourceMatches) { mutableStateOf<List<String>?>(null) }
    var line by remember(lease.id, path) { mutableStateOf("") }
    val verified = debug?.points?.filter { it.path == path }.orEmpty()
    val conditions =
        if (active) {
            verified
                .mapNotNull { point ->
                    point.condition?.let { point.line to it }
                }.toMap()
        } else {
            launch.pendingConditions
        }
    val points =
        when {
            !active -> launch.pending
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
    val send: (DebugRequest) -> Unit = { request -> actions.send(lease, request) }

    fun update(
        next: Set<Int>,
        condition: String,
    ) {
        val nextConditions = conditions.filter { (n, value) -> n in next && DebugRequest.validCondition(value) }.toMutableMap()
        if (condition.isNotEmpty()) line.toIntOrNull()?.let { nextConditions[it] = condition }
        if (!active) {
            launch.edited = true
            launch.pending = next
            launch.pendingConditions = nextConditions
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

    DebugWorkspace(
        lease,
        focused,
        close,
        heading = {
            DebugHeader(active, focused, { focus(!focused) }, close)
            DebugStatus(lease, runtime, framePath, sourceMatches, ui.error)
        },
        controls = { wide, editingPoints ->
            val showPoints = !active || wide || editingPoints.value
            DebugOptions(active) {
                if (!active) {
                    LaunchSettings(launch, lease, actions, ready, sourceMatches)
                } else {
                    RunningDebugger(lease, runtime, ready, send, wide, points, editingPoints)
                    if (showPoints && lease.adapters != null) {
                        BreakpointFile(debug.points.orEmpty(), file, location) { file = it }
                    }
                }
                if (!active && projectEntry) {
                    InitialSource(launch, lease, actions, ready, sourceMatches, validSource)
                }
                if (showPoints) {
                    Breakpoints(
                        line,
                        { line = it },
                        points,
                        ready && canEditBreakpoints(debug, path, validSource),
                        "conditional" in runtime.features,
                        ::update,
                    )
                    conditions.forEach { (number, condition) -> Caption("Line $number · $condition") }
                }
                if (!active) StartDebugger(launch, lease, points, conditions, sourceFile, ready && validSource, send)
            }
        },
        inspector = { editingPoints ->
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
                editingPoints.value = true
                focus(false)
            }
        },
    )
}

@Composable
private fun DebugWorkspace(
    lease: Shell,
    focused: Boolean,
    close: () -> Unit,
    heading: @Composable () -> Unit,
    controls: @Composable (Boolean, MutableState<Boolean>) -> Unit,
    inspector: @Composable (MutableState<Boolean>) -> Unit,
) {
    val active = lease.debug?.active == true
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 1180.dp).fillMaxSize()) {
            BoxWithConstraints(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 14.dp)) {
                val wide = maxWidth >= 720.dp
                val editingPoints = remember(lease.id, active) { mutableStateOf(false) }
                Column {
                    heading()
                    if (wide) {
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (!focused) Column(Modifier.weight(0.85f)) { controls(wide, editingPoints) }
                            Column(Modifier.weight(1.15f)) { inspector(editingPoints) }
                        }
                    } else {
                        val controlLimit = this@BoxWithConstraints.maxHeight * (if (active) 0.46f else 0.55f)
                        if (!focused) {
                            Column(Modifier.heightIn(max = controlLimit)) { controls(wide, editingPoints) }
                            HorizontalDivider()
                        }
                        Column(Modifier.weight(1f)) { inspector(editingPoints) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DebugHeader(
    active: Boolean,
    focused: Boolean,
    toggle: () -> Unit,
    close: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Debugger", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (active) {
            IconButton(toggle) {
                Icon(
                    if (focused) Icons.Outlined.CloseFullscreen else Icons.Outlined.OpenInFull,
                    if (focused) "Show debugger controls" else "Expand inspector",
                )
            }
        }
        TextButton(close) { Text("Back to terminal") }
    }
}

@Composable
private fun DebugStatus(
    lease: Shell,
    runtime: DebugRuntime,
    framePath: String?,
    sourceMatches: Boolean,
    error: String?,
) {
    val debug = lease.debug
    val pausedLine = debug?.sourceLine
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
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun DebugOptions(
    active: Boolean,
    content: @Composable () -> Unit,
) {
    val focus = LocalFocusManager.current
    val scroll = rememberScrollState()
    LaunchedEffect(active) {
        focus.clearFocus()
        scroll.scrollTo(0)
    }
    Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        content()
    }
}

@Composable
private fun LaunchSettings(
    launch: LaunchEditor,
    lease: Shell,
    actions: DebugActions,
    ready: Boolean,
    sourceMatches: Boolean,
) {
    LaunchOptions(
        lease.runtimes,
        launch.runtime,
        ready,
        launch.script,
        launch.mode,
        launch::selectRuntime,
        launch::selectEntry,
        {
            launch.edited = true
            launch.mode = it
        },
    )
    if (sourceMatches) {
        DebugFilePicker(launch.runtime, lease, actions, ready, select = launch::selectEntry)
    }
}

@Composable
private fun PointToggle(
    points: Set<Int>,
    editing: MutableState<Boolean>,
) {
    FilterChip(
        editing.value,
        { editing.value = !editing.value },
        label = { Text(if (points.isEmpty()) "Breakpoints" else "Breakpoints · ${points.size}") },
    )
}

@Composable
private fun BreakpointFile(
    points: List<DebugPoint>,
    file: String,
    location: String,
    choose: (String) -> Unit,
) {
    BreakpointFiles(points, file, choose)
    OutlinedTextField(
        file,
        { if (it.length <= 511) choose(it) },
        Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text("Breakpoint file") },
        keyboardOptions =
            KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
            ),
        trailingIcon = {
            if (file != location) TextButton({ choose(location) }) { Text("Current") }
        },
    )
}

@Composable
private fun InitialSource(
    launch: LaunchEditor,
    lease: Shell,
    actions: DebugActions,
    ready: Boolean,
    sourceMatches: Boolean,
    validSource: Boolean,
) {
    val runtime = launch.runtime
    val script = launch.script
    OutlinedTextField(
        launch.initialSource,
        launch::selectSource,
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
        DebugFilePicker(runtime, lease, actions, ready, script, launch::selectSource)
    }
}

@Composable
private fun StartDebugger(
    launch: LaunchEditor,
    lease: Shell,
    points: Set<Int>,
    conditions: Map<Int, String>,
    sourceFile: String?,
    ready: Boolean,
    send: (DebugRequest) -> Unit,
) {
    Button(
        {
            launch.edited = true
            send(
                DebugRequest(
                    DebugAction.START,
                    launch.runtime,
                    launch.script,
                    points,
                    launch.mode.takeIf { lease.adapters != null },
                    conditions = conditions,
                    breakpointPath = sourceFile.takeIf { points.isNotEmpty() },
                ),
            )
        },
        enabled = ready && launch.runtime.valid(launch.script) && launch.mode in setOf("run", "test"),
    ) { Text("Start debugger") }
}

@Composable
private fun RunningDebugger(
    lease: Shell,
    runtime: DebugRuntime,
    ready: Boolean,
    send: (DebugRequest) -> Unit,
    wide: Boolean,
    points: Set<Int>,
    editingPoints: MutableState<Boolean>,
) {
    DebugControls(lease, runtime, ready, send) {
        if (!wide) PointToggle(points, editingPoints)
    }
}

private fun canEditBreakpoints(
    debug: DebugSnapshot?,
    path: String,
    validSource: Boolean,
): Boolean {
    if (debug?.active != true) return validSource
    return DebugAction.BREAKPOINTS.available(debug) && DebugRuntime.safePath(path)
}
