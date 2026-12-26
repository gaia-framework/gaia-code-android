package com.gaiaframework.code.android.feature.tasks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeTurn
import com.gaiaframework.code.RunActivity
import com.gaiaframework.code.RunEntry
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.TaskActions

@Composable internal fun ConversationTurn(
    turn: CodeTurn,
    working: Boolean,
    model: TaskActions,
    canOpenFile: Boolean,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Prompt(turn.prompt)
        val run = turn.activity
        if (run != null) {
            ActivitySummary(run, turn, working && run.status == "running" && run.finishedAt == null, model, canOpenFile)
        }
        turn.clarifications.forEach { reply ->
            Text(reply.question, style = MaterialTheme.typography.titleSmall)
            val answer = reply.answer
            if (answer == null) Caption("Skipped") else Prompt(answer)
        }
        if (turn.summary.isNotBlank()) {
            SelectionContainer { Text(turn.summary, style = MaterialTheme.typography.bodyLarge) }
        }
        run?.entries?.lastOrNull { it.kind == "compaction" }?.let {
            CompactionMarker(it.text)
        }
    }
}

@Composable private fun Prompt(text: String) {
    Box(Modifier.fillMaxWidth().padding(start = 32.dp), contentAlignment = Alignment.TopEnd) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            SelectionContainer {
                Text(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable private fun ActivitySummary(
    run: RunActivity,
    turn: CodeTurn,
    active: Boolean,
    actions: TaskActions,
    canOpenFile: Boolean,
) {
    var expanded by rememberSaveable(run.id) { mutableStateOf(false) }
    var reasoning by rememberSaveable(run.id) { mutableStateOf(false) }
    val steps = remember(run.entries) { run.entries.activityBlocks() }
    val summaries = remember(run.entries) { run.entries.filter { it.kind == "reasoning" && it.text.isNotBlank() } }
    val label = elapsedLabel(run, active)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (active) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
            val showSteps = steps.size > 1 || steps.firstOrNull()?.tools == false || run.omitted > 0
            Disclosure(label, expanded, showSteps, Modifier.weight(1f)) { expanded = !expanded }
            RunMenu(run, turn)
        }
        if (expanded && run.omitted > 0) Caption("${run.omitted} earlier updates omitted")
        val recent = steps.indexOfLast { it.tools }
        steps.forEachIndexed { index, block ->
            key(block.first.id ?: index) {
                when {
                    block.tools && (expanded || index == recent) -> ToolGroup(run.id, block, actions, canOpenFile)
                    expanded -> Step(block.first)
                    active && index == steps.lastIndex && !block.tools -> Step(block.first, compact = true)
                }
            }
        }
        if (summaries.isNotEmpty()) {
            val action = if (reasoning) "Hide" else "Show"
            val count = if (summaries.size > 1) " (${summaries.size})" else ""
            Disclosure("$action reasoning$count", reasoning, true, Modifier.fillMaxWidth()) { reasoning = !reasoning }
            if (reasoning) {
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.padding(6.dp)) { summaries.forEach { Step(it) } }
                }
            }
        }
    }
}

@Composable private fun Step(
    step: RunEntry,
    compact: Boolean = false,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val secondary = MaterialTheme.colorScheme.onSurfaceVariant
        if (!compact) {
            Text(
                shortTime(step.at),
                style = MaterialTheme.typography.labelSmall,
                color = secondary,
                modifier = Modifier.widthIn(min = 64.dp).padding(top = 3.dp),
            )
        } else if (step.kind == "tool") {
            Icon(Icons.Outlined.Terminal, null, Modifier.size(18.dp), tint = secondary)
        }
        SelectionContainer(Modifier.weight(1f)) {
            Text(
                step.text,
                color = secondary,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (compact) 2 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable private fun Disclosure(
    label: String,
    expanded: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    change: () -> Unit,
) {
    val action =
        if (enabled) {
            Modifier
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .clickable(role = Role.Button, onClick = change)
        } else {
            Modifier
        }
    Row(
        modifier.then(action).padding(horizontal = 8.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Text(label, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge, color = color)
        if (enabled) {
            val arrow = if (expanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight
            Icon(arrow, null, Modifier.size(18.dp), tint = color)
        }
    }
}

@Composable private fun RunMenu(
    run: RunActivity,
    turn: CodeTurn,
) {
    var menu by remember(run.id) { mutableStateOf(false) }
    var inspect by rememberSaveable(run.id) { mutableStateOf(false) }
    Box {
        Tool(Icons.Outlined.MoreHoriz, "Run options") { menu = true }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(
                text = { Text("Inspect run details") },
                leadingIcon = { Icon(Icons.Outlined.Schedule, null) },
                onClick = {
                    menu = false
                    inspect = true
                },
            )
        }
    }
    if (inspect) RunInspector(run, turn.model, turn.reasoningEffort) { inspect = false }
}
