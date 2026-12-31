package com.gaiaframework.code.android.conversation

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubFollowUpTest : WorkbenchFixture() {
    private val head = "c".repeat(40)
    private var snapshot =
        task.dropLast(1) + ""","github":true,"commitSha":"$head","pushed":"$head",
            "commitRevision":"r","pullRequest":"https://github.com/sample/calendar/pull/1"}"""
    private val writes = mutableListOf<JsonObject>()
    private var fail = false
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val api =
        HttpWorkspace { path, body ->
            when (path) {
                "code/capabilities" -> CodeReply(200, permissions)
                "code/sessions" -> CodeReply(200, """{"sessions":[$snapshot]}""")
                "code/sessions/demo" -> CodeReply(200, snapshot)
                "code/sessions/demo/side" -> {
                    writes += Json.parseToJsonElement(requireNotNull(body)).jsonObject
                    CodeReply(200, """{"messages":[]}""")
                }
                "code/sessions/demo/turns" -> {
                    writes += Json.parseToJsonElement(requireNotNull(body)).jsonObject
                    CodeReply(if (fail) 503 else 200, snapshot)
                }
                else -> error(path)
            }
        }

    @Test
    fun onlyTheVisibleComposerBindsTheCommitEvenForIdenticalText() =
        runTest {
            model.pairing.signIn(api, "local", "demo")
            val selected = requireNotNull(model.state.value.selected)
            model.tasks.draft("What changed?")
            fail = true
            model.tasks.task(selected)
            model.navigation.refresh()
            assertEquals(JsonPrimitive(head), writes.single()["githubHead"])
            model.tasks.task(selected)
            assertEquals(writes.first(), writes.last())
            model.navigation.refresh()
            fail = false
            model.tasks.task()
            assertEquals(3, writes.size)
            assertFalse("githubHead" in writes.last())
            assertNotEquals(writes.first()["requestId"], writes.last()["requestId"])
        }

    @Test
    fun aDirectStatusRequestCanInspectAPushedBranchBeforeAPullRequestExists() =
        runTest {
            snapshot = JsonObject(Json.parseToJsonElement(snapshot).jsonObject - "pullRequest").toString()
            model.pairing.signIn(api, "local", "demo")
            val displayed = requireNotNull(model.state.value.selected)
            model.tasks.draft("Did the build pass?")
            model.tasks.task(displayed)
            assertEquals(JsonPrimitive(head), writes.single()["githubHead"])
        }

    @Test
    fun sideChatOnAPublishedTaskNeverBindsTheCommit() =
        runTest {
            model.pairing.signIn(api, "local", "demo")
            api.discuss(requireNotNull(model.state.value.selected), "What changed?")
            assertEquals(setOf("requestId", "question"), writes.single().keys)
        }

    @Test
    fun anUnpublishedTaskStillAcceptsDirectFollowUpsWithoutGithubContext() =
        runTest {
            snapshot = task
            model.pairing.signIn(api, "local", "demo")
            val prompt = "Could you merge this pull request?"
            model.tasks.draft(prompt)
            model.tasks.task(requireNotNull(model.state.value.selected))
            val turn = writes.single()
            assertEquals(JsonPrimitive(prompt), turn["prompt"])
            assertFalse("githubHead" in turn)
        }

    @Test
    fun staleSendCannotTargetAReplacementCommit() =
        runTest {
            model.pairing.signIn(api, "local", "demo")
            val previous = requireNotNull(model.state.value.selected)
            model.tasks.draft("Review this.")
            val updated = "d".repeat(40)
            snapshot = snapshot.replace(head, updated)
            model.navigation.refresh()
            model.tasks.task(previous)
            assertTrue(writes.isEmpty())
            model.tasks.task(requireNotNull(model.state.value.selected))
            assertEquals(JsonPrimitive(updated), writes.single()["githubHead"])
        }
}
