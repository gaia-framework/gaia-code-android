package com.gaiaframework.code.android.feature.tasks.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.GaiaMark
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.TaskActions
import com.gaiaframework.code.android.feature.session.projects.NavigationActions
import com.gaiaframework.code.android.feature.session.projects.SessionFilter
import com.gaiaframework.code.android.feature.session.projects.SessionIndex
import com.gaiaframework.code.android.feature.session.projects.SessionOverview
import com.gaiaframework.code.android.feature.session.projects.needsApproval
import com.gaiaframework.code.android.feature.session.projects.needsReply
import com.gaiaframework.code.android.feature.tasks.composer.RepositoryIdentity

@Composable fun ColumnScope.Navigation(
    ui: WorkbenchState,
    model: NavigationActions,
    listState: LazyListState,
    actions: TaskActions,
    wide: Boolean,
) {
    val focus = LocalFocusManager.current
    val filter = ui.browser
    val catalog = ui.projects
    val canArchive = ui.access?.archive == true
    val current = catalog?.projects?.find { it.id == filter.projectId }
    val enabled = !ui.busy && !ui.dirty && ui.shell == null
    val index = remember(filter, ui.sessions, catalog, canArchive) { SessionIndex(ui.sessions, catalog, filter, canArchive) }
    val status = ui.sessionFilter
    val overview =
        remember(index, ui.access, status) {
            val recent = filter.query.isBlank() && current == null && !filter.archived
            SessionOverview(index.groups, ui.access, status, catalog, groupChildren = recent)
        }
    LazyColumn(Modifier.weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val access = ui.access
        if (canArchive && catalog == null) {
            item {
                Caption("Couldn’t verify archived sessions. Reload to show tasks and counts.")
                TextButton({ model.refresh() }, enabled = !ui.busy) { Text("Retry loading sessions") }
            }
            return@LazyColumn
        }
        if (access?.canStartSession == true) {
            item {
                NewSessionButton(access.repositoryOptional, enabled) {
                    focus.clearFocus()
                    actions.compose()
                }
            }
        }
        if (access?.managedRepositories == true && access.targets.isEmpty()) {
            item {
                OutlinedButton({ actions.repositories.open() }, Modifier.fillMaxWidth(), enabled = enabled) {
                    Text("Import from GitHub")
                }
            }
        }
        if (ui.access?.routines == true) {
            item {
                OutlinedButton({ actions.catalog(true) }, Modifier.fillMaxWidth(), enabled = ui.canStartRoutine) { Text("Routines") }
            }
        }
        if (ui.sessions.isNotEmpty() || filter.query.isNotBlank()) {
            item { SessionSearch(filter, model) }
        }
        if (catalog != null) item { ProjectBar(catalog, current, model, !ui.busy) { model.filter(filter.copy(projectId = it)) } }
        sessionFilters(ui, model, overview, index, canArchive)
        if (ui.sidebarStale) item { Caption("Session list may be out of date. Retrying…") }
        if (!enabled &&
            !ui.busy
        ) {
            item { Caption(if (ui.dirty) "Save or discard your edits to switch." else "Close the terminal to switch tasks.") }
        }
        if (overview.visible.isEmpty() && !ui.busy && (!wide || ui.sessions.isNotEmpty())) {
            item {
                if (index.groups.isEmpty() || status == SessionFilter.ALL) {
                    EmptySessions(ui)
                } else {
                    EmptyFilter(status) { model.filterStatus(SessionFilter.ALL) }
                }
            }
        }
        sessionRows(ui, overview, index, model, enabled)
    }
}

@Composable private fun NewSessionButton(
    repositoryOptional: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth(), enabled = enabled) {
        Icon(Icons.Outlined.Add, null)
        Text(if (repositoryOptional) "New session" else "New task", Modifier.padding(start = 6.dp))
    }
}

@Composable private fun SessionSearch(
    filter: SessionBrowser,
    model: NavigationActions,
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = filter.query,
        onValueChange = { model.filter(filter.copy(query = it)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Search sessions") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        shape = MaterialTheme.shapes.medium,
        singleLine = true,
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = {
            if (filter.query.isNotEmpty()) {
                IconButton(
                    onClick = { model.filter(filter.copy(query = "")) },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Outlined.Close, "Clear search")
                }
            }
        },
    )
}

private fun LazyListScope.sessionRows(
    ui: WorkbenchState,
    overview: SessionOverview,
    index: SessionIndex,
    model: NavigationActions,
    enabled: Boolean,
) {
    val status = ui.sessionFilter
    overview.visible.forEach { (label, sessions, pinned) ->
        if (status == SessionFilter.ALL || overview.visible.size > 1 || label != "Recent" || pinned) {
            item {
                Text(
                    (if (pinned) "Pinned project · " else "") + label + " · " + sessions.size,
                    Modifier.padding(horizontal = 10.dp, vertical = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        items(sessions, key = { it.id }, contentType = { "session" }) { session ->
            SessionRow(ui, session, model, enabled, index.projectName(session.id))
        }
    }
}

@Composable private fun SessionRow(
    ui: WorkbenchState,
    session: CodeSession,
    model: NavigationActions,
    enabled: Boolean,
    project: String?,
) {
    val rowEnd = if (ui.projects != null || ui.access?.renameSessions == true) 4.dp else 12.dp
    val focus = LocalFocusManager.current
    val currentTask = ui.selected?.id == session.id
    Surface(
        onClick = {
            focus.clearFocus()
            model.selectId(session.id)
        },
        modifier = Modifier.semantics { selected = currentTask },
        enabled = enabled && !currentTask,
        shape = MaterialTheme.shapes.medium,
        color = if (currentTask) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = rowEnd, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SessionLabel(
                session,
                session.needsApproval(ui.access),
                session.needsReply(ui.access),
                project,
                ui.projects?.item(session.id)?.pinned == true,
                Modifier.weight(1f),
            )
            Organize(ui, session, model)
        }
    }
}

@Composable private fun EmptyFilter(
    status: SessionFilter,
    onClear: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Caption(
            when (status) {
                SessionFilter.PINNED -> "No pinned sessions here."
                SessionFilter.ATTENTION -> "Nothing needs your attention here."
                SessionFilter.REVIEW -> "No sessions are ready for review here."
                else -> "No active sessions here."
            },
        )
        TextButton(onClear) { Text("Show all statuses") }
    }
}

@Composable private fun StatusFilters(
    overview: SessionOverview,
    selected: SessionFilter,
    onChange: (SessionFilter) -> Unit,
) {
    fun toggle(status: SessionFilter) = onChange(if (selected == status) SessionFilter.ALL else status)

    StatusChip("All sessions · ${overview.total}", selected == SessionFilter.ALL) { onChange(SessionFilter.ALL) }
    if (overview.review > 0 || selected == SessionFilter.REVIEW) {
        StatusChip("Ready for review · ${overview.review}", selected == SessionFilter.REVIEW) { toggle(SessionFilter.REVIEW) }
    }
    if (overview.pinned > 0 || selected == SessionFilter.PINNED) {
        StatusChip("Pinned · ${overview.pinned}", selected == SessionFilter.PINNED) { toggle(SessionFilter.PINNED) }
    }
    if (overview.active > 0 || selected == SessionFilter.ACTIVE) {
        StatusChip("Active · ${overview.active}", selected == SessionFilter.ACTIVE) { toggle(SessionFilter.ACTIVE) }
    }
    if (overview.attention > 0 || selected == SessionFilter.ATTENTION) {
        StatusChip("Needs you · ${overview.attention}", selected == SessionFilter.ATTENTION) { toggle(SessionFilter.ATTENTION) }
    }
}

@Composable private fun StatusChip(
    text: String,
    selected: Boolean,
    toggle: () -> Unit,
) {
    FilterChip(
        selected,
        toggle,
        label = { Text(text) },
        leadingIcon = if (selected) ({ Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) }) else null,
    )
}

@Composable private fun SessionLabel(
    session: CodeSession,
    approval: Boolean,
    reply: Boolean,
    project: String?,
    pinned: Boolean,
    modifier: Modifier,
) {
    val status =
        when {
            approval && reply -> "Approval and reply needed"
            approval -> "Approval needed"
            reply -> "Reply needed"
            session.compaction?.state == "compacting" -> "Compacting context…"
            else -> session.taskStatus()
        }
    val colors = MaterialTheme.colorScheme
    val color =
        when {
            session.state == "failed" || session.state == "blocked" || session.checkFailed -> colors.error
            session.active || approval || reply -> colors.primary
            else -> colors.onSurfaceVariant
        }
    val inline = status.length <= 10 && LocalDensity.current.fontScale <= 1.3f
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                session.title,
                Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
            )
            if (inline) Text(status, style = MaterialTheme.typography.labelMedium, color = color)
        }
        val repository = listOfNotNull("Pinned".takeIf { pinned }, session.repository, project).distinct().joinToString(" · ")
        if (session.chatOnly) Caption("Chat") else RepositoryIdentity(repository, session.branch, session.host, compact = true)
        if (!inline) Text(status, style = MaterialTheme.typography.labelMedium, color = color)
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
        val access = ui.access
        val advice =
            when {
                !empty -> "Try a different search or project."
                access?.repositoryOptional == true && access.canCreate -> "Start a chat or choose a repository."
                ui.access?.canStartSession == true -> "Start a new task to work on a repository."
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

private fun LazyListScope.sessionFilters(
    ui: WorkbenchState,
    model: NavigationActions,
    overview: SessionOverview,
    index: SessionIndex,
    canArchive: Boolean,
) {
    val filter = ui.browser
    val status = ui.sessionFilter
    if (canArchive || overview.hasFilters || status != SessionFilter.ALL) {
        item {
            val focus = LocalFocusManager.current
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!filter.archived || !canArchive) {
                    StatusFilters(overview, status) {
                        focus.clearFocus()
                        model.filterStatus(it)
                    }
                }
                if (canArchive) {
                    FilterChip(
                        filter.archived,
                        { model.filter(filter.copy(archived = !filter.archived)) },
                        label = { Text("Archived · ${index.archivedCount}") },
                    )
                }
            }
        }
    }
}
