package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSpeech
import com.gaiaframework.code.SpeechCatalog
import com.gaiaframework.code.SpeechChoice
import com.gaiaframework.code.SpeechClip
import com.gaiaframework.code.SpeechModel
import com.gaiaframework.code.VoiceCheckout
import com.gaiaframework.code.VoiceMessage
import com.gaiaframework.code.android.core.domain.PlaybackStalledException
import com.gaiaframework.code.android.core.domain.SpeechDevice
import com.gaiaframework.code.android.core.domain.SpeechPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Base64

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

/** Voice has a dedicated state flow. Media traffic must never contend with the task mutation queue. */
class SpeechActions internal constructor(
    private val store: SessionStore,
    private val device: SpeechDevice,
) {
    private val value = MutableStateFlow(SpeechState())

    // Cancellation is asynchronous. Wait for the old audio route and focus to be released
    // before opening the next one, including a call immediately after a task switch.
    private val audioFocus = Mutex()
    val state = value.asStateFlow()
    private var ui: SpeechState
        get() = value.value
        set(next) {
            value.value = next
        }

    private var discovery: Job? = null
    private var playback: Job? = null
    private var history: Job? = null
    private var call: Job? = null
    private var stream: VoiceStream? = null
    private var generation = 0L

    fun refresh() {
        val service = store.api ?: return
        if (ui.loading || ui.active) return
        val server = store.ui.server
        ui = ui.copy(loading = true, problem = null)
        discovery =
            store.scope.launch {
                try {
                    val catalog = service.speech.catalog()
                    val account = catalog.account?.takeIf { it.isNotBlank() }
                    val saved = if (account == null) ui.preferences else withContext(Dispatchers.IO) { device.restore(server, account) }
                    currentCoroutineContext().ensureActive()
                    val refreshed =
                        ui.copy(
                            catalog = catalog,
                            preferences =
                                saved.copy(
                                    reading = catalog.tts.resolve(saved.reading),
                                    calling = catalog.calls.resolve(saved.calling),
                                ),
                            loading = false,
                        )
                    val changedReader = ui.reading != null && refreshed.readingChoice != ui.readingChoice
                    ui = refreshed
                    if (changedReader) stopPlayback()
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    ui = ui.copy(loading = false)
                    // Older hosts are fully usable without speech.
                    if ((error as? CodeFailure)?.status == 404) {
                        if (ui.reading != null) stopPlayback()
                        ui = ui.copy(catalog = SpeechCatalog())
                    } else {
                        failure(error, "Couldn’t load speech settings. Refresh to try again.")
                    }
                }
            }
    }

    fun update(next: SpeechPreferences) {
        val catalog = ui.catalog
        if (ui.loading || (ui.active && next.calling != ui.preferences.calling)) return
        val selected = next.copy(reading = catalog?.tts?.resolve(next.reading), calling = catalog?.calls?.resolve(next.calling))
        if (selected.reading != ui.preferences.reading && ui.reading != null) stopPlayback()
        ui = ui.copy(preferences = selected)
        catalog?.account?.takeIf { it.isNotBlank() }?.let { device.save(store.ui.server, it, selected) }
    }

    fun read(index: Int) {
        if (ui.loading) return
        val session = store.ui.selected ?: return
        val turn =
            store.turns.window.value
                .turn(session, index) ?: return
        val voice = ui.readingChoice ?: return
        if (turn.summary.isBlank() || session.active && index == session.turnCount - 1) return
        play(index, null) { api ->
            val first = withContext(Dispatchers.IO) { api.read(session.id, index, voice, 0) }
            playClip(first)
            for (part in 1 until first.parts) {
                val clip = withContext(Dispatchers.IO) { api.read(session.id, index, voice, part) }
                check(clip.parts == first.parts)
                playClip(clip)
            }
        }
    }

    fun replay(message: VoiceMessage) {
        val session = store.ui.selected ?: return
        if (message.speaker != "assistant" || !message.clip || message !in ui.messages) return
        play(null, message.id) { api ->
            playClip(withContext(Dispatchers.IO) { api.replay(session.id, message.id) })
        }
    }

    private suspend fun playClip(clip: SpeechClip) {
        require(clip.mimeType.startsWith("audio/") && clip.audio.length <= 32 * 1024 * 1024)
        val bytes = withContext(Dispatchers.Default) { Base64.getDecoder().decode(clip.audio) }
        device.play(bytes)
    }

    private fun play(
        index: Int?,
        clip: String?,
        action: suspend (CodeSpeech) -> Unit,
    ) {
        val api = store.api?.speech ?: return
        if (ui.active) return
        stopPlayback()
        val owner = generation
        ui = ui.copy(reading = index, replaying = clip, problem = null)
        playback =
            store.scope.launch {
                try {
                    audioFocus.withLock {
                        device.focus(false) { if (owner == generation) stopPlayback() }.use { action(api) }
                    }
                } catch (error: Exception) {
                    if (owner == generation) failure(error, "Couldn’t play this audio. Check your connection and try again.")
                } finally {
                    if (owner == generation) ui = ui.copy(reading = null, replaying = null)
                }
            }
    }

    fun stopPlayback() {
        if (ui.active) return
        generation++
        playback?.cancel()
        ui = ui.copy(reading = null, replaying = null)
    }

    /** Collapsing a transcript should only interrupt its own recording. */
    fun stopHiddenReplay(hidden: (String) -> Boolean) {
        val clip = ui.replaying ?: return
        if (hidden(clip)) stopPlayback()
    }

    fun loadHistory(automatic: Boolean = false) = loadPage(automatic = automatic)

    fun previousCalls() {
        val cursor = ui.before ?: return
        if (ui.replaying != null) stopPlayback()
        loadPage(before = cursor)
    }

    fun nextCalls() {
        val cursor = ui.after ?: return
        if (ui.replaying != null) stopPlayback()
        loadPage(after = cursor)
    }

    private fun loadPage(
        before: String? = null,
        after: String? = null,
        automatic: Boolean = false,
    ) {
        val owner = store.api ?: return
        val api = owner.speech
        if (ui.active || ui.loadingHistory) return
        // Returning from another tool must not replace the older page the reader chose.
        if (automatic && ui.after != null) return
        val draft = store.ui.newTask
        val local =
            store.ui.access
                ?.targets
                ?.firstOrNull { it.id == draft?.targetId && it.local }
        if (draft != null && local == null) return
        val id = store.ui.selected?.id
        if (id == null && local == null) return
        ui = ui.copy(loadingHistory = true)
        history =
            store.scope.launch {
                try {
                    if (local != null) {
                        val checkout = withContext(Dispatchers.IO) { api.inspect(local.id) }
                        ui = ui.copy(checkout = checkout, loadingHistory = false)
                    } else {
                        val page = withContext(Dispatchers.IO) { api.historyPage(requireNotNull(id), before, after) }
                        currentCoroutineContext().ensureActive()
                        if (store.ui.selected?.id != id || owner !== store.api) return@launch
                        val saved = page.messages
                        // A saved clip may arrive after the final live transcript.
                        val firstLive = if (before == null && after == null) ui.messages.indexOfFirst { it.id == ui.firstLiveId } else -1
                        val rows =
                            if (firstLive < 0 || page.before != null) {
                                saved
                            } else {
                                (saved + ui.messages.drop(firstLive)).distinctBy { it.id }
                            }
                        ui =
                            ui.copy(
                                messages = rows,
                                firstLiveId = ui.firstLiveId.takeIf { before == null && after == null },
                                before = page.before,
                                after = page.after,
                                loadingHistory = false,
                            )
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    ui = ui.copy(loadingHistory = false)
                    if (automatic && (error as? CodeFailure)?.status != 401) return@launch
                    val fallback =
                        if (local == null) {
                            "Couldn’t load the saved call transcript."
                        } else {
                            "Reconnect the Local Agent and try again."
                        }
                    failure(error, fallback)
                }
            }
    }

    fun start(expected: SpeechChoice? = ui.callingChoice) {
        val workspace = store.ui
        val draft = workspace.newTask
        val task = if (draft != null) workspace.voiceTask(ui.checkout) ?: return else null
        val id = if (draft == null) workspace.selected?.id ?: return else null
        if (workspace.dirty || workspace.shell != null) return
        val api = store.api?.speech ?: return
        val choice = ui.callingChoice ?: return
        if (choice != expected) return
        if (ui.active || ui.loading || ui.loadingHistory) return
        stopPlayback()
        val owner = generation
        ui =
            ui.copy(
                status = CallStatus.CONNECTING,
                muted = false,
                loudspeaker = false,
                problem = null,
                firstLiveId = null,
                created = null,
                messages = if (ui.after == null) ui.messages else emptyList(),
                before = null,
                after = null,
            )
        val session =
            VoiceStream(
                api,
                device,
                onReady = { ready ->
                    ui = ui.copy(status = if (ready) CallStatus.LIVE else CallStatus.CONNECTING)
                },
                onTask = { created ->
                    check((id ?: ui.created ?: created) == created)
                    if (id == null && ui.created == null) ui = ui.copy(created = created)
                },
                onTranscript = { next ->
                    val index = ui.messages.indexOfFirst { it.id == next.id }
                    val messages = if (index < 0) ui.messages + next else ui.messages.toMutableList().also { it[index] = next }
                    val window = messages.takeLast(160)
                    val first = ui.firstLiveId ?: next.id
                    ui =
                        ui.copy(
                            messages = window,
                            firstLiveId = if (window.any { it.id == first }) first else window.first().id,
                        )
                },
            )
        stream = session
        call =
            store.scope.launch {
                try {
                    audioFocus.withLock {
                        device.focus(true) { if (owner == generation) hangUp() }.use { session.run(id, choice, task) }
                    }
                } catch (error: Exception) {
                    if (owner == generation) failure(error, "The call disconnected. Check your connection and start another call.")
                } finally {
                    if (owner == generation) {
                        stream = null
                        ui = ui.copy(status = CallStatus.IDLE, muted = false, loudspeaker = false)
                        if (store.ui.newTask == null) loadHistory()
                    }
                }
            }
    }

    fun mute() {
        val stream = stream ?: return
        stream.mute(!ui.muted)
        ui = ui.copy(muted = !ui.muted)
    }

    fun useLoudspeaker(enabled: Boolean) {
        val current = stream ?: return
        if (ui.status != CallStatus.LIVE || enabled == ui.loudspeaker) return

        val changed =
            runCatching {
                current.useLoudspeaker(enabled) {
                    if (stream === current) ui = ui.copy(loudspeaker = false)
                }
            }.getOrDefault(false)

        ui =
            if (changed) {
                ui.copy(loudspeaker = enabled)
            } else {
                ui.copy(problem = "Couldn’t switch the call audio output.")
            }
    }

    fun hangUp() {
        if (ui.active) {
            ui = ui.copy(status = CallStatus.ENDING)
            call?.cancel()
        }
    }

    fun microphoneDenied() {
        hangUp()
        ui = ui.copy(problem = "To talk, allow microphone access in Android settings. You can still review saved calls.")
    }

    fun dismissProblem() {
        ui = ui.copy(problem = null)
    }

    fun leave() {
        generation++
        stopPlayback()
        history?.cancel()
        call?.cancel()
        stream = null
        ui =
            ui.copy(
                status = CallStatus.IDLE,
                messages = emptyList(),
                before = null,
                after = null,
                firstLiveId = null,
                muted = false,
                loudspeaker = false,
                loadingHistory = false,
                problem = null,
                created = null,
                checkout = null,
            )
    }

    internal fun clear() {
        discovery?.cancel()
        leave()
        ui = SpeechState()
    }

    private fun failure(
        error: Exception,
        fallback: String,
    ) {
        if (error is CancellationException && error !is TimeoutCancellationException) throw error
        val status = (error as? CodeFailure)?.status
        if (status == 401) {
            store.handle(error)
            return
        }
        val message =
            when {
                error is SecurityException -> "Microphone unavailable. Check Android permissions."
                error is PlaybackStalledException -> "Call ended because audio output stopped responding. Check your speaker and try again."
                error is VoiceInputChangedException -> "Call ended during a microphone change to protect your privacy. Start a new call."
                error is VoiceProviderException -> error.advice ?: fallback
                status == 403 -> "Your account doesn’t have access to this speech feature."
                status == 404 -> "Audio is unavailable for this task."
                status == 429 -> "Speech is busy. Try again in a moment."
                status == 409 -> "The call or task changed. Close and reopen it."
                else -> fallback
            }
        ui = ui.copy(problem = message)
    }
}
