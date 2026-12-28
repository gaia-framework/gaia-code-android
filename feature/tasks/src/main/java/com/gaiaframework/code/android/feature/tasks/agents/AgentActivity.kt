package com.gaiaframework.code.android.feature.tasks.agents

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Groups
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
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.code.RunAgent
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.agents.AgentInspector
import com.gaiaframework.code.android.feature.tasks.activity.dateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal val RunAgent.active get() = status == "running" || status == "queued"

internal val RunAgent.integrationLabel get() =
    when (integration) {
        "applied" -> if (workspace == "shared") "Changes applied" else "Imported by lead"
        "pending" -> "Awaiting import"
        "conflict" -> "Import conflict"
        "discarded" -> "Changes discarded"
        else -> null
    }

private fun List<RunAgent>.summary(): String =
    groupingBy { it.status }
        .eachCount()
        .entries
        .joinToString(" · ") { (state, count) -> "$count $state" }

@Composable
internal fun AgentActivity(
    agents: List<RunAgent>,
    open: () -> Unit,
) {
    val jobs = remember(agents) { agents.distinctBy { it.id } }
    val info = remember(jobs) { jobs.summary() }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = "View agents", onClick = open)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Outlined.Groups, null, Modifier.size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(jobs.singleOrNull()?.name ?: "Agents", style = MaterialTheme.typography.titleSmall)
            Caption(info)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(20.dp))
    }
}

@Composable
fun AgentDestination(
    inspector: AgentInspector,
    callControls: @Composable () -> Unit,
) {
    val current by inspector.state.collectAsStateWithLifecycle()
    val panel = current ?: return
    val listState = key(panel.activityId) { rememberLazyListState() }
    val agent = panel.selected
    if (agent == null) {
        AgentSheet(panel.agents, listState, inspector::inspect, inspector::close, callControls)
    } else {
        AgentDetailPage(panel, agent, inspector, callControls)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AgentSheet(
    agents: List<RunAgent>,
    listState: LazyListState,
    inspect: (String) -> Unit,
    dismiss: () -> Unit,
    callControls: @Composable () -> Unit,
) {
    val (active, finished) = remember(agents) { agents.partition { it.active } }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Agents", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = dismiss) { Icon(Icons.Outlined.Close, "Close agents") }
        }
        callControls()
        LazyColumn(
            modifier = Modifier.testTag("agent-list"),
            state = listState,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        ) {
            for ((title, jobs) in listOf("Active" to active, "Finished" to finished)) {
                if (jobs.isEmpty()) continue
                item(key = "section:$title") {
                    Text(
                        title,
                        Modifier.padding(vertical = 8.dp).semantics { heading() },
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                items(jobs, key = { "agent:" + it.id }) { agent ->
                    AgentRow(agent) { inspect(agent.id) }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun AgentRow(
    agent: RunAgent,
    open: () -> Unit,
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
            .clickable(role = Role.Button, onClickLabel = "View assignment and transcript", onClick = open)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val tint = if (agent.status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
        Column(Modifier.weight(1f)) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(agent.name, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleSmall)
                Caption(dateTime(agent.updatedAt, timestamp))
            }
            val status = agent.status.replaceFirstChar { it.uppercase() }
            if (agent.task.isNotBlank()) {
                Text(
                    agent.task,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 3.dp),
                )
            }
            Caption(listOfNotNull(status, agent.integrationLabel).joinToString(" · "))
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
}
