package com.gaiaframework.code.android.core.data.speech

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

        val connected = ConnectedOutputs(outputs.map { it.id })
        val callback =
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
                    if (listener !== this) return
                    val sinks = added.filter { it.isSink && isExternalAudio(it.type) }
                    if (!connected.added(sinks.map { it.id })) return
                    if (runCatching { select(false, onReset) }.getOrDefault(false)) onReset()
                }

                override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
                    if (listener === this) connected.removed(removed.map { it.id })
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

/** Android reports the initial outputs on registration and may reuse an ID on reconnection. */
internal class ConnectedOutputs(
    initial: List<Int>,
) {
    private val devices = initial.toMutableSet()

    fun added(ids: List<Int>) = devices.addAll(ids)

    fun removed(ids: List<Int>) {
        ids.forEach(devices::remove)
    }
}

internal fun isExternalAudio(type: Int): Boolean =
    when (type) {
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_ACCESSORY,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_HEARING_AID,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        -> true
        else -> false
    }
