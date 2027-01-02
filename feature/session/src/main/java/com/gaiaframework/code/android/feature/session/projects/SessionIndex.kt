package com.gaiaframework.code.android.feature.session.projects

import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.SessionGroup
import com.gaiaframework.code.newestSessions

/** A single timeline in server order, even when tasks belong to different projects. */
class SessionIndex(
    sessions: List<CodeSession>,
    private val catalog: CodeProjects?,
    browser: SessionBrowser,
    canArchive: Boolean,
) {
    private val projects = catalog?.projects.orEmpty().associateBy { it.id }
    private val project = projects[browser.projectId]
    private val query = browser.query.trim()
    private val idPrefix = query.takeIf { it.length > 1 && it.startsWith('#') }?.drop(1)
    private val title = project?.name ?: if (canArchive && browser.archived) "Archived" else "Recent"

    private val scope =
        sessions.newestSessions().filter { session ->
            val inScope = project == null || project.id == catalog?.item(session.id)?.projectId
            (!canArchive || catalog != null) && inScope && matches(session)
        }
    private val archived = scope.filter { canArchive && catalog?.archived(it) == true }
    val archivedCount = archived.size
    private val rows = if (canArchive && browser.archived) archived else scope.filterNot { canArchive && catalog?.archived(it) == true }

    val groups = if (rows.isEmpty()) emptyList() else listOf(SessionGroup(title, rows, project?.pinned == true))

    fun projectName(id: String): String? = projects[catalog?.item(id)?.projectId]?.name.takeIf { project == null }

    private fun matches(session: CodeSession): Boolean {
        if (query.isEmpty()) return true
        if (idPrefix != null && session.id.startsWith(idPrefix, ignoreCase = true)) return true
        if (session.id.equals(query, ignoreCase = true)) return true
        if (session.state == "review" && "Completed".contains(query, ignoreCase = true)) return true
        return session.title.includesQuery() ||
            session.repository.includesQuery() ||
            session.branch.includesQuery() ||
            session.host.includesQuery() ||
            session.state.includesQuery() ||
            session.model.includesQuery() ||
            projects[catalog?.item(session.id)?.projectId]?.name?.includesQuery() == true
    }

    private fun String.includesQuery() = contains(query, ignoreCase = true)
}
