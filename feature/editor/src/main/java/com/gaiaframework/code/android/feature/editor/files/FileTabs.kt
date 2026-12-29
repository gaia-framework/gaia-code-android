package com.gaiaframework.code.android.feature.editor.files

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.editor.EditorActions

@Composable
internal fun FileTabs(
    ui: WorkbenchState,
    model: EditorActions,
) {
    val paths = ui.recentFiles
    val selected = ui.pendingDraft?.path ?: ui.opened?.path
    val names = remember(paths) { paths.groupingBy { it.substringAfterLast('/') }.eachCount() }
    val state = rememberLazyListState()
    var choosing by remember { mutableStateOf(false) }
    val width by remember(state) { derivedStateOf { state.layoutInfo.viewportSize.width } }
    LaunchedEffect(selected, paths, width, ui.activeDirty) {
        val index = paths.indexOf(selected)
        if (index < 0 || width <= 0) return@LaunchedEffect
        val layout = state.layoutInfo
        val tab = layout.visibleItemsInfo.firstOrNull { it.index == index }
        if (tab == null || tab.offset < layout.viewportStartOffset || tab.offset + tab.size > layout.viewportEndOffset) {
            state.scrollToItem(index)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            Modifier.weight(1f),
            state = state,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(paths, key = { it }) { path ->
                val title = path.substringAfterLast('/')
                val name = if (names[title] == 1) title else path
                FilterChip(
                    selected = path == selected,
                    enabled = !ui.busy,
                    onClick = { model.open(path) },
                    label = {
                        Text(
                            if (ui.modified(path)) "• $name" else name,
                            Modifier.widthIn(max = 210.dp),
                            maxLines = 1,
                            overflow = TextOverflow.StartEllipsis,
                        )
                    },
                )
            }
        }
        Tool(Icons.AutoMirrored.Outlined.List, "Open files", !ui.busy) { choosing = true }
    }
    if (choosing) {
        var query by remember { mutableStateOf("") }
        val matches = remember(paths, query) { paths.filter { it.contains(query.trim(), ignoreCase = true) } }
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("Open files (${paths.size})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Filter open files") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (matches.isEmpty()) Text("No matching files")
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(matches, key = { it }) { path ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable(enabled = !ui.busy) {
                                        choosing = false
                                        model.open(path)
                                    }.padding(vertical = 12.dp),
                            ) {
                                val colors = MaterialTheme.colorScheme
                                Text(
                                    path,
                                    color = if (path == selected) colors.primary else colors.onSurface,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                if (ui.modified(path)) Text("Unsaved edits", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ choosing = false }) { Text("Close") } },
        )
    }
}
