package com.gaiaframework.code.android.core.model

import com.gaiaframework.code.CodeSession
import kotlinx.serialization.Serializable

@Serializable class Grant(
    val token: String,
    val expiresAt: String,
) {
    init {
        require(token.matches(Regex("gc_[A-Za-z0-9_-]{43}")))
    }
}

@Serializable data class Source(
    val path: String,
    val content: String,
    val revision: String,
)

@Serializable data class TerminalResult(
    val output: String,
    val exitCode: Int,
    val session: CodeSession,
)

@Serializable data class Shell(
    val id: String,
    val sequence: Long,
    val output: String,
    val revision: String,
)

@Serializable data class Exchange(
    val question: String,
    val answer: String,
)
