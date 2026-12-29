package com.gaiaframework.code.android.feature.tasks.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class ElapsedTest {
    private val start = Instant.parse("2026-11-04T23:59:58Z")

    @Test fun missingTimesAndClockSkewDoNotInventDurations() {
        assertNull(elapsed(null, start))
        assertNull(elapsed(start, null))
        assertNull(elapsed(start, start.minusSeconds(1)))
    }

    @Test fun durationUsesTheServerIntervalEvenAcrossMidnight() {
        assertEquals("0s", elapsed(start, start))
        assertEquals("59s", elapsed(start, start.plusSeconds(59)))
        assertEquals("1m 0s", elapsed(start, start.plusSeconds(60)))
        assertEquals("59m 59s", elapsed(start, start.plusSeconds(3599)))
        assertEquals("27h 12m", elapsed(start, start.plusSeconds(97920)))
    }
}
