package com.gaiaframework.code.android.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Compress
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.AgentQuestion
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.TaskActions
import com.gaiaframework.code.android.feature.session.WorkbenchState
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
    val message = if (request != null) "Approval needed" else question?.text ?: return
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
    compact: Boolean,
    toggle: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.AutoMirrored.Outlined.HelpOutline, null, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                    if (open && !compact) "Question" else question.text,
                    Modifier.weight(1f),
                    maxLines = if (compact && open) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
                TextButton(
                    toggle,
                    modifier = Modifier.semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
                ) {
                    Text(if (open) "Later" else "Reply")
                    DisclosureArrow(open)
                }
            }
            if (open) {
                if (!compact) Text(question.text, style = MaterialTheme.typography.bodyLarge)
                when {
                    ui.answerPending && ui.busy -> Hint("Submitting…")
                    ui.answerPending -> Hint("Refresh to check the response.")
                    ui.dirty -> Hint("Save or discard your file edits before replying.")
                    ui.shell != null -> Hint("End the shell before replying.")
                    else -> ReplyControls(ui, model, question)
                }
            }
        }
    }
}

@Composable private fun Hint(text: String) {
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
    if (ui.selected?.state == "review") Hint("Replying starts a follow-up. Skipping closes the question.")
    if (question.options.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            question.options.forEach { option ->
                FilterChip(
                    selected = ui.agentReply == option,
                    onClick = { model.reply(question.id, option) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    enabled = ui.canAnswer,
                    label = { Text(option) },
                )
            }
        }
    }
    val tooLong = ui.agentReply.trim().length > 4000
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            ui.agentReply,
            { model.reply(question.id, it) },
            Modifier.weight(1f),
            enabled = ui.canAnswer,
            label = { Text("Your reply") },
            isError = tooLong,
            maxLines = 3,
            shape = MaterialTheme.shapes.medium,
        )
        TextButton({ model.answer(question.id, skip = true) }, enabled = ui.canAnswer) { Text("Skip") }
        FilledIconButton({ model.answer(question.id) }, enabled = ui.canAnswer && validReply(ui.agentReply)) {
            Icon(Icons.Outlined.ArrowUpward, "Send reply", Modifier.size(24.dp))
        }
    }
    if (tooLong) Text("Use up to 4,000 characters.", color = MaterialTheme.colorScheme.error)
}
