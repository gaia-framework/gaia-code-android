package com.gaiaframework.code.android.conversation

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.VoiceCheckout
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.agents.TranscriptRequest
import com.gaiaframework.code.android.feature.session.speech.voiceTask
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentInspectorTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val ui get() = model.state.value
    private val inspector get() = model.tasks.agents
    private val current get() = requireNotNull(inspector.state.value)
    private val assignment =
        task.dropLast(1) +
            ""","history":[{"prompt":"Check","activity":{"id":"a","startedAt":"now","status":"completed",
                "agents":[{"id":"one","name":"Design","task":"Inspect","model":"sample",
                "status":"completed","updatedAt":"now","summary":"Retained summary"}]}}]}"""
    private val capabilities =
        """{"version":1,"enabled":true,"canCreate":true,"canReview":true,"model":"sample","models":["sample"],
            "agentEdits":true,"delegationModes":["team","standard"],"targets":[
            {"id":"one","name":"Task","branch":"main","host":"Managed Docker"},
            {"id":"local","name":"Task","branch":"main","host":"Local agent","local":true}]}"""
    private var posted: String? = null

    private suspend fun open(
        page: suspend (Int) -> CodeReply,
        access: String = capabilities,
    ) {
        val service =
            HttpWorkspace { route, body ->
                when (route) {
                    "code/capabilities" -> CodeReply(200, access)
                    "code/sessions" -> {
                        if (body == null) {
                            CodeReply(200, """{"sessions":[$assignment]}""")
                        } else {
                            posted = body
                            CodeReply(202, assignment)
                        }
                    }
                    "code/sessions/demo" -> CodeReply(200, assignment)
                    else -> {
                        check(route.startsWith("code/sessions/demo/agents/one?activity=a"))
                        page(route.substringAfter("&before=", "6").toInt())
                    }
                }
            }
        model.pairing.signIn(service, "local", "demo")
    }

    private fun response(index: Int): CodeReply {
        val before = if (index > 1) ""","before":"${index - 1}"""" else ""
        return CodeReply(200, """{"messages":[{"id":"$index","role":"assistant","text":"Msg $index","at":"now"}]$before}""")
    }

    @Test fun snapshotsStayOrderedAndBoundedInBothDirections() =
        runBlocking {
            open(::response)
            inspector.open("missing")
            assertNull(inspector.state.value)
            inspector.open("a")
            assertEquals("one", current.selectedId)
            inspector.load()
            repeat(5) { inspector.load(TranscriptRequest.EARLIER) }
            assertEquals(listOf("1", "2", "3", "4"), current.messages.map { it.id })
            assertFalse(current.hasEarlier)
            assertTrue(current.hasNewer)
            repeat(2) { inspector.load(TranscriptRequest.NEWER) }
            assertEquals(listOf("3", "4", "5", "6"), current.messages.map { it.id })
            assertTrue(current.hasEarlier)
            assertFalse(current.hasNewer)
            inspector.back()
            assertNull(inspector.state.value)
        }

    @Test fun failedPagePreservesMessagesAndRetriesInPlace() =
        runBlocking {
            var fail = true
            open({ if (fail && it == 5) CodeReply(503, "{}") else response(it) })
            inspector.open("a")
            inspector.load()
            inspector.load(TranscriptRequest.EARLIER)
            assertEquals(TranscriptRequest.EARLIER, current.failed)
            assertEquals("6", current.messages.single().id)
            fail = false
            inspector.load(TranscriptRequest.EARLIER)
            assertEquals(listOf("5", "6"), current.messages.map { it.id })
            assertNull(current.failed)
        }

    @Test fun oldSessionsKeepAssignmentDetailsAndRevocationClearsThem() =
        runBlocking {
            var status = 404
            open({ CodeReply(status, "{}") })
            inspector.open("a")
            inspector.load()
            assertEquals("Retained summary", current.selected?.summary)
            assertTrue(current.unavailable)
            status = 403
            inspector.load()
            assertNull(inspector.state.value)
            assertNull(ui.access)
        }

    @Test fun closingAndReopeningIsolatesLateResponsesForTheSameAgent() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            open({
                started.complete(Unit)
                release.await()
                CodeReply(401, "{}")
            })
            inspector.open("a")
            val loading = launch { inspector.load() }
            withTimeout(5000) { started.await() }
            inspector.close()
            inspector.open("a")
            release.complete(Unit)
            loading.join()
            assertTrue(ui.access != null)
            assertFalse(current.loaded)
            assertNull(current.loading)
        }

    @Test fun localEditsRequireExplicitServerSupportAndAVerifiedVoiceCheckout() =
        runBlocking {
            open(::response, capabilities.dropLast(1) + ""","localAgentEdits":true}""")
            model.tasks.compose()
            model.tasks.draft(requireNotNull(ui.newTask).copy(targetId = "local", delegation = "team"))
            model.tasks.draft(requireNotNull(ui.newTask).copy(agentWorkspace = "isolated"))
            assertTrue(requireNotNull(ui.newTask).agentEdits)
            assertNull(ui.voiceTask(null))
            val task = requireNotNull(ui.voiceTask(VoiceCheckout("base", 0, true)))
            assertTrue(task.agentEdits)
            assertEquals("base", task.expectedBase)
        }

    @Test fun editsRequireSeparateConsentForEachTargetAndDelegationMode() =
        runBlocking {
            open(::response)
            model.tasks.compose()

            fun draft() = requireNotNull(ui.newTask)
            model.tasks.draft(draft().copy(delegation = "team", agentWorkspace = "isolated"))
            assertFalse(draft().agentEdits)
            model.tasks.draft(draft().copy(agentWorkspace = "isolated"))
            assertTrue(ui.voiceTask(null)?.agentEdits == true)
            model.tasks.draft(draft().copy(targetId = "local"))
            assertFalse(draft().agentEdits)
            model.tasks.draft(draft().copy(agentWorkspace = "isolated"))
            assertFalse(draft().agentEdits)
            model.tasks.draft(draft().copy(targetId = "one", delegation = "standard", prompt = "Test"))
            model.tasks.draft(draft().copy(agentWorkspace = "isolated"))
            model.tasks.start()
            withTimeout(5000) { model.state.first { !it.busy } }
            assertTrue(requireNotNull(posted).contains("\"agentEdits\":true"))
            assertTrue(requireNotNull(posted).contains("\"agentWorkspace\":\"isolated\""))
        }

    @Test fun sharedWorkspaceRequiresCapabilityAndPreservesAdviceOnlyAcrossPromptEdits() =
        runBlocking {
            open(::response, capabilities.dropLast(1) + ""","sharedAgentEdits":true}""")
            model.tasks.compose()

            fun draft() = requireNotNull(ui.newTask)
            model.tasks.draft(draft().copy(delegation = "standard"))
            assertEquals("shared", ui.voiceTask(null)?.agentWorkspace)
            model.tasks.draft(draft().copy(agentWorkspace = null))
            model.tasks.draft(draft().copy(prompt = "Advise"))
            assertFalse(draft().agentEdits)
            model.tasks.draft(draft().copy(targetId = "local"))
            assertFalse(draft().agentEdits)
        }
}
