package com.gaiaframework.code.android.projects

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SessionIndexUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun session(
        id: String,
        title: String,
        state: String,
    ) = """{"id":"$id","title":"$title","repository":"Planner","branch":"main","host":"Lab",
        "model":"sample","state":"$state","version":2,"updatedAt":"now"}"""

    private fun showSessions() {
        val model = WorkbenchViewModel(HttpConnections)
        val rows = listOf(session("abc123", "Adjust dates", "review"), session("def456", "Fix reminders", "blocked"))
        val service =
            HttpWorkspace { path, body ->
                check(body == null)
                when (path) {
                    "code/capabilities" -> CodeReply(200, """{"enabled":true,"version":1,"canReview":true,"projects":true}""")
                    "code/projects" ->
                        CodeReply(
                            200,
                            """{"version":1,"projects":[{"id":"one","name":"Calendar","pinned":true}],
                                "items":[{"sessionId":"abc123","projectId":"one","pinned":false},{"sessionId":"def456","pinned":true}]}""",
                        )
                    "code/sessions" -> CodeReply(200, """{"sessions":[${rows.joinToString()}]}""")
                    else -> error(path)
                }
            }
        runBlocking { model.pairing.signIn(service, "local", null) }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    @Test fun archivedBlockerRemainsRestorableAcrossRefreshAndAttentionFilter() {
        val model = WorkbenchViewModel(HttpConnections)
        val rows = listOf(session("one", "Fix reminders", "blocked"), session("two", "Change dates", "review"))
        var archived = false
        var version = 1
        val service =
            HttpWorkspace { path, body ->
                when (path) {
                    "code/capabilities" ->
                        CodeReply(
                            200,
                            """{"enabled":true,"version":1,"canReview":true,"projects":true,"archive":true}""",
                        )
                    "code/sessions" -> CodeReply(200, """{"sessions":[${rows.joinToString()}]}""")
                    "code/projects" -> {
                        if (body != null) {
                            val change = JSONObject(body)
                            assertEquals("one", change.getString("sessionId"))
                            assertEquals(version++, change.getInt("version"))
                            archived = change.getBoolean("archived")
                        }
                        val item = if (archived) """{"sessionId":"one","pinned":true,"archivedVersion":2}""" else ""
                        CodeReply(200, """{"version":$version,"projects":[],"items":[$item]}""")
                    }
                    else -> error(path)
                }
            }
        runBlocking { model.pairing.signIn(service, "local", null) }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }
        tap("Needs you · 1")
        compose.onNodeWithContentDescription("Organize session").performScrollTo().performClick()
        compose.onNodeWithText("Archive session").performClick()
        compose.onNodeWithText("Needs you · 0").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { model.navigation.refresh() }
        compose.onNodeWithText("All sessions · 1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Fix reminders").assertDoesNotExist()
        tap("Archived · 1")
        compose.onNodeWithText("Fix reminders").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Organize session").performScrollTo().performClick()
        compose.onNodeWithText("Restore session").performClick()
        tap("Archived · 0")
        compose.onNodeWithText("All sessions · 2").performScrollTo().assertIsDisplayed()
        tap("Needs you · 1")
        compose.onNodeWithText("Fix reminders").performScrollTo().assertIsDisplayed()
        assertEquals(3, version)
    }

    @Test fun pinAttentionAndProjectSearchKeepOneEntryPerSession() {
        showSessions()
        compose.onNodeWithText("Recent · 2").performScrollTo().assertIsDisplayed()
        tap("Pinned · 1")
        compose.onNodeWithText("Fix reminders").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Adjust dates").assertDoesNotExist()
        tap("Needs you · 1")
        compose.onNodeWithText("Blocked").performScrollTo().assertIsDisplayed()
        tap("Needs you · 1")

        for (query in listOf("#abc", "calendar")) {
            compose.onNodeWithText("Search sessions").performScrollTo().performTextReplacement(query)
            compose.onNodeWithText("Search sessions").performImeAction()
            compose.onNodeWithText("Adjust dates").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Fix reminders").assertDoesNotExist()
            compose.onNodeWithContentDescription("Clear search").performScrollTo().performClick()
        }
        tap("All projects")
        compose.onNodeWithText("Pinned · Calendar").performClick()
        compose.onNodeWithText("Pinned project · Calendar · 1").performScrollTo().assertIsDisplayed()
        tap("Calendar")
        compose.onNodeWithText("All projects").performClick()
        compose.onNodeWithText("Recent · 2").performScrollTo().assertIsDisplayed()
    }
}
