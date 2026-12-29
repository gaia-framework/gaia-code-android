package com.gaiaframework.code.android.conversation

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.StopState
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class StopTaskTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val ui get() = model.state.value
    private val session get() = requireNotNull(ui.selected)
    private val requests = mutableListOf<String>()
    private var current = snapshot(4, "one")
    private var offline = false

    private fun snapshot(
        version: Int,
        attempt: String? = null,
        state: String = "running",
    ): String {
        val id = attempt?.let { ""","attempt":"$it"""" }.orEmpty()
        return """{"id":"demo","title":"Task","repository":"Example","branch":"topic","host":"Lab",
            "model":"sample","state":"$state","version":$version,"updatedAt":"now","targetId":"one"$id}"""
    }

    private suspend fun connect(stop: suspend () -> CodeReply) {
        val service =
            HttpWorkspace { path, body ->
                when (path) {
                    "code/capabilities" -> CodeReply(200, permissions)
                    "code/sessions" -> CodeReply(200, """{"sessions":[$current]}""")
                    "code/sessions/demo" -> if (offline) throw IOException() else CodeReply(200, current)
                    "code/sessions/demo/stop" -> {
                        requests += requireNotNull(body)
                        stop()
                    }
                    else -> error(path)
                }
            }
        model.pairing.signIn(service, "local", "demo")
    }

    @Test fun acknowledgesStoppingWithoutAnAttemptAndKeepsPolling() =
        runTest {
            connect {
                current = snapshot(6, state = "stopping")
                throw IOException()
            }
            model.tasks.draft("Keep this")
            model.tasks.stop(session)
            assertEquals("stopping", session.state)
            assertNull(ui.error)
            assertNull(ui.stopState)
            current = snapshot(7, state = "stopped")
            model.navigation.poll()
            assertEquals("stopped", session.state)
            assertEquals("Keep this", ui.taskDraft)
            assertEquals(1, requests.size)
        }

    @Test fun transientConflictReusesTheExactBodyOnlyForSameActiveAttempt() =
        runTest {
            connect {
                if (requests.size == 1) {
                    current = snapshot(5, "one")
                    CodeReply(409, "")
                } else {
                    CodeReply(202, snapshot(6, state = "stopping"))
                }
            }
            model.tasks.stop(session)
            assertEquals("stopping", session.state)
            assertEquals(2, requests.size)
            assertEquals(requests.first(), requests.last())
            assertTrue(requests.first().contains(""""attempt":"one""""))
        }

    @Test fun noReplayWhenWorkFinishedBeforeStop() =
        runTest {
            connect {
                current = snapshot(5, state = "review")
                CodeReply(409, "")
            }
            model.tasks.stop(session)
            assertEquals("review", session.state)
            assertEquals(1, requests.size)
            assertNull(ui.error)
        }

    @Test fun neitherRetryNorStaleClickCanStopTheNextRun() =
        runTest {
            connect {
                current = snapshot(5, "two")
                CodeReply(503, "")
            }
            val old = session
            model.tasks.stop(old)
            model.tasks.stop(old)
            assertEquals("two", session.attempt)
            assertEquals(1, requests.size)
            assertEquals(StopState.CHANGED, ui.stopState)
        }

    @Test fun missingAttemptDoesNotAuthorizeAChangedVersion() =
        runTest {
            current = snapshot(4)
            connect {
                current = snapshot(5)
                CodeReply(409, "")
            }
            model.tasks.stop(session)
            assertEquals(1, requests.size)
            assertEquals(StopState.CHANGED, ui.stopState)
        }

    @Test fun failedReadDoesNotBlockLaterConfirmationOrTriggerRepeats() =
        runTest {
            connect {
                offline = true
                throw IOException()
            }
            model.tasks.stop(session)
            assertEquals(StopState.UNCERTAIN, ui.stopState)
            assertNull(ui.error)
            offline = false
            current = snapshot(5, state = "stopped")
            model.navigation.poll()
            assertEquals("stopped", session.state)
            assertNull(ui.stopState)
            assertEquals(1, requests.size)
        }

    @Test fun neverPretendsSuccessWhenTheTaskStillRuns() =
        runTest {
            connect { CodeReply(200, current) }
            model.tasks.stop(session)
            assertEquals(2, requests.size)
            assertEquals(StopState.STILL_RUNNING, ui.stopState)
            assertEquals("running", session.state)
            assertFalse(ui.busy)
        }

    @Test fun aDoubleTapProducesOneStop() =
        runTest {
            val pending = CompletableDeferred<CodeReply>()
            connect { pending.await() }
            model.tasks.stop(session)
            model.tasks.stop(session)
            assertEquals(StopState.REQUESTED, ui.stopState)
            assertTrue(ui.busy)
            pending.complete(CodeReply(202, snapshot(5, state = "stopped")))
            assertEquals(1, requests.size)
            assertFalse(ui.busy)
            assertEquals("stopped", session.state)
        }

    @Test fun revocationDoesNotRetryOrKeepTaskData() =
        runTest {
            connect { CodeReply(403, "") }
            model.tasks.stop(session)
            assertNull(ui.selected)
            assertNull(ui.access)
            assertEquals(1, requests.size)
        }
}
