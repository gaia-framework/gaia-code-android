package com.gaiaframework.code.android.projects

import com.gaiaframework.code.CodeProject
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.Membership
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.android.feature.session.projects.SessionFilter
import com.gaiaframework.code.android.feature.session.projects.SessionIndex
import com.gaiaframework.code.android.feature.session.projects.SessionOverview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionIndexTest {
    private val task = CodeSession("abc123", "First", "repo", "branch", "host", "model", "review", 1, "now")
    private val blocked = task.copy(id = "def456", title = "Second", state = "blocked")
    private val archived = task.copy(id = "abc456", title = "Third")
    private val sessions = listOf(task, blocked, archived)
    private val catalog =
        CodeProjects(
            1,
            listOf(CodeProject("p1", "Calendar", true)),
            listOf(Membership(task.id, false, "p1"), Membership(blocked.id, true), Membership(archived.id, true, "p1", 1)),
        )

    private fun index(browser: SessionBrowser = SessionBrowser()) = SessionIndex(sessions, catalog, browser, canArchive = true)

    @Test fun recentKeepsServerOrderAcrossProjectsAndPinning() {
        val all = index()
        assertEquals(listOf(task, blocked), all.groups.single().sessions)
        assertEquals("Calendar", all.projectName(task.id))
        val saved = SessionOverview(all.groups, null, SessionFilter.PINNED, catalog)
        assertEquals(1, saved.pinned)
        assertEquals(listOf(blocked), saved.visible.single().sessions)
        val attention = SessionOverview(all.groups, null, SessionFilter.ATTENTION, catalog)
        assertEquals(1, attention.attention)
        assertEquals(listOf(blocked), attention.visible.single().sessions)
    }

    @Test fun searchMatchesProjectShortIdAndDisplayedStatusWithoutLeakingArchivedTasks() {
        for (query in listOf(" calenDAR ", "#ABC", "abc123", "Completed", "review")) {
            assertEquals(listOf(task), index(SessionBrowser(query)).groups.single().sessions)
        }
        assertTrue(index(SessionBrowser("#abc4")).groups.isEmpty())
        assertTrue(index(SessionBrowser("def")).groups.isEmpty())
        assertEquals("Archived", index(SessionBrowser(archived = true)).groups.single().title)
        assertEquals(listOf(archived), index(SessionBrowser("#abc4", archived = true)).groups.single().sessions)
        assertTrue(index(SessionBrowser("Second", "p1")).groups.isEmpty())
        assertTrue(index(SessionBrowser(projectId = "p1")).groups.single().pinnedProject)
    }
}
