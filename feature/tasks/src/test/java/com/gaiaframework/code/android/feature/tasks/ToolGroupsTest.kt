package com.gaiaframework.code.android.feature.tasks

import com.gaiaframework.code.RunContext
import com.gaiaframework.code.RunEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ToolGroupsTest {
    private val edit = RunEntry("tool", "Edited", "now", operation = "edit", path = "a.ts", state = "completed")
    private val check = edit.copy(operation = "check", path = null, command = "npm test")
    private val progress = RunEntry("progress", "Checking", "later")

    @Test fun fileCountsAreDistinctAndCommandsCountEveryInvocation() {
        val read = edit.copy(operation = "read")
        val steps = listOf(edit, edit, edit.copy(path = "b.ts"), read, check, check, check)
        val group = steps.activityBlocks().single()
        assertEquals("Edited 2 files, read a file, ran 3 commands", group.summary())
        assertEquals("completed", group.state)
    }

    @Test fun neverGroupAcrossOtherEntriesOrInventSuccess() {
        val failed = edit.copy(state = "failed")
        val legacy = RunEntry("tool", "Legacy", "earlier")
        val active = check.copy(state = "running")
        val stopped = check.copy(state = "stopped")
        val entries = listOf(legacy, failed, progress, active, progress.copy(kind = "reasoning"), stopped)
        val groups = entries.activityBlocks()
        assertEquals(listOf(legacy, failed, progress, active, stopped), groups.map { it.first })
        assertEquals(listOf(null, "failed", null, "running", "stopped"), groups.map { it.state })
        assertEquals("Running a command", groups[3].summary())
        assertEquals("An edit", groups[1].summary())
    }

    @Test fun reportedUsageUsesOnlyValidBudgetsAndDistinguishesAlmostEmptyAndFull() {
        val context = RunContext(73, 100, 20, 80, "estimated", "now")
        assertEquals(91, context.percent)
        assertEquals("≈91%", context.displayPercent(91))
        val low = RunContext(1, 1100, 100, 1000, "measured", "now")
        assertEquals("<1%", low.displayPercent(requireNotNull(low.percent)))
        assertEquals("≈<1%", low.copy(accuracy = "estimated").displayPercent(0))
        assertEquals(">99%", low.copy(inputTokens = 999).displayPercent(100))
        assertEquals("100%", low.copy(inputTokens = 1000).displayPercent(100))
        assertNull(context.copy(inputTokens = 100, accuracy = "measured").percent)
        assertNull(context.copy(reservedOutputTokens = 1).percent)
        assertNull(context.copy(usableTokens = 0).percent)
        assertNull(context.copy(inputTokens = -1).percent)
        assertNull(context.copy(accuracy = "unknown").percent)
    }
}
