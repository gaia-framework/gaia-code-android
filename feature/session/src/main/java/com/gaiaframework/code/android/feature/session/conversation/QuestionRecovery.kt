package com.gaiaframework.code.android.feature.session.conversation

import com.gaiaframework.code.android.core.model.DraftTarget
import com.gaiaframework.code.android.core.model.QuestionDraft
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.android.feature.session.editor.draftTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Coalesce edits per task. Voice-only drafts are already on the server. */
internal class QuestionRecovery(
    private val store: SessionStore,
) {
    private val pending = linkedMapOf<DraftTarget, QuestionDraft?>()
    private var writer: Job? = null

    fun cancel() {
        writer?.cancel()
        writer = null
        pending.clear()
    }

    fun changed() {
        val target = store.ui.draftTarget ?: return
        save(target, store.ui.questionDrafts?.saved())
    }

    fun remove(target: DraftTarget) = save(target, null)

    private fun save(
        target: DraftTarget,
        draft: QuestionDraft?,
    ) {
        val vault = store.vault?.takeIf { it.present } ?: return
        pending[target] = draft
        if (writer?.isActive == true) return
        writer =
            store.scope.launch {
                while (true) {
                    val destination = pending.keys.firstOrNull() ?: break
                    val latest = pending.remove(destination)
                    try {
                        vault.saveAnswers(destination, latest)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        if (destination !in pending && store.ui.draftTarget == destination && store.ui.error == null) {
                            store.ui = store.ui.copy(error = "Couldn’t update the encrypted answer drafts on this device.")
                        }
                    }
                }
            }
    }

    suspend fun load() {
        val vault = store.vault?.takeIf { it.present } ?: return
        val target = store.ui.draftTarget ?: return
        val generation = store.generation
        try {
            writer?.join()
            val saved = vault.readAnswers(target) ?: return
            if (store.generation != generation || store.ui.draftTarget != target) return
            val current = store.ui.questionDrafts
            if (current?.saved() != null) return
            val restored = current?.restore(saved)
            if (restored == null) {
                remove(target)
            } else {
                store.ui = store.ui.copy(questionDrafts = restored)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (store.generation == generation && store.ui.draftTarget == target && store.ui.error == null) {
                store.ui = store.ui.copy(error = "Couldn’t read the encrypted answer drafts on this device.")
            }
        }
    }
}
