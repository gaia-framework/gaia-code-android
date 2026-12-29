package com.gaiaframework.code.android.feature.session.editor

import com.gaiaframework.code.MergePreview
import com.gaiaframework.code.android.core.model.Source
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState

/** Hold the base and edit together. Inactive clean tabs only need a path. */
data class FileEdit(
    val file: Source,
    val text: String,
    val version: Long,
    val merge: MergePreview? = null,
    val storage: DraftStorage = DraftStorage.TEMPORARY,
)

/** Only coordinates survive tab switches. A tab never keeps a WebView or an HTML copy alive. */
data class ReadingPosition(
    val section: String? = null,
    val scrollY: Int = 0,
)

internal fun WorkbenchState.showFile(
    edit: FileEdit,
    section: String? = null,
): WorkbenchState {
    val path = edit.file.path
    val prior =
        if (activeDirty && opened != null && editedAt != null && opened.path != path) {
            parked + (opened.path to FileEdit(opened, buffer, editedAt, merge, draftStorage))
        } else {
            parked
        }
    return copy(
        opened = edit.file,
        buffer = edit.text,
        editedAt = edit.version,
        merge = edit.merge,
        draftStorage = edit.storage,
        parked = prior - path,
        recentFiles = if (path in recentFiles) recentFiles else recentFiles + path,
        readingPositions = if (section == null) readingPositions else readingPositions + (path to ReadingPosition(section)),
        previewModes = if (section == null) previewModes else previewModes + (path to true),
        recovered = recovered.filterNot { it.path == path },
        reviewingDraft = false,
        panel = Panel.FILES,
    )
}

internal fun WorkbenchState.afterClosing(path: String): WorkbenchState {
    val remaining = recovered.filterNot { it.path == path }
    val closeActive = opened?.path == path
    val next =
        copy(
            opened = opened.takeUnless { closeActive },
            buffer = if (closeActive) "" else buffer,
            editedAt = editedAt.takeUnless { closeActive },
            merge = merge.takeUnless { closeActive },
            draftStorage = if (closeActive) DraftStorage.TEMPORARY else draftStorage,
            recentFiles = recentFiles - path,
            previewModes = previewModes - path,
            readingPositions = readingPositions - path,
            parked = parked - path,
            recovered = remaining,
            reviewingDraft = remaining.isNotEmpty() && (reviewingDraft || closeActive && parked.isEmpty()),
        )
    if (next.opened != null || next.reviewingDraft) return next
    val sibling = next.parked.values.lastOrNull() ?: return next
    return next.showFile(sibling)
}

internal fun WorkbenchState.storageFor(
    path: String,
    status: DraftStorage,
): WorkbenchState {
    if (opened?.path == path) return copy(draftStorage = status)
    val edit = parked[path] ?: return this
    return copy(parked = parked + (path to edit.copy(storage = status)))
}
