package com.gaiaframework.code.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeProject
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.canInspectCi
import com.gaiaframework.code.patches

@Composable internal fun ProjectBar(
    catalog: CodeProjects,
    current: CodeProject?,
    model: Studio,
    enabled: Boolean,
    filter: (String?) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TextButton({ menu = true }) {
                Text(current?.name ?: "All projects", maxLines = 1)
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("All projects") }, {
                    filter(null)
                    menu = false
                })
                catalog.projects.sortedByDescending { it.pinned }.forEach { p ->
                    DropdownMenuItem({ Text(if (p.pinned)"Pinned · ${p.name}" else p.name) }, {
                        filter(p.id)
                        menu = false
                    })
                }
                HorizontalDivider()
                if (current != null) {
                    DropdownMenuItem({ Text(if (current.pinned)"Unpin project" else "Pin project") }, {
                        model.project(catalog, ProjectChange.PinProject(current.id, !current.pinned))
                        menu = false
                    }, enabled = enabled)
                    DropdownMenuItem({ Text("Rename") }, {
                        edit = "Rename"
                        name = current.name
                        menu = false
                    }, enabled = enabled)
                    DropdownMenuItem({ Text("Remove project") }, {
                        edit = "Remove"
                        menu = false
                    }, enabled = enabled)
                }
            }
        }
        Tool(Icons.Outlined.CreateNewFolder, "New project", enabled) {
            edit = "Create"
            name = ""
        }
    }
    if (edit == "Remove" && current != null) {
        Confirm("Remove this project?", current.name, "Remove", { edit = null }) {
            model.project(catalog, ProjectChange.Remove(current.id))
            edit = null
        }
    }
    if (edit == "Create" || edit == "Rename") {
        EntryDialog("$edit project", "Project name", name, { name = it }, "Save", { edit = null }) {
            val action = if (edit == "Rename" && current != null) ProjectChange.Rename(current.id, name) else ProjectChange.Create(name)
            model.project(catalog, action)
            edit = null
        }
    }
}

@Composable internal fun Organize(
    catalog: CodeProjects,
    session: CodeSession,
    canArchive: Boolean,
    model: Studio,
    enabled: Boolean,
) {
    var menu by remember { mutableStateOf(false) }
    val id = session.id
    val item = catalog.item(id)
    Box {
        Tool(Icons.Outlined.MoreVert, "Organize session", enabled) { menu = true }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(if (item?.pinned == true)"Unpin" else "Pin") }, {
                menu = false
                model.project(catalog, ProjectChange.Pin(id, item?.pinned != true))
            })
            if (canArchive && !session.active) {
                val archived = catalog.archived(session)
                DropdownMenuItem({ Text(if (archived) "Restore session" else "Archive session") }, {
                    menu = false
                    model.project(catalog, ProjectChange.Archive(session, !archived))
                })
            }
            if (item?.projectId != null) {
                DropdownMenuItem({ Text("Remove from project") }, {
                    menu = false
                    model.project(catalog, ProjectChange.Assign(id, null))
                })
            }
            catalog.projects.filter { it.id != item?.projectId }.forEach { p ->
                DropdownMenuItem({ Text("Move to ${p.name}") }, {
                    menu = false
                    model.project(catalog, ProjectChange.Assign(id, p.id))
                })
            }
        }
    }
}

@Composable internal fun EntryDialog(
    title: String,
    label: String,
    text: String,
    onChange: (String) -> Unit,
    action: String,
    dismiss: () -> Unit,
    busy: Boolean = false,
    valid: Boolean = true,
    details: @Composable () -> Unit = {
    },
    accept: () -> Unit,
) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            details()
            OutlinedTextField(text, onChange, enabled = !busy, label = { Text(label) }, maxLines = 6)
        }
    }, confirmButton = {
        Button(accept, enabled = !busy && valid && text.isNotBlank()) { Text(action) }
    }, dismissButton = { TextButton(dismiss, enabled = !busy) { Text("Cancel") } })
}

@Composable private fun ModelPicker(
    options: List<String>,
    current: String,
    enabled: Boolean,
    choose: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, enabled = enabled) {
            Text("Model · " + current, Modifier.weight(1f, fill = false))
            Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            options.distinct().forEach { name ->
                DropdownMenuItem({ Text(name) }, {
                    choose(name)
                    open = false
                }, trailingIcon = { if (name == current) Icon(Icons.Outlined.Check, "Selected") })
            }
        }
    }
}

@Composable internal fun Start(
    access: CodeCapabilities,
    model: Studio,
    draft: NewTask,
    busy: Boolean = false,
    error: String? = null,
) {
    val valid = access.canCreate && access.targets.any { it.id == draft.targetId } && (draft.model == null || draft.model in access.models)
    EntryDialog(
        "New task",
        "Instructions",
        draft.prompt,
        { model.draft(draft.copy(prompt = it)) },
        if (busy) "Please wait…" else if (draft.retry != null) "Retry" else "Start",
        { model.draft(null) },
        busy,
        valid,
        {
            if (!valid) Text("Choose an available target and model.", color = MaterialTheme.colorScheme.error)
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            if (!busy && draft.attempted != null) {
                Caption(if (draft.retry != null) "Retry uses the same request ID." else "These changes start a separate task.")
            }
            if (access.models.size > 1 || draft.model != null && draft.model !in access.models) {
                ModelPicker(access.models, draft.model ?: access.model ?: "Default", !busy) {
                    model.draft(draft.copy(model = it))
                }
            } else {
                Caption("Model · ${access.model ?: access.models.singleOrNull() ?: "Default"}")
            }
            Column(Modifier.selectableGroup()) {
                access.targets.forEach { t ->
                    val selected = draft.targetId == t.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected, enabled = !busy, role = Role.RadioButton) {
                                model.draft(draft.copy(targetId = t.id))
                            }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected, null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(t.name)
                            Caption(t.branch + " · " + t.host)
                            if (t.local) Caption("Uses an approved local checkout. Only configured checks can run.")
                        }
                    }
                }
            }
        },
    ) {
        model.start()
    }
}

@Composable internal fun Task(
    ui: StudioState,
    model: Studio,
    s: CodeSession,
) {
    ui.restore?.takeIf { ui.canRestore }?.let { decision ->
        val stale = decision.task != s
        AlertDialog(
            onDismissRequest = model::cancelRestore,
            title = { Text("Restore checkpoint?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(decision.checkpoint)
                    Text("Restore this snapshot over your retained files. Review these changes before continuing.")
                    if (stale)Text("The checkout changed. Review it again.")
                    if (decision.preview.truncated)Text("This preview is incomplete.")
                    decision.preview.patches().forEach { PatchView(it.copy(lines = it.displayLines())) }
                }
            },
            confirmButton = {
                Button({ model.restore(decision) }, enabled = !stale && !decision.preview.truncated && !ui.busy) { Text("Restore files") }
            },
            dismissButton = { TextButton(model::cancelRestore) { Text("Cancel") } },
        )
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
        if (s.state == "blocked") {
            item {
                Text("Interrupted task", style = MaterialTheme.typography.titleMedium)
                when {
                    ui.canSnapshot -> {
                        Caption("Load the retained changes for review. This does not restart the task or run commands.")
                        OutlinedButton({ model.snapshot(s) }, enabled = !ui.busy) { Text("Inspect retained files") }
                    }
                    s.review != null -> {
                        Caption("Inspect the retained changes before deciding whether to recover this checkout.")
                        OutlinedButton({ model.panel(Panel.CHANGES) }, enabled = !ui.busy) { Text("Review changes") }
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
        if (s.stoppable)item { OutlinedButton({ model.task(stop = true) }, enabled = !ui.busy) { Text("Stop task") } }
        if (s.resumable) {
            item {
                if (ui.access?.canChooseTurnModel == true) {
                    ModelPicker(ui.access.models, ui.turnModel ?: s.model, !ui.busy, model::chooseModel)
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
                            if (check.status ==
                                "failed"
                            ) {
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
                        TextButton({ model.preview(s, checkpoint) }, enabled = !ui.busy && !ui.dirty && ui.shell == null) {
                            Text("Preview restore")
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun Questions(
    ui: StudioState,
    model: Studio,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Caption("Ask about this checkout without changing files. Each question can incur a model charge.")
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(ui.messages) { message ->
                Text(message.question, style = MaterialTheme.typography.titleMedium)
                Text(message.answer)
            }
        }
        OutlinedTextField(ui.question, model::ask, Modifier.fillMaxWidth(), enabled = !ui.busy, maxLines = 4, label = {
            Text("Ask a side question")
        }, trailingIcon = {
            Tool(Icons.AutoMirrored.Outlined.Send, "Ask", ui.question.isNotBlank() && !ui.busy) { model.discuss() }
        })
    }
}
