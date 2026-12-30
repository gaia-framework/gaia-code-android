package com.gaiaframework.code.android.feature.tasks.projects

/** The agent has finished. Reviewing or publishing the changes is a separate action. */
internal fun taskStatusLabel(state: String) =
    when (state) {
        "review" -> "Completed"
        else -> state.replaceFirstChar { it.uppercase() }
    }

internal fun taskMessage(
    state: String,
    message: String?,
): String? {
    val text = message?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val status = text.removeSuffix(".")
    if (status.equals(state, ignoreCase = true)) return null
    if (state == "review" &&
        (status.equals("Ready for review", ignoreCase = true) || status.equals(taskStatusLabel(state), ignoreCase = true))
    ) {
        return null
    }
    return text
}
