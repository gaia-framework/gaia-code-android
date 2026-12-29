package com.gaiaframework.code.android.media

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.exifinterface.media.ExifInterface
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.captureToBitmap
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.SessionPermissions
import com.gaiaframework.code.android.BuildConfig
import com.gaiaframework.code.android.core.data.network.CodeHttp
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.data.network.endpoint
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.media.AttachmentDraft
import com.gaiaframework.code.android.feature.session.speech.voiceTask
import com.gaiaframework.code.android.feature.workbench.Workbench
import com.gaiaframework.code.android.fixtures.captureQaWindow
import com.gaiaframework.code.android.fixtures.useFixture
import com.gaiaframework.code.media.CodeAttachment
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

class AttachmentUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val context = runner.targetContext
    private val args = InstrumentationRegistry.getArguments()
    private val model = WorkbenchViewModel(HttpConnections)
    private val ui get() = model.state.value
    private val name = "tile.png"
    private val png by lazy {
        val bitmap = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLUE)
        ByteArrayOutputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            bitmap.recycle()
            it.toByteArray()
        }
    }

    private fun open(
        api: HttpWorkspace,
        id: String?,
    ) {
        runBlocking { model.pairing.signIn(api, "local", id) }
        compose.runOnUiThread {
            compose.activity.enableEdgeToEdge()
            @Suppress("DEPRECATION")
            compose.activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        compose.setContent {
            val state = model.state.collectAsState().value
            AppTheme { Workbench(state, model) {} }
        }
        compose.waitForIdle()
    }

    private fun openFixture(
        overrides: String = "",
        history: String = "[]",
        local: Boolean = false,
        agentMessages: (String) -> CodeReply = { CodeReply(404, "{}") },
    ) {
        val task =
            """{"id":"demo","title":"Inspect the design","repository":"Example App","branch":"main",
                "host":"Managed Docker","model":"Vision","state":"review","version":2,"updatedAt":"now","history":$history}"""
        val capabilities =
            """{"version":1,"enabled":true,"canReview":true,"canCreate":true,"turnModels":true,
                "model":"Vision","models":["Vision","Text"],"mediaInputs":{"Vision":["image","audio","video"]},
                $overrides"targets":[{"id":"one","name":"Example App","branch":"main",
                    "local":$local,"host":"${if (local) "Local agent" else "Managed Docker"}"}]}"""
        val api =
            HttpWorkspace { path, _ ->
                if (path.startsWith("code/sessions/demo/agents/")) return@HttpWorkspace agentMessages(path)
                val response =
                    when (path) {
                        "code/capabilities" -> capabilities
                        "code/sessions" -> """{"sessions":[$task]}"""
                        "code/sessions/demo" -> task
                        else -> error(path)
                    }
                CodeReply(200, response)
            }
        open(api, "demo")
    }

    @Test fun taskModesFollowServerOptionsAndApplyToVoice() {
        openFixture(""""delegationModes":["team","future"],"agentEdits":true,"sharedAgentEdits":true,""")
        compose.runOnIdle { model.tasks.compose() }
        compose.onNodeWithText("Delegation · Off").performScrollTo().performClick()
        compose.onNodeWithText("Subagents").assertDoesNotExist()
        compose.onNodeWithText("Agent team").performClick()
        compose.onNodeWithText("Agents edit task files", substring = true).performScrollTo().assertIsDisplayed()
        check(ui.voiceTask(null)?.delegation == "team")
        check(ui.voiceTask(null)?.agentEdits == true)
        check(ui.voiceTask(null)?.agentWorkspace == "shared")
        capture("delegation")
        compose.onNodeWithText("Agent team · Shared workspace").performScrollTo().performClick()
        capture("agent-options")
        compose.onNodeWithText("Separate worktrees").performScrollTo().performClick()
        check(ui.voiceTask(null)?.agentWorkspace == "isolated")
        compose.onNodeWithText("Agent team · Separate worktrees").performScrollTo().performClick()
        compose.onNodeWithText("Advice only").performScrollTo().performClick()
        check(ui.voiceTask(null)?.agentEdits == false)
        compose.onNodeWithText("Agent team · Advice only").performScrollTo().performClick()
        compose.onNodeWithText("Off").performClick()
        check(ui.voiceTask(null)?.delegation == null)
        check(ui.voiceTask(null)?.agentEdits == false)
        compose.onNodeWithText("Workspace").assertDoesNotExist()
    }

    @Test fun localEditingExplainsWhatGoesToTheServerBeforeConsent() {
        openFixture(""""delegationModes":["standard"],"agentEdits":true,"localAgentEdits":true,""", local = true)
        compose.runOnIdle { model.tasks.compose() }
        compose.onNodeWithText("Delegation · Off").performScrollTo().performClick()
        compose.onNodeWithText("Subagents").performClick()
        check(ui.newTask?.agentEdits == false)
        compose.onNodeWithText("Subagents · Advice only").performScrollTo().performClick()
        compose.onNodeWithText("Shared workspace").assertDoesNotExist()
        compose.onNodeWithText("Separate worktrees").performScrollTo().performClick()
        check(ui.newTask?.agentEdits == true)
        compose.onNodeWithText("Temporary server worktrees", substring = true).performScrollTo().assertIsDisplayed()
        capture("local-edits")
    }

    @Test fun inspectingAnAgentKeepsTheListAtTheSelectedAssignment() {
        val time = "2026-12-01T10:12:30Z"
        val agents =
            (1..20).joinToString(",") { id ->
                """{"id":"agent-$id","name":"Worker $id","task":"Check file $id","model":"Text",
                    "status":"completed","updatedAt":"$time"}"""
            }
        val history =
            """[{"prompt":"Check each file","summary":"Checks finished.",
                "activity":{"id":"team","startedAt":"$time","status":"completed","agents":[$agents]}}]"""
        openFixture(history = history)
        compose.onNodeWithText("Agents").performClick()
        compose.onNodeWithTag("agent-list").performScrollToNode(hasText("Worker 18"))
        compose.onNodeWithText("Worker 18").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back to agents").performClick()
        compose.onNodeWithText("Worker 18").assertIsDisplayed()
    }

    @Test fun agentsKeepAssignmentsAndUsageSeparate() {
        val time = "2026-12-01T10:12:30Z"
        val history =
            """[{"prompt":"Review the calendar changes","summary":"Two reviews finished.",
                "activity":{"id":"team","startedAt":"$time","status":"running","agents":[
                {"id":"design","name":"Design","status":"running","task":"Review the phone layout.","model":"Vision",
                "updatedAt":"$time","team":"Calendar","workspace":"isolated","integration":"pending",
                "changes":[{"path":"calendar/Week.kt","additions":12,"deletions":4}],
                "context":{"inputTokens":240,"windowTokens":1200,"usableTokens":1000,
                "reservedOutputTokens":200,"accuracy":"measured","at":"$time"}},
                {"id":"tests","name":"Tests","task":"Verify date handling.","model":"Text","status":"completed",
                "updatedAt":"$time","summary":"All 12 checks passed."},
                {"id":"docs","name":"Docs","task":"Inspect the guide.","model":"Text","status":"failed","updatedAt":"$time"}]}}]"""
        openFixture(history = history) { path ->
            when (path) {
                "code/sessions/demo/agents/design?activity=team" ->
                    CodeReply(
                        200,
                        """{"messages":[{"id":"m3","role":"tool","text":"Read calendar/Week.kt","at":"$time"},
                            {"id":"m4","role":"assistant","text":"The day labels fit at larger text sizes.","at":"$time"}],
                            "before":"page-1"}""",
                    )
                "code/sessions/demo/agents/design?activity=team&before=page-1" ->
                    CodeReply(
                        200,
                        """{"messages":[{"id":"m1","role":"lead","text":"Check larger text sizes too.","at":"$time"},
                            {"id":"m2","role":"status","text":"Started the review.","at":"$time"}]}""",
                    )
                else -> CodeReply(404, "{}")
            }
        }
        compose.onNodeWithText("Agents").assertIsDisplayed().performClick()
        compose.onNodeWithText("Active").assertIsDisplayed()
        capture("agent-list")
        compose.onNodeWithText("Design").performClick()
        compose.waitUntil(5000) {
            model.tasks.agents.state.value
                ?.loaded == true
        }
        compose.onNodeWithText("Review the phone layout.").assertIsDisplayed()
        compose.onNodeWithText("Awaiting import").assertIsDisplayed()
        compose.onNodeWithText("+12").assertIsDisplayed()
        capture("agents")
        compose.onNodeWithContentDescription("Agent context").performClick()
        compose.onNodeWithText("Last request · 24% measured").assertIsDisplayed()
        capture("agent-context")
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Earlier messages").performScrollTo().performClick()
        compose.waitUntil(5000) {
            model.tasks.agents.state.value
                ?.messages
                ?.size == 4
        }
        compose.onNodeWithText("Earlier messages").assertDoesNotExist()
        compose.onNodeWithTag("agent-transcript").performScrollToNode(hasText("Check larger text sizes too."))
        compose.onNodeWithText("Check larger text sizes too.").assertIsDisplayed()
        compose.onNodeWithTag("agent-transcript").performScrollToNode(hasText("The day labels fit at larger text sizes."))
        capture("agent-transcript")
        compose.onNodeWithContentDescription("Back to agents").performClick()
        compose.onNodeWithText("Tests").performScrollTo().performClick()
        compose.waitUntil(5000) {
            model.tasks.agents.state.value
                ?.unavailable == true
        }
        compose.onNodeWithText("All 12 checks passed.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Agent context").assertDoesNotExist()
        compose.onNodeWithText("No further transcript", substring = true).assertIsDisplayed()
        capture("agent-fallback")
        compose.onNodeWithContentDescription("Close agents").performClick()
        compose.onNodeWithText("Agents").assertIsDisplayed()
    }

    private fun attach(
        name: String,
        mime: String,
        bytes: ByteArray,
    ): CodeAttachment {
        val file = CodeAttachment(UUID.randomUUID().toString(), name, mime, bytes.size)
        compose.runOnIdle {
            val media = model.tasks.media
            media.add(media.target) { listOf(AttachmentDraft(file) { bytes.inputStream() }) }
        }
        compose.waitUntil(5000) { !ui.busy }
        check(ui.error == null)
        return file
    }

    private fun capture(
        tag: String,
        conversation: Boolean = false,
    ) {
        if (args.getString("conversationShots") != "true") return
        compose.waitForIdle()
        val bitmap =
            if (conversation) {
                compose.onRoot().captureToImage().asAndroidBitmap()
            } else if (Build.HARDWARE == "ranchu") {
                runner.uiAutomation.waitForIdle(250, 3000)
                checkNotNull(runner.uiAutomation.takeScreenshot())
            } else {
                if (tag == "menu" || tag == "agent-options") return
                compose.captureQaWindow()
            }
        File(context.cacheDir, "media-$tag.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun imagesAreRemovableAndNeverSentToTextModels() {
        openFixture()
        compose.onNodeWithContentDescription("Attach media").performClick()
        listOf("Photos", "Paste image", "Audio file", "Video").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        capture("menu")
        runner.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        compose.waitForIdle()
        compose.onNodeWithText("Follow-up instructions").performTextReplacement("Compare these colors.")
        attach(name, "image/png", png)
        compose.waitUntil(5000) { compose.onNodeWithContentDescription(name).isDisplayed() }
        capture("draft")
        compose.onNodeWithText(name).performClick()
        compose.onNodeWithText("Close").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Model, Vision").performClick()
        compose.onNodeWithText("Images · Audio · Video").assertIsDisplayed()
        compose.onNodeWithText("Text only").assertIsDisplayed()
        capture("model-support")
        compose.onNodeWithText("Text").performClick()
        compose.onNodeWithText("Switch models", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Send follow-up").assertIsNotEnabled()
        capture("unsupported")
        compose.onNodeWithContentDescription("Remove $name").performClick()
        check(ui.attachments.isEmpty() && ui.taskDraft == "Compare these colors.")
    }

    /** Explicit, disposable emulator only. Never access the physical phone's clipboard. */
    @Test fun keyboardPasteAndMenuReadOnlyAnExplicitImage() {
        assumeTrue(args.getString("mediaClipboard") == "true" && Build.HARDWARE == "ranchu" && Build.VERSION.SDK_INT >= 29)
        openFixture()
        val resolver = context.contentResolver
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val values =
            ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            }
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            requireNotNull(resolver.openOutputStream(uri)).use { it.write(png) }
            compose.runOnIdle { clipboard.setPrimaryClip(ClipData.newUri(resolver, "Blue tile", uri)) }
            val field = compose.onNodeWithText("Follow-up instructions")
            field.performClick()
            field.performKeyInput {
                keyDown(Key.CtrlLeft)
                keyDown(Key.V)
                keyUp(Key.V)
                keyUp(Key.CtrlLeft)
            }
            compose.waitUntil(5000) { ui.attachments.size == 1 }
            compose.onNodeWithContentDescription("Attach media").performClick()
            compose.onNodeWithText("Paste image").performClick()
            compose.waitUntil(5000) { ui.attachments.size == 2 }
            check(ui.attachments.all { it.file.size == png.size && it.file.mimeType == "image/png" })
            capture("paste")
        } finally {
            if (Build.VERSION.SDK_INT >= 29) clipboard.clearPrimaryClip()
            resolver.delete(uri, null, null)
        }
    }

    @Test fun historyLoadsMediaOnDemandAndReopensTheOriginalFile() {
        val attempts = AtomicInteger()
        val file = CodeAttachment(UUID.randomUUID().toString(), name, "image/png", png.size)
        val entry =
            """{"prompt":"What color is this tile?","summary":"The tile is blue.",
                "attachments":[{"id":"${file.id}","name":"$name","mimeType":"image/png","size":${file.size}}]}"""
        val task =
            """{"id":"demo","title":"Review the design","repository":"Example","branch":"main","history":[$entry],
                "host":"Managed","model":"Vision","state":"review","version":3,"updatedAt":"now"}"""
        val api =
            HttpWorkspace { path, _ ->
                val result =
                    when (path) {
                        "code/capabilities" -> """{"version":1,"enabled":true,"canReview":true}"""
                        "code/sessions" -> """{"sessions":[$task]}"""
                        "code/sessions/demo" -> task
                        "code/sessions/demo/attachments/${file.id}?offset=0" -> {
                            if (attempts.incrementAndGet() == 1) return@HttpWorkspace CodeReply(409, "")
                            """{"offset":${png.size},"data":"${Base64.encodeToString(png, Base64.NO_WRAP)}","done":true}"""
                        }
                        else -> error(path)
                    }
                CodeReply(200, result)
            }
        open(api, "demo")
        compose.waitUntil(5000) { compose.onNodeWithContentDescription(name).isDisplayed() }
        check(attempts.get() == 2)
        capture("history")
        compose.onNodeWithText(name).performClick()
        compose.onNodeWithText("Close").assertIsDisplayed()
        capture("preview")
        compose.onNodeWithText("Close").performClick()
    }

    @Test fun jpegPreviewRespectsCameraOrientation() {
        openFixture()
        val bytes =
            File.createTempFile("orientation-", ".jpg", context.cacheDir).useFixture { photo ->
                val pixels = IntArray(320 * 320) { if (it < 160 * 320) Color.RED else Color.BLUE }
                val bitmap = Bitmap.createBitmap(pixels, 320, 320, Bitmap.Config.ARGB_8888)
                photo.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it)) }
                bitmap.recycle()
                val metadata = ExifInterface(photo.absolutePath)
                metadata.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                metadata.saveAttributes()
                photo.readBytes()
            }
        attach("camera.jpg", "image/jpeg", bytes)
        compose.onNodeWithText("camera.jpg").performClick()
        val preview = compose.onNodeWithContentDescription("Preview of camera.jpg")
        compose.waitUntil(5000) { preview.isDisplayed() }
        // Compose cannot capture dialogs below API 28. Sample the preview inside this app's dialog.
        val bounds = preview.fetchSemanticsNode().boundsInWindow
        val side = minOf(bounds.height, bounds.width) / 5
        lateinit var image: Bitmap
        onView(isRoot()).inRoot(isDialog()).perform(captureToBitmap { image = it })
        try {
            check(Color.blue(image.getPixel((bounds.center.x - side).toInt(), bounds.center.y.toInt())) > 225)
            check(Color.red(image.getPixel((bounds.center.x + side).toInt(), bounds.center.y.toInt())) > 225)
        } finally {
            image.recycle()
        }
        capture("orientation")
        compose.onNodeWithText("Close").performClick()
    }

    @Test fun pairedImagesCanBePreviewedBeforeSendingAndRemovedIndividually() {
        openFixture()
        compose.runOnIdle { model.tasks.compose() }
        attach("first.png", "image/png", png)
        attach("second.png", "image/png", png)
        compose.onNodeWithContentDescription("Remove first.png").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove second.png").assertIsDisplayed()
        capture("paired-images")

        compose.onNodeWithText("second.png").performClick()
        compose.waitUntil(5000) { compose.onNodeWithContentDescription("Preview of second.png").isDisplayed() }
        capture("draft-preview")
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithContentDescription("Remove first.png").performClick()
        check(
            requireNotNull(ui.newTask)
                .attachments
                .single()
                .file.name == "second.png",
        )
    }

    @Test fun pairedDraftsKeepBothRemoveActionsReachable() {
        openFixture()
        compose.runOnIdle { model.tasks.compose() }
        attach("spoken.wav", "audio/wav", byteArrayOf(1))
        attach("colors.mp4", "video/mp4", byteArrayOf(2))
        val first = compose.onNodeWithContentDescription("Remove spoken.wav")
        val last = compose.onNodeWithContentDescription("Remove colors.mp4")
        first.assertIsDisplayed()
        last.assertIsDisplayed()
        capture("pair")
        first.performClick()
        check(
            requireNotNull(ui.newTask)
                .attachments
                .single()
                .file.name == "colors.mp4",
        )
        last.performClick()
        check(requireNotNull(ui.newTask).attachments.isEmpty())
    }

    @Test fun playSilentAudioAndVideoSamples() {
        assumeTrue(args.getString("mediaSamples") == "true" && context.packageName.endsWith(".qa.pass24"))
        openFixture()
        for ((filename, mime) in listOf("sample.wav" to "audio/wav", "sample.mp4" to "video/mp4")) {
            attach(filename, mime, File(context.cacheDir, filename).readBytes())
            compose.onNodeWithText(filename).performClick()
            compose.waitUntil(8000) { compose.onNodeWithContentDescription("Play").isDisplayed() }
            compose.onNodeWithContentDescription("Play").performClick()
            compose.onNodeWithContentDescription("Pause").assertIsDisplayed()
            capture(filename.substringAfterLast('.'))
            compose.onNodeWithContentDescription("Pause").performClick()
            compose.onNodeWithText("Close").performClick()
            compose.onNodeWithContentDescription("Remove $filename").performClick()
        }
    }

    /** An opt-in throwaway Code lab. Pass its pairing through a one-use cache file only. */
    @Test fun sendFromNewTaskAndReloadFromServer() {
        val port = args.getString("mediaPort")?.toIntOrNull()
        assumeTrue(port != null)
        check(requireNotNull(port) in 1024..65535 && BuildConfig.DEBUG && context.packageName.endsWith(".qa.pass24"))
        val file = File(context.cacheDir, "attachment-lab")
        val service = file.useFixture { HttpWorkspace(CodeHttp(endpoint("http://127.0.0.1:$port"), it.readText().trim())) }
        open(service, null)
        val access = requireNotNull(ui.access)
        val chosen = args.getString("mediaModel") ?: requireNotNull(access.model)
        check("image" in access.mediaInputs[chosen].orEmpty())
        compose.runOnIdle {
            model.tasks.compose()
            val target = access.targets.first { it.id == "interactive" }
            check(target.autoApproveTools.all { it == "code_workspace" })
            val auto = SessionPermissions(debug = false, autoApprove = "code_workspace" in target.autoApproveTools)
            model.tasks.draft(requireNotNull(ui.newTask).copy(targetId = target.id, model = chosen, permissions = auto))
        }
        val queue = args.getString("mediaQueue") == "true"
        val clips = args.getString("mediaClips") == "true"
        if (clips) {
            check(!queue && access.mediaInputs[chosen].orEmpty().containsAll(listOf("audio", "video")))
        }
        val request =
            when {
                clips -> "Transcribe the audio file exactly, then name the first and last video colors in order. Do not edit files."
                queue -> "Read hello.js with code_workspace, run the check and report the attached tile color. Do not edit."
                else -> "Describe the color of the attached tile in one word. Do not modify files or publish."
            }
        compose.onNodeWithText("Instructions").performTextReplacement(request)
        if (clips) {
            verifyRemoteClips(service)
            return
        }
        val sent = attach(name, "image/png", png)
        capture("new")
        compose.onNodeWithText("Start").assertIsDisplayed().performClick()
        val files = mutableListOf(sent)
        if (queue) {
            compose.waitUntil(30_000) { ui.selected?.canQueue == true && !ui.busy }
            files.add(attach("extra.png", "image/png", png))
            compose.onNodeWithText("Queue a follow-up").performTextReplacement("What color is this second tile? One word only.")
            compose.onNodeWithContentDescription("Queue follow-up").performClick()
            compose.waitUntil(10_000) { !ui.busy && ui.attachments.isEmpty() }
            capture("queued")
        }
        compose.waitUntil(160_000) {
            val result = ui.selected
            result?.resumable == true && result.queuedPrompt == null || result?.approval != null || ui.error != null
        }
        val result = requireNotNull(ui.selected)
        check(result.approval == null && result.state == "review")
        check(result.history.map { it.attachments.single() } == files)
        check(result.history.all { it.summary.contains("blue", ignoreCase = true) })
        val refreshed = serviceSnapshot(service, result.id)
        check(refreshed.history.map { it.attachments.single() } == files)
        val last = files.last()
        val bytes = ByteArrayOutputStream()
        runBlocking { model.tasks.media.download(result.id, last) { bytes.write(it) } }
        check(bytes.toByteArray().contentEquals(png))
        compose.onNodeWithTag("conversation-turns").performScrollToNode(hasText(last.name))
        compose.onNodeWithText(last.name).performScrollTo().assertIsDisplayed()
        compose.waitUntil(8000) { compose.onNodeWithContentDescription(last.name).isDisplayed() }
        capture("remote")
    }

    /** Isolated synthetic voice and silent red-then-blue video fixtures, never device recordings. */
    private fun verifyRemoteClips(service: HttpWorkspace) {
        val samples =
            listOf("spoken.wav" to "audio/wav", "colors.mp4" to "video/mp4").associate { (name, type) ->
                val bytes = File(context.cacheDir, name).readBytes()
                attach(name, type, bytes) to bytes
            }
        compose.onNodeWithContentDescription("Remove spoken.wav").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove colors.mp4").assertIsDisplayed()
        capture("clips")
        compose.onNodeWithText("Start").assertIsDisplayed().performClick()
        compose.waitUntil(160_000) { ui.selected?.resumable == true || ui.selected?.approval != null || ui.error != null }
        val result = requireNotNull(ui.selected)
        check(result.approval == null && result.state == "review")
        val turn = serviceSnapshot(service, result.id).history.single()
        check(turn.attachments == samples.keys.toList())
        val reply = turn.summary.lowercase()
        check("purple lantern" in reply && "orange canoe" in reply)
        check("red" in reply && reply.lastIndexOf("blue") > reply.indexOf("red"))
        val transcript = compose.onNodeWithText("purple lantern", substring = true, ignoreCase = true)
        compose.waitUntil(5000) { transcript.isDisplayed() }
        capture("restored-clips", conversation = true)

        for ((file, original) in samples) {
            val bytes = ByteArrayOutputStream()
            runBlocking { model.tasks.media.download(result.id, file) { bytes.write(it) } }
            check(bytes.toByteArray().contentEquals(original))
        }
    }

    private fun serviceSnapshot(
        service: HttpWorkspace,
        id: String,
    ) = runBlocking { service.sessions.detail(id) }
}
