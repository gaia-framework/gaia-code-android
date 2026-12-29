package com.gaiaframework.code.android.feature.tasks.activity

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeTurn
import com.gaiaframework.code.RunActivity
import com.gaiaframework.code.RunEntry
import com.gaiaframework.code.SteeringMessage
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.CopyText
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.conversation.HistoryMessage
import com.gaiaframework.code.android.feature.session.conversation.TaskActions
import com.gaiaframework.code.android.feature.session.speech.SpeechActions
import com.gaiaframework.code.android.feature.tasks.agents.AgentActivity
import com.gaiaframework.code.android.feature.tasks.media.SavedFiles

@Composable internal fun ConversationTurn(
    turn: CodeTurn,
    taskId: String,
    working: Boolean,
    model: TaskActions,
    canOpenFile: Boolean,
    index: Int,
    speech: SpeechActions?,
    showActions: Boolean,
    enabled: Boolean,
    guidance: List<SteeringMessage>,
    recover: (String) -> Unit,
    insert: (HistoryMessage) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showActions && turn.prompt.isNotBlank()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.Bottom) {
                DraftAction(HistoryMessage.PROMPT, enabled, insert)
                Prompt(turn.prompt, Modifier.weight(1f, fill = false))
            }
        } else {
            Prompt(turn.prompt)
        }
        SavedFiles(taskId, turn.attachments, model.media, pending = working)
        val run = turn.activity
        if (run != null) {
            ActivitySummary(run, turn, working && run.status == "running" && run.finishedAt == null, model, canOpenFile)
        }
        turn.clarifications.forEach { reply ->
            Text(reply.question, style = MaterialTheme.typography.titleSmall)
            val answer = reply.answer
            if (answer == null) Caption("Skipped") else Prompt(answer)
        }
        guidance.forEach { message ->
            key(message.id) { Guidance(message, showActions, enabled, recover) }
        }
        if (turn.summary.isNotBlank()) {
            Column {
                SelectionContainer { AnswerText(turn.summary, MaterialTheme.typography.bodyLarge) }
                if (!working) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CopyText("Copy answer", turn.summary)
                        if (speech != null) AnswerPlayback(speech, index)
                        if (showActions) DraftAction(HistoryMessage.REPLY, enabled, insert)
                        if (run != null) RunMenu(run, turn)
                    }
                }
            }
        }
        run?.entries?.lastOrNull { it.kind == "compaction" }?.let {
            CompactionMarker(it.text)
        }
    }
}

@Composable
private fun Guidance(
    message: SteeringMessage,
    showActions: Boolean,
    enabled: Boolean,
    recover: (String) -> Unit,
) {
    val failed = message.status == "undelivered"
    val label =
        when (message.status) {
            "pending" -> "Sending guidance…"
            "applied" -> "Guidance delivered"
            "undelivered" -> "Not delivered"
            else -> "Delivery unconfirmed"
        }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Prompt(message.prompt)
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                Modifier.weight(1f, fill = false).padding(vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.labelMedium,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (failed && showActions) {
                TextButton(onClick = { recover(message.id) }, enabled = enabled) { Text("Reuse guidance") }
            }
        }
    }
}

@Composable private fun AnswerPlayback(
    speech: SpeechActions,
    index: Int,
) {
    val state by speech.state.collectAsState()
    if (state.reading == index || state.readingChoice != null) {
        ReplyAudioButton(
            playing = state.reading == index,
            enabled = !state.active && !state.loading,
            playLabel = "Read aloud",
            stopLabel = "Stop reading",
            stop = speech::stopPlayback,
        ) { speech.read(index) }
    }
}

@Composable internal fun ReplyAudioButton(
    playing: Boolean,
    enabled: Boolean,
    playLabel: String,
    stopLabel: String,
    stop: () -> Unit,
    play: () -> Unit,
) {
    if (playing) {
        Tool(Icons.Filled.StopCircle, stopLabel, click = stop)
    } else {
        Tool(Icons.AutoMirrored.Outlined.VolumeUp, playLabel, enabled, play)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DraftAction(
    message: HistoryMessage,
    enabled: Boolean,
    insert: (HistoryMessage) -> Unit,
) {
    val reuse = message == HistoryMessage.PROMPT
    val label = if (reuse) "Reuse prompt" else "Quote reply"
    val icon = if (reuse) Icons.AutoMirrored.Outlined.Redo else Icons.Outlined.FormatQuote

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        Tool(icon, label, enabled) { insert(message) }
    }
}

@Composable private fun Prompt(text: String) {
    Prompt(text, Modifier.fillMaxWidth().padding(start = 32.dp))
}

@Composable private fun Prompt(
    text: String,
    modifier: Modifier,
) {
    if (text.isBlank()) return
    Box(modifier, contentAlignment = Alignment.TopEnd) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            SelectionContainer {
                Text(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable private fun ActivitySummary(
    run: RunActivity,
    turn: CodeTurn,
    active: Boolean,
    actions: TaskActions,
    canOpenFile: Boolean,
) {
    var expanded by rememberSaveable(run.id) { mutableStateOf(false) }
    var reasoning by rememberSaveable(run.id) { mutableStateOf(false) }
    val collapsed = rememberCollapsedSummaries(run.id)
    val steps = remember(run.entries) { run.entries.activityBlocks() }
    val count = remember(steps) { steps.count { it.reasoning } }
    val showSteps =
        remember(steps, run.omitted) {
            steps.any { !it.reasoning } && (steps.size > 1 || steps.firstOrNull()?.tools == false) || run.omitted > 0
        }
    Column {
        ActivityHeader(run, turn, active, showSteps, expanded) {
            expanded = !expanded
            if (!expanded) reasoning = false
        }
        if (run.agents.isNotEmpty()) AgentActivity(run.agents) { actions.agents.open(run.id) }
        ReasoningDisclosure(count, reasoning) {
            reasoning = !reasoning
            if (reasoning) expanded = true
        }
        if (expanded && run.omitted > 0) Caption("${run.omitted} earlier updates omitted")
        val visible = remember(steps, expanded, reasoning, active) { steps.visibleBlocks(expanded, reasoning, active) }
        ActivityItems(visible, { index, step -> step.first.id ?: "step-$index" }) { _, block ->
            when {
                block.reasoning -> ReasoningSummary(block.first, block.summaryNumber, count, collapsed)
                block.tools -> ToolGroup(run.id, block, actions, canOpenFile)
                else -> Step(block.first, compact = !expanded)
            }
        }
    }
}

/** Keep the one-second clock invalidation out of the transcript and captured tool output. */
@Composable private fun ActivityHeader(
    run: RunActivity,
    turn: CodeTurn,
    active: Boolean,
    showSteps: Boolean,
    expanded: Boolean,
    toggle: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (active) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, trackColor = MaterialTheme.colorScheme.surfaceVariant)
        }
        Disclosure(elapsedLabel(run, active), expanded, showSteps, Modifier.weight(1f), toggle)
        if (turn.summary.isBlank() || active) RunMenu(run, turn)
    }
}

/** Avoid composing hundreds of off-screen rows on expansion. Short histories scroll naturally with the turn. */
@Composable internal fun <T> ActivityItems(
    entries: List<T>,
    itemKey: (Int, T) -> String,
    content: @Composable (Int, T) -> Unit,
) {
    if (entries.size > 12) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
            itemsIndexed(entries, key = itemKey) { index, item -> content(index, item) }
        }
    } else {
        entries.forEachIndexed { index, item -> key(itemKey(index, item)) { content(index, item) } }
    }
}

@Composable internal fun ReasoningDisclosure(
    count: Int,
    expanded: Boolean,
    toggle: () -> Unit,
) {
    if (count == 0) return
    val action = if (expanded) "Hide" else "Show"
    val suffix = if (count > 1) " ($count)" else ""
    Disclosure(
        "Reasoning$suffix",
        expanded,
        true,
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        toggle,
        actionLabel = "$action reasoning",
    )
}

@Composable private fun Step(
    step: RunEntry,
    compact: Boolean = false,
) {
    val typography = MaterialTheme.typography
    if (!compact && LocalDensity.current.fontScale > 1.25f) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Caption(shortTime(step.at))
            SelectionContainer { Text(step.text, style = typography.bodyMedium) }
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val secondary = MaterialTheme.colorScheme.onSurfaceVariant
        if (!compact) {
            Text(
                shortTime(step.at),
                style = MaterialTheme.typography.labelSmall,
                color = secondary,
                modifier = Modifier.widthIn(min = 64.dp).padding(top = 3.dp),
            )
        } else if (step.kind == "tool") {
            Icon(Icons.Outlined.Terminal, null, Modifier.size(18.dp), tint = secondary)
        }
        SelectionContainer(Modifier.weight(1f)) {
            Text(
                step.text,
                color = secondary,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (compact) 2 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable private fun Disclosure(
    label: String,
    expanded: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    change: () -> Unit,
    actionLabel: String? = null,
) {
    val action =
        if (enabled) {
            Modifier
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .clickable(role = Role.Button, onClickLabel = actionLabel, onClick = change)
        } else {
            Modifier
        }
    Row(
        modifier.then(action).heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        if (actionLabel != null) Icon(Icons.Outlined.Lightbulb, null, Modifier.size(18.dp), tint = color)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = color)
        if (enabled) DisclosureArrow(expanded)
    }
}

@Composable private fun RunMenu(
    run: RunActivity,
    turn: CodeTurn,
) {
    var menu by remember(run.id) { mutableStateOf(false) }
    var inspect by rememberSaveable(run.id) { mutableStateOf(false) }
    Box {
        Tool(Icons.Outlined.MoreHoriz, "Run options") { menu = true }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(
                text = { Text("Inspect run details") },
                leadingIcon = { Icon(Icons.Outlined.Schedule, null) },
                onClick = {
                    menu = false
                    inspect = true
                },
            )
        }
    }
    if (inspect) RunInspector(run, turn.model, turn.reasoningEffort) { inspect = false }
}
