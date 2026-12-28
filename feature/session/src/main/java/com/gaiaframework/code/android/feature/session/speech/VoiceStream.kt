package com.gaiaframework.code.android.feature.session.speech

import com.gaiaframework.code.CodeSpeech
import com.gaiaframework.code.SpeechChoice
import com.gaiaframework.code.VoiceMessage
import com.gaiaframework.code.VoiceTask
import com.gaiaframework.code.android.core.domain.PcmSpeaker
import com.gaiaframework.code.android.core.domain.SpeechDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Base64

/** Only this exact Code notice is safe to display. Never retain raw provider details. */
internal class VoiceProviderException(
    detail: String?,
) : IOException("Voice provider unavailable") {
    val advice = CREDITS_NOTICE.takeIf { detail == it }

    private companion object {
        const val CREDITS_NOTICE = "The voice provider is out of prepaid credits. Choose another provider in Speech settings."
    }
}

internal class VoiceStream(
    private val api: CodeSpeech,
    private val device: SpeechDevice,
    private val onReady: (Boolean) -> Unit,
    private val onTask: (String) -> Unit,
    private val onTranscript: (VoiceMessage) -> Unit,
) {
    private class Capture

    private class Packet(
        val capture: Capture,
        val bytes: ByteArray,
    )

    private val capture = MutableStateFlow<Capture?>(null)

    // Ten 120 ms packets absorb the short retry window. Keep latency and memory
    // bounded if the provider stalls for longer, and purge the queue on mute.
    private val microphone = Channel<Packet>(10, BufferOverflow.DROP_OLDEST)
    private var ready = false
    private var muted = false
    private var playback: PcmSpeaker? = null

    fun useLoudspeaker(
        enabled: Boolean,
        onReset: () -> Unit,
    ) = playback?.useLoudspeaker(enabled, onReset) == true

    fun mute(value: Boolean) {
        muted = value
        updateCapture()
    }

    private fun updateCapture() {
        if (ready && !muted) {
            // A quick mute and unmute must invalidate both in-flight reads and scheduled retries.
            if (capture.value == null) capture.value = Capture()
            return
        }

        capture.value = null
        while (microphone.tryReceive().isSuccess) {
            // Discard audio captured before mute.
        }
    }

    suspend fun run(
        session: String?,
        choice: SpeechChoice,
        newTask: VoiceTask?,
    ) {
        // A hang-up during startup still has to receive the call ID to close the remote stream.
        val id = withContext(NonCancellable) { withTimeout(12_000) { api.start(session, choice, newTask) } }
        try {
            currentCoroutineContext().ensureActive()
            pump(id)
        } finally {
            withContext(NonCancellable) {
                runCatching { withTimeout(4_000) { api.stop(id) } }
            }
        }
    }

    /** Wait indefinitely for the next utterance without keeping an empty track running. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun playOutput(
        speaker: PcmSpeaker,
        output: Channel<ByteArray>,
    ) {
        var next = output.receiveCatching()

        while (next.isSuccess) {
            val bytes = next.getOrThrow()
            if (bytes.isEmpty()) {
                speaker.flush()
                next = output.receiveCatching()
                continue
            }

            speaker.write(bytes)
            next =
                select {
                    output.onReceiveCatching { it }
                    onTimeout(speaker.idleDelayMillis) {
                        speaker.drain()
                        output.receiveCatching()
                    }
                }
        }

        currentCoroutineContext().ensureActive()
        speaker.drain()
    }

    private suspend fun pump(id: String) =
        coroutineScope {
            val output = Channel<ByteArray>(96)
            val input =
                launch {
                    capture.collectLatest { active ->
                        if (active != null) {
                            withContext(Dispatchers.IO) {
                                device.microphone().use { recorder ->
                                    while (capture.value === active && currentCoroutineContext().isActive) {
                                        val bytes = recorder.read()
                                        currentCoroutineContext().ensureActive()
                                        if (capture.value === active) microphone.trySend(Packet(active, bytes))
                                    }
                                }
                            }
                        }
                    }
                }
            val play =
                launch {
                    device.speaker().use { speaker ->
                        playback = speaker
                        try {
                            // Audio deadlines should not depend on Compose layout or rendering.
                            withContext(Dispatchers.IO) { playOutput(speaker, output) }
                        } finally {
                            playback = null
                        }
                    }
                }
            var sequence = 0L
            try {
                while (isActive) {
                    val packet = if (capture.value != null) withTimeoutOrNull(200) { microphone.receive() } else null
                    val current = packet?.takeIf { it.capture === capture.value }
                    val pcm = current?.let { Base64.getEncoder().encodeToString(it.bytes) }
                    val response = api.exchangeWithRecovery(id, sequence++, pcm) { current?.capture === capture.value }
                    // A transport can finish an exchange after hangup or a change of task.
                    currentCoroutineContext().ensureActive()
                    response.sessionId?.takeIf(String::isNotBlank)?.let(onTask)
                    if (ready != response.ready) {
                        ready = response.ready
                        onReady(ready)
                        updateCapture()
                    }
                    var providerError: VoiceProviderException? = null
                    for (event in response.events) {
                        when (event.type) {
                            "audio" -> {
                                val data = Base64.getDecoder().decode(requireNotNull(event.pcm))
                                // Fixed 100 ms slices keep the playback queue bounded even for bursty providers.
                                for (offset in data.indices step 4800) {
                                    output.send(data.copyOfRange(offset, minOf(data.size, offset + 4800)))
                                }
                            }
                            "interrupted" -> {
                                while (output.tryReceive().isSuccess) {
                                    // Drop the superseded response before flushing the hardware buffer.
                                }
                                output.send(ByteArray(0))
                            }
                            "transcript" -> event.transcript()?.let(onTranscript)
                            "error" -> if (providerError?.advice == null) providerError = VoiceProviderException(event.message)
                        }
                    }
                    if (response.closed || providerError != null) {
                        // A terminal error can share the last batch with playable audio.
                        // Release the microphone now, but finish the reply unless the user hangs up.
                        input.cancel()
                        output.close()
                        play.join()
                        if (providerError != null) throw providerError
                        break
                    }
                    if (capture.value == null) delay(200)
                }
            } finally {
                input.cancel()
                play.cancel()
                microphone.cancel()
                output.cancel()
            }
        }
}
