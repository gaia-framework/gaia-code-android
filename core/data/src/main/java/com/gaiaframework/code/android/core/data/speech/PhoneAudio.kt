package com.gaiaframework.code.android.core.data.speech

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import com.gaiaframework.code.android.core.domain.Microphone

internal const val RATE = 24_000
internal const val PCM = AudioFormat.ENCODING_PCM_16BIT
private const val BLOCK = RATE * 2 * 120 / 1000

internal fun mono(mask: Int) =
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
