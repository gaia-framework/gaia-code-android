package com.gaiaframework.code.android.feature.session.projects

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.SessionGroup

enum class SessionFilter {
    ALL,
    ACTIVE,
    ATTENTION,
    PINNED,
}

fun CodeSession.needsReply(access: CodeCapabilities?) =
    question != null && access?.questions == true && (question?.items == null || access.groupedQuestions)

fun CodeSession.needsApproval(access: CodeCapabilities?) = state == "running" && approval != null && access?.toolApprovals == true

private fun CodeSession.needsAttention(access: CodeCapabilities?) = state == "blocked" || needsReply(access) || needsApproval(access)

/** Counts reflect the current search and project, independent of the selected status chip. */
class SessionOverview(
    groups: List<SessionGroup>,
    access: CodeCapabilities?,
    filter: SessionFilter,
    catalog: CodeProjects? = null,
    groupChildren: Boolean = true,
) {
    val pinned = groups.sumOf { group -> group.sessions.count { catalog?.item(it.id)?.pinned == true } }
    val active = groups.sumOf { group -> group.sessions.count { it.active } }
    val attention = groups.sumOf { group -> group.sessions.count { it.needsAttention(access) } }
    val hasFilters = active > 0 || attention > 0 || pinned > 0
    val visible =
        when (filter) {
            SessionFilter.ALL -> if (groupChildren && access?.canReview == true) groups.map { it.grouped(catalog) } else groups
            SessionFilter.PINNED -> groups.matching { catalog?.item(it.id)?.pinned == true }
            SessionFilter.ACTIVE -> groups.matching { it.active }
            SessionFilter.ATTENTION -> groups.matching { it.needsAttention(access) }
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
                        task.approval != null ||
                        task.question != null ||
                        task.state in setOf("blocked", "failed") ||
                        task.review?.checks?.any { it.status == "failed" } == true ||
                        catalog?.item(task.id)?.pinned == true
                },
        )
    }
}
