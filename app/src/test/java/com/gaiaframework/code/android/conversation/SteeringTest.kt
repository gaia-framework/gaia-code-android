package com.gaiaframework.code.android.conversation

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.conversation.canSteer
import com.gaiaframework.code.android.feature.session.conversation.guidance
import com.gaiaframework.code.android.feature.session.conversation.showsFollowUp
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SteeringTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val ui get() = model.state.value
    private val selected get() = requireNotNull(ui.selected)
    private val ids = mutableListOf<String>()
    private val live =
        task.replace("\"review\",\"version\"", "\"running\",\"attempt\":\"run-1\",\"steerable\":true,\"version\"").dropLast(1)
    private var current = snapshot()

    private fun snapshot(extra: String = "") = live + ""","history":[{"prompt":"Review this"}]$extra}"""

    private fun entry(
        id: String,
        status: String,
    ) = """{"id":"$id","prompt":"Check mobile","status":"$status","at":"2026-12-28T10:00:00Z"}"""

    private suspend fun open(
        enabled: Boolean = true,
        write: (String) -> CodeReply,
    ) {
        val access = permissions.dropLast(1) + ""","steering":$enabled,"questions":true,"toolApprovals":true}"""
        val workspace =
            HttpWorkspace { path, body ->
                when (path) {
                    "code/capabilities" -> CodeReply(200, access)
                    "code/sessions" -> CodeReply(200, """{"sessions":[$current]}""")
                    "code/sessions/demo" -> CodeReply(200, current)
                    "code/sessions/demo/steer" -> {
                        val payload = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                        val id = payload.getValue("requestId").jsonPrimitive.content
                        ids.add(id)
                        write(id)
                    }
                    else -> error("Unexpected call to $path")
                }
            }
        model.pairing.signIn(workspace, "local", "demo")
        model.tasks.draft("Check mobile")
    }

    @Test
    fun steeringPreservesTheQueueAndReconcilesDelivery() =
        runTest {
            val queued = ""","queuedPrompt":"Test later""""
            current = snapshot(queued)
            open { id ->
                current = snapshot(queued + ""","steering":[${entry(id, "pending")}]""")
                CodeReply(202, current)
            }
            assertTrue(ui.showsFollowUp(null))
            assertTrue(ui.canSteer)
            assertFalse(selected.canQueue)
            model.tasks.steer(selected, null)
            assertEquals("", ui.taskDraft)
            assertNull(ui.attemptedSteer)
            assertEquals("Test later", selected.queuedPrompt)
            assertEquals("pending", ui.guidance(0, selected.history.single()).single().status)

            current = snapshot(queued + ""","steering":[${entry(ids.single(), "applied")}]""")
            model.navigation.poll()
            assertEquals("applied", ui.guidance(0, selected.history.single()).single().status)
            assertFalse(model.tasks.recoverGuidance(selected, 0, ids.single(), null))
        }

    @Test
    fun failedWritesRetainDraftAndRetryTheSameRequest() =
        runTest {
            open { if (ids.size == 1) throw IOException() else CodeReply(409, "{}") }
            model.tasks.steer(selected, null)
            assertEquals("Check mobile", ui.taskDraft)
            model.tasks.steer(selected, null)
            assertEquals(2, ids.size)
            assertEquals(ids.first(), ids.last())
            assertEquals("Check mobile", ui.taskDraft)
            assertTrue(ui.error.orEmpty().startsWith("Not delivered"))
        }

    @Test
    fun recoveryFromAnEarlierRunAddsToTheDraftWithoutSendingOrTrustingStaleRows() =
        runTest {
            open { id ->
                current = snapshot(""","steering":[${entry(id, "pending")}]""")
                CodeReply(202, current)
            }
            model.tasks.steer(selected, null)
            val id = ids.single()
            val previous = """{"prompt":"Review this","steering":[${entry(id, "undelivered")}]}"""
            current =
                live.replace("run-1", "run-2") + ""","history":[$previous,{"prompt":"Retry"}]}"""
            model.navigation.poll()
            model.tasks.draft("Existing")
            assertFalse(model.tasks.recoverGuidance(selected, 1, id, null))
            assertFalse(model.tasks.recoverGuidance(selected.copy(host = "Other"), 0, id, null))
            assertTrue(model.tasks.recoverGuidance(selected, 0, id, null))
            assertEquals("Existing\n\nCheck mobile", ui.taskDraft)
            model.tasks.draft("x".repeat(4000))
            assertFalse(model.tasks.recoverGuidance(selected, 0, id, null))
            assertEquals(4000, ui.taskDraft.length)
            assertEquals(1, ids.size)
        }

    @Test
    fun manualRefreshFindsTheExactReceiptAfterNetworkLoss() =
        runTest {
            open { id ->
                current = snapshot(""","steering":[${entry(id, "applied")}]""")
                throw IOException()
            }
            model.tasks.steer(selected, null)
            assertEquals("Check mobile", ui.taskDraft)
            model.navigation.refresh()
            assertEquals("", ui.taskDraft)
            assertEquals(1, ids.size)
        }

    @Test
    fun staleUIAndPendingDecisionsCannotSteer() =
        runTest {
            open { error("No instruction should be sent") }
            model.tasks.steer(selected.copy(attempt = "different"), null)
            model.tasks.steer(selected.copy(host = "Other"), null)
            model.tasks.steer(selected.copy(steerable = false), null)
            current = snapshot(""","question":{"id":"q","text":"Where?","options":["Mobile"]}""")
            model.navigation.poll()
            model.tasks.steer(selected, null)
            assertFalse(ui.showsFollowUp(null))
            assertTrue(ui.showsFollowUp("q"))

            current = snapshot(""","approval":{"id":"x","createdAt":"now","summary":"Review","tools":[]}""")
            model.navigation.poll()
            assertFalse(ui.canSteer)
            model.tasks.steer(selected, null)
            assertTrue(ids.isEmpty())
            assertEquals("Check mobile", ui.taskDraft)
        }

    @Test
    fun missingCapabilityLeavesTraditionalQueueAvailable() =
        runTest {
            open(enabled = false) { error("Steering is disabled") }
            assertFalse(ui.canSteer)
            assertTrue(selected.canQueue)
            assertTrue(ui.showsFollowUp(null))
            model.tasks.steer(selected, null)
            assertTrue(ids.isEmpty())
        }
}
