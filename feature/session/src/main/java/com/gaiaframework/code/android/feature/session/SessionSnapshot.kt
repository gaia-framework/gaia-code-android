package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.android.core.model.FileBrowser
import com.gaiaframework.code.android.feature.session.conversation.QuestionDrafts
import com.gaiaframework.code.android.feature.session.conversation.receipt
import com.gaiaframework.code.android.feature.session.media.ids
import com.gaiaframework.code.canInspectCi
import com.gaiaframework.code.rawAttention
import com.gaiaframework.code.sameWorkAs
import com.gaiaframework.code.withSnapshot

/** Refuse unrelated or older revisions. Keep edits pinned to their original file digest and task version. */
internal fun WorkbenchState.withSession(
    next: CodeSession,
    verification: Checkout,
    passive: Boolean = false,
): WorkbenchState {
    val previous = selected
    validateSnapshot(next)
    val visible = visibleSession(next)
    val summary = visible.asSummary()
    val status = hosted?.takeIf { visible.canInspectCi(access) && it.sha == visible.pushed }
    val sameOwner = previous?.host == next.host && previous.targetId == next.targetId
    val sameQuestion = sameOwner && access?.questions == true && next.question != null && previous.question?.id == next.question?.id
    val queueConfirmed = queueConfirmedBy(next)
    val receipt = attemptedSteer?.receipt(next)
    val steeringConfirmed =
        receipt != null &&
            (receipt.status == "pending" || receipt.status == "applied") &&
            receipt.prompt == taskDraft.trim()
    val updated =
        copy(
            hosted = status,
            selected = visible,
            stopState = stopStateAfter(next),
            reconnecting = false,
            checkout = verification,
            sessions = if (passive) sessions.refreshInPlace(summary) else sessions.withSnapshot(summary),
            agentReply = if (sameQuestion) agentReply else "",
            questionDrafts = questionsFor(next, sameOwner),
            answerPending = false,
            decisionPending = false,
            taskDraft = if (queueConfirmed || steeringConfirmed) "" else taskDraft,
            attachments = if (queueConfirmed) emptyList() else attachments,
            attemptedQueue = attemptedQueue?.takeIf { !queueConfirmed && it.session.attempt == next.attempt },
            attemptedSteer = attemptedSteer?.takeIf { receipt == null && it.session.attempt == next.attempt },
            turnModel = if (queueConfirmed) null else turnModel,
            reasoningChoice = reasoningChoice?.takeIf { !queueConfirmed && it.model == (turnModel ?: next.model) },
        )
    return reconcileRevision(updated, next)
}

/** Progress from a selected task must not move the row someone is about to tap. */
private fun List<CodeSession>.refreshInPlace(summary: CodeSession): List<CodeSession> {
    val index = indexOfFirst { it.id == summary.id }
    if (index < 0 || this[index].version > summary.version) return withSnapshot(summary)
    if (this[index] == summary) return this
    return toMutableList().apply { this[index] = summary }
}

private fun WorkbenchState.reconcileRevision(
    updated: WorkbenchState,
    next: CodeSession,
): WorkbenchState {
    val previous = selected
    if (previous?.version == next.version && previous.permissions == next.permissions && previous.targetId == next.targetId) return updated
    return updated.copy(
        approvedDebugVersion = null,
        permissionDraft = null,
        diff = null,
        range = null,
        rebase = null,
        merge = merge.takeIf { activeDirty },
        guest = null,
        scope = ReviewScope.BRANCH,
        missingLast = false,
        fileBrowser = FileBrowser(query = fileBrowser.query),
        opened = opened.takeIf { activeDirty },
        buffer = buffer.takeIf { activeDirty }.orEmpty(),
        editedAt = editedAt.takeIf { activeDirty },
        restore = null,
        panel = if (panel in updated.panels) panel else Panel.TASK,
    )
}

private fun WorkbenchState.validateSnapshot(next: CodeSession) {
    val previous = selected
    if (previous != null && (next.id != previous.id || next.version < previous.version)) throw CodeFailure(409)
    if (previous != null &&
        (dirty || recovered.isNotEmpty() || taskDraft.isNotBlank() || attachments.isNotEmpty()) &&
        (next.host != previous.host || next.targetId != previous.targetId)
    ) {
        throw CodeFailure(409)
    }
}

private fun WorkbenchState.visibleSession(next: CodeSession): CodeSession =
    if (access?.canReview == true) {
        next
    } else {
        next.copy(
            review = null,
            relatedTasks = emptyList(),
            queuedAttachments = emptyList(),
            steering = emptyList(),
            comments = emptyList(),
            history = emptyList(),
            historyStart = 0,
            historyTotal = null,
            checkpoints = emptyList(),
            debugEvidence = emptyList(),
        )
    }

private fun WorkbenchState.questionsFor(
    next: CodeSession,
    sameOwner: Boolean,
): QuestionDrafts? =
    next.question?.takeIf { access?.questions == true && access.groupedQuestions && it.items != null }?.let { question ->
        if (sameOwner && questionDrafts != null) {
            questionDrafts.sync(question)
        } else {
            QuestionDrafts.start(question)
        }
    }

private fun WorkbenchState.queueConfirmedBy(next: CodeSession): Boolean =
    attemptedQueue != null &&
        attemptedQueue.session.attempt == next.attempt &&
        (attemptedQueue.model ?: attemptedQueue.session.model) == (next.queuedModel ?: next.model) &&
        attemptedQueue.reasoningEffort == next.queuedReasoningEffort &&
        attemptedQueue.prompt == next.queuedPrompt &&
        attemptedQueue.attachmentIds == next.queuedAttachments.map { it.id } &&
        attemptedQueue.attachmentIds == attachments.ids &&
        attemptedQueue.prompt == taskDraft.trim()

private fun WorkbenchState.stopStateAfter(next: CodeSession): StopState? {
    val previous = selected
    return when {
        stopState == null || previous == null || !next.stoppable -> null
        !next.sameWorkAs(previous) -> StopState.CHANGED
        stopState == StopState.CHANGED -> StopState.CHANGED
        else -> StopState.STILL_RUNNING
    }
}

internal fun CodeSession.asSummary() =
    copy(
        attentionReason = attentionReason ?: rawAttention()?.takeIf { it == "failure" },
        review = null,
        relatedTasks = emptyList(),
        history = emptyList(),
        historyStart = 0,
        historyTotal = null,
        comments = emptyList(),
        checkpoints = emptyList(),
        message = null,
        queuedPrompt = null,
        queuedAttachments = emptyList(),
        queuedModel = null,
        queuedReasoningEffort = null,
        steering = emptyList(),
        steerable = false,
        attempt = null,
        debugEvidence = emptyList(),
    )
