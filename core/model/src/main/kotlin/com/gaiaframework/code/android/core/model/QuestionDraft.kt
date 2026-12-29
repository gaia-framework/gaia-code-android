package com.gaiaframework.code.android.core.model

import kotlinx.serialization.Serializable

/** Only explicit local edits are saved. Prompts, choices and voice drafts come from the current task. */
@Serializable
data class QuestionDraft(
    val group: String,
    val ids: List<String>,
    val index: Int,
    val edits: Map<String, DraftReply>,
)

@Serializable
data class DraftReply(
    val text: String,
    val skipped: Boolean,
)
