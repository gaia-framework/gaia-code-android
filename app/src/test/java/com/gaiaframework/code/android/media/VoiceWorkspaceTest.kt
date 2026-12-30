package com.gaiaframework.code.android.media

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.domain.Appearance
import com.gaiaframework.code.android.core.domain.PcmSpeaker
import com.gaiaframework.code.android.core.domain.SpeechDevice
import com.gaiaframework.code.android.core.domain.SpeechPreferences
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.speech.SpeechActions
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable

class VoiceWorkspaceTest : WorkbenchFixture() {
    private val catalog =
        """{"calls":[{"provider":"test","model":"live","label":"Live",
            "voices":[{"id":"one","label":"One"},{"id":"two","label":"Two"}]}]}"""

    @Test fun callFollowsTheSameTaskAcrossTabsAndClosesOnExit() =
        runTest {
            val device = SilentDevice()
            val model = WorkbenchViewModel(HttpConnections, device)
            var stops = 0
            val backend =
                service { path, _ ->
                    when (path) {
                        "code/speech" -> CodeReply(200, catalog)
                        "code/voice/start" -> CodeReply(200, """{"id":"call"}""")
                        "code/voice/exchange" -> awaitCancellation()
                        "code/voice/stop" -> {
                            stops++
                            CodeReply(200, """{"closed":true}""")
                        }
                        else -> error("Unexpected request for $path")
                    }
                }
            model.pairing.signIn(backend, "local", "demo")
            val speech = requireNotNull(model.speech)
            speech.start()
            try {
                val preferences = speech.state.value.preferences
                val voice = requireNotNull(preferences.calling)
                speech.update(preferences.copy(calling = voice.copy(voice = "two")))
                assertEquals(voice, speech.state.value.callingChoice)
                speech.update(preferences.copy(appearance = Appearance.DARK))
                assertEquals(Appearance.DARK, speech.state.value.preferences.appearance)

                for (tab in listOf(Panel.CHANGES, Panel.FILES, Panel.TASK)) {
                    model.editor.panel(tab)
                    assertEquals(tab, model.state.value.panel)
                    assertTrue(speech.state.value.active)
                    assertTrue(device.focused)
                    assertEquals(0, stops)
                }
            } finally {
                model.navigation.selectId(null)
            }
            assertFalse(speech.state.value.active)
            device.released.await()
            assertFalse(device.focused)
            assertEquals(1, stops)
        }

    @Test fun changingHostEndsTheCallEvenWhenTheTaskIdIsUnchanged() =
        runTest {
            val device = SilentDevice()
            val model = WorkbenchViewModel(HttpConnections, device)
            var detail = task
            var stops = 0
            val backend =
                HttpWorkspace { path, _ ->
                    when (path) {
                        "code/capabilities" -> CodeReply(200, permissions)
                        "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                        "code/sessions/demo" -> CodeReply(200, detail)
                        "code/speech" -> CodeReply(200, catalog)
                        "code/voice/start" -> CodeReply(200, """{"id":"call"}""")
                        "code/voice/exchange" -> awaitCancellation()
                        "code/voice/stop" -> {
                            stops++
                            CodeReply(200, """{"closed":true}""")
                        }
                        else -> error(path)
                    }
                }
            model.pairing.signIn(backend, "local", "demo")
            val speech = requireNotNull(model.speech)
            speech.start()
            assertTrue(device.focused)
            detail = task.replace("Lab", "Other host")
            model.navigation.poll()
            val selected = requireNotNull(model.state.value.selected)
            assertEquals("Other host", selected.host)
            assertFalse(speech.state.value.active)
            device.released.await()
            assertFalse(device.focused)
            assertEquals(1, stops)
        }

    private suspend fun SpeechActions.loadedCalls() = state.first { !it.loadingHistory }.messages

    @Test fun disabledHistorySkipsReadsWithoutHidingTranscriptsOnProviderFreeHosts() =
        runTest {
            val model = WorkbenchViewModel(HttpConnections, SilentDevice())
            var enabled = false
            var requests = 0
            val backend =
                service { path, _ ->
                    when (path) {
                        "code/speech" -> CodeReply(200, """{"calls":[],"tts":[],"historyEnabled":$enabled}""")
                        "code/voice/history?sessionId=demo&limit=80" -> {
                            requests++
                            CodeReply(200, """{"messages":[{"id":"saved","speaker":"user","text":"Earlier call"}]}""")
                        }
                        else -> error(path)
                    }
                }
            model.pairing.signIn(backend, "local", "demo")
            val speech = requireNotNull(model.speech)
            speech.loadHistory(automatic = true)
            assertTrue(speech.loadedCalls().isEmpty())
            assertEquals(0, requests)

            enabled = true
            speech.refresh()
            speech.loadHistory(automatic = true)
            assertEquals("saved", speech.loadedCalls().single().id)
            assertEquals(1, requests)
        }

    @Test fun returningFromAnotherTabKeepsTheEarlierCallPage() =
        runTest {
            val model = WorkbenchViewModel(HttpConnections, SilentDevice())
            val history = "code/voice/history?sessionId=demo&limit=80"
            val latest = """{"id":"new","speaker":"user","text":"Recent message"}"""
            val earlier = """{"id":"old","speaker":"user","text":"Earlier message"}"""
            val backend =
                service { path, _ ->
                    when (path) {
                        "code/speech" -> CodeReply(200, catalog)
                        history -> CodeReply(200, """{"messages":[$latest],"before":"new"}""")
                        "$history&before=new" -> CodeReply(200, """{"messages":[$earlier],"after":"old"}""")
                        "$history&after=old" -> CodeReply(200, """{"messages":[$latest],"before":"new"}""")
                        else -> error(path)
                    }
                }
            model.pairing.signIn(backend, "local", "demo")
            val speech = requireNotNull(model.speech)

            suspend fun visible() = speech.loadedCalls().single().id
            speech.loadHistory(automatic = true)
            assertEquals("new", visible())
            speech.previousCalls()
            assertEquals("old", visible())
            model.editor.panel(Panel.CHANGES)
            model.editor.panel(Panel.TASK)
            speech.loadHistory(automatic = true)
            assertEquals("old", visible())
            speech.nextCalls()
            assertEquals("new", visible())
        }

    @Test fun addingASavedMessageRechecksTheTaskCurrentPageAndDraftLength() =
        runTest {
            val model = WorkbenchViewModel(HttpConnections, SilentDevice())
            var rows = """{"id":"reply","speaker":"assistant","text":"Code · Done"}"""
            val backend =
                service { path, _ ->
                    when (path) {
                        "code/speech" -> CodeReply(200, catalog)
                        "code/voice/history?sessionId=demo&limit=80" -> CodeReply(200, """{"messages":[$rows]}""")
                        else -> error(path)
                    }
                }
            model.pairing.signIn(backend, "local", "demo")
            val session = requireNotNull(model.state.value.selected)
            val speech = requireNotNull(model.speech)
            speech.loadHistory()
            val row = speech.loadedCalls().single()
            val draft = "a".repeat(3995)
            model.tasks.draft(draft)
            assertFalse(model.tasks.insertVoiceMessage(session.copy(host = "Other"), row, "Done"))
            assertTrue(model.tasks.insertVoiceMessage(session, row, "Done"))
            assertEquals("$draft\nDone", model.state.value.taskDraft)
            assertFalse(model.tasks.insertVoiceMessage(session, row, "Done"))
            assertEquals("$draft\nDone", model.state.value.taskDraft)
            assertTrue("4,000" in requireNotNull(model.state.value.error))

            model.tasks.draft("Keep")
            rows = ""
            speech.loadHistory()
            assertTrue(speech.loadedCalls().isEmpty())
            assertFalse(model.tasks.insertVoiceMessage(session, row, "Done"))
            assertEquals("Keep", model.state.value.taskDraft)
        }

    @Test fun refreshingVoicesKeepsRemovedReaderInactiveAndPreservesSavedChoice() =
        runTest {
            val model = WorkbenchViewModel(HttpConnections, SilentDevice())
            val updated = CompletableDeferred<CodeReply>()
            val reader = catalog.replace("\"calls\"", "\"tts\"")
            var first = true
            val backend =
                service { path, _ ->
                    check(path == "code/speech")
                    if (first) {
                        first = false
                        CodeReply(200, reader)
                    } else {
                        updated.await()
                    }
                }
            model.pairing.signIn(backend, "local", "demo")
            val speech = requireNotNull(model.speech)
            assertTrue(speech.state.value.readingChoice != null)
            speech.refresh()
            assertTrue(speech.state.value.loading)
            speech.update(SpeechPreferences(appearance = Appearance.DARK))
            assertEquals(Appearance.SYSTEM, speech.state.value.preferences.appearance)
            updated.complete(CodeReply(200, "{}"))
            assertFalse(speech.state.value.loading)
            assertEquals(null, speech.state.value.readingChoice)
            val savedReader = speech.state.value.preferences.reading
            assertEquals("test", savedReader?.provider)
        }

    @Test
    fun linkedCallDrainsBeforeShowingOnlyTheExactPrepaidCreditNotice() =
        runTest {
            val credits = "The voice provider is out of prepaid credits. Choose another provider in Speech settings."
            val disconnected = "The call disconnected. Check your connection and start another call."
            val cases =
                listOf(
                    credits to credits,
                    "$credits Private provider details" to disconnected,
                    "Internal provider error" to disconnected,
                    null to disconnected,
                )

            for ((detail, expected) in cases) {
                val device = SilentDevice()
                val model = WorkbenchViewModel(HttpConnections, device)
                val speech = requireNotNull(model.speech)
                var stops = 0
                val message = detail?.let { ""","message":"$it"""" }.orEmpty()
                val backend =
                    service { path, _ ->
                        when (path) {
                            "code/speech" -> CodeReply(200, catalog)
                            "code/voice/start" -> CodeReply(200, """{"id":"call"}""")
                            "code/voice/exchange" ->
                                CodeReply(
                                    200,
                                    """{"ready":false,"closed":true,"sessionId":"demo","events":[
                                        {"type":"audio","pcm":"AAAAAA=="},{"type":"error"$message}]}""",
                                )
                            "code/voice/stop" -> {
                                assertEquals(4, device.drainedBytes)
                                assertEquals(null, speech.state.value.problem)
                                stops++
                                CodeReply(200, """{"closed":true}""")
                            }
                            "code/voice/history?sessionId=demo&limit=80" -> CodeReply(200, """{"messages":[]}""")
                            else -> error("Unexpected request for $path")
                        }
                    }

                model.pairing.signIn(backend, "local", "demo")
                speech.start()
                val ended = speech.state.first { !it.active && !it.loadingHistory }

                assertEquals(expected, ended.problem)
                assertEquals(1, stops)
                assertFalse(device.focused)
            }
        }

    private class SilentDevice : SpeechDevice {
        val released = CompletableDeferred<Unit>()
        var focused = false
        var drainedBytes = 0

        override fun focus(
            call: Boolean,
            lost: () -> Unit,
        ): Closeable {
            check(call && !focused)
            focused = true
            return Closeable {
                focused = false
                released.complete(Unit)
            }
        }

        override fun restore(
            server: String,
            account: String,
        ) = SpeechPreferences()

        override fun save(
            server: String,
            account: String,
            preferences: SpeechPreferences,
        ) = Unit

        override suspend fun play(bytes: ByteArray) = error("No media in a pending call")

        override fun microphone() = error("A pending call must not capture audio")

        override fun speaker() =
            object : PcmSpeaker {
                private var bytes = 0

                override fun flush() = Unit

                override suspend fun write(samples: ByteArray) {
                    bytes += samples.size
                }

                override suspend fun drain() {
                    drainedBytes = bytes
                }

                override fun close() = Unit
            }
    }
}
