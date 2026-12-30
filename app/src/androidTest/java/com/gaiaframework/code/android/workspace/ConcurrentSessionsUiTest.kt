package com.gaiaframework.code.android.workspace

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicIntegerArray

class ConcurrentSessionsUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val model = WorkbenchViewModel(HttpConnections)

    @Test fun fiveActiveSessions() = exercise(5)

    @Test fun sixteenActiveSessions() = exercise(16)

    private fun exercise(count: Int) =
        runBlocking {
            val feed = Sessions(count)
            val jobs =
                List(count) { index ->
                    launch(Dispatchers.Default) {
                        while (isActive && !feed.finished.get()) {
                            feed.versions.incrementAndGet(index)
                            delay(150L + index)
                        }
                    }
                }
            try {
                model.pairing.signIn(feed.api, "https://example.invalid", null)
                compose.setContent {
                    val ui = model.state.collectAsState().value
                    AppTheme { Workbench(ui, model) {} }
                }
                switchSessions(count, feed)
                feed.finished.set(true)
                compose.waitUntil(15_000L) {
                    model.state.value.sessions
                        .none { it.active }
                }
                compose.onNodeWithText("Active · 0").assertIsDisplayed()
                compose.onNodeWithText("Show all statuses").performScrollTo().performClick()
                compose.onNodeWithText("Recent · $count").performScrollTo().assertIsDisplayed()
                assertTrue((0 until count).all { feed.versions[it] > 2 })
                assertEquals(setOf(0, 1), feed.readDetails.toSet())
            } finally {
                jobs.forEach { it.cancel() }
            }
        }

    private fun switchSessions(
        count: Int,
        feed: Sessions,
    ) {
        compose.onNodeWithText("Needs you · 1").performClick()
        compose.onNodeWithText("Verify module 2").assertIsDisplayed()
        compose.onNodeWithText("Reply needed").assertIsDisplayed()
        compose.onNodeWithText("Verify module 0").assertDoesNotExist()
        compose.onNodeWithText("Search sessions").performTextInput("feature/2")
        compose.onNodeWithText("Search sessions").performImeAction()
        compose.onNodeWithText("Active · 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNodeWithText("Active · $count").performClick()
        capture("active-$count")
        val start = SystemClock.elapsedRealtime()
        open(0)
        val first = SystemClock.elapsedRealtime()
        val wide = compose.activity.resources.configuration.screenWidthDp >= 800
        if (wide) {
            val before = feed.listReads.get()
            compose.waitUntil(12_000L) { feed.listReads.get() > before }
            capture("workspace-$count")
        } else {
            compose.onNodeWithContentDescription("Back").performClick()
        }
        val second = SystemClock.elapsedRealtime()
        open(1)
        val end = SystemClock.elapsedRealtime()
        Log.i("GaiaSessionQA", "active=$count wide=$wide firstMs=${first - start} secondMs=${end - second} lists=${feed.listReads}")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Active · $count").assertIsDisplayed()
    }

    private fun open(index: Int) {
        compose.onNodeWithText("Verify module $index").performScrollTo().performClick()
        compose.waitUntil(10_000L) {
            model.state.value.selected
                ?.id == "job-$index"
        }
        compose.onNodeWithText("Working…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("conversationShots") != "true") return
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        File(target.cacheDir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Simulate independent workers. Only the open task should generate detail reads. */
    private class Sessions(
        private val count: Int,
    ) {
        val versions = AtomicIntegerArray(count)
        val finished = AtomicBoolean()
        val listReads = AtomicInteger()
        val readDetails = mutableSetOf<Int>()
        val api =
            HttpWorkspace { path, body ->
                check(body == null)
                val response =
                    when (path) {
                        "code/capabilities" -> """{"version":1,"enabled":true,"canReview":true,"questions":true}"""
                        "code/sessions" -> {
                            listReads.incrementAndGet()
                            val rows = (0 until count).joinToString { row(it) }
                            """{"sessions":[$rows]}"""
                        }
                        else -> {
                            check(path.startsWith("code/sessions/job-"))
                            val index = path.substringAfterLast('-').toInt()
                            readDetails.add(index)
                            row(index)
                        }
                    }
                CodeReply(200, response)
            }

        private fun row(index: Int): String {
            val state = if (finished.get()) "review" else "running"
            val pending = if (index == 2 && state == "running") ""","question":{"id":"q","text":"Which tests?"}""" else ""
            return """
                {"id":"job-$index","title":"Verify module $index","repository":"Example","branch":"feature/$index",
                "host":"Managed Docker","model":"Luna","state":"$state","version":${versions[index] + 1},"updatedAt":"now",
                "history":[{"prompt":"Run the checks for module $index."}]$pending}
                """.trimIndent()
        }
    }
}
