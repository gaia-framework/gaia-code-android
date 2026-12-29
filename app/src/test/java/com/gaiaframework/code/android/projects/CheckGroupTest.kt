package com.gaiaframework.code.android.projects

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckGroupTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val ui get() = model.state.value
    private val group get() = model.linked.groups
    private val ids = ('a'..'i').map { it.toString() }
    private val writes = mutableListOf<Pair<String, String>>()
    private val versions = ids.associateWith { 4 }.toMutableMap()
    private var stored = false
    private var denied = false
    private var revoked = false
    private var replaced = false
    private var corrupt = false
    private var unavailable = false

    private fun row(id: String) = task.replace("demo", id).replace("\"version\":4", "\"version\":${versions.getValue(id)}")

    private fun catalog(): CodeReply {
        val receipts =
            ids.take(3).map {
                val key =
                    if (corrupt) {
                        "duplicate"
                    } else if (replaced) {
                        "new-$it"
                    } else {
                        "original-$it"
                    }
                """{"sessionId":"$it","version":4,"revision":"r","requestId":"$key"}"""
            }
        val version =
            if (stored) {
                2
            } else if (writes.isEmpty()) {
                1
            } else {
                3
            }
        return CodeReply(200, """{"projects":[],"items":[],"version":$version,"checkBatch":${if (stored) receipts else emptyList()}}""")
    }

    private suspend fun connect() {
        val service =
            HttpWorkspace { path, body ->
                val id = path.substringAfter("code/sessions/").substringBefore("/")
                if (body != null) writes.add(path to body)
                when {
                    path == "code/capabilities" -> {
                        val enabled = !(revoked && writes.size >= 3)
                        val fields = """"projects":true,"actions":["rerun"],"checkBatches":$enabled,"targets":"""
                        CodeReply(200, permissions.replace("\"targets\":", fields))
                    }
                    path == "code/sessions" -> CodeReply(200, """{"sessions":${ids.map(::row)}}""")
                    path == "code/projects" -> {
                        if (body != null) stored = body.contains("saveCheckBatch")
                        catalog()
                    }
                    body == null -> CodeReply(200, row(id))
                    denied && id == "a" -> CodeReply(403, "{}")
                    unavailable && id == "a" -> CodeReply(503, "{}")
                    else -> {
                        versions[id] = versions.getValue(id) + 1
                        CodeReply(202, row(id))
                    }
                }
            }
        model.pairing.signIn(service, "local", "a")
        model.linked.open()
        ids.take(3).forEach(group::toggle)
    }

    @Test fun selectionBoundAndStalePreconditions() =
        runTest {
            connect()
            ids.drop(3).forEach(group::toggle)
            assertEquals(ids.take(8), ui.linked?.group?.selection)
            versions["a"] = 5
            group.run()
            assertTrue(writes.isEmpty())
            assertNotNull(ui.error)
        }

    @Test fun resumeKeepsIssuedIdsAndSkipsAcknowledgedReviews() =
        runTest {
            connect()
            unavailable = true
            group.run()
            assertEquals(4, writes.size)
            assertTrue(writes.first().second.contains("saveCheckBatch"))
            assertTrue(writes[1].second.contains("original-a"))
            assertTrue(
                ui.linked
                    ?.group
                    ?.results
                    ?.get("a")
                    .orEmpty()
                    .contains("Unconfirmed"),
            )
            unavailable = false
            model.linked.refresh()
            group.run()
            assertEquals(5, writes.size)
            assertEquals(writes[1], writes.last())
            group.refresh()
            assertEquals(
                3,
                ui.linked
                    ?.group
                    ?.results
                    ?.size,
            )
            group.forget()
            assertTrue(writes.last().second.contains("forgetCheckBatch"))
            assertFalse(stored)
        }

    @Test fun deniesFurtherPairsWhenWriteAccessIsRevoked() =
        runTest {
            connect()
            denied = true
            group.run()
            assertNull(ui.access)
            assertTrue(writes.none { "c/actions" in it.first })
        }

    @Test fun revalidatesCapabilityBetweenPairs() =
        runTest {
            connect()
            revoked = true
            group.run()
            assertNull(ui.access)
            assertEquals(3, writes.size)
        }

    @Test fun cannotResumeAnotherDevicesReplacement() =
        runTest {
            connect()
            unavailable = true
            group.run()
            replaced = true
            group.run()
            assertNotNull(ui.error)
            assertEquals(4, writes.size)
        }

    @Test fun malformedServerReceiptsBlockDispatch() =
        runTest {
            connect()
            corrupt = true
            group.run()
            assertNotNull(ui.error)
            assertEquals(1, writes.size)
        }
}
