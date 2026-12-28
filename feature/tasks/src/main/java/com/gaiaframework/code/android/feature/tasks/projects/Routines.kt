package com.gaiaframework.code.android.feature.tasks.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeRoutine
import com.gaiaframework.code.CodeSchedule
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

@Composable
fun Routines(
    catalog: List<CodeRoutine>,
    access: CodeCapabilities,
    busy: Boolean,
    dismiss: () -> Unit,
    run: (CodeRoutine) -> Unit,
    open: (String) -> Unit,
    workflow: () -> Unit,
) {
    var selected by remember(catalog, access) { mutableStateOf<CodeRoutine?>(null) }
    val choice = selected
    val close = { if (!busy) dismiss() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (choice == null) "Approved routines" else "Review routine") },
        text = {
            key(choice) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (choice == null) {
                        if (access.workflows) {
                            OutlinedButton(workflow, Modifier.fillMaxWidth(), enabled = !busy) { Text("Workflow") }
                        }
                        RoutineList(catalog, access) { selected = it }
                    } else {
                        ApprovedDefinition(choice, access)
                        choice.requirement(catalog)?.let { Text(it) }
                        RecentRuns(choice, busy, open)
                    }
                }
            }
        },
        confirmButton = {
            if (choice == null) {
                TextButton(close, enabled = !busy) { Text("Done") }
            } else {
                Button({ run(choice) }, enabled = !busy && choice.ready) { Text("Run once") }
            }
        },
        dismissButton = {
            if (choice != null) TextButton({ selected = null }, enabled = !busy) { Text("Back") }
        },
    )
}

@Composable
private fun RoutineList(
    catalog: List<CodeRoutine>,
    access: CodeCapabilities,
    select: (CodeRoutine) -> Unit,
) {
    val available = catalog.filter { it.target(access) != null }
    if (available.isEmpty()) Text("No approved routines for your current repositories.")
    available.forEach { item ->
        OutlinedCard({ select(item) }, Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleSmall)
                Text("${item.target(access)?.name} · ${item.kind}", style = MaterialTheme.typography.bodySmall)
                item.schedule?.let { Text(nextRun(it), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
internal fun ApprovedDefinition(
    item: CodeRoutine,
    access: CodeCapabilities,
) {
    val target = item.target(access) ?: return
    Text(item.name, style = MaterialTheme.typography.titleMedium)
    Text("${target.name} · ${target.branch}\n${target.host} · ${target.id}")
    Text(if (item.checksOnly) "Configured checks · No model" else "${item.kind} · ${item.model}")
    if (item.prompt.isNotBlank()) {
        Text("Approved instructions", style = MaterialTheme.typography.labelLarge)
        Text(item.prompt)
    }
    Text("No changes will be published automatically.", style = MaterialTheme.typography.bodySmall)
    item.schedule?.let { Text("Every ${it.intervalMinutes} minutes · ${it.remaining} remaining\n${nextRun(it)}") }
}

@Composable
private fun RecentRuns(
    routine: CodeRoutine,
    busy: Boolean,
    open: (String) -> Unit,
) {
    val runs = routine.history
    if (runs.isEmpty()) return
    Text("Recent runs", style = MaterialTheme.typography.titleSmall)
    runs.forEach { run ->
        OutlinedCard({ open(run.id) }, Modifier.fillMaxWidth(), enabled = !busy) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${run.state.replaceFirstChar { it.uppercase() }} · ${run.checkLabel}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Open session · ${localTime(run.updatedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

private fun nextRun(batch: CodeSchedule): String = "Next run · ${localTime(batch.nextAt)}"

private fun localTime(value: String): String {
    val next =
        try {
            val date = Instant.parse(value).atZone(ZoneId.systemDefault())
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).format(date)
        } catch (_: DateTimeParseException) {
            value
        }
    return next
}
