package com.gaiaframework.code.android.feature.session.editor

import com.gaiaframework.code.BrowserEvidence
import com.gaiaframework.code.CodeExtension
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.GuestResult
import com.gaiaframework.code.android.feature.session.SessionStore

enum class MergeChoice(
    val title: String,
) {
    CURRENT("Current"),
    INCOMING("Incoming"),
    AUTO("Auto merge"),
}

class ViewportCheck(
    val extension: CodeExtension,
    val evidence: BrowserEvidence,
    val exitCode: Int,
)

class GuestReport(
    val extension: CodeExtension,
    val revision: String,
    val result: GuestResult,
    previous: GuestReport? = null,
) {
    // Only retain captures for this exact page, session and revision. No
    // history of whole task snapshots, shell output or detached credentials.
    val checks: List<ViewportCheck> =
        result.evidence
            ?.let { current ->
                val prior =
                    previous
                        ?.takeIf {
                            it.revision == revision &&
                                it.result.session.id == result.session.id &&
                                it.result.session.targetId == result.session.targetId
                        }?.checks
                        .orEmpty()
                        .filter {
                            it.evidence.url == current.url && it.evidence.viewport != current.viewport && it.extension.id != extension.id
                        }
                (prior + ViewportCheck(extension, current, result.exitCode)).sortedBy { it.evidence.width }
            }.orEmpty()
}

class ManagedActions internal constructor(
    private val store: SessionStore,
) {
    private val ui get() = store.ui

    fun preview() {
        val service = store.api ?: return
        val access = ui.access ?: return
        val task = ui.selected ?: return
        val file = ui.opened ?: return
        if (!ui.canPreviewMerge || ui.activeDirty) return
        store.once {
            val preview = service.sessions.merge(task, access, file.path)
            if (preview.revision != file.revision || preview.ours != file.content) throw CodeFailure(409)
            if (store.api === service) store.ui = ui.copy(merge = preview)
        }
    }

    fun choose(choice: MergeChoice?) {
        val preview = ui.merge ?: return
        if (ui.busy || ui.activeDirty || !ui.canPreviewMerge) return
        val text =
            when (choice) {
                MergeChoice.CURRENT, null -> preview.ours
                MergeChoice.INCOMING -> preview.theirs
                MergeChoice.AUTO -> preview.merged
            }
        store.ui = ui.copy(buffer = text, merge = preview.takeUnless { choice == null })
        store.drafts.changed()
    }

    fun run(extension: CodeExtension) {
        val service = store.api ?: return
        val access = ui.access ?: return
        val task = ui.selected ?: return
        val revision = task.review?.revision ?: return
        if (ui.dirty || ui.pendingDraft != null || ui.shell != null || extension !in ui.extensions || !ui.verified) return
        val previous = ui.guest
        store.once {
            store.ui = ui.copy(guest = null)
            val result = service.sessions.extension(task, access, extension)
            if (store.api !== service) return@once
            store.update(result.session)
            if (store.api !== service) return@once
            if (ui.selected?.review?.revision != revision || extension !in ui.extensions) throw CodeFailure(409)
            store.ui = ui.copy(guest = GuestReport(extension, revision, result, previous))
        }
    }
}
