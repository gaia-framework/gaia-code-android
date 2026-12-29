package com.gaiaframework.code.android.feature.session.editor

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.android.core.model.EditorDraft
import com.gaiaframework.code.android.core.model.FILE_QUERY_LIMIT
import com.gaiaframework.code.android.core.model.FileBrowser
import com.gaiaframework.code.android.core.model.Shell
import com.gaiaframework.code.android.core.model.Source
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.SessionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

class EditorActions internal constructor(
    private val store: SessionStore,
) {
    val tools = ManagedActions(store)
    val debugger = DebugActions(store)
    val browser = store.browser

    fun input(text: String) {
        if (!store.ui.debugOnly) store.ui = store.ui.copy(line = text)
    }

    fun edit(text: String) {
        if (store.ui.busy || store.ui.pendingDraft != null || store.ui.opened == null) return
        store.ui = store.ui.copy(buffer = text)
        store.drafts.changed()
    }

    fun panel(panel: Panel) {
        val service = store.api ?: return
        val s = store.ui.selected ?: return
        if (panel !in store.ui.panels || store.ui.busy) return
        store.ui = store.ui.copy(panel = panel, error = null)
        if (panel == Panel.FILES && store.ui.fileBrowser.needsLoad && store.ui.interactive) requestFiles(store.ui.fileBrowser)
        if (panel == Panel.SIDE) store.once { store.ui = store.ui.copy(messages = service.discuss(s)) }
    }

    /** Closing a tool hides its view. Drafts stay attached to the task. */
    fun closePanel() {
        val ui = store.ui
        if (ui.busy || ui.shell != null && ui.panel in setOf(Panel.LIVE, Panel.TERMINAL)) return
        store.ui = ui.closingPanel()
    }

    fun searchFiles(value: String) {
        if (value == store.ui.fileBrowser.query || value.length > FILE_QUERY_LIMIT) return
        requestFiles(store.ui.fileBrowser.search(value), debounce = value.isNotEmpty())
    }

    fun moveFiles(forward: Boolean) {
        store.ui.fileBrowser
            .move(forward)
            ?.let { requestFiles(it) }
    }

    fun retryFiles() {
        if (store.ui.fileBrowser.error != null) requestFiles(FileBrowser(query = store.ui.fileBrowser.query))
    }

    internal fun requestFiles(
        browser: FileBrowser,
        debounce: Boolean = false,
    ) {
        val service = store.api ?: return
        val task = store.ui.selected ?: return
        if (!store.ui.interactive || store.ui.panel != Panel.FILES) return
        store.fileRead?.cancel()
        val pending = browser.copy(loading = true, error = null)
        store.ui = store.ui.copy(fileBrowser = pending)
        store.fileRead =
            store.scope.launch {
                fun valid() =
                    store.api === service &&
                        store.ui.fileBrowser === pending &&
                        store.ui.interactive &&
                        store.ui.selected?.id == task.id &&
                        store.ui.selected?.version == task.version
                try {
                    if (debounce) delay(275)
                    val page = pending.legacy?.window(pending) ?: service.tree(task, pending)
                    ensureActive()
                    if (valid()) store.ui = store.ui.copy(fileBrowser = pending.received(page))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (valid()) fileReadFailed(pending, e)
                }
            }
    }

    private fun fileReadFailed(
        pending: FileBrowser,
        e: Exception,
    ) {
        val status = (e as? CodeFailure)?.status
        if (status == 401 || status == 403) {
            store.handle(e)
            return
        }
        val error =
            if (status == 409) {
                "The file list changed. Start again from the first page."
            } else {
                "Couldn’t load files. Try the search again."
            }
        store.ui = store.ui.copy(fileBrowser = FileBrowser(query = pending.query, error = error))
    }

    fun preview(enabled: Boolean) {
        val ui = store.ui
        val path = ui.opened?.path ?: return
        store.ui = ui.copy(previewModes = ui.previewModes + (path to enabled))
    }

    fun reviewDraft(path: String) {
        val ui = store.ui
        if (ui.busy || !ui.interactive) return
        val draft = ui.recovered.firstOrNull { it.path == path } ?: return
        store.ui =
            ui.copy(
                recovered = listOf(draft) + (ui.recovered - draft),
                reviewingDraft = true,
                panel = Panel.FILES,
                error = null,
            )
    }

    fun leaveRecovery() {
        if (!store.ui.busy) store.ui = store.ui.copy(reviewingDraft = false, error = null)
    }

    fun restoreDraft() {
        val draft = store.ui.pendingDraft ?: return
        if (draft.version == store.ui.selected?.version) checkDraft(draft)
    }

    fun checkLatest() {
        val ui = store.ui
        val draft =
            ui.pendingDraft ?: run {
                val file = ui.opened ?: return
                if (!ui.activeDirty) return
                EditorDraft(file.path, file.revision, ui.editedAt ?: return, ui.buffer, ui.merge?.mergeRevision)
            }
        checkDraft(draft)
    }

    private fun checkDraft(draft: EditorDraft) {
        val ui = store.ui
        if (ui.busy || !ui.interactive || !ui.verified || ui.shell != null) return
        store.once { verifyDraft(draft) }
    }

    /** Saving a sibling advances the task version. Always compare the file and merge base before rebinding. */
    private suspend fun verifyDraft(draft: EditorDraft) {
        val service = store.api ?: return
        val task = store.ui.selected ?: return
        val access = store.ui.access ?: return
        val file = service.source(task, draft.path)
        val merge =
            if (draft.mergeRevision == null) {
                null
            } else {
                if (!store.ui.managed || !access.mergePreview) throw CodeFailure(409)
                service.sessions.merge(task, access, draft.path)
            }
        if (store.api !== service || store.ui.selected != task || store.ui.access != access) return
        val matchesMerge =
            merge?.let {
                it.mergeRevision == draft.mergeRevision && it.ours == file.content && it.revision == file.revision
            } ?: (draft.mergeRevision == null)
        if (file.path != draft.path || file.revision != draft.revision || !matchesMerge) {
            store.ui = store.ui.copy(error = "File or merge base changed. Copy the draft before discarding it.")
            return
        }
        val storage = if (store.ui.pendingDraft != null) DraftStorage.SAVED else store.ui.draftStorage
        store.ui = store.ui.showFile(FileEdit(file, draft.text, task.version, merge, storage))
        if (draft.version != task.version) store.drafts.changed()
    }

    /** Check linked paths against the active checkout, including files outside the loaded page. */
    private suspend fun readApproved(path: String): Source? {
        val initial = store.ui
        val service = store.api ?: return null
        val task = initial.selected ?: return null
        if (!initial.interactive || !initial.verified || initial.pendingDraft != null) return null
        if (path.length !in 1..FILE_QUERY_LIMIT || path.any { it.isISOControl() || it == '\\' || it == ':' }) return null
        if (path.split('/').any { it.isBlank() || it == ".." || it == "." || it.equals(".git", ignoreCase = true) }) return null

        fun current() =
            store.api === service &&
                store.ui.selected?.id == task.id &&
                store.ui.selected?.version == task.version &&
                store.ui.verified &&
                store.ui.interactive &&
                store.ui.opened?.path == initial.opened?.path
        if (path !in initial.files) {
            val search = initial.fileBrowser.search(path)
            val page = search.legacy?.window(search) ?: service.tree(task, search)
            if (!current() || path !in page.files) return null
        }
        val file = service.source(task, path)
        return file.takeIf { current() && it.path == path }
    }

    suspend fun stylesheet(path: String): String? {
        if (!path.endsWith(".css", ignoreCase = true)) return null
        val ui = store.ui
        if (!ui.verified || !ui.interactive) return null
        if (ui.opened?.path == path && ui.activeDirty) return ui.buffer
        ui.parked[path]?.let { return it.text }
        return try {
            readApproved(path)?.content
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: CodeFailure) {
            if (failure.status == 401 || failure.status == 403) store.handle(failure)
            null
        } catch (_: Exception) {
            null
        }
    }

    fun open(path: String?) {
        openDocument(path, null)
    }

    fun rememberScroll(
        taskId: String?,
        path: String,
        y: Int,
    ) {
        val ui = store.ui
        if (taskId == null || taskId != ui.selected?.id || path !in ui.recentFiles || !ui.interactive) return
        val position = ReadingPosition(scrollY = y.coerceAtLeast(0))
        if (ui.readingPositions[path] == position) return
        store.ui = ui.copy(readingPositions = ui.readingPositions + (path to position))
    }

    fun openDocument(
        path: String?,
        section: String?,
    ) {
        val ui = store.ui
        val task = ui.selected ?: return
        if (ui.busy) return
        if (path == null) {
            val file = ui.opened ?: return
            if (!ui.activeDirty) closeTab(file.path)
            return
        }
        if (!ui.interactive) return
        if (path == ui.opened?.path) {
            leaveRecovery()
            return
        }
        if (ui.recovered.any { it.path == path }) {
            reviewDraft(path)
            return
        }
        val edit = ui.parked[path]
        if (edit != null) {
            store.ui = ui.showFile(edit, section).copy(error = null)
            verifyActiveIfNeeded()
            return
        }
        if (ui.pendingDraft != null) leaveRecovery()
        store.once {
            val file = readApproved(path)
            if (file == null) {
                store.ui = store.ui.copy(error = "This file is unavailable in the current checkout.")
                return@once
            }
            store.ui = store.ui.showFile(FileEdit(file, file.content, task.version), section)
        }
    }

    private fun verifyActiveIfNeeded() {
        val ui = store.ui
        if (ui.activeDirty && ui.editedAt != ui.selected?.version) checkLatest()
    }

    private fun closeTab(path: String) {
        store.ui = store.ui.afterClosing(path)
        if (store.ui.opened == null && store.ui.pendingDraft == null) {
            val previous = store.ui.recentFiles.lastOrNull()
            if (previous != null) open(previous) else panel(Panel.FILES)
        } else {
            verifyActiveIfNeeded()
        }
    }

    fun discard() {
        val ui = store.ui
        val path = ui.pendingDraft?.path ?: ui.opened?.path ?: return
        store.once {
            store.drafts.remove(path)
            store.ui = store.ui.afterClosing(path)
            if (store.ui.opened == null && store.ui.pendingDraft == null && store.ui.recentFiles.isEmpty()) {
                store.ui = store.ui.copy(panel = Panel.TASK)
            } else {
                checkSiblingAfterSave()
            }
        }
    }

    private suspend fun checkSiblingAfterSave() {
        val ui = store.ui
        val file = ui.opened ?: return
        if (ui.activeDirty &&
            ui.interactive &&
            ui.verified &&
            ui.shell == null &&
            ui.editedAt != ui.selected?.version &&
            ui.pendingDraft == null
        ) {
            verifyDraft(EditorDraft(file.path, file.revision, ui.editedAt ?: return, ui.buffer, ui.merge?.mergeRevision))
        }
    }

    fun save() {
        val service = store.api ?: return
        val s = store.ui.selected ?: return
        val file = store.ui.opened ?: return
        if (!store.ui.canSaveFile) return
        val merge = store.ui.merge
        val access = store.ui.access ?: return
        val text = store.ui.buffer
        store.once {
            val next =
                if (merge == null) {
                    service.save(s, file, text)
                } else {
                    require(merge.path == file.path && merge.revision == file.revision)
                    service.sessions.resolve(s, access, merge, text)
                }
            store.update(next)
            if (store.api !== service || store.ui.selected?.id != s.id) return@once
            store.drafts.remove(file.path)
            val ui = store.ui
            val remaining = ui.afterClosing(file.path).copy(recentFiles = ui.recentFiles, previewModes = ui.previewModes)
            store.ui = if (remaining.dirty || remaining.pendingDraft != null) remaining else remaining.copy(panel = Panel.CHANGES)
            checkSiblingAfterSave()
        }
    }

    private fun canRunTerminal(op: String): Boolean {
        val ui = store.ui
        if (ui.busy) return false
        if (op == "close") return true
        if (ui.dirty || !ui.canTerminal || ui.shell?.debug?.active == true) return false
        if (ui.debugOnly && op != "open") return false
        return op == "run" || ui.canShell
    }

    private fun updateTerminal(
        next: Shell,
        sentLine: Boolean,
    ) {
        store.ui = store.ui.copy(shell = next, reconnect = false, line = if (sentLine) "" else store.ui.line)
    }

    private fun terminalClosed(
        returnToTask: Boolean,
        closePanel: Boolean,
    ) {
        val closed =
            store.ui.copy(
                shell = null,
                line = "",
                reconnect = false,
                panel = if (returnToTask) Panel.TASK else store.ui.panel,
            )
        store.ui = if (closePanel) closed.closingPanel() else closed
    }

    fun terminal(
        op: String,
        returnToTask: Boolean = false,
        closePanel: Boolean = false,
    ) {
        val service = store.api ?: return
        val s = store.ui.selected ?: return
        val lease = store.ui.shell
        if (!canRunTerminal(op)) return
        val browserSnapshot = op == "open" && store.ui.panel == Panel.LIVE && store.ui.managed
        val text = store.ui.line
        store.once {
            try {
                when (op) {
                    "run" -> {
                        require(text.isNotBlank() && lease == null)
                        val result = service.run(s, text)
                        store.update(result.session)
                        store.ui = store.ui.copy(output = result.output + "\nExit ${result.exitCode}", line = "")
                    }
                    "close" -> {
                        service.close(s, requireNotNull(lease))
                        terminalClosed(returnToTask, closePanel)
                    }
                    "open", "line", "interrupt" -> {
                        val next = service.shell(s, op, if (op == "open") null else lease, text, debugOnly = browserSnapshot)
                        updateTerminal(next, op == "line")
                    }
                }
            } catch (e: Exception) {
                if (lease != null) store.ui = store.ui.copy(shell = null, reconnect = true)
                throw e
            }
        }
    }
}
