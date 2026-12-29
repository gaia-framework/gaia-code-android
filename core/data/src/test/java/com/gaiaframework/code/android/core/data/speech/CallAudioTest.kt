package com.gaiaframework.code.android.core.data.speech

import android.media.AudioDeviceInfo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CallAudioTest {
    @Test
    fun registrationAndDeviceReconnectionAreDifferentEvents() {
        val connected = ConnectedOutputs(listOf(1, 8, 11))

        assertFalse(connected.added(listOf(8, 11)))
        assertFalse(connected.added(emptyList()))

        connected.removed(listOf(8))
        assertTrue(connected.added(listOf(8)))
        assertFalse(connected.added(listOf(8)))
        assertTrue(connected.added(listOf(11, 12)))
    }

    @Test
    fun headphonesAndBluetoothYieldToAndroidWithoutRespondingToInternalSinks() {
        assertTrue(isExternalAudio(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertTrue(isExternalAudio(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertTrue(isExternalAudio(AudioDeviceInfo.TYPE_BLE_HEADSET))
        assertTrue(isExternalAudio(AudioDeviceInfo.TYPE_WIRED_HEADSET))
        assertTrue(isExternalAudio(AudioDeviceInfo.TYPE_USB_HEADSET))
        assertFalse(isExternalAudio(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE))
        assertFalse(isExternalAudio(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertFalse(isExternalAudio(AudioDeviceInfo.TYPE_TELEPHONY))
    }

    @Test
    fun fragmentedReadsPreserveOrderAndNeverSendPartialBlocks() {
        val source = ByteArray(5760) { it.toByte() }
        val captured =
            microphoneBlock { bytes, offset, remaining ->
                val size = minOf(512, remaining)
                source.copyInto(bytes, offset, offset, offset + size)
                size
            }

        assertArrayEquals(source, captured)
        for (invalid in listOf(-6, 0, 17, 6000)) {
            assertThrows(IllegalStateException::class.java) {
                microphoneBlock { _, offset, _ -> if (offset == 0) 640 else invalid }
            }
        }
    }
}
