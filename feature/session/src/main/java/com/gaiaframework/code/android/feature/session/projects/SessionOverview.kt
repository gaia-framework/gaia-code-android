package com.gaiaframework.code.android.feature.session.projects

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.SessionGroup
import com.gaiaframework.code.needsAttention

enum class SessionFilter {
    ALL,
    ACTIVE,
    ATTENTION,
    REVIEW,
    PINNED,
}

fun CodeSession.needsReply(access: CodeCapabilities?) =
    openQuestion != null &&
        access?.questions == true &&
        (question?.items == null || access.groupedQuestions)

fun CodeSession.needsApproval(access: CodeCapabilities?) = state == "running" && approval != null && access?.toolApprovals == true

private fun CodeSession.alert(
    access: CodeCapabilities?,
    catalog: CodeProjects?,
): Boolean {
    if (attentionReason == null && state == "running") return needsReply(access) || needsApproval(access)
    return needsAttention(catalog, access)
}

/** Counts reflect the current search and project, independent of the selected status chip. */
class SessionOverview(
    groups: List<SessionGroup>,
    private val access: CodeCapabilities?,
    filter: SessionFilter,
    catalog: CodeProjects? = null,
    groupChildren: Boolean = true,
) {
    val total = groups.sumOf { it.sessions.size }
    val review = groups.sumOf { group -> group.sessions.count { it.state == "review" } }
    val pinned = groups.sumOf { group -> group.sessions.count { catalog?.item(it.id)?.pinned == true } }
    val active = groups.sumOf { group -> group.sessions.count { it.active } }
    val attention = groups.sumOf { group -> group.sessions.count { it.alert(access, catalog) } }
    val hasFilters = review > 0 || active > 0 || attention > 0 || pinned > 0
    val visible =
        when (filter) {
            SessionFilter.ALL -> if (groupChildren && access?.canReview == true) groups.map { it.grouped(catalog) } else groups
            SessionFilter.PINNED -> groups.matching { catalog?.item(it.id)?.pinned == true }
            SessionFilter.ACTIVE -> groups.matching { it.active }
            SessionFilter.ATTENTION -> groups.matching { it.alert(access, catalog) }
            SessionFilter.REVIEW -> groups.matching { it.state == "review" }
        }

    private fun List<SessionGroup>.matching(predicate: (CodeSession) -> Boolean) =
        mapNotNull { group ->
            val matches = group.sessions.filter(predicate)
            if (matches.isEmpty()) null else group.copy(sessions = matches)
        }

    private fun SessionGroup.grouped(catalog: CodeProjects?): SessionGroup {
        val leads = sessions.filter { it.parentTaskId == null }.mapTo(hashSetOf()) { it.id }
        return copy(
            sessions =
                sessions.filter { task ->
                    task.parentTaskId !in leads ||
                        task.alert(access, catalog) ||
                        catalog?.item(task.id)?.pinned == true
                },
        )
    }
}
