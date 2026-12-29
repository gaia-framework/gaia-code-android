package com.gaiaframework.code.android.feature.tasks.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.AgentQuestion
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.TaskActions
import com.gaiaframework.code.android.feature.tasks.questions.GroupQuestions
import com.gaiaframework.code.android.feature.tasks.questions.QuestionPager
import com.gaiaframework.code.validReply

/** Other panels show a compact link. The in-place editor lives with the conversation. */
@Composable fun SessionActivity(
    ui: WorkbenchState,
    conversationVisible: Boolean = false,
    openTask: () -> Unit,
) {
    val session = ui.selected ?: return
    session.compaction?.let {
        key(it.at) {
            when (it.state) {
                "compacting" -> CompactionMarker("Compacting context…", active = true)
                "failed" -> CompactionMarker("Couldn’t compact context", failed = true)
                "compacted" -> {
                    val recorded =
                        session.history.any { turn ->
                            turn.activity?.entries?.any { event -> event.kind == "compaction" } == true
                        }
                    if (!recorded) CompactionMarker("Context automatically compacted")
                }
            }
        }
    }
    if (ui.panel == Panel.TASK || conversationVisible) return
    val request = ui.proposal
    val question = session.question?.takeIf { ui.access?.questions == true }
    val message =
        when {
            request != null -> "Approval needed"
            question?.items != null -> "Questions pending"
            question != null -> "Question pending"
            else -> return
        }
    Row(
        Modifier.padding(horizontal = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val mark = if (request != null) Icons.Outlined.Shield else Icons.AutoMirrored.Outlined.HelpOutline
        Icon(mark, null, tint = MaterialTheme.colorScheme.primary)
        Text(message, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        val action =
            when {
                request != null -> "Review"
                ui.canAnswer -> "Reply"
                else -> "View"
            }
        TextButton(openTask, enabled = !ui.busy) { Text(action) }
    }
}

@Composable internal fun CompactionMarker(
    text: String,
    active: Boolean = false,
    failed: Boolean = false,
) {
    val color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (active) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        } else {
            Icon(Icons.Outlined.Compress, null, Modifier.size(16.dp), tint = color)
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@Composable internal fun InlineQuestion(
    ui: WorkbenchState,
    model: TaskActions,
    question: AgentQuestion,
    open: Boolean,
    inCall: Boolean,
    expand: () -> Unit,
    toggle: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                val group = ui.questionDrafts
                if (open && group?.current != null && !ui.answerPending) {
                    QuestionPager(group, model, ui.canAnswer)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.HelpOutline, null, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.primary)
                        val title =
                            when {
                                question.items == null -> "Question"
                                open && group?.reviewing == true -> "Review answers"
                                else -> "Questions"
                            }
                        Text(title, style = MaterialTheme.typography.titleSmall)
                    }
                }
                QuestionActions(ui, open, expand, toggle)
            }
            if (open) QuestionContent(ui, model, question, inCall)
        }
    }
}

@Composable
private fun QuestionActions(
    ui: WorkbenchState,
    open: Boolean,
    expand: () -> Unit,
    toggle: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (open) Tool(Icons.Outlined.Fullscreen, "Open full question", click = expand)
        TextButton(
            toggle,
            enabled = !ui.busy,
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
            modifier =
                Modifier.semantics {
                    if (ui.proposal == null) stateDescription = if (open) "Expanded" else "Collapsed"
                },
        ) {
            if (ui.proposal != null) {
                Text("View approval")
            } else {
                Text(if (open) "Later" else "Reply")
                DisclosureArrow(open)
            }
        }
    }
}

@Composable internal fun QuestionContent(
    ui: WorkbenchState,
    model: TaskActions,
    question: AgentQuestion,
    inCall: Boolean,
    fullScreen: Boolean = false,
) {
    val group = ui.questionDrafts
    if (question.items != null && group == null) {
        Hint("Refresh to load all questions before replying.")
        return
    }
    if (question.items == null) Text(question.text, style = MaterialTheme.typography.bodyMedium)
    when {
        ui.answerPending && ui.busy -> Hint("Submitting…")
        ui.answerPending -> Hint("Refresh to check the response.")
        ui.dirty -> Hint("Save or discard your file edits before replying.")
        ui.shell != null -> Hint("End the shell before replying.")
        group != null -> GroupQuestions(ui, model, group, inCall, fullScreen)
        else -> ReplyControls(ui, model, question)
    }
}

@Composable internal fun Hint(text: String) {
    Text(
        text,
        Modifier.padding(vertical = 6.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable private fun ReplyControls(
    ui: WorkbenchState,
    model: TaskActions,
    question: AgentQuestion,
) {
    if (ui.proposal != null) {
        Hint("Answering won’t approve the action.")
    } else if (ui.selected?.state == "review") {
        Hint("A reply starts a follow-up.")
    }
    if (question.options.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            question.options.forEach { option ->
                FilterChip(
                    selected = ui.agentReply == option,
                    onClick = { model.reply(question.id, option) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    enabled = ui.canAnswer,
                    label = { Text(option, Modifier.padding(vertical = 6.dp)) },
                )
            }
        }
    }
    val tooLong = ui.agentReply.trim().length > 4000
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 280.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val field: @Composable (Modifier) -> Unit = { modifier ->
            OutlinedTextField(
                ui.agentReply,
                { model.reply(question.id, it) },
                modifier,
                enabled = ui.canAnswer,
                label = { Text("Your reply") },
                isError = tooLong,
                maxLines = 3,
                shape = MaterialTheme.shapes.medium,
            )
        }
        Column {
            if (stacked) field(Modifier.fillMaxWidth())
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            ) {
                if (!stacked) field(Modifier.weight(1f))
                TextButton({ model.answer(question.id, skip = true) }, enabled = ui.canAnswer) { Text("Skip") }
                FilledIconButton({ model.answer(question.id) }, enabled = ui.canAnswer && validReply(ui.agentReply)) {
                    Icon(Icons.Outlined.ArrowUpward, "Send reply", Modifier.size(24.dp))
                }
            }
        }
    }
    if (tooLong) Text("Use up to 4,000 characters.", color = MaterialTheme.colorScheme.error)
}
