package com.gaiaframework.code.android.feature.session.speech

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSpeech
import com.gaiaframework.code.VoiceResponse
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.ProtocolException
import javax.net.ssl.SSLException

private val retryDelays = longArrayOf(100, 250, 500)
private val transientStatuses = setOf(502, 503, 504)

internal class VoiceInputChangedException : IllegalStateException()

/**
 * The server can replay its last response only for the identical sequence and payload.
 * Never advance the call, restart it, or retry other workspace requests here.
 */
internal suspend fun CodeSpeech.exchangeWithRecovery(
    id: String,
    sequence: Long,
    pcm: String?,
    captureIsCurrent: () -> Boolean = { false },
): VoiceResponse =
    withTimeout(10_000) {
        suspend fun send(): VoiceResponse {
            currentCoroutineContext().ensureActive()
            // If mute invalidated an uncertain packet, neither replaying it nor
            // replacing it with silence at the same sequence is safe.
            if (pcm != null && !captureIsCurrent()) throw VoiceInputChangedException()
            return exchange(id, sequence, pcm)
        }

        for (backoff in retryDelays) {
            try {
                val response = withTimeoutOrNull(2_000) { send() }
                if (response != null) return@withTimeout response
            } catch (error: IOException) {
                currentCoroutineContext().ensureActive()
                if (error is CodeFailure && error.status !in transientStatuses) throw error
                if (error is SSLException || error is ProtocolException) throw error
            }

            delay(backoff)
        }

        send()
    }
