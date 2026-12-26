package com.gaiaframework.code.android.feature.tasks

import android.content.ClipData
import android.os.PersistableBundle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.ActivityDetail
import com.gaiaframework.code.RunEntry
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.review.InlinePatch
import com.gaiaframework.code.android.feature.session.TaskActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private fun Modifier.disclose(
    open: Boolean,
    change: () -> Unit,
) = semantics { stateDescription = if (open) "Expanded" else "Collapsed" }.clickable(role = Role.Button, onClick = change)

@Composable internal fun ToolGroup(
    run: String,
    group: ActivityBlock,
    model: TaskActions,
    canOpenFile: Boolean,
) {
    var open by rememberSaveable(run, group.first.id, group.first.at) { mutableStateOf(false) }
    val title = remember(group) { group.summary() }
    val state = group.state
    val colors = MaterialTheme.colorScheme
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .disclose(open) { open = !open }
                .heightIn(min = 48.dp)
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusMark(state)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            val failures = group.entries.count { it.state == "failed" }
            if (failures > 0) Text("$failures failed", style = MaterialTheme.typography.labelMedium, color = colors.error)
            if (state == "stopped") Caption("Stopped")
            DisclosureArrow(open)
        }
        if (open) {
            Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    ActivityItems(group.entries, { index, entry -> entry.id ?: "action-$index" }) { _, entry ->
                        ToolRow(run, entry, model, canOpenFile)
                    }
                }
            }
        }
    }
}

@Composable private fun StatusMark(state: String?) {
    val colors = MaterialTheme.colorScheme
    val size = Modifier.size(17.dp)
    when (state) {
        "running" -> CircularProgressIndicator(size, strokeWidth = 2.dp)
        "completed" -> Icon(Icons.Outlined.CheckCircleOutline, "Completed", size, colors.onSurfaceVariant)
        "failed" -> Icon(Icons.Outlined.ErrorOutline, "Failed", size, colors.error)
        "stopped" -> Icon(Icons.Outlined.StopCircle, "Stopped", size, colors.onSurfaceVariant)
        else -> Icon(Icons.Outlined.Terminal, null, size, colors.onSurfaceVariant)
    }
}

@Composable internal fun DisclosureArrow(expanded: Boolean) {
    val arrow = if (expanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight
    Icon(arrow, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun ToolRow(
    run: String,
    entry: RunEntry,
    model: TaskActions,
    canOpenFile: Boolean,
) {
    val command = entry.command?.takeIf { it.isNotBlank() }
    val path = entry.path?.takeIf { it.isNotBlank() }
    val colors = MaterialTheme.colorScheme
    val hasDetail = entry.hasDetail && entry.id != null
    var expanded by rememberSaveable(run, entry.id) { mutableStateOf(false) }
    val open = hasDetail && expanded
    val clickable = if (hasDetail) Modifier.disclose(open) { expanded = !open } else Modifier
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .then(clickable)
                .heightIn(min = 48.dp)
                .padding(vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusMark(entry.state)
            Column(Modifier.weight(1f)) {
                val label = command ?: path ?: entry.text
                Text(
                    label,
                    style = if (command != null) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    fontFamily = if (command != null) FontFamily.Monospace else null,
                    overflow = TextOverflow.Ellipsis,
                    maxLines =
                        when {
                            open -> Int.MAX_VALUE
                            command != null -> 3
                            else -> 2
                        },
                )
                val state = entry.state?.replaceFirstChar { it.uppercase() }
                val operation = if (path == null) null else entry.operation?.replaceFirstChar { it.uppercase() }
                val metadata = listOfNotNull(operation, state, shortTime(entry.at)).joinToString(" · ")
                Text(metadata, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
            val added = if (colors.surface.luminance() < 0.4f) Color(0xFF91E8B4) else Color(0xFF006835)
            entry.additions?.takeIf { it >= 0 }?.let { Text("+$it", color = added, style = MaterialTheme.typography.labelMedium) }
            entry.deletions?.takeIf { it >= 0 }?.let { Text("−$it", color = colors.error, style = MaterialTheme.typography.labelMedium) }
            if (hasDetail) DisclosureArrow(open)
        }
        if (command != null) CopyText("Copy command", command)
        if (canOpenFile && path != null && entry.operation in setOf("edit", "create", "read")) {
            Tool(Icons.AutoMirrored.Outlined.OpenInNew, "Open $path") { model.openActivityFile(entry) }
        }
    }
    if (open) key(run, entry) { EntryDetail(run, entry, model) }
}

@Composable internal fun CopyText(
    label: String,
    text: String,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    Tool(Icons.Outlined.ContentCopy, label) {
        scope.launch {
            val data = ClipData.newPlainText(label, text)
            data.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            clipboard.setClipEntry(ClipEntry(data))
        }
    }
}

@Composable private fun EntryDetail(
    run: String,
    entry: RunEntry,
    model: TaskActions,
) {
    // Discard the capture on collapse. Never put command output or patch text in saved instance state.
    var detail by remember { mutableStateOf<ActivityDetail?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(retry) {
        failed = false
        loading = true
        try {
            detail = model.activityDetail(run, entry)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    val result = detail
    val output = result?.output
    val patch = result?.patch
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
            when {
                loading -> Caption("Loading details…")
                failed -> TextButton({ retry++ }) { Text("Couldn’t load details. Try again") }
                result == null -> Caption("This capture is no longer available.")
                output.isNullOrEmpty() && patch.isNullOrEmpty() -> Caption("No output recorded.")
                else -> {
                    if (!patch.isNullOrEmpty()) {
                        InlinePatch(patch, entry.path)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Changes in this edit", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                            CopyText(if (result.truncated) "Copy partial patch" else "Copy patch", patch)
                        }
                    }
                    if (!output.isNullOrEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Output", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                            CopyText("Copy output", output)
                        }
                        SelectionContainer(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                            Text(output, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
            if (result?.truncated == true) Caption("Capture truncated")
        }
    }
}
