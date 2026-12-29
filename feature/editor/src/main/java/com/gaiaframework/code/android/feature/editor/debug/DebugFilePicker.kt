package com.gaiaframework.code.android.feature.editor.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.DebugRuntime
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.model.FILE_QUERY_LIMIT
import com.gaiaframework.code.android.core.model.FileBrowser
import com.gaiaframework.code.android.core.model.Shell
import com.gaiaframework.code.android.feature.session.editor.DebugActions
import kotlinx.coroutines.delay

@Composable
internal fun DebugFilePicker(
    runtime: DebugRuntime,
    lease: Shell,
    actions: DebugActions,
    enabled: Boolean,
    sourceFor: String? = null,
    select: (String) -> Unit,
) {
    val projects = sourceFor == null && runtime.id.startsWith("dotnet")
    val web = sourceFor == null && runtime.id == "browser"
    val title =
        when {
            sourceFor != null -> "Find breakpoint file"
            web -> "Find web apps"
            projects -> "Find projects"
            else -> "Find entry file"
        }
    var open by remember(runtime, lease.id, sourceFor) { mutableStateOf(false) }
    TextButton({ open = true }, enabled = enabled) { Text(title) }
    if (!open) return
    val initial =
        when {
            web -> ".html"
            projects -> ".csproj"
            sourceFor != null -> runtime.initialSources(sourceFor).singleOrNull().orEmpty()
            else -> runtime.extensions.singleOrNull().orEmpty()
        }
    var browser by remember { mutableStateOf(FileBrowser(query = initial)) }
    val request = browser
    LaunchedEffect(request.query, request.cursors, request.needsLoad) {
        if (!request.needsLoad) return@LaunchedEffect
        delay(200)
        val result = actions.files(lease, request)
        if (browser === request) {
            browser = result ?: request.copy(error = "Couldn’t load this page. Check that the snapshot is current.")
        }
    }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (projects) Caption("Choose an executable C# project. Search .sln to locate solution folders.")
                if (web) Caption("Choose a Vite HTML entry or a React component.")
                OutlinedTextField(
                    request.query,
                    { if (it.length <= FILE_QUERY_LIMIT) browser = request.search(it) },
                    label = { Text("Search repository") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val entries =
                    remember(request) {
                        request.files.distinct().filter { path ->
                            when {
                                sourceFor != null -> runtime.validSource(sourceFor, path)
                                projects && solution(path) -> DebugRuntime.safePath(path)
                                else -> runtime.valid(path)
                            }
                        }
                    }
                when {
                    request.error != null -> Text(request.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                    request.needsLoad -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    entries.isEmpty() -> Caption("No matching files on this page. Try a different name or extension.")
                    else ->
                        key(request.page) {
                            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
                                items(entries, key = { it }) { path ->
                                    TextButton(
                                        onClick = {
                                            select(path)
                                            open = false
                                        },
                                        enabled = enabled && !(projects && solution(path)),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(path, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                }
                if (request.cursors.isNotEmpty() || request.page?.next != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            { request.move(false)?.let { browser = it } },
                            enabled = request.move(false) != null,
                        ) { Text("Previous") }
                        Caption("Page ${request.pageNumber}")
                        TextButton({ request.move(true)?.let { browser = it } }, enabled = request.page?.next != null) { Text("Next") }
                    }
                }
            }
        },
        confirmButton = { OutlinedButton({ open = false }) { Text("Cancel") } },
    )
}

private fun solution(path: String) = path.endsWith(".sln") || path.endsWith(".slnx")
