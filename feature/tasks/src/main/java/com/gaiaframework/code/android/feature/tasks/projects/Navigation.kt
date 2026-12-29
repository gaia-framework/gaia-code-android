package com.gaiaframework.code.android.feature.tasks.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.GaiaMark
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.TaskActions
import com.gaiaframework.code.android.feature.session.projects.NavigationActions
import com.gaiaframework.code.android.feature.tasks.composer.RepositoryIdentity

@Composable fun ColumnScope.Navigation(
    ui: WorkbenchState,
    model: NavigationActions,
    listState: LazyListState,
    actions: TaskActions,
    wide: Boolean,
) {
    val filter = ui.browser
    val catalog = ui.projects
    val canArchive = ui.access?.archive == true && catalog != null
    val current = catalog?.projects?.find { it.id == filter.projectId }
    val enabled = !ui.busy && !ui.dirty && ui.shell == null
    val groups = remember(filter, ui.sessions, catalog, canArchive) { filter.groups(ui.sessions, catalog, canArchive) }
    LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (ui.access?.let { it.canCreate && it.targets.isNotEmpty() } == true) {
            item {
                FilledTonalButton(actions::compose, Modifier.fillMaxWidth(), enabled = enabled) {
                    Icon(Icons.Outlined.Add, null)
                    Text("New task", Modifier.padding(start = 6.dp))
                }
            }
        }
        if (ui.access?.routines == true) {
            item {
                OutlinedButton({ actions.catalog(true) }, Modifier.fillMaxWidth(), enabled = ui.canStartRoutine) { Text("Routines") }
            }
        }
        if (ui.sessions.isNotEmpty() || filter.query.isNotBlank()) {
            item {
                OutlinedTextField(filter.query, {
                    model.filter(filter.copy(query = it))
                }, Modifier.fillMaxWidth(), label = {
                    Text(
                        "Search sessions",
                    )
                }, singleLine = true, leadingIcon = { Icon(Icons.Outlined.Search, null) })
            }
        }
        if (catalog != null) item { ProjectBar(catalog, current, model, !ui.busy) { model.filter(filter.copy(projectId = it)) } }
        if (canArchive) {
            item {
                FilterChip(filter.archived, { model.filter(filter.copy(archived = !filter.archived)) }, label = { Text("Archived") })
            }
        }
        if (!enabled &&
            !ui.busy
        ) {
            item { Caption(if (ui.dirty) "Save or discard your edits to switch." else "Close the terminal to switch tasks.") }
        }
        if (groups.isEmpty() && !ui.busy && (!wide || ui.sessions.isNotEmpty())) {
            item {
                EmptySessions(ui)
            }
        }
        groups.forEach { (label, items, pinned) ->
            item {
                Text(
                    (if (pinned) "Pinned project · " else "") + label + " · " + items.size,
                    Modifier.padding(horizontal = 10.dp, vertical = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            items(items, key = { it.id }) { s ->
                val selected = ui.selected?.id == s.id
                Surface(
                    onClick = {
                        model.selectId(s.id)
                    },
                    enabled = enabled && !selected,
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                ) {
                    Row(
                        Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(s.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            RepositoryIdentity(s.repository, s.branch, s.host, compact = true)
                            Text(
                                when {
                                    s.approval != null && ui.access?.toolApprovals == true -> "Approval needed"
                                    s.question != null && ui.access?.questions == true -> "Question from GAIA"
                                    s.compaction?.state == "compacting" -> "Compacting context…"
                                    else -> s.state.replaceFirstChar { it.uppercase() }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Organize(ui, s, model)
                    }
                }
            }
        }
    }
}

@Composable fun EmptySessions(ui: WorkbenchState) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GaiaMark(Modifier.size(40.dp))
        val empty = ui.sessions.isEmpty()
        Text(if (empty) "No sessions yet" else "No matches", style = MaterialTheme.typography.titleMedium)
        val advice =
            when {
                !empty -> "Try a different search or project."
                ui.access?.let {
                    it.canCreate && it.targets.isNotEmpty()
                } == true -> "Start a new task to work on a repository."
                ui.access?.routines == true -> "Run an approved routine to start your first session."
                else -> "Sessions shared with this account will appear here."
            }
        Text(
            advice,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
