package com.gaiaframework.code.android.conversation

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerReasoningTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val ui get() = model.state.value
    private var levels = """{"sample":["low","medium","xhigh"],"other":["high"]}"""
    private val capabilities get() =
        permissions.dropLast(1) +
            ""","canCreate":true,"turnModels":true,"model":"sample",
                "models":["sample","other","legacy"],"reasoningEfforts":$levels}"""
    private val posts = mutableListOf<JsonObject>()
    private var snapshot = task.dropLast(1) + ""","reasoningEffort":"medium"}"""
    private var status = 200
    private val JsonObject.effort get() = getValue("reasoningEffort").jsonPrimitive.content
    private val api =
        HttpWorkspace { path, body ->
            when {
                body != null -> {
                    posts += Json.parseToJsonElement(body).jsonObject
                    CodeReply(202, snapshot)
                }
                path == "code/capabilities" -> CodeReply(200, capabilities)
                path == "code/sessions" -> CodeReply(200, """{"sessions":[$snapshot]}""")
                path == "code/sessions/demo" -> CodeReply(status, snapshot)
                else -> error(path)
            }
        }

    @Test fun selectionSurvivesRefreshButNeverTransfersToAnotherModel() =
        runTest {
            model.pairing.signIn(api, "local", "demo")
            assertEquals("medium", ui.turnEffort)
            model.tasks.chooseReasoning("high")
            assertEquals("medium", ui.turnEffort)
            model.tasks.chooseReasoning("xhigh")
            model.navigation.refresh()
            assertEquals("xhigh", ui.turnEffort)
            model.tasks.chooseModel("other")
            assertNull(ui.turnEffort)
            model.tasks.chooseReasoning("xhigh")
            assertNull(ui.turnEffort)
            model.tasks.chooseReasoning("high")
            model.tasks.draft("Validate")
            model.tasks.task()
            assertEquals("high", posts.single().effort)
            model.tasks.chooseReasoning(null)
            model.navigation.refresh()
            model.tasks.draft("Reset")
            model.tasks.task()
            assertEquals(JsonNull, posts.last().getValue("reasoningEffort"))
        }

    @Test fun createAndQueueUseTheCurrentlyAvailableOptions() =
        runTest {
            model.pairing.signIn(api, "local", null)
            model.tasks.compose()
            model.tasks.draft(requireNotNull(ui.newTask).copy(prompt = "Start", reasoningEffort = "xhigh"))
            model.navigation.refresh()
            model.tasks.start()
            assertEquals("xhigh", posts.single().effort)
            snapshot = snapshot.replace("\"review\",\"version\":4", "\"running\",\"attempt\":\"a\",\"version\":5")
            model.navigation.refresh()
            model.tasks.draft("Next")
            model.tasks.chooseReasoning("low")
            levels = """{"sample":["low"]}"""
            model.navigation.refresh()
            model.tasks.queue("a")
            assertEquals("low", posts.last().effort)
            model.tasks.chooseModel("legacy")
            assertNull(ui.turnEffort)
        }

    @Test fun transientPollFailureKeepsTheDraftAndRecoversWithoutResending() =
        runTest {
            model.pairing.signIn(api, "local", "demo")
            model.tasks.draft("Unsent")
            model.tasks.chooseReasoning("low")
            status = 503
            model.navigation.poll()
            assertTrue(ui.reconnecting)
            assertNull(ui.error)
            status = 200
            snapshot = snapshot.replace("\"version\":4", "\"version\":5")
            model.navigation.poll()
            assertFalse(ui.reconnecting)
            assertEquals(5L, ui.selected?.version)
            assertEquals("Unsent", ui.taskDraft)
            assertEquals("low", ui.turnEffort)
            assertTrue(posts.isEmpty())
        }

    @Test fun foregroundCanRecoverIfTheLastRequestInTheRefreshFails() =
        runTest {
            model.pairing.signIn(api, "local", "demo")
            model.tasks.draft("Continue")
            model.tasks.chooseReasoning("xhigh")
            status = 503
            model.pairing.foreground()
            assertTrue(ui.reconnecting)
            assertNull(ui.error)
            status = 200
            model.navigation.poll()
            assertFalse(ui.reconnecting)
            assertEquals("xhigh", ui.turnEffort)
            assertEquals("Continue", ui.taskDraft)
            assertTrue(posts.isEmpty())
        }
}
