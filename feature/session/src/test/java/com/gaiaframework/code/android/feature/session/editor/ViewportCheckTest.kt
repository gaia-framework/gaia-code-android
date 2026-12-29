package com.gaiaframework.code.android.feature.session.editor

import com.gaiaframework.code.CodeExtension
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.GuestResult
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportCheckTest {
    private val task = CodeSession("one", "Task", "repo", "topic", "host", "m", "review", 2, "now", review = CodeReview("r", "patch"))

    private fun capture(
        viewport: String,
        width: Int,
        previous: GuestReport? = null,
        revision: String = "r",
        id: String = "one",
        page: String = "index.html",
    ): GuestReport {
        val command = CodeExtension(viewport, "demo", "Check $viewport", "recipe", "image", "test")
        val evidence = """{"title":"Demo","url":"file:///work/$page","viewport":"$viewport",
            "width":$width,"content":$width,"missingAlt":0}"""
        return GuestReport(command, revision, GuestResult(task.copy(id = id), evidence, 0), previous)
    }

    @Test fun viewportResultsAreOrderedAndReplacedBySize() {
        val desktop = capture("desktop", 1440)
        val phone = capture("phone", 360, desktop)
        val tablet = capture("tablet", 800, phone)
        val latest = capture("phone", 390, tablet)
        assertEquals(listOf(390, 800, 1440), latest.checks.map { it.evidence.width })
    }

    @Test fun neverCombinesDifferentPagesTasksOrRevisions() {
        val phone = capture("phone", 360)
        assertEquals(1, capture("tablet", 800, phone, revision = "changed").checks.size)
        assertEquals(1, capture("tablet", 800, phone, page = "other.html").checks.size)
        assertEquals(1, capture("tablet", 800, phone, id = "other").checks.size)
    }
}
