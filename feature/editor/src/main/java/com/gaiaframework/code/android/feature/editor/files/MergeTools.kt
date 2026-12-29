package com.gaiaframework.code.android.feature.editor.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.editor.ManagedActions
import com.gaiaframework.code.android.feature.session.editor.MergeChoice

@Composable internal fun MergeTools(
    ui: WorkbenchState,
    tools: ManagedActions,
) {
    val preview = ui.merge
    var open by remember(ui.opened?.path) { mutableStateOf(false) }
    if (ui.activeDirty && preview != null) {
        if (preview.resolved(ui.buffer)) {
            Caption("Merge draft · Review your edits before saving.")
        } else {
            Text("Resolve the conflict markers to enable Save.", color = MaterialTheme.colorScheme.error)
        }
        return
    }
    TextButton({
        open = true
        if (preview == null) tools.preview()
    }, enabled = ui.canPreviewMerge && !ui.busy && !ui.activeDirty) {
        Text("Compare with target")
    }
    if (!open || preview == null) return
    var choice by remember(preview) { mutableStateOf<MergeChoice?>(MergeChoice.AUTO) }
    val text =
        when (choice) {
            MergeChoice.CURRENT -> preview.ours
            MergeChoice.INCOMING -> preview.theirs
            MergeChoice.AUTO -> preview.merged
            null -> preview.base
        }

    fun close() {
        open = false
        tools.choose(null)
    }
    AlertDialog(onDismissRequest = ::close, title = { Text("Merge preview") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Caption(preview.path + " · Target " + preview.mergeRevision.take(10))
            Text(if (preview.conflicts == 0) "No conflicts" else "Conflicts to review · " + preview.conflicts)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(choice == null, { choice = null }, label = { Text("Base") })
                MergeChoice.entries.forEach { item ->
                    FilterChip(choice == item, { choice = item }, label = { Text(item.title) })
                }
            }
            key(choice) {
                Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    SelectionContainer {
                        Text(
                            text.ifEmpty { "(empty file)" },
                            Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
            Caption("Load the selected version into the editor. Nothing changes in the checkout until you save.")
        }
    }, confirmButton = {
        Button({
            tools.choose(choice)
            open = false
        }, enabled = ui.canPreviewMerge && choice != null && !ui.busy) { Text("Use in editor") }
    }, dismissButton = { TextButton(::close) { Text("Cancel") } })
}
