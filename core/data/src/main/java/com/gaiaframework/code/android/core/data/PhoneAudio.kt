package com.gaiaframework.code.android.core.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import com.gaiaframework.code.android.core.domain.Microphone
import com.gaiaframework.code.android.core.domain.PcmSpeaker
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

private const val RATE = 24_000
private const val PCM = AudioFormat.ENCODING_PCM_16BIT
private const val BLOCK = RATE * 2 * 120 / 1000

private fun mono(mask: Int) =
    AudioFormat
        .Builder()
        .setSampleRate(RATE)
        .setChannelMask(mask)
        .setEncoding(PCM)
        .build()

internal fun openMicrophone(context: Context): Microphone {
    if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) throw SecurityException()

    val channel = AudioFormat.CHANNEL_IN_MONO
    val record =
        AudioRecord
            .Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setAudioFormat(mono(channel))
            .setBufferSizeInBytes(maxOf(BLOCK * 3, AudioRecord.getMinBufferSize(RATE, channel, PCM)))
            .build()
    val echo = runCatching { AcousticEchoCanceler.create(record.audioSessionId) }.getOrNull()

    try {
        runCatching { echo?.enabled = true }
        record.startRecording()
        check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING)
    } catch (error: Exception) {
        echo?.release()
        record.release()
        throw error
    }
    return object : Microphone {
        override fun read(): ByteArray =
            microphoneBlock { bytes, offset, length ->
                record.read(bytes, offset, length, AudioRecord.READ_BLOCKING)
            }

        override fun close() {
            runCatching { record.stop() }
            echo?.release()
            record.release()
        }
    }
}

/** A route change can split a read. Only a full, aligned block may go to the provider. */
internal inline fun microphoneBlock(read: (ByteArray, Int, Int) -> Int): ByteArray {
    val bytes = ByteArray(BLOCK)
    var offset = 0

    while (offset < bytes.size) {
        val remaining = bytes.size - offset
        val length = read(bytes, offset, remaining)
        check(length in 1..remaining && length % 2 == 0)
        offset += length
    }

    return bytes
}

internal fun openSpeaker(audio: AudioManager): PcmSpeaker {
    val channel = AudioFormat.CHANNEL_OUT_MONO
    val player =
        AudioTrack
            .Builder()
            .setAudioAttributes(attributes(true))
            .setAudioFormat(mono(channel))
            .setBufferSizeInBytes(maxOf(BLOCK, AudioTrack.getMinBufferSize(RATE, channel, PCM)))
            .build()

    return object : PcmSpeaker {
        private var queuedFrames = 0L
        private val route = CallSpeakerRoute(audio, player)

        override fun useLoudspeaker(
            enabled: Boolean,
            onReset: () -> Unit,
        ) = route.select(enabled, onReset)

        override fun flush() {
            player.pause()
            player.flush()
            queuedFrames = 0
        }

        override fun pauseIfDrained() {
            if (pendingFrames() == 0L && player.playState == AudioTrack.PLAYSTATE_PLAYING) {
                player.pause()
            }
        }

        override suspend fun write(samples: ByteArray) {
            require(samples.size % 2 == 0)
            var cursor = 0

            while (cursor < samples.size) {
                currentCoroutineContext().ensureActive()
                val n = player.write(samples, cursor, samples.size - cursor, AudioTrack.WRITE_NON_BLOCKING)
                check(n >= 0)
                cursor += n
                queuedFrames += n / 2

                // Prime the first packet before starting or resuming the track.
                if (player.playState != AudioTrack.PLAYSTATE_PLAYING) player.play()
                if (n == 0) delay(10)
            }
        }

        private fun pendingFrames() = (queuedFrames - player.playbackHeadPosition.toLong()) and 0xffff_ffffL

        override suspend fun drain() {
            // The 32-bit playback head wraps during long calls. Only the buffered tail can still be pending.
            val remaining = pendingFrames()
            if (remaining in 1..player.bufferSizeInFrames.toLong()) {
                delay((remaining * 1000 + RATE - 1) / RATE)
            }
        }

        override fun close() {
            try {
                route.close()
            } finally {
                player.release()
            }
        }
    }
}
