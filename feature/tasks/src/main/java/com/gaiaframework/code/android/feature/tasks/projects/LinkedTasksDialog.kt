package com.gaiaframework.code.android.feature.tasks.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Confirm
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.checks.canCheckGroups
import com.gaiaframework.code.android.feature.session.projects.LinkedActions
import com.gaiaframework.code.android.feature.session.projects.LinkedTasks
import com.gaiaframework.code.android.feature.session.projects.savedCheckPair

@Composable
fun LinkedTasksDialog(
    ui: WorkbenchState,
    pair: LinkedTasks,
    actions: LinkedActions,
) {
    var confirm by remember { mutableStateOf(false) }

    fun leave() {
        if (ui.busy) return
        if (pair.locked) confirm = true else actions.close()
    }
    Dialog(onDismissRequest = ::leave, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 1120.dp).fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Linked tasks", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    Tool(Icons.Outlined.Refresh, "Refresh linked tasks", !ui.busy && pair.draft == null, actions::refresh)
                    Tool(Icons.Outlined.Close, "Close linked tasks", !ui.busy, ::leave)
                }
                if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
                BoxWithConstraints(Modifier.weight(1f)) {
                    val wide = maxWidth >= 720.dp
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Caption("Compare independent worktrees. Only the instructions you approve go to the other task.")
                        ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        val available = !ui.busy && !pair.locked
                        val projects = ui.projects?.projects.orEmpty()
                        val choices = remember(pair.projectId, ui.projects, ui.sessions) { pair.choices(ui) }
                        if (ui.savedCheckPair.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(actions::openSaved, enabled = available) { Text("Open last check pair") }
                                TextButton(actions::forgetSaved, enabled = available) { Text("Forget pair") }
                            }
                        }
                        Picker(
                            "Code project",
                            projects.firstOrNull { it.id == pair.projectId }?.name ?: "All active tasks",
                            listOf(Choice("", "All active tasks")) + projects.map { Choice(it.id, it.name) },
                            available,
                        ) {
                            actions.project(it.ifBlank { null })
                        }
                        if (ui.canCheckGroups) {
                            CheckGroupPanel(ui, pair, choices, actions.groups, available)
                        }
                        if (choices.size < 2) Caption("Choose a project with two active tasks or use all active tasks.")
                        if (pair.complete) {
                            val pending = pair.pending(ui).size
                            if (pending > 0) {
                                FilledTonalButton(actions::resumePending, Modifier.fillMaxWidth(), enabled = available) {
                                    Text("Resume pending checks ($pending)")
                                }
                            }
                            if (ui.access?.linkedChecks == true) Caption("Rerunning both saves this pair for recovery on your account.")
                            FilledTonalButton(
                                { actions.rerun() },
                                Modifier.fillMaxWidth(),
                                enabled = available && pair.ids.all { pair.details[it]?.canCheck(ui) == true },
                            ) { Text("Rerun both checks") }
                        }
                        val side: @Composable (Int) -> Unit = { index ->
                            val id = if (index == 0) pair.first else pair.second
                            val other = if (index == 0) pair.second else pair.first
                            val options =
                                choices.filter { it.id != other }.map {
                                    Choice(
                                        it.id,
                                        it.title,
                                        it.repository + " · " + it.branch,
                                    )
                                }
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Picker(
                                    "Task " + (index + 1),
                                    options.firstOrNull { it.id == id }?.name ?: "Choose a task",
                                    options,
                                    available,
                                ) {
                                    actions.choose(index, it)
                                }
                                if (id != null) {
                                    key(id) {
                                        pair.details[id]?.let { LinkedTaskCard(ui, pair, id, it, actions) }
                                    }
                                }
                            }
                        }
                        if (wide) {
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Box(Modifier.weight(1f)) { side(0) }
                                Box(Modifier.weight(1f)) { side(1) }
                            }
                        } else {
                            side(0)
                            side(1)
                        }
                    }
                }
            }
        }
        if (confirm) {
            Confirm(
                if (pair.uncertain) "Leave an unconfirmed request?" else "Discard the handoff draft?",
                if (pair.uncertain) "Check task history before retrying after close." else "Your instructions have not been sent.",
                "Close",
                { confirm = false },
                actions::close,
            )
        }
    }
}

private data class Choice(
    val id: String,
    val name: String,
    val detail: String? = null,
)

@Composable
private fun Picker(
    label: String,
    value: String,
    choices: List<Choice>,
    enabled: Boolean,
    choose: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.fillMaxWidth(), enabled = enabled && choices.isNotEmpty()) {
        Text("$label · $value", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Outlined.ExpandMore, null)
    }
    if (open && enabled) {
        var query by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { open = false }, title = { Text(label) }, text = {
            Column {
                if (choices.size > 6) OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Search") })
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    val filtered = choices.filter { it.name.contains(query, true) || it.detail.orEmpty().contains(query, true) }
                    if (filtered.isEmpty()) item { Text("No matches") }
                    items(filtered, key = { it.id }) { option ->
                        Surface(onClick = {
                            open = false
                            choose(option.id)
                        }, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text(option.name, style = MaterialTheme.typography.titleSmall)
                                option.detail?.let { Caption(it) }
                            }
                        }
                    }
                }
            }
        }, confirmButton = { TextButton({ open = false }) { Text("Cancel") } })
    }
}
