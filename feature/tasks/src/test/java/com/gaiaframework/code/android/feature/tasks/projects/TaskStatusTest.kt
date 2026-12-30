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
}
