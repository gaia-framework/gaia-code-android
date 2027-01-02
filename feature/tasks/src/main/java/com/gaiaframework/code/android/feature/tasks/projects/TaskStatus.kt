package com.gaiaframework.code.android.feature.tasks.projects

import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.rawAttention

internal val CodeSession.checkFailed get() = state == "review" && rawAttention() == "failure"

internal fun CodeSession.taskStatus() = if (checkFailed) "Checks failed" else taskStatusLabel(state)

/** The agent has finished. Reviewing or publishing the changes is a separate action. */
internal fun taskStatusLabel(state: String) =
    when (state) {
        "review" -> "Completed"
        else -> state.replaceFirstChar { it.uppercase() }
    }

internal fun taskMessage(
    state: String,
    message: String?,
    latestSummary: String? = null,
    pullRequests: Set<String> = emptySet(),
): String? {
    val text = message?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val summary = latestSummary?.trim()
    if (summary == text || state == "review" && summary != null && summary.repeatsPublication(text, pullRequests)) return null
    val status = text.removeSuffix(".")
    if (status.equals(state, ignoreCase = true)) return null
    if (state == "review" && status == "Draft pull request opened" && pullRequests.size == 1) return null
    if (state == "review" &&
        (status.equals("Ready for review", ignoreCase = true) || status.equals(taskStatusLabel(state), ignoreCase = true))
    ) {
        return null
    }
    return text
}

/** Only the final status paragraph followed by verified PR links duplicates a publication message. */
private fun String.repeatsPublication(
    message: String,
    pullRequests: Set<String>,
): Boolean {
    val footer = lastIndexOf("\n\n- [")
    if (footer < 0 || pullRequests.isEmpty()) return false
    val report = substring(0, footer)
    if (report != message && !report.endsWith("\n\n$message")) return false
    return substring(footer + 2).lineSequence().all { line ->
        line.startsWith("- [") && line.endsWith(')') && line.substringAfter("](", "").dropLast(1) in pullRequests
    }
}
