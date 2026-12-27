package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.CodeTurn

const val FOLLOW_UP_LIMIT = 4_000

enum class HistoryMessage { PROMPT, REPLY }

/** The history actions and editable field must agree, including when a question is deferred. */
fun WorkbenchState.showsFollowUp(deferredQuestionId: String?): Boolean {
    val session = selected ?: return false
    if (stopState == StopState.REQUESTED || proposal != null || session.queuedPrompt != null) return false

    val question = session.question?.takeIf { access?.questions == true }
    return if (question != null) {
        question.id == deferredQuestionId && session.canQueue
    } else {
        session.canQueue || session.resumable
    }
}

/** No truncation. Keep whitespace and code indentation, and leave space outside the quote for typing. */
internal fun appendMessage(
    draft: String,
    turn: CodeTurn,
    message: HistoryMessage,
): String? {
    val source = if (message == HistoryMessage.PROMPT) turn.prompt else turn.summary
    val prefix = if (draft.isBlank()) "" else draft
    val separator = if (prefix.isEmpty()) "" else "\n\n"
    val remaining = FOLLOW_UP_LIMIT - prefix.length - separator.length
    if (source.length > remaining) return null

    val insertion =
        when (message) {
            HistoryMessage.PROMPT -> source
            HistoryMessage.REPLY -> source.lineSequence().joinToString("\n", postfix = "\n\n") { "> $it" }
        }
    if (insertion.length > remaining) return null

    return prefix + separator + insertion
}
