package com.gaiaframework.code.android.projects

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LinkedTasksUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val writes = mutableListOf<Pair<String, String>>()
    private var withPullRequests = false

    private fun row(
        id: String,
        version: Int = 1,
    ) = """{"id":"$id","title":"Review $id","repository":"repo-$id","branch":"topic","host":"Lab","targetId":"$id",
        ${if (withPullRequests) publication(id) else ""}
        "model":"first","state":"review","version":$version,"updatedAt":"now","history":[{"prompt":"private","summary":"summary $id"}],
        "review":{"revision":"rev-$id","diff":"private-diff","files":[{"path":"main.kt","status":"modified"}],
        "checks":[{"name":"Build $id","status":"passed","output":"OK $id"}]}}"""

    private fun publication(id: String): String {
        val number = if (id == "a") 17 else 24
        return """"github":true,"destination":"github.com/team/repo-$id / topic → main","pushed":"${id.repeat(40)}",
            "pullRequest":"https://github.com/team/repo-$id/pull/$number","""
    }

    private fun compare(
        saved: Boolean = false,
        batches: Boolean = false,
    ) {
        val model = WorkbenchViewModel(HttpConnections)
        val access = """{"enabled":true,"version":1,"canReview":true,"canCreate":true,"projects":true,"actions":["rerun"],
            "turnModels":true,"models":["first","second"],"linkedChecks":$saved,"checkBatches":$batches,"reasoningEfforts":{"second":["high"]},
            "targets":[{"id":"a","name":"A","host":"Lab","branch":"topic","agentDebug":true},
            {"id":"b","name":"B","host":"Lab","branch":"topic"}]}"""
        val pair = """{"version":2,"projects":[],"items":[],"linkedChecks":[
            {"sessionId":"a","revision":"previous","version":1,"requestId":"original-a"},
            {"sessionId":"b","revision":"rev-b","version":1,"requestId":"original-b"}]}"""
        val service =
            HttpWorkspace { path, body ->
                val id = path.substringAfter("code/sessions/").substringBefore("/")
                when {
                    body != null -> {
                        writes.add(path to body)
                        if (!saved && path.endsWith("b/actions") && writes.count { it.first == path } == 1) {
                            CodeReply(503, "{}")
                        } else {
                            CodeReply(202, row(id, 2))
                        }
                    }
                    path == "code/capabilities" -> CodeReply(200, access)
                    path == "code/projects" && saved -> CodeReply(200, pair)
                    path == "code/projects" -> CodeReply(200, """{"version":1,"projects":[],"items":[]}""")
                    path == "code/sessions" -> CodeReply(200, """{"sessions":[${row("a")},${row("b")}]}""")
                    id in setOf("a", "b") -> CodeReply(200, row(id))
                    else -> error(path)
                }
            }
        runBlocking { model.pairing.signIn(service, "local", "a") }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }
        compose.onNodeWithContentDescription("Linked tasks").performClick()
        if (saved) {
            tap("Open last check pair")
        } else {
            tap("Task 2 · Choose a task")
            linked("Review b").performClick()
        }
        linked("repo-a").assertExists()
        linked("repo-b").assertExists()
    }

    private fun linked(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    private fun tap(text: String) = linked(text).performScrollTo().performClick()

    private fun awaitAcceptance() {
        val result = hasText("Accepted. Refresh to check progress.") and hasAnyAncestor(isDialog())
        compose.waitUntil(timeoutMillis = 5000) { compose.onAllNodes(result).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(result).assertExists()
    }

    @Test fun groupSelectionRequiresTwoReviewsAndDoesNotSubmitOnToggle() {
        compare(batches = true)
        tap("Check a group of tasks")
        tap("repo-a · Review a")
        linked("Run selected checks (1)").assertIsNotEnabled()
        tap("repo-b · Review b")
        linked("Run selected checks (2)").assertIsEnabled()
        assertTrue(writes.isEmpty())
    }

    @Test fun pullRequestsExpandIndependentlyWithoutSendingAnything() {
        withPullRequests = true
        compare()
        tap("Draft PR #17")
        linked("Last push · aaaaaaaaaaaa").assertExists()
        linked("Last push · bbbbbbbbbbbb").assertDoesNotExist()
        tap("Draft PR #24")
        linked("Last push · bbbbbbbbbbbb").assertExists()
        tap("Draft PR #17")
        linked("Last push · aaaaaaaaaaaa").assertDoesNotExist()
        linked("Last push · bbbbbbbbbbbb").assertExists()
        linked("Mark ready for review").assertDoesNotExist()
        assertTrue(writes.isEmpty())
    }

    @Test fun resumeOnlyMatchingReview() {
        compare(saved = true)
        tap("Resume pending checks (1)")
        awaitAcceptance()
        val (path, body) = writes.single()
        assertEquals("code/sessions/b/actions", path)
        assertTrue(body.contains("original-b"))
    }

    @Test fun editAndConfirmOneDestination() {
        compare()
        tap("+ Passed · Build b")
        linked("OK b").assertExists()
        compose.onAllNodes(hasText("Prepare handoff here") and hasAnyAncestor(isDialog()))[0].performScrollTo().performClick()
        linked("Send handoff").assertIsNotEnabled()
        tap("Insert other task’s summary")
        linked("summary b").performScrollTo().performTextReplacement("approved text")
        // The keyboard can still be animating after editing the handoff. Target its
        // model control directly so moving layout bounds cannot redirect a tap.
        linked("Model · first")
            .performScrollTo()
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5000) {
            compose.onAllNodes(hasText("Search models")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Search models").performTextReplacement("sec")
        compose.onNodeWithText("first").assertDoesNotExist()
        compose.onNodeWithText("second").performClick()
        compose.onNodeWithText("High").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Model, second").assertExists()
        tap("Permissions")
        compose.onNodeWithText("Allow this turn").performClick()
        linked("Debug on").performScrollTo().assertIsDisplayed()
        linked("Send handoff")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        awaitAcceptance()
        val (path, body) = writes.single()
        assertEquals("code/sessions/a/turns", path)
        assertEquals("high", org.json.JSONObject(body).getString("reasoningEffort"))
        assertTrue(org.json.JSONObject(body).getBoolean("allowDebug"))
        assertTrue(body.contains("approved text") && body.contains("second"))
        assertFalse(body.contains("private") || body.contains("summary"))
    }

    @Test fun retryOnlyTheUnconfirmedCheck() {
        compare()
        tap("Rerun both checks")
        awaitAcceptance()
        linked("Rerun both checks").assertIsNotEnabled()
        tap("Retry request")
        compose.waitForIdle()
        assertEquals(1, writes.count { it.first.endsWith("a/actions") })
        val retried = writes.filter { it.first.endsWith("b/actions") }
        assertEquals(2, retried.size)
        assertEquals(retried.first(), retried.last())
    }
}
