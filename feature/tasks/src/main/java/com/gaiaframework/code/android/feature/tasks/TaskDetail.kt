package com.gaiaframework.code.android.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.CaptureImage
import com.gaiaframework.code.android.feature.review.diff.PatchView
import com.gaiaframework.code.android.feature.review.reviewedPullRequests
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.TaskActions
import com.gaiaframework.code.android.feature.session.conversation.TurnWindow
import com.gaiaframework.code.android.feature.session.conversation.guidance
import com.gaiaframework.code.android.feature.session.conversation.showsFollowUp
import com.gaiaframework.code.android.feature.session.projects.NavigationActions
import com.gaiaframework.code.android.feature.session.review.ReviewActions
import com.gaiaframework.code.android.feature.session.speech.SpeechActions
import com.gaiaframework.code.android.feature.session.speech.SpeechState
import com.gaiaframework.code.android.feature.tasks.activity.BrowserActivityCard
import com.gaiaframework.code.android.feature.tasks.activity.CallHistoryNavigation
import com.gaiaframework.code.android.feature.tasks.activity.ConversationTurn
import com.gaiaframework.code.android.feature.tasks.activity.DisclosureArrow
import com.gaiaframework.code.android.feature.tasks.activity.HistoryPlaceholder
import com.gaiaframework.code.android.feature.tasks.activity.ObserveTranscript
import com.gaiaframework.code.android.feature.tasks.composer.FollowUpEditor
import com.gaiaframework.code.android.feature.tasks.composer.RepositoryIdentity
import com.gaiaframework.code.android.feature.tasks.composer.TaskComposer
import com.gaiaframework.code.android.feature.tasks.composer.rememberFollowUpEditor
import com.gaiaframework.code.android.feature.tasks.projects.Organize
import com.gaiaframework.code.android.feature.tasks.projects.RelatedTasks
import com.gaiaframework.code.android.feature.tasks.projects.taskMessage
import com.gaiaframework.code.android.feature.tasks.speech.CallBar
import com.gaiaframework.code.android.feature.tasks.speech.CallDisclosure
import com.gaiaframework.code.android.feature.tasks.speech.CallGroup
import com.gaiaframework.code.android.feature.tasks.speech.CallLine
import com.gaiaframework.code.android.feature.tasks.speech.callGroups
import com.gaiaframework.code.android.feature.tasks.speech.callLines
import com.gaiaframework.code.android.feature.tasks.speech.callRows
import com.gaiaframework.code.android.feature.tasks.speech.liveStart
import com.gaiaframework.code.canInspectCi
import com.gaiaframework.code.failureDescription
import com.gaiaframework.code.patches

@Composable fun Task(
    ui: WorkbenchState,
    model: TaskActions,
    review: ReviewActions,
    onPanel: (Panel) -> Unit,
    s: CodeSession,
    navigation: NavigationActions,
    speech: SpeechActions?,
    call: (@Composable () -> Unit)?,
    transcript: LazyListState,
) {
    ui.restore?.takeIf { ui.canRestore }?.let { decision ->
        val stale = decision.task != s
        AlertDialog(
            onDismissRequest = review::cancelRestore,
            title = { Text("Restore checkpoint?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(decision.checkpoint)
                    Text("Restore this snapshot over your retained files. Review these changes before continuing.")
                    if (stale) Text("The checkout changed. Review it again.")
                    if (decision.preview.truncated) Text("This preview is incomplete.")
                    decision.preview.patches().forEach { PatchView(it.copy(lines = it.displayLines())) }
                }
            },
            confirmButton = {
                Button({ review.restore(decision) }, enabled = !stale && !decision.preview.truncated && !ui.busy) { Text("Restore files") }
            },
            dismissButton = { TextButton(review::cancelRestore) { Text("Cancel") } },
        )
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val audio = speech?.state?.collectAsState()?.value
        val inCall = audio?.active == true
        val available = maxHeight
        val editor = rememberFollowUpEditor(s)
        val replying = ui.canAnswer && !editor.later
        Column {
            ObserveTranscript(s, model.turns, transcript)
            TaskTranscript(s, ui, model, navigation, review, onPanel, speech, audio, transcript, editor, Modifier.weight(1f))
            Column(
                Modifier
                    .heightIn(
                        max =
                            available *
                                when {
                                    // Keep the whole question and pager visible when the keyboard shrinks the transcript.
                                    replying && WindowInsets.ime.getBottom(LocalDensity.current) > 0 -> 0.9f
                                    available < 230.dp -> 0.82f
                                    // Allow for the permissions banner, voice instructions and submit button on review.
                                    ui.questionDrafts?.reviewing == true -> 0.85f
                                    ui.questionDrafts != null -> 0.76f
                                    inCall -> 0.5f
                                    replying -> 0.8f
                                    else -> 0.68f
                                },
                    ).padding(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val liveControls: (@Composable () -> Unit)? =
                    if (audio != null && audio.active) {
                        { CallBar(audio, speech) }
                    } else {
                        null
                    }
                if (s.accessMode == "full") {
                    Text("Full access · ${s.host}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
                TaskComposer(s, ui, model, editor, if (inCall) null else call, liveControls)
            }
        }
    }
}

@Composable private fun TaskTranscript(
    s: CodeSession,
    ui: WorkbenchState,
    model: TaskActions,
    navigation: NavigationActions,
    review: ReviewActions,
    onPanel: (Panel) -> Unit,
    speech: SpeechActions?,
    audio: SpeechState?,
    state: LazyListState,
    editor: FollowUpEditor,
    modifier: Modifier,
) {
    val window by model.turns.window.collectAsState()
    val browserActivity by model.browserActivity.collectAsState()
    val showActions = ui.access?.canReview == true && ui.showsFollowUp(editor.deferredQuestionId)
    var turns by remember(s.id) { mutableIntStateOf(s.turnCount) }
    val messages = audio?.messages.orEmpty()
    val start =
        remember(messages, audio?.firstLiveId) {
            messages.liveStart(audio?.firstLiveId)
        }
    val live = audio?.active == true
    val saved = remember(messages, start, live) { if (live) messages.take(start) else messages }
    val recent = remember(messages, start, live) { if (live) messages.drop(start).callLines() else emptyList() }
    val hasHistory = saved.isNotEmpty() || audio?.before != null || audio?.after != null
    var showHistory by remember(s.id, live) { mutableStateOf(false) }
    val calls = remember(saved, showHistory) { if (showHistory) saved.callGroups() else emptyList() }
    var expandedCalls by remember(s.id, audio?.before, audio?.after, live) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(live, recent.lastOrNull()?.key) {
        if (live && !showHistory && !state.isScrollInProgress) {
            state.followCall(s.turnCount, hasHistory, recent.lastIndex)
        }
    }
    LaunchedEffect(s.turnCount) {
        val layout = state.layoutInfo
        val previous = layout.visibleItemsInfo.firstOrNull { it.index == turns }
        val following = previous != null && previous.offset + previous.size <= layout.viewportEndOffset
        if (s.turnCount > turns && following && !state.isScrollInProgress && !live && !showHistory) {
            state.scrollToItem(s.turnCount)
        }
        turns = s.turnCount
    }
    LazyColumn(
        modifier.fillMaxWidth().testTag("conversation-turns"),
        state = state,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = if (audio?.active == true) 10.dp else 4.dp, bottom = 4.dp),
    ) {
        item { TranscriptHeading(s, ui, navigation, onPanel) { model.inspectCi(true) } }
        items(s.turnCount, key = { "turn-$it" }, contentType = { "turn" }) { index ->
            TranscriptTurn(s, ui, model, editor, speech, window, index, showActions)
        }
        if (speech != null && audio != null) {
            val draft = voiceDraftAction(s, ui, model, editor)
            if (hasHistory) {
                item(key = "saved-voice-call-history") {
                    CallDisclosure(showHistory) {
                        if (showHistory) speech.stopHiddenReplay { clip -> saved.any { it.id == clip } }
                        showHistory = !showHistory
                    }
                }
            }
            if (showHistory && !live && (audio.before != null || audio.after != null)) {
                item(key = "saved-voice-page-controls") { CallHistoryNavigation(audio, speech) }
            }
            voiceMessages(audio, speech, calls, recent, draft, expandedCalls) { key, expanded ->
                expandedCalls = if (expanded) expandedCalls - key else expandedCalls + key
            }
        }
        if (ui.canBrowse && ui.panel != Panel.BROWSER) {
            browserActivity?.let { browser ->
                item(key = "shared-browser") {
                    BrowserActivityCard(browser, !ui.busy) { onPanel(Panel.BROWSER) }
                }
            }
        }
        taskStatus(s, ui, review, onPanel)
        s.failureDescription()?.let { description ->
            item(key = "recovery-${s.id}") {
                FailureRecoveryCard(s, description, ui, review, navigation, onPanel) { editor.requestFocus = true }
            }
        }
        if (ui.access?.canReview == true && (s.relatedTasks.isNotEmpty() || s.review != null && s.state == "review")) {
            item(key = "workspace-summary-${s.id}") {
                RelatedTasks(s, ui, live, onPanel) { child, panel -> navigation.openRelated(s.id, child, panel) }
            }
        }
        taskEvidence(s, ui, review)
    }
}

@Composable
private fun TranscriptHeading(
    s: CodeSession,
    ui: WorkbenchState,
    navigation: NavigationActions,
    onPanel: (Panel) -> Unit,
    inspectChecks: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (s.chatOnly) Caption("Chat · No repository") else RepositoryIdentity(s.repository, s.branch, s.host)
            if (s.accessMode == "read") Caption("Read only")
            val mode =
                when {
                    !s.agentEdits -> "Advice only"
                    s.agentWorkspace == "shared" -> "Shared workspace"
                    else -> "Separate worktrees"
                }
            when (s.delegation) {
                "standard" -> Caption("Subagents · $mode")
                "team" -> Caption("Agent team · $mode")
            }
        }
        if (s.state in setOf("failed", "stopped", "queued")) {
            Caption(s.state.replaceFirstChar { it.uppercase() })
        }
        Organize(
            ui,
            s,
            navigation,
            reviewChanges =
                if (Panel.CHANGES in ui.panels) {
                    { onPanel(Panel.CHANGES) }
                } else {
                    null
                },
            inspectChecks = inspectChecks.takeIf { s.canInspectCi(ui.access) },
        )
    }
}

@Composable
private fun TranscriptTurn(
    s: CodeSession,
    ui: WorkbenchState,
    model: TaskActions,
    editor: FollowUpEditor,
    speech: SpeechActions?,
    window: TurnWindow,
    index: Int,
    showActions: Boolean,
) {
    val turn = window.turn(s, index)
    if (turn == null) {
        HistoryPlaceholder(index, window.unavailable(index), model.turns)
    } else {
        ConversationTurn(
            turn,
            s.id,
            working = s.stoppable && index == s.turnCount - 1,
            state = s.state.takeIf { index == s.turnCount - 1 },
            pullRequests = remember(s) { s.reviewedPullRequests() },
            model,
            canOpenFile = ui.interactive && ui.verified && !ui.busy && ui.shell == null,
            index = index,
            speech = speech,
            showActions = showActions,
            enabled = !ui.busy,
            guidance = ui.guidance(index, turn),
            recover = { id ->
                if (model.recoverGuidance(s, index, id, editor.deferredQuestionId)) editor.requestFocus = true
            },
        ) { message ->
            if (model.insertMessage(s, index, message, editor.deferredQuestionId)) editor.requestFocus = true
        }
    }
}

private fun voiceDraftAction(
    s: CodeSession,
    ui: WorkbenchState,
    model: TaskActions,
    editor: FollowUpEditor,
): ((CallLine) -> Unit)? =
    if ((s.resumable || s.canQueue) && s.question == null && ui.proposal == null && s.queuedPrompt == null && !ui.busy) {
        { line ->
            if (model.insertVoiceMessage(s, line.source, line.text)) editor.requestFocus = true
        }
    } else {
        null
    }

private fun LazyListScope.voiceMessages(
    audio: SpeechState,
    speech: SpeechActions,
    calls: List<CallGroup>,
    recent: List<CallLine>,
    draft: ((CallLine) -> Unit)?,
    expandedCalls: Set<String>,
    toggle: (String, Boolean) -> Unit,
) {
    val live = audio.active
    if (calls.size == 1) {
        callRows(calls.single().lines, audio, speech, draft)
    } else {
        savedCalls(calls, expandedCalls, audio, speech, draft, toggle)
    }
    if (live && recent.isEmpty()) {
        item(key = "voice-ready") { Caption("Say “Code status” for progress or “Code answer, …” to reply.") }
    }
    if (live) callRows(recent, audio, speech, draft)
}

private fun LazyListScope.savedCalls(
    calls: List<CallGroup>,
    expandedCalls: Set<String>,
    audio: SpeechState,
    speech: SpeechActions,
    draft: ((CallLine) -> Unit)?,
    toggle: (String, Boolean) -> Unit,
) {
    for (group in calls) {
        val expanded = group.key in expandedCalls
        item(key = group.key) {
            CallDisclosure(expanded, group) {
                if (expanded) speech.stopHiddenReplay { clip -> group.lines.any { it.source.id == clip } }
                toggle(group.key, expanded)
            }
        }
        if (expanded) callRows(group.lines, audio, speech, draft)
    }
}

private fun LazyListScope.taskStatus(
    s: CodeSession,
    ui: WorkbenchState,
    review: ReviewActions,
    onPanel: (Panel) -> Unit,
) {
    val latest = s.history.lastOrNull()
    val current = taskMessage(s.state, s.message, latest?.summary, s.reviewedPullRequests())
    if (current != null && (!s.active || latest?.activity == null)) {
        item { Text(current) }
    } else if (s.awaitingActivity()) {
        item(key = "waiting-for-activity") { Caption(if (s.state == "stopping") "Stopping…" else "Working…") }
    }
    if (s.state == "blocked") item { InterruptedTask(s, ui, review, onPanel) }
}

private fun CodeSession.awaitingActivity(): Boolean {
    if (!active || state == "queued" || question != null || approval != null) return false
    val turn = history.lastOrNull()
    return turn?.activity == null && turn?.summary.isNullOrBlank()
}

@Composable
private fun InterruptedTask(
    s: CodeSession,
    ui: WorkbenchState,
    review: ReviewActions,
    onPanel: (Panel) -> Unit,
) {
    Text("Interrupted task", style = MaterialTheme.typography.titleMedium)
    when {
        ui.canSnapshot -> {
            Caption("Load the retained changes for review. This does not restart the task or run commands.")
            OutlinedButton({ review.snapshot(s) }, enabled = !ui.busy) { Text("Inspect retained files") }
        }
        s.review != null -> {
            Caption("Inspect the retained changes before deciding whether to recover this checkout.")
            OutlinedButton({ onPanel(Panel.CHANGES) }, enabled = !ui.busy) { Text("Review changes") }
        }
        else -> Caption("Recovery is unavailable for this checkout.")
    }
}

private fun LazyListScope.taskEvidence(
    s: CodeSession,
    ui: WorkbenchState,
    review: ReviewActions,
) {
    items(s.debugEvidence) { evidence ->
        Column {
            Text(evidence.label, style = MaterialTheme.typography.titleSmall)
            Caption("Browser snapshot · " + evidence.revision.take(12))
            CaptureImage(evidence.jpeg, evidence.label)
        }
    }
    if (s.checkpoints.isNotEmpty()) {
        item {
            var expanded by remember(s.id) { mutableStateOf(false) }
            TextButton(
                { expanded = !expanded },
                modifier = Modifier.fillMaxWidth().semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
                contentPadding = PaddingValues(horizontal = 0.dp),
            ) {
                Text("Checkpoints · ${s.checkpoints.size}", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                DisclosureArrow(expanded)
            }
            if (!expanded) return@item
            s.checkpoints.forEach { checkpoint ->
                Caption(checkpoint)
                if (ui.canRestore) {
                    TextButton({ review.preview(s, checkpoint) }, enabled = !ui.busy && !ui.dirty && ui.shell == null) {
                        Text("Preview restore")
                    }
                }
            }
        }
    }
}

private suspend fun LazyListState.followCall(
    turns: Int,
    hasHistory: Boolean,
    lastMessage: Int,
) {
    val first = turns + 1 + if (hasHistory) 1 else 0
    val last = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
    // Follow live speech only while the listener is near the current call.
    if (last >= first + lastMessage - 1) scrollToItem(first + lastMessage.coerceAtLeast(0))
}
