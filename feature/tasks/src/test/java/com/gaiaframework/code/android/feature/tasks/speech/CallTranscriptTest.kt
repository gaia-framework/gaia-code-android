package com.gaiaframework.code.android.feature.tasks.speech

import com.gaiaframework.code.VoiceMessage
import org.junit.Assert.assertEquals
import org.junit.Test

class CallTranscriptTest {
    private val receipt = VoiceMessage("server", "assistant", "Code · Follow-up queued.", at = "2026-10-15T12:00:00Z")
    private val clip = VoiceMessage("spoken", "assistant", "Follow-up queued.", true, "2026-10-15T12:00:02Z")

    @Test fun exactAdjacentEchoKeepsThePlayableMessageInEitherOrder() {
        for (pair in listOf(listOf(receipt, clip), listOf(clip, receipt))) {
            val merged = pair.callLines().single()
            assertEquals(pair.first().id, merged.key)
            assertEquals(clip, merged.source)
            assertEquals(clip.text, merged.text)
        }
    }

    @Test fun groupByOpaqueCallIdAndLabelStatusesWithoutInferringCallBoundaries() {
        val first = receipt.copy(callId = "first", kind = "status")
        val second = clip.copy(callId = "second", kind = "speech")
        val groups = listOf(first, second, receipt, clip).callGroups()
        assertEquals(listOf("first", "second", null), groups.map { it.callId })
        assertEquals(listOf(true, false, true), groups.map { it.lines.single().receipt })
        assertEquals(2, listOf(first, second).callLines().size)
        assertEquals(false, listOf(receipt.copy(kind = "speech")).callLines().single().receipt)
    }

    @Test fun collapsedParagraphsRetainTheOriginalStatusAndTheRecording() {
        val formatted = receipt.copy(text = "Code · Review ready.\n\nNo files changed.", kind = "status")
        val recording = clip.copy(text = "Review ready. No files changed.", kind = "speech")
        val line = listOf(formatted, recording).callLines().single()
        assertEquals("Review ready.\n\nNo files changed.", line.text)
        assertEquals(recording, line.source)
        val other = recording.copy(text = "Review ready. One file changed.")
        assertEquals(2, listOf(formatted, other).callLines().size)
    }

    @Test fun quotedProviderEchoMatchesInEitherOrderAndPrefersLiteralReceipt() {
        for (text in listOf("\"Follow-up queued.\"", "“Follow-up queued.”")) {
            val audio = clip.copy(text = text)
            for (pair in listOf(listOf(receipt, audio), listOf(audio, receipt))) {
                val line = pair.callLines().single()
                assertEquals(audio, line.source)
                assertEquals(clip.text, line.text)
            }
            val regular = receipt.copy(callId = "a")
            val literal = regular.copy(id = "literal", text = "Code · $text")
            val recording = audio.copy(callId = "a")
            val rows = listOf(regular, literal, recording).callLines()
            assertEquals(listOf(regular, recording), rows.map { it.source })
            assertEquals(text, rows.last().text)
        }
    }

    @Test fun quoteFallbackNeverRewritesReceiptsOrCrossesTurns() {
        val quoted = clip.copy(text = "“Follow-up queued.”")
        val malformed = listOf("“Follow-up queued.\"", "“Follow-up” queued.", "“Follow-up not queued.”", "““Follow-up queued.””")
        for (text in malformed) {
            assertEquals(2, listOf(receipt, clip.copy(text = text)).callLines().size)
        }
        assertEquals(2, listOf(receipt.copy(text = "Code · ${quoted.text}"), clip).callLines().size)
        assertEquals(2, listOf(receipt, quoted.copy(callId = "other")).callLines().size)
        val user = VoiceMessage("user", "user", "Again?")
        assertEquals(3, listOf(receipt, user, quoted).callLines().size)
    }

    @Test fun delayedTranscriptKeepsItsCallAndTiedRowsKeepArrivalOrder() {
        val reply = clip.copy(callId = "current")
        val user = receipt.copy(id = "user", speaker = "user", callId = "current", text = "Please start.")
        val other = user.copy(id = "another", text = "One more detail.")
        val live = listOf(reply, user, other)
        assertEquals(listOf(user, other, reply), live.callLines().map { it.source })
        assertEquals(1, (listOf(receipt, user, other, reply)).liveStart(reply.id))
        assertEquals(3, live.liveStart(null))
    }

    @Test fun differentWordsSpeakersAndDistantOrUncertainTimesStaySeparate() {
        val candidates =
            listOf(
                clip.copy(speaker = "user"),
                clip.copy(text = "Follow-up not queued."),
                clip.copy(clip = false),
                clip.copy(at = "2026-10-15T12:01:00Z"),
                clip.copy(at = "invalid"),
                clip.copy(at = null),
            )
        for (row in candidates) {
            assertEquals(2, listOf(receipt, row).callLines().size)
        }
        val user = VoiceMessage("asked", "user", "What happened?")
        assertEquals(3, listOf(receipt, user, clip).callLines().size)
        assertEquals(2, listOf(clip, clip.copy(id = "second")).callLines().size)
    }

    @Test fun severalStatusUpdatesCanPrecedeRecordingsWithoutDuplicateRows() {
        val queued = receipt.copy(callId = "current", kind = "status")
        val ready = queued.copy(id = "second", text = "Code · Ready for review.")
        val firstClip = clip.copy(callId = "current", kind = "speech")
        val secondClip = firstClip.copy(id = "done", text = "Ready for review.")
        val rows = listOf(queued, ready, firstClip, secondClip).callLines()

        assertEquals(listOf(queued.id, ready.id), rows.map { it.key })
        assertEquals(listOf(firstClip, secondClip), rows.map { it.source })
        assertEquals(listOf(true, true), rows.map { it.receipt })
    }

    @Test fun delayedRecordingsCannotReachAcrossUsersUnrelatedAnswersOrOtherCalls() {
        val status = receipt.copy(callId = "a", kind = "status")
        val other = status.copy(id = "another", text = "Code · Still working.")
        val audio = clip.copy(callId = "a", kind = "speech")
        val boundaries =
            listOf(
                audio.copy(id = "user", speaker = "user", clip = false, text = "How is it going?"),
                audio.copy(id = "answer", text = "Here is the plan."),
                other.copy(id = "external", callId = "b"),
            )
        for (boundary in boundaries) {
            val messages = listOf(status, other, boundary, audio)
            assertEquals(messages, messages.callLines().map { it.source })
        }
        val legacy = listOf(receipt, other.copy(callId = null), clip)
        assertEquals(legacy, legacy.callLines().map { it.source })
    }

    @Test fun aMergedReplyCannotSwallowTheNextUnrecordedMessage() {
        val later = clip.copy(id = "later", clip = false)
        val rows = listOf(receipt, clip, later).callLines()
        assertEquals(listOf(clip, later), rows.map { it.source })
    }
}
