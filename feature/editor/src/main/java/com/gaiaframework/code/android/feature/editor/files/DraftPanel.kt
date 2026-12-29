package com.gaiaframework.code.android.feature.editor.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Confirm
import com.gaiaframework.code.android.core.model.EditorDraft
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.editor.EditorActions

@Composable
internal fun DraftPanel(
    ui: WorkbenchState,
    draft: EditorDraft,
    model: EditorActions,
) {
    var confirm by remember(draft) { mutableStateOf(false) }
    val sameVersion = ui.selected?.version == draft.version
    Column(Modifier.fillMaxSize().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Unsaved file edits", style = MaterialTheme.typography.titleMedium)
        if (ui.recentFiles.size > 1) FileTabs(ui, model)
        Text(draft.path, style = MaterialTheme.typography.titleSmall)
        Caption("Local draft · ${draft.revision.take(12)}")
        Caption(
            when {
                !sameVersion -> "This task changed. Check the file and merge base again before restoring your edits."
                !ui.verified -> "Refresh to verify this checkout before restoring."
                ui.shell != null -> "Close the terminal before restoring."
                else -> "Restore reopens the editor. Nothing is written to the checkout until you save."
            },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(model::restoreDraft, enabled = sameVersion && ui.verified && !ui.busy && ui.shell == null) {
                Text("Restore draft")
            }
            if (!sameVersion) {
                OutlinedButton(model::checkLatest, enabled = ui.verified && !ui.busy && ui.shell == null) {
                    Text("Check latest revision")
                }
            }
            OutlinedButton({ confirm = true }, enabled = !ui.busy) { Text("Discard draft") }
            TextButton(model::leaveRecovery, enabled = !ui.busy) { Text("Back to files") }
        }
        if (draft.text.isEmpty()) Caption("Empty file")
        SelectionContainer(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(draft.text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
    }
    if (confirm) Confirm("Discard local draft?", draft.path, "Discard", { confirm = false }, model::discard)
}
