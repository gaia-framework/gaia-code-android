package com.gaiaframework.code.android.core.domain

import com.gaiaframework.code.SpeechChoice
import java.io.Closeable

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

interface PcmSpeaker : Closeable {
    /** This output only. Clearing the preference returns control to the system. */
    fun useLoudspeaker(
        enabled: Boolean,
        onReset: () -> Unit,
    ): Boolean = false

    fun flush()

    /** A quiet turn is still an active call. Only pause playback that has already drained. */
    fun pauseIfDrained() = Unit

    suspend fun write(samples: ByteArray)

    /** Finish buffered samples only on an orderly remote close. Local hangup must stay immediate. */
    suspend fun drain() = Unit
}

interface Microphone : Closeable {
    /** One 24 kHz mono PCM16 block per read. */
    fun read(): ByteArray
}
