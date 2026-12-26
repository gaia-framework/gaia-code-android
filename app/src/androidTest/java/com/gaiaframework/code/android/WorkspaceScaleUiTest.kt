package com.gaiaframework.code.android

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.HttpConnections
import com.gaiaframework.code.android.core.data.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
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

    private fun page(start: Int): String {
        val entries =
            (start until start + 40).joinToString { index ->
                """{"prompt":"Review item ${index + 1}","summary":"Checked the URL and matching test."}"""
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
        val label = "Review item $turn"
        compose.waitUntil(6000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(label).assertIsDisplayed()
    }

    @Test fun opensLatestJumpsAndCanScrollAcrossPageBoundaries() {
        open()
        visible(100000)
        check(requests.isEmpty())
        capture("latest")
        compose.onNodeWithContentDescription("Jump to turn").performClick()
        compose.onNodeWithText("Turn number").performTextReplacement("50000")
        compose.onNodeWithText("Go").performClick()
        visible(50000)
        check(49960 in requests)
        capture("middle")
        compose.onNodeWithText("Changes").performClick()
        compose.onNodeWithText("Task").performClick()
        visible(50000)
        compose.onNodeWithTag("conversation-turns").performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithTag("conversation-turns").performTouchInput { swipeDown() }
        compose.waitForIdle()
        for (row in listOf(49990, 50001, 50016, 50040, 50042, 49939, 100, 50000)) {
            compose.onNodeWithTag("conversation-turns").performScrollToIndex(row)
            visible(row)
        }
        compose.onNodeWithContentDescription("First turn").performClick()
        visible(1)
        capture("first")
        compose.onNodeWithContentDescription("Latest turn").performClick()
        visible(100000)
        check(requests.size < 32 && requests.all { it in 0 until 99960 })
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
