package com.gaiaframework.code.android.projects

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.projects.LinkResult
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkedTasksTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val actions get() = model.linked
    private val ui get() = model.state.value
    private val pair get() = requireNotNull(ui.linked)
    private val writes = mutableListOf<Pair<String, String>>()
    private var secondStatus = 200
    private var secondExtra = ""
    private var firstWriteFails = false
    private var current = true
    private var visible = true
    private var turnModels = true
    private var saveChecks = false
    private var savedVersion = 1
    private var saved = false

    private fun row(
        id: String,
        version: Int = 1,
        extra: String = "",
    ) = """{"id":"$id","title":"Task $id","repository":"repo-$id","branch":"topic","host":"Lab","targetId":"$id",
        "model":"first","state":"review","version":$version,"updatedAt":"now","history":[{"prompt":"private","summary":"summary $id"}],
        "review":{"revision":"rev-$id","diff":"private-diff"}$extra}"""

    private suspend fun connect() {
        val access = """{"enabled":true,"version":1,"canReview":true,"canCreate":true,"projects":true,"actions":["rerun"],
            "turnModels":$turnModels,"models":["first","second"],"worktreeStatus":true,"linkedChecks":$saveChecks,
            "targets":[{"id":"a","name":"A","host":"Lab","branch":"topic","local":true},
            {"id":"b","name":"B","host":"Lab","branch":"topic"}]}"""
        val projects = """{"version":1,"projects":[{"id":"work","name":"Work","pinned":false}],
            "items":[{"sessionId":"a","projectId":"work","pinned":false},{"sessionId":"z","pinned":false,"archivedVersion":1}]}"""
        val linked = """{"version":2,"projects":[],"items":[],"linkedChecks":[
            {"sessionId":"a","revision":"rev-a","version":$savedVersion,"requestId":"original-a"},
            {"sessionId":"b","revision":"rev-b","version":1,"requestId":"original-b"}]}"""
        val service =
            HttpWorkspace { path, body ->
                val id = path.substringAfter("code/sessions/").substringBefore("/")
                when {
                    path == "code/projects" -> {
                        if (body != null) {
                            writes.add(path to body)
                            saved = body.contains("\"linkChecks\"")
                        }
                        CodeReply(200, if (saved) linked else projects)
                    }
                    body != null -> {
                        writes.add(path to body)
                        if (firstWriteFails && writes.count { it.first == path } == 1 && id == "b") {
                            CodeReply(503, "{}")
                        } else {
                            CodeReply(202, row(id, 2))
                        }
                    }
                    path == "code/capabilities" -> CodeReply(200, access)
                    path == "code/sessions" -> {
                        val rows = listOf("a", "b", "z").filter { visible || it != "b" }.joinToString { row(it) }
                        CodeReply(200, """{"sessions":[$rows]}""")
                    }
                    path == "code/sessions/a/freshness" -> CodeReply(200, """{"current":$current,"version":1}""")
                    id == "b" -> CodeReply(secondStatus, row("b", extra = secondExtra))
                    id == "a" -> CodeReply(200, row(id))
                    else -> error(path)
                }
            }
        model.pairing.signIn(service, "local", "a")
        actions.open()
        actions.choose(1, "b")
    }

    @Test fun pairedRerunsUseSavedRequestIdsAndCanBeForgotten() =
        runTest {
            saveChecks = true
            connect()
            actions.rerun()
            assertEquals("code/projects", writes.first().first)
            assertEquals(3, writes.size)
            listOf("a", "b").forEach { id ->
                assertTrue(writes.single { it.first.endsWith("$id/actions") }.second.contains("original-$id"))
            }
            actions.forgetSaved()
            assertTrue(writes.last().second.contains("unlinkChecks"))
            assertFalse(saved)
        }

    @Test fun changedPairBlocksBothWritesAndResumeSkipsChangedTask() =
        runTest {
            saveChecks = true
            savedVersion = 2
            connect()
            actions.rerun()
            assertEquals("code/projects", writes.single().first)
            actions.openSaved()
            assertEquals(listOf("b"), pair.pending(ui).map { it.sessionId })
            actions.resumePending()
            assertEquals(2, writes.size)
            assertTrue(writes.last().second.contains("original-b"))
        }

    @Test fun retryKeepsTheOtherAcknowledgementAndTheOriginalRequest() =
        runTest {
            firstWriteFails = true
            connect()
            actions.rerun()
            assertEquals(LinkResult.ACCEPTED, pair.details["a"]?.result)
            assertEquals(LinkResult.UNCERTAIN, pair.details["b"]?.result)
            assertEquals(2L, ui.selected?.version)
            assertEquals(2, writes.size)
            val first = writes.single { it.first.endsWith("a/actions") }.second
            val other = writes.single { it.first.endsWith("b/actions") }
            assertTrue(first.contains(""""revision":"rev-a""""))
            assertTrue(other.second.contains(""""revision":"rev-b""""))
            assertNotEquals(first.substringBefore(",\"version\""), other.second.substringBefore(",\"version\""))
            actions.rerun()
            actions.retry("a")
            actions.retry("b")
            actions.retry("b")
            assertEquals(3, writes.size)
            assertEquals(other, writes.last())
            assertEquals(LinkResult.ACCEPTED, pair.details["b"]?.result)
        }

    @Test fun onlyApprovedInstructionsAndDestinationModelAreSent() =
        runTest {
            firstWriteFails = true
            val head = "a".repeat(40)
            secondExtra = ""","github":true,"commitSha":"$head","pushed":"$head",
                "commitRevision":"rev-b","pullRequest":"https://github.com/sample/calendar/pull/1""""
            connect()
            actions.prepare("b")
            assertEquals("", pair.draft?.prompt)
            actions.sendHandoff()
            actions.insertSummary()
            assertEquals("summary a", pair.draft?.prompt)
            actions.edit("  edited  ")
            actions.insertSummary()
            actions.selectModel("other")
            assertEquals("first", pair.draft?.model)
            actions.selectModel("second")
            actions.edit("x".repeat(4001))
            assertTrue(writes.isEmpty())
            actions.sendHandoff()
            val (path, body) = writes.single()
            assertEquals("code/sessions/b/turns", path)
            assertTrue(body.contains(""""prompt":"edited""""))
            assertTrue(body.contains(""""model":"second""""))
            assertFalse(body.contains("githubHead"))
            assertFalse(body.contains("summary") || body.contains("private"))
            actions.prepare("a")
            assertNull(pair.draft)
            secondStatus = 503
            actions.refresh()
            assertTrue(pair.uncertain)
            actions.retry("b")
            assertEquals(1, writes.size)
            secondStatus = 200
            actions.refresh()
            actions.retry("b")
            assertEquals(listOf(path to body, path to body), writes)
            assertEquals("a", ui.selected?.id)
        }

    @Test fun comparisonExcludesArchivesDuplicatesAndOtherProjects() =
        runTest {
            connect()
            assertEquals(listOf("a", "b"), pair.choices(ui).map { it.id })
            actions.project("work")
            assertEquals(listOf("a"), pair.choices(ui).map { it.id })
            actions.choose(0, "a")
            listOf("a", "b", "z").forEach { actions.choose(1, it) }
            assertFalse(pair.complete)
            assertTrue(writes.isEmpty())
        }

    @Test fun changedLocalCheckoutPreservesDraftAndBlocksHandoff() =
        runTest {
            turnModels = false
            connect()
            actions.prepare("a")
            actions.selectModel("second")
            actions.edit("ready")
            current = false
            actions.sendHandoff()
            assertEquals("first", pair.draft?.model)
            assertEquals("ready", pair.draft?.prompt)
            assertFalse(pair.canSend(ui))
            assertTrue(writes.isEmpty())
            actions.cancel()
            actions.rerun("a")
            assertEquals("code/sessions/a/actions", writes.single().first)
        }

    @Test fun independentDenialKeepsAvailablePeerAndRevocationClearsBoth() =
        runTest {
            secondStatus = 403
            connect()
            assertEquals(LinkResult.DENIED, pair.details["b"]?.result)
            assertTrue(pair.details.getValue("a").canCheck(ui))
            actions.prepare("a")
            assertNull(pair.draft)
            secondStatus = 401
            actions.refresh()
            assertNull(ui.access)
            assertNull(ui.linked)
        }

    @Test fun routinesAndQueuedTurnsCannotReceiveHandoffs() =
        runTest {
            secondExtra = ""","routine":{"id":"r","name":"review","kind":"check","revision":"rev"}"""
            connect()
            actions.prepare("b")
            assertNull(pair.draft)
            secondExtra = ""","queuedPrompt":"existing""""
            actions.refresh()
            actions.prepare("b")
            actions.rerun()
            assertNull(pair.draft)
            assertTrue(writes.isEmpty())
        }

    @Test fun removedPeerCannotRemainVisibleAfterReconnection() =
        runTest {
            connect()
            visible = false
            model.navigation.refresh()
            assertNull(ui.linked)
        }
}
