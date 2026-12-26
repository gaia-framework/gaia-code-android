package com.gaiaframework.code.android.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.SpeechActions
import com.gaiaframework.code.android.feature.session.SpeechState
import com.gaiaframework.code.android.feature.session.TurnHistory
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.NumberFormat

@Composable
internal fun HistoryNavigation(
    task: CodeSession,
    history: TurnHistory,
    state: LazyListState,
    showControls: Boolean,
) {
    val total = task.turnCount
    if (total <= 40) return
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    val formatter = remember { NumberFormat.getIntegerInstance() }
    val position by remember(total, state) {
        derivedStateOf {
            val first =
                state.layoutInfo.visibleItemsInfo.firstOrNull {
                    it.offset + it.size > minOf(it.size / 2, 64)
                }
            if (!state.canScrollForward) total else (first?.index ?: state.firstVisibleItemIndex).coerceIn(1, total)
        }
    }
    // One slot for the repository header. Keep full rows on either side of the viewport warm.
    LaunchedEffect(task.id, task.historyStart, state) {
        if (task.historyStart == 0) return@LaunchedEffect
        snapshotFlow { (state.firstVisibleItemIndex - 1).coerceAtLeast(0) / 6 }
            .collectLatest { history.load(it * 6) }
    }

    if (!showControls) return

    fun jump(index: Int) {
        choosing = false
        scope.launch { state.scrollToItem(index) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Tool(Icons.Outlined.VerticalAlignTop, "First turn") { jump(0) }
        TextButton(
            onClick = { choosing = true },
            modifier = Modifier.weight(1f).semantics { contentDescription = "Jump to turn" },
        ) {
            Text(
                "Turn ${formatter.format(position)} of ${formatter.format(total)}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        Tool(Icons.Outlined.VerticalAlignBottom, "Latest turn") { jump(total) }
    }
    if (choosing) {
        var input by remember { mutableStateOf("") }
        val value = input.toIntOrNull()?.takeIf { it in 1..total }
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("Jump to turn") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { if (it.length <= 10 && it.all(Char::isDigit)) input = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { value?.let(::jump) }),
                    label = { Text("Turn number") },
                    supportingText = { Text("1 to ${formatter.format(total)}") },
                    isError = input.isNotEmpty() && value == null,
                )
            },
            confirmButton = {
                TextButton(onClick = { value?.let(::jump) }, enabled = value != null) { Text("Go") }
            },
            dismissButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun HistoryPlaceholder(
    index: Int,
    failed: Boolean,
    history: TurnHistory,
) {
    val scope = rememberCoroutineScope()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 96.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (failed) {
            Caption("Couldn’t load turn ${index + 1}")
            TextButton({ scope.launch { history.load(index, retry = true) } }) { Text("Retry") }
        } else {
            Caption("Loading turn ${index + 1}…")
        }
    }
}

@Composable
internal fun CallHistoryNavigation(
    state: SpeechState,
    speech: SpeechActions,
) {
    Row(Modifier.fillMaxWidth()) {
        if (state.before != null) {
            TextButton(onClick = speech::previousCalls, enabled = !state.loadingHistory) { Text("Older calls") }
        }
        if (state.after != null) {
            TextButton(onClick = speech::nextCalls, enabled = !state.loadingHistory) { Text("Newer calls") }
        }
    }
}
