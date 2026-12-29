package com.gaiaframework.code.android.browser

import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.model.Source
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.browser.BrowserState
import com.gaiaframework.code.android.feature.session.browser.inputTarget
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import com.gaiaframework.code.browser.BrowserSession
import com.gaiaframework.code.browser.BrowserTab
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedBrowserStateTest : WorkbenchFixture() {
    @Test
    fun workspaceSnapshotNeedsTheCurrentReviewAndSavedEdits() {
        val reviewed = Json.decodeFromString<CodeSession>(task)
        val ui = WorkbenchState(selected = reviewed)
        assertNull(ui.workspacePreviewBlocker)
        assertNotNull(ui.copy(selected = reviewed.copy(review = null)).workspacePreviewBlocker)
        assertNotNull(ui.copy(selected = reviewed.copy(state = "running")).workspacePreviewBlocker)
        assertNotNull(ui.copy(selected = reviewed.copy(state = "failed")).workspacePreviewBlocker)

        val file = Source("index.html", "on disk", "digest")
        assertNotNull(ui.copy(opened = file, buffer = "edited").workspacePreviewBlocker)
        assertNull(ui.copy(opened = file, buffer = file.content).workspacePreviewBlocker)
    }

    @Test
    fun changedPageInvalidatesConsentAndInputButUpdatedPixelsDoNot() {
        val original = page().inputTarget
        assertEquals(original, page(frame = "updated").inputTarget)
        assertNotEquals(original, page(address = "other.html").inputTarget)
        assertNotEquals(original, page(tab = "other").inputTarget)
        assertNotEquals(original, page(version = 3).inputTarget)
        assertNotEquals(original, page(width = 600).inputTarget)
        assertNotEquals(original, page(controller = "agent").inputTarget)
        assertNotEquals(page(chrome = true).inputTarget, page(chrome = true, includeGuide = true).inputTarget)
    }

    @Test
    fun pausedViewsStillAllowTakingControlAndStopping() {
        val state = BrowserState(paused = true)
        assertFalse(state.ready)
        assertTrue(state.canManage)
        assertFalse(state.copy(busy = true).canManage)
        assertFalse(state.copy(error = "Disconnected").canManage)
    }

    private fun page(
        frame: String = "jpeg",
        address: String = "index.html",
        tab: String = "one",
        version: Long = 2,
        width: Int = 480,
        controller: String = "human",
        chrome: Boolean = false,
        includeGuide: Boolean = false,
    ) = BrowserSession(
        id = "session",
        version = version,
        targetId = "workspace",
        kind = if (chrome) "chrome" else "workspace",
        label = "Workspace",
        controller = controller,
        address = address,
        width = width,
        height = 700,
        jpeg = frame,
        tabs =
            buildList {
                add(BrowserTab(tab, "Page", true))
                if (includeGuide) add(BrowserTab("guide", "Guide", false))
            },
    )
}
