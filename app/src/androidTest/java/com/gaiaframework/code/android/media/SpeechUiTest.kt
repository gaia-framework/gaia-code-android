package com.gaiaframework.code.android.media

import android.graphics.Bitmap
import android.os.Debug
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.SpeechChoice
import com.gaiaframework.code.android.BuildConfig
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.data.speech.AndroidSpeechDevice
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.core.domain.Appearance
import com.gaiaframework.code.android.core.domain.Microphone
import com.gaiaframework.code.android.core.domain.PcmSpeaker
import com.gaiaframework.code.android.core.domain.PlaybackStalledException
import com.gaiaframework.code.android.core.domain.SpeechDevice
import com.gaiaframework.code.android.core.domain.SpeechPreferences
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.speech.CallStatus
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger

/** This hardware test has no route to the real microphone. The speaker receives digital silence. */
class SpeechUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val platform = AndroidSpeechDevice(target)
    private val media = SilentAudio(platform)
    private val model = WorkbenchViewModel(HttpConnections, media)
    private val actions = requireNotNull(model.speech)
    private val fixture = VoiceServer()
    private val confirmationHint = hasText("“confirm instruction” or “cancel instruction”", substring = true)

    private fun open() {
        check(target.packageName == "com.gaiaframework.code.android.qa.pass24" && BuildConfig.DEBUG)
        platform.save(SERVER, "Test account", SpeechPreferences())
        runBlocking { model.pairing.signIn(HttpWorkspace(fixture::exchange), SERVER, "task") }
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            val ui = model.state.collectAsState().value
            val speech = actions.state.collectAsState().value
            AppTheme(speech.preferences.appearance == Appearance.DARK) { Workbench(ui, model) {} }
        }
        compose.waitUntil(5000) { actions.state.value.catalog != null }
    }

    private fun capture(
        name: String,
        dialog: Boolean = false,
    ) {
        if (InstrumentationRegistry.getArguments().getString("conversationShots") != "true") return
        compose.waitForIdle()
        SystemClock.sleep(300)
        val node = if (dialog) compose.onNode(isDialog()) else compose.onRoot()
        val image = node.captureToImage().asAndroidBitmap()
        File(target.cacheDir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun olderAndNewerCallsStayOnTheSelectedTask() {
        fixture.paged = true
        open()
        compose.waitUntil(5000) { actions.state.value.before == "new" }
        compose.onNodeWithText("Earlier messages").assertDoesNotExist()
        compose.onNodeWithText("Recent update").assertDoesNotExist()
        compose.onNodeWithText("Call history").performScrollTo().performClick()
        compose.onNodeWithText("Recent update").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Earlier messages").performScrollTo().performClick()
        compose.waitUntil(5000) { actions.state.value.after == "old" }
        check(
            actions.state.value.messages
                .single()
                .text == "Previous update",
        )
        compose.onNodeWithText("Later messages").performScrollTo().performClick()
        compose.waitUntil(5000) { actions.state.value.before == "new" }
        check(
            actions.state.value.messages
                .single()
                .text == "Recent update",
        )
        check(actions.state.value.after == null)
        capture("saved-pages")
    }

    @Test
    fun callHistoryKeepsSeparateTranscriptsBehindOneDisclosure() {
        fixture.multipleCalls = true
        open()
        compose.waitUntil(5000) { actions.state.value.messages.size == 4 }
        compose.onNodeWithText("Review the change").assertDoesNotExist()
        compose.onNodeWithText("Call history").performScrollTo().performClick()
        compose.onNodeWithText("Review the change").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Check the tests").performScrollTo().assertIsDisplayed()
        check(compose.onAllNodes(hasContentDescription("Voice call")).fetchSemanticsNodes().size == 2)
        compose.onNodeWithText("Your reply").assertDoesNotExist()
        capture("two-calls")
        compose.onNodeWithText("Check the tests").performClick()
        val transcript = compose.onNodeWithTag("conversation-turns")
        transcript.performScrollToNode(hasText("Both checks passed."))
        compose.onNodeWithText("Both checks passed.").assertIsDisplayed()
        compose.onNodeWithText("Check the tests").assertIsDisplayed()
        compose.onNodeWithText("Updated the helper.").assertDoesNotExist()
        capture("selected-call")
        transcript.performScrollToNode(hasText("Call history"))
        compose.onNodeWithText("Call history").performScrollTo().performClick()
        compose.onNodeWithText("Both checks passed.").assertDoesNotExist()
    }

    @Test
    fun readStopThemeAndAccountScopedVoices() {
        open()
        compose.onNodeWithContentDescription("Copy answer").assertIsDisplayed()
        compose.onNodeWithContentDescription("Read aloud").assertIsDisplayed()
        capture("answer")
        compose.onNodeWithContentDescription("Run options").performClick()
        compose.onNodeWithText("Inspect run details").performClick()
        compose.onNodeWithText("Run ID").assertIsDisplayed()
        capture("run-details", true)
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Dark").performClick()
        compose.onNodeWithText("Reading provider").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Alloy").performScrollTo().performClick()
        compose.onNodeWithText("Coral").performClick()
        capture("preferences", true)
        compose.onNodeWithText("Disconnect").performScrollTo()
        compose.onNodeWithText("Call provider").assertIsDisplayed()
        compose.onNodeWithText("Call voice").assertIsDisplayed()
        compose.onNodeWithText("Code task,", substring = true).assertIsDisplayed()
        compose.onNode(confirmationHint).assertIsDisplayed()
        capture("speech-settings", true)
        compose.onNodeWithContentDescription("Close").performClick()
        val saved = platform.restore(SERVER, "Test account")
        check(saved.appearance == Appearance.DARK && saved.reading?.voice == "coral")
        check(platform.restore(SERVER, "Someone else").reading == null)
        check(platform.restore("https://other.example", "Test account").calling == null)
        capture("answer-dark")
        fixture.delayRead = true
        compose.onNodeWithContentDescription("Read aloud").performClick()
        compose.onNodeWithContentDescription("Stop reading").assertIsDisplayed()
        capture("reading")
        compose.onNodeWithContentDescription("Stop reading").performClick()
        compose.waitUntil(5000) { actions.state.value.reading == null }
        fixture.delayRead = false
        compose.onNodeWithContentDescription("Read aloud").performClick()
        compose.waitUntil(8000) { actions.state.value.reading == null }
        check(media.finished.get() == 2) { "Parts ${fixture.parts}, played ${media.finished.get()}, error ${actions.state.value.problem}" }
        check(fixture.parts == listOf(0, 1) && fixture.voice == "coral")
        compose.runOnIdle { actions.update(saved.copy(appearance = Appearance.SYSTEM, reading = null)) }
    }

    @Test
    fun providersFilterModelsAndVoicesIndependentlyAndCannotSendOnChange() {
        fixture.options = true
        open()
        val originalCall = actions.state.value.callingChoice
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Reading provider").performScrollTo().performClick()
        compose.onNodeWithText("Google").performClick()
        compose.onNodeWithText("Speech Pro").assertExists()
        compose.onNodeWithText("Reading model").performScrollTo().performClick()
        compose.onNodeWithText("Standard").assertDoesNotExist()
        compose.onNodeWithText("Speech Mini").performClick()
        compose.onNodeWithText("Reading voice").performScrollTo().performClick()
        compose.onNodeWithText("Alloy").assertDoesNotExist()
        compose.onNodeWithText("River").performClick()
        compose.onNodeWithText("Read aloud sends", substring = true).performScrollTo()
        capture("reading-provider", true)
        check(actions.state.value.callingChoice == originalCall)
        compose.onNodeWithText("Call provider").performScrollTo().performClick()
        compose.onNodeWithText("Azure").performClick()
        compose.onNodeWithText("Call model").performScrollTo().performClick()
        compose.onNodeWithText("Live").assertDoesNotExist()
        compose.onNodeWithText("Live Mini").performClick()
        compose.onNodeWithText("Call voice").performScrollTo().performClick()
        compose.onNodeWithText("Marin").assertDoesNotExist()
        compose.onNodeWithText("Echo").performClick()
        compose.onNodeWithText("Disconnect").performScrollTo()
        capture("calling-provider", true)
        val saved = platform.restore(SERVER, "Test account")
        check(saved.calling == SpeechChoice("azure", "azure/live-mini", "echo"))
        check(saved.reading == SpeechChoice("google", "google:mini", "river"))
        compose.runOnIdle { actions.start(originalCall) }
        check(!actions.state.value.active)
        fixture.options = false
        compose.onNodeWithText("Refresh speech options").performClick()
        compose.waitUntil(5000) {
            val catalog = actions.state.value.catalog
            catalog?.calls?.size == 1
        }
        check(actions.state.value.callingChoice == null && actions.state.value.readingChoice == null)
        check(platform.restore(SERVER, "Test account") == saved)
        compose.runOnIdle {
            actions.start()
            actions.read(0)
        }
        check(fixture.starts == 0 && fixture.parts.isEmpty())
        compose.onNodeWithText("Reading provider").performScrollTo().performClick()
        compose.onNodeWithText("OpenAI").performClick()
        val restored = actions.state.value
        check(restored.readingChoice?.provider == "openai" && restored.callingChoice == null)
    }

    @Test
    fun newVoiceTaskPinsTheLocalBaseAndOpensWithTheUnsentDraft() {
        open()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("New task").performClick()
        compose.onNodeWithText("Instructions").performScrollTo().performTextReplacement("Keep my local draft")
        compose.onNodeWithContentDescription("Voice calls").performScrollTo().performClick()
        compose.waitUntil(5000) { actions.state.value.checkout != null }
        compose.onNodeWithText("New worktree at", substring = true).assertIsDisplayed()
        capture("new-call", true)
        compose.runOnIdle { actions.start() }
        compose.waitUntil(5000) { actions.state.value.created == "created" }
        compose.waitUntil(5000) {
            model.state.value.selected
                ?.id == "created"
        }
        compose.onNode(isDialog()).assertDoesNotExist()
        check(actions.state.value.active && fixture.stops == 0)
        check(model.state.value.taskDraft == "Keep my local draft")
        compose.waitUntil(5000) { actions.state.value.messages.size == 3 }
        capture("voice-created")
        compose.onNodeWithContentDescription("End call").performClick()
        compose.waitUntil(5000) { !actions.state.value.active }
        check(model.state.value.taskDraft == "Keep my local draft")
        check(fixture.stops == 1)
        compose.waitUntil(5000) { !model.state.value.busy }
        compose.runOnIdle { model.navigation.selectId(null) }
        compose.runOnIdle { model.navigation.selectId("created") }
        compose.waitUntil(5000) { model.state.value.taskDraft == "Keep my local draft" }
    }

    @Test
    fun callControlsStayAvailableInSettingsAndReview() {
        fixture.reviewAvailable = true
        open()
        compose.waitUntil(5000) { !actions.state.value.loadingHistory }
        compose.runOnIdle { actions.start() }
        compose.waitUntil(5000) { actions.state.value.status == CallStatus.LIVE }
        compose.onNodeWithText("Changes").performClick()
        compose.onNodeWithContentDescription("Use speaker").assertIsDisplayed().performClick()
        compose.onNodeWithText("Speaker").assertIsDisplayed()
        compose.onNodeWithContentDescription("Use system audio").performClick()
        compose.onNodeWithContentDescription("Use speaker").assertIsDisplayed()
        // The fixture intentionally drops its first packet. Mute during that retry is
        // covered separately and deliberately closes the call without replaying speech.
        compose.waitUntil(5000) { fixture.frames.get() > 0 }
        compose.onNodeWithContentDescription("Mute").assertIsDisplayed().performClick()
        compose.waitUntil(5000) { actions.state.value.muted && media.inputs.get() == 0 }
        capture("call-review")
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("End this call", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Call provider").assertDoesNotExist()
        compose.onNodeWithText("Refresh speech options").performScrollTo().assertIsNotEnabled()
        capture("call-settings", true)
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("Task").performClick()
        compose.onNodeWithContentDescription("Unmute").assertIsDisplayed()
        check(fixture.starts == 1 && fixture.stops == 0)
        compose.onNodeWithContentDescription("Use speaker").performClick()
        capture("speaker-mode")
        compose.onNodeWithContentDescription("End call").performClick()
        compose.waitUntil(5000) { fixture.stops == 1 && media.focus.get() == 0 }
        check(!actions.state.value.loudspeaker && media.outputs.get() == 0)
    }

    @Test
    fun spokenAnswersAdvanceToReviewWithoutSending() {
        fixture.pending = "group"
        open()
        compose.waitUntil(5000) { !actions.state.value.loadingHistory }
        compose.runOnIdle { actions.start() }
        compose.waitUntil(5000) { actions.state.value.status == CallStatus.LIVE }
        compose.onNodeWithText("1 of 3").assertIsDisplayed()
        compose.onNodeWithText("Next").assertIsDisplayed()
        capture("voice-group-start")

        compose.runOnIdle {
            fixture.pending = "groupVoice"
            runBlocking { model.navigation.poll(forceDetail = true) }
        }
        compose.onNodeWithText("Review answers").assertIsDisplayed()
        compose.onNodeWithText("Local").assertIsDisplayed()
        compose.onNodeWithText("Unit tests").assertIsDisplayed()
        compose.onNodeWithText("Skipped").assertIsDisplayed()
        compose.onNodeWithText("Submit all").assertIsDisplayed().assertTouchHeightIsEqualTo(48.dp)
        capture("voice-group-review")
        compose.onNodeWithContentDescription("End call").performClick()
        compose.waitUntil(5000) { !actions.state.value.active }
        check(
            !fixture.groupSubmitted &&
                model.state.value.questionDrafts
                    ?.reviewing == true,
        )
    }

    @Test
    fun focusedReplyStaysOnItsQuestionWhileVoiceArrivesAndImeNeverSubmits() {
        fixture.pending = "group"
        open()
        compose.waitUntil(5000) { !actions.state.value.loadingHistory }
        compose.runOnIdle { actions.start() }
        compose.waitUntil(5000) { actions.state.value.status == CallStatus.LIVE }
        compose.onNodeWithText("Your reply").performScrollTo().performClick()
        compose.runOnIdle {
            fixture.pending = "groupVoice"
            runBlocking { model.navigation.poll(forceDetail = true) }
        }
        compose.onNodeWithText("1 of 3").assertExists()
        compose.onNodeWithText("Your reply").performTextReplacement("Staging")
        compose.onNodeWithText("Your reply").assertIsDisplayed()
        capture("voice-group-typing")
        val insets = compose.runOnIdle { ViewCompat.getRootWindowInsets(compose.activity.window.decorView) }
        if (insets?.isVisible(WindowInsetsCompat.Type.ime()) == true) {
            compose.onNodeWithText("1 / 3").assertIsDisplayed()
        }
        compose.onNodeWithText("Your reply").performImeAction()
        compose.onNodeWithText("Review answers").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Staging").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Submit all").performScrollTo().assertIsDisplayed()
        check(!fixture.groupSubmitted)
        compose.onNodeWithContentDescription("End call").performClick()
        compose.waitUntil(5000) { !actions.state.value.active && media.focus.get() == 0 }
    }

    @Test
    fun voiceDraftsMergeWithoutReplacingLocalEditsAndEndCallLeavesTheGroupOpen() {
        fixture.pending = "group"
        open()
        compose.waitUntil(5000) { !actions.state.value.loadingHistory }
        compose.runOnIdle { actions.start() }
        compose.waitUntil(5000) { actions.state.value.status == CallStatus.LIVE }
        compose.onNodeWithText("1 of 3").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Open full question").performScrollTo().performClick()
        compose.onNode(confirmationHint).assertDoesNotExist()
        compose.onNodeWithText("Voice commands").performScrollTo().performClick()
        compose.onNodeWithText("Say “Code answer”", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNode(confirmationHint).performScrollTo().assertIsDisplayed()
        capture("voice-group-help", true)
        compose.onNodeWithText("Hide voice commands").performScrollTo().performClick()
        compose.onNode(confirmationHint).assertDoesNotExist()
        compose.onNodeWithText("Your reply").performScrollTo().performTextReplacement("Staging")
        compose.runOnIdle {
            fixture.pending = "groupVoice"
            runBlocking { model.navigation.poll(forceDetail = true) }
        }
        compose.onNodeWithText("Staging").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Use voice draft").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Voice draft · Local").assertIsDisplayed()
        capture("voice-group-conflict", true)
        compose.onNodeWithText("Review answers").performScrollTo().performClick()
        compose.onNodeWithText("Staging").assertIsDisplayed()
        compose.onNodeWithText("Unit tests").assertIsDisplayed()
        compose.onNodeWithText("Skipped").assertIsDisplayed()
        compose.onNodeWithText("Submit all").performScrollTo().assertIsDisplayed()
        capture("voice-group-merged", true)
        compose.onNode(hasContentDescription("Mute") and hasAnyAncestor(isDialog())).assertIsDisplayed().performClick()
        compose.waitUntil(5000) { actions.state.value.muted }
        compose.onNode(hasContentDescription("End call") and hasAnyAncestor(isDialog())).assertIsDisplayed().performClick()
        compose.waitUntil(5000) { !actions.state.value.active && media.focus.get() == 0 }
        compose.onNodeWithText("Submit all").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Edit answer 1").performScrollTo().performClick()
        compose.onNodeWithText("Use voice draft").performScrollTo().performClick()
        compose.onNodeWithText("Local").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Review answers").performScrollTo().performClick()
        compose.onNodeWithText("Submit all").performScrollTo().performClick()
        compose.waitUntil(5000) {
            model.state.value.selected
                ?.question == null
        }
        check(fixture.groupSubmitted && fixture.starts == 1 && fixture.stops == 1)
    }

    @Test
    fun aQuietCallKeepsPollingAndResumesOnTheSameTrack() {
        val pauseMillis =
            InstrumentationRegistry
                .getArguments()
                .getString("quietMillis")
                ?.toLongOrNull()
                ?.coerceIn(1000L, 180000L) ?: 1200L

        open()
        compose.waitUntil(5000) { !actions.state.value.loadingHistory }
        compose.runOnIdle { actions.start() }
        compose.waitUntil(5000) { media.samples.get() > 0 && actions.state.value.status == CallStatus.LIVE }

        compose.onNodeWithContentDescription("Mute").performClick()
        compose.waitUntil(5000) { media.inputs.get() == 0 && media.drains.get() == 1 }
        val polls = fixture.polls.get()
        SystemClock.sleep(pauseMillis)
        check(fixture.polls.get() > polls && fixture.starts == 1 && fixture.stops == 0)
        check(media.inputs.get() == 0 && media.outputs.get() == 1)

        val before = media.samples.get()
        fixture.resumePlayback = true
        compose.waitUntil(5000) { media.samples.get() >= before + 3 }
        compose.waitUntil(5000) { media.drains.get() == 2 }
        check(actions.state.value.muted && media.outputs.get() == 1)

        compose.onNodeWithContentDescription("Unmute").performClick()
        compose.waitUntil(5000) { media.inputs.get() == 1 }
        compose.onNodeWithContentDescription("End call").performClick()
        compose.waitUntil(5000) { !actions.state.value.active && fixture.stops == 1 }
        check(media.inputs.get() == 0 && media.outputs.get() == 0 && media.focus.get() == 0)
    }

    @Test
    fun tapToTalkUsesControlledInputAndSavedClip() {
        open()
        val report = File(target.cacheDir, "voice-memory.csv")
        report.writeText("cycle,pssKiB,recorders,speakers,players,focus,stops\n")
        repeat(4) { cycle ->
            compose.onNodeWithContentDescription("Voice calls").performClick()
            compose.waitUntil(5000) { !actions.state.value.loadingHistory }
            compose.onNodeWithText("Start voice call").assertIsDisplayed()
            compose.onNode(confirmationHint).performScrollTo().assertIsDisplayed()
            if (cycle == 0) capture("before-call", true)
            // Start at the permission callback boundary. Never grant or request device microphone access in QA.
            compose.runOnIdle { actions.start() }
            compose.waitUntil(7000) { actions.state.value.status == CallStatus.LIVE && fixture.frames.get() > cycle }
            compose.waitUntil(5000) { media.samples.get() > cycle }
            compose.onNode(isDialog()).assertDoesNotExist()
            compose.onNode(confirmationHint).assertDoesNotExist()
            compose.onNodeWithContentDescription("Mute").performClick()
            compose.waitUntil(5000) { media.inputs.get() == 0 }
            if (cycle == 0) capture("muted")
            compose.onNodeWithContentDescription("Unmute").performClick()
            compose.waitUntil(5000) { media.inputs.get() == 1 }
            compose.onNodeWithContentDescription("Play original voice reply").performScrollTo().assertIsNotEnabled()
            check(fixture.replayed == if (cycle == 0) 0 else 1)
            if (cycle == 0) capture("live")
            compose.onNodeWithContentDescription("End call").performClick()
            compose.waitUntil(6000) { actions.state.value.let { !it.active && !it.loadingHistory } }
            check(fixture.stops == cycle + 1 && actions.state.value.problem == null)
            if (cycle == 0) {
                capture("saved-calls")
                compose.onNodeWithText("Code · The API prefix stays in place.").assertDoesNotExist()
                compose.onNodeWithContentDescription("Play original voice reply").assertDoesNotExist()
                compose.onNodeWithText("Call history").performScrollTo().performClick()
                compose.onNodeWithText("The API prefix stays in place.").performScrollTo().assertIsDisplayed()
                capture("expanded-call")
                compose.onNodeWithContentDescription("Play original voice reply").performScrollTo().performClick()
                compose.waitUntil(5000) { media.finished.get() == 1 && actions.state.value.replaying == null }
                check(fixture.replayed == 1 && fixture.parts.isEmpty())
            }
            val counts = listOf(media.inputs, media.outputs, media.players, media.focus).map { it.get() }
            check(counts.all { it == 0 })
            report.appendText("${cycle + 1},${Debug.getPss()},${counts.joinToString(",")},${fixture.stops}\n")
        }
        compose.runOnIdle { model.navigation.selectId(null) }
        compose.runOnIdle { model.navigation.selectId("task") }
        compose.waitUntil(5000) { actions.state.value.messages.size == 3 }
        compose.onNodeWithText("Call history").performClick()
        compose
            .onAllNodes(
                androidx.compose.ui.test
                    .hasContentDescription("Add to draft"),
            )[0]
            .performClick()
        compose.runOnIdle { check(model.state.value.taskDraft == "Explain the latest change.") }
        check(fixture.retried)
        capture("draft")
    }

    @Test
    fun originalReplyHasDedicatedPlaybackAndStopsWhenHiddenOrSwitchingTasks() {
        fixture.saved = true
        media.holdPlayback = true
        open()
        compose.waitUntil(5000) { actions.state.value.messages.size == 3 }
        compose.onNodeWithText("Call history").performClick()
        val play = compose.onNodeWithContentDescription("Play original voice reply")
        val stop = compose.onNodeWithContentDescription("Stop original voice reply")
        compose.onNodeWithContentDescription("Copy task status").performScrollTo().assertTouchWidthIsEqualTo(48.dp)
        play
            .performScrollTo()
            .assertTouchHeightIsEqualTo(48.dp)
            .assertTouchWidthIsEqualTo(48.dp)
            .performClick()
        compose.waitUntil(5000) { media.players.get() == 1 }
        check(actions.state.value.replaying == "reply" && actions.state.value.reading == null)
        stop.performScrollTo().assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp)
        capture("voice-playing")
        stop.performClick()
        compose.waitUntil(5000) { media.players.get() == 0 && media.focus.get() == 0 }
        play.performClick()
        compose.waitUntil(5000) { media.players.get() == 1 }
        compose.onNodeWithText("Call history").performClick()
        stop.assertDoesNotExist()
        compose.waitUntil(5000) { media.players.get() == 0 && media.focus.get() == 0 }
        compose.onNodeWithContentDescription("Stop audio").assertDoesNotExist()
        check(actions.state.value.replaying == null)
        compose.onNodeWithText("Call history").performClick()
        play.performScrollTo().performClick()
        compose.waitUntil(5000) { media.players.get() == 1 }
        compose.runOnIdle { model.navigation.selectId(null) }
        compose.waitUntil(5000) { media.players.get() == 0 && media.focus.get() == 0 }
        check(
            actions.state.value.replaying == null &&
                actions.state.value.messages
                    .isEmpty(),
        )
        check(fixture.replayed == 3 && fixture.parts.isEmpty() && fixture.starts == 0)
    }

    @Test
    fun closingOneTranscriptOnlyStopsItsOwnRecording() {
        fixture.multipleCalls = true
        media.holdPlayback = true
        open()
        compose.waitUntil(5000) { actions.state.value.messages.size == 4 }
        compose.onNodeWithText("Call history").performScrollTo().performClick()
        val transcript = compose.onNodeWithTag("conversation-turns")

        fun heading(preview: String): String =
            compose
                .onNodeWithText(preview)
                .performScrollTo()
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .first()
                .text

        val first = heading("Review the change")
        val second = heading("Check the tests")
        compose.onNodeWithText(second).performClick()
        transcript.performScrollToNode(
            androidx.compose.ui.test
                .hasContentDescription("Play original voice reply"),
        )
        compose.onNodeWithContentDescription("Play original voice reply").performScrollTo().performClick()
        compose.waitUntil(5000) { media.players.get() == 1 }
        transcript.performScrollToNode(hasText(first))
        compose.onNodeWithText(first).performScrollTo().performClick()
        compose.onNodeWithText(first).performClick()
        compose.runOnIdle { check(media.players.get() == 1 && actions.state.value.replaying == "reply") }
        compose.onNodeWithText(second).performScrollTo().performClick()
        compose.waitUntil(5000) { media.players.get() == 0 && media.focus.get() == 0 }
        check(actions.state.value.replaying == null && fixture.replayed == 1)
    }

    @Test
    fun collapsingSavedCallsDoesNotInterruptReadingOrTheLiveCall() {
        fixture.paged = true
        media.holdPlayback = true
        open()
        compose.waitUntil(5000) { actions.state.value.messages.size == 1 }
        val history = compose.onNodeWithText("Call history")
        history.performScrollTo().performClick()
        compose.onNodeWithContentDescription("Read aloud").performScrollTo().performClick()
        compose.waitUntil(5000) { media.players.get() == 1 }
        history.performScrollTo().performClick()
        compose.runOnIdle { check(media.players.get() == 1 && actions.state.value.reading == 0) }
        compose.onNodeWithContentDescription("Stop reading").performScrollTo().performClick()
        compose.waitUntil(5000) { media.players.get() == 0 }
        compose.runOnIdle { actions.start() }
        compose.waitUntil(6000) { actions.state.value.status == CallStatus.LIVE && media.samples.get() > 0 }
        compose.onNodeWithTag("conversation-turns").performScrollToNode(hasText("Call history"))
        history.performScrollTo().performClick()
        history.performScrollTo().performClick()
        compose.runOnIdle { check(actions.state.value.active && fixture.stops == 0 && media.focus.get() == 1) }
        compose.onNodeWithContentDescription("End call").performClick()
        compose.waitUntil(5000) { fixture.stops == 1 && media.focus.get() == 0 }
    }

    @Test
    fun aDroppedExchangeAndTwoGatewayErrorsKeepTheSameCallAndPacket() {
        fixture.gatewayErrors = true
        media.numberedPackets = true
        open()
        compose.waitUntil(5000) { !actions.state.value.loadingHistory }
        compose.runOnIdle { actions.start() }
        compose.waitUntil(6000) { fixture.frames.get() >= 8 && media.samples.get() > 0 }

        check(actions.state.value.status == CallStatus.LIVE)
        check(fixture.gatewayAttempts == 2 && fixture.retried)
        check(fixture.starts == 1 && fixture.stops == 0 && media.samples.get() == 1)
        compose.runOnIdle { actions.hangUp() }
        compose.waitUntil(3000) { !actions.state.value.active && fixture.stops == 1 }
        check(media.inputs.get() == 0 && media.outputs.get() == 0 && media.focus.get() == 0)
    }

    @Test
    fun mutingThenResumingDoesNotReplayUnacknowledgedMicrophoneData() {
        val pending = CompletableDeferred<Unit>()
        fixture.holdDroppedPacket = pending
        open()
        compose.waitUntil(5000) { !actions.state.value.loadingHistory }
        compose.runOnIdle { actions.start() }
        compose.waitUntil(5000) { fixture.received.get() == 1 }

        compose.runOnIdle {
            actions.mute()
            actions.mute()
            pending.complete(Unit)
        }
        compose.waitUntil(5000) { !actions.state.value.active && fixture.stops == 1 }

        check(fixture.received.get() == 1 && !fixture.retried)
        check("microphone" in requireNotNull(actions.state.value.problem))
        check(media.inputs.get() == 0 && media.outputs.get() == 0 && media.focus.get() == 0)
    }

    @Test
    fun playbackFailureUnblocksAFullQueueAndReleasesTheMicrophone() {
        val stalled = CompletableDeferred<Unit>()
        media.failOutputAfter = stalled
        fixture.bufferedSlices = 128
        open()
        compose.waitUntil(5000) { !actions.state.value.loadingHistory }
        compose.runOnIdle { actions.start() }
        compose.waitUntil(5000) { media.waitingForOutput.isCompleted && media.inputs.get() == 1 }

        // Let the producer fill its 96-slice channel before failing the playback child.
        compose.runOnIdle { stalled.complete(Unit) }
        compose.waitUntil(5000) { !actions.state.value.active && fixture.stops == 1 }

        check("audio output" in requireNotNull(actions.state.value.problem))
        check(media.inputs.get() == 0 && media.outputs.get() == 0 && media.focus.get() == 0)
    }

    @Test
    fun hangingUpWhileBufferedDiscardsTheUnplayedResponse() {
        fixture.bufferedSlices = 60
        open()
        compose.waitUntil(5000) { !actions.state.value.loadingHistory }
        compose.runOnIdle { actions.start() }
        compose.waitUntil(5000) { media.samples.get() >= 3 && media.outputs.get() == 1 }

        compose.runOnIdle { actions.hangUp() }
        compose.waitUntil(2000) { !actions.state.value.active && fixture.stops == 1 }

        check(media.samples.get() < 60 && media.drains.get() == 0)
        check(media.inputs.get() == 0 && media.outputs.get() == 0 && media.focus.get() == 0)
    }

    @Test
    fun providerCloseDeliversTheLastAudioInFull() {
        fixture.remoteClose = true
        open()
        compose.waitUntil(5000) { !actions.state.value.loadingHistory }
        compose.runOnIdle { actions.start() }
        compose.waitUntil(6000) { fixture.stops == 1 && !actions.state.value.active }
        check(media.samples.get() == 1 && media.drains.get() == 1)
        check(media.inputs.get() == 0 && media.outputs.get() == 0 && media.focus.get() == 0)
    }

    @Test
    fun providerErrorFinishesReceivedAudioAndReportsTheDisconnect() {
        fixture.remoteClose = true
        fixture.providerError = true
        open()
        compose.waitUntil(5000) { !actions.state.value.loadingHistory }
        compose.runOnIdle { actions.start() }
        compose.waitUntil(6000) { fixture.stops == 1 && !actions.state.value.active }

        check("disconnected" in requireNotNull(actions.state.value.problem))
        check(media.samples.get() == 1 && media.drains.get() == 1)
        check(media.inputs.get() == 0 && media.outputs.get() == 0 && media.focus.get() == 0)
    }

    @Test
    fun inCallCodingApprovalAndAnswerAreSeparateActions() {
        fixture.pending = "approval"
        open()
        compose.onNodeWithContentDescription("Voice calls").assertIsDisplayed().performClick()
        compose.waitUntil(5000) { !actions.state.value.loadingHistory }
        compose.runOnIdle { actions.start() }
        compose.waitUntil(5000) { actions.state.value.status == CallStatus.LIVE && media.samples.get() > 0 }
        compose.onNodeWithContentDescription("End call").assertIsDisplayed()
        compose.onNodeWithText("Review actions").performScrollTo().assertIsDisplayed()
        capture("voice-approval")
        compose.onNodeWithText("Review actions").performClick()
        compose.onNodeWithText("Approve once").performClick()
        compose.waitUntil(5000) { fixture.pending == "question" }
        compose.onNodeWithText("Both").performScrollTo().performClick()
        compose.onNodeWithContentDescription("End call").assertIsDisplayed()
        capture("voice-question")
        compose.onNodeWithContentDescription("Send reply").performScrollTo().performClick()
        compose.waitUntil(5000) {
            fixture.pending == null &&
                model.state.value.selected
                    ?.question == null
        }
        check(fixture.stops == 0 && actions.state.value.active)
        compose.onNodeWithContentDescription("End call").performClick()
        compose.waitUntil(5000) { fixture.stops == 1 }
    }

    @Test
    fun deniedPermissionAndLeavingTaskReleaseAllAudio() {
        open()
        compose.onNodeWithContentDescription("Voice calls").performClick()
        compose.waitUntil(5000) { !actions.state.value.loadingHistory }
        compose.runOnIdle { actions.microphoneDenied() }
        compose.onNodeWithText("allow microphone", substring = true).assertIsDisplayed()
        check(fixture.stops == 0 && media.inputs.get() == 0)
        val lateResponse = CompletableDeferred<Unit>()
        fixture.holdResponse = lateResponse
        compose.runOnIdle { actions.start() }
        compose.waitUntil(5000) { media.inputs.get() == 1 && fixture.frames.get() > 0 }
        compose.runOnIdle { model.navigation.selectId(null) }
        lateResponse.complete(Unit)
        compose.waitUntil(5000) { media.inputs.get() == 0 && media.outputs.get() == 0 && media.focus.get() == 0 && fixture.stops == 1 }
        check(
            !actions.state.value.active &&
                actions.state.value.messages
                    .isEmpty(),
        )
    }

    private companion object {
        const val SERVER = "https://qa.example/api/v1/"
    }
}

private class SilentAudio(
    private val platform: AndroidSpeechDevice,
) : SpeechDevice by platform {
    val inputs = AtomicInteger()
    val outputs = AtomicInteger()
    val players = AtomicInteger()
    val focus = AtomicInteger()
    val finished = AtomicInteger()
    val samples = AtomicInteger()
    val drains = AtomicInteger()

    @Volatile var holdPlayback = false

    @Volatile var numberedPackets = false

    val waitingForOutput = CompletableDeferred<Unit>()

    @Volatile var failOutputAfter: CompletableDeferred<Unit>? = null

    override fun focus(
        call: Boolean,
        lost: () -> Unit,
    ): Closeable {
        focus.incrementAndGet()
        return Closeable { focus.decrementAndGet() }
    }

    override suspend fun play(bytes: ByteArray) {
        players.incrementAndGet()
        try {
            if (holdPlayback) awaitCancellation()
            platform.play(bytes)
            finished.incrementAndGet()
        } finally {
            players.decrementAndGet()
        }
    }

    override fun microphone(): Microphone {
        inputs.incrementAndGet()
        var serial = 0
        return object : Microphone {
            override fun read(): ByteArray {
                Thread.sleep(120)
                val packet = ByteArray(5760)
                if (numberedPackets) packet[0] = (++serial).toByte()
                return packet
            }

            override fun close() {
                inputs.decrementAndGet()
            }
        }
    }

    override fun speaker(): PcmSpeaker {
        val sink = platform.speaker()
        outputs.incrementAndGet()
        return object : PcmSpeaker by sink {
            override suspend fun write(samples: ByteArray) {
                failOutputAfter?.let { stalled ->
                    waitingForOutput.complete(Unit)
                    stalled.await()
                    throw PlaybackStalledException()
                }
                sink.write(samples)
                this@SilentAudio.samples.incrementAndGet()
            }

            override suspend fun drain() {
                sink.drain()
                this@SilentAudio.drains.incrementAndGet()
            }

            override fun close() {
                sink.close()
                outputs.decrementAndGet()
            }
        }
    }
}

private class VoiceServer {
    private val task =
        """{"id":"task","title":"Check the URL helper","repository":"Example App","branch":"gaia/urls","host":"Managed Docker",
           "model":"Luna","state":"review","version":2,"updatedAt":"now","history":[{"prompt":"What changed in the URL helper?",
           "summary":"The helper keeps the API prefix and rejects malformed URLs. All 12 tests passed.","model":"Luna",
           "activity":{"id":"run-154","status":"completed","startedAt":"2026-10-15T12:00:00Z","finishedAt":"2026-10-15T12:00:28Z",
           "entries":[{"kind":"reasoning","text":"The checks covered both URL formats.","at":"2026-10-15T12:00:12Z"}]}}]}"""
    private val messages =
        """{"id":"ask","speaker":"user","type":"transcript","text":"Explain the latest change."},
           {"id":"receipt","speaker":"assistant","type":"transcript","text":"Code · The API prefix stays in place.","at":"2026-10-15T12:05:00Z"},
           {"id":"reply","speaker":"assistant","type":"transcript","text":"The API prefix stays in place.","at":"2026-10-15T12:05:03Z","clip":true}"""
    private val created = task.replace("\"id\":\"task\"", "\"id\":\"created\",\"targetId\":\"local\"")
    private var creating = false
    private val base = "c".repeat(40)
    private val clip =
        Base64.getEncoder().encodeToString(
            ByteBuffer
                .allocate(4844)
                .order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".toByteArray())
                .putInt(4836)
                .put("WAVEfmt ".toByteArray())
                .putInt(16)
                .putShort(1)
                .putShort(1)
                .putInt(24000)
                .putInt(48000)
                .putShort(2)
                .putShort(16)
                .put("data".toByteArray())
                .putInt(4800)
                .array(),
        )
    val parts = mutableListOf<Int>()
    var voice = ""

    @Volatile var delayRead = false

    @Volatile var saved = false

    @Volatile var holdResponse: CompletableDeferred<Unit>? = null

    @Volatile var holdDroppedPacket: CompletableDeferred<Unit>? = null

    @Volatile var stops = 0

    @Volatile var starts = 0

    @Volatile var options = false

    @Volatile var pending: String? = null

    @Volatile var groupSubmitted = false

    @Volatile var resumePlayback = false

    val polls = AtomicInteger()
    private var answered = false

    var paged = false
    var multipleCalls = false
    var reviewAvailable = false

    private fun current(): String {
        if (reviewAvailable) return task.dropLast(1) + ""","review":{"revision":"r","diff":""}}"""
        val extra =
            when (pending) {
                "approval" ->
                    ""","approval":{"id":"a1","summary":"Run URL checks.","createdAt":"2026-10-15T12:04:00Z",
                    "tools":[{"name":"code_workspace","summary":"Run tests","detail":"npm test"}]}"""
                "question" -> ""","question":{"id":"q1","text":"Which cases should I cover?","options":["Both","Local"]}"""
                "group", "groupVoice" -> {
                    val spoken = pending == "groupVoice"
                    val first = if (spoken) ""","draft":"Local"""" else ""
                    val second = if (spoken) ""","draft":"Unit tests"""" else ""
                    val third = if (spoken) ""","skipped":true""" else ""
                    ""","question":{"id":"group","text":"Which environment?","items":[
                      {"id":"environment","text":"Which environment?"$first},
                      {"id":"tests","text":"What should I run?"$second},
                      {"id":"docs","text":"Should I update the guide?"$third}]}"""
                }
                else -> return if (answered) task.replace("\"version\":2", "\"version\":3") else task
            }
        return task
            .replace("\"review\"", "\"running\"")
            .replace("\"completed\"", "\"running\"")
            .replace("\"version\":2", if (pending == "approval") "\"version\":1" else "\"version\":2")
            .dropLast(1) + extra + "}"
    }

    private val readingOptions =
        """,{"provider":"google","model":"google:pro","label":"Google:Speech Pro","voices":[{"id":"bay","label":"Bay"}]},
            {"provider":"google","model":"google:mini","label":"Speech Mini",
            "voices":[{"id":"snow","label":"Snow"},{"id":"river","label":"River"}]}"""
    private val callOptions =
        """,{"provider":"azure","model":"azure/standard","label":"Azure/Standard Live","voices":[{"id":"ash","label":"Ash"}]},
            {"provider":"azure","model":"azure/live-mini","label":"Azure/Live Mini",
            "voices":[{"id":"sky","label":"Sky"},{"id":"echo","label":"Echo"}]}"""
    var remoteClose = false
    var providerError = false
    var bufferedSlices = 0
    var gatewayErrors = false
    var gatewayAttempts = 0
    var replayed = 0
    val received = AtomicInteger()
    val frames = AtomicInteger()
    var retried = false
    private var retry: String? = null
    private var sequence = 0

    suspend fun exchange(
        path: String,
        raw: String?,
    ): CodeReply {
        val request = raw?.let { JSONObject(it) }
        val body =
            when (path) {
                "code/capabilities" ->
                    """{"enabled":true,"version":1,"canReview":true,"canCreate":true,"questions":true,"toolApprovals":true,"groupedQuestions":true,
                "model":"Luna","models":["Luna"],"targets":[{"id":"local","local":true,"name":"Example App",
                "host":"QA computer","branch":"develop"}]}"""
                "code/sessions" -> if (creating) """{"sessions":[$task,$created]}""" else """{"sessions":[${current()}]}"""
                "code/sessions/task" -> current()
                "code/sessions/task/approval" -> {
                    check(requireNotNull(request).getString("decision") == "approve" && pending == "approval")
                    pending = "question"
                    current()
                }
                "code/sessions/task/answer" -> {
                    if (pending == "groupVoice") {
                        check(requireNotNull(request).getString("questionId") == "group")
                        val answers = request.getJSONArray("answers")
                        check(answers.getJSONObject(0).getString("answer") == "Local")
                        check(answers.getJSONObject(1).getString("answer") == "Unit tests")
                        check(answers.getJSONObject(2).getBoolean("skip"))
                        groupSubmitted = true
                    } else {
                        check(requireNotNull(request).getString("answer") == "Both" && pending == "question")
                    }
                    answered = true
                    pending = null
                    current()
                }
                "code/sessions/created" -> created
                "code/repositories/status?target=local" -> """{"base":"$base","check":true,"changed":2}"""
                "code/speech" ->
                    """{"account":"Test account","tts":[{"provider":"openai","model":"reader","label":"Standard",
                "voices":[{"id":"alloy","label":"Alloy"},{"id":"coral","label":"Coral"}]}${if (options) readingOptions else ""}],
                "calls":[{"provider":"openai","model":"live","label":"Live",
                "voices":[{"id":"marin","label":"Marin"}]}${if (options) callOptions else ""}]}"""
                "code/speech/read" -> {
                    if (delayRead) awaitCancellation()
                    val part = requireNotNull(request).getInt("part")
                    parts += part
                    voice = request.getString("voice")
                    """{"audio":"$clip","mimeType":"audio/wav","parts":2}"""
                }
                "code/voice/history?sessionId=task&limit=80&before=new" ->
                    """{"messages":[{"id":"old","speaker":"assistant","text":"Previous update"}],"after":"old"}"""
                "code/voice/history?sessionId=task&limit=80&after=old",
                "code/voice/history?sessionId=task&limit=80",
                "code/voice/history?sessionId=created&limit=80",
                ->
                    when {
                        multipleCalls ->
                            """{"messages":[
                              {"id":"a","callId":"one","speaker":"user","text":"Review the change","at":"2026-10-15T12:05:02Z"},
                              {"id":"b","callId":"one","speaker":"assistant","text":"Updated the helper."},
                              {"id":"c","callId":"two","speaker":"user","text":"Check the tests","at":"2026-10-15T12:11:05Z"},
                              {"id":"reply","callId":"two","speaker":"assistant","text":"Both checks passed.","clip":true}
                            ]}"""
                        paged -> """{"messages":[{"id":"new","speaker":"assistant","text":"Recent update"}],"before":"new"}"""
                        !saved && stops == 0 -> """{"messages":[]}"""
                        else -> """{"messages":[$messages]}"""
                    }
                "code/voice/start" -> {
                    starts++
                    check(requireNotNull(request).getBoolean("delegate"))
                    creating = request.has("newTask")
                    if (creating) {
                        val task = request.getJSONObject("newTask")
                        check(!request.has("sessionId") && task.getString("targetId") == "local")
                        check(task.getString("expectedBase") == base && task.getString("model") == "Luna")
                        check(!task.has("prompt") && !task.has("permissions"))
                    } else {
                        check(request.getString("sessionId") == "task")
                    }
                    sequence = 0
                    """{"id":"call"}"""
                }
                "code/voice/exchange" -> {
                    val index = requireNotNull(request).getInt("sequence")
                    check(index == sequence)
                    if (request.has("pcm")) {
                        received.incrementAndGet()
                        if (!retried && retry == null) {
                            retry = raw
                            holdDroppedPacket?.await()
                            throw IOException("Synthetic interrupted transport")
                        }
                        if (!retried) {
                            check(retry == raw)
                            if (gatewayErrors && gatewayAttempts < 2) {
                                gatewayAttempts++
                                return CodeReply(if (gatewayAttempts == 1) 502 else 503, "")
                            }
                            retried = true
                        }
                        val packet = Base64.getDecoder().decode(request.getString("pcm"))
                        check(packet.size == 5760)
                        if (gatewayErrors) check(packet[0] == (frames.get() + 1).toByte())
                        frames.incrementAndGet()
                        holdResponse?.let { pending ->
                            // This transport returns even if its request was cancelled by switching tasks.
                            withContext(NonCancellable) { withTimeout(5000) { pending.await() } }
                        }
                    }
                    polls.incrementAndGet()
                    sequence++
                    val events =
                        when {
                            bufferedSlices > 0 && index == 1 -> {
                                val silence = Base64.getEncoder().encodeToString(ByteArray(bufferedSlices * 4800))
                                """{"type":"audio","pcm":"$silence"}"""
                            }
                            providerError && index == 1 -> """{"type":"audio","pcm":"AAAAAA=="},{"type":"error","message":"Interrupted"}"""
                            index == 1 -> """{"type":"interrupted"},{"type":"audio","pcm":"AAAAAA=="},$messages"""
                            resumePlayback -> {
                                resumePlayback = false
                                val silence = Base64.getEncoder().encodeToString(ByteArray(14400))
                                """{"type":"audio","pcm":"$silence"}"""
                            }
                            else -> ""
                        }

                    val session = if (creating) "created" else "task"
                    """{"sessionId":"$session","ready":true,"closed":${remoteClose && events.isNotEmpty()},"events":[$events]}"""
                }
                "code/voice/stop" -> {
                    stops++
                    """{"closed":true}"""
                }
                "code/voice/replay" -> {
                    check(requireNotNull(request).getString("sessionId") == "task" && request.getString("id") == "reply")
                    check(!request.has("voice") && !request.has("provider") && !request.has("turn"))
                    replayed++
                    """{"audio":"$clip","mimeType":"audio/wav","parts":1}"""
                }
                else -> error(path)
            }
        return CodeReply(200, body)
    }
}
