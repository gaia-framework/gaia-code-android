package com.gaiaframework.code.android.feature.session.checks

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.LinkedCheck
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.projects.LinkResult
import com.gaiaframework.code.android.feature.session.projects.LinkedTask
import com.gaiaframework.code.android.feature.session.projects.LinkedTasks

/** Keep selection independent of the two comparison panes. Never store prompts or review contents here. */
data class CheckGroup(
    val selection: List<String> = emptyList(),
    val results: Map<String, String> = emptyMap(),
    val notice: String? = null,
)

val WorkbenchState.canCheckGroups get() = supportsLinks && access?.checkBatches == true

internal fun CodeCapabilities.allowsGroups(previous: CodeCapabilities): Boolean =
    supported &&
        projects &&
        canReview &&
        checkBatches &&
        (!previous.interactive || interactive) &&
        targets == previous.targets

internal fun LinkedCheck.result(item: LinkedTask): String {
    val task = item.session ?: return item.requestStatus
    val review = task.review
    return when {
        task.state != "review" -> task.state
        review == null -> "Review unavailable"
        review.revision != revision -> "Revision changed · open task"
        else -> "${CheckReport(review).outcome.title} · ${revision.take(9)}"
    }
}

internal val LinkedTask.requestStatus get() =
    when (result) {
        LinkResult.ACCEPTED -> "Request accepted"
        LinkResult.DENIED -> "Access unavailable"
        LinkResult.OUTDATED -> "Review changed"
        LinkResult.UNCERTAIN -> "Unconfirmed · refresh and resume"
        LinkResult.UNAVAILABLE -> "Review unavailable"
        LinkResult.REJECTED -> "Request declined"
        null -> "Skipped · review changed or unavailable"
    }

internal fun LinkedTasks.groupRows(
    ui: WorkbenchState,
    ids: List<String>,
): List<CodeSession> {
    val candidates = choices(ui).associateBy { it.id }
    return ids.mapNotNull(candidates::get)
}
