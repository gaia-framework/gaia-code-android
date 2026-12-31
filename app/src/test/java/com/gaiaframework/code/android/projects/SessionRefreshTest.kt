package com.gaiaframework.code.android.projects

import com.gaiaframework.code.AgentQuestion
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.SessionGroup
import com.gaiaframework.code.ToolApproval
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.projects.SessionFilter
import com.gaiaframework.code.android.feature.session.projects.SessionOverview
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRefreshTest : WorkbenchFixture() {
    private val sibling = task.replace("demo", "other").replace(""""state":"review"""", """"state":"running"""")
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val initial = list(task, sibling)
    private var reads = 0
    private var detail = task
    private var result: suspend () -> CodeReply = { initial }
    private val backend =
        HttpWorkspace { path, _ ->
            when (path) {
                "code/capabilities" -> CodeReply(200, permissions)
                "code/sessions/demo" -> CodeReply(200, detail)
                "code/sessions" -> {
                    reads++
                    result()
                }
                else -> error(path)
            }
        }

    private fun list(vararg sessions: String) = CodeReply(200, """{"sessions":[${sessions.joinToString()}]}""")

    @Test fun sidebarClosesTheOpenDetailWhenItsMembershipIsRemovedOrReassigned() =
        runTest {
            for (next in listOf(list(sibling), list(sibling, task.replace("Lab", "Elsewhere")))) {
                result = { initial }
                model.pairing.signIn(backend, "local", "demo")
                assertEquals(
                    "demo",
                    model.state.value.selected
                        ?.id,
                )
                result = { next }
                model.navigation.pollSidebar()
                val ui = model.state.value
                assertNull(ui.selected)
                assertTrue(ui.sessions.none { it.id == "demo" && it.host == "Lab" })
                assertTrue(ui.sessions.any { it.id == "other" })
                assertTrue(ui.error?.contains("unavailable") == true)
            }
        }

    @Test fun passiveProgressKeepsSelectedRowInPlaceAndExplicitRefreshWins() =
        runTest {
            result = { list(sibling, task) }
            model.pairing.signIn(backend, "local", "demo")
            detail = task.replace(""""version":4""", """"version":5""")
            model.navigation.poll()
            val updated =
                model.state.value.sessions
                    .last()
            assertEquals("demo", updated.id)
            assertEquals(5L, updated.version)

            val pending = CompletableDeferred<CodeReply>()
            result = { pending.await() }
            val poll = launch(start = CoroutineStart.UNDISPATCHED) { model.navigation.pollSidebar() }
            result = { list(detail) }
            model.navigation.refresh()
            assertEquals(3, reads)
            pending.complete(initial)
            poll.join()
            val retained =
                model.state.value.sessions
                    .single()
            assertEquals("demo", retained.id)
        }

    @Test fun backgroundTasksRefreshWithoutReorderingOrReplacingTheOpenTask() =
        runTest {
            model.pairing.signIn(backend, "local", "demo")
            val done = task.replace("demo", "other").replace(""""version":4""", """"version":5""")
            result = { list(done, task.replace(""""version":4""", """"version":12""")) }
            model.navigation.pollSidebar()
            model.navigation.pollSidebar()
            val ui = model.state.value
            assertEquals(listOf("demo", "other"), ui.sessions.map { it.id })
            assertEquals(listOf(4L, 5L), ui.sessions.map { it.version })
            assertEquals(4L, ui.selected?.version)
            assertEquals(2, reads)
        }

    @Test fun searchWhileRefreshingRetainsBothTheTypedQueryAndFreshResults() =
        runTest {
            model.pairing.signIn(backend, "local", null)
            val pending = CompletableDeferred<CodeReply>()
            result = { pending.await() }
            val poll = launch(start = CoroutineStart.UNDISPATCHED) { model.navigation.poll() }
            model.navigation.filter(
                model.state.value.browser
                    .copy(query = "example"),
            )
            model.navigation.filterStatus(SessionFilter.ACTIVE)
            pending.complete(list(task))
            poll.join()
            val ui = model.state.value
            assertEquals("example", ui.browser.query)
            assertEquals(SessionFilter.ACTIVE, ui.sessionFilter)
            assertEquals("demo", ui.sessions.single().id)
        }

    @Test fun failedSidebarRefreshLeavesTheOpenWorkspaceUsableUnlessAccessIsRevoked() =
        runTest {
            model.pairing.signIn(backend, "local", "demo")
            result = { CodeReply(503, "") }
            model.navigation.pollSidebar()
            assertTrue(model.state.value.sidebarStale)
            assertNull(model.state.value.error)
            result = { initial }
            model.navigation.pollSidebar()
            assertFalse(model.state.value.sidebarStale)
            result = { CodeReply(403, "") }
            model.navigation.pollSidebar()
            assertNull(model.state.value.access)
            assertTrue(
                model.state.value.sessions
                    .isEmpty(),
            )
        }

    @Test fun transientManualRefreshFailureKeepsTheLastGoodListAndAutomaticallyRecovers() =
        runTest {
            model.pairing.signIn(backend, "local", null)
            result = { CodeReply(503, "") }
            model.navigation.refresh()
            val interrupted = model.state.value
            assertTrue(interrupted.reconnecting)
            assertNull(interrupted.error)
            assertEquals(2, interrupted.sessions.size)
            result = { list(task) }
            model.navigation.poll()
            assertFalse(model.state.value.reconnecting)
            assertEquals(1, model.state.value.sessions.size)
        }

    @Test fun attentionHonorsPermissionsAndCountsATaskWaitingForTwoDecisionsOnce() {
        val active = CodeSession("task", "Example", "repo", "topic", "host", "m", "running", 2, "now")
        val question = AgentQuestion("q", "Which project?")
        val approval = ToolApproval("a", "Run tests", "now", emptyList())
        val groups =
            listOf(
                SessionGroup("Pinned", listOf(active.copy(question = question, approval = approval))),
                SessionGroup("Project", listOf(active.copy(id = "other", approval = approval))),
                SessionGroup("Done", listOf(active.copy(id = "old", state = "review", approval = approval))),
            )
        val visible = SessionOverview(groups, CodeCapabilities(questions = true), SessionFilter.ATTENTION)
        assertEquals(1, visible.attention)
        assertEquals("Pinned", visible.visible.single().title)
        val all = SessionOverview(groups, CodeCapabilities(questions = true, toolApprovals = true), SessionFilter.ACTIVE)
        assertEquals(2, all.attention)
        assertEquals(2, all.active)
        assertEquals(listOf("Pinned", "Project"), all.visible.map { it.title })
    }
}
