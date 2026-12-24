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
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.review.PatchView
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
            Text(s.repository, style = MaterialTheme.typography.titleLarge)
            Text(s.branch + " · " + s.state.replaceFirstChar { it.uppercase() })
            Caption(listOf(s.host, s.model).filter { it.isNotBlank() }.joinToString(" · "))
        }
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
            if (turn.summary.isNotBlank()) SelectionContainer { Text(turn.summary, Modifier.padding(top = 8.dp)) }
        }
        s.message?.takeIf { it != s.history.lastOrNull()?.summary }?.let { message -> item { Text(message) } }
        if (s.stoppable) item { OutlinedButton({ model.task(stop = true) }, enabled = !ui.busy) { Text("Stop task") } }
        if (s.resumable) {
            item {
                if (ui.access?.canChooseTurnModel == true) {
                    ModelPicker(requireNotNull(ui.access).models, ui.turnModel ?: s.model, !ui.busy, model::chooseModel)
                }
                OutlinedTextField(ui.taskDraft, model::draft, Modifier.fillMaxWidth(), enabled = !ui.busy, label = {
                    Text("Follow-up instructions")
                }, maxLines = 6)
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
        items(s.review?.checks.orEmpty()) { check ->
            var open by remember(check) { mutableStateOf(check.status == "failed") }
            OutlinedCard({ open = !open }, Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp)) {
                    Text(check.name, Modifier.weight(1f))
                    Text(
                        check.status,
                        color =
                            if (check.status == "failed") {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                    )
                    Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, "Test output")
                }
                if (open) {
                    SelectionContainer {
                        Text(
                            check.output.orEmpty(),
                            Modifier.padding(12.dp),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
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
