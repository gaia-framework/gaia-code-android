package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.CodeCheck
import com.gaiaframework.code.CodeReview
import org.junit.Assert.assertEquals
import org.junit.Test

class CheckReportTest {
    private fun report(vararg states: String) = CheckReport(CodeReview("tip", "", checks = states.map { CodeCheck("build", it) }))

    @Test fun resetAfterEditMeansUntested() {
        val review = CodeReview("old", "", checks = listOf(CodeCheck("test", "failed")))
        val latest = CheckReport(review.copy(revision = "tip", checks = emptyList()))
        assertEquals(CheckOutcome.FAILED, CheckReport(review).outcome)
        assertEquals(CheckOutcome.MISSING, latest.outcome)
        assertEquals("tip", latest.revision)
        assertEquals("Run checks", latest.runLabel)
        assertEquals("", latest.counts)
    }

    @Test fun failureWinsEvenWithPendingChecks() {
        val result = report("unknown", "failed", "passed")
        assertEquals(CheckOutcome.FAILED, result.outcome)
        assertEquals("1 passed · 1 failed · 1 incomplete", result.counts)
        assertEquals("Rerun checks", result.runLabel)
    }

    @Test fun unknownPendingAndFutureStatesAreIncomplete() {
        for (status in listOf("unknown", "pending", "skipped", "future")) {
            assertEquals(CheckOutcome.INCOMPLETE, report("passed", status).outcome)
            assertEquals("Incomplete", CodeCheck("test", status).resultLabel)
        }
    }

    @Test fun everyCheckMustPass() {
        val result = report("passed", "passed")
        assertEquals(CheckOutcome.PASSED, result.outcome)
        assertEquals("2 passed", result.counts)
    }
}
