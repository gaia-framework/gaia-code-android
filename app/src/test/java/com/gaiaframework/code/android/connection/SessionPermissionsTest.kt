package com.gaiaframework.code.android.connection

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.SessionPermissions
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.conversation.nextPermissions
import com.gaiaframework.code.android.feature.session.conversation.permissionOptions
import com.gaiaframework.code.android.feature.session.conversation.savedPermissions
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionPermissionsTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val ui get() = model.state.value
    private val posts = mutableListOf<JsonObject>()
    private val grant = SessionPermissions(debug = true, autoApprove = true)
    private val flags = """{"debug":true,"autoApprove":true}"""
    private var snapshot = task
    private var allowed = true
    private var conflict = false
    private val api =
        HttpWorkspace { path, body ->
            when {
                body != null -> {
                    posts += Json.parseToJsonElement(body).jsonObject
                    CodeReply(if (conflict) 409 else 200, snapshot)
                }
                path == "code/capabilities" ->
                    CodeReply(
                        200,
                        """{"version":1,"enabled":true,"canCreate":true,"canReview":true,"sessionPermissions":$allowed,
                            "targets":[{"id":"one","name":"Lab","branch":"main","host":"Managed",
                            "agentDebug":true,"autoApproveTools":["code_workspace"]},
                            {"id":"other","name":"Lab","branch":"main","host":"Local","local":true}]}""",
                    )
                path == "code/sessions" -> CodeReply(200, """{"sessions":[$snapshot]}""")
                path == "code/sessions/demo" -> CodeReply(200, snapshot)
                else -> error(path)
            }
        }

    @Test fun startIsScopedToTheSelectedTargetAndPersistsOnManualFollowUps() =
        runTest {
            model.pairing.signIn(api, "local", null)
            model.tasks.compose()
            val draft = requireNotNull(ui.newTask).copy(prompt = "Inspect", permissions = grant)
            model.tasks.draft(draft)
            model.tasks.draft(draft.copy(targetId = "other"))
            assertEquals(SessionPermissions.Off, ui.newTask?.permissions)
            model.tasks.draft(draft)
            assertEquals(SessionPermissions.Off, ui.newTask?.permissions)
            model.tasks.draft(draft)
            snapshot = task.dropLast(1) + ""","permissions":$flags}"""
            model.tasks.start()
            assertEquals(Json.parseToJsonElement(flags), posts.single()["permissions"])
            assertEquals(grant, ui.savedPermissions)
            model.tasks.draft("More")
            model.tasks.task()
            assertEquals(Json.parseToJsonElement(flags), posts.last()["permissions"])
            model.tasks.permissions(true, grant)
            assertFalse(ui.allowDebug)
            model.tasks.permissions(true, SessionPermissions.Off)
            model.tasks.draft("One turn only")
            model.tasks.task()
            assertEquals("true", posts.last()["allowDebug"].toString())
            assertEquals(Json.parseToJsonElement("""{"debug":false,"autoApprove":false}"""), posts.last()["permissions"])
        }

    @Test fun lostCapabilityDiscardsTheDraftGrantAndHidesAuto() =
        runTest {
            model.pairing.signIn(api, "local", "demo")
            model.tasks.permissions(false, grant)
            assertEquals(grant, ui.nextPermissions)
            allowed = false
            model.navigation.refresh()
            assertEquals(SessionPermissions.Off, ui.nextPermissions)
            assertTrue(ui.permissionOptions.tools.isEmpty())
            model.tasks.draft("Continue")
            model.tasks.task()
            assertFalse("permissions" in posts.single())
        }

    @Test fun revokeConflictRefreshesWithoutReplayingOrLosingTheDraft() =
        runTest {
            snapshot = task.dropLast(1) + ""","permissions":$flags}"""
            model.pairing.signIn(api, "local", "demo")
            model.tasks.draft("Keep this")
            model.tasks.revokePermissions("demo", 3)
            assertTrue(posts.isEmpty())
            conflict = true
            snapshot = snapshot.replace("\"version\":4", "\"version\":5")
            model.tasks.revokePermissions("demo", 4)
            assertEquals(1, posts.size)
            assertEquals(5L, ui.selected?.version)
            assertNotNull(ui.error)
            assertEquals("Keep this", ui.taskDraft)
            conflict = false
            snapshot = task.replace("\"version\":4", "\"version\":6")
            model.tasks.revokePermissions("demo", 5)
            assertEquals(2, posts.size)
            assertNull(ui.savedPermissions)
        }
}
