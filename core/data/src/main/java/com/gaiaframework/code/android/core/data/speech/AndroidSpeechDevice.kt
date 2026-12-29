package com.gaiaframework.code.android.core.data.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import com.gaiaframework.code.SpeechChoice
import com.gaiaframework.code.android.core.domain.Appearance
import com.gaiaframework.code.android.core.domain.SpeechDevice
import com.gaiaframework.code.android.core.domain.SpeechPreferences
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import java.io.Closeable
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class AndroidSpeechDevice(
    context: Context,
) : SpeechDevice {
    private val app = context.applicationContext
    private val preferences = app.getSharedPreferences("speech", Context.MODE_PRIVATE)
    private val audio = requireNotNull(app.getSystemService(AudioManager::class.java))

    // Keep the pairing, account name, prompt, transcript and audio out of the preference store.
    private fun prefix(
        server: String,
        account: String,
    ): String {
        val key = "$server\u0000$account".toByteArray()
        return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(key))
    }

    override fun restore(
        server: String,
        account: String,
    ): SpeechPreferences {
        val key = prefix(server, account)

        fun choice(field: String) =
            preferences.getString(key + field, null)?.let { raw ->
                runCatching { Json.decodeFromString<SpeechChoice>(raw) }.getOrNull()
            }
        val theme = preferences.getString(key + "appearance", null)
        return SpeechPreferences(Appearance.entries.find { it.name == theme } ?: Appearance.SYSTEM, choice("read"), choice("call"))
    }

    override fun save(
        server: String,
        account: String,
        preferences: SpeechPreferences,
    ) {
        val key = prefix(server, account)
        this.preferences
            .edit()
            .putString(key + "appearance", preferences.appearance.name)
            .putString(key + "read", preferences.reading?.let { Json.encodeToString(it) })
            .putString(key + "call", preferences.calling?.let { Json.encodeToString(it) })
            .apply()
    }

    override fun focus(
        call: Boolean,
        lost: () -> Unit,
    ): Closeable {
        val request =
            AudioFocusRequest
                .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes(call))
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener { if (it < 0) lost() }
                .build()

        check(audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        return Closeable { audio.abandonAudioFocusRequest(request) }
    }

    /** Short encoded TTS parts and saved WAV clips share a cancellable, memory-only player. */
    override suspend fun play(bytes: ByteArray) {
        require(bytes.isNotEmpty())
        val player = MediaPlayer()

        try {
            player.setAudioAttributes(attributes(false))
            player.setDataSource(MemoryClip(bytes))

            suspendCancellableCoroutine { done ->
                player.setOnCompletionListener { if (done.isActive) done.resume(Unit) }
                player.setOnErrorListener { _, _, _ ->
                    if (done.isActive) done.resumeWithException(IOException("Playback failed"))
                    true
                }
                player.setOnPreparedListener {
                    if (done.isActive) {
                        try {
                            it.start()
                        } catch (error: IllegalStateException) {
                            done.resumeWithException(error)
                        }
                    }
                }
                player.prepareAsync()
            }
        } finally {
            player.release()
        }
    }

    override fun microphone() = openMicrophone(app)

    override fun speaker() = openSpeaker(audio)
}

internal fun attributes(call: Boolean): AudioAttributes =
    AudioAttributes
        .Builder()
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .setUsage(if (call) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA)
        .build()

private class MemoryClip(
    private val bytes: ByteArray,
) : MediaDataSource() {
    override fun getSize() = bytes.size.toLong()

    override fun close() = Unit

    override fun readAt(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        size: Int,
    ): Int {
        if (position < 0 || position >= bytes.size) return -1
        val start = position.toInt()
        val length = minOf(size, bytes.size - start)
        bytes.copyInto(buffer, offset, start, start + length)
        return length
    }
}
