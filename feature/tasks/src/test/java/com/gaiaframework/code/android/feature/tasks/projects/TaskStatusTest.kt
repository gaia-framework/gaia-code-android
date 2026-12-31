package com.gaiaframework.code.android.feature.tasks.projects

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskStatusTest {
    @Test fun completionIsDistinctFromInterruptionOrPendingWork() {
        assertEquals("Completed", taskStatusLabel("review"))
        assertEquals("Stopped", taskStatusLabel("stopped"))
        assertEquals("Blocked", taskStatusLabel("blocked"))
        assertEquals("Running", taskStatusLabel("running"))
        assertEquals("Failed", taskStatusLabel("failed"))
    }

    @Test fun onlyStandaloneStatusMessagesAreRedundant() {
        assertNull(taskMessage("review", " Ready for review. "))
        assertNull(taskMessage("review", "Completed"))
        assertNull(taskMessage("review", "Review."))
        assertNull(taskMessage("running", "Running"))
        assertEquals("Completed 1 of 3 checks.", taskMessage("running", "Completed 1 of 3 checks."))
        assertEquals("Review this diff.", taskMessage("review", "Review this diff."))
    }

    @Test fun hidesOnlyAnExactPublicationParagraphWithVerifiedLinks() {
        val message = "Opened draft PR #1 on GitHub. Opened 1 related PR."
        val watch = "https://github.com/example/watch/pull/1"
        val alerts = "https://github.com/example/alerts/pull/1"
        val links = setOf(watch, alerts)
        val draft = "Draft pull request opened."
        assertNull(taskMessage("review", draft, pullRequests = setOf(watch)))
        assertEquals(draft, taskMessage("review", draft))
        assertEquals(draft, taskMessage("review", draft, pullRequests = links))
        val report = "$message\n\n- [example/watch #1]($watch)\n- [example/alerts #1]($alerts)"
        assertNull(taskMessage("review", message, " $message "))
        assertNull(taskMessage("review", message, report, links))
        assertNull(taskMessage("review", message, "Done.\n\n$report\n", links))
        assertEquals(message, taskMessage("failed", message, report, links))
        assertEquals(message, taskMessage("review", message, report, setOf(watch)))
        assertEquals(message, taskMessage("review", message, "Earlier: $report", links))
        assertEquals(message, taskMessage("review", message, "$report\nMore work remains.", links))
        assertEquals("Push failed.", taskMessage("review", "Push failed.", report, links))
    }
}
