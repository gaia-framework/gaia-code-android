package com.gaiaframework.code.android.review

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCheck
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTarget
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.review.Changes
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.tasks.composer.Start
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PublicationUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun localAgentPublishesOnlyConfirmedSteps() = reviewFlow(local = true)

    @Test
    fun managedDockerPublishesOnlyConfirmedSteps() = reviewFlow(local = false)

    private fun reviewFlow(local: Boolean) {
        val fixture = PublicationFixture(local)
        val studio = WorkbenchViewModel(HttpConnections)
        runBlocking { studio.pairing.signIn(fixture.client, "local", "demo") }
        compose.setContent {
            val ui = studio.state.collectAsState().value
            AppTheme { Changes(ui, studio.review, requireNotNull(ui.selected)) }
        }
        compose.onNodeWithText("Workspace checks").assertIsDisplayed()
        compose.onNodeWithText("Review the changes before committing.").assertDoesNotExist()
        compose.onNodeWithText("Committed locally · bbbbbbbbbbbb").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("GitHub checks").assertDoesNotExist()
        compose.onNodeWithText("Push commit").performScrollTo().performClick()
        compose.onNodeWithText("Confirm push").assertIsEnabled()
        compose.onNodeWithContentDescription("Show full commit ID").performScrollTo().performClick()
        compose.onNodeWithText("b".repeat(40)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(fixture.actions.isEmpty())

        compose.onNodeWithText("Push commit").performScrollTo().performClick()
        compose.onNodeWithText("Confirm push").performClick()
        compose.onNodeWithText("Pushed · bbbbbbbbbbbb").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Open draft pull request").performScrollTo().performClick()
        compose.onNodeWithText("Open draft").assertIsNotEnabled()
        compose.onNodeWithText("Pull request title (up to 200 characters)").performScrollTo().performTextInput("Fix calendar")
        compose.onNodeWithText("Open draft").performClick()
        val request = compose.onNodeWithText("Draft PR #1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Details").assertExists()
        request.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        compose.onNodeWithText("Mark ready for review").assertDoesNotExist()
        compose.onNodeWithText("Open on GitHub").assertDoesNotExist()
        request.performClick()
        request.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        compose.onNodeWithText("Open on GitHub").performScrollTo().assertIsDisplayed()
        assertEquals(listOf("push", "draft"), fixture.actions)
        compose.onNodeWithText("Mark ready for review").performScrollTo().performClick()
        compose.onNodeWithText("Mark ready").performClick()
        compose.onNodeWithText("PR #1 · Ready for review").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Merge pull request").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("push", "draft", "ready"), fixture.actions)
    }

    @Test
    fun taskBranchIsOptionalButCannotBeTheBase() {
        val client =
            HttpWorkspace { path, body ->
                check(body == null)
                when (path) {
                    "code/capabilities" ->
                        CodeReply(
                            200,
                            """{"enabled":true,"version":1,"customBranches":true,"canCreate":true,"models":["model"],"sessionPermissions":true,
                            "targets":[{"id":"target","name":"Calendar","branch":"main","host":"Managed Docker","autoApproveTools":["code_workspace"]},
                             {"id":"laptop","name":"Calendar","branch":"develop","host":"Local Agent · Studio","local":true}]}""",
                        )
                    "code/sessions" -> CodeReply(200, """{"sessions":[]}""")
                    else -> error(path)
                }
            }
        val studio = WorkbenchViewModel(HttpConnections)
        runBlocking { studio.pairing.signIn(client, "local", null) }
        studio.tasks.compose()
        compose.setContent {
            val ui = studio.state.collectAsState().value
            AppTheme { Start(requireNotNull(ui.access), studio.tasks, requireNotNull(ui.newTask)) }
        }
        compose.onNodeWithText("Instructions").performScrollTo().performTextInput("Review calendar")
        compose.onNodeWithText("Start").assertIsEnabled()
        val field = compose.onNodeWithText("Task branch (optional)")
        field.assertDoesNotExist()
        compose.onNodeWithText("Task branch · Automatic").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Base main").assertExists()
        compose.onNodeWithText("Permissions").performScrollTo().performClick()
        compose.onNodeWithText("Auto").performScrollTo().performClick()
        compose.onNodeWithText("Apply").performClick()
        val settings = compose.onNodeWithContentDescription("More settings")
        settings.performScrollTo().performClick()
        compose.onNodeWithText("Base main").assertDoesNotExist()
        field.performScrollTo().performTextInput("main")
        compose.onNodeWithText("Start").assertIsNotEnabled()
        field.performTextReplacement("feature/calendar")
        field.performImeAction()
        field.assertIsNotFocused()
        compose.onNodeWithText("Start").assertIsEnabled()
        settings.performScrollTo().performClick()
        field.assertDoesNotExist()
        compose.onNodeWithText("Task branch · feature/calendar").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Choose repository").performScrollTo().performClick()
        compose.onNodeWithText("Local Agent · Studio").performScrollTo().performClick()
        compose.onNodeWithText("Base develop").assertExists()
        compose.onNodeWithText("Task branch · Automatic").assertExists()
        compose.onNodeWithText("Permissions").assertDoesNotExist()
        val task = requireNotNull(studio.state.value.newTask)
        assertTrue(task.requestedBranch == null && !task.permissions.autoApprove)
        settings.performScrollTo().performClick()
        field.performScrollTo().performTextInput("fix/calendar")
        compose.onNodeWithContentDescription("Use automatic branch").performScrollTo().performClick()
        assertTrue(requireNotNull(studio.state.value.newTask).requestedBranch == null)
    }

    @Test
    fun chatKeepsPublicationActionsInTheChangeReview() {
        val fixture = PublicationFixture(local = true, draft = true)
        val studio = WorkbenchViewModel(HttpConnections)
        runBlocking { studio.pairing.signIn(fixture.client, "local", "demo") }
        compose.setContent {
            val ui = studio.state.collectAsState().value
            AppTheme { Workbench(ui, studio) {} }
        }
        compose.onNodeWithText("Mark ready for review").assertDoesNotExist()
        compose.onNodeWithText("Draft PR #1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("0 changed files").performScrollTo().performClick()
        compose.onNodeWithText("Draft PR #1").performScrollTo().performClick()
        compose.onNodeWithText("Mark ready for review").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(fixture.actions.isEmpty())
        compose.onNodeWithText("Mark ready for review").performScrollTo().performClick()
        compose.onNodeWithText("Mark ready").performClick()
        compose.onNodeWithText("PR #1 · Ready for review").performScrollTo().performClick()
        compose.onNodeWithText("Merge pull request").assertDoesNotExist()
        assertEquals(listOf("ready"), fixture.actions)
    }

    @Test
    fun aReviewNoteStaysWithTheTask() {
        val fixture = PublicationFixture(local = false, draft = true)
        val studio = WorkbenchViewModel(HttpConnections)
        runBlocking { studio.pairing.signIn(fixture.client, "local", "demo") }
        compose.setContent {
            val ui = studio.state.collectAsState().value
            AppTheme { Changes(ui, studio.review, requireNotNull(ui.selected)) }
        }
        compose.onNodeWithText("Add note").performScrollTo().performClick()
        compose.onNodeWithText("Saved with this task in GAIA.", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Save note").assertIsNotEnabled()
        compose.onNodeWithText("Note").performScrollTo().performTextInput("Check daylight saving time.")
        compose.onNodeWithText("Save note").performClick()
        compose.onNodeWithText("Task notes").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Check daylight saving time.").performScrollTo().assertIsDisplayed()
        assertEquals(listOf("comment"), fixture.actions)
    }

    @Test
    fun mergeRequiresTheExactBranchAndStopsOnRefresh() {
        val target = CodeTarget("target", "Calendar", "main", "Local Agent · Desk", local = true)
        val access = CodeCapabilities(true, 1, canReview = true, actions = setOf("merge"), targets = listOf(target))
        val task =
            CodeSession(
                "id",
                "Task",
                target.name,
                "feature/calendar",
                target.host,
                "model",
                "review",
                7,
                "today",
                review = CodeReview("revision", "", checks = listOf(CodeCheck("unit", "passed"))),
                targetId = target.id,
                github = true,
                destination = "owner/calendar",
                commitSha = "a".repeat(40),
                pushed = "a".repeat(40),
                commitRevision = "revision",
                githubActions = setOf("merge"),
                pullRequest = "https://github.com/owner/calendar/pull/1",
                pullRequestReady = true,
            )
        val state = mutableStateOf(WorkbenchState(selected = task, access = access))
        val studio = WorkbenchViewModel(HttpConnections)
        compose.setContent {
            AppTheme { Changes(state.value, studio.review, requireNotNull(state.value.selected)) }
        }
        compose.onNodeWithText("PR #1 · Ready for review").performScrollTo().performClick()
        compose.onNodeWithText("Merge pull request").performScrollTo().performClick()
        compose.onNodeWithText("This will update main. Type feature/calendar to confirm.").performScrollTo().assertIsDisplayed()
        val field = compose.onNodeWithText("Task branch")
        field.performScrollTo().performTextInput("main")
        compose.onNodeWithText("Confirm merge").assertIsNotEnabled()
        field.performTextReplacement(task.branch)
        compose.onNodeWithText("Confirm merge").assertIsEnabled()
        compose.runOnIdle { state.value = state.value.copy(selected = task.copy(version = 8)) }
        compose.onNodeWithText("Confirm merge").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Confirm merge").assertDoesNotExist()
    }
}

/** In-memory HTTP boundary. Tests never contact an external repository. */
private class PublicationFixture(
    local: Boolean,
    draft: Boolean = false,
) {
    private val host = if (local) "Local Agent · Laptop" else "Managed Docker"
    private val capabilities = """{"version":1,"enabled":true,"canReview":true,"interactive":true,
        "actions":["comment","push","draft","ready","merge"],
        "targets":[{"id":"target","name":"Calendar","host":"$host","branch":"main","local":$local}]}"""
    private val sha = "b".repeat(40)
    private val session =
        JSONObject(
            """{"id":"demo","title":"Task","repository":"Calendar","branch":"feature/dates","host":"$host",
            "model":"one","state":"review","version":5,"updatedAt":"now","targetId":"target","github":true,
            "destination":"github.com/owner/calendar / feature/dates → main","commitSha":"$sha","commitRevision":"revision",
            "githubActions":["push","draft","ready","merge"],
            "review":{"revision":"revision","diff":"","checks":[{"name":"unit","status":"passed"}]}}""",
        )

    init {
        if (draft) session.put("pushed", sha).put("pullRequest", "https://github.com/owner/calendar/pull/1")
    }

    val actions = mutableListOf<String>()
    val client =
        HttpWorkspace { path, body ->
            when (path) {
                "code/capabilities" -> CodeReply(200, capabilities)
                "code/sessions" -> CodeReply(200, """{"sessions":[$session]}""")
                "code/sessions/demo" -> CodeReply(200, session.toString())
                "code/sessions/demo/actions" -> submit(JSONObject(requireNotNull(body)))
                else -> error(path)
            }
        }

    private fun submit(payload: JSONObject): CodeReply {
        val action = payload.getString("action")
        assertEquals("revision", payload.getString("revision"))
        assertEquals(5 + actions.size, payload.getInt("version"))
        when (action) {
            "comment" -> {
                val body = payload.getString("body")
                assertEquals("Check daylight saving time.", body)
                session.append("comments", JSONObject().put("revision", "revision").put("body", body))
            }
            "push" -> session.put("pushed", sha)
            "draft" -> {
                assertEquals("Fix calendar", payload.getString("body"))
                session.put("pullRequest", "https://github.com/owner/calendar/pull/1")
            }
            "ready" -> session.put("pullRequestReady", true)
            else -> error(action)
        }
        actions += action
        session.put("version", 5 + actions.size)
        return CodeReply(200, session.toString())
    }
}
