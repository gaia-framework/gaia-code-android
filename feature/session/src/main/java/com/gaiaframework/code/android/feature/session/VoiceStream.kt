package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSpeech
import com.gaiaframework.code.SpeechChoice
import com.gaiaframework.code.VoiceMessage
import com.gaiaframework.code.VoiceResponse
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

internal class VoiceStream(
    private val api: CodeSpeech,
    private val device: SpeechDevice,
    private val onReady: (Boolean) -> Unit,
    private val onTask: (String) -> Unit,
    private val onTranscript: (VoiceMessage) -> Unit,
) {
    private val capture = MutableStateFlow(false)
    private val microphone = Channel<ByteArray>(3, BufferOverflow.DROP_OLDEST)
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
        capture.value = ready && !muted
        if (!capture.value) {
            while (microphone.tryReceive().isSuccess) {
                // Discard audio captured before mute.
            }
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
                    onTimeout(500) {
                        speaker.pauseIfDrained()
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
                    capture.collectLatest { enabled ->
                        if (enabled) {
                            withContext(Dispatchers.IO) {
                                device.microphone().use { recorder ->
                                    while (capture.value && currentCoroutineContext().isActive) {
                                        val bytes = recorder.read()
                                        currentCoroutineContext().ensureActive()
                                        if (capture.value) microphone.trySend(bytes)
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
                            playOutput(speaker, output)
                        } finally {
                            playback = null
                        }
                    }
                }
            var sequence = 0L
            try {
                while (isActive) {
                    val bytes = if (capture.value) withTimeoutOrNull(200) { microphone.receive() } else null
                    val pcm = if (bytes != null && capture.value) Base64.getEncoder().encodeToString(bytes) else null
                    val response = exchange(id, sequence++, pcm)
                    // A transport can finish an exchange after hangup or a change of task.
                    currentCoroutineContext().ensureActive()
                    response.sessionId?.takeIf(String::isNotBlank)?.let(onTask)
                    if (ready != response.ready) {
                        ready = response.ready
                        onReady(ready)
                        updateCapture()
                    }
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
                            "error" -> throw IOException("Voice provider unavailable")
                        }
                    }
                    if (response.closed) {
                        // A final exchange can contain audio. Let the speaker consume it before disposal.
                        input.cancel()
                        output.close()
                        play.join()
                        break
                    }
                    if (!capture.value) delay(200)
                }
            } finally {
                input.cancel()
                play.cancel()
                microphone.cancel()
                output.cancel()
            }
        }

    private suspend fun exchange(
        id: String,
        sequence: Long,
        pcm: String?,
    ): VoiceResponse =
        withTimeout(10_000) {
            try {
                api.exchange(id, sequence, pcm)
            } catch (error: IOException) {
                if (error is CodeFailure) throw error
                currentCoroutineContext().ensureActive()
                api.exchange(id, sequence, pcm)
            }
        }
}
