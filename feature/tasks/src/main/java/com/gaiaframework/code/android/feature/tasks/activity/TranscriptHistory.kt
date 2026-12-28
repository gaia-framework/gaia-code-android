package com.gaiaframework.code.android.feature.tasks.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.conversation.TurnHistory
import com.gaiaframework.code.android.feature.session.speech.SpeechActions
import com.gaiaframework.code.android.feature.session.speech.SpeechState
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** Absolute row keys keep the first visible turn anchored as neighboring pages arrive. */
@Composable
internal fun ObserveTranscript(
    task: CodeSession,
    history: TurnHistory,
    state: LazyListState,
) {
    if (task.historyStart == 0 || task.turnCount <= 0) return
    val last = task.turnCount - 1
    LaunchedEffect(task.id, task.historyStart, last, state) {
        // The repository occupies row zero. Ignore trailing review details and call rows.
        snapshotFlow {
            val firstVisible = (state.firstVisibleItemIndex - 1).coerceIn(0, last)
            val lastVisible =
                (
                    state.layoutInfo.visibleItemsInfo
                        .lastOrNull()
                        ?.index ?: 0
                ) - 1
            firstVisible..lastVisible.coerceIn(firstVisible, last)
        }.conflate().collect { range ->
            // Finish the current request during a fling, then fetch only the newest viewport.
            history.load(range.first, range.last)
        }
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
            Caption("Couldn’t load messages.")
            TextButton({ scope.launch { history.load(index, retry = true) } }) { Text("Retry") }
        } else {
            Caption("Loading messages…")
        }
    }
}

@Composable
internal fun CallHistoryNavigation(
    state: SpeechState,
    speech: SpeechActions,
) {
    FlowRow(Modifier.fillMaxWidth()) {
        if (state.before != null) {
            TextButton(onClick = speech::previousCalls, enabled = !state.loadingHistory) { Text("Earlier messages") }
        }
        if (state.after != null) {
            TextButton(onClick = speech::nextCalls, enabled = !state.loadingHistory) { Text("Later messages") }
        }
    }
}
