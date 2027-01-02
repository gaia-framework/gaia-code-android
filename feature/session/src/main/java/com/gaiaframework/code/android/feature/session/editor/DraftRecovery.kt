package com.gaiaframework.code.android.feature.session.editor

import com.gaiaframework.code.android.core.domain.GrantVault
import com.gaiaframework.code.android.core.model.DraftTarget
import com.gaiaframework.code.android.core.model.EditorDraft
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.android.feature.session.WorkbenchState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class DraftStorage {
    TEMPORARY,
    WRITING,
    SAVED,
    FAILED,
}

internal val WorkbenchState.draftTarget: DraftTarget?
    get() {
        val task = selected ?: return null
        return DraftTarget(server, task.host, task.targetId ?: return null, task.id)
    }

/** All scheduling runs on the workspace owner. Only the vault touches disk. */
internal class DraftRecovery(
    private val store: SessionStore,
) {
    private var writer: Job? = null

    private data class Destination(
        val target: DraftTarget,
        val path: String,
    )

    private val pending = linkedMapOf<Destination, EditorDraft?>()

    fun cancel() {
        pending.clear()
        writer?.cancel()
        writer = null
    }

    suspend fun load() {
        store.followUps.load()
        store.answers.load()
        val vault = store.vault?.takeIf { it.present } ?: return
        val target = store.ui.draftTarget ?: return
        // An active task can return to review in place. Prepare recovery once
        // for an authorized target, and keep the preview hidden until review.
        val access = store.ui.access ?: return
        if (!access.interactive || access.targets.none { it.id == target.target && it.interactive } || store.ui.opened != null) return
        try {
            writer?.join()
            val saved = vault.readDrafts(target)
            if (saved.isNotEmpty() && store.ui.draftTarget == target && store.ui.opened == null) {
                store.ui = store.ui.copy(recovered = saved, reviewingDraft = true, recentFiles = saved.map { it.path })
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            store.ui = store.ui.copy(error = "This device couldn’t read the encrypted editor draft.")
        }
    }

    fun changed() {
        val vault = store.vault?.takeIf { it.present } ?: return
        val ui = store.ui
        val target = ui.draftTarget ?: return
        val file = ui.opened ?: return
        val version = ui.editedAt ?: return
        val draft = if (ui.activeDirty) EditorDraft(file.path, file.revision, version, ui.buffer, ui.merge?.mergeRevision) else null
        // Coalesce edits during encryption. Don't cancel the only durable write
        // on each keypress. Undo back to the original text removes the draft.
        pending[Destination(target, file.path)] = draft
        store.ui = ui.copy(draftStorage = DraftStorage.WRITING)
        if (writer?.isActive == true) return
        writer = store.scope.launch { writePending(vault) }
    }

    private suspend fun writePending(vault: GrantVault) {
        while (true) {
            val destination = pending.keys.firstOrNull() ?: break
            val latest = pending.remove(destination)
            val status =
                try {
                    vault.saveDraft(destination.target, destination.path, latest)
                    if (latest == null) DraftStorage.TEMPORARY else DraftStorage.SAVED
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    DraftStorage.FAILED
                }
            if (destination !in pending && store.ui.draftTarget == destination.target) {
                store.ui = store.ui.storageFor(destination.path, status)
            }
        }
    }

    suspend fun remove(path: String) {
        val target = store.ui.draftTarget ?: return
        // Removing one file must never cancel a queued write for a sibling.
        pending.remove(Destination(target, path))
        writer?.join()
        val vault = store.vault?.takeIf { it.present } ?: return
        try {
            vault.saveDraft(target, path, null)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            store.ui = store.ui.copy(error = "Couldn’t remove the local draft. Disconnect to forget this pairing.")
        }
    }
}
