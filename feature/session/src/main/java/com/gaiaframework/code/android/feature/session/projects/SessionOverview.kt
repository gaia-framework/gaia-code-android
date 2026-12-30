package com.gaiaframework.code.android.feature.session.projects

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.SessionGroup

enum class SessionFilter {
    ALL,
    ACTIVE,
    ATTENTION,
}

fun CodeSession.needsReply(access: CodeCapabilities?) =
    question != null && access?.questions == true && (question?.items == null || access.groupedQuestions)

fun CodeSession.needsApproval(access: CodeCapabilities?) = state == "running" && approval != null && access?.toolApprovals == true

private fun CodeSession.needsAttention(access: CodeCapabilities?) = needsReply(access) || needsApproval(access)

/** Counts reflect the current search and project, independent of the selected status chip. */
class SessionOverview(
    groups: List<SessionGroup>,
    access: CodeCapabilities?,
    filter: SessionFilter,
) {
    val active = groups.sumOf { group -> group.sessions.count { it.active } }
    val attention = groups.sumOf { group -> group.sessions.count { it.needsAttention(access) } }
    val visible =
        when (filter) {
            SessionFilter.ALL -> groups
            SessionFilter.ACTIVE -> groups.matching { it.active }
            SessionFilter.ATTENTION -> groups.matching { it.needsAttention(access) }
        }

    private fun List<SessionGroup>.matching(predicate: (CodeSession) -> Boolean) =
        mapNotNull { group ->
            val matches = group.sessions.filter(predicate)
            if (matches.isEmpty()) null else group.copy(sessions = matches)
        }
}
