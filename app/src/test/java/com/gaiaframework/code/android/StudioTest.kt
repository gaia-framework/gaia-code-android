package com.gaiaframework.code.android

import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeHandoff
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.ProjectChange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StudioTest {
    @Before fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun stop() {
        Dispatchers.resetMain()
    }

    private val task = """{"id":"demo","title":"Task","repository":"Example","branch":"topic","host":"Lab",
"model":"sample","state":"review","version":4,"updatedAt":"now","targetId":"one","review":{"revision":"r","diff":"ok"}}"""
    private val permissions = """{"version":1,"enabled":true,"interactive":true,"canReview":true,
"targets":[{"id":"one","name":"Lab","branch":"topic","host":"Lab","interactive":true,"shell":true}]}"""

    private fun service(other: suspend (String, String?) -> CodeReply) =
        Workspace { path, body ->
            when (path) {
                "code/capabilities" -> CodeReply(200, permissions)
                "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                "code/sessions/demo" -> CodeReply(200, task)
                "code/sessions/demo/tree?limit=250" -> CodeReply(200, """{"files":["a b"]}""")
                "code/sessions/demo/file?path=a%20b" -> CodeReply(200, """{"path":"a b","content":"original","revision":"digest"}""")
                else -> other(path, body)
            }
        }

    @Test fun lostStartResponseSurvivesRefreshAndOnlyExplicitRetryReusesTheRequest() =
        runTest {
            val caps = permissions.dropLast(1) + ""","canCreate":true,"model":"sample","models":["sample","second"]}"""
            val posts = mutableListOf<String>()
            val model = Studio()
            val backend =
                Workspace { path, body ->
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
            model.signIn(backend, "local", null)
            model.compose()
            model.draft(NewTask("one", "sample", "  Keep this  "))
            model.start()
            assertNotNull(model.state.value.error)
            model.refresh()
            model.poll()
            val draft = requireNotNull(model.state.value.newTask)
            assertEquals("  Keep this  ", draft.prompt)
            assertNotNull(draft.retry)
            assertNull(draft.copy(prompt = "Different").retry)
            assertNull(draft.copy(model = "second").retry)
            assertNull(draft.copy(targetId = "elsewhere").retry)
            assertEquals(1, posts.size)
            model.start()
            model.start()
            assertEquals(2, posts.size)
            assertEquals(posts.first(), posts.last())
            assertNull(model.state.value.newTask)
            assertEquals("demo", model.state.value.selected?.id)
        }

    @Test fun followUpRetryKeepsRequestIdAndNeverReplaysOnRefresh() =
        runTest {
            val posts = mutableListOf<String>()
            val model = Studio()
            val backend =
                service { path, body ->
                    assertEquals("code/sessions/demo/turns", path)
                    posts += requireNotNull(body)
                    if (posts.size == 1) CodeReply(503, "") else CodeReply(200, task)
                }
            model.signIn(backend, "local", "demo")
            model.draft("Next")
            model.task()
            model.refresh()
            assertEquals("Next", model.state.value.taskDraft)
            assertEquals(1, posts.size)
            model.task()
            assertEquals(2, posts.size)
            assertEquals(posts.first(), posts.last())
            assertEquals("", model.state.value.taskDraft)
        }

    @Test fun idleRevocationClearsDraftAndListEvenAfterAnOutage() =
        runTest {
            val model = Studio()
            var status = 200
            val backend =
                Workspace { path, body ->
                    assertNull(body)
                    when (path) {
                        "code/capabilities" -> CodeReply(status, permissions)
                        "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                        else -> error(path)
                    }
                }
            model.signIn(backend, "local", null)
            model.draft(NewTask("one", null, "private"))
            status = 503
            model.poll()
            assertEquals("private", model.state.value.newTask?.prompt)
            assertNotNull(model.state.value.error)
            status = 401
            model.poll()
            assertNull(model.state.value.access)
            assertNull(model.state.value.newTask)
            assertTrue(model.state.value.sessions.isEmpty())
        }

    @Test fun filtersAndDraftSurviveRefreshAndRestoreOnlyConfirmedModel() =
        runTest {
            val models = """"turnModels":true,"models":["sample","second"]"""
            val caps = permissions.dropLast(1) + "," + models + "}"
            var read = task
            val commands = mutableListOf<String>()
            val service =
                Workspace { path, body ->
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
            val model = Studio()
            model.signIn(service, "local", "demo")
            model.filter(com.gaiaframework.code.SessionBrowser("Example"))
            model.chooseModel("second")
            model.draft("Next")
            model.refresh()
            assertEquals("second", model.state.value.turnModel)
            assertEquals("Next", model.state.value.taskDraft)
            model.task()
            assertEquals(
                "second",
                model.state.value.selected
                    ?.model,
            )
            assertTrue(commands.single().contains(""""model":"second""""))
            assertNull(model.state.value.turnModel)
            model.draft("Again")
            model.task()
            assertTrue(!commands.last().contains("model"))
            model.selectId(null)
            assertEquals("Example", model.state.value.browser.query)
            model.selectId("demo")
            assertEquals(
                "second",
                model.state.value.selected
                    ?.model,
            )
        }

    @Test fun staleCheckoutReportedEvenWhenSessionVersionIsUnchanged() =
        runTest {
            val caps = permissions.replace("\"shell\":true", "\"local\":true").dropLast(1) + ""","worktreeStatus":true}"""
            var result = CodeReply(200, """{"current":false,"version":4}""")
            val client =
                Workspace { path, body ->
                    check(body == null)
                    when (path) {
                        "code/capabilities" -> CodeReply(200, caps)
                        "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                        "code/sessions/demo" -> CodeReply(200, task)
                        "code/sessions/demo/freshness" -> result
                        else -> error(path)
                    }
                }
            val model = Studio()
            model.signIn(client, "local", "demo")
            assertEquals(com.gaiaframework.code.Checkout.CHANGED, model.state.value.checkout)
            result = CodeReply(503, "")
            model.poll()
            assertEquals(com.gaiaframework.code.Checkout.OFFLINE, model.state.value.checkout)
            result = CodeReply(200, """{"current":true,"version":4}""")
            model.poll()
            assertTrue(model.state.value.verified)
        }

    @Test fun interruptedReviewRequiresVersionedSnapshotThenExplicitRecovery() =
        runTest {
            val caps = permissions.dropLast(1) + ""","actions":["snapshot","recover"]}"""
            val interrupted = task.substringBefore(",\"review\":").replace("\"review\"", "\"blocked\"") + ""","interruptedBase":"base"}"""
            val recovered = task.replace("\"version\":4", "\"version\":6")
            val saved = task.replace("\"state\":\"review\"", "\"state\":\"blocked\"").replace("\"version\":4", "\"version\":5")
            val sent = mutableListOf<String>()
            val service =
                Workspace { path, body ->
                    when (path) {
                        "code/capabilities" -> CodeReply(200, caps)
                        "code/sessions" -> CodeReply(200, """{"sessions":[$interrupted]}""")
                        "code/sessions/demo" -> CodeReply(200, interrupted)
                        "code/sessions/demo/actions" -> {
                            sent += requireNotNull(body)
                            CodeReply(200, if (sent.size == 1) saved else recovered)
                        }
                        else -> error(path)
                    }
                }
            val model = Studio()
            model.signIn(service, "local", "demo")
            val state = model.state.value
            val access = requireNotNull(state.access)
            assertTrue(state.canSnapshot && !state.canRecover)
            assertTrue(!state.withAccess(access.copy(actions=setOf("recover"))).canSnapshot)
            assertTrue(!state.withAccess(access.copy(interactive=false)).canSnapshot)
            assertTrue(!state.withAccess(access.copy(targets=emptyList())).canSnapshot)
            val original = requireNotNull(state.selected)
            model.recover(original)
            assertTrue(sent.isEmpty())
            model.snapshot(original)
            assertEquals(Panel.CHANGES, model.state.value.panel)
            assertTrue(sent.single().contains(""""action":"snapshot""""))
            assertTrue(sent.single().contains(""""revision":"base""""))
            assertTrue(sent.single().contains(""""version":4"""))
            assertTrue(model.state.value.canRecover && !model.state.value.canSnapshot)
            val updated = requireNotNull(model.state.value.selected)
            assertTrue(
                !model.state.value
                    .copy(selected=updated.copy(review=updated.review?.copy(truncated=true)))
                    .canRecover,
            )
            model.recover(original)
            model.panel(Panel.TASK)
            model.recover(updated)
            assertEquals(1, sent.size)
            model.panel(Panel.CHANGES)
            model.recover(updated)
            assertEquals(2, sent.size)
            assertTrue(sent.last().contains(""""action":"recover""""))
            assertTrue(sent.last().contains(""""revision":"r""""))
            assertTrue(sent.last().contains(""""version":5"""))
            assertEquals(
                "review",
                model.state.value.selected
                    ?.state,
            )
            assertTrue(!model.state.value.canRecover)
        }

    @Test fun localTargetsPreserveEditingAndChecksButRejectCommandsAndRestore() =
        runTest {
            val reviewed = task.replace("\"targetId\":\"one\"", """"targetId":"one","checkpoints":["v1"]""")
            var local = false
            val actions = mutableListOf<String>()
            val api =
                Workspace { path, body ->
                    when (path) {
                        "code/capabilities" ->
                            CodeReply(
                                200,
                                """{"enabled":true,"version":1,"interactive":true,
                        "canReview":true,"actions":["restore","rerun"],"targets":[{"id":"one","name":"Lab",
                        "branch":"main","host":"Lab","interactive":true,"shell":true,"local":$local}]}""",
                            )
                        "code/sessions" -> CodeReply(200, """{"sessions":[$reviewed]}""")
                        "code/sessions/demo" -> CodeReply(200, reviewed)
                        "code/sessions/demo/tree?limit=250" -> CodeReply(200, """{"files":["sample"]}""")
                        "code/sessions/demo/file?path=sample" -> CodeReply(200, """{"path":"sample","content":"one","revision":"h"}""")
                        "code/sessions/demo/file", "code/sessions/demo/actions" -> {
                            actions += requireNotNull(body)
                            CodeReply(200, reviewed)
                        }
                        else -> throw AssertionError("Unexpected operation on local target")
                    }
                }
            val model = Studio()
            model.signIn(api, "local", "demo")
            model.panel(Panel.TERMINAL)
            assertTrue(model.state.value.canRestore && model.state.value.canShell)
            local = true
            model.refresh()
            val state = model.state.value
            assertEquals(Panel.TASK, state.panel)
            assertTrue(!state.canRestore && !state.canShell && Panel.TERMINAL !in state.panels)
            val session = requireNotNull(state.selected)
            model.panel(Panel.TERMINAL)
            model.input("echo disabled")
            model.terminal("run")
            model.terminal("open")
            model.preview(session, "v1")
            assertEquals(Panel.TASK, model.state.value.panel)
            model.panel(Panel.FILES)
            model.open("sample")
            model.edit("two")
            model.save()
            model.decide(CodeDecision(session, CodeAction.RERUN, requireNotNull(state.access)))
            assertEquals(2, actions.size)
            assertTrue(actions.first().contains("two"))
            assertTrue(actions.last().contains("rerun"))
            assertNull(model.state.value.error)
        }

    @Test fun httpRule() {
        assertEquals("https://gaia.example/api/v1/", endpoint("https://gaia.example").toString())
        listOf("https://u:p@localhost", "http://demo.example", "https://demo.example?a=b", "https://demo.example/other").forEach { url ->
            assertTrue(runCatching { endpoint(url) }.isFailure)
        }
    }

    @Test fun editingConflictKeepsDraftAndNeverReplays() =
        runTest {
            var writes = 0
            val model = Studio()
            model.signIn(
                service { path, body ->
                    assertEquals("code/sessions/demo/file", path)
                    assertTrue(body!!.contains("digest"))
                    writes++
                    CodeReply(409, "")
                },
                "local",
                "demo",
            )
            model.panel(Panel.FILES)
            model.open("a b")
            model.edit("edited")
            model.save()
            assertEquals("edited", model.state.value.buffer)
            assertNotNull(model.state.value.error)
            model.poll()
            assertEquals(1, writes)
        }

    @Test fun shellExpiresWithoutReplayingLine() =
        runTest {
            var requests = 0
            val model = Studio()
            model.signIn(
                service { _, body ->
                    requests++
                    if (body!!.contains(
                            "open",
                        )
                    ) {
                        CodeReply(200, """{"id":"shell","sequence":1,"output":"","revision":"r"}""")
                    } else {
                        CodeReply(409, "")
                    }
                },
                "local",
                "demo",
            )
            model.panel(Panel.TERMINAL)
            model.terminal("open")
            model.input("pwd")
            model.terminal("line")
            model.poll()
            assertEquals(2, requests)
            assertNull(model.state.value.shell)
            assertTrue(model.state.value.reconnect)
        }

    @Test fun archiveFromLaterPageCanBeRestoredWithoutChangingTheTask() =
        runTest {
            val model = Studio()
            val mock =
                Workspace { path, body ->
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
            model.signIn(mock, "local", "demo")
            val selected = requireNotNull(model.state.value.selected)
            model.project(requireNotNull(model.state.value.projects), ProjectChange.Archive(selected, true))
            val archived = requireNotNull(model.state.value.projects)
            assertTrue(archived.archived(selected))
            assertNull(model.state.value.selected)
            model.project(archived, ProjectChange.Archive(selected, false))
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
            val model = Studio()
            val server = "https://gaia.invalid/api/v1/"
            val requests = mutableListOf<String>()
            var listed = false
            val backend =
                Workspace { path, body ->
                    assertNull(body)
                    requests += path
                    when (path) {
                        "code/capabilities" -> CodeReply(200, permissions)
                        "code/sessions" -> CodeReply(200, if (listed) """{"sessions":[$task]}""" else """{"sessions":[]}""")
                        "code/sessions/demo" -> CodeReply(200, task)
                        else -> error("Unlisted detail leaked")
                    }
                }
            model.signIn(backend, server, null)
            requests.clear()
            model.openHandoff(route("https://other.invalid/api/v1/"))
            assertTrue(requests.isEmpty())
            model.openHandoff(route(server))
            assertNull(model.state.value.selected)
            assertEquals(listOf("code/capabilities", "code/sessions"), requests)
            listed = true
            model.openHandoff(route(server))
            assertEquals(
                "demo",
                model.state.value.selected
                    ?.id,
            )
            assertEquals("code/sessions/demo", requests.last())
            model.draft("Preserve this")
            requests.clear()
            model.openHandoff(route(server, "other"))
            assertEquals("Preserve this", model.state.value.taskDraft)
            assertTrue(requests.isEmpty())
        }

    @Test fun revokedPairingClearsSessionBeforeOpening() =
        runTest {
            val server = "https://gaia.invalid/api/v1/"
            var revoked = false
            val model = Studio()
            model.signIn(
                Workspace { path, _ ->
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
            model.openHandoff(route(server))
            assertNull(model.state.value.selected)
            assertNull(model.state.value.access)
            assertTrue(
                model.state.value.sessions
                    .isEmpty(),
            )
        }

    @Test fun rejectsWrongTokenShapeEvenWhenNotRememberingDevice() {
        assertTrue(runCatching { Grant("other", "2027-01-01T00:00:00Z") }.isFailure)
    }

    @Test fun unknownRestoreIdMakesNoExtraRequests() =
        runTest {
            val model = Studio()
            model.signIn(service { _, _ -> error("Unexpected request") }, "local", "another-account")
            assertNull(model.state.value.selected)
        }
}
