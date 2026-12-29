package com.gaiaframework.code.android.feature.session.media

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.media.CodeAttachment
import com.gaiaframework.code.media.CodeAttachments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream

/** A temporary read grant. No source bytes, URI or grant are serialized in a draft. */
class AttachmentDraft(
    val file: CodeAttachment,
    val open: () -> InputStream,
) {
    internal var uploaded = false
}

data class UploadProgress(
    val name: String,
    val percent: Int,
)

fun CodeCapabilities?.inputsFor(model: String?): Set<String> =
    this
        ?.mediaInputs
        ?.get(model)
        .orEmpty()
        .filterTo(mutableSetOf()) { it == "audio" || it == "video" || it == "image" }

fun List<AttachmentDraft>.invalidFor(inputs: Set<String>): String? =
    when {
        size > CodeAttachment.MAX_FILES -> "Attach up to 20 files per message."
        any { !it.file.valid } -> "Choose a supported image, audio file or video."
        sumOf { it.file.size.toLong() } > CodeAttachment.MAX_BYTES -> "Choose up to 128 MiB per message."
        any { it.file.kind !in inputs } -> "This model can’t use these files. Switch models or remove them."
        else -> null
    }

internal val List<AttachmentDraft>.ids get() = map { it.file.id }

/** Route picker results to the initiating conversation only, even after a delayed app switch. */
data class AttachmentTarget(
    val server: String,
    val targetId: String?,
    val session: String?,
    val host: String?,
    val sheet: String?,
)

val WorkbenchState.attachmentTarget: AttachmentTarget
    get() = AttachmentTarget(server, newTask?.targetId ?: selected?.targetId, selected?.id, selected?.host, newTask?.sheetId)

class AttachmentActions internal constructor(
    private val store: SessionStore,
) {
    val target get() = store.ui.attachmentTarget

    // Retain the owner across Activity recreation without persisting a URI or session to disk.
    private var pendingPicker: Pair<Long, AttachmentTarget>? = null
    private var uploadJob: Job? = null

    fun cancelUpload() {
        if (store.ui.upload != null) uploadJob?.cancel()
    }

    fun beginPicker(owner: AttachmentTarget) {
        pendingPicker = store.generation to owner
    }

    fun finishPicker(owner: AttachmentTarget): Boolean {
        val pending = pendingPicker
        pendingPicker = null
        return pending == (store.generation to owner) && owner == target
    }

    fun add(
        target: AttachmentTarget,
        read: () -> List<AttachmentDraft>,
    ) {
        if (store.ui.busy || this.target != target || store.api == null) return
        store.once(onFailure = {
            val message = (it as? SelectionFailure)?.message ?: "Couldn’t read that file. Choose it again."
            store.ui = store.ui.copy(error = message)
        }) {
            val files = withContext(Dispatchers.IO) { read() }
            if (target == this.target && files.isNotEmpty()) append(target, files)
        }
    }

    private fun append(
        target: AttachmentTarget,
        files: List<AttachmentDraft>,
    ) {
        val ui = store.ui
        val task = ui.newTask
        if (target != ui.attachmentTarget || store.api == null) return
        val drafts = (task?.attachments ?: ui.attachments) + files
        val model = if (task == null) ui.composerModel else task.resolvedModel(ui.access)
        val inputs = ui.access.inputsFor(model)
        drafts.invalidFor(inputs)?.let { throw SelectionFailure(it) }
        if (drafts.ids.distinct().size != drafts.size) throw SelectionFailure("This attachment is already in your draft.")

        store.ui =
            if (task != null) {
                ui.copy(newTask = task.copy(attachments = drafts))
            } else {
                val selected = ui.selected ?: return
                if (!selected.resumable && !selected.canQueue) throw SelectionFailure("Wait until the current follow-up starts.")
                ui.copy(attachments = drafts, attemptedSteer = null)
            }
    }

    fun remove(
        target: AttachmentTarget,
        id: String,
    ) {
        val ui = store.ui
        if (ui.busy || target != ui.attachmentTarget) return
        val task = ui.newTask
        store.ui =
            if (task != null) {
                ui.copy(newTask = task.copy(attachments = task.attachments.filterNot { it.file.id == id }))
            } else {
                ui.copy(attachments = ui.attachments.filterNot { it.file.id == id })
            }
    }

    internal suspend fun prepare(
        drafts: List<AttachmentDraft>,
        model: String?,
    ): Boolean {
        if (drafts.isEmpty()) return true
        val service = store.api ?: return false
        val target = store.ui.attachmentTarget
        val owner = store.generation
        val problem = drafts.invalidFor(store.ui.access.inputsFor(model))
        if (problem != null) {
            store.ui = store.ui.copy(error = problem)
            return false
        }
        val transport = service.sessions.attachments ?: throw IOException("Media unavailable")

        fun current() = store.generation == owner && store.api === service && store.ui.attachmentTarget == target

        val job = currentCoroutineContext()[Job]
        uploadJob = job
        try {
            return uploadPending(transport, drafts, ::current)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!current()) return false
            uploadFailed(e)
            return false
        } finally {
            // An old tap cannot cancel the actual session submission after the final receipt.
            if (uploadJob === job) uploadJob = null
            if (current()) store.ui = store.ui.copy(upload = null)
        }
    }

    private suspend fun uploadPending(
        transport: CodeAttachments,
        drafts: List<AttachmentDraft>,
        current: () -> Boolean,
    ): Boolean {
        for (draft in drafts) {
            if (draft.uploaded) continue
            if (!current()) return false
            upload(transport, draft, current)
            if (!current()) return false
            draft.uploaded = true
        }
        return current()
    }

    private suspend fun upload(
        transport: CodeAttachments,
        draft: AttachmentDraft,
        current: () -> Boolean,
    ) {
        val file = draft.file
        store.ui = store.ui.copy(upload = UploadProgress(file.name, 0))
        withContext(Dispatchers.IO) {
            draft.open().use { source ->
                var last = 0
                transport.upload(file, source) { offset ->
                    val percent = (100L * offset / file.size).toInt()
                    if (percent >= last + 5 || percent == 100) {
                        last = percent
                        withContext(Dispatchers.Main.immediate) {
                            if (!current()) throw CancellationException()
                            store.ui = store.ui.copy(upload = UploadProgress(file.name, percent))
                        }
                    }
                }
            }
        }
    }

    private fun uploadFailed(e: Exception) {
        if (e is CodeFailure && e.status in setOf(401, 403)) throw e
        val message =
            when {
                e is CodeFailure && e.status == 413 -> "File too large. Choose a smaller one."
                e is CodeFailure && e.status == 409 -> "The file changed. Remove it and attach it again."
                e is CodeFailure && e.status in setOf(400, 415, 422) -> "Unsupported media. Check the file format and size."
                else -> "Couldn’t upload a file. Retry or reselect it. Your draft is still here."
            }
        store.ui = store.ui.copy(error = message)
    }

    suspend fun download(
        taskId: String,
        file: CodeAttachment,
        write: (ByteArray) -> Unit,
    ) {
        val service = store.api ?: throw IOException()
        val session = store.ui.selected ?: throw IOException()
        val owner = store.generation
        val media = service.sessions.attachments ?: throw IOException()
        require(taskId == session.id && store.ui.access?.canReview == true && file.valid)
        try {
            withContext(Dispatchers.IO) { media.download(taskId, file, write) }
        } catch (failure: CodeFailure) {
            if (owner == store.generation && store.api === service && failure.status in setOf(401, 403)) {
                store.handle(failure)
            }
            throw failure
        }
        val next = store.ui.selected
        if (owner != store.generation ||
            store.api !== service ||
            next?.id != taskId ||
            next.targetId != session.targetId ||
            next.host != session.host ||
            store.ui.access?.canReview != true
        ) {
            throw IOException()
        }
    }
}

class SelectionFailure(
    message: String,
) : IOException(message)
