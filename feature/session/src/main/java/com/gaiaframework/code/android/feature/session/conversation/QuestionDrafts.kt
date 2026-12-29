package com.gaiaframework.code.android.feature.session.conversation

import com.gaiaframework.code.AgentQuestion
import com.gaiaframework.code.ItemAnswer
import com.gaiaframework.code.QuestionItem
import com.gaiaframework.code.QuestionResponse
import com.gaiaframework.code.android.core.model.DraftReply
import com.gaiaframework.code.android.core.model.QuestionDraft
import com.gaiaframework.code.validReply

data class AnswerDraft(
    val text: String = "",
    val skipped: Boolean = false,
) {
    val resolved get() = skipped || validReply(text)
}

/** Local input overrides only that item. A spoken draft stays available even after typing or clearing text. */
@ConsistentCopyVisibility
data class QuestionDrafts private constructor(
    val groupId: String,
    val items: List<QuestionItem>,
    val index: Int,
    private val local: Map<String, AnswerDraft>,
    private val browsing: Boolean,
) {
    val current get() = items.getOrNull(index)
    val reviewing get() = index == items.size
    val complete get() = items.all { answer(it).resolved }

    fun answer(item: QuestionItem) = local[item.id] ?: voice(item)

    fun voice(item: QuestionItem) = AnswerDraft(item.draft.orEmpty(), item.skipped)

    fun edited(item: QuestionItem) = item.id in local

    fun differsFromVoice(item: QuestionItem): Boolean {
        val typed = local[item.id] ?: return false
        val spoken = voice(item)
        return typed.skipped != spoken.skipped || (!typed.skipped && typed.text.trim() != spoken.text.trim())
    }

    internal fun move(to: Int) = if (to in 0..items.size) copy(index = to, browsing = true) else this

    internal fun edit(
        id: String,
        draft: AnswerDraft?,
    ): QuestionDrafts {
        if (id != current?.id) return this
        return copy(local = if (draft == null) local - id else local + (id to draft), browsing = true)
    }

    internal fun sync(question: AgentQuestion): QuestionDrafts? {
        if (!question.validGroup) return null

        val incoming = requireNotNull(question.items)
        if (question.id != groupId || incoming.size != items.size) return start(question)
        if (incoming == items) return this
        if (incoming.indices.any { !items[it].samePrompt(incoming[it]) }) return start(question)

        val updated = copy(items = incoming)
        return if (browsing) updated else updated.firstPending()
    }

    private fun firstPending(): QuestionDrafts {
        val pending = items.indexOfFirst { !answer(it).resolved }
        return copy(index = if (pending < 0) items.size else pending)
    }

    internal fun response(): QuestionResponse.Group? {
        if (!reviewing || !complete) return null
        return QuestionResponse.Group(
            items.map { item ->
                val draft = answer(item)
                if (draft.skipped) ItemAnswer.skip(item.id) else ItemAnswer.reply(item.id, draft.text)
            },
        )
    }

    internal fun saved(): QuestionDraft? =
        if (local.isEmpty()) {
            null
        } else {
            QuestionDraft(groupId, items.map { it.id }, index, local.mapValues { (_, value) -> DraftReply(value.text, value.skipped) })
        }

    internal fun restore(saved: QuestionDraft): QuestionDrafts? {
        if (saved.group != groupId || saved.ids != items.map { it.id } || saved.index !in 0..items.size) return null
        if (!saved.ids.containsAll(saved.edits.keys)) return null
        return copy(
            index = saved.index,
            local = saved.edits.mapValues { (_, value) -> AnswerDraft(value.text, value.skipped) },
            browsing = true,
        )
    }

    companion object {
        internal fun start(question: AgentQuestion): QuestionDrafts? {
            if (!question.validGroup) return null
            return QuestionDrafts(question.id, requireNotNull(question.items), 0, emptyMap(), false).firstPending()
        }
    }
}

private fun QuestionItem.samePrompt(other: QuestionItem): Boolean = id == other.id && text == other.text && options == other.options
