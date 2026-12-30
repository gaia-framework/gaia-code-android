package com.gaiaframework.code.android.feature.session.speech

import com.gaiaframework.code.SpeechCatalog
import com.gaiaframework.code.SpeechChoice
import com.gaiaframework.code.SpeechModel
import com.gaiaframework.code.VoiceCheckout
import com.gaiaframework.code.VoiceMessage
import com.gaiaframework.code.android.core.domain.SpeechPreferences

enum class CallStatus { IDLE, CONNECTING, LIVE, ENDING }

data class SpeechState(
    val catalog: SpeechCatalog? = null,
    val preferences: SpeechPreferences = SpeechPreferences(),
    val loading: Boolean = false,
    val loadingHistory: Boolean = false,
    val before: String? = null,
    val after: String? = null,
    val reading: Int? = null,
    val replaying: String? = null,
    val status: CallStatus = CallStatus.IDLE,
    val muted: Boolean = false,
    val loudspeaker: Boolean = false,
    val messages: List<VoiceMessage> = emptyList(),
    val firstLiveId: String? = null,
    val checkout: VoiceCheckout? = null,
    val created: String? = null,
    val problem: String? = null,
    val historyEnabled: Boolean = true,
) {
    val active get() = status != CallStatus.IDLE
    val readingChoice get() = preferences.reading?.takeIf { it.availableIn(catalog?.tts) }
    val callingChoice get() = preferences.calling?.takeIf { it.availableIn(catalog?.calls) }

    private fun SpeechChoice.availableIn(models: List<SpeechModel>?): Boolean =
        models?.any { item -> matches(item) && item.voices.any { it.id == voice } } == true
}

/** An unavailable provider stays selected but inactive until the user chooses another one. */
internal fun List<SpeechModel>.resolve(choice: SpeechChoice?): SpeechChoice? {
    // Never switch a saved preference to a different provider, model or voice during refresh.
    return choice ?: firstOrNull()?.select()
}
