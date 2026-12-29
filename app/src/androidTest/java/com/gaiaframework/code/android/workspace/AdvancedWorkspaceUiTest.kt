package com.gaiaframework.code.android.workspace

import android.graphics.Bitmap
import android.os.Build
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** No network. Simulates the interactive grant on a disposable workspace. */
class AdvancedWorkspaceUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val model = WorkbenchViewModel(HttpConnections)
    private val writes = mutableListOf<JSONObject>()
    private var allowBrowserInput = false
    private var failNextTap = false
    private var renewable = false
    private val reads = AtomicInteger()
    private val caps = """{"version":1,"enabled":true,"interactive":true,"canReview":true,"rebase":true,"mergePreview":true,
        "targets":[{"id":"t","name":"Lab","branch":"topic","host":"Lab","interactive":true,"shell":true}]}"""
    private val task = """{"id":"a","title":"Demo","targetId":"t","repository":"App","branch":"gaia/a","host":"Lab",
        "model":"m","state":"review","version":4,"updatedAt":"now","commitSha":"head","commitRevision":"tree",
        "review":{"revision":"tree","base":"base","diff":"patch"}}"""

    private val jpeg by lazy {
        val bytes = ByteArrayOutputStream()
        val bitmap = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888)
        bitmap.compress(Bitmap.CompressFormat.JPEG, 80, bytes)
        bitmap.recycle()
        Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
    }

    private fun start(
        currentTarget: Boolean = false,
        advanced: Boolean = false,
        evidence: Boolean = false,
        sideChat: Boolean = false,
    ) {
        val access =
            when {
                evidence -> caps.replace(""""shell":true""", """"shell":true,"agentDebug":true""")
                sideChat -> caps.replace(""""rebase":true""", """"rebase":true,"sideChat":true""")
                else -> caps
            }
        val detail =
            if (evidence) task.dropLast(1) + ""","debugEvidence":[{"label":"Before","revision":"tree","jpeg":"$jpeg"}]}""" else task
        val fixture =
            HttpWorkspace { path, body ->
                when (path) {
                    "code/capabilities" -> CodeReply(200, access)
                    "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                    "code/sessions/a" -> CodeReply(200, detail)
                    "code/sessions/a/side" -> {
                        val exchanges =
                            if (body == null) {
                                "[]"
                            } else {
                                check(JSONObject(body).getString("question") == "How does this work?")
                                """[{"question":"How does this work?","answer":"The function doubles its input."}]"""
                            }
                        CodeReply(200, """{"messages":$exchanges}""")
                    }
                    "code/sessions/a/rebase" -> rebase(body, currentTarget)
                    "code/sessions/a/shell" -> shell(JSONObject(requireNotNull(body)), advanced)
                    "code/sessions/a/tree?limit=250" -> CodeReply(200, """{"files":["debug.py"]}""")
                    "code/sessions/a/file?path=debug.py&merge=target" ->
                        CodeReply(
                            200,
                            """{"path":"debug.py","revision":"blob","mergeRevision":"tip","base":"x=1","ours":"x=5\nprint(x)",
                         "theirs":"x=7","merged":"<<<<<<< Current\n=======\n>>>>>>> Incoming","conflicts":1}""",
                        )
                    "code/sessions/a/file" -> {
                        writes += JSONObject(requireNotNull(body))
                        CodeReply(200, JSONObject(task).put("version", 5).toString())
                    }
                    "code/sessions/a/file?path=store.ts" -> CodeReply(200, """{"path":"store.ts","revision":"blob","content":"c"}""")
                    "code/sessions/a/file?path=helpers.ts" -> CodeReply(200, """{"path":"helpers.ts","revision":"blob","content":"d"}""")
                    "code/sessions/a/file?path=app.tsx" -> CodeReply(200, """{"path":"app.tsx","revision":"blob","content":"a\nb\nc"}""")
                    "code/sessions/a/file?path=debug.py" ->
                        CodeReply(
                            200,
                            """{"path":"debug.py","revision":"blob","content":"x=5\nprint(x)"}""",
                        )
                    else -> error("Unknown route")
                }
            }
        runBlocking { model.pairing.signIn(fixture, "local", "a") }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }
    }

    private fun rebase(
        body: String?,
        currentTarget: Boolean,
    ): CodeReply {
        val target = if (currentTarget) "base" else "main"
        val anchor = """"head":"head","base":"base","target":"$target","commits":2"""
        if (body == null) {
            if (currentTarget) return CodeReply(200, """{$anchor,"ready":true,"conflicts":[]}""")
            return CodeReply(
                200,
                """{$anchor,"ready":false,"conflicts":[{"id":"1","kind":"rename","paths":["old.py","new.py"]}]}""",
            )
        }
        val request = JSONObject(body)
        writes += request
        if (request.getBoolean("apply")) {
            val replayed = JSONObject(task).put("version", 5).put("commitSha", "replayed")
            replayed.getJSONObject("review").put("base", target)
            return CodeReply(200, replayed.toString())
        }
        return CodeReply(200, """{$anchor,"ready":true,"conflicts":[]}""")
    }

    private var latest: CodeReply? = null

    private fun shell(
        request: JSONObject,
        advanced: Boolean,
    ): CodeReply {
        val op = request.getString("op")
        if (op == "close") return CodeReply(200, """{"closed":true}""")
        val inputFeature = if (allowBrowserInput) ",\"browserInput\"" else ""
        val catalog =
            if (advanced) {
                """ ,"adapters":[{"id":"browser","label":"Chromium","extensions":[".tsx"],
            "features":["browser"$inputFeature,"conditional","threads","exceptions","watches","variables"],"modes":["run","test"]}]"""
            } else {
                ""
            }
        val idle = if (renewable) ""","idleTimeoutSeconds":1800""" else ""
        val lease = """"id":"lease","revision":"tree","dap":true,"output":"unrelated text"$catalog$idle"""
        if (op == "open") return CodeReply(200, """{$lease,"sequence":1}""").also { latest = it }
        if (op == "read") {
            reads.incrementAndGet()
            return requireNotNull(latest)
        }
        check(op == "debug" && !request.has("line"))
        writes += request
        val index = writes.size
        if (failNextTap && request.getString("action") == "click") {
            failNextTap = false
            return CodeReply(503, "")
        }
        val state =
            when (request.getString("action")) {
                "continue", "capture" -> "running"
                "stop" -> "ended"
                else -> "paused"
            }
        val expanded = if (request.getString("action") == "expand") """[{"name":"count","value":"5"}]""" else "[]"
        val debug =
            if (advanced) {
                """{"state":"$state","runtime":"browser","path":"app.tsx","line":2,
            "threads":[{"id":4,"name":"UI thread"}],"threadId":4,"frameId":3,
            "frames":[{"id":3,"name":"render","path":"app.tsx","line":2}],
            "variables":[{"name":"cart","value":"Object","reference":8}],
            "expanded":$expanded,"points":[{"path":"helpers.ts","line":8}],"screenshot":"$jpeg"}"""
            } else {
                """{"state":"$state","runtime":"python","path":"debug.py","line":2,"reason":"breakpoint",
            "output":"fixture output","breakpoints":[2],"variables":[{"name":"x","value":"5"}],
            "frames":[{"name":"main","path":"debug.py","line":2}]}"""
            }
        return CodeReply(200, """{$lease,"sequence":${index + 1},"debug":$debug}""").also { latest = it }
    }

    private fun tap(label: String) {
        compose.onNodeWithText(label).performClick()
        compose.waitForIdle()
        check(model.state.value.error == null)
    }

    private fun openRunningBrowser() {
        start(advanced = true)
        compose.onNodeWithContentDescription("Open workspace tab").performClick()
        compose.onNodeWithText("Live app").performSemanticsAction(SemanticsActions.OnClick)
        tap("Open snapshot")
        compose.onNodeWithText("Entry file").performTextReplacement("app.tsx")
        tap("Start app")
        compose.onNodeWithText("Live refresh").assertDoesNotExist()
        tap("Refresh view")
        compose.waitUntil(8_000) {
            runCatching { compose.onNodeWithContentDescription("Isolated browser viewport").assertExists() }.isSuccess
        }
    }

    @Test fun liveRefreshOnlyCapturesInTheForegroundAndKeepsUnsentInput() {
        allowBrowserInput = true
        openRunningBrowser()
        compose.mainClock.advanceTimeBy(4_200)
        assertEquals(2, writes.size)
        press("Live refresh")
        val scenario = compose.activityRule.scenario
        scenario.moveToState(Lifecycle.State.CREATED)
        compose.mainClock.advanceTimeBy(4_200)
        assertEquals(2, writes.size)
        scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(4_200)
        compose.waitUntil(6_000) { writes.size >= 3 }
        assertEquals("capture", writes.last().getString("action"))
        compose.onNodeWithText("Text for focused field").performScrollTo().performTextReplacement("Still typing")
        compose.waitForIdle()
        val count = writes.size
        compose.mainClock.advanceTimeBy(8_500)
        assertEquals(count, writes.size)
        press("Refresh view")
        compose.onNodeWithText("Still typing").assertExists()
        assertEquals(count + 1, writes.size)
        compose.onNodeWithText("Files").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(4_200)
        assertEquals(count + 1, writes.size)
    }

    @Test fun missedTapLocksInputUntilManualCaptureWithoutReplay() {
        allowBrowserInput = true
        openRunningBrowser()
        val page = compose.onNodeWithContentDescription("Isolated browser viewport")
        val reload = compose.onNodeWithContentDescription("Reload page")
        val refresh = compose.onNodeWithText("Refresh view")
        reload.assertIsEnabled()
        compose.onNodeWithText("Text for focused field").performScrollTo().performTextReplacement("Unsent input")
        failNextTap = true
        page.performScrollTo().performTouchInput { click() }
        compose.waitUntil(5_000) { model.state.value.browserNeedsCapture }
        compose.onNodeWithText("The page may have received your input. Refresh the view to check what happened.").assertExists()
        reload.assertDoesNotExist()
        compose.onNodeWithText("Input paused").assertExists()
        compose.onNodeWithText("Send text").assertDoesNotExist()
        refresh.assertIsEnabled()
        compose.onNodeWithContentDescription("Dismiss").performSemanticsAction(SemanticsActions.OnClick)
        page.performScrollTo().performTouchInput { click() }
        compose.mainClock.advanceTimeBy(5_000)
        reload.assertDoesNotExist()
        assertEquals(listOf("start", "capture", "click"), writes.map { it.getString("action") })
        refresh.performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5_000) { !model.state.value.busy && !model.state.value.browserNeedsCapture }
        reload.assertIsEnabled()
        compose.onNodeWithText("Unsent input").assertExists()
        assertEquals(listOf("start", "capture", "click", "capture"), writes.map { it.getString("action") })
    }

    @Test fun renewablePreviewReadsOnlyWhileVisible() {
        renewable = true
        openRunningBrowser()
        assertEquals(
            1800,
            model.state.value.shell
                ?.idleTimeoutSeconds,
        )
        val before = reads.get()
        compose.mainClock.advanceTimeBy(31_000)
        assertEquals(before, reads.get())
        compose.mainClock.advanceTimeBy(30_000)
        compose.waitUntil(6_000) { reads.get() > before }
        val scenario = compose.activityRule.scenario
        scenario.moveToState(Lifecycle.State.CREATED)
        val paused = reads.get()
        compose.mainClock.advanceTimeBy(61_000)
        assertEquals(paused, reads.get())
        scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        compose.onNodeWithText("Files").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(61_000)
        assertEquals(paused, reads.get())
    }

    @Test fun olderBrowserHostsOfferClickAndRefreshOnly() {
        openRunningBrowser()
        compose.onNodeWithText("Desktop layout").assertDoesNotExist()
        compose.onNodeWithContentDescription("Reload page").assertDoesNotExist()
        compose.onNodeWithText("Send text").assertDoesNotExist()
        tap("Stop app")
        assertTrue(model.state.value.shell != null)
        tap("Close snapshot")
        assertEquals(listOf("start", "capture", "stop"), writes.map { it.getString("action") })
    }

    @Test fun fifthTabOpensSideChatWithoutLeavingTheTask() {
        start(sideChat = true)
        compose.onNodeWithContentDescription("Open workspace tab").performClick()
        compose.onNodeWithText("Side chat").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNodeWithText("Side chat").assertIsDisplayed()
        compose.onNodeWithText("Ask a side question").assertIsDisplayed().performTextReplacement("How does this work?")
        // Invoke the visible action itself while the system keyboard animates the composer.
        compose
            .onNodeWithContentDescription("Ask")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.waitUntil(5_000) {
            compose.onNodeWithText("The function doubles its input.").isDisplayed()
        }
        val current = model.state.value.selected
        assertEquals("a", current?.id)
        screenshot("side-chat")
    }

    @Test fun backFromTerminalRequiresConfirmationBeforeClosingSnapshot() {
        start()
        tap("Terminal")
        tap("Open terminal")
        compose.onNodeWithContentDescription("Back").performClick()
        tap("Cancel")
        assertTrue(model.state.value.shell != null)
        compose.onNodeWithContentDescription("Back").performClick()
        tap("Close and return")
        compose.waitUntil(5_000) { model.state.value.shell == null }
        assertEquals(Panel.TASK, model.state.value.panel)
    }

    @Test fun debugSnapshotsDriveVariablesStackAndControls() {
        start()
        tap("Terminal")
        tap("Open terminal")
        tap("Debugger")
        tap("Python")
        compose.onNodeWithText("Script path").performTextReplacement("debug.py")
        compose.onNodeWithText("Breakpoint line").performScrollTo().performTextReplacement("2")
        compose.onNodeWithText("Set breakpoint").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Start debugger").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Paused at line 2").assertExists()
        assertEquals(2, writes.single().getJSONArray("lines").getInt(0))
        tap("Variables")
        compose.onNodeWithText("x").assertExists()
        tap("Stack")
        compose.onNodeWithText("main").assertExists()
        tap("Output")
        compose.onNode(hasText("fixture output") and hasAnyAncestor(isDialog())).assertExists()
        listOf("Step in", "Step out", "Step over", "Continue", "Pause", "Stop debugger").forEach {
            val before = writes.size
            press(it)
            assertEquals(it, before + 1, writes.size)
        }
        tap("Back to terminal")
        tap("Close terminal")
        assertEquals(listOf("start", "stepIn", "stepOut", "next", "continue", "pause", "stop"), writes.map { it.getString("action") })
        assertEquals((1..7).toList(), writes.map { it.getInt("sequence") })
    }

    private fun press(label: String) {
        compose.onNodeWithText(label).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        check(model.state.value.error == null)
    }

    private fun screenshot(name: String) {
        if (Build.HARDWARE != "ranchu" || InstrumentationRegistry.getArguments().getString("codeScreenshots") != "true") return
        val runner = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        android.os.SystemClock.sleep(400)
        val image = runner.uiAutomation.takeScreenshot()
        File(runner.targetContext.cacheDir, "fixture-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }

    @Test fun mergeRequiresExplicitSave() {
        start()
        tap("Files")
        tap("debug.py")
        tap("Compare with target")
        tap("Incoming")
        screenshot("merge")
        tap("Use in editor")
        assertTrue(writes.isEmpty())
        tap("Save")
        assertEquals("x=7", writes.single().getString("content"))
        assertEquals("tip", writes.single().getString("mergeRevision"))
        assertEquals(
            5L,
            model.state.value.selected
                ?.version,
        )
    }

    @Test fun approvalStartsOffAndOnlyTheDetailKeepsEvidence() {
        start(evidence = true)
        assertTrue(
            model.state.value.sessions
                .all { it.debugEvidence.isEmpty() },
        )
        assertTrue(!model.state.value.allowDebug)
        compose.waitUntil(8000) {
            runCatching { compose.onNodeWithContentDescription("Before").assertExists() }.isSuccess
        }
        compose.onNodeWithContentDescription("Before").performScrollTo().performClick()
        tap("Close capture")
        // The action row stays pinned, independently of the scrolling task activity.
        compose.onNodeWithContentDescription("Permissions").assertIsDisplayed().performClick()
        tap("Allow this turn")
        assertTrue(model.state.value.allowDebug)
        tap("Debug on")
        tap("Turn off")
        assertTrue(!model.state.value.allowDebug)
        assertTrue(writes.isEmpty())
    }

    @Test fun dynamicControlsBindToLeaseAndSelection() {
        start(advanced = true)
        tap("Terminal")
        tap("Open terminal")
        tap("Debugger")
        press("Test")
        compose.onNodeWithText("Script path").performScrollTo().performTextReplacement("app.tsx")
        press("Start debugger")
        assertEquals("browser", writes.single().getString("runtime"))
        assertEquals("test", writes.single().getString("mode"))
        screenshot("paused")
        press("Pause on exceptions")
        assertTrue(writes.last().getBoolean("enabled"))
        if (compose.onAllNodes(hasText("Breakpoint file")).fetchSemanticsNodes().isEmpty()) {
            compose.onNodeWithText("Breakpoints", substring = true).performScrollTo().performClick()
        }
        val beforeNavigation = writes.size
        press("Files with breakpoints · 1")
        tap("helpers.ts · 1")
        compose.onNodeWithText("helpers.ts").assertExists()
        assertEquals(beforeNavigation, writes.size)
        compose.onNodeWithText("Breakpoint file").performScrollTo().performTextReplacement("store.ts")
        compose.onNodeWithText("Breakpoint line").performScrollTo().performTextReplacement("8")
        compose.onNodeWithText("Condition (optional)").performScrollTo().performTextReplacement("count == 3")
        press("Set breakpoint")
        assertEquals("store.ts", writes.last().getString("path"))
        assertEquals("count == 3", writes.last().getJSONArray("conditions").getString(0))
        compose.onNodeWithContentDescription("Expand inspector").performClick()
        tap("Variables")
        compose.onNodeWithText("Variable path").performScrollTo().performTextReplacement("cart.count")
        press("Watch")
        assertEquals("cart.count", writes.last().getString("expression"))
        compose.onNodeWithText("Inspect").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(8, writes.last().getInt("reference"))
        tap("Stack")
        press("UI thread")
        assertEquals(4, writes.last().getInt("threadId"))
        press("render")
        assertEquals(3, writes.last().getInt("frameId"))
        screenshot("stack")
        compose.onNodeWithContentDescription("Show debugger controls").performClick()
        press("Continue")
        tap("Browser")
        press("Capture page")
        compose.waitUntil(8000) {
            runCatching { compose.onNodeWithContentDescription("Isolated browser viewport").assertExists() }.isSuccess
        }
        compose.onNodeWithContentDescription("Expand inspector").performClick()
        compose.onNodeWithText("X").performScrollTo().performTextReplacement("21")
        compose.onNodeWithText("Y").performScrollTo().performTextReplacement("18")
        press("Click")
        assertEquals(21, writes.last().getInt("x"))
        assertEquals(18, writes.last().getInt("y"))
        compose.onNodeWithContentDescription("Show debugger controls").performClick()
        press("Restart")
        assertEquals("restart", writes.last().getString("action"))
        press("Stop debugger")
        tap("Back to terminal")
        tap("Close terminal")
        tap("Open terminal")
        tap("Debugger")
        compose.onNodeWithText("app.tsx").assertExists()
        assertEquals(1, writes.count { it.getString("action") == "start" })
    }

    @Test fun currentBranchHasNoApplyAction() {
        start(currentTarget = true)
        tap("Changes")
        tap("Preview rebase")
        compose.onNodeWithText("Branch is up to date").assertExists()
        compose.onNodeWithText("Review and apply").assertDoesNotExist()
        tap("Close")
        assertTrue(writes.isEmpty())
    }

    @Test fun rebaseRequiresChoicePreviewAndApproval() {
        start()
        tap("Changes")
        tap("Preview rebase")
        compose.onNodeWithText("Preview choices").assertIsNotEnabled()
        compose
            .onNodeWithText("Keep task")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.waitForIdle()
        screenshot("rebase")
        assertTrue(writes.isEmpty())
        tap("Preview choices")
        tap("Review and apply")
        assertEquals(false, writes.single().getBoolean("apply"))
        tap("Apply rebase")
        assertEquals(true, writes.last().getBoolean("apply"))
        assertEquals(
            "task",
            writes
                .last()
                .getJSONArray("choices")
                .getJSONObject(0)
                .getString("side"),
        )
        assertEquals(
            5L,
            model.state.value.selected
                ?.version,
        )
    }
}
