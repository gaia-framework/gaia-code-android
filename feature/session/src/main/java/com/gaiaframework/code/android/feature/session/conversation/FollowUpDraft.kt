package com.gaiaframework.code.android.feature.session.conversation

import com.gaiaframework.code.CodeTurn
import com.gaiaframework.code.SteeringMessage
import com.gaiaframework.code.android.feature.session.StopState
import com.gaiaframework.code.android.feature.session.WorkbenchState

const val FOLLOW_UP_LIMIT = 4_000

enum class HistoryMessage { PROMPT, REPLY }

val WorkbenchState.canSteer
    get() = attachments.isEmpty() && stopState == null && !decisionPending && !answerPending && selected?.canSteer(access) == true

/** A live snapshot carries the latest guidance. Historical pages carry it on the turn itself. */
fun WorkbenchState.guidance(
    index: Int,
    turn: CodeTurn,
): List<SteeringMessage> {
    val session = selected ?: return emptyList()
    return if (index == session.turnCount - 1 && session.steering.isNotEmpty()) session.steering else turn.steering
}

/** The history actions and editable field must agree, including when a question is deferred. */
fun WorkbenchState.showsFollowUp(deferredQuestionId: String?): Boolean {
    val session = selected ?: return false
    if (stopState == StopState.REQUESTED || proposal != null) return false
    if (session.queuedPrompt != null && !canSteer) return false

    val question = session.openQuestion?.takeIf { access?.questions == true }
    return if (question != null) {
        question.id == deferredQuestionId && (session.canQueue || canSteer)
    } else {
        session.canQueue || session.resumable || canSteer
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
