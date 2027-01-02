package com.gaiaframework.code.android.projects

import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.FailureEvidence
import com.gaiaframework.code.Membership
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.acknowledgment
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.projects.SessionFilter
import com.gaiaframework.code.android.feature.session.projects.SessionIndex
import com.gaiaframework.code.android.feature.session.projects.SessionOverview
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryTest : WorkbenchFixture() {
    private val access = CodeCapabilities(archive = true, projects = true, failureRecovery = true, canReview = true)
    private val blocked = CodeSession("blocked", "Blocked", "Demo", "b", "host", "model", "blocked", 4, "now")
    private val running = blocked.copy(id = "running", title = "Active", state = "running")
    private val review = blocked.copy(id = "review", title = "Review", state = "review")
    private val rows = listOf(blocked.copy(version = 3), running, blocked, review, blocked.copy(version = 1))

    private fun counts(
        items: List<Membership>,
        expected: List<Int>,
        tasks: List<CodeSession> = rows,
        query: String = "",
    ) {
        val catalog = CodeProjects(71, emptyList(), items)
        val index = SessionIndex(tasks, catalog, SessionBrowser(query = query), true)
        val counts = SessionOverview(index.groups, access, SessionFilter.ATTENTION, catalog)
        assertEquals(expected, listOf(counts.total, counts.attention, counts.active, counts.review, index.archivedCount))
        assertEquals(counts.attention, counts.visible.sumOf { it.sessions.size })
    }

    @Test fun archiveSearchAndRestoreUseCurrentUniqueVersions() {
        val original = listOf(3, 1, 1, 1, 0)
        val hidden = listOf(Membership("blocked", true, archivedVersion = 4))
        counts(emptyList(), original)
        counts(hidden, listOf(2, 0, 1, 1, 1))
        counts(hidden, listOf(0, 0, 0, 0, 1), query = "Blocked")
        counts(hidden, original, tasks = rows + blocked.copy(version = 5))
        counts(emptyList(), original)
        counts(listOf(Membership("review", false, archivedVersion = 4)), listOf(2, 1, 1, 0, 1))
        counts(emptyList(), original)
        counts(listOf(Membership("running", false, archivedVersion = 4)), original)
        val catalog = CodeProjects(71, emptyList(), hidden)
        val archived = SessionIndex(rows, catalog, SessionBrowser("Blocked", archived = true), true)
        assertEquals(listOf(blocked), archived.groups.single().sessions)
        assertTrue(SessionIndex(rows, null, SessionBrowser(), true).groups.isEmpty())
        assertEquals(
            3,
            SessionIndex(rows, null, SessionBrowser(), false)
                .groups
                .single()
                .sessions.size,
        )
    }

    @Test fun overlappingAndAcknowledgedFailuresDoNotMaskPendingApprovals() {
        val issue = FailureEvidence("first", "verification", "failed")
        val alert = review.copy(failure = issue, attentionReason = "failure")
        val tasks = listOf(alert, running.copy(attentionReason = "approval"))
        counts(emptyList(), listOf(2, 2, 1, 1, 0), tasks)
        val dismissed = listOf(Membership("review", false, acknowledgedFailureId = "first"))
        counts(dismissed, listOf(2, 1, 1, 1, 0), tasks)
        counts(dismissed, listOf(1, 1, 0, 1, 0), listOf(alert.copy(failure = issue.copy(id = "next"))))
    }

    @Test fun missingArchiveMetadataHidesRowsAndConflictReloadsTheCurrentOccurrence() =
        runTest {
            val model = WorkbenchViewModel(HttpConnections)
            var first = true
            var id = "one"
            val bodies = mutableListOf<String>()
            val backend =
                HttpWorkspace { path, body ->
                    val detail =
                        task.replace(
                            "\"state\":\"review\"",
                            """"state":"failed","attentionReason":"failure","failure":{"id":"$id","phase":"verification","outcome":"incomplete","revision":"r","retryCheck":true}""",
                        )
                    when (path) {
                        "code/capabilities" ->
                            CodeReply(
                                200,
                                permissions.dropLast(1) + ""","archive":true,"projects":true,"failureRecovery":true,"actions":["rerun"]}""",
                            )
                        "code/sessions" -> CodeReply(200, """{"sessions":[$detail]}""")
                        "code/sessions/demo" -> CodeReply(200, detail)
                        "code/projects" ->
                            when {
                                first -> {
                                    first = false
                                    CodeReply(503, "")
                                }
                                body != null -> {
                                    bodies.add(body)
                                    id = "two"
                                    CodeReply(409, "")
                                }
                                else -> CodeReply(200, """{"version":7,"projects":[],"items":[]}""")
                            }
                        "code/sessions/demo/actions" -> {
                            bodies.add(requireNotNull(body))
                            CodeReply(200, task.replace("\"version\":4", "\"version\":5"))
                        }
                        else -> error(path)
                    }
                }
            model.pairing.signIn(backend, "local", null)
            assertTrue(
                model.state.value.sessions
                    .isEmpty(),
            )
            assertNull(model.state.value.projects)
            model.navigation.refresh()
            model.navigation.selectId("demo")
            val ui = model.state.value
            val catalog = requireNotNull(ui.projects)
            val change = requireNotNull(ui.selected?.acknowledgment(ui.access, catalog))
            model.navigation.project(catalog, change)
            assertEquals(
                "two",
                model.state.value.selected
                    ?.failure
                    ?.id,
            )
            assertTrue(bodies.single().contains("\"failureId\":\"one\""))
            model.navigation.project(catalog, change)
            assertEquals(1, bodies.size)
            model.navigation.refresh()
            val updated = model.state.value
            assertFalse(updated.busy)
            val decision = CodeDecision(requireNotNull(updated.selected), CodeAction.RERUN, requireNotNull(updated.access))
            model.review.decide(decision)
            model.review.decide(decision)
            assertEquals(2, bodies.size)
            assertEquals(
                setOf("requestId", "version", "action", "failureId", "revision"),
                Json.parseToJsonElement(bodies.last()).jsonObject.keys,
            )
            assertEquals(
                "review",
                model.state.value.selected
                    ?.state,
            )
        }
}
