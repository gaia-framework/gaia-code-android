package com.gaiaframework.code.android.connection

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.ToolDecision
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovalTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val ui get() = model.state.value
    private val decisions = mutableListOf<String>()
    private var requestId: String? = "one"
    private var status = 200
    private var supported = true

    private fun detail(): String {
        val request =
            requestId
                ?.let {
                    ""","approval":{"id":"$it","summary":"Review actions","createdAt":"now",
                    "tools":[{"name":"code_workspace","summary":"Run tests","detail":"npm test"}]}"""
                }.orEmpty()
        return task.dropLast(1).replace(""""state":"review"""", """"state":"running"""") + request + "}"
    }

    private val service =
        HttpWorkspace { path, body ->
            when (path) {
                "code/capabilities" -> CodeReply(200, permissions.dropLast(1) + ""","toolApprovals":$supported}""")
                "code/sessions" -> CodeReply(200, """{"sessions":[${detail()}]}""")
                "code/sessions/demo" -> CodeReply(200, detail())
                "code/sessions/demo/approval" -> {
                    decisions += requireNotNull(body)
                    if (status == 200) requestId = null
                    CodeReply(status, detail())
                }
                else -> error(path)
            }
        }

    @Test fun lostAcknowledgementLocksTheDecisionUntilRefreshed() =
        runTest {
            model.pairing.signIn(service, "local", "demo")
            val proposal = requireNotNull(ui.proposal)
            model.tasks.draft("Still here")
            status = 503
            model.tasks.decide(proposal, ToolDecision.APPROVE)
            assertTrue(ui.decisionPending)
            assertFalse(ui.canDecide)
            assertNotNull(ui.error)
            model.tasks.decide(proposal, ToolDecision.REJECT)
            model.navigation.poll()
            assertEquals(1, decisions.size)
            requestId = null
            model.navigation.refresh()
            assertNull(ui.proposal)
            assertFalse(ui.decisionPending)
            assertEquals("Still here", ui.taskDraft)
            assertEquals(1, decisions.size)
        }

    @Test fun conflictRefreshesAndDoesNotApproveTheReplacement() =
        runTest {
            model.pairing.signIn(service, "local", "demo")
            val original = requireNotNull(ui.proposal)
            status = 409
            requestId = "two"
            model.tasks.decide(original, ToolDecision.APPROVE)
            assertEquals("two", ui.proposal?.id)
            assertFalse(ui.decisionPending)
            model.tasks.decide(original, ToolDecision.REJECT)
            model.tasks.decide(original.copy(id = "two", summary = "Other"), ToolDecision.APPROVE)
            assertEquals(1, decisions.size)
            status = 200
            model.tasks.decide(requireNotNull(ui.proposal), ToolDecision.REJECT)
            assertNull(ui.proposal)
            assertEquals(2, decisions.size)
            val expected = Json.parseToJsonElement("""{"approvalId":"two","decision":"reject"}""")
            assertEquals(expected, Json.parseToJsonElement(decisions.last()))
        }

    @Test fun disabledPermissionOrRevocationDisablesTheControls() =
        runTest {
            supported = false
            model.pairing.signIn(service, "local", "demo")
            assertFalse(ui.canDecide)
            assertNull(ui.proposal)
            supported = true
            model.navigation.refresh()
            assertTrue(ui.canDecide)
            status = 403
            model.tasks.decide(requireNotNull(ui.proposal), ToolDecision.REJECT)
            assertNull(ui.access)
            assertNull(ui.selected)
            assertEquals(1, decisions.size)
        }
}
