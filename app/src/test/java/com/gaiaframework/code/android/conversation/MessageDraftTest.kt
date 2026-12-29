package com.gaiaframework.code.android.conversation

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.conversation.HistoryMessage.PROMPT
import com.gaiaframework.code.android.feature.session.conversation.HistoryMessage.REPLY
import com.gaiaframework.code.android.feature.session.conversation.showsFollowUp
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageDraftTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val ui get() = model.state.value
    private val actions get() = model.tasks
    private var host = "Lab"
    private val history =
        ""","history":[{"prompt":"  Keep this\n    indentation.","summary":"First\r\n\r\n  Last"},
            {"prompt":"Run the tests","summary":"Results"}]"""

    private suspend fun open(
        running: Boolean = false,
        extra: String = "",
    ) {
        val base = if (running) task.replace("\"review\",\"version\"", "\"running\",\"attempt\":\"a1\",\"version\"") else task
        val demo = base.dropLast(1) + history + extra + "}"
        val other = task.replace("\"demo\"", "\"other\"")
        val service =
            HttpWorkspace { path, body ->
                check(body == null)
                val result =
                    when (path) {
                        "code/capabilities" -> permissions.dropLast(1) + ""","questions":true}"""
                        "code/sessions" -> """{"sessions":[$demo,$other]}"""
                        "code/sessions/demo" -> demo.replace("\"host\":\"Lab\"", "\"host\":\"$host\"")
                        "code/sessions/demo/history?start=0" -> {
                            val prior = """{"prompt":"Original","summary":"Initial result"}"""
                            """{"historyStart":0,"historyTotal":3,"history":[$prior,$prior,$prior]}"""
                        }
                        "code/sessions/other" -> other
                        else -> error("Unexpected request to $path")
                    }
                CodeReply(200, result)
            }

        model.pairing.signIn(service, "local", "demo")
    }

    @Test
    fun reuseAndQuoteKeepFormattingAndNeverSend() =
        runTest {
            open()
            val task = requireNotNull(ui.selected)
            actions.draft(" \t")
            assertTrue(actions.insertMessage(task, 0, PROMPT, null))
            assertEquals("  Keep this\n    indentation.", ui.taskDraft)
            assertTrue(actions.insertMessage(task, 0, REPLY, null))
            assertEquals("  Keep this\n    indentation.\n\n> First\n> \n>   Last\n\n", ui.taskDraft)
            assertTrue(ui.error == null && ui.attemptedTurn == null && ui.attemptedQueue == null)
        }

    @Test
    fun rejectedInsertionsKeepTheDraftAndRespectTheUtf16Limit() =
        runTest {
            open()
            val task = requireNotNull(ui.selected)
            val prefix = "😀".repeat(1993) + "a"
            actions.draft(prefix)

            assertFalse(actions.insertMessage(task, -1, REPLY, null))
            assertFalse(actions.insertMessage(task, 2, PROMPT, null))
            assertTrue(actions.insertMessage(task, 1, REPLY, null))
            assertEquals(4000, ui.taskDraft.length)
            assertFalse(actions.insertMessage(task, 1, PROMPT, null))
            assertEquals("$prefix\n\n> Results\n\n", ui.taskDraft)
            assertTrue("4,000" in requireNotNull(ui.error))
        }

    @Test
    fun pendingQuestionsAndRunningTurnsKeepTheirOwnControls() =
        runTest {
            open(running = true, extra = ""","question":{"id":"q","text":"Which tests?","options":["All"]}""")
            val session = requireNotNull(ui.selected)
            assertFalse(actions.insertMessage(session, 0, REPLY, null))
            assertFalse(actions.insertMessage(session, 0, REPLY, "old"))
            assertFalse(actions.insertMessage(session, 1, REPLY, "q"))
            assertTrue(actions.insertMessage(session, 1, PROMPT, "q"))
            assertTrue(actions.insertMessage(session, 0, REPLY, "q"))
            assertEquals("Run the tests\n\n> First\n> \n>   Last\n\n", ui.taskDraft)
            assertEquals("", ui.agentReply)
            assertFalse(ui.copy(selected = session.copy(queuedPrompt = "Pending")).showsFollowUp("q"))
            assertFalse(ui.copy(selected = session.copy(state = "stopping")).showsFollowUp("q"))
        }

    @Test
    fun olderRowsCanOnlyBeReusedWhileLoaded() =
        runTest {
            open(extra = ""","historyStart":1,"historyTotal":3""")
            val session = requireNotNull(ui.selected)
            assertFalse(actions.insertMessage(session, 0, REPLY, null))

            actions.turns.load(0)
            assertTrue(actions.insertMessage(session, 0, REPLY, null))
            assertEquals("> Initial result\n\n", ui.taskDraft)
        }

    @Test
    fun reselectingTheSameIdOnAnotherHostDoesNotRestoreTheOriginalDraft() =
        runTest {
            open()
            val original = requireNotNull(ui.selected)
            assertTrue(actions.insertMessage(original, 1, PROMPT, null))
            model.navigation.selectId("other")

            host = "Second"
            model.navigation.selectId("demo")
            assertEquals("Second", ui.selected?.host)
            assertFalse(actions.insertMessage(original, 0, REPLY, null))
            actions.editFollowUp(original, null, "stale keyboard input")
            assertEquals("", ui.taskDraft)

            actions.draft("Second host only")
            model.navigation.selectId("other")
            host = "Lab"
            model.navigation.selectId("demo")
            assertEquals("Run the tests", ui.taskDraft)
        }

    @Test
    fun staleHistoryAndKeyboardCallbacksCannotEditAnotherTask() =
        runTest {
            open()
            val original = requireNotNull(ui.selected)
            assertTrue(actions.insertMessage(original, 1, PROMPT, null))

            model.navigation.selectId("other")
            assertEquals("other", ui.selected?.id)
            assertFalse(actions.insertMessage(original, 1, REPLY, null))
            actions.editFollowUp(original, null, "late edit")
            assertEquals("", ui.taskDraft)

            model.navigation.selectId("demo")
            assertEquals("Run the tests", ui.taskDraft)
        }
}
