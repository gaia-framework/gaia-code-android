package com.gaiaframework.code.android.core.data.speech

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import com.gaiaframework.code.android.core.domain.PcmSpeaker
import com.gaiaframework.code.android.core.domain.PlaybackStalledException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

private const val FRAME_BYTES = 2
private const val FRAMES_PER_MS = RATE / 1000
private const val BUFFER_MS = 280
private const val GUARD_MS = 96
private const val STALL_MS = 2_000L

internal fun openSpeaker(audio: AudioManager): PcmSpeaker {
    val channel = AudioFormat.CHANNEL_OUT_MONO
    val minimum = AudioTrack.getMinBufferSize(RATE, channel, PCM)
    val player =
        AudioTrack
            .Builder()
            .setAudioAttributes(attributes(true))
            .setAudioFormat(mono(channel))
            .setBufferSizeInBytes(maxOf(BUFFER_MS * FRAMES_PER_MS * FRAME_BYTES, minimum))
            .build()

    return CallPlayback(player, CallSpeakerRoute(audio, player))
}

// Android exposes a wrapping 32-bit head. The bounded distance between the head and
// the payload end fits in a signed Int, even when the counter wraps during a call.
internal fun remainingFrames(
    payloadEnd: Long,
    head: Int,
): Int = (payloadEnd - head).toInt().coerceAtLeast(0)

internal fun continuationDelay(
    priming: Boolean,
    pending: Int,
): Long =
    if (priming) {
        // A muted call polls every 200 ms. Leave room for delivery jitter before treating
        // a short first packet as a complete utterance.
        240L
    } else {
        // Reserve scheduling headroom to finish the utterance before the hardware runs dry.
        (pending / FRAMES_PER_MS - 48L).coerceAtLeast(0L)
    }

// A local timeout must fail the call. Cancelling only its playback child can leave the
// microphone running and the producer suspended forever on a full output channel.
internal suspend fun <T : Any> awaitPlaybackProgress(block: suspend () -> T): T {
    val result = withTimeoutOrNull(STALL_MS) { block() }
    currentCoroutineContext().ensureActive()
    return result ?: throw PlaybackStalledException()
}

internal suspend fun writeWhenReady(write: () -> Int): Int {
    val initial = write()
    if (initial != 0) return initial

    // Bound a stretch without progress, never the duration of a clip or call.
    return awaitPlaybackProgress {
        var written: Int
        do {
            delay(8)
            written = write()
        } while (written == 0)
        written
    }
}

private class CallPlayback(
    private val track: AudioTrack,
    private val route: CallSpeakerRoute,
) : PcmSpeaker {
    private val capacity = track.bufferSizeInFrames
    private val silence = ByteArray(capacity * FRAME_BYTES)
    private var payloadEnd = 0L
    private var paused = false

    private val playing get() = track.playState == AudioTrack.PLAYSTATE_PLAYING
    private val pending get() = remainingFrames(payloadEnd, track.playbackHeadPosition)
    override val idleDelayMillis get() = continuationDelay(!playing, pending)

    override fun useLoudspeaker(
        enabled: Boolean,
        onReset: () -> Unit,
    ) = route.select(enabled, onReset)

    override fun flush() {
        if (playing) track.pause()
        track.flush()
        payloadEnd = 0
        paused = false
    }

    override suspend fun write(samples: ByteArray) {
        require(samples.size % FRAME_BYTES == 0)
        if (samples.isEmpty()) return

        // A prior burst ended in silence. Do not play its unused guard before the next reply.
        if (paused) flush()
        enqueue(samples, samples.size)
        payloadEnd += samples.size / FRAME_BYTES
    }

    private suspend fun enqueue(
        samples: ByteArray,
        length: Int,
    ) {
        var cursor = 0

        while (cursor < length) {
            currentCoroutineContext().ensureActive()
            val n =
                writeWhenReady {
                    val written = track.write(samples, cursor, length - cursor, AudioTrack.WRITE_NON_BLOCKING)
                    if (written == 0 && !playing) track.play()
                    written
                }
            check(n > 0 && n % FRAME_BYTES == 0)
            cursor += n

            if (!playing && payloadEnd + cursor / FRAME_BYTES >= capacity) track.play()
        }
    }

    override suspend fun drain() {
        if (paused || payloadEnd == 0L) return

        // Keep a bounded zero tail behind the actual payload. Pause only after Android has
        // played every speech frame. Neither the guard nor the wait runs during a quiet call.
        awaitPlaybackProgress {
            val prime = (capacity - payloadEnd).coerceAtLeast(0L).toInt()
            val guard = maxOf(GUARD_MS * FRAMES_PER_MS, prime).coerceAtMost(capacity)
            enqueue(silence, guard * FRAME_BYTES)
            if (!playing) track.play()

            while (true) {
                val frames = pending
                if (frames == 0) break
                delay((frames / FRAMES_PER_MS).coerceIn(3, 24).toLong())
            }

            track.pause()
            paused = true
        }
    }

    override fun close() {
        try {
            route.close()
            if (!paused) flush()
        } finally {
            track.release()
        }
    }
}
