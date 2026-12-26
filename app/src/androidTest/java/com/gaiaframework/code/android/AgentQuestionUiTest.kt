package com.gaiaframework.code.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.HttpConnections
import com.gaiaframework.code.android.core.data.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test

/** Exercise the real Compose workbench against deterministic, in-memory HTTP responses. */
class AgentQuestionUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val model = WorkbenchViewModel(HttpConnections)
    private var version = 1
    private var title = "Check colors"
    private var project = "Website"
    private var assigned = false
    private var pending: String? = "q1"

    private fun current(): String {
        val question = pending?.let { ""","question":{"id":"$it","text":"Choose a color","options":["Blue","Teal"]}""" }.orEmpty()
        val state = if (version == 1) "compacting" else "compacted"
        return """{"id":"demo","title":"$title","repository":"Project","branch":"main","host":"Managed","model":"test",
            "state":"running","version":$version,"updatedAt":"now",
            "compaction":{"state":"$state","at":"2026-12-04T10:00:00Z"}$question}"""
    }

    private fun projects(body: String?): String {
        if (body != null) {
            val action = JSONObject(body)
            check(action.getString("projectId") == "one")
            when (action.getString("action")) {
                "assign" -> {
                    check(action.getString("sessionId") == "demo")
                    assigned = true
                }
                "rename" -> project = action.getString("name")
                else -> error("Unexpected project mutation")
            }
        }
        val items = if (assigned) """{"sessionId":"demo","projectId":"one","pinned":false}""" else ""
        return """{"version":1,"projects":[{"id":"one","name":"$project","pinned":false}],"items":[$items]}"""
    }

    private val service =
        HttpWorkspace { path, body ->
            val data =
                when (path) {
                    "code/capabilities" -> """{"version":1,"enabled":true,"questions":true,"renameSessions":true,"projects":true}"""
                    "code/sessions" -> """{"sessions":[${current()}]}"""
                    "code/projects" -> projects(body)
                    "code/sessions/demo" -> current()
                    "code/sessions/demo/rename" -> {
                        val input = JSONObject(requireNotNull(body))
                        check(input.getString("previousTitle") == title)
                        title = input.getString("title")
                        version++
                        current()
                    }
                    "code/sessions/demo/answer" -> {
                        val input = JSONObject(requireNotNull(body))
                        check(input.getString("questionId") == pending)
                        if (pending == "q1") {
                            check(input.getString("answer") == "Teal")
                            pending = "q2"
                        } else {
                            check(input.getBoolean("skip") && !input.has("answer"))
                            pending = null
                        }
                        version++
                        current()
                    }
                    else -> error("Unexpected request")
                }
            CodeReply(200, data)
        }

    private fun launch(selected: String?) {
        runBlocking { model.pairing.signIn(service, "local", selected) }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }
    }

    @Test fun continueWorkingWhileAnsweringThenSkip() {
        launch("demo")
        compose.onNodeWithText("Compacting context…").assertIsDisplayed()
        compose.onNodeWithText("Reply").performClick()
        compose.onNodeWithText("Teal").performScrollTo().performClick()
        compose.onNodeWithText("Your reply").assertTextContains("Teal")
        compose.onNodeWithText("Later").performClick()
        compose.onNodeWithText("Reply").performClick()
        compose.onNodeWithText("Your reply").assertTextContains("Teal")
        compose.onNodeWithText("Send reply").performClick()
        compose.onNodeWithText("Context automatically compacted").assertIsDisplayed()
        compose.onNodeWithText("Reply").performClick()
        compose.onNodeWithText("Skip").performClick()
        compose.onNodeWithText("Reply").assertDoesNotExist()
        compose.runOnIdle {
            val ui = model.state.value
            check(pending == null && ui.selected?.active == true)
        }
    }

    @Test fun renameSessionAssignProjectAndRenameProject() {
        launch(null)
        compose.onNodeWithContentDescription("Organize session").performScrollTo().performClick()
        compose.onNodeWithText("Rename session").performClick()
        compose.onNodeWithText("Session name").performTextReplacement("Color choices")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Color choices").assertIsDisplayed()
        compose.onNodeWithContentDescription("Organize session").performClick()
        compose.onNodeWithText("Move to project").performClick()
        compose.onNodeWithText("Website").performClick()
        compose.runOnIdle { check(assigned) }
        compose.onNodeWithText("All projects").performScrollTo().performClick()
        compose.onNodeWithText("Website").performClick()
        compose.onNodeWithText("Website").performClick()
        compose.onNodeWithText("Rename project").performClick()
        compose.onNodeWithText("Project name").performTextReplacement("Web app")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Web app").assertIsDisplayed()
    }
}
