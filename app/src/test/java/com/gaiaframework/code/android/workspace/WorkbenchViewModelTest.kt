package com.gaiaframework.code.android.workspace

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.NewTask
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.projects.SessionFilter
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkbenchViewModelTest : WorkbenchFixture() {
    @Test fun lostStartResponseSurvivesRefreshAndOnlyExplicitRetryReusesTheRequest() =
        runTest {
            val caps = permissions.dropLast(1) + ""","canCreate":true,"model":"sample","models":["sample","second"]}"""
            val posts = mutableListOf<String>()
            val model = WorkbenchViewModel(HttpConnections)
            val backend =
                HttpWorkspace { path, body ->
                    when (path) {
                        "code/capabilities" -> CodeReply(200, caps)
                        "code/sessions" -> {
                            if (body == null) {
                                CodeReply(200, """{"sessions":[]}""")
                            } else {
                                posts += body
                                if (posts.size == 1) throw java.io.IOException()
                                CodeReply(200, task)
                            }
                        }
                        else -> error(path)
                    }
                }
            model.pairing.signIn(backend, "local", null)
            val filter = SessionBrowser(query = "other", archived = true)
            model.navigation.filter(filter)
            model.navigation.filterStatus(SessionFilter.ATTENTION)
            model.tasks.compose()
            model.tasks.draft(NewTask("one", "sample", "  Keep this  "))
            model.tasks.start()
            assertNotNull(model.state.value.error)
            assertEquals(filter, model.state.value.browser)
            assertEquals(SessionFilter.ATTENTION, model.state.value.sessionFilter)
            model.navigation.refresh()
            model.navigation.poll()
            val draft = requireNotNull(model.state.value.newTask)
            assertEquals("  Keep this  ", draft.prompt)
            assertNotNull(draft.retry)
            assertNull(draft.copy(prompt = "Different").retry)
            assertNull(draft.copy(model = "second").retry)
            assertNull(draft.copy(targetId = "elsewhere").retry)
            assertEquals(1, posts.size)
            model.tasks.start()
            model.tasks.start()
            assertEquals(2, posts.size)
            assertEquals(SessionBrowser(), model.state.value.browser)
            assertEquals(SessionFilter.ALL, model.state.value.sessionFilter)
            assertEquals(posts.first(), posts.last())
            assertNull(model.state.value.newTask)
            assertEquals(
                "demo",
                model.state.value.selected
                    ?.id,
            )
        }

    @Test fun followUpRetryKeepsRequestIdAndNeverReplaysOnRefresh() =
        runTest {
            val posts = mutableListOf<String>()
            val model = WorkbenchViewModel(HttpConnections)
            val backend =
                service { path, body ->
                    assertEquals("code/sessions/demo/turns", path)
                    posts += requireNotNull(body)
                    if (posts.size == 1) CodeReply(503, "") else CodeReply(200, task)
                }
            model.pairing.signIn(backend, "local", "demo")
            model.tasks.draft("Next")
            model.tasks.task()
            model.navigation.refresh()
            assertEquals("Next", model.state.value.taskDraft)
            assertEquals(1, posts.size)
            model.tasks.task()
            assertEquals(2, posts.size)
            assertEquals(posts.first(), posts.last())
            assertEquals("", model.state.value.taskDraft)
        }

    @Test fun idleRevocationClearsDraftAndListEvenAfterAnOutage() =
        runTest {
            val model = WorkbenchViewModel(HttpConnections)
            var status = 200
            val backend =
                HttpWorkspace { path, body ->
                    assertNull(body)
                    when (path) {
                        "code/capabilities" -> CodeReply(status, permissions)
                        "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                        else -> error(path)
                    }
                }
            model.pairing.signIn(backend, "local", null)
            model.tasks.draft(NewTask("one", null, "private"))
            status = 503
            model.navigation.poll()
            assertEquals(
                "private",
                model.state.value.newTask
                    ?.prompt,
            )
            assertTrue(model.state.value.reconnecting)
            assertNull(model.state.value.error)
            status = 401
            model.navigation.poll()
            assertNull(model.state.value.access)
            assertNull(model.state.value.newTask)
            assertTrue(
                model.state.value.sessions
                    .isEmpty(),
            )
        }

    @Test fun filtersAndDraftSurviveRefreshAndRestoreOnlyConfirmedModel() =
        runTest {
            val models = """"turnModels":true,"models":["sample","second"]"""
            val caps = permissions.dropLast(1) + "," + models + "}"
            var read = task
            val commands = mutableListOf<String>()
            val service =
                HttpWorkspace { path, body ->
                    when (path) {
                        "code/capabilities" -> CodeReply(200, caps)
                        "code/sessions" -> CodeReply(200, """{"sessions":[$read]}""")
                        "code/sessions/demo" -> CodeReply(200, read)
                        "code/sessions/demo/turns" -> {
                            commands += requireNotNull(body)
                            read = read.replace("sample", "second").replace("version\":4", "version\":5")
                            CodeReply(202, read)
                        }
                        else -> error(path)
                    }
                }
            val model = WorkbenchViewModel(HttpConnections)
            model.pairing.signIn(service, "local", "demo")
            model.navigation.filter(com.gaiaframework.code.SessionBrowser("Example"))
            model.tasks.chooseModel("second")
            model.tasks.draft("Next")
            model.navigation.refresh()
            assertEquals("second", model.state.value.turnModel)
            assertEquals("Next", model.state.value.taskDraft)
            model.tasks.task()
            assertEquals(
                "second",
                model.state.value.selected
                    ?.model,
            )
            assertTrue(commands.single().contains(""""model":"second""""))
            assertNull(model.state.value.turnModel)
            model.tasks.draft("Again")
            model.tasks.task()
            assertTrue(!commands.last().contains("model"))
            model.navigation.selectId(null)
            assertEquals("Example", model.state.value.browser.query)
            model.navigation.selectId("demo")
            assertEquals(
                "second",
                model.state.value.selected
                    ?.model,
            )
        }
}
