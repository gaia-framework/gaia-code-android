package com.gaiaframework.code.android.feature.tasks.agents

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.RunAgent
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.tasks.AnswerText
import com.gaiaframework.code.android.feature.tasks.ContextDetails
import com.gaiaframework.code.android.feature.tasks.dateTime
import com.gaiaframework.code.android.feature.tasks.percent
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val RunAgent.active get() = status == "running" || status == "queued"

private fun List<RunAgent>.summary(): String =
    groupingBy { it.status }
        .eachCount()
        .entries
        .joinToString(" · ") { (state, count) -> "$count $state" }

@Composable
internal fun AgentActivity(
    runId: String,
    agents: List<RunAgent>,
) {
    var open by rememberSaveable(runId) { mutableStateOf(false) }
    val jobs = remember(agents) { agents.distinctBy { it.id } }
    val info = remember(jobs) { jobs.summary() }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = "View agents") { open = true }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Outlined.Groups, null, Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text("Agents", style = MaterialTheme.typography.titleSmall)
            Caption(info)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
    if (open) AgentSheet(jobs) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AgentSheet(
    agents: List<RunAgent>,
    dismiss: () -> Unit,
) {
    val (active, finished) = remember(agents) { agents.partition { it.active } }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Agents", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = dismiss) { Icon(Icons.Outlined.Close, "Close agents") }
        }
        LazyColumn(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)) {
            for ((title, jobs) in listOf("Active" to active, "Finished" to finished)) {
                if (jobs.isEmpty()) continue
                item(key = "section:$title") {
                    Text(
                        title,
                        Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                items(jobs, key = { "agent:" + it.id }) { agent ->
                    AgentRow(agent, selected == agent.id) {
                        selected = if (selected == agent.id) null else agent.id
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun AgentRow(
    agent: RunAgent,
    expanded: Boolean,
    toggle: () -> Unit,
) {
    val icon =
        when (agent.status) {
            "completed" -> Icons.Outlined.CheckCircle
            "failed" -> Icons.Outlined.ErrorOutline
            "stopped" -> Icons.Outlined.StopCircle
            else -> Icons.Outlined.Schedule
        }
    val timestamp = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
            .clickable(role = Role.Button, onClick = toggle)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val tint = if (agent.status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
        Column(Modifier.weight(1f)) {
            Text(agent.name, style = MaterialTheme.typography.titleSmall)
            val status = agent.status.replaceFirstChar { it.uppercase() }
            Caption("$status · ${dateTime(agent.updatedAt, timestamp)}")
        }
        Icon(if (expanded) Icons.Outlined.KeyboardArrowDown else Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
    if (!expanded) return

    Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Caption(listOfNotNull(agent.team?.takeIf { it.isNotBlank() }, agent.model).joinToString(" · "))
        if (agent.task.isNotBlank()) {
            Text("Assignment", style = MaterialTheme.typography.labelLarge)
            SelectionContainer { AnswerText(agent.task, MaterialTheme.typography.bodyMedium) }
        }
        agent.summary?.takeIf { it.isNotBlank() }?.let { summary ->
            Text("Summary", style = MaterialTheme.typography.labelLarge)
            SelectionContainer { AnswerText(summary, MaterialTheme.typography.bodyMedium) }
        }
        agent.context?.takeIf { it.percent != null }?.let { snapshot ->
            HorizontalDivider()
            Text("Agent context", style = MaterialTheme.typography.labelLarge)
            ContextDetails(snapshot)
        }
    }
}
