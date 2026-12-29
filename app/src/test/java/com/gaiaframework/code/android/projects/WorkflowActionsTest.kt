package com.gaiaframework.code.android.projects

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WorkflowActionsTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val actions get() = model.tasks.workflows
    private val ui get() = model.state.value
    private val form get() = checkNotNull(ui.workflow)
    private val catalog get() = checkNotNull(ui.catalog)
    private val writes = mutableListOf<String>()
    private var failDelivery = false
    private var revoked = false

    private suspend fun connect() {
        val list =
            listOf("a", "b").map {
                val gate = if (it == "b") ""","requiresPassing":"a"""" else ""
                """{"id":"$it","name":"QA $it","targetId":"one","kind":"checks","prompt":"","revision":"v1"$gate}"""
            }
        val plan = """{"workflow":{"id":"plan","state":"running","steps":[
            {"id":"a","revision":"v1","after":[],"state":"running","taskId":"demo"},
            {"id":"b","revision":"v1","after":["a"],"state":"waiting"}]}}"""
        val service =
            HttpWorkspace { path, body ->
                when (path) {
                    "code/capabilities" ->
                        CodeReply(200, permissions.replace("\"targets\":", """"routines":true,"workflows":${!revoked},"targets":"""))
                    "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                    "code/routines" -> CodeReply(200, """{"routines":$list}""")
                    "code/workflow" ->
                        when {
                            body == null -> CodeReply(200, if (writes.isEmpty()) "{}" else plan)
                            else -> {
                                writes.add(body)
                                when {
                                    body.contains("cancel") -> CodeReply(200, plan.replaceFirst("running", "cancelled"))
                                    failDelivery -> CodeReply(503, "{}")
                                    else -> CodeReply(200, plan)
                                }
                            }
                        }
                    else -> error(path)
                }
            }
        model.pairing.signIn(service, "local", null)
        model.tasks.catalog(true)
        actions.show()
        actions.add(catalog[1])
        assertEquals(0, form.steps.size)
        actions.add(catalog[0])
        actions.add(catalog[1])
        actions.dependency(1, "a")
        assertEquals(setOf("a"), form.steps.last().dependencies)
    }

    @Test fun restoresStatusWithoutSubmittingCommands() =
        runTest {
            connect()
            failDelivery = true
            actions.start()
            assertNotNull(form.pending)
            actions.close()
            actions.show()
            assertEquals("plan", form.current?.id)
            assertEquals(1, writes.size)
            actions.cancel("another")
            assertEquals(1, writes.size)
            actions.cancel("plan")
            assertEquals("cancelled", form.current?.state)
            assertEquals("""{"cancel":"plan"}""", writes.last())
        }

    @Test fun retriesOnlyTheOriginalPlanAfterUncertainDelivery() =
        runTest {
            connect()
            failDelivery = true
            actions.start()
            actions.removeLast()
            actions.start()
            assertEquals(1, writes.size)
            failDelivery = false
            actions.retry()
            assertEquals(2, writes.size)
            assertEquals(writes.first(), writes.last())
            assertNull(form.pending)
        }

    @Test fun lossOfWorkflowAccessBlocksAllWrites() =
        runTest {
            connect()
            revoked = true
            actions.start()
            assertEquals(0, writes.size)
            assertNull(ui.access)
        }
}
