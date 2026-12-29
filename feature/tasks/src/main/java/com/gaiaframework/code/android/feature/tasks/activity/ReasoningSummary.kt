package com.gaiaframework.code.android.feature.tasks.activity

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateSet
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.RunEntry
import com.gaiaframework.code.android.core.designsystem.Caption

private val collapsedSaver =
    listSaver<SnapshotStateSet<String>, String>(
        save = { it.toList() },
        restore = { keys -> mutableStateSetOf<String>().apply { addAll(keys) } },
    )

/** Keep only the collapsed keys above the lazy list, never the summary text. */
@Composable internal fun rememberCollapsedSummaries(runId: String) =
    rememberSaveable(runId, saver = collapsedSaver) {
        mutableStateSetOf<String>()
    }

@Composable internal fun ReasoningSummary(
    entry: RunEntry,
    number: Int,
    count: Int,
    collapsed: SnapshotStateSet<String>,
) {
    val colors = MaterialTheme.colorScheme
    val multiple = count > 1
    val suffix = if (multiple) " · $number of $count" else ""
    val identity = entry.id ?: "${entry.at}-$number"
    val expanded = !multiple || identity !in collapsed
    val action =
        if (multiple) {
            Modifier
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .clickable(role = Role.Button, onClickLabel = if (expanded) "Hide summary" else "Show summary") {
                    if (expanded) collapsed.add(identity) else collapsed.remove(identity)
                }.heightIn(min = 48.dp)
        } else {
            Modifier.padding(top = 6.dp)
        }

    Surface(
        Modifier.fillMaxWidth().padding(start = 10.dp, top = 5.dp, bottom = 5.dp),
        shape = MaterialTheme.shapes.medium,
        color = colors.secondaryContainer.copy(alpha = 0.55f),
        contentColor = colors.onSurface,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().then(action).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Reasoning summary$suffix", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
                    Caption(shortTime(entry.at))
                }
                if (multiple) DisclosureArrow(expanded)
            }
            if (expanded) {
                SelectionContainer(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                    Text(entry.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
