package com.gaiaframework.code.android.preview

import android.graphics.Bitmap
import android.util.Base64
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.android.BuildConfig
import com.gaiaframework.code.android.core.data.network.CodeHttp
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.data.network.UnavailableReason
import com.gaiaframework.code.android.core.data.network.endpoint
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Opt-in physical handset test. Only accepts the disposable loopback lab and a one-use QA pairing. */
class LiveAppUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val model = WorkbenchViewModel(HttpConnections)
    private val ui get() = model.state.value
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val viewport get() = compose.onNodeWithContentDescription("Isolated browser viewport")
    private val actions = mutableListOf<String>()
    private val withholdTap = AtomicBoolean()

    @Volatile private var lastErrorStatus: Int? = null

    private fun connect(port: Int) {
        check(context.packageName == "com.gaiaframework.code.android.qa.pass24" && BuildConfig.DEBUG)
        val file = File(context.cacheDir, "live-app-lab")
        val input =
            try {
                JSONObject(file.readText())
            } finally {
                file.delete()
            }
        val root = endpoint("http://127.0.0.1:$port")
        val unavailable = AtomicReference<UnavailableReason>()
        val connection = CodeHttp(root, input.getString("token"), unavailable::set)
        val session = input.getString("id")
        val trace = File(context.cacheDir, "browser-status.csv")
        trace.writeText("op,command,sequence,x,y,timeMs,http,connected,reason,replySequence,debugState,replyWithheld\n")
        val host =
            HttpWorkspace { path, body ->
                val sent = android.os.SystemClock.elapsedRealtime()
                if (body != null) {
                    check(path == "code/sessions/$session/shell")
                    val request = JSONObject(body)
                    val op = request.getString("op")
                    check(op in setOf("open", "read", "debug", "close"))
                    check(request.optBoolean("debugOnly") == (op == "open"))
                    if (op == "debug") {
                        val action = request.getString("action")
                        check(action in setOf("start", "stop", "capture", "browserInput", "click"))
                        if (action == "start") {
                            check(request.getString("runtime") == "browser")
                            check(request.getString("path") == "index.html")
                            check(request.getString("mode") == "run")
                        }
                        actions += request.optString("operation", action)
                    }
                }
                connection.exchange(path, body).also { reply ->
                    if (reply.status >= 400) lastErrorStatus = reply.status
                    if (body != null) {
                        val request = JSONObject(body)
                        val operation = request.optString("operation", request.optString("action"))
                        val duration = android.os.SystemClock.elapsedRealtime() - sent
                        val response = if (reply.status == 200) JSONObject(reply.json) else null
                        val state = response?.optJSONObject("debug")?.optString("state")
                        val reason = if (reply.status == 503) unavailable.getAndSet(null) else null
                        val drop = operation == "click" && reply.status == 200 && withholdTap.compareAndSet(true, false)
                        val values =
                            listOf(
                                request.getString("op"),
                                operation,
                                request.optInt("sequence", -1),
                                request.optInt("x", -1),
                                request.optInt("y", -1),
                                duration,
                                reply.status,
                                ui.shell != null,
                                reason?.name?.lowercase().orEmpty(),
                                response?.optInt("sequence", -1) ?: -1,
                                state?.takeIf { it in setOf("paused", "running", "starting", "ended", "error") }.orEmpty(),
                                drop,
                            )
                        trace.appendText(values.joinToString(",") + "\n")
                        if (drop) throw IOException("QA discarded the first successful click reply.")
                    }
                }
            }
        runBlocking { model.pairing.signIn(host, root.toString(), session) }
        compose.runOnUiThread { compose.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        compose.setContent {
            val state = model.state.collectAsState().value
            AppTheme { Workbench(state, model) {} }
        }
    }

    @After
    fun releaseSnapshot() {
        if (ui.shell == null) return
        compose.waitUntil(20_000) { !ui.busy }
        compose.runOnUiThread { model.editor.terminal("close") }
        compose.waitUntil(20_000) { ui.shell == null }
    }

    private fun waitFor(condition: () -> Boolean) {
        compose.waitUntil(60_000) { !ui.busy && (ui.error != null || condition()) }
        if (ui.error != null &&
            !ui.shell
                ?.debug
                ?.screenshot
                .isNullOrBlank()
        ) {
            capture("failure")
        }
        check(ui.error == null) { "Guest request failed, last HTTP error status $lastErrorStatus" }
        compose.waitForIdle()
    }

    private fun capture(name: String) {
        val screenshot = requireNotNull(ui.shell?.debug?.screenshot)
        File(context.cacheDir, "$name.jpg").writeBytes(Base64.decode(screenshot, Base64.NO_WRAP))
        val image = compose.onNode(isRoot()).captureToImage().asAndroidBitmap()
        File(context.cacheDir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun command(
        action: String,
        click: () -> Unit,
    ) {
        val before = requireNotNull(ui.shell)
        val index = actions.size
        click()
        waitFor { (ui.shell?.sequence ?: 0L) > before.sequence }
        check(actions.drop(index) == listOf(action))
        if (action != "stop") {
            compose.waitUntil(10_000) {
                runCatching { compose.onNodeWithContentDescription("Reload page").assertIsEnabled() }.isSuccess
            }
        }
    }

    private fun expectPage(text: String) {
        if (InstrumentationRegistry.getArguments().getString("firstFrame") == "true") {
            val debug = requireNotNull(ui.shell?.debug)
            check(!debug.screenshot.isNullOrEmpty() && text in debug.page.orEmpty()) {
                "The first frame did not show the requested destination after ${actions.last()}."
            }
            return
        }
        repeat(3) {
            if (text in
                ui.shell
                    ?.debug
                    ?.page
                    .orEmpty()
            ) {
                return
            }
            // Navigation may finish after the input acknowledgment. Only observe, never repeat the input.
            command("capture") { compose.onNodeWithText("Refresh view").performScrollTo().performClick() }
        }
        check(
            text in
                ui.shell
                    ?.debug
                    ?.page
                    .orEmpty(),
        )
    }

    private fun press(
        x: Int,
        y: Int,
    ) {
        command("click") { tap(x, y) }
    }

    private fun tap(
        x: Int,
        y: Int,
    ) {
        val size = requireNotNull(ui.shell?.debug?.viewport)
        viewport.performScrollTo().performTouchInput {
            click(Offset(width * x / size.width.toFloat(), height * y / size.height.toFloat()))
        }
    }

    private fun verifyLostTap() {
        val index = actions.size
        withholdTap.set(true)
        tap(160, 180)
        compose.waitUntil(20_000) { !ui.busy && ui.browserNeedsCapture }
        check(!withholdTap.get())
        compose.onNodeWithContentDescription("Reload page").assertDoesNotExist()
        compose.onNodeWithText("Input paused").assertExists()
        compose.onNodeWithText("Send text").assertDoesNotExist()
        compose.onNodeWithContentDescription("Dismiss").performClick()
        compose.waitForIdle()
        check(ui.browserNeedsCapture && ui.refreshableBrowser == null)
        viewport.performScrollTo()
        capture("paused-input")
        command("capture") { compose.onNodeWithText("Refresh view").performClick() }
        check(!ui.browserNeedsCapture && actions.drop(index) == listOf("click", "capture"))
        capture("resumed-input")
    }

    @Test
    fun runAndInteractWithSavedWebApp() {
        val port = InstrumentationRegistry.getArguments().getString("liveAppPort")?.toIntOrNull()
        assumeTrue(port != null)
        connect(requireNotNull(port))
        val revision = requireNotNull(ui.selected?.review?.revision)
        compose.onNodeWithText("Files").performClick()
        waitFor { "index.html" in ui.files }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("index.html"))
        compose.onNodeWithText("index.html").performClick()
        waitFor { ui.opened?.path == "index.html" }
        compose.onNodeWithText("Source").assertExists()
        check(ui.shell == null && actions.isEmpty())
        compose.onNodeWithContentDescription("Run app").performClick()
        compose.onNodeWithText("Open snapshot").performClick()
        waitFor { ui.shell != null }
        check(ui.shell?.debugOnly == true)
        check(ui.shell?.revision == revision)
        compose.onNodeWithText("Find web apps").performClick()
        val entry = compose.onNode(hasAnyAncestor(isDialog()) and hasText("index.html"))
        compose.waitUntil(15_000) { runCatching { entry.assertExists() }.isSuccess }
        entry.performClick()
        compose.onNodeWithText("Start app").performClick()
        waitFor { ui.shell?.debug?.screenshot != null || ui.shell?.debug?.state == "error" }
        check(ui.shell?.debug?.state == "running")
        compose.waitUntil(10_000) { runCatching { viewport.assertExists() }.isSuccess }
        val phone = requireNotNull(ui.shell?.debug?.viewport)
        check(ui.shell?.debug?.resizable == true && phone.width in 160..600 && phone.height > 360)
        check((ui.shell?.idleTimeoutSeconds ?: 0) > 0)
        viewport.performScrollTo()
        capture("started")
        command("resize") {
            compose.onNodeWithText("Desktop layout").performScrollTo().performClick()
            compose.mainClock.advanceTimeBy(450)
        }
        check(ui.shell?.debug?.viewport == BrowserViewport.legacy)
        viewport.performScrollTo()
        capture("desktop")
        command("resize") {
            compose.onNodeWithText("Fit pane").performScrollTo().performClick()
            compose.mainClock.advanceTimeBy(450)
        }
        check(ui.shell?.debug?.viewport == phone)
        check(
            "Items: 0" in
                ui.shell
                    ?.debug
                    ?.page
                    .orEmpty(),
        )
        compose.onNodeWithText("Zoom in").performScrollTo().performClick()
        compose.onNodeWithText("Fit page").performScrollTo().performClick()
        val refresh = compose.onNodeWithText("Live refresh")
        command("capture") {
            refresh.performScrollTo().performClick()
            compose.mainClock.advanceTimeBy(4_200)
        }
        capture("refresh")
        refresh.performScrollTo().performClick()
        if (InstrumentationRegistry.getArguments().getString("withholdTap") == "true") {
            verifyLostTap()
        } else {
            press(160, 180)
        }
        check(
            "Items: 1" in
                ui.shell
                    ?.debug
                    ?.page
                    .orEmpty(),
        )
        press(185, 274)
        compose.onNodeWithText("Text for focused field").performScrollTo().performTextReplacement("Android QA")
        command("text") { compose.onNodeWithText("Send text").performScrollTo().performClick() }
        command("key") { compose.onNodeWithText("Enter").performScrollTo().performClick() }
        val page =
            ui.shell
                ?.debug
                ?.page
                .orEmpty()
        check("Note: Android QA" in page && "Saved" in page)
        viewport.performScrollTo()
        capture("saved")
        compose.onNodeWithText("Page text").performScrollTo().performClick()
        compose.onNodeWithText("Hide page text").performScrollTo().performClick()
        press(72, 357)
        capture("first")
        expectPage("Second page")
        viewport.performScrollTo()
        capture("details")
        command("back") { compose.onNodeWithContentDescription("Go back").performScrollTo().performClick() }
        expectPage("Add item")
        command("forward") { compose.onNodeWithContentDescription("Go forward").performScrollTo().performClick() }
        expectPage("Second page")
        command("reload") { compose.onNodeWithContentDescription("Reload page").performScrollTo().performClick() }
        expectPage("Second page")
        command("back") { compose.onNodeWithContentDescription("Go back").performScrollTo().performClick() }
        expectPage("Add item")
        command("scroll") { viewport.performScrollTo().performTouchInput { swipeUp() } }
        repeat(5) { command("scroll") { compose.onNodeWithContentDescription("Scroll down").performScrollTo().performClick() } }
        command("capture") { compose.onNodeWithText("Refresh view").performScrollTo().performClick() }
        viewport.performScrollTo()
        capture("scrolled")
        command("stop") { compose.onNodeWithText("Stop app").performClick() }
        check(ui.shell?.debug?.active != true)
        if (InstrumentationRegistry.getArguments().getString("requireFrameCleanup") == "true") {
            check(
                ui.shell
                    ?.debug
                    ?.screenshot
                    .isNullOrEmpty() &&
                    ui.shell
                        ?.debug
                        ?.page
                        .isNullOrEmpty(),
            )
        }
        compose.onNodeWithText("Close snapshot").performScrollTo().performClick()
        waitFor { ui.shell == null }
        check(ui.selected?.review?.revision == revision)
    }
}
