package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.CodeExtension
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.GuestResult

enum class MergeChoice(
    val title: String,
) {
    CURRENT("Current"),
    INCOMING("Incoming"),
    AUTO("Auto merge"),
}

class GuestReport(
    val extension: CodeExtension,
    val revision: String,
    val result: GuestResult,
)

class ManagedActions internal constructor(
    private val store: SessionStore,
) {
    private val ui get() = store.ui

    fun preview() {
        val service = store.api ?: return
        val access = ui.access ?: return
        val task = ui.selected ?: return
        val file = ui.opened ?: return
        if (!ui.canPreviewMerge || ui.dirty) return
        store.once {
            val preview = service.sessions.merge(task, access, file.path)
            if (preview.revision != file.revision || preview.ours != file.content) throw CodeFailure(409)
            if (store.api === service) store.ui = ui.copy(merge = preview)
        }
    }

    fun choose(choice: MergeChoice?) {
        val preview = ui.merge ?: return
        if (ui.busy || ui.dirty || !ui.canPreviewMerge) return
        val text =
            when (choice) {
                MergeChoice.CURRENT, null -> preview.ours
                MergeChoice.INCOMING -> preview.theirs
                MergeChoice.AUTO -> preview.merged
            }
        store.ui = ui.copy(buffer = text, merge = preview.takeUnless { choice == null })
    }

    fun run(extension: CodeExtension) {
        val service = store.api ?: return
        val access = ui.access ?: return
        val task = ui.selected ?: return
        val revision = task.review?.revision ?: return
        if (ui.dirty || ui.shell != null || extension !in ui.extensions || !ui.verified) return
        store.once {
            store.ui = ui.copy(guest = null)
            val result = service.sessions.extension(task, access, extension)
            if (store.api !== service) return@once
            store.update(result.session)
            if (store.api === service) store.ui = ui.copy(guest = GuestReport(extension, revision, result))
        }
    }
}
