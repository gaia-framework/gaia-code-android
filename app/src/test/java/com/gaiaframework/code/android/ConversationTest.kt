package com.gaiaframework.code.android

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.HttpConnections
import com.gaiaframework.code.android.core.data.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ConversationTest : WorkbenchFixture() {
    private val access = permissions.dropLast(1) + ""","questions":true,"renameSessions":true}"""
    private var current = running(version = 4)
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val ui get() = model.state.value

    private fun running(
        version: Int,
        title: String = "Task",
        question: String = "q1",
        state: String = "compacting",
    ) = """{"id":"demo","title":"$title","repository":"Example","branch":"topic","host":"Lab",
        "model":"sample","state":"running","version":$version,"updatedAt":"now","targetId":"one",
        "question":{"id":"$question","text":"Which color?","options":["Red","Blue"]},
        "compaction":{"state":"$state","at":"2026-11-04T10:00:00Z"}}"""

    private fun workspace(post: (String, String?) -> CodeReply) =
        HttpWorkspace { path, body ->
            when (path) {
                "code/capabilities" -> CodeReply(200, access)
                "code/sessions" -> CodeReply(200, """{"sessions":[$current]}""")
                "code/sessions/demo" -> CodeReply(200, current)
                else -> post(path, body)
            }
        }

    @Test fun pollingPreservesOnlyTheCurrentAnswerAndNeverConfusesSideChat() =
        runTest {
            val writes = mutableListOf<String?>()
            val service =
                workspace { path, body ->
                    check(path == "code/sessions/demo/answer")
                    writes.add(body)
                    current = task.replace("version\":4", "version\":6")
                    CodeReply(200, current)
                }
            model.pairing.signIn(service, "local", "demo")
            model.tasks.ask("Side chat")
            model.tasks.reply("q1", "Red")
            current = running(version = 5, state = "compacted")
            model.navigation.poll()
            assertEquals("compacted", ui.selected?.compaction?.state)
            assertEquals("Red", model.state.value.agentReply)
            model.tasks.answer("q2")
            model.tasks.answer("q1")
            model.tasks.answer("q1")
            assertEquals(listOf("""{"questionId":"q1","answer":"Red"}"""), writes)
            assertNull(ui.selected?.question)
            assertEquals("", model.state.value.agentReply)
            assertEquals("Side chat", model.state.value.question)
        }

    @Test fun lostConfirmationRequiresRefreshAndNeverResubmits() =
        runTest {
            var writes = 0
            val service =
                workspace { _, body ->
                    check(body == """{"questionId":"q1","skip":true}""")
                    writes++
                    throw IOException()
                }
            model.pairing.signIn(service, "local", "demo")
            model.tasks.reply("q1", "Unsure")
            model.tasks.answer("q1", skip = true)
            assertTrue(model.state.value.answerPending)
            model.tasks.answer("q1", skip = true)
            model.navigation.poll()
            assertFalse(model.state.value.canAnswer)
            current = running(version = 5, question = "q2")
            model.navigation.refresh()
            assertTrue(model.state.value.canAnswer)
            assertEquals("", model.state.value.agentReply)
            assertEquals("q2", ui.selected?.question?.id)
            assertEquals(1, writes)
        }

    @Test fun runningRenameUpdatesListAndDetailWithoutLosingTheAnswer() =
        runTest {
            var writes = 0
            val service =
                workspace { path, body ->
                    check(path == "code/sessions/demo/rename")
                    check(body == """{"title":"Blue","previousTitle":"Task"}""")
                    writes++
                    current = running(version = 5, title = "Blue")
                    CodeReply(200, current)
                }
            model.pairing.signIn(service, "local", "demo")
            model.tasks.reply("q1", "Red")
            val session = requireNotNull(model.state.value.selected)
            model.navigation.rename(session, " Blue ")
            assertEquals("Blue", ui.selected?.title)
            assertEquals("Blue", ui.sessions.single().title)
            assertEquals("Red", model.state.value.agentReply)
            model.navigation.rename(session, "Stale")
            assertEquals(1, writes)
        }

    @Test fun archivedRenameRefreshesTheArchiveMarker() =
        runTest {
            val flags = access.dropLast(1) + ""","projects":true,"archive":true}"""
            var version = 4
            current = task
            val service =
                HttpWorkspace { path, _ ->
                    val body =
                        when (path) {
                            "code/capabilities" -> flags
                            "code/sessions" -> """{"sessions":[$current]}"""
                            "code/projects" -> {
                                val item = """{"sessionId":"demo","pinned":false,"archivedVersion":$version}"""
                                """{"projects":[],"items":[$item],"version":$version}"""
                            }
                            "code/sessions/demo/rename" -> {
                                version++
                                current = task.replace("Task", "Archive").replace("version\":4", "version\":5")
                                current
                            }
                            else -> error("Unexpected request")
                        }
                    CodeReply(200, body)
                }
            model.pairing.signIn(service, "local", null)
            model.navigation.rename(ui.sessions.single(), "Archive")
            val renamed = ui.sessions.single()
            assertEquals("Archive", renamed.title)
            assertTrue(requireNotNull(ui.projects).archived(renamed))
        }

    @Test fun taskListPollingUpdatesQuestionsAndCompactionWithoutOpeningTheSession() =
        runTest {
            val service = workspace { _, _ -> error("Unexpected request") }
            model.pairing.signIn(service, "local", null)
            current = running(version = 5, question = "q2", state = "failed")
            model.navigation.poll()
            val summary = ui.sessions.single()
            assertEquals("q2", summary.question?.id)
            assertEquals("failed", summary.compaction?.state)
            assertNull(ui.selected)
        }
}
