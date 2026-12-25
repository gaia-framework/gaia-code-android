package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.android.core.model.FileBrowser
import com.gaiaframework.code.canInspectCi
import com.gaiaframework.code.withSnapshot

/** Refuse unrelated or older revisions. Keep edits pinned to their original file digest and task version. */
internal fun WorkbenchState.withSession(
    next: CodeSession,
    verification: Checkout,
): WorkbenchState {
    val previous = selected
    if (previous != null && (next.id != previous.id || next.version < previous.version)) throw CodeFailure(409)
    if (previous != null &&
        (dirty || pendingDraft != null) &&
        (next.host != previous.host || next.targetId != previous.targetId)
    ) {
        throw CodeFailure(409)
    }
    val visible =
        if (access?.canReview == true) {
            next
        } else {
            next.copy(review = null, comments = emptyList(), history = emptyList(), checkpoints = emptyList(), debugEvidence = emptyList())
        }
    val summary = visible.asSummary()
    val status = hosted?.takeIf { visible.canInspectCi(access) && it.sha == visible.pushed }
    val updated = copy(hosted = status, selected = visible, checkout = verification, sessions = sessions.withSnapshot(summary))
    if (previous?.version == next.version) return updated
    return updated.copy(
        approvedDebugVersion = null,
        diff = null,
        range = null,
        rebase = null,
        merge = merge.takeIf { dirty },
        guest = null,
        scope = ReviewScope.BRANCH,
        missingLast = false,
        fileBrowser = FileBrowser(query = fileBrowser.query),
        opened = opened.takeIf { dirty },
        buffer = buffer.takeIf { dirty }.orEmpty(),
        editedAt = editedAt.takeIf { dirty },
        restore = null,
        panel = if (panel in updated.panels) panel else Panel.TASK,
    )
}

internal fun CodeSession.asSummary() =
    copy(
        review = null,
        history = emptyList(),
        comments = emptyList(),
        checkpoints = emptyList(),
        message = null,
        queuedPrompt = null,
        debugEvidence = emptyList(),
    )
