package com.gaiaframework.code.android.feature.session.review

import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeSession

/** Older servers only allow hosted publication in Assistant, even on review-only paired clients. */
fun CodeAction.canConfirm(
    task: CodeSession,
    access: CodeCapabilities,
): Boolean {
    if (task.github && task.githubActions == null && publishes) return false
    return available(task, access)
}

private val hostedActions = setOf(CodeAction.PUSH, CodeAction.DRAFT, CodeAction.READY, CodeAction.MERGE)

val CodeAction.publishes get() = this in hostedActions
