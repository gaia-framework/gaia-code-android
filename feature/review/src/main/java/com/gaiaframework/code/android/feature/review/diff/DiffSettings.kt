package com.gaiaframework.code.android.feature.review.diff

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption

internal val diffSaver =
    listSaver<DiffOptions, Boolean>(
        save = { listOf(it.split, it.wrap, it.words, it.whitespace, it.imports) },
        restore = { DiffOptions(it[0], it[1], it[2], it[3], it[4]) },
    )

@Composable
internal fun DiffSettings(
    options: DiffOptions,
    update: (DiffOptions) -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton({ visible = true }) {
            Icon(Icons.Outlined.Tune, null)
            Spacer(Modifier.width(6.dp))
            Text("Diff options")
        }
        if (options.filtered) {
            TextButton({ update(options.copy(imports = false, whitespace = false)) }) { Text("Show all lines") }
        }
    }
    if (options.filtered) Caption("Lines filtered. Show all lines before staging or approving the full change.")
    if (visible) {
        var draft by remember(options) { mutableStateOf(options) }
        AlertDialog(
            onDismissRequest = { visible = false },
            title = { Text("Diff options") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Option("Side by side", draft.split) { draft = draft.copy(split = it) }
                    Option("Word wrap", draft.wrap) { draft = draft.copy(wrap = it) }
                    Option("Highlight changed words", draft.words) { draft = draft.copy(words = it) }
                    Option("Hide whitespace-only edits", draft.whitespace) { draft = draft.copy(whitespace = it) }
                    Option("Hide import lines", draft.imports) { draft = draft.copy(imports = it) }
                    Caption("Filters change the preview only. Added and deleted files use a single column.")
                }
            },
            confirmButton = {
                TextButton({
                    update(draft)
                    visible = false
                }) { Text("Apply") }
            },
            dismissButton = { TextButton({ visible = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Option(
    label: String,
    selected: Boolean,
    change: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(selected, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(selected, null)
        Text(label)
    }
}
