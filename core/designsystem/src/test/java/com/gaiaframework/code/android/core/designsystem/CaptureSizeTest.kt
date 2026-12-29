package com.gaiaframework.code.android.core.designsystem

import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureSizeTest {
    @Test
    fun ordinaryCapturesStillRequireExactDimensions() {
        val viewport = IntSize(2048, 1024)
        assertTrue(viewport.matchesCapture(viewport, false))
        assertFalse(viewport.matchesCapture(IntSize(2048, 1023), false))
        assertFalse(viewport.matchesCapture(IntSize(1024, 512), false))
    }

    @Test
    fun chromeAcceptsRoundedDownscalingAndDevicePixels() {
        assertTrue(IntSize(2560, 1376).matchesCapture(IntSize(1664, 894), true))
        assertTrue(IntSize(1376, 2560).matchesCapture(IntSize(894, 1664), true))
        assertTrue(IntSize(1024, 768).matchesCapture(IntSize(2048, 1536), true))
    }

    @Test
    fun chromeRejectsMismatchedGeometry() {
        val viewport = IntSize(2560, 1376)
        assertFalse(viewport.matchesCapture(IntSize(1664, 900), true))
        assertFalse(viewport.matchesCapture(IntSize(894, 1664), true))
    }
}
