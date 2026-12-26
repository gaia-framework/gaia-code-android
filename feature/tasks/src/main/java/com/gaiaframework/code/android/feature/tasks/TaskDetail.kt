package com.gaiaframework.code.android.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.CaptureImage
import com.gaiaframework.code.android.feature.review.CheckStatusCard
import com.gaiaframework.code.android.feature.review.PatchView
import com.gaiaframework.code.android.feature.session.NavigationActions
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.ReviewActions
import com.gaiaframework.code.android.feature.session.TaskActions
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.canInspectCi
import com.gaiaframework.code.patches

@Composable fun Task(
    ui: WorkbenchState,
    model: TaskActions,
    review: ReviewActions,
    onPanel: (Panel) -> Unit,
    s: CodeSession,
    navigation: NavigationActions,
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
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
        if (s.state == "blocked") {
            item {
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
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.repository, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Organize(ui, s, navigation)
            }
            Text(s.branch + " · " + s.state.replaceFirstChar { it.uppercase() })
            Caption(listOf(s.host, s.model).filter { it.isNotBlank() }.joinToString(" · "))
        }
        if (s.review != null && s.state == "review") item { CheckStatusCard(ui, s, review) }
        if (s.canInspectCi(ui.access)) {
            item {
                OutlinedButton({ model.inspectCi(true) }, enabled = !ui.busy) { Text("GitHub checks") }
            }
        }
        items(s.history) { turn ->
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Text(turn.prompt, Modifier.padding(12.dp))
            }
            turn.model?.let { Caption(it) }
            turn.clarifications.forEach { reply ->
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(reply.question, style = MaterialTheme.typography.titleSmall)
                    val answer = reply.answer
                    if (answer == null) {
                        Caption("Skipped")
                    } else {
                        SelectionContainer { Text(answer) }
                    }
                }
            }
            if (turn.summary.isNotBlank()) SelectionContainer { Text(turn.summary, Modifier.padding(top = 8.dp)) }
        }
        s.message?.takeIf { it != s.history.lastOrNull()?.summary }?.let { message -> item { Text(message) } }
        items(s.debugEvidence) { evidence ->
            Column {
                Text(evidence.label, style = MaterialTheme.typography.titleSmall)
                Caption("Browser snapshot · " + evidence.revision.take(12))
                CaptureImage(evidence.jpeg, evidence.label)
            }
        }
        if (s.stoppable) item { OutlinedButton({ model.task(stop = true) }, enabled = !ui.busy) { Text("Stop task") } }
        if (s.resumable && (s.question == null || ui.access?.questions != true)) {
            item {
                if (ui.access?.canChooseTurnModel == true) {
                    ModelPicker(requireNotNull(ui.access).models, ui.turnModel ?: s.model, !ui.busy, model::chooseModel)
                }
                OutlinedTextField(ui.taskDraft, model::draft, Modifier.fillMaxWidth(), enabled = !ui.busy, label = {
                    Text("Follow-up instructions")
                }, maxLines = 6)
                if (ui.canApproveDebug) DebugApproval(ui.allowDebug, !ui.busy, model::approveDebug)
                Button(
                    { model.task() },
                    Modifier.padding(top = 8.dp),
                    enabled = !ui.busy && ui.taskDraft.isNotBlank() && !ui.dirty && ui.shell == null,
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Send, null, Modifier.size(18.dp))
                    Text("Send follow-up", Modifier.padding(start = 8.dp))
                }
            }
        }
        if (s.checkpoints.isNotEmpty()) {
            item {
                Text("Checkpoints", style = MaterialTheme.typography.titleMedium)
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
}
