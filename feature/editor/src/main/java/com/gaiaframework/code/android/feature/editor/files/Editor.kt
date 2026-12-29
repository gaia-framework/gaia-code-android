package com.gaiaframework.code.android.feature.editor.files

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Confirm
import com.gaiaframework.code.android.core.designsystem.CopyPath
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.core.model.Source
import com.gaiaframework.code.android.feature.editor.documents.DocumentPreview
import com.gaiaframework.code.android.feature.editor.documents.DocumentTools
import com.gaiaframework.code.android.feature.editor.documents.documentType
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.editor.DraftStorage
import com.gaiaframework.code.android.feature.session.editor.EditorActions

@Composable fun Files(
    ui: WorkbenchState,
    model: EditorActions,
) {
    ui.pendingDraft?.let {
        DraftPanel(ui, it, model)
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = maxWidth >= 700.dp
        // Keep the picker on screen until the requested file actually arrives.
        // A failed read leaves the list and the previous draft intact.
        var browsing by remember(ui.opened?.path) { mutableStateOf(false) }
        BackHandler(browsing && !split) { browsing = false }
        val listState = rememberLazyListState()
        LaunchedEffect(ui.selected?.id, ui.fileBrowser.query, ui.fileBrowser.pageNumber) {
            listState.scrollToItem(0)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (split || ui.opened == null || browsing) {
                Column(if (split) Modifier.width(252.dp) else Modifier.weight(1f)) {
                    if (!split && ui.opened != null) {
                        Button({ browsing = false }, enabled = !ui.busy) { Text("Return to file") }
                    }
                    FileNavigation(ui, model, listState) { browsing = false }
                }
            }
            if (split || !browsing) {
                ui.opened?.let { file ->
                    key(file.path) {
                        Column(Modifier.weight(1f)) {
                            Editor(ui, file, model, if (split) null else ({ browsing = true }))
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun ColumnScope.Editor(
    ui: WorkbenchState,
    file: Source,
    model: EditorActions,
    browse: (() -> Unit)?,
) {
    var discard by remember { mutableStateOf(false) }
    val typeOfFile = documentType(file.path)
    val text = ui.buffer
    val preview = ui.previewModes[file.path] ?: (typeOfFile != null && !ui.activeDirty)
    val canSave = ui.canSaveFile

    Row(verticalAlignment = Alignment.CenterVertically) {
        Tool(Icons.Outlined.Close, "Close file", !ui.busy) { if (ui.activeDirty) discard = true else model.open(null) }
        Text(
            file.path + (if (ui.activeDirty) " •" else ""),
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            style = MaterialTheme.typography.titleSmall,
        )
        CopyPath(file.path)
        Button(model::save, enabled = canSave) { Text("Save") }
    }

    if (discard) Confirm("Discard file edits?", file.path, "Discard", { discard = false }, model::discard)
    DocumentTools(ui, model, preview, model::preview, browse)
    if (typeOfFile != null && preview) {
        DocumentPreview(file.path, text, typeOfFile, model, ui.selected?.id, ui.readingPositions[file.path], ui.canShell)
        return
    }
    if (ui.canPreviewMerge || ui.merge != null) MergeTools(ui, model.tools)
    if (ui.editedAt != ui.selected?.version) {
        Caption("The checkout changed. Verify this draft against the latest file before saving.")
        Button(model::checkLatest, enabled = !ui.busy && ui.verified && ui.shell == null) { Text("Check latest revision") }
    } else if (ui.shell != null) {
        Caption("Close the snapshot terminal before saving.")
    } else {
        Caption("Retained checkout · ${file.revision.take(12)}")
    }
    if (ui.activeDirty || ui.draftStorage == DraftStorage.FAILED) {
        when (ui.draftStorage) {
            DraftStorage.TEMPORARY -> Caption("Edits are temporary with this pairing.")
            DraftStorage.WRITING -> Caption("Saving draft on this device…")
            DraftStorage.SAVED -> Caption("Encrypted draft saved on this device")
            DraftStorage.FAILED -> Text("Couldn’t update the draft on this device.", color = MaterialTheme.colorScheme.error)
        }
    }
    val type = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface)
    val numbers = remember(text) { (1..(text.count { it == '\n' } + 1)).joinToString("\n") }
    val scroll = rememberScrollState()
    val color = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .weight(1f)
            .verticalScroll(scroll)
            .padding(vertical = 10.dp),
    ) {
        Text(
            numbers,
            Modifier.background(color.surfaceContainerHigh).padding(horizontal = 6.dp),
            style = type,
            textAlign = TextAlign.End,
            color = color.onSurfaceVariant,
        )
        BasicTextField(
            text,
            model::edit,
            Modifier.weight(1f).horizontalScroll(rememberScrollState()).widthIn(min = 280.dp).padding(start = 8.dp).onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.isCtrlPressed && e.key == Key.S && canSave) {
                    model.save()
                    true
                } else {
                    false
                }
            },
            enabled = !ui.busy,
            textStyle = type,
            cursorBrush = SolidColor(color.primary),
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                ),
        )
    }
}
