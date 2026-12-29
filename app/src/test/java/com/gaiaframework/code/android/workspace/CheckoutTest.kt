package com.gaiaframework.code.android.workspace

import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckoutTest : WorkbenchFixture() {
    @Test fun staleCheckoutReportedEvenWhenSessionVersionIsUnchanged() =
        runTest {
            val caps = permissions.replace("\"shell\":true", "\"local\":true").dropLast(1) + ""","worktreeStatus":true}"""
            var result = CodeReply(200, """{"current":false,"version":4}""")
            val client =
                HttpWorkspace { path, body ->
                    check(body == null)
                    when (path) {
                        "code/capabilities" -> CodeReply(200, caps)
                        "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                        "code/sessions/demo" -> CodeReply(200, task)
                        "code/sessions/demo/freshness" -> result
                        else -> error(path)
                    }
                }
            val model = WorkbenchViewModel(HttpConnections)
            model.pairing.signIn(client, "local", "demo")
            assertEquals(com.gaiaframework.code.Checkout.CHANGED, model.state.value.checkout)
            result = CodeReply(503, "")
            model.navigation.poll()
            assertEquals(com.gaiaframework.code.Checkout.OFFLINE, model.state.value.checkout)
            result = CodeReply(200, """{"current":true,"version":4}""")
            model.navigation.poll()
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
                HttpWorkspace { path, body ->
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
            val model = WorkbenchViewModel(HttpConnections)
            model.pairing.signIn(service, "local", "demo")
            val state = model.state.value
            val access = requireNotNull(state.access)
            assertTrue(state.canSnapshot && !state.canRecover)
            assertTrue(!state.withAccess(access.copy(actions=setOf("recover"))).canSnapshot)
            assertTrue(!state.withAccess(access.copy(interactive=false)).canSnapshot)
            assertTrue(!state.withAccess(access.copy(targets=emptyList())).canSnapshot)
            val original = requireNotNull(state.selected)
            model.review.recover(original)
            assertTrue(sent.isEmpty())
            model.review.snapshot(original)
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
            model.review.recover(original)
            model.editor.panel(Panel.TASK)
            model.review.recover(updated)
            assertEquals(1, sent.size)
            model.editor.panel(Panel.CHANGES)
            model.review.recover(updated)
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
                HttpWorkspace { path, body ->
                    when (path) {
                        "code/capabilities" ->
                            CodeReply(
                                200,
                                """{"enabled":true,"version":1,"interactive":true,
                        "canReview":true,"actions":["restore","rerun"],"targets":[{"id":"one","name":"Lab",
                        "branch":"main","host":"Lab","interactive":true,"shell":${!local},"local":$local}]}""",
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
            val model = WorkbenchViewModel(HttpConnections)
            model.pairing.signIn(api, "local", "demo")
            model.editor.panel(Panel.TERMINAL)
            assertTrue(model.state.value.canRestore && model.state.value.canShell)
            local = true
            model.navigation.refresh()
            val state = model.state.value
            assertEquals(Panel.TASK, state.panel)
            assertTrue(!state.canRestore && !state.canShell && Panel.TERMINAL !in state.panels)
            val session = requireNotNull(state.selected)
            model.editor.panel(Panel.TERMINAL)
            model.editor.input("echo disabled")
            model.editor.terminal("run")
            model.editor.terminal("open")
            model.review.preview(session, "v1")
            assertEquals(Panel.TASK, model.state.value.panel)
            model.editor.panel(Panel.FILES)
            model.editor.open("sample")
            model.editor.edit("two")
            model.editor.save()
            model.review.decide(CodeDecision(session, CodeAction.RERUN, requireNotNull(state.access)))
            assertEquals(2, actions.size)
            assertTrue(actions.first().contains("two"))
            assertTrue(actions.last().contains("rerun"))
            assertNull(model.state.value.error)
        }
}
