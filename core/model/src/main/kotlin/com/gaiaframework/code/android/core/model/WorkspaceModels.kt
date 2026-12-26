package com.gaiaframework.code.android.core.model

import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.DebugRuntime
import com.gaiaframework.code.DebugSnapshot
import kotlinx.serialization.Serializable

@Serializable class Grant(
    val token: String,
    val expiresAt: String,
    val renewable: Boolean = false,
) {
    init {
        require(token.matches(Regex("gc_[A-Za-z0-9_-]{43}")))
    }
}

@Serializable class GrantValidity(
    val expiresAt: String,
    val renewable: Boolean,
)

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
    val dap: Boolean = false,
    val debug: DebugSnapshot? = null,
    val adapters: List<DebugRuntime>? = null,
    val debugOnly: Boolean = false,
    val idleTimeoutSeconds: Int? = null,
) {
    val runtimes get() = if (dap) adapters ?: DebugRuntime.legacy else emptyList()

    // Older hosts can briefly expose the previous pause while a new stack is arriving.
    val awaitingInspection get() =
        debug?.paused == true &&
            debug.threadId == null &&
            debug.line == null &&
            debug.reason == null &&
            debug.frames.isEmpty()
}

@Serializable
data class DebugLaunch(
    val runtime: String,
    val path: String,
    val mode: String?,
    val lines: List<Int>,
    val breakpointPath: String? = null,
)

@Serializable data class Exchange(
    val question: String,
    val answer: String,
)
