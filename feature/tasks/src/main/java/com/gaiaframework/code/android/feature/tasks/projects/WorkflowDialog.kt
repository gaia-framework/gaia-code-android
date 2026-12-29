package com.gaiaframework.code.android.feature.tasks.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeRoutine
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Confirm
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.projects.WorkflowActions
import com.gaiaframework.code.android.feature.session.projects.WorkflowEditor

@Composable
fun WorkflowDialog(
    form: WorkflowEditor,
    catalog: List<CodeRoutine>,
    access: CodeCapabilities,
    busy: Boolean,
    error: String?,
    actions: WorkflowActions,
) {
    var cancel by remember { mutableStateOf<String?>(null) }
    Dialog(actions::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier
                .safeDrawingPadding()
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .padding(12.dp),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column {
                Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tool(Icons.AutoMirrored.Outlined.ArrowBack, "Back to routines", !busy, actions::close)
                    Text("Workflow", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    Tool(
                        Icons.Outlined.Refresh,
                        "Refresh workflow",
                        !busy && (form.steps.isEmpty() || form.pending != null),
                        actions::refresh,
                    )
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                    if (form.pending != null && !busy) {
                        Caption("Refresh to verify delivery or retry the same request. No other steps will be added.")
                        OutlinedButton(actions::retry) { Text("Retry request") }
                    }
                    if (form.steps.isEmpty()) {
                        WorkflowResults(form, catalog, busy, actions) { cancel = it }
                    }
                    if (form.current?.running != true && form.loaded) {
                        WorkflowBuilder(form, catalog, access, busy || !form.editable, actions)
                    }
                }
                if (form.steps.isNotEmpty()) {
                    HorizontalDivider()
                    Button(
                        actions::start,
                        Modifier.fillMaxWidth().padding(12.dp),
                        enabled = !busy && form.editable && form.steps.size >= 2,
                    ) {
                        Text("Start workflow (${form.steps.size})")
                    }
                }
            }
        }
        cancel?.let { id ->
            Confirm(
                "Cancel pending steps?",
                "Running tasks continue. Steps that have not started will be blocked.",
                "Cancel pending steps",
                { cancel = null },
                {
                    cancel = null
                    actions.cancel(id)
                },
            )
        }
    }
}

@Composable
private fun WorkflowResults(
    form: WorkflowEditor,
    catalog: List<CodeRoutine>,
    busy: Boolean,
    actions: WorkflowActions,
    cancel: (String) -> Unit,
) {
    val flow = form.current ?: return
    val names = catalog.associate { it.id to it.name }
    Text("Latest workflow · ${flow.state}", style = MaterialTheme.typography.titleMedium)
    flow.steps.forEachIndexed { index, step ->
        Column {
            Text("${index + 1}. ${names[step.id]} · ${step.state}", style = MaterialTheme.typography.titleSmall)
            if (step.after.isNotEmpty()) Caption("Requires " + step.after.joinToString { names[it] ?: it })
            step.taskId?.let { id ->
                TextButton({ actions.openTask(id) }, enabled = !busy) { Text("Open task") }
            }
        }
    }
    if (flow.running) {
        Caption("Closing this window keeps the workflow running. Refresh to see progress.")
        OutlinedButton({ cancel(flow.id) }, enabled = !busy && form.pending == null) { Text("Cancel pending steps") }
    } else {
        HorizontalDivider()
    }
}

@Composable
private fun WorkflowBuilder(
    form: WorkflowEditor,
    catalog: List<CodeRoutine>,
    access: CodeCapabilities,
    disabled: Boolean,
    actions: WorkflowActions,
) {
    Text("New workflow", style = MaterialTheme.typography.titleMedium)
    Caption("Add 2–8 approved routines in order. Independent steps run in pairs. A failed check blocks dependent steps.")
    form.steps.forEachIndexed { index, step ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Step ${index + 1}", style = MaterialTheme.typography.labelLarge)
                ApprovedDefinition(step.routine, access)
                form.steps.take(index).forEach { prior ->
                    val routine = prior.routine
                    val required = routine.id == step.routine.requiresPassing
                    val enabled = !disabled && !required
                    val checked = routine.id in step.dependencies
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(checked, enabled = enabled, role = Role.Checkbox) {
                                actions.dependency(index, routine.id)
                            }.heightIn(min = 48.dp)
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked, null, enabled = enabled)
                        Text("Wait for ${routine.name} to pass" + if (required) " · Required" else "")
                    }
                }
                if (index == form.steps.lastIndex) {
                    TextButton(actions::removeLast, enabled = !disabled) { Text("Remove last step") }
                }
            }
        }
    }
    if (form.steps.size >= 8) return
    catalog.filter { it.target(access) != null && it.id !in form.ids }.forEach { routine ->
        val available = form.accepts(routine)
        Column {
            OutlinedButton({ actions.add(routine) }, Modifier.fillMaxWidth(), enabled = !disabled && available) {
                Text("Add ${routine.name}")
            }
            if (routine.requiresPassing != null && routine.requiresPassing !in form.ids) {
                val dependency = catalog.find { it.id == routine.requiresPassing }
                Caption(dependency?.let { "Add ${it.name} first." } ?: "Required routine unavailable.")
            }
        }
    }
}
