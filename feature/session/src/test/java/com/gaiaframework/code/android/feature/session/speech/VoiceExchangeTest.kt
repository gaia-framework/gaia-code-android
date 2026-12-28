package com.gaiaframework.code.android.feature.session.speech

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.CodeSpeech
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ProtocolException
import javax.net.ssl.SSLHandshakeException

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceExchangeTest {
    private val ready = CodeReply(200, """{"ready":true,"closed":false}""")

    @Test
    fun gatewayErrorsAndConnectionLossRetryOnlyTheSamePacket() =
        runTest {
            val frames = mutableListOf<String>()
            val api =
                CodeSpeech { route, body ->
                    assertEquals("code/voice/exchange", route)
                    frames += requireNotNull(body)
                    when (frames.size) {
                        1 -> CodeReply(502, "")
                        2 -> throw IOException("Connection dropped")
                        3 -> CodeReply(503, "")
                        else -> ready
                    }
                }

            assertTrue(api.exchangeWithRecovery("call", 15, "AAAAAA==") { true }.ready)
            assertEquals(4, frames.size)
            assertEquals(1, frames.distinct().size)
            assertEquals(850L, testScheduler.currentTime)
        }

    @Test
    fun quietPollCanRecoverFromAStalledConnectionAndGatewayTimeout() =
        runTest {
            var requests = 0
            val api =
                CodeSpeech { _, body ->
                    check("pcm" !in requireNotNull(body))
                    when (++requests) {
                        1 -> awaitCancellation()
                        2 -> CodeReply(504, "")
                        else -> ready
                    }
                }

            assertTrue(api.exchangeWithRecovery("call", 5, null).ready)
            assertEquals(3, requests)
            assertEquals(2350L, testScheduler.currentTime)
        }

    @Test
    fun authorizationConflictsRateLimitsAndInvalidTransportAreFinal() =
        runTest {
            val httpErrors = listOf(400, 401, 403, 404, 409, 429, 500).map(::CodeFailure)
            for (failure in httpErrors + listOf(SSLHandshakeException("No trust"), ProtocolException("Unexpected protocol"))) {
                var requests = 0
                val api =
                    CodeSpeech { _, _ ->
                        requests++
                        throw failure
                    }

                val error = runCatching { api.exchangeWithRecovery("call", 0, null) }.exceptionOrNull()
                assertEquals(failure.javaClass, error?.javaClass)
                assertEquals(failure.message, error?.message)
                assertEquals(1, requests)
            }
        }

    @Test
    fun sustainedOutageKeepsTheOriginalDeadline() =
        runTest {
            var attempts = 0
            val api =
                CodeSpeech { _, _ ->
                    attempts++
                    awaitCancellation()
                }

            val error = runCatching { api.exchangeWithRecovery("call", 20, null) }.exceptionOrNull()
            assertTrue(error is TimeoutCancellationException)
            assertEquals(4, attempts)
            assertEquals(10_000L, testScheduler.currentTime)
        }

    @Test
    fun aNewCaptureInvalidatesEvenTheLastScheduledAttempt() =
        runTest {
            for ((muteAt, expectedAttempts) in listOf(50L to 1, 200L to 2, 500L to 3)) {
                var generation = 1
                var attempts = 0
                val api =
                    CodeSpeech { _, _ ->
                        attempts++
                        CodeReply(503, "")
                    }
                launch {
                    delay(muteAt)
                    generation++
                }

                val error =
                    runCatching {
                        api.exchangeWithRecovery("call", 7, "AAAAAA==") { generation == 1 }
                    }.exceptionOrNull()

                assertTrue(error is VoiceInputChangedException)
                assertEquals(expectedAttempts, attempts)
            }
        }

    @Test
    fun hangupCancelsScheduledRetry() =
        runTest {
            var attempts = 0
            val api =
                CodeSpeech { _, _ ->
                    attempts++
                    CodeReply(503, "")
                }

            val call = launch { api.exchangeWithRecovery("call", 7, "AAAAAA==") { true } }
            delay(50)
            call.cancelAndJoin()

            assertEquals(1, attempts)
        }
}
