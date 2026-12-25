package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.android.core.model.FILE_QUERY_LIMIT
import com.gaiaframework.code.android.core.model.FileBrowser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

class EditorActions internal constructor(
    private val store: SessionStore,
) {
    val tools = ManagedActions(store)
    val debugger = DebugActions(store)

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
                    if (!valid()) return@launch
                    val status = (e as? CodeFailure)?.status
                    if (status == 401 || status == 403) {
                        store.handle(e)
                        return@launch
                    }
                    val error =
                        if (status == 409) {
                            "The file list changed. Start again from the first page."
                        } else {
                            "Couldn’t load files. Try the search again."
                        }
                    store.ui = store.ui.copy(fileBrowser = FileBrowser(query = pending.query, error = error))
                }
            }
    }

    fun restoreDraft() {
        val service = store.api ?: return
        val task = store.ui.selected ?: return
        val access = store.ui.access ?: return
        val draft = store.ui.pendingDraft ?: return
        if (!store.ui.interactive || !store.ui.verified || store.ui.dirty || store.ui.shell != null) return
        if (draft.version != task.version) return
        store.once {
            val file = service.source(task, draft.path)
            val merge =
                if (draft.mergeRevision == null) {
                    null
                } else {
                    if (!store.ui.managed || !access.mergePreview) throw CodeFailure(409)
                    service.sessions.merge(task, access, draft.path)
                }
            if (store.api !== service || store.ui.pendingDraft !== draft) return@once
            if (file.path != draft.path ||
                file.revision != draft.revision ||
                merge?.mergeRevision != draft.mergeRevision ||
                merge != null &&
                (merge.ours != file.content || merge.revision != file.revision)
            ) {
                store.ui = store.ui.copy(error = "File or merge base changed. Copy the draft before discarding it.")
                return@once
            }
            store.ui =
                store.ui.copy(
                    opened = file,
                    buffer = draft.text,
                    editedAt = draft.version,
                    merge = merge,
                    pendingDraft = null,
                    draftStorage = DraftStorage.SAVED,
                    panel = Panel.FILES,
                )
        }
    }

    fun open(path: String?) {
        val service = store.api ?: return
        val s = store.ui.selected ?: return
        if (!store.ui.interactive || store.ui.dirty || store.ui.busy) return
        if (path == null) {
            store.ui = store.ui.copy(opened = null, buffer = "", editedAt = null, merge = null)
            panel(Panel.FILES)
            return
        }
        if (path !in store.ui.files || store.ui.pendingDraft != null) return
        store.once {
            val file = service.source(s, path)
            store.ui =
                store.ui.copy(
                    opened = file,
                    buffer = file.content,
                    editedAt = s.version,
                    merge = null,
                    draftStorage = DraftStorage.TEMPORARY,
                )
        }
    }

    fun discard() {
        store.once {
            store.drafts.remove()
            store.ui =
                store.ui.copy(
                    opened = null,
                    buffer = "",
                    editedAt = null,
                    panel = Panel.TASK,
                    merge = null,
                    pendingDraft = null,
                    draftStorage = DraftStorage.TEMPORARY,
                )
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
            store.drafts.remove()
            store.ui = store.ui.copy(opened = null, buffer = "", editedAt = null, panel = Panel.CHANGES, merge = null)
        }
    }

    fun terminal(op: String) {
        val service = store.api ?: return
        val s = store.ui.selected ?: return
        val lease = store.ui.shell
        if (store.ui.debugOnly && op != "open" && op != "close") return
        if (lease?.debug?.active == true && op != "close") return
        if (store.ui.dirty && op != "close" || store.ui.busy) return
        if (op != "close" && !store.ui.canTerminal) return
        if (op != "run" && op != "close" && !store.ui.canShell) return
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
                        store.ui = store.ui.copy(shell = null, line = "", reconnect = false)
                    }
                    "open", "line", "interrupt" -> {
                        val next = service.shell(s, op, if (op == "open") null else lease, text)
                        store.ui = store.ui.copy(shell = next, reconnect = false, line = if (op == "line") "" else store.ui.line)
                    }
                }
            } catch (e: Exception) {
                if (lease != null) store.ui = store.ui.copy(shell = null, reconnect = true)
                throw e
            }
        }
    }
}
