package com.gaiaframework.code.android.core.data

import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import java.io.Closeable

/** Only the current call track can prefer the loudspeaker. Never change system volume, mode or route. */
internal class CallSpeakerRoute(
    private val audio: AudioManager,
    private val player: AudioTrack,
) : Closeable {
    private var listener: AudioDeviceCallback? = null

    fun select(
        enabled: Boolean,
        onReset: () -> Unit,
    ): Boolean {
        if (!enabled) {
            if (!player.setPreferredDevice(null)) return false
            close()
            return true
        }
        if (listener != null) return true
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val speaker = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } ?: return false
        val existing = outputs.mapTo(mutableSetOf()) { it.id }
        val callback =
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                    // Registration also reports the initial devices. Defer to Android for a newly connected headset.
                    if (listener !== this || added.none { it.isSink && it.id !in existing }) return
                    if (runCatching { select(false, onReset) }.getOrDefault(false)) onReset()
                }
            }
        audio.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        listener = callback
        var preferred = false
        try {
            preferred = player.setPreferredDevice(speaker)
            return preferred
        } finally {
            if (!preferred) close()
        }
    }

    override fun close() {
        val callback = listener ?: return
        listener = null
        audio.unregisterAudioDeviceCallback(callback)
    }
}
