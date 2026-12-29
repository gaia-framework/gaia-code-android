package com.gaiaframework.code.android.feature.tasks.activity

import com.gaiaframework.code.RunEntry

internal data class ActivityBlock(
    val entries: List<RunEntry>,
    val summaryNumber: Int = 0,
) {
    val first get() = entries.first()
    val tools get() = first.kind == "tool" && first.operation != null
    val reasoning get() = first.kind == "reasoning"
    val state get() =
        when {
            entries.any { it.state == "running" } -> "running"
            entries.any { it.state == "failed" } -> "failed"
            entries.any { it.state == "stopped" } -> "stopped"
            entries.all { it.state == "completed" } -> "completed"
            else -> null
        }
}

/** Preserve the server order. A progress message or reasoning boundary ends a run of adjacent tools. */
internal fun List<RunEntry>.activityBlocks(): List<ActivityBlock> =
    buildList {
        var start = 0
        var summaries = 0
        while (start < this@activityBlocks.size) {
            val first = this@activityBlocks[start]
            var end = start + 1
            if (first.kind == "tool" && first.operation != null) {
                while (end < this@activityBlocks.size) {
                    val next = this@activityBlocks[end]
                    if (next.kind != "tool" || next.operation == null) break
                    end++
                }
            }
            if (first.kind == "tool" || first.kind == "progress" || first.kind == "reasoning" && first.text.isNotBlank()) {
                val number = if (first.kind == "reasoning") ++summaries else 0
                add(ActivityBlock(this@activityBlocks.subList(start, end), number))
            }
            start = end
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
    return listOfNotNull(group, latest?.takeUnless { it.tools })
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
            val incomplete = tools.any { it.state == "failed" || it.state == "stopped" }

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
                "verify" -> verb("verified changes", "verifying changes", "verification")
                "report" -> verb("reported results", "reporting results", "report")
                else -> counted(tools.size, "tool")
            }
        }.replaceFirstChar { it.uppercase() }
}
