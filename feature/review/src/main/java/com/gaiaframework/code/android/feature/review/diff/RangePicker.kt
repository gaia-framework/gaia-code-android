package com.gaiaframework.code.android.feature.review.diff

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.RevisionRange
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.review.ReviewActions
import com.gaiaframework.code.revisions

@Composable internal fun RangePicker(
    ui: WorkbenchState,
    model: ReviewActions,
    task: CodeSession,
) {
    val options = remember(task) { task.revisions() }
    if (options.size < 2) return
    var open by remember(task.id, task.version) { mutableStateOf(false) }
    OutlinedButton({ open = true }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) {
        Text(ui.range?.let { "Range · " + it.from.take(9) + " → " + it.to.take(9) } ?: "Compare revisions")
    }
    if (!open) return
    var from by remember { mutableStateOf(ui.range?.from ?: options.first()) }
    var to by remember { mutableStateOf(ui.range?.to ?: options.last()) }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Revision range") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Caption("Compare two saved snapshots. This view is read-only.")
                RevisionMenu("From", from, task, options) {
                    if (it == to) to = from
                    from = it
                }
                RevisionMenu("To", to, task, options) {
                    if (it == from) from = to
                    to = it
                }
            }
        },
        confirmButton = {
            Button({
                open = false
                model.range(RevisionRange(from, to))
            }, enabled = !ui.busy && from != to) { Text("Compare") }
        },
        dismissButton = { TextButton({ open = false }) { Text("Cancel") } },
    )
}

@Composable private fun RevisionMenu(
    label: String,
    current: String,
    task: CodeSession,
    options: List<String>,
    select: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }

    fun title(id: String): String {
        val kind =
            when (id) {
                task.review?.revision -> "Review"
                task.review?.base -> "Base"
                task.commitSha -> "Commit"
                else -> "Checkpoint " + (task.checkpoints.indexOf(id) + 1)
            }
        return kind + " · " + id.take(10)
    }
    Column {
        OutlinedButton({ open = true }, Modifier.fillMaxWidth()) { Text(label + " · " + title(current)) }
        DropdownMenu(open, { open = false }) {
            options.forEach { value ->
                DropdownMenuItem({ Text(title(value)) }, {
                    select(value)
                    open = false
                })
            }
        }
    }
}
