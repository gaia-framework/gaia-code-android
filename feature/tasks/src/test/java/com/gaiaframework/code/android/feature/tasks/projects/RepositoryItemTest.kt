package com.gaiaframework.code.android.feature.tasks.projects

import com.gaiaframework.code.CodeCheck
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.RelatedTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepositoryItemTest {
    private val child =
        RelatedTask(
            "b",
            "api",
            "Calendar API",
            "Local Agent · Studio",
            "feature/alerts",
            3L,
            "review",
            false,
            changedFiles = 2,
            checks = listOf("passed", "failed"),
        )
    private val lead =
        CodeSession(
            "a",
            "Update calendar",
            "Calendar Web",
            "feature/web",
            "Managed Docker",
            "one",
            "review",
            1L,
            "now",
            review = CodeReview("tip", "partial", checks = listOf(CodeCheck("Test", "passed"))),
            relatedTasks = listOf(child),
        )

    @Test
    fun searchAndResultsIncludePrimaryAndChild() {
        val rows = lead.repositoryRows(true)
        assertEquals(2, rows.size)
        assertTrue(rows.first().matches("DOCKER"))
        assertEquals("Partial diff", rows.first().diff)
        assertEquals("1 check passed", rows.first().results)
        val api = rows.last()
        assertEquals("2 files", api.diff)
        assertEquals("Checks failed", api.results)
        assertEquals("Review", api.status)
        assertTrue(api.alert)
        assertTrue(api.matches("studio"))
        assertTrue(api.matches("Calendar"))
        assertTrue(api.matches("ALERTS"))
        assertFalse(api.matches("web"))
    }

    @Test
    fun savedChecksAreClearlyLabeledAndActiveTasksDoNotClaimStaleSuccess() {
        assertEquals("Saved checks", lead.repositoryRows(false).first().results)
        val working = lead.copy(state = "running", relatedTasks = listOf(child.copy(state = "running", needsInput = true)))
        val rows = working.repositoryRows(true)
        assertNull(rows.first().results)
        assertNull(rows.first().diff)
        assertEquals("Needs you", rows.last().status)
        assertNull(rows.last().results)
    }
}
