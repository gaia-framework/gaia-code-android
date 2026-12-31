package com.gaiaframework.code.android.feature.tasks.activity

import com.gaiaframework.code.Clarification
import com.gaiaframework.code.RunActivity
import com.gaiaframework.code.RunEntry

/** A terminal snapshot may arrive before the last tool's completion event. Never imply success or leave a live spinner. */
internal fun RunActivity.forDisplay(taskState: String?): RunActivity {
    if (taskState == "running" && status == "running" && finishedAt == null) return this
    if (status != "running" && entries.none { it.state == "running" }) return this
    val finalState =
        when {
            status == "stopped" || taskState == "stopped" -> "stopped"
            status == "failed" || taskState == "failed" -> "failed"
            else -> "incomplete"
        }
    val toolState = if (finalState == "stopped") "stopped" else "incomplete"
    return copy(
        status = if (status == "running") finalState else status,
        entries = entries.map { if (it.state == "running") it.copy(state = toolState) else it },
    )
}

internal data class ActivityBlock(
    val entries: List<RunEntry>,
    val summaryNumber: Int = 0,
    val replies: List<Clarification> = emptyList(),
) {
    val first = entries.firstOrNull()
    val tools get() = first?.kind == "tool" && first.operation != null
    val reasoning get() = first?.kind == "reasoning"
    val state get() =
        when {
            entries.isEmpty() -> null
            entries.any { it.state == "running" } -> "running"
            entries.any { it.state == "failed" } -> "failed"
            entries.any { it.state == "stopped" } -> "stopped"
            entries.all { it.state == "completed" } -> "completed"
            else -> null
        }
}

private fun List<RunEntry>.blockEnd(start: Int): Int {
    val first = this[start]
    var end = start + 1
    if (first.kind == "clarification") {
        while (end < size && this[end].kind == first.kind && this[end].at == first.at) end++
    } else if (first.kind == "tool" && first.operation != null) {
        while (end < size && this[end].kind == first.kind && this[end].operation != null) end++
    }
    return end
}

/** IDs index the full turn, even if the beginning of its activity was omitted. Consume each marker once. */
private fun List<RunEntry>.answerBlock(pending: MutableMap<String, Clarification>): ActivityBlock? {
    val replies = mapNotNull { marker -> pending.remove(marker.id)?.let { marker to it } }
    if (replies.isEmpty()) return null
    return ActivityBlock(replies.map { it.first }, replies = replies.map { it.second })
}

/** Preserve append order. In particular, a question separates two otherwise adjacent groups of tools. */
internal fun List<RunEntry>.activityBlocks(
    replies: List<Clarification> = emptyList(),
    omitted: Int = 0,
): List<ActivityBlock> =
    buildList {
        val pending = linkedMapOf<String, Clarification>()
        replies.forEachIndexed { index, reply -> pending["clarification:$index"] = reply }
        var start = 0
        var summaries = 0
        while (start < this@activityBlocks.size) {
            val first = this@activityBlocks[start]
            val end = this@activityBlocks.blockEnd(start)
            val group = this@activityBlocks.subList(start, end)
            when (first.kind) {
                "clarification" -> group.answerBlock(pending)?.let(::add)
                "tool", "progress" -> add(ActivityBlock(group))
                "reasoning" -> if (first.text.isNotBlank()) add(ActivityBlock(group, ++summaries))
            }
            start = end
        }
        // Older servers and trimmed histories may have no event for some replies. Never infer a time.
        if (pending.isNotEmpty()) {
            add(if (omitted > 0) 0 else size, ActivityBlock(emptyList(), replies = pending.values.toList()))
        }
    }

/** A collapsed timer shows at most the most recent tool group and the current progress line. */
internal fun List<ActivityBlock>.visibleBlocks(
    expanded: Boolean,
    reasoning: Boolean,
    active: Boolean,
): List<ActivityBlock> {
    if (expanded) return if (reasoning) this else filterNot { it.reasoning }
    val group = lastOrNull { it.tools }
    val latest = if (active) lastOrNull { !it.reasoning } else null
    return listOfNotNull(group, latest?.takeUnless { it.tools || it.replies.isNotEmpty() })
}

private fun counted(
    count: Int,
    noun: String,
) = when {
    count != 1 -> "$count ${noun}s"
    noun.startsWith("e") -> "an $noun"
    else -> "a $noun"
}

internal fun ActivityBlock.summary(): String {
    val grouped = entries.groupBy { it.operation }
    return grouped.entries
        .joinToString(", ") { (operation, tools) ->
            val files = tools.distinctBy { it.path ?: it.id ?: it }.size
            val running = tools.any { it.state == "running" }
            val incomplete = tools.any { it.state == "failed" || it.state == "stopped" || it.state == "incomplete" }

            fun verb(
                past: String,
                present: String,
                noun: String,
            ) = when {
                incomplete -> counted(tools.size, noun)
                running -> present
                else -> past
            }
            val target = counted(files, "file")
            when (operation) {
                "edit" -> verb("edited $target", "editing $target", "edit")
                "create" -> verb("created $target", "creating $target", "file creation")
                "read" -> verb("read $target", "reading $target", "read")
                "list" -> verb("listed files", "listing files", "file listing")
                "check" -> {
                    val commands = counted(tools.size, "command")
                    verb("ran $commands", "running $commands", "command")
                }
                "diff" -> verb("reviewed changes", "reviewing changes", "diff")
                "debug" -> verb("debugged", "debugging", "debug step")
                "verify" -> if (incomplete) "verification" else verb("verified changes", "verifying changes", "verification")
                "report" -> verb("reported results", "reporting results", "report")
                else -> counted(tools.size, "tool")
            }
        }.replaceFirstChar { it.uppercase() }
}
