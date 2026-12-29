package com.gaiaframework.code.android.workspace

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

class WorkspaceScaleUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val model = WorkbenchViewModel(HttpConnections)
    private val requests = CopyOnWriteArrayList<Int>()
    private val received = CompletableDeferred<Unit>()
    private var gate: CompletableDeferred<Unit>? = null

    private fun page(start: Int): String {
        val entries =
            (start until start + 40).joinToString { index ->
                """{"prompt":"Check sample ${index + 1}","summary":"Checked the URL and matching test."}"""
            }
        return """"historyStart":$start,"historyTotal":100000,"history":[$entries]"""
    }

    private fun open() {
        val task =
            """
            "id":"long","title":"Review URL handling","repository":"Example App","branch":"main",
            "host":"Managed Docker","model":"Luna","state":"review","version":37,"updatedAt":"now"
            """.trimIndent()
        val review =
            """"review":{"revision":"abc","diff":"","checks":[{"name":"URL tests","status":"passed","output":"2 passed"}]}"""
        val api =
            HttpWorkspace { route, body ->
                check(body == null)
                val result =
                    when (route) {
                        "code/capabilities" -> """{"version":1,"enabled":true,"canReview":true}"""
                        "code/sessions" -> """{"sessions":[{$task}]}"""
                        "code/sessions/long" -> "{$task,$review,${page(99960)}}"
                        else -> {
                            check(route.startsWith("code/sessions/long/history?start="))
                            val start = route.substringAfterLast('=').toInt()
                            requests.add(start)
                            if (start == 99920) {
                                gate?.await()
                                received.complete(Unit)
                            }
                            "{${page(start)}}"
                        }
                    }
                CodeReply(200, result)
            }
        runBlocking { model.pairing.signIn(api, "https://example.invalid", "long") }
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }
    }

    private fun capture(
        name: String,
        popup: Boolean = false,
    ) {
        if (InstrumentationRegistry.getArguments().getString("conversationShots") != "true") return
        compose.waitForIdle()
        SystemClock.sleep(300)
        val node = if (popup) compose.onNode(isPopup()) else compose.onRoot()
        val image =
            if (popup && Build.HARDWARE == "ranchu") {
                InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            } else {
                node.captureToImage().asAndroidBitmap()
            }
        File(target.cacheDir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun visible(turn: Int) {
        val label = "Check sample $turn"
        compose.waitUntil(6000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(label).assertIsDisplayed()
    }

    private fun displayedSamples(): List<Int> {
        val viewport = compose.onNodeWithTag("conversation-turns").fetchSemanticsNode().boundsInRoot
        return compose
            .onAllNodes(hasText("Check sample ", substring = true))
            .fetchSemanticsNodes()
            .mapNotNull { row ->
                // Lazy prefetch can leave offscreen rows in semantics with nonempty bounds.
                val bounds = row.boundsInRoot
                if (!row.layoutInfo.isPlaced || bounds.isEmpty || !viewport.overlaps(bounds)) return@mapNotNull null
                row.config[SemanticsProperties.Text]
                    .first()
                    .text
                    .substringAfterLast(" ")
                    .toIntOrNull()
            }
    }

    @Test fun swipesThroughHistoryInBothDirectionsWithoutNavigationControls() {
        open()
        visible(100000)
        check(requests.isEmpty())
        compose.onNodeWithContentDescription("Jump to turn").assertDoesNotExist()
        compose.onNodeWithContentDescription("First turn").assertDoesNotExist()
        compose.onNodeWithContentDescription("Latest turn").assertDoesNotExist()
        compose.runOnIdle { model.tasks.draft("Keep this draft") }
        capture("latest")

        val list = compose.onNodeWithTag("conversation-turns")
        var swipes = 0
        while (displayedSamples().none { it < 99960 } && swipes++ < 30) {
            list.performTouchInput { swipeDown() }
            compose.waitForIdle()
        }
        check(99920 in requests)
        val previous = displayedSamples()
        check(previous.any { it < 99960 }) { "Expected an older page after $swipes swipes, saw $previous" }
        val anchor = compose.onNodeWithText("Check sample ${previous.first()}")
        val originalTop = anchor.fetchSemanticsNode().boundsInRoot.top
        capture("earlier")
        compose.onNodeWithText("Changes").performClick()
        compose.onNodeWithText("Task").performClick()
        val returned = displayedSamples()
        capture("restored")
        check(previous == returned) { "History moved on tab change. Expected $previous, saw $returned" }
        check(anchor.fetchSemanticsNode().boundsInRoot.top == originalTop)

        var forwards = 0
        while (100000 !in displayedSamples() && forwards++ < 35) {
            list.performTouchInput { swipeUp() }
            compose.waitForIdle()
        }
        visible(100000)
        compose.runOnIdle { check(model.state.value.taskDraft == "Keep this draft") }
        capture("returned")
        check(requests.count { it == 99920 } == 1)
    }

    @Test fun delayedPageDoesNotMoveVisibleContentAndEvictedPagesReload() {
        gate = CompletableDeferred()
        open()
        val list = compose.onNodeWithTag("conversation-turns")
        list.performScrollToIndex(99967)
        visible(99967)
        compose.waitUntil(6000) { 99920 in requests }
        val anchor = compose.onNodeWithText("Check sample 99967")
        val top = anchor.fetchSemanticsNode().boundsInRoot.top
        gate?.complete(Unit)
        compose.waitUntil(6000) { received.isCompleted }
        compose.waitUntil(6000) {
            model.tasks.turns.window.value
                .turn(requireNotNull(model.state.value.selected), 99920) != null
        }
        check(top == anchor.fetchSemanticsNode().boundsInRoot.top)

        for (row in listOf(50000, 50042, 50108, 51200, 300, 1, 50000, 100000)) {
            list.performScrollToIndex(row)
            visible(row)
            if (row == 1) capture("first")
            if (row == 50000) capture("middle")
        }
        check(requests.count { it == 49960 } == 2)
        check(requests.size < 24 && requests.all { it in 0 until 99960 })
    }

    @Test fun checksCanBeAddedClosedAndOpenedAgain() {
        open()
        compose.onNodeWithText("Changes").performClick()
        capture("changes")
        compose.onNodeWithContentDescription("Open workspace tab").performClick()
        capture("chooser", popup = true)
        compose.onNodeWithText("Checks").performClick()
        check(model.state.value.panel == Panel.CHECKS)
        compose.onAllNodesWithText("2 passed")[0].assertIsDisplayed()
        capture("checks")
        val expand =
            compose.onAllNodes(
                androidx.compose.ui.test
                    .hasContentDescription("Expand workspace"),
            )
        if (expand.fetchSemanticsNodes().isNotEmpty()) {
            expand[0].performClick()
            capture("expanded")
            compose.onNodeWithContentDescription("Show conversation").performClick()
        }
        compose.onNodeWithContentDescription("Close Checks tab").performClick()
        check(Panel.CHECKS !in model.state.value.openTabs)
        visible(100000)
        compose.onNodeWithContentDescription("Open workspace tab").performClick()
        compose.onNodeWithText("Checks").performClick()
        check(
            model.state.value.openTabs
                .count { it == Panel.CHECKS } == 1,
        )
    }
}
