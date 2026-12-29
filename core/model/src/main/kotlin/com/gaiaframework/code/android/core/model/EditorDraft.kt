package com.gaiaframework.code.android.core.model

import kotlinx.serialization.Serializable

/** One independently sealed draft per file, bound to the paired checkout. */
@Serializable
class EditorDraft(
    val path: String,
    val revision: String,
    val version: Long,
    val text: String,
    val mergeRevision: String? = null,
)

data class DraftTarget(
    val server: String,
    val host: String,
    val target: String,
    val task: String,
)
