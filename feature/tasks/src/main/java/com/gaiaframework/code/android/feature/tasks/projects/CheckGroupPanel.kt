package com.gaiaframework.code.android.feature.tasks.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.checks.CheckGroup
import com.gaiaframework.code.android.feature.session.checks.CheckGroupActions
import com.gaiaframework.code.android.feature.session.projects.LinkedTasks

@Composable
internal fun CheckGroupPanel(
    ui: WorkbenchState,
    pair: LinkedTasks,
    choices: List<CodeSession>,
    actions: CheckGroupActions,
    available: Boolean,
) {
    val catalog = ui.projects ?: return
    val saved = catalog.checkBatch.isNotEmpty()
    val group = pair.group
    var expanded by remember(pair.projectId) { mutableStateOf(false) }
    val heading = if (saved) "Saved check group · ${catalog.checkBatch.size}" else "Check a group of tasks"
    OutlinedCard(Modifier.fillMaxWidth()) {
        TextButton(
            onClick = { expanded = !expanded },
            modifier =
                Modifier.fillMaxWidth().semantics {
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                },
        ) {
            Text(heading, Modifier.weight(1f).padding(horizontal = 8.dp))
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
        if (!expanded) return@OutlinedCard
        val rows =
            remember(choices, catalog) {
                if (saved) {
                    val byId = choices.associateBy { it.id }
                    catalog.checkBatch.mapNotNull { byId[it.sessionId] }
                } else {
                    choices.filter { it.state == "review" }
                }
            }
        val filtered = saved && rows.size != catalog.checkBatch.size
        val valid = !saved || catalog.validCheckBatch && !filtered
        Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Caption(
                when {
                    saved && !catalog.validCheckBatch -> "This group is invalid. Refresh linked tasks or forget the group."
                    filtered -> "Some tasks are outside this filter. Choose all active tasks or refresh linked tasks."
                    saved -> "Resume checks only for unchanged reviews using the original request IDs."
                    rows.size < 2 -> "Choose a project with at least two reviews or show all active tasks."
                    else -> "Select 2–8 reviews. Checks run in pairs without sharing prompts or files."
                },
            )
            if (!saved || catalog.validCheckBatch) {
                CheckGroupChoices(rows, group, saved, available, actions)
            }
            val count = group.selection.size
            FilledTonalButton(
                actions::run,
                Modifier.fillMaxWidth(),
                enabled = available && valid && (saved || count in 2..8) && "rerun" in ui.access?.actions.orEmpty(),
            ) {
                Text(if (saved) "Resume unchanged checks" else "Run selected checks ($count)")
            }
            if (saved) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(actions::refresh, Modifier.weight(1f), enabled = available && valid) { Text("Refresh results") }
                    TextButton(actions::forget, Modifier.weight(1f), enabled = available) { Text("Forget group") }
                }
            }
            group.notice?.let {
                Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun CheckGroupChoices(
    rows: List<CodeSession>,
    group: CheckGroup,
    saved: Boolean,
    available: Boolean,
    actions: CheckGroupActions,
) {
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
        items(rows, key = { it.id }) { row ->
            val selected = row.id in group.selection
            GroupRow(
                row = row,
                result = group.results[row.id] ?: if (row.state == "review") "Ready to check" else taskStatusLabel(row.state),
                saved = saved,
                selected = selected,
                enabled = available && (saved || selected || group.selection.size < 8),
                act = { if (saved) actions.open(row.id) else actions.toggle(row.id) },
            )
        }
    }
}

private val generatedBranch = Regex("gaia/[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}", RegexOption.IGNORE_CASE)

@Composable
private fun GroupRow(
    row: CodeSession,
    result: String,
    saved: Boolean,
    selected: Boolean,
    enabled: Boolean,
    act: () -> Unit,
) {
    val choice =
        if (saved) {
            Modifier
        } else {
            Modifier.toggleable(selected, enabled = enabled, role = Role.Checkbox) { act() }
        }
    Row(
        Modifier
            .fillMaxWidth()
            .then(choice)
            .heightIn(min = 52.dp)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!saved) Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(
                "${row.repository} · ${row.title}",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (row.branch.matches(generatedBranch)) row.branch.take(13) else row.branch,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                result,
                style = MaterialTheme.typography.bodySmall,
                color =
                    if (result.startsWith(
                            "Checks failed",
                        )
                    ) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
            )
        }
        if (saved) TextButton(act, enabled = enabled) { Text("Open task") }
    }
}
