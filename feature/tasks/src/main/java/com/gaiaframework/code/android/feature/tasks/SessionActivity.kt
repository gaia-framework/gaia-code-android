package com.gaiaframework.code.android.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.AgentQuestion
import com.gaiaframework.code.android.feature.session.TaskActions
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.validReply

@Composable fun SessionActivity(
    ui: WorkbenchState,
    model: TaskActions,
) {
    val session = ui.selected ?: return
    session.compaction?.let {
        key(it.at) { CompactionStatus(it.state) }
    }
    val question = session.question?.takeIf { ui.access?.questions == true } ?: return
    var open by remember(session.id, question.id) { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text("Question from GAIA", style = MaterialTheme.typography.labelMedium)
                Text(
                    when {
                        ui.answerPending && ui.busy -> "Submitting…"
                        ui.answerPending -> "Refresh to check the response."
                        else -> question.text
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            TextButton({ open = true }, enabled = !ui.busy && !ui.answerPending) {
                Text(if (ui.canAnswer) "Reply" else "View")
            }
        }
    }
    if (open) {
        ReplyDialog(ui, model, question) { open = false }
    }
}

@Composable private fun CompactionStatus(state: String) {
    val text =
        when (state) {
            "compacting" -> "Compacting context…"
            "compacted" -> "Context automatically compacted"
            "failed" -> "Couldn’t compact context"
            else -> return
        }
    Row(
        Modifier.padding(horizontal = 8.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state == "compacting") CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (state == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable private fun ReplyDialog(
    ui: WorkbenchState,
    model: TaskActions,
    question: AgentQuestion,
    close: () -> Unit,
) {
    fun respond(skip: Boolean) {
        model.answer(question.id, skip)
        close()
    }

    AlertDialog(
        onDismissRequest = close,
        title = { Text("Question from GAIA") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(question.text)
                Text(
                    when {
                        ui.dirty -> "Save or discard your file edits before replying."
                        ui.shell != null -> "End the shell before replying."
                        else -> "GAIA can keep working. If the task has finished, replying starts a follow-up. Skipping never starts work."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                if (ui.canAnswer) {
                    question.options.forEach { option ->
                        OutlinedButton({ model.reply(question.id, option) }, Modifier.fillMaxWidth()) { Text(option) }
                    }
                    val tooLong = ui.agentReply.trim().length > 4000
                    OutlinedTextField(
                        ui.agentReply,
                        { model.reply(question.id, it) },
                        Modifier.fillMaxWidth(),
                        label = { Text("Your reply") },
                        isError = tooLong,
                        minLines = 2,
                        maxLines = 5,
                    )
                    if (tooLong) Text("Use up to 4,000 characters.", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = { TextButton(close) { Text("Later") } },
        confirmButton = {
            if (ui.canAnswer) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ respond(true) }) { Text("Skip") }
                    Button({ respond(false) }, enabled = validReply(ui.agentReply)) { Text("Send reply") }
                }
            }
        },
    )
}
