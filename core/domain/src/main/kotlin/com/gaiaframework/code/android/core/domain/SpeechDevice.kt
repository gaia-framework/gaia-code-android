package com.gaiaframework.code.android.core.domain

import com.gaiaframework.code.SpeechChoice
import java.io.Closeable
import java.io.IOException

enum class Appearance { SYSTEM, LIGHT, DARK }

data class SpeechPreferences(
    val appearance: Appearance = Appearance.SYSTEM,
    val reading: SpeechChoice? = null,
    val calling: SpeechChoice? = null,
)

interface SpeechDevice {
    fun restore(
        server: String,
        account: String,
    ): SpeechPreferences

    fun save(
        server: String,
        account: String,
        preferences: SpeechPreferences,
    )

    fun focus(
        call: Boolean,
        lost: () -> Unit,
    ): Closeable

    suspend fun play(bytes: ByteArray)

    fun speaker(): PcmSpeaker

    fun microphone(): Microphone
}

class PlaybackStalledException : IOException("Audio output stopped responding")

interface PcmSpeaker : Closeable {
    /** This output only. Clearing the preference returns control to the system. */
    fun useLoudspeaker(
        enabled: Boolean,
        onReset: () -> Unit,
    ): Boolean = false

    fun flush()

    /** Time to wait for a continuation before protecting the end of this packet burst. */
    val idleDelayMillis: Long get() = 500

    suspend fun write(samples: ByteArray)

    /** Finish the current burst and pause. Interruption and local hangup bypass this wait. */
    suspend fun drain() = Unit
}

interface Microphone : Closeable {
    /** One 24 kHz mono PCM16 block per read. */
    fun read(): ByteArray
}
