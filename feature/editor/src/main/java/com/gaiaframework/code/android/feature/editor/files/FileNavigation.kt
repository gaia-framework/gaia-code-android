package com.gaiaframework.code.android.feature.editor.files

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.core.model.FILE_QUERY_LIMIT
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.editor.EditorActions

@Composable
internal fun ColumnScope.FileNavigation(
    ui: WorkbenchState,
    model: EditorActions,
    listState: LazyListState,
    onPick: () -> Unit = {},
) {
    val state = ui.fileBrowser
    val focus = LocalFocusManager.current
    if (ui.opened == null && ui.recentFiles.isNotEmpty()) FileTabs(ui, model)
    OutlinedTextField(
        value = state.query,
        onValueChange = model::searchFiles,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Find a file") },
        singleLine = true,
        enabled = ui.interactive,
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = {
            if (state.query.isNotEmpty()) Tool(Icons.Outlined.Close, "Clear file search") { model.searchFiles("") }
        },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
    if (state.query.length == FILE_QUERY_LIMIT) Caption("Search limit reached · $FILE_QUERY_LIMIT characters")
    if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.error != null) {
        Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.error)
        OutlinedButton(model::retryFiles, enabled = !ui.busy) { Text("Reload files") }
    }
    val page = state.page
    if (page != null) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tool(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous files", !ui.busy && state.pageNumber > 1) {
                focus.clearFocus()
                model.moveFiles(false)
            }
            Caption("Page ${state.pageNumber}")
            Tool(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next files", !ui.busy && page.next != null) {
                focus.clearFocus()
                model.moveFiles(true)
            }
        }
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState) {
        if (state.files.isEmpty() && state.page != null) item { Text("No files found.") }
        items(state.files, key = { it }) { path ->
            FileEntry(path, selected = ui.opened?.path == path, enabled = !ui.busy, modified = ui.modified(path)) {
                focus.clearFocus()
                if (path == ui.opened?.path) onPick() else model.open(path)
            }
        }
    }
}

@Composable
private fun FileEntry(
    path: String,
    selected: Boolean,
    enabled: Boolean,
    modified: Boolean,
    open: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(if (selected) colors.secondaryContainer else colors.surface)
            .semantics { this.selected = selected }
            .clickable(enabled = enabled, onClick = open)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Description, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        Column(Modifier.padding(start = 8.dp)) {
            val label = path.substringAfterLast('/')
            Text(
                if (modified) "• $label" else label,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if ('/' in path) {
                Text(
                    path.substringBeforeLast('/'),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
    HorizontalDivider()
}
