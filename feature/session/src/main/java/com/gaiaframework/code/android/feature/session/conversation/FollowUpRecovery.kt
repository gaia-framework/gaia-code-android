package com.gaiaframework.code.android.feature.session.conversation

import com.gaiaframework.code.CHAT_TARGET
import com.gaiaframework.code.android.core.model.DraftTarget
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.android.feature.session.editor.draftTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Save only unsent text. A new session must authorize the same target before the composer can recover it. */
internal class FollowUpRecovery(
    private val store: SessionStore,
) {
    private val pending = linkedMapOf<DraftTarget, String?>()
    private var writer: Job? = null
    private var version = 0L
    private var restoring = false

    private fun authorizedTarget(): DraftTarget? {
        val ui = store.ui
        val target = ui.draftTarget ?: return null
        val access = ui.access ?: return null
        if (!ui.trusted || !access.supported || store.api == null || store.vault?.device?.enrolled != true) return null
        if (target.target == CHAT_TARGET) return target.takeIf { access.repositoryOptional }
        return target.takeIf { access.targets.any { it.id == target.target && it.host == target.host } }
    }

    fun cancel() {
        version++
        pending.clear()
        writer?.cancel()
        writer = null
    }

    fun changed() {
        if (restoring) return
        val target = authorizedTarget() ?: return
        val vault = store.vault ?: return
        version++
        pending[target] = store.ui.taskDraft.takeUnless { it.isBlank() }
        if (writer?.isActive == true) return
        writer =
            store.scope.launch {
                while (true) {
                    val destination = pending.keys.firstOrNull() ?: break
                    val text = pending.remove(destination)
                    try {
                        vault.saveFollowUp(destination, text)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        if (destination !in pending && destination == authorizedTarget() && store.ui.error == null) {
                            store.ui = store.ui.copy(error = "Couldn’t save the encrypted follow-up on this device.")
                        }
                    }
                }
            }
    }

    suspend fun load() {
        val target = authorizedTarget() ?: return
        if (store.ui.taskDraft.isNotEmpty()) return
        val generation = store.generation
        val edits = version

        fun current() = generation == store.generation && target == authorizedTarget() && edits == version && store.ui.taskDraft.isEmpty()
        try {
            writer?.join()
            if (!current()) return
            val text = store.vault?.readFollowUp(target) ?: return
            if (!current()) return
            restoring = true
            try {
                store.ui = store.ui.copy(taskDraft = text)
            } finally {
                restoring = false
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            if (current() && store.ui.error == null) {
                store.ui = store.ui.copy(error = "Couldn’t read the encrypted follow-up on this device.")
            }
        }
    }
}
