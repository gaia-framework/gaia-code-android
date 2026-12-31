package com.gaiaframework.code.android.conversation

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatWorkspaceTest : WorkbenchFixture() {
    private val access =
        """{"enabled":true,"version":1,"canCreate":true,"canReview":true,"repositoryOptional":true,"sideChat":true,
            "targets":[{"id":"calendar","name":"Calendar","branch":"main","host":"Managed Docker"}]}"""
    private val chat =
        """{"id":"sample","title":"Chat","repository":"Chat","branch":"","host":"GAIA","model":"m","state":"review",
           "targetId":"@chat","chatOnly":true,"suggestedTargetId":"calendar","version":1,"updatedAt":"now"}"""
    private val attached =
        """{"id":"sample","title":"Calendar","repository":"Calendar","branch":"feature/new","host":"Managed Docker","model":"m",
           "state":"running","targetId":"calendar","version":2,"updatedAt":"now"}"""
    private val writes = mutableListOf<JsonObject>()
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val api =
        HttpWorkspace { path, body ->
            when {
                path == "code/capabilities" -> CodeReply(200, access)
                path == "code/sessions" && body == null -> CodeReply(200, """{"sessions":[]}""")
                body != null -> {
                    val command = Json.parseToJsonElement(body).jsonObject
                    writes += command
                    assertEquals(if (writes.size == 1) "code/sessions" else "code/sessions/sample/turns", path)
                    CodeReply(202, if ("targetId" in command) attached else chat)
                }
                else -> error(path)
            }
        }

    @Test
    fun choosingRepositoryIsDeliberateAndOneWay() =
        runTest {
            model.pairing.signIn(api, "local", null)
            val tasks = model.tasks
            tasks.compose()
            val draft = requireNotNull(model.state.value.newTask)
            assertTrue(draft.chatOnly)
            tasks.draft(draft.copy(prompt = "Explain"))
            tasks.start()
            val session = requireNotNull(model.state.value.selected)
            assertEquals(listOf(Panel.TASK), model.state.value.panels)
            tasks.draft("Tell me more")
            tasks.task(session)
            assertFalse(writes.any { "targetId" in it })
            tasks.draft("Apply this")
            tasks.attach(session, "retired")
            assertNull(model.state.value.newTask)
            tasks.attach(session, "calendar")
            assertEquals("Apply this", requireNotNull(model.state.value.newTask).prompt)
            tasks.draft(null)
            assertEquals("Apply this", model.state.value.taskDraft)
            tasks.attach(session, "calendar")
            tasks.start()
            val result = requireNotNull(model.state.value.selected)
            assertEquals("sample", result.id)
            assertEquals("calendar", result.targetId)
            assertEquals("calendar", (writes.last()["targetId"] as JsonPrimitive).content)
            assertEquals(3, writes.size)
            tasks.attach(session, "calendar")
            assertNull(model.state.value.newTask)
        }
}
