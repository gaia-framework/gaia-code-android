package com.gaiaframework.code.android.feature.tasks.repositories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.code.GitHubRepository
import com.gaiaframework.code.RepositoryChange
import com.gaiaframework.code.RepositoryOperation
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Confirm
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.TaskActions
import com.gaiaframework.code.android.feature.session.projects.RepositoryActions
import com.gaiaframework.code.android.feature.session.projects.RepositoryBrowser
import com.gaiaframework.code.android.feature.session.projects.inUse
import com.gaiaframework.code.android.feature.tasks.composer.GitHubSettings

@Composable
fun GitHubRepositories(
    state: RepositoryBrowser,
    ui: WorkbenchState,
    tasks: TaskActions,
) {
    val actions = tasks.repositories
    var pending by remember(state) { mutableStateOf<RepositoryChange?>(null) }
    Dialog(actions::dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier
                .padding(12.dp)
                .widthIn(max = 560.dp)
                .heightIn(max = 680.dp)
                .fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Header(state, actions, !ui.busy)
                if (state.saving || state.loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 8.dp))
                }
                val focus = LocalFocusManager.current
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        state.notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (state.saving) Caption("Updating Managed Docker…")
                    }
                    val catalog = state.catalog
                    if (catalog == null) {
                        if (state.error != null) item { GitHubSettings(ui.server) }
                        return@LazyColumn
                    }
                    if (!catalog.connected) item { Connection(ui.server) }
                    val rows = if (state.imported) catalog.imported else catalog.available.takeIf { catalog.connected }.orEmpty()
                    item {
                        Caption("Managed Docker · ${catalog.imported.size} of ${catalog.limit} imported")
                        if (!state.imported && catalog.imported.size >= catalog.limit) {
                            Text("Remove an import before adding another repository.")
                        }
                    }
                    if (rows.isEmpty() && (state.imported || catalog.connected)) {
                        item { Text(if (state.imported) "No imported repositories yet." else "No matching repositories.") }
                    }
                    items(rows, key = { it.targetId ?: it.repositoryId }) { row ->
                        HorizontalDivider()
                        RepositoryRow(row, state, ui, tasks) {
                            focus.clearFocus()
                            pending = RepositoryChange(it, row)
                        }
                    }
                    if (!state.imported && (catalog.hasMore || state.page > 1)) item { Pages(state, actions) }
                }
                HorizontalDivider()
                TextButton(actions::dismiss, Modifier.align(Alignment.End), enabled = !state.saving) { Text("Done") }
            }
        }
    }
    pending?.let { change ->
        ConfirmRepositoryChange(change, { pending = null }) {
            pending = null
            actions.apply(change)
        }
    }
}

@Composable
private fun Header(
    state: RepositoryBrowser,
    actions: RepositoryActions,
    enabled: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("GitHub repositories", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        Tool(Icons.Outlined.Refresh, "Reload repositories", enabled && !state.loading, actions::reload)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!state.imported, { actions.show(false) }, { Text("Available") }, enabled = !state.saving)
        FilterChip(state.imported, { actions.show(true) }, { Text("Imported") }, enabled = !state.saving)
    }
    if (!state.imported && state.catalog?.connected != false) {
        OutlinedTextField(
            state.query,
            actions::find,
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            enabled = !state.saving,
            singleLine = true,
            label = { Text("Search GitHub repositories") },
        )
    }
}

@Composable
private fun Pages(
    state: RepositoryBrowser,
    actions: RepositoryActions,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        TextButton({ actions.page(false) }, enabled = !state.saving && state.page > 1) { Text("Previous") }
        Caption("Page ${state.page}")
        TextButton({ actions.page(true) }, enabled = !state.saving && state.catalog?.hasMore == true) { Text("Next") }
    }
}

@Composable
private fun Connection(server: String) {
    Text("Connect GitHub in GAIA Assistant, then reload this list.")
    GitHubSettings(server)
}

@Composable
private fun RepositoryRow(
    row: GitHubRepository,
    state: RepositoryBrowser,
    ui: WorkbenchState,
    tasks: TaskActions,
    confirm: (RepositoryOperation) -> Unit,
) {
    val catalog = state.catalog ?: return
    val visibility = if (row.isPrivate) "Private" else "Public"
    val enabled = !ui.busy && !state.saving
    Column(Modifier.padding(top = 12.dp)) {
        Text(row.repository, style = MaterialTheme.typography.titleMedium)
        Caption(listOfNotNull(visibility, row.branch, row.revision?.take(8)).joinToString(" · "))
        if (state.imported) {
            val id = requireNotNull(row.targetId)
            val used = ui.inUse(id)
            FlowRow {
                if (ui.newTask != null && ui.access?.targets?.any { it.id == id && !it.local } == true) {
                    TextButton({
                        tasks.repositories.dismiss()
                        tasks.draft(ui.newTask?.copy(targetId = id))
                    }, enabled = enabled) { Text("Use") }
                }
                TextButton({ confirm(RepositoryOperation.REFRESH) }, enabled = enabled && catalog.connected) { Text("Refresh") }
                TextButton({ confirm(RepositoryOperation.REMOVE) }, enabled = enabled && !used) {
                    val color = if (enabled && !used) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    Text("Remove", color = color)
                }
            }
            if (used) Caption("Finish active tasks and close this repository before removal.")
        } else if (catalog.isImported(row)) {
            Caption("Already imported")
        } else {
            TextButton(
                { confirm(RepositoryOperation.IMPORT) },
                enabled = enabled && catalog.connected && catalog.imported.size < catalog.limit,
            ) { Text("Import") }
        }
    }
}

@Composable
private fun ConfirmRepositoryChange(
    change: RepositoryChange,
    cancel: () -> Unit,
    accept: () -> Unit,
) {
    val row = change.item
    val source = row.repository + "\nDefault branch · " + row.branch
    val label =
        when (change.operation) {
            RepositoryOperation.IMPORT -> "Import"
            RepositoryOperation.REFRESH -> "Refresh"
            RepositoryOperation.REMOVE -> "Remove"
        }
    val detail =
        when (change.operation) {
            RepositoryOperation.IMPORT -> "Copy this repository to your GAIA server for Managed Docker. Choose a branch in a new task."
            RepositoryOperation.REFRESH -> "Update the source for new tasks. Existing checkouts stay unchanged."
            RepositoryOperation.REMOVE -> "Sessions using this import will become unavailable. The repository on GitHub stays intact."
        }
    Confirm("$label repository?", "$source\n\n$detail", label, cancel, accept)
}
