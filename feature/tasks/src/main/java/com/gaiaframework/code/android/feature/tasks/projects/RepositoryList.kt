package com.gaiaframework.code.android.feature.tasks.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.RelatedTask
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.review.PrimaryPullRequest
import com.gaiaframework.code.android.feature.review.RelatedPullRequest
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState

@Composable
internal fun RepositoryList(
    session: CodeSession,
    ui: WorkbenchState,
    live: Boolean,
    close: () -> Unit,
    open: (RelatedTask?, Panel) -> Unit,
) {
    val links = LocalUriHandler.current
    val searchable = session.relatedTasks.size >= 5
    var query by remember(session.id, searchable) { mutableStateOf("") }
    val rows = session.repositoryRows(ui.verified).filter { it.matches(query.trim()) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier
                .padding(16.dp)
                .widthIn(max = 540.dp)
                .heightIn(max = 720.dp)
                .fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column {
                Text("Repositories", Modifier.padding(20.dp), style = MaterialTheme.typography.headlineSmall)
                if (searchable) {
                    OutlinedTextField(
                        query,
                        { query = it },
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        label = { Text("Repository, host or branch") },
                        singleLine = true,
                    )
                }
                CompositionLocalProvider(LocalUriHandler provides links) {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = searchable)) {
                        if (rows.isEmpty()) item { Text("No matching repositories", Modifier.padding(20.dp)) }
                        itemsIndexed(rows, key = { _, row -> row.child?.id ?: session.id }) { index, row ->
                            if (index > 0) HorizontalDivider()
                            val canOpen = if (row.child == null) !ui.busy else ui.canOpenRelated
                            RepositoryRow(session, row, canOpen && !live) { panel -> open(row.child, panel) }
                        }
                    }
                }
                HorizontalDivider()
                TextButton(close, Modifier.align(Alignment.End).padding(horizontal = 12.dp, vertical = 4.dp)) { Text("Done") }
            }
        }
    }
}

@Composable
private fun RepositoryRow(
    session: CodeSession,
    row: RepositoryItem,
    enabled: Boolean,
    open: (Panel) -> Unit,
) {
    val current = row.child == null
    val colors = MaterialTheme.colorScheme
    val surface = if (current) Modifier.background(colors.primary.copy(alpha = 0.09f)) else Modifier
    Column(surface.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .semantics { selected = current }
                .clickable(enabled, role = Role.Button, onClickLabel = "Open task") { open(Panel.TASK) }
                .padding(start = 20.dp, top = 12.dp, end = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (current) "${row.name} · Current" else row.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (current) colors.primary else colors.onSurface,
                )
                Caption("${row.host} · ${row.branch}")
                Text(
                    row.status,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (row.alert) colors.error else colors.onSurfaceVariant,
                )
            }
            if (enabled) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
        }
        FlowRow(
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            row.diff?.let { TextButton({ open(Panel.CHANGES) }, enabled = enabled) { Text(it) } }
            row.results?.let { label ->
                TextButton({ open(Panel.CHECKS) }, enabled = enabled) {
                    if (row.failed && enabled) Text(label, color = colors.error) else Text(label)
                }
            }
            if (row.child == null) PrimaryPullRequest(session) else RelatedPullRequest(row.child)
        }
    }
}
