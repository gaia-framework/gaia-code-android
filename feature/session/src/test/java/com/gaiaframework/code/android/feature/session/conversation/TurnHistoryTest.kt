package com.gaiaframework.code.android.feature.session.conversation

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTurn
import com.gaiaframework.code.TurnPage
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.asSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnHistoryTest {
    private val task =
        CodeSession(
            "demo",
            "Task",
            "Repo",
            "main",
            "Managed",
            "model",
            "review",
            5,
            "now",
            history = List(40) { CodeTurn("Latest ${99960 + it}") },
            historyStart = 99960,
            historyTotal = 100000,
        )

    @Test fun visiblePagesArePrioritizedBeforePrefetchOnEitherSide() {
        assertEquals(emptySet<Int>(), pagesNear(99994, 99999, 99960))
        assertEquals(setOf(99920), pagesNear(99969, 99978, 99960))
        assertEquals(listOf(40, 80, 0), pagesNear(41, 81, 125).toList())
        assertEquals(setOf(0, 40), pagesNear(3, 36, 125))
        assertEquals(setOf(80, 120), pagesNear(118, 138, 125))
        assertEquals(emptySet<Int>(), pagesNear(0, 2, 0))
    }

    @Test fun readsEveryTurnInBothDirectionsWithBoundedMemory() {
        var window = TurnWindow()
        val offsets = 0 until task.historyStart step 40
        for (direction in listOf(offsets, offsets.reversed())) {
            for (offset in direction) {
                val page = TurnPage(offset, task.turnCount, List(40) { CodeTurn("Prompt ${offset + it}") })
                window = window.withPage(page, offset)
                assertTrue(window.pages.size <= 4)
                repeat(40) { row ->
                    assertEquals("Prompt ${offset + row}", window.turn(task, offset + row)?.prompt)
                }
            }
        }
        assertNull(window.turn(task, 50000))
        assertEquals("Latest 99999", window.turn(task, 99999)?.prompt)
        assertEquals(100000, task.turnCount)
        assertEquals(0, task.asSummary().turnCount)
    }

    @Test fun inlineHistoryWinsOverOverlappingPages() {
        val cache = TurnWindow().withPage(TurnPage(99960, 100000, List(40) { CodeTurn("Stale") }), 99960)
        assertEquals("Latest 99960", cache.turn(task, 99960)?.prompt)
        val legacy = task.copy(historyStart = 0, historyTotal = null)
        assertEquals(40, legacy.turnCount)
        assertEquals("Latest 99999", cache.turn(legacy, 39)?.prompt)
    }

    @Test fun closedTabsReopenOnceAndMustStillBeAuthorized() {
        val ui =
            WorkbenchState(
                selected = task.copy(review = CodeReview("abc", "", false)),
                access = CodeCapabilities(canReview = true),
                panel = Panel.CHECKS,
                taskDraft = "Keep me",
            )
        val opened = ui.revealPanel().revealPanel()
        assertEquals(listOf(Panel.CHANGES, Panel.CHECKS), opened.openTabs)
        val closed = opened.closingPanel()
        assertEquals(Panel.TASK, closed.panel)
        assertEquals(listOf(Panel.CHANGES), closed.openTabs)
        assertEquals("Keep me", closed.taskDraft)
        assertEquals(opened, closed.copy(panel = Panel.CHECKS).revealPanel())
        assertTrue(opened.withAccess(CodeCapabilities()).openTabs.isEmpty())
    }
}
