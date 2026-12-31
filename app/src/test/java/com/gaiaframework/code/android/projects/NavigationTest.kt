package com.gaiaframework.code.android.projects

import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeHandoff
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationTest : WorkbenchFixture() {
    @Test fun savedSelectionSkipsArchivedTasksBeforeFetchingDetails() =
        runTest {
            val model = WorkbenchViewModel(HttpConnections)
            val access = permissions.dropLast(1) + ""","archive":true,"projects":true}"""
            val item = """{"sessionId":"demo","pinned":false,"archivedVersion":4}"""
            val backend =
                HttpWorkspace { path, _ ->
                    when (path) {
                        "code/capabilities" -> CodeReply(200, access)
                        "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                        "code/projects" -> CodeReply(200, """{"projects":[],"items":[$item],"version":3}""")
                        else -> error("Archived session should not be opened")
                    }
                }
            model.pairing.signIn(backend, "local", "demo")
            assertNull(model.state.value.selected)
            assertEquals(1, model.state.value.sessions.size)
        }

    @Test fun staleOrRemovedSavedTaskLeavesThePairingUsable() =
        runTest {
            val stale = task.replace(""""version":4""", """"version":3""")
            for (result in listOf(CodeReply(200, stale), CodeReply(404, ""))) {
                val model = WorkbenchViewModel(HttpConnections)
                var detail = result
                val backend =
                    HttpWorkspace { path, _ ->
                        when (path) {
                            "code/capabilities" -> CodeReply(200, permissions)
                            "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                            "code/sessions/demo" -> detail
                            else -> error(path)
                        }
                    }
                model.pairing.signIn(backend, "local", "demo")
                val restored = model.state.value
                assertNull(restored.selected)
                assertEquals(4L, restored.sessions.single().version)
                detail = CodeReply(200, task)
                model.navigation.selectId("demo")
                val selected = model.state.value.selected
                assertEquals("demo", selected?.id)
            }
        }

    @Test fun lateRevocationFromAPollOnlyClearsItsOwnPairing() =
        runTest {
            for (reconnect in listOf(false, true)) {
                val model = WorkbenchViewModel(HttpConnections)
                val reply = CompletableDeferred<CodeReply>()
                var polling = false
                val backend =
                    HttpWorkspace { path, _ ->
                        when (path) {
                            "code/capabilities" -> CodeReply(200, permissions)
                            "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                            "code/sessions/demo" -> if (polling) reply.await() else CodeReply(200, task)
                            "code/logout" -> CodeReply(204, "")
                            else -> error(path)
                        }
                    }
                model.pairing.signIn(backend, "local", "demo")
                polling = true
                val poll = launch(start = CoroutineStart.UNDISPATCHED) { model.navigation.poll() }
                model.navigation.selectId(null)
                if (reconnect) {
                    model.pairing.disconnect()
                    model.pairing.signIn(service { _, _ -> error("Unexpected request") }, "local", null)
                }
                reply.complete(CodeReply(401, ""))
                poll.join()
                val after = model.state.value
                assertEquals(reconnect, after.access != null)
                assertEquals(reconnect, after.sessions.isNotEmpty())
            }
        }

    @Test fun staleDetailCannotConsumeAnUnsentDraft() =
        runTest {
            val model = WorkbenchViewModel(HttpConnections)
            var detail = task
            val backend =
                HttpWorkspace { path, _ ->
                    when (path) {
                        "code/capabilities" -> CodeReply(200, permissions)
                        "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                        "code/sessions/demo" -> CodeReply(200, detail)
                        else -> error(path)
                    }
                }
            model.pairing.signIn(backend, "local", "demo")
            model.tasks.draft("Keep this text")
            model.navigation.selectId(null)
            detail = task.replace(""""version":4""", """"version":3""")
            model.navigation.selectId("demo")
            assertNull(model.state.value.selected)
            detail = task
            model.navigation.selectId("demo")
            assertEquals("Keep this text", model.state.value.taskDraft)
        }

    @Test fun archiveFromLaterPageCanBeRestoredWithoutChangingTheTask() =
        runTest {
            val model = WorkbenchViewModel(HttpConnections)
            val mock =
                HttpWorkspace { path, body ->
                    when (path) {
                        "code/capabilities" ->
                            CodeReply(
                                200,
                                """{"enabled":true,"version":1,"canReview":true,"archive":true,"projects":true}""",
                            )
                        "code/sessions" -> CodeReply(200, """{"sessions":[],"next":"second"}""")
                        "code/sessions?cursor=second" -> CodeReply(200, """{"sessions":[$task]}""")
                        "code/sessions/demo" -> CodeReply(200, task)
                        "code/projects" -> {
                            val item = """{"sessionId":"demo","pinned":false,"archivedVersion":4}"""
                            if (body?.contains(""""archived":true""") == true) {
                                CodeReply(200, """{"projects":[],"items":[$item],"version":3}""")
                            } else {
                                CodeReply(200, """{"projects":[],"items":[],"version":2}""")
                            }
                        }
                        else -> error("Unexpected route")
                    }
                }
            model.pairing.signIn(mock, "local", "demo")
            val selected = requireNotNull(model.state.value.selected)
            model.navigation.project(requireNotNull(model.state.value.projects), ProjectChange.Archive(selected, true))
            val archived = requireNotNull(model.state.value.projects)
            assertTrue(archived.archived(selected))
            assertNull(model.state.value.selected)
            model.navigation.project(archived, ProjectChange.Archive(selected, false))
            assertTrue(
                model.state.value.projects
                    ?.archived(selected) == false,
            )
        }

    private fun route(
        server: String,
        id: String = "demo",
    ): CodeHandoff {
        val binding = CodeClient(server) { _, _ -> error("No network requests") }.handoffBinding
        return requireNotNull(CodeHandoff.parse(id, binding))
    }

    @Test fun handoffRequiresFreshMembershipAndDoesNotReplaceADraft() =
        runTest {
            val model = WorkbenchViewModel(HttpConnections)
            val server = "https://gaia.invalid/api/v1/"
            val requests = mutableListOf<String>()
            var listed = false
            val backend =
                HttpWorkspace { path, body ->
                    assertNull(body)
                    requests += path
                    when (path) {
                        "code/capabilities" -> CodeReply(200, permissions)
                        "code/sessions" -> CodeReply(200, if (listed) """{"sessions":[$task]}""" else """{"sessions":[]}""")
                        "code/sessions/demo" -> CodeReply(200, task)
                        else -> error("Unlisted detail leaked")
                    }
                }
            model.pairing.signIn(backend, server, null)
            requests.clear()
            model.navigation.openHandoff(route("https://other.invalid/api/v1/"))
            model.navigation.openSessionLink("demo?server=other")
            assertTrue(requests.isEmpty())
            model.navigation.openHandoff(route(server))
            assertNull(model.state.value.selected)
            assertEquals(listOf("code/capabilities", "code/sessions"), requests)
            requests.clear()
            model.navigation.openSessionLink("unknown")
            assertEquals(listOf("code/capabilities", "code/sessions"), requests)
            listed = true
            model.navigation.openSessionLink("demo")
            assertEquals(
                "demo",
                model.state.value.selected
                    ?.id,
            )
            assertEquals("code/sessions/demo", requests.last())
            model.tasks.draft("Preserve this")
            requests.clear()
            model.navigation.openSessionLink("other")
            model.navigation.openHandoff(route(server, "other"))
            assertEquals("Preserve this", model.state.value.taskDraft)
            assertTrue(requests.isEmpty())
        }

    @Test fun unsentPromptSurvivesTaskNavigationOnlyWithinTheSamePairing() =
        runTest {
            val model = WorkbenchViewModel(HttpConnections)
            val backend = service { _, _ -> CodeReply(204, "") }
            model.pairing.signIn(backend, "local", "demo")
            model.tasks.draft("Unsent while talking")
            model.navigation.selectId(null)
            assertEquals("", model.state.value.taskDraft)
            model.navigation.selectId("demo")
            assertEquals("Unsent while talking", model.state.value.taskDraft)

            model.tasks.draft("")
            model.navigation.selectId(null)
            model.navigation.selectId("demo")
            assertEquals("", model.state.value.taskDraft)

            model.tasks.draft("This must never cross accounts")
            model.navigation.selectId(null)
            model.pairing.disconnect()
            model.pairing.signIn(backend, "local", "demo")
            assertEquals("", model.state.value.taskDraft)
        }

    @Test fun revocationOverridesAnEarlierRefreshFailure() =
        runTest {
            for (denied in listOf(401, 403)) {
                val model = WorkbenchViewModel(HttpConnections)
                var status = 200
                val service =
                    HttpWorkspace { path, _ ->
                        when (path) {
                            "code/capabilities" -> CodeReply(status, permissions)
                            "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                            "code/sessions/demo" -> CodeReply(200, task)
                            else -> error(path)
                        }
                    }
                model.pairing.signIn(service, "local", "demo")
                status = 503
                model.navigation.refresh()
                assertTrue(model.state.value.error != null)
                assertEquals(
                    "demo",
                    model.state.value.selected
                        ?.id,
                )
                status = denied
                model.navigation.poll()
                assertNull(model.state.value.access)
                assertNull(model.state.value.selected)
                assertTrue(
                    model.state.value.sessions
                        .isEmpty(),
                )
            }
        }

    @Test
    fun passivePollDropsCompletedTaskWhenWorkspaceAccessIsReduced() =
        runTest {
            for (removed in listOf("canReview", "interactive")) {
                val model = WorkbenchViewModel(HttpConnections)
                val stopped = task.replace("\"state\":\"review\"", "\"state\":\"stopped\"")
                var access = permissions
                val service =
                    HttpWorkspace { path, _ ->
                        when (path) {
                            "code/capabilities" -> CodeReply(200, access)
                            "code/sessions" -> CodeReply(200, """{"sessions":[$stopped]}""")
                            "code/sessions/demo" -> CodeReply(200, stopped)
                            else -> error(path)
                        }
                    }
                model.pairing.signIn(service, "local", "demo")
                val before = model.state.value
                assertEquals("stopped", before.selected?.state)

                access = permissions.replace("\"$removed\":true", "\"$removed\":false")
                model.navigation.poll()

                val after = model.state.value
                assertNull(after.access)
                assertNull(after.selected)
                assertTrue(after.sessions.isEmpty())
            }
        }

    @Test fun revokedPairingClearsSessionBeforeOpening() =
        runTest {
            val server = "https://gaia.invalid/api/v1/"
            var revoked = false
            val model = WorkbenchViewModel(HttpConnections)
            model.pairing.signIn(
                HttpWorkspace { path, _ ->
                    when (path) {
                        "code/capabilities" -> if (revoked) CodeReply(401, "") else CodeReply(200, permissions)
                        "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                        "code/sessions/demo" -> CodeReply(200, task)
                        else -> error(path)
                    }
                },
                server,
                "demo",
            )
            revoked = true
            model.navigation.openHandoff(route(server))
            assertNull(model.state.value.selected)
            assertNull(model.state.value.access)
            assertTrue(
                model.state.value.sessions
                    .isEmpty(),
            )
        }

    @Test fun unknownRestoreIdMakesNoExtraRequests() =
        runTest {
            val model = WorkbenchViewModel(HttpConnections)
            model.pairing.signIn(service { _, _ -> error("Unexpected request") }, "local", "another-account")
            assertNull(model.state.value.selected)
        }
}
