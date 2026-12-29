package com.gaiaframework.code.android.conversation

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.conversation.AnswerDraft
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ConversationTest : WorkbenchFixture() {
    private val access = permissions.dropLast(1) + ""","questions":true,"groupedQuestions":true,"renameSessions":true,"canCreate":true}"""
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

    private fun workspace(post: suspend (String, String?) -> CodeReply) =
        HttpWorkspace { path, body ->
            when (path) {
                "code/capabilities" -> CodeReply(200, access)
                "code/sessions" -> CodeReply(200, """{"sessions":[$current]}""")
                "code/sessions/demo" -> CodeReply(200, current)
                else -> post(path, body)
            }
        }

    @Test fun dismissingNewTaskDoesNotEvictTheVisibleHistoryPage() =
        runTest {
            val turns = (0 until 40).joinToString { """{"prompt":"Message $it"}""" }
            current = task.dropLast(1) + ""","historyStart":99960,"historyTotal":100000,"history":[$turns]}"""
            var requests = 0
            val service =
                workspace { path, body ->
                    check(path == "code/sessions/demo/history?start=0" && body == null)
                    requests++
                    CodeReply(200, """{"historyStart":0,"historyTotal":100000,"history":[$turns]}""")
                }
            model.pairing.signIn(service, "local", "demo")
            val history = model.tasks.turns
            history.load(1)
            val session = requireNotNull(ui.selected)
            val first = requireNotNull(history.window.value.turn(session, 1))
            assertEquals("Message 1", first.prompt)
            model.tasks.compose()
            assertEquals("one", ui.newTask?.targetId)
            model.tasks.draft(null)
            assertEquals(first, history.window.value.turn(session, 1))
            history.load(1)
            assertEquals(1, requests)
            model.navigation.selectId(null)
            assertNull(history.window.value.turn(session, 1))
        }

    @Test fun groupedAnswerEditsBelongToTheOriginalHost() =
        runTest {
            val items = """[{"id":"a","text":"Color?"},{"id":"b","text":"Size?"}]"""
            val original = running(4).replace(""""options":["Red","Blue"]""", """"items":$items""")
            current = original
            val service = workspace { path, _ -> error(path) }
            model.pairing.signIn(service, "local", "demo")
            model.tasks.answerDraft("q1", "a", AnswerDraft("Blue"))
            model.tasks.questionPage("q1", 1)
            model.navigation.selectId(null)

            current = original.replace("Lab", "Other host")
            model.navigation.selectId("demo")
            val other = requireNotNull(ui.questionDrafts)
            assertEquals(0, other.index)
            assertEquals("", other.answer(other.items.first()).text)
            model.navigation.selectId(null)

            current = original
            model.navigation.selectId("demo")
            val restored = requireNotNull(ui.questionDrafts)
            assertEquals(1, restored.index)
            assertEquals("Blue", restored.answer(restored.items.first()).text)
        }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun noStaleActivityReadAfterRunDisappears() =
        runTest {
            val id = "9816196c-1e12-4742-ba32-65b9fe1d4e2f"
            current = current.dropLast(1) + ""","history":[{"prompt":"test","activity":{
                "id":"run","startedAt":"now","status":"running","entries":[{"id":"$id","kind":"tool",
                "text":"Ran tests","at":"now","operation":"check","state":"completed","hasDetail":true}]}}]}"""
            val response = CompletableDeferred<CodeReply>()
            var reads = 0
            val service =
                workspace { path, body ->
                    check(path == "code/sessions/demo/activity/$id" && body == null)
                    reads++
                    response.await()
                }
            model.pairing.signIn(service, "local", "demo")
            val run = requireNotNull(requireNotNull(ui.selected).history.single().activity)
            val tool = run.entries.single()
            assertNull(model.tasks.activityDetail("other", tool))
            val pending = async { model.tasks.activityDetail(run.id, tool) }
            runCurrent()
            assertFalse(ui.busy)
            assertEquals(1, reads)
            current = running(version = 5)
            model.navigation.poll()
            response.complete(CodeReply(200, """{"output":"PASS","truncated":false}"""))
            assertNull(pending.await())
            assertNull(model.tasks.activityDetail(run.id, tool))
            assertEquals(1, reads)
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

    @Test fun lostQueueConfirmationReconcilesWithoutDuplicatingOrSubstitutingTheAttempt() =
        runTest {
            var writes = 0
            current = running(version = 4).dropLast(1) + ""","attempt":"first"}"""
            val service =
                workspace { path, _ ->
                    check(path == "code/sessions/demo/queue")
                    writes++
                    current = running(version = 5).dropLast(1) + ""","attempt":"first","queuedPrompt":"Verify"}"""
                    throw IOException()
                }
            model.pairing.signIn(service, "local", "demo")
            model.tasks.draft("Verify")
            model.tasks.queue("different")
            assertEquals(0, writes)
            model.tasks.queue("first")
            assertEquals("Verify", ui.taskDraft)
            model.navigation.refresh()
            assertEquals("Verify", ui.selected?.queuedPrompt)
            assertEquals("", ui.taskDraft)
            assertNull(ui.attemptedQueue)
            model.tasks.draft("More")
            model.tasks.queue("first")
            assertEquals(1, writes)
        }
}
