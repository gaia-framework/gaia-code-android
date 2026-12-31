package com.gaiaframework.code.android.feature.tasks.activity

import com.gaiaframework.code.Clarification
import com.gaiaframework.code.RunActivity
import com.gaiaframework.code.RunContext
import com.gaiaframework.code.RunEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ToolGroupsTest {
    private val edit = RunEntry("tool", "Edited", "now", operation = "edit", path = "a.ts", state = "completed")
    private val check = edit.copy(operation = "check", path = null, command = "npm test")
    private val progress = RunEntry("progress", "Checking", "later")

    @Test fun staleVerificationStopsWithTheTaskWithoutInventingASuccess() {
        val verify = check.copy(operation = "verify", state = "running")
        val run = RunActivity("id", "now", "running", entries = listOf(verify))
        val active = run.forDisplay("running").entries.activityBlocks()
        assertEquals("Verifying changes", active.single().summary())
        val stopped = run.forDisplay("stopped")
        assertEquals("stopped", stopped.status)
        assertEquals("stopped", stopped.entries.single().state)
        val blocks = stopped.entries.activityBlocks()
        assertEquals("Verification", blocks.single().summary())
        assertEquals("incomplete", run.forDisplay(null).status)
        val completed = run.copy(status = "completed").forDisplay("review")
        assertEquals("incomplete", completed.entries.single().state)
        assertEquals("running", run.entries.single().state)
    }

    private fun marker(
        index: Int,
        at: String = "2026-01-01T00:00:02Z",
    ) = RunEntry("clarification", "Question answered", at, id = "clarification:$index")

    @Test fun groupedRepliesSplitToolsAndOnlyAppearInExpandedActivity() {
        val replies = listOf(Clarification("Where?", "Local"), Clarification("Which test?"))
        val steps = listOf(edit, marker(0), marker(1), marker(1), check, marker(8)).activityBlocks(replies)
        assertEquals(listOf(edit, marker(0), check), steps.map { it.first })
        assertEquals(replies, steps[1].replies)
        assertEquals(listOf(marker(0), marker(1)), steps[1].entries)
        assertEquals(steps, steps.visibleBlocks(expanded = true, reasoning = false, active = false))
        assertEquals(check, steps.visibleBlocks(expanded = false, reasoning = false, active = false).single().first)
        val live = steps.take(2).visibleBlocks(expanded = false, reasoning = false, active = true)
        assertEquals(edit, live.single().first)
    }

    @Test fun ordinalsDoNotShiftWhenActivityIsTrimmedOrTimesDiffer() {
        val replies = listOf(Clarification("First?"), Clarification("Next?", "Yes"), Clarification("Again?", "No"))
        val entries = listOf(progress, marker(1), marker(2, "2026-01-01T00:00:04Z"))
        val steps = entries.activityBlocks(replies, omitted = 4)
        assertEquals(replies, steps.flatMap { it.replies })
        assertNull(steps.first().first)
        assertEquals(entries, steps.drop(1).map { it.first })
        val legacy = listOf(progress).activityBlocks(replies)
        assertNull(legacy.last().first)
        assertEquals(replies, legacy.last().replies)
        assertEquals(emptyList<ActivityBlock>(), listOf(marker(0)).activityBlocks())
    }

    @Test fun onlyPublicSummariesReceiveNumbersAndEachRunStartsAtOne() {
        val summary = progress.copy(kind = "reasoning", text = "Checks compare local and hosted URLs.")
        val run = listOf(progress, summary, check, summary.copy(text = " "), summary)
        assertEquals(listOf(0, 1, 0, 2), run.activityBlocks().map { it.summaryNumber })
        assertEquals(1, listOf(summary).activityBlocks().single().summaryNumber)
    }

    @Test fun collapsedLongTurnKeepsOnlyCurrentWorkAndExpandsInOriginalOrder() {
        val entries =
            List(200) { index ->
                val reasoning = progress.copy(kind = "reasoning", text = "Summary $index")
                listOf(edit.copy(id = index.toString()), reasoning, progress.copy(text = "Step $index"))
            }.flatten()
        val groups = entries.activityBlocks()
        assertEquals(listOf(entries[597], entries.last()), groups.visibleBlocks(false, false, true).map { it.first })
        assertEquals(entries[597], groups.visibleBlocks(false, false, false).single().first)
        assertEquals(entries, groups.visibleBlocks(true, true, true).map { it.first })
        assertEquals(entries.filterNot { it.kind == "reasoning" }, groups.visibleBlocks(true, false, true).map { it.first })
        assertEquals(1, (entries + edit).activityBlocks().visibleBlocks(false, false, true).size)
    }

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
        assertEquals(entries, groups.map { it.first })
        assertEquals(listOf(null, "failed", null, "running", null, "stopped"), groups.map { it.state })
        assertEquals("Running a command", groups[3].summary())
        assertEquals("An edit", groups[1].summary())
    }

    @Test fun compactionInvalidatesOlderMeasurementsUntilANewRequest() {
        val snapshot = RunContext(20, 100, 20, 80, "measured", "2026-01-01T00:00:01Z")
        val marker = RunEntry("compaction", "Compacted", "2026-01-01T00:00:02Z")
        val run = RunActivity("id", "now", "running", entries = listOf(marker), context = snapshot)
        assertNull(run.currentContext)
        assertEquals(25, run.copy(context = snapshot.copy(at = "2026-01-01T00:00:03Z")).currentContext?.percent)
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
