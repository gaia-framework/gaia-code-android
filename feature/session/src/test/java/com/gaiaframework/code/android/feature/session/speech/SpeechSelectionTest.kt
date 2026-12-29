package com.gaiaframework.code.android.feature.session.speech

import com.gaiaframework.code.SpeechCatalog
import com.gaiaframework.code.SpeechChoice
import com.gaiaframework.code.SpeechModel
import com.gaiaframework.code.SpeechVoice
import com.gaiaframework.code.android.core.domain.SpeechPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeechSelectionTest {
    private val reader = SpeechModel("openai", "reader", "Reader", listOf(SpeechVoice("ash", "Ash")))
    private val caller = SpeechModel("google", "live", "Live", listOf(SpeechVoice("sky", "Sky")))
    private val catalog = SpeechCatalog("QA", tts = listOf(reader), calls = listOf(caller))

    @Test fun removedVoiceDoesNotSwitchAutomaticallyEvenIfTheModelIsStillAvailable() {
        val missing = SpeechChoice(reader.provider, reader.model, "echo")
        val saved = SpeechPreferences(reading = missing, calling = caller.select())
        val state = SpeechState(catalog, saved)

        assertEquals(missing, catalog.tts.resolve(missing))
        assertNull(state.readingChoice)
        assertEquals(caller.select(), state.callingChoice)
        assertEquals(reader.select(), catalog.tts.resolve(null))
    }

    @Test fun removedCallingModelStaysInactiveWithoutBreakingReading() {
        val missing = SpeechChoice(caller.provider, "old-live", "sky")
        val saved = SpeechPreferences(reading = reader.select(), calling = missing)
        val state = SpeechState(catalog, saved)

        assertEquals(missing, catalog.calls.resolve(missing))
        assertNull(state.callingChoice)
        assertEquals(reader.select(), state.readingChoice)
    }
}
