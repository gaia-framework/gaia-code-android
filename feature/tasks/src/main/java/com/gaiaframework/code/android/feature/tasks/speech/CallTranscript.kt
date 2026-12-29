package com.gaiaframework.code.android.feature.tasks.speech

import com.gaiaframework.code.VoiceMessage
import java.time.Duration
import java.time.Instant

internal data class CallLine(
    val key: String,
    val source: VoiceMessage,
    val receipt: Boolean,
    val text: String = if (receipt) source.text.removePrefix(RECEIPT) else source.text,
)

private const val RECEIPT = "Code · "
private val spacing = Regex("\\s+")

internal data class CallGroup(
    val callId: String?,
    val lines: List<CallLine>,
) {
    val key: String get() = callId?.let { "call-$it" } ?: "legacy-calls"
    val startedAt: String? get() = lines.firstNotNullOfOrNull { it.source.at }
    val preview: String? =
        lines
            .firstOrNull { it.source.speaker == "user" && it.text.isNotBlank() }
            ?.text
            ?.trim()
            ?.replace(spacing, " ")
}

// Legacy servers did not report call boundaries. Never guess from pauses or message counts.
internal fun List<VoiceMessage>.callGroups(): List<CallGroup> =
    groupBy { it.callId?.takeIf(String::isNotBlank) }
        .map { (id, messages) -> CallGroup(id, messages.callLines()) }

// A provider can finalize a user transcript after its reply. Reloading sorts by spoken time,
// so the first row received may no longer be first in its call.
internal fun List<VoiceMessage>.liveStart(firstLiveId: String?): Int {
    val first = indexOfFirst { it.id == firstLiveId }
    if (first < 0) return size
    val id = this[first].callId?.takeIf(String::isNotBlank) ?: return first
    return indexOfFirst { it.callId == id }
}

private fun List<VoiceMessage>.inSpokenOrder(): List<VoiceMessage> {
    if (size < 2) return this
    val firstCall = first().callId ?: return this
    val timed =
        map { message ->
            if (message.callId != firstCall || message.at.isNullOrBlank()) return this
            val timestamp = runCatching { Instant.parse(message.at) }.getOrNull() ?: return this
            timestamp to message
        }
    // Kotlin's stable sort preserves arrival order when the timestamps match.
    return timed.sortedBy { it.first }.map { it.second }
}

/** Preserve a status row and attach its recording, even if more statuses arrived first. */
internal fun List<VoiceMessage>.callLines(): List<CallLine> =
    buildList {
        val pending = mutableMapOf<String, ArrayDeque<Int>>()
        for (message in this@callLines.inSpokenOrder()) {
            appendCallMessage(message, pending)
        }
    }

private fun MutableList<CallLine>.appendCallMessage(
    message: VoiceMessage,
    pending: MutableMap<String, ArrayDeque<Int>>,
) {
    val receipt =
        message.speaker == "assistant" &&
            (message.kind == "status" || (message.kind == null && !message.clip && message.text.startsWith(RECEIPT)))
    val line = CallLine(message.id, message, receipt)
    val previous = lastOrNull()
    if (message.callId != previous?.source?.callId) pending.clear()

    // A provider can also send the clip just before its matching receipt.
    if (receipt && previous?.source?.clip == true && previous.echoes(line)) {
        set(lastIndex, CallLine(previous.key, previous.source, true, line.text))
        return
    }
    if (receipt && !message.clip) {
        pending.getOrPut(line.spokenText()) { ArrayDeque() }.addLast(size)
        add(line)
        return
    }
    if (message.speaker == "assistant" && message.clip) {
        val match = pendingReceipt(line, pending)
        if (match != null) {
            val status = get(match)
            set(match, CallLine(status.key, message, true, status.text))
            return
        }
    }

    // A user turn or a distinct voice answer ends the batch. Never pair across it.
    pending.clear()
    add(line)
}

private fun List<CallLine>.pendingReceipt(
    line: CallLine,
    pending: Map<String, ArrayDeque<Int>>,
): Int? {
    // Prefer a literal match when the receipt itself contains deliberate quotes.
    val spoken = line.spokenText()
    for (text in listOfNotNull(spoken, spoken.withoutOuterQuotes())) {
        val candidates = pending[text] ?: continue
        while (candidates.isNotEmpty()) {
            val index = candidates.removeFirst()
            val status = get(index)
            if (line.source.callId.isNullOrBlank() && index != lastIndex) continue
            if (!status.echoes(line)) continue
            return index
        }
    }
    return null
}

private fun CallLine.spokenText() = text.trim().replace(spacing, " ")

/** Some providers quote an entire utterance. Never alter internal punctuation or the displayed receipt. */
private fun String.withoutOuterQuotes(): String? {
    if (length < 3) return null
    val wrapped = first() == '"' && last() == '"' || first() == '“' && last() == '”'
    return if (wrapped) substring(1, lastIndex).trim().takeIf { it.isNotEmpty() } else null
}

private fun CallLine.echoes(next: CallLine): Boolean {
    // Each receipt can consume only one echo. A merged pair already owns its recording.
    if (source.callId != next.source.callId || receipt && source.clip) return false
    if (source.speaker != "assistant" || next.source.speaker != "assistant" || (!receipt && !next.receipt)) return false
    // Spoken versions often flatten line breaks. Preserve the server's original formatting.
    if (source.clip == next.source.clip) return false
    val spoken = if (source.clip) spokenText() else next.spokenText()
    val original = if (source.clip) next.spokenText() else spokenText()
    if (spoken != original && spoken.withoutOuterQuotes() != original) return false
    val first = source.at ?: return false
    val second = next.source.at ?: return false
    return runCatching {
        Duration.between(Instant.parse(first), Instant.parse(second)).abs() <= Duration.ofSeconds(30)
    }.getOrDefault(false)
}
