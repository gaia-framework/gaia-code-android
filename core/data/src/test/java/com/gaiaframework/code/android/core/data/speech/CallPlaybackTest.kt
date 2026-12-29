package com.gaiaframework.code.android.core.data.speech

import com.gaiaframework.code.android.core.domain.PlaybackStalledException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CallPlaybackTest {
    @Test
    fun stalledHeadEndsWithAPlaybackFailure() =
        runTest {
            val failure = runCatching { awaitPlaybackProgress<Unit> { awaitCancellation() } }.exceptionOrNull()

            assertTrue(failure is PlaybackStalledException)
            assertEquals(2_000L, testScheduler.currentTime)
        }

    @Test
    fun zeroWritesCannotBlockTheCallIndefinitely() =
        runTest {
            val failure = runCatching { writeWhenReady { 0 } }.exceptionOrNull()

            assertTrue(failure is PlaybackStalledException)
            assertEquals(2_000L, testScheduler.currentTime)
        }

    @Test
    fun eachSuccessfulWriteResetsTheDeadline() =
        runTest {
            repeat(3) {
                val readyAt = testScheduler.currentTime + 1_200L
                val bytes = writeWhenReady { if (testScheduler.currentTime < readyAt) 0 else 32 }

                assertEquals(32, bytes)
            }
            assertEquals(3_600L, testScheduler.currentTime)
        }

    @Test
    fun cancellationByTheCallerKeepsItsOriginalCause() =
        runTest {
            val failure = runCatching { withTimeout(40L) { writeWhenReady { 0 } } }.exceptionOrNull()

            assertTrue(failure is TimeoutCancellationException)
            assertEquals(40L, testScheduler.currentTime)
        }

    @Test
    fun elapsedPayloadExcludesTailAndSurvivesHardwareCounterWrap() {
        assertEquals(240, remainingFrames(480, 240))
        assertEquals(0, remainingFrames(480, 480))
        assertEquals(0, remainingFrames(480, 721))
        assertEquals(1, remainingFrames(0x80000000L, Int.MAX_VALUE))
        assertEquals(8, remainingFrames(0x100000004L, -4))
        assertEquals(0, remainingFrames(0x200000004L, 12))
    }

    @Test
    fun shortClipsGetTimeToPrimeWhileActivePlaybackFinishesBeforeRunningEmpty() {
        assertEquals(240L, continuationDelay(priming = true, pending = 2))
        assertEquals(192L, continuationDelay(priming = false, pending = 5760))
        assertEquals(0L, continuationDelay(priming = false, pending = 1024))
        assertEquals(0L, continuationDelay(priming = false, pending = 0))
    }
}
