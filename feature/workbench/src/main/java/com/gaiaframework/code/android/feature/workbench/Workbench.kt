package com.gaiaframework.code.android.feature.workbench

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.designsystem.Confirm
import com.gaiaframework.code.android.core.designsystem.GaiaMark
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.core.model.Shell
import com.gaiaframework.code.android.feature.editor.browser.SharedBrowser
import com.gaiaframework.code.android.feature.editor.files.Files
import com.gaiaframework.code.android.feature.editor.preview.BrowserRefresh
import com.gaiaframework.code.android.feature.editor.preview.LiveApp
import com.gaiaframework.code.android.feature.editor.tools.Terminal
import com.gaiaframework.code.android.feature.review.Changes
import com.gaiaframework.code.android.feature.review.CheckStatusCard
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.speech.SpeechState
import com.gaiaframework.code.android.feature.tasks.Task
import com.gaiaframework.code.android.feature.tasks.activity.SessionActivity
import com.gaiaframework.code.android.feature.tasks.agents.AgentDestination
import com.gaiaframework.code.android.feature.tasks.composer.Start
import com.gaiaframework.code.android.feature.tasks.projects.EmptySessions
import com.gaiaframework.code.android.feature.tasks.projects.HostedChecks
import com.gaiaframework.code.android.feature.tasks.projects.LinkedTasksDialog
import com.gaiaframework.code.android.feature.tasks.projects.Navigation
import com.gaiaframework.code.android.feature.tasks.projects.Routines
import com.gaiaframework.code.android.feature.tasks.projects.WorkflowDialog
import com.gaiaframework.code.android.feature.tasks.questions.Questions
import com.gaiaframework.code.android.feature.tasks.repositories.GitHubRepositories
import com.gaiaframework.code.android.feature.tasks.speech.CallBar
import com.gaiaframework.code.android.feature.tasks.speech.NewTaskConversation
import com.gaiaframework.code.android.feature.workbench.speech.ConfirmVoiceCall
import com.gaiaframework.code.android.feature.workbench.speech.SpeechSettings
import com.gaiaframework.code.canInspectCi
import kotlinx.coroutines.delay
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable fun Workbench(
    ui: WorkbenchState,
    model: WorkbenchViewModel,
    disconnect: () -> Unit,
) {
    val selected = ui.selected
    val speech = model.speech
    val audio = speech?.state?.collectAsStateWithLifecycle()?.value
    AgentDestination(model.tasks.agents) {
        if (audio?.active == true) CallBar(audio, speech)
    }
    var settings by remember { mutableStateOf(false) }
    var voice by remember(selected?.id, selected?.targetId, selected?.host, ui.panel, ui.newTask?.targetId) { mutableStateOf(false) }
    val voiceEnabled =
        ui.newTask?.let { !it.textOnly && it.accessMode != "full" } ?: (selected?.chatOnly != true && selected?.accessMode != "full")
    val call: (@Composable () -> Unit)? =
        if (speech != null && audio?.callingChoice != null && !audio.active && voiceEnabled) {
            {
                Tool(Icons.Outlined.Headphones, "Voice calls") {
                    speech.stopPlayback()
                    speech.dismissProblem()
                    voice = true
                }
            }
        } else {
            null
        }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        voice = false
        speech?.leave()
    }
    DisposableEffect(speech) { onDispose { speech?.leave() } }
    val navigationState = rememberLazyListState()
    var exit by remember { mutableStateOf(false) }
    var closeShell by remember(selected?.id, ui.shell?.id) { mutableStateOf(false) }
    var closingTab by remember(selected?.id, ui.shell?.id) { mutableStateOf(false) }
    var expanded by remember(selected?.id) { mutableStateOf(false) }
    if (ui.panel == Panel.TASK) {
        LaunchedEffect(Unit) { expanded = false }
    }
    var discard by remember { mutableStateOf(false) }
    val waiting = ui.newTask != null && audio?.active == true
    VoiceTaskEffects(ui, model, audio) { voice = false }
    val shell = ui.shell != null && ui.panel == Panel.TERMINAL
    val visible = ui.visibleShell
    val refresh =
        remember(selected?.id, ui.panel, visible?.id, visible?.debug?.state, ui.error) { BrowserRefresh() }
    val automatic = if (refresh.active && !exit && !discard && !closeShell) ui.refreshableBrowser else null
    WorkbenchPolling(ui, model, audio, refresh, automatic)

    fun back() {
        when {
            ui.busy -> return
            ui.panel == Panel.FILES && ui.pendingDraft != null -> model.editor.leaveRecovery()
            ui.dirty && ui.panel != Panel.FILES -> model.editor.panel(Panel.FILES)
            ui.dirty && !ui.activeDirty -> model.editor.open(ui.parked.keys.last())
            ui.activeDirty -> discard = true
            shell -> closeShell = true
            ui.shell != null -> model.editor.panel(Panel.TERMINAL)
            ui.panel != Panel.TASK -> model.editor.panel(Panel.TASK)
            else -> model.navigation.selectId(null)
        }
    }
    BackHandler(selected != null) { back() }
    BackHandler(waiting) { speech?.hangUp() }
    Column(Modifier.fillMaxSize()) {
        WorkbenchHeader(ui, model, audio, waiting, ::back, { settings = true }, { exit = true })
        WorkbenchNotices(ui, model, audio, showAudioProblem = !voice && !settings)
        WorkbenchLayout(
            ui,
            model,
            audio,
            navigationState,
            refresh,
            call,
            expanded,
            toggle = { expanded = !expanded },
            close = {
                if (ui.shell != null && ui.panel in setOf(Panel.TERMINAL, Panel.LIVE)) {
                    closingTab = true
                    closeShell = true
                } else {
                    model.editor.closePanel()
                }
            },
        )
    }
    val destination = audio?.created
    if (speech != null && audio != null) {
        if (settings) {
            val repositories: (() -> Unit)? =
                if (ui.access?.managedRepositories == true) {
                    { model.tasks.repositories.open(imported = true) }
                } else {
                    null
                }
            SpeechSettings(ui.server, audio, speech, repositories, ui.trusted, model.pairing.expiresAt, { settings = false }) {
                settings = false
                exit = true
            }
        }
        if (voice && !audio.active && (selected != null || ui.newTask != null)) {
            ConfirmVoiceCall(ui, audio, speech) {
                voice = false
                speech.dismissProblem()
                if (ui.newTask != null) speech.leave()
            }
        }
    }
    TaskDialogs(ui, model)
    if (!voice && !waiting && (destination == null || ui.error != null)) {
        ui.newTask?.let {
            val canCall = audio?.callingChoice != null
            Start(
                requireNotNull(ui.access),
                model.tasks,
                it,
                ui.busy,
                ui.error ?: audio?.problem,
                call.takeIf { canCall },
                ui.upload,
                ui.server,
            )
        }
    }
    ui.repositories?.let { GitHubRepositories(it, ui, model.tasks) }
    if (exit) {
        SignOutConfirmation(ui.trusted, { exit = false }, disconnect)
    }
    if (closeShell) {
        CloseTerminal(
            ui,
            dismiss = {
                closeShell = false
                closingTab = false
            },
            close = {
                closeShell = false
                model.editor.terminal("close", returnToTask = !closingTab, closePanel = closingTab)
                closingTab = false
            },
        )
    }
    if (discard) {
        Confirm("Discard file edits?", ui.opened?.path.orEmpty(), "Discard", { discard = false }) {
            model.editor.discard()
            discard = false
        }
    }
}

@Composable
private fun VoiceTaskEffects(
    ui: WorkbenchState,
    model: WorkbenchViewModel,
    audio: SpeechState?,
    dismissVoice: () -> Unit,
) {
    val selected = ui.selected
    val speech = model.speech
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val canShowCalls = selected != null && ui.newTask == null && ui.panel == Panel.TASK && audio?.catalog != null && audio.historyEnabled
    LaunchedEffect(lifecycle, selected?.id, selected?.targetId, selected?.host, canShowCalls) {
        if (canShowCalls && speech != null) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                speech.loadHistory(automatic = true)
            }
        }
    }
    LaunchedEffect(audio?.active) {
        if (audio?.active == true) dismissVoice()
    }
    val destination = audio?.created
    LaunchedEffect(destination, ui.newTask?.targetId, ui.busy, ui.error) {
        if (destination != null && ui.newTask != null && !ui.busy && ui.error == null) {
            model.navigation.openVoiceTask(destination)
        }
    }
}

@Composable
private fun WorkbenchPolling(
    ui: WorkbenchState,
    model: WorkbenchViewModel,
    audio: SpeechState?,
    refresh: BrowserRefresh,
    automatic: Shell?,
) {
    val selected = ui.selected
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val visible = ui.visibleShell
    // Each gesture returns a new frame. Avoid re-downloading a stationary JPEG every second.
    val pollDelay =
        when {
            ui.reconnecting -> 5_000L
            automatic != null -> 4_000L
            ui.panel == Panel.LIVE && visible?.idleTimeoutSeconds != null && visible.debug?.state != "starting" ->
                (requireNotNull(visible.idleTimeoutSeconds) * 500L).coerceIn(1_000L, 60_000L)
            ui.panel == Panel.LIVE && visible?.debug?.state == "running" -> 15_000L
            visible != null -> 1_000L
            audio?.active == true && ui.newTask == null -> 3_000L
            selected?.active == true || selected?.compaction?.state == "compacting" -> 3_000L
            selected == null && ui.sessions.any { it.active } -> 5_000L
            else -> 15_000L
        }
    var wasCalling by remember(selected?.id) { mutableStateOf(false) }
    LaunchedEffect(audio?.active, selected?.id) {
        val inCall = audio?.active == true && ui.newTask == null
        val ended = wasCalling && !inCall
        wasCalling = inCall
        if (ended && selected != null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            model.navigation.poll(forceDetail = true)
        }
    }
    LaunchedEffect(selected?.id, pollDelay, automatic?.sequence, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                model.pairing.visible()
                delay(pollDelay)
                if (automatic == null) {
                    model.navigation.poll()
                } else if (refresh.active) {
                    model.editor.debugger.refreshBrowser(automatic)
                }
            }
        }
    }
}

@Composable
private fun WorkbenchHeader(
    ui: WorkbenchState,
    model: WorkbenchViewModel,
    audio: SpeechState?,
    waiting: Boolean,
    back: () -> Unit,
    settings: () -> Unit,
    exit: () -> Unit,
) {
    val selected = ui.selected
    val speech = model.speech
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (selected != null && !waiting) {
            Tool(Icons.AutoMirrored.Outlined.ArrowBack, "Back", !ui.busy) { back() }
        } else {
            GaiaMark(Modifier.padding(horizontal = 8.dp).size(28.dp))
        }
        Text(
            if (waiting) "New task" else selected?.title ?: "GAIA Code",
            Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium,
        )
        if (ui.supportsLinks && !waiting) {
            Tool(Icons.AutoMirrored.Outlined.CompareArrows, "Linked tasks", ui.canLink) { model.linked.open() }
        }
        if (!waiting) Tool(Icons.Outlined.Refresh, "Refresh", !ui.busy) { model.navigation.refresh() }
        if (speech != null) {
            if (audio?.reading != null || audio?.replaying != null) {
                Tool(Icons.Outlined.StopCircle, "Stop audio", click = speech::stopPlayback)
            }
            Tool(Icons.Outlined.Settings, "Settings") { settings() }
        } else {
            val signOut = if (ui.trusted) "Sign out and forget this device" else "Disconnect"
            Tool(Icons.AutoMirrored.Outlined.Logout, signOut) { exit() }
        }
    }
    Box(Modifier.fillMaxWidth().height(4.dp)) {
        if (ui.busy && ui.repositories == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun WorkbenchNotices(
    ui: WorkbenchState,
    model: WorkbenchViewModel,
    audio: SpeechState?,
    showAudioProblem: Boolean,
) {
    val speech = model.speech
    CheckoutNotice(ui)
    if (speech != null && audio?.problem != null && showAudioProblem && ui.selected != null) {
        Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                audio.problem.orEmpty(),
                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Tool(Icons.Outlined.Close, "Dismiss audio message") { speech.dismissProblem() }
        }
    }
    if (ui.reconnecting && ui.error == null) {
        Text(
            "Reconnecting… Showing the last update.",
            Modifier.padding(horizontal = 14.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    ui.pairingEnds?.let { end ->
        val format = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())
        Text(
            "Pair again after ${format.format(end)}. Server tasks keep running. Save any local edits.",
            Modifier.padding(horizontal = 14.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (ui.recovered.isNotEmpty() && ui.interactive && ui.panel != Panel.FILES) {
        androidx.compose.material3.TextButton(
            onClick = { model.editor.reviewDraft(ui.recovered.first().path) },
            enabled = !ui.busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Review unsaved file edits") }
    }
    ui.error?.let { message ->
        Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                message,
                Modifier
                    .weight(1f)
                    .heightIn(max = 88.dp)
                    .verticalScroll(rememberScrollState())
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
            Tool(Icons.Outlined.Close, "Dismiss") { model.navigation.dismiss() }
        }
    }
}

@Composable
private fun ColumnScope.WorkbenchLayout(
    ui: WorkbenchState,
    model: WorkbenchViewModel,
    audio: SpeechState?,
    navigationState: LazyListState,
    refresh: BrowserRefresh,
    call: (@Composable () -> Unit)?,
    expanded: Boolean,
    toggle: () -> Unit,
    close: () -> Unit,
) {
    val selected = ui.selected
    val speech = model.speech
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        if (ui.newTask != null && audio?.active == true && speech != null) {
            val targetId = requireNotNull(ui.newTask).targetId
            val target = ui.access?.targets?.find { it.id == targetId }
            NewTaskConversation(target?.name ?: "New task", audio, speech)
            return@BoxWithConstraints
        }
        val tool = selected != null && ui.panel != Panel.TASK
        val extra = (LocalDensity.current.fontScale - 1f).coerceIn(0f, 1f)
        val canSplit = maxWidth >= 840.dp + 160.dp * extra && maxHeight >= 312.dp
        val split = canSplit && tool && !expanded
        val wide =
            maxHeight >= 312.dp &&
                if (tool) canSplit && maxWidth >= 1220.dp + 180.dp * extra && !expanded else maxWidth >= 800.dp + 80.dp * extra
        Row(Modifier.fillMaxSize()) {
            if (wide || selected == null) {
                if (wide && selected != null) SidebarPolling(model)
                val navigation = if (wide) Modifier.width(300.dp + 36.dp * extra) else Modifier.weight(1f)
                Column(
                    navigation
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Navigation(ui, model.navigation, navigationState, model.tasks, wide)
                }
            }
            if (selected != null) {
                key(selected.id, selected.targetId, selected.host) {
                    SelectedWorkspace(ui, model, audio, selected, refresh, call, split, expanded, if (canSplit) toggle else null, close)
                }
            } else if (wide) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    if (ui.sessions.isEmpty()) {
                        if (!ui.busy) EmptySessions(ui)
                    } else {
                        Text("Choose a task to open its workspace.", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarPolling(model: WorkbenchViewModel) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(5_000L)
                model.navigation.pollSidebar()
            }
        }
    }
}

@Composable
private fun RowScope.SelectedWorkspace(
    ui: WorkbenchState,
    model: WorkbenchViewModel,
    audio: SpeechState?,
    selected: CodeSession,
    refresh: BrowserRefresh,
    call: (@Composable () -> Unit)?,
    split: Boolean,
    expanded: Boolean,
    toggle: (() -> Unit)?,
    close: () -> Unit,
) {
    val speech = model.speech
    val tool = ui.panel != Panel.TASK
    val transcript = rememberLazyListState(if (selected.turnCount > 1) selected.turnCount else 0)
    val tabs: @Composable () -> Unit = {
        WorkspaceTabs(ui, model.editor::panel, close = close, expanded = expanded, toggle = toggle)
    }
    Column(Modifier.weight(1f)) {
        if (!split) tabs()
        if (audio?.active == true && speech != null) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                CallBar(audio, speech)
            }
        }
        SessionActivity(ui, conversationVisible = split) { model.editor.panel(Panel.TASK) }
        Row(Modifier.weight(1f)) {
            if (!tool || split) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 760.dp).fillMaxSize().padding(horizontal = 16.dp)) {
                        Task(
                            ui,
                            model.tasks,
                            model.review,
                            model.editor::panel,
                            selected,
                            model.navigation,
                            speech,
                            call,
                            transcript,
                        )
                    }
                }
            }
            if (split) VerticalDivider()
            if (tool) {
                Column(Modifier.weight(1.1f).fillMaxHeight()) {
                    if (split) tabs()
                    val side = ui.panel == Panel.SIDE
                    Box(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .then(if (side) Modifier.widthIn(max = 760.dp) else Modifier)
                            .fillMaxSize()
                            .padding(horizontal = if (side) 16.dp else 12.dp, vertical = 6.dp),
                    ) {
                        WorkspaceTool(ui, model, selected, refresh)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkspaceTool(
    ui: WorkbenchState,
    model: WorkbenchViewModel,
    selected: CodeSession,
    refresh: BrowserRefresh,
) {
    when (ui.panel) {
        Panel.TASK -> Unit
        Panel.CHANGES -> Changes(ui, model.review, selected) { model.tasks.inspectCi(true) }
        Panel.CHECKS -> {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CheckStatusCard(ui, selected, model.review, showOutput = true)
                if (selected.canInspectCi(ui.access)) {
                    TextButton({ model.tasks.inspectCi(true) }, enabled = !ui.busy) {
                        Text("GitHub checks")
                    }
                }
            }
        }
        Panel.FILES -> Files(ui, model.editor)
        Panel.TERMINAL -> Terminal(ui, model.editor)
        Panel.LIVE -> LiveApp(ui, model.editor, refresh)
        Panel.BROWSER ->
            SharedBrowser(selected.id, model.editor.browser, ui.workspacePreviewBlocker)
        Panel.SIDE -> Questions(ui, model.tasks)
    }
}

@Composable
private fun TaskDialogs(
    ui: WorkbenchState,
    model: WorkbenchViewModel,
) {
    val selected = ui.selected
    val catalog = ui.catalog
    val access = ui.access
    if (catalog != null && access != null) {
        val workflow = ui.workflow
        if (workflow != null && access.workflows) {
            WorkflowDialog(workflow, catalog, access, ui.busy, ui.error, model.tasks.workflows)
        } else {
            Routines(
                catalog,
                access,
                ui.busy,
                { model.tasks.catalog(false) },
                model.tasks::runRoutine,
                model.tasks::openRun,
                model.tasks.workflows::show,
            )
        }
    }
    ui.linked?.let { LinkedTasksDialog(ui, it, model.linked) }
    ui.hosted?.let { HostedChecks(it, selected?.commitSha, model.tasks::inspectCi) }
}

@Composable
private fun CloseTerminal(
    ui: WorkbenchState,
    dismiss: () -> Unit,
    close: () -> Unit,
) {
    val title = if (ui.debugOnly) "Close snapshot?" else "Close terminal?"
    Confirm(
        title,
        "The isolated copy and its changes will be discarded. Any active debugger will stop.",
        "Close and return",
        dismiss,
        close,
    )
}

@Composable
private fun SignOutConfirmation(
    trusted: Boolean,
    dismiss: () -> Unit,
    disconnect: () -> Unit,
) {
    val detail = "This revokes the pairing and removes local drafts."
    val title = if (trusted) "Sign out and forget this device?" else "Disconnect from GAIA Code?"
    Confirm(title, "$detail Server tasks will continue.", if (trusted) "Sign out" else "Disconnect", dismiss, disconnect)
}
