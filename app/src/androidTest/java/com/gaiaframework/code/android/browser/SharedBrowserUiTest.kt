package com.gaiaframework.code.android.browser

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.android.BuildConfig
import com.gaiaframework.code.android.core.data.network.CodeHttp
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.data.network.endpoint
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import com.gaiaframework.code.browser.BrowserCommand
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import com.gaiaframework.code.android.feature.editor.BuildConfig as EditorBuildConfig

class SharedBrowserUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val model = WorkbenchViewModel(HttpConnections)
    private val state get() = model.editor.browser.state.value
    private val lab = BrowserFixture()
    private val canvas get() = compose.onNodeWithTag("browser-canvas")

    private fun start(fixture: BrowserFixture = lab) {
        val service = HttpWorkspace { route, body -> fixture.request(route, body) }
        runBlocking { model.pairing.signIn(service, "https://example.invalid", "demo") }
        render()
    }

    private fun render() {
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }
        button("Open workspace tab")
    }

    private fun button(label: String) = compose.onNodeWithContentDescription(label).performClick()

    private fun select(label: String) = compose.onNodeWithText(label).performClick()

    private fun confirm(label: String) = compose.onNode(hasText(label) and hasAnyAncestor(isDialog())).performClick()

    private fun option(label: String) {
        button("Browser options")
        compose.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun open() {
        start()
        select("Browser")
        compose.waitUntil(10000) { state.catalog != null }
        compose.onNodeWithText("Open browser").assertIsDisplayed()
    }

    private fun waitForFrame() {
        compose.waitUntil(50000) { state.ready && canvas.isDisplayed() }
    }

    private fun shot(name: String) {
        if (args.getString("conversationShots") != "true") return
        val context = runner.targetContext
        check(BuildConfig.DEBUG && Build.HARDWARE == "ranchu" && context.packageName.endsWith(".qa.pass24"))
        compose.waitForIdle()
        SystemClock.sleep(500)
        val image = checkNotNull(runner.uiAutomation.takeScreenshot())
        File(context.cacheDir, "browser-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
        if (args.getString("browserRecording") == "true") SystemClock.sleep(1250)
    }

    private fun submit() {
        compose.onNodeWithText("Open page").performScrollTo().performClick()
        waitForFrame()
    }

    private fun stop() {
        button("Stop browser")
        confirm("Stop browser")
        compose.waitUntil(5000) { state.page == null && state.catalog != null }
    }

    @Test
    fun disabledServersNeverReceiveBrowserQueries() {
        val legacy = BrowserFixture(false)
        start(legacy)
        compose.onNodeWithText("Browser").assertDoesNotExist()
        check(legacy.ops.isEmpty())
    }

    @Test
    fun pendingReviewOnlyBlocksWorkspaceLaunch() {
        val pending = BrowserFixture(hasReview = false)
        start(pending)
        select("Browser")
        compose.waitUntil(10000) { state.catalog != null }
        compose.onNodeWithText("Open page").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Workspace preview needs a saved review", substring = true).assertIsDisplayed()
        check("open" !in pending.ops)
        compose.onNodeWithText("Private browser").performScrollTo().performClick()
        submit()
        check(state.page?.kind == "private")
        stop()
    }

    @Test
    fun sameTabNavigationDismissesTypingAndConsentWithoutSending() {
        open()
        submit()
        button("Browser keyboard")
        lab.changeAddress("other.html")
        compose.waitUntil(5000) { state.page?.address == "other.html" }
        compose.onNode(isDialog()).assertDoesNotExist()
        select("Give control")
        lab.changeAddress("next.html")
        compose.waitUntil(5000) { state.page?.address == "next.html" }
        compose.onNode(isDialog()).assertDoesNotExist()
        check("text" !in lab.ops && "release" !in lab.ops)
        stop()
    }

    @Test
    fun switchingPanelsDropsTheFrameButLeavesTheBrowserOpen() {
        open()
        submit()
        select("Task")
        compose.waitUntil(5000) { state.catalog == null }
        shot("activity-card")
        val count = lab.ops.size
        SystemClock.sleep(1800)
        check(lab.ops.size == count)
        button("Open browser")
        waitForFrame()
        check(lab.ops.count { it == "open" } == 1)
        stop()
    }

    @Test
    fun manageTabsAndHistory() {
        open()
        submit()
        button("Browser tabs")
        select("New tab")
        compose.onNodeWithText("Saved file path").performTextReplacement("guide.html")
        select("Go")
        compose.waitUntil(5000) { state.page?.tabs?.size == 2 }
        button("Browser tabs")
        shot("tabs")
        button("Close Guide")
        confirm("Close tab")
        compose.waitUntil(5000) { state.page?.tabs?.size == 1 }
        select("index.html")
        compose.onNodeWithText("Saved file path").performTextReplacement("preview.html")
        select("Go")
        compose.waitUntil(5000) { state.page?.address == "preview.html" }
        button("Go back")
        waitForFrame()
        option("Forward")
        waitForFrame()
        option("Reload page")
        waitForFrame()
        option("Fit to pane")
        waitForFrame()
        check(lab.ops.containsAll(listOf("back", "forward", "reload", "resize")))
        stop()
    }

    /** Opt-in loopback Code lab. Use throwaway pairing and the synthetic onboarding workspace only. */
    @Test
    fun liveBrowserControl() {
        val port = args.getString("browserPort")?.toIntOrNull()
        assumeTrue(port != null)
        val context = runner.targetContext
        check(BuildConfig.DEBUG && Build.HARDWARE == "ranchu" && context.packageName.endsWith(".qa.pass24"))
        val server = "http://127.0.0.1:${requireNotNull(port)}"
        val task = requireNotNull(args.getString("browserTask"))
        val file = File(context.cacheDir, "browser-lab")
        val service =
            try {
                HttpWorkspace(CodeHttp(endpoint(server), file.readText().trim()))
            } finally {
                file.delete()
            }
        runBlocking { model.pairing.signIn(service, server, task) }
        check(
            model.state.value.selected
                ?.id == task &&
                model.state.value.canBrowse,
        )
        render()
        select("Browser")
        compose.waitUntil(20000) { state.catalog != null }
        check(state.page == null)
        try {
            exerciseLabBrowser()
        } finally {
            // A failed UI assertion must not strand a browser in the synthetic lab.
            val ui = model.state.value
            val browser = service.sessions.browser
            val selected = ui.selected
            val access = ui.access
            if (selected?.id == task && access != null && model.editor.browser.activity.value != null) {
                runBlocking {
                    browser.list(selected, access).session?.let { page ->
                        browser.send(selected, access, page, BrowserCommand.close)
                    }
                }
            }
        }
    }

    private fun exerciseLabBrowser() {
        val kind = args.getString("browserDestination") ?: "workspace"
        val destination = requireNotNull(state.catalog).targets.first { it.kind == kind }
        select(destination.label)
        shot("live-$kind-destinations")
        if (destination.connected) {
            compose.onNodeWithText("Connect").performScrollTo().performClick()
            shot("live-$kind-prompt")
            select("Connect now")
            waitForFrame()
        } else {
            submit()
        }
        val initial = requireNotNull(state.page)
        check(initial.kind == kind && initial.human)
        shot("live-$kind-open")
        if (kind == "workspace" && args.getString("browserManual") == "true") {
            check(initial.width == 376 && initial.height == 601)
            canvas.performTouchInput { click(Offset(width * 0.37f, height * 0.31f)) }
            compose.waitUntil(10000) {
                state.ready &&
                    state.page
                        ?.events
                        ?.lastOrNull()
                        ?.title == "Clicked the page"
            }
            button("Browser keyboard")
            compose.onNodeWithText("Type into page").performTextReplacement("Pack field notes")
            select("Send text")
            compose.waitUntil(10000) {
                state.ready &&
                    state.page
                        ?.events
                        ?.lastOrNull()
                        ?.title == "Entered text"
            }
            shot("live-workspace-typed")
            button("Browser keyboard")
            select("Enter")
            compose.waitUntil(10000) {
                state.ready &&
                    state.page
                        ?.events
                        ?.lastOrNull()
                        ?.title == "Pressed a key"
            }
            shot("live-workspace-entered")
        }
        if (kind == "private") {
            button("Browser tabs")
            select("New tab")
            compose.onNodeWithText("Web address").performTextReplacement("https://example.com/")
            select("Go")
            compose.waitUntil(30000) { state.page?.tabs?.size == 2 }
            button("Browser tabs")
            shot("live-$kind-tabs")
            select("Done")
        }
        val connectedLab = destination.connected && args.getString("browserConnectedSynthetic") == "true"
        if (kind == "workspace" || kind == "private" || connectedLab && initial.allows("release")) {
            select("Give control")
            shot("live-$kind-confirm")
            confirm("Give control")
            compose.waitUntil(15000) { state.page?.human == false }
            shot("live-$kind-agent")
            if (!destination.connected && args.getString("browserAgent") == "true") {
                agentTurn(kind)
            } else {
                select("Take over")
            }
            compose.waitUntil(15000) { state.page?.human == true }
            option("Browser activity")
            shot("live-$kind-events")
            select("Done")
        }
        stop()
    }

    @Test
    fun deniedAccessDropsTheCapturedPage() {
        open()
        submit()
        lab.inputFailure.set(403)
        canvas.performTouchInput { click() }
        compose.waitUntil(5000) { state.error != null }
        check(state.page == null && model.editor.browser.activity.value == null)
        canvas.assertDoesNotExist()
        check(lab.ops.count { it == "click" } == 1)
    }

    private fun agentTurn(kind: String) {
        val prompt =
            if (kind == "private") {
                "Use code_browser read on the shared browser and report the heading and link text. Do not use the repository."
            } else {
                "Use code_browser read to inspect the shared browser, click Complete once and read the result. " +
                    "Quote the exact new sentence under the card. Use only code_browser."
            }
        val previous = requireNotNull(model.state.value.selected).turnCount
        select("Task")
        compose.onNodeWithText("Follow-up instructions").performTextReplacement(prompt)
        button("Send follow-up")
        compose.waitUntil(120000) {
            val current = model.state.value.selected
            current != null && current.turnCount > previous && current.state in setOf("review", "failed")
        }
        val final = requireNotNull(model.state.value.selected)
        shot("live-$kind-outcome")
        check(final.state == "review")
        val expected = if (kind == "private") "Example Domain" else "bags packed"
        check(
            final.history
                .last()
                .summary
                .orEmpty()
                .contains(expected, ignoreCase = true),
        )
        select("Browser")
        waitForFrame()
        val page = requireNotNull(state.page)
        check(page.human && page.events.any { it.actor == "agent" && it.title == "Inspected the page" })
        shot("live-$kind-updated")
    }

    @Test
    fun interactWithPageAndTransferControl() {
        open()
        shot("destinations")
        submit()
        shot("page")
        canvas.performTouchInput { click() }
        compose.waitUntil(5000) { "click" in lab.ops && state.ready }
        canvas.performTouchInput { swipeUp() }
        compose.waitUntil(5000) { "scroll" in lab.ops && state.ready }
        button("Browser keyboard")
        compose.onNodeWithText("Type into page").performTextReplacement("Ticket 17")
        shot("keyboard")
        select("Send text")
        compose.waitUntil(5000) { "text" in lab.ops && state.ready }

        select("Give control")
        shot("confirm")
        check("release" !in lab.ops)
        confirm("Give control")
        compose.waitUntil(5000) { state.page?.human == false }
        shot("agent")
        canvas.performTouchInput { click() }
        check(lab.ops.count { it == "click" } == 1)

        option("Pause view")
        select("Take over")
        compose.waitUntil(5000) { state.page?.human == true }
        option("Browser activity")
        compose.onNodeWithText("Opened Welcome").assertIsDisplayed()
        shot("events")
        select("Done")
        option("Pause view")
        compose.onNodeWithText("View paused").assertIsDisplayed()
        val count = lab.ops.size
        SystemClock.sleep(1800)
        check(lab.ops.size == count)
        select("Resume view")
        waitForFrame()
        option("Pause view")
        stop()
    }

    @Test
    fun localMagnificationPansWithoutRemoteScroll() {
        open()
        submit()
        option("Zoom in")
        compose.onNodeWithText("Drag to pan").assertIsDisplayed()
        canvas.performTouchInput { swipeUp() }
        shot("zoom")
        check(lab.ops.none { it == "click" || it == "scroll" || it == "resize" })
        select("Fit page")
        canvas.performTouchInput { swipeUp() }
        compose.waitUntil(5000) { "scroll" in lab.ops && state.ready }
        stop()
    }

    @Test
    fun privateAndConnectedViewsRequireDeliberateInput() {
        open()
        select("Private browser")
        compose.onNodeWithText("Web address").performTextReplacement("https://unknown.example")
        compose.onNodeWithText("Open page").assertIsNotEnabled()
        compose.onNodeWithText("Web address").performTextReplacement("https://preview.example/welcome")
        shot("private")
        submit()
        check(state.page?.kind == "private")
        stop()

        select("Connected Chrome")
        compose.onNodeWithText("Connect").performScrollTo().performClick()
        compose.onNodeWithText("Stop sharing in Chrome.", substring = true).assertIsDisplayed()
        shot("connected")
        check(lab.ops.count { it == "open" } == 1)
        select("Connect now")
        waitForFrame()
        check(state.page?.human == true)
        select("Give control")
        compose.onNodeWithText("Screenshots and page content", substring = true).assertIsDisplayed()
        compose.onNodeWithText("shared in the background", substring = true).assertIsDisplayed()
        shot("connected-consent")
        check("release" !in lab.ops)
        confirm("Give control")
        compose.waitUntil(5000) { state.page?.human == false }
        select("Take over")
        compose.waitUntil(5000) { state.page?.human == true }
        stop()

        select("Desktop")
        compose.onNodeWithText("Open desktop").assertIsDisplayed()
        compose.onNodeWithText("Take desktop control").performScrollTo().performClick()
        select("Take control")
        waitForFrame()
        compose.onNodeWithText("Give control").assertDoesNotExist()
        button("Return control")
        confirm("Return control")
        compose.waitUntil(5000) { state.page == null && state.catalog != null }
    }

    @Test
    fun chromeSetupRefreshesWithoutSendingOrDiscardingASiteDraft() {
        open()
        select("Private browser")
        val draft = "https://preview.example/trip"
        compose.onNodeWithText("Web address").performTextReplacement(draft)
        compose
            .onNodeWithText("Install Chrome extension")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.waitUntil(5000) { compose.onNodeWithText("Share Chrome tabs").isDisplayed() }
        compose.onNodeWithText("paired desktop", substring = true).performScrollTo().assertIsDisplayed()
        val copyListing = compose.onNodeWithText("Copy Chrome Web Store link")
        val developerSteps = compose.onNodeWithText("Load unpacked", substring = true)
        val copyGuide = compose.onNodeWithText("Copy developer guide link")
        val toolbarBuild = compose.onNodeWithText("apps/local-agent/dist/browser/extension", substring = true)
        if (EditorBuildConfig.CHROME_LISTING.isEmpty()) {
            copyListing.assertDoesNotExist()
            copyGuide.performScrollTo().assertIsDisplayed()
            toolbarBuild.performScrollTo().assertIsDisplayed()
            developerSteps.performScrollTo().assertIsDisplayed()
        } else {
            check(EditorBuildConfig.CHROME_LISTING.matches(Regex("https://chromewebstore\\.google\\.com/detail/[a-p]{32}")))
            copyListing.performScrollTo().assertIsDisplayed()
            copyGuide.assertDoesNotExist()
            toolbarBuild.assertDoesNotExist()
            developerSteps.assertDoesNotExist()
        }
        compose.onNodeWithText("@chrome youtube.com", substring = true).performScrollTo().assertIsDisplayed()
        shot("chrome-setup")
        confirm("Refresh destinations")
        compose.waitUntil(5000) { state.ready && lab.ops.count { it == "list" } >= 2 }
        compose.onNodeWithText(draft).performScrollTo().assertIsDisplayed()
        check(lab.ops.all { it == "list" })
    }

    @Test
    fun disconnectedShareMustBeDiscoveredAgain() {
        open()
        compose.onNodeWithText("Connected Chrome").performScrollTo().performClick()
        compose.onNodeWithText("Connect").performScrollTo().performClick()
        select("Connect now")
        waitForFrame()
        lab.inputFailure.set(410)
        canvas.performTouchInput { click() }
        compose.waitUntil(5000) { state.page == null && state.notice != null }
        compose.onNodeWithText("Connected Chrome").assertDoesNotExist()
        check(lab.ops.count { it == "click" } == 1)
        button("Refresh destinations")
        compose.waitUntil(5000) { state.ready && state.catalog?.targets?.any { it.kind == "chrome" } == true }
        compose.onNodeWithText("Connected Chrome").performScrollTo().assertIsDisplayed()
        check(lab.ops.count { it == "open" } == 1)
    }

    @Test
    fun scaledChromeFrameSendsClicksInCssPixels() {
        val shared = BrowserFixture(chromeViewport = 1440 to 2000)
        start(shared)
        select("Browser")
        compose.waitUntil(10000) { state.catalog != null }
        compose.onNodeWithText("Connected Chrome").performScrollTo().performClick()
        compose.onNodeWithText("Connect").performScrollTo().performClick()
        select("Connect now")
        waitForFrame()

        canvas.performTouchInput { click(center) }
        compose.waitUntil(5000) { shared.clicks.isNotEmpty() }
        val (x, y) = shared.clicks.single()
        check(x in 717..723 && y in 997..1003)
    }

    @Test
    fun connectedChromeOnlySwitchesAmongSharedTabs() {
        val group = BrowserFixture(chromeGroup = true)
        start(group)
        select("Browser")
        compose.waitUntil(10000) { state.catalog != null }
        compose.onNodeWithText("Connected Chrome").performScrollTo().performClick()
        compose.onNodeWithText("Connect").performScrollTo().performClick()
        select("Connect now")
        waitForFrame()
        button("Browser tabs")
        compose.onNodeWithText("New tab").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close Guide").assertDoesNotExist()
        compose.onNodeWithText("Shared Chrome tabs").assertIsDisplayed()
        shot("connected-group")
        select("Guide")
        compose.waitUntil(5000) { state.page?.activeTab?.id == "new" }
        compose.onNodeWithText("Guide").assertIsDisplayed()
        shot("chrome-selected")
        select("Give control")
        compose.onNodeWithText("2 Chrome tabs you explicitly shared", substring = true).assertIsDisplayed()
        compose.onNodeWithText("shared in the background", substring = true).assertIsDisplayed()
        shot("connected-group-consent")
        confirm("Give control")
        compose.waitUntil(5000) { state.page?.human == false }
        select("Take over")
        compose.waitUntil(5000) { state.page?.human == true }
        stop()
        compose.onNodeWithText("Connected Chrome").assertDoesNotExist()
        compose.onNodeWithText("Sharing ended.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Refresh").assertDoesNotExist()
        shot("chrome-stopped")
        check(group.ops.count { it == "selectTab" } == 1)
        check(group.ops.none { it in setOf("newTab", "closeTab") })
    }

    @Test
    fun conflictDisconnectAndExpiryNeverRepeatInput() {
        open()
        submit()
        lab.inputFailure.set(409)
        canvas.performTouchInput { click() }
        compose.waitUntil(5000) { state.page?.human == false && state.notice != null }
        shot("conflict")
        check(lab.ops.count { it == "click" } == 1)
        select("Take over")
        compose.waitUntil(5000) { state.page?.human == true }
        lab.inputFailure.set(503)
        canvas.performTouchInput { click() }
        compose.waitUntil(5000) { state.error != null }
        shot("reconnect")
        select("Refresh")
        waitForFrame()
        check(lab.ops.count { it == "click" } == 2)

        lab.inputFailure.set(410)
        canvas.performTouchInput { click() }
        compose.waitUntil(5000) { state.page == null && state.notice != null }
        compose.onNodeWithText("Open browser").assertIsDisplayed()
        check(lab.ops.count { it == "click" } == 3)
    }
}
