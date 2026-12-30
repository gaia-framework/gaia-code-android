package com.gaiaframework.code.android.core.data.network

import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeSpeech
import com.gaiaframework.code.CodeTransport
import com.gaiaframework.code.DebugRequest
import com.gaiaframework.code.android.core.domain.SpeechAvailability
import com.gaiaframework.code.android.core.domain.WorkspaceRepository
import com.gaiaframework.code.android.core.model.Exchange
import com.gaiaframework.code.android.core.model.FILE_QUERY_LIMIT
import com.gaiaframework.code.android.core.model.FileBrowser
import com.gaiaframework.code.android.core.model.FilePage
import com.gaiaframework.code.android.core.model.Grant
import com.gaiaframework.code.android.core.model.GrantValidity
import com.gaiaframework.code.android.core.model.PAGE_SIZE
import com.gaiaframework.code.android.core.model.Shell
import com.gaiaframework.code.android.core.model.Source
import com.gaiaframework.code.android.core.model.TerminalResult
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID

@Serializable private class Messages(
    val messages: List<Exchange>,
)

@Serializable private class SpeechFeatures(
    val historyEnabled: Boolean = true,
)

class HttpWorkspace(
    private val transport: CodeTransport,
) : WorkspaceRepository {
    override val sessions = CodeClient(transport)
    override val speech = CodeSpeech(transport)
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun speechAvailability(): SpeechAvailability {
        // Preserve the optional history flag from the same response as the SDK's validated
        // catalog. Older servers can serve saved transcripts even with no current providers.
        var historyEnabled = true
        val discovery =
            CodeSpeech { route, body ->
                transport.exchange(route, body).also { reply ->
                    if (reply.status in 200..299) historyEnabled = json.decodeFromString<SpeechFeatures>(reply.json).historyEnabled
                }
            }
        return SpeechAvailability(discovery.catalog(), historyEnabled)
    }

    private suspend inline fun <reified T> fetch(
        route: String,
        body: JsonObject? = null,
    ): T {
        val result = transport.exchange("code/$route", body?.toString())
        if (result.status !in 200..299) throw CodeFailure(result.status)
        return json.decodeFromString<T>(result.json)
    }

    override suspend fun pair(code: String): Grant =
        fetch<Grant>("exchange", buildJsonObject { put("code", code.trim()) }).also {
            require(Instant.parse(it.expiresAt) > Instant.now())
        }

    override suspend fun renew(): GrantValidity = fetch("renew", buildJsonObject {})

    override suspend fun revoke() {
        if (transport.exchange("code/logout", "{}").status !in setOf(200, 204, 401)) throw IOException()
    }

    private fun segment(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun at(s: CodeSession): String {
        require(s.id.isNotBlank() && s.id !in listOf(".", "..") && '/' !in s.id && '\\' !in s.id)
        return "sessions/${segment(s.id)}"
    }

    override suspend fun tree(
        s: CodeSession,
        browser: FileBrowser,
    ): FilePage {
        val query = browser.query.trim()
        require(query.length <= FILE_QUERY_LIMIT)
        val path =
            buildString {
                append("code/${at(s)}/tree?limit=$PAGE_SIZE")
                if (query.isNotEmpty()) append("&q=${segment(query)}")
                browser.cursor?.let { append("&cursor=${segment(it)}") }
            }
        val reply = transport.exchange(path, null)
        val legacy = reply.status == 400 && browser.cursor == null && query.isEmpty()
        val result = if (legacy) transport.exchange(path.substringBefore('?'), null) else reply
        if (result.status != 200) throw CodeFailure(result.status)
        return decodePage(json, result.json, browser, legacy)
    }

    override suspend fun source(
        s: CodeSession,
        path: String,
    ) = fetch<Source>("${at(s)}/file?path=${segment(path)}").also {
        require(path == it.path && it.revision.isNotBlank())
    }

    private fun command(
        s: CodeSession,
        values: JsonObjectBuilder.() -> Unit,
    ) = buildJsonObject {
        require(s.state == "review")
        put("requestId", UUID.randomUUID().toString())
        put("version", s.version)
        values()
    }

    override suspend fun save(
        s: CodeSession,
        source: Source,
        text: String,
    ): CodeSession =
        fetch(
            "${at(s)}/file",
            command(s) {
                put("path", source.path)
                put("content", text)
                put("revision", source.revision)
            },
        )

    override suspend fun stage(
        s: CodeSession,
        path: String,
        stage: Boolean,
        hunk: String?,
    ): CodeSession =
        fetch(
            "${at(s)}/actions",
            command(s) {
                put("revision", requireNotNull(s.review).revision)
                val action = if (stage) "stage" else "unstage"
                put("action", if (hunk == null) action else action + "Hunk")
                if (hunk != null) put("hunk", hunk)
                put("path", path)
            },
        )

    override suspend fun preview(
        s: CodeSession,
        checkpoint: String,
    ): CodeReview {
        require(checkpoint in s.checkpoints)
        return fetch("${at(s)}/restore-preview?checkpoint=${segment(checkpoint)}")
    }

    override suspend fun restore(
        s: CodeSession,
        checkpoint: String,
    ): CodeSession {
        require(checkpoint in s.checkpoints)
        return fetch(
            "${at(s)}/actions",
            command(s) {
                put("action", "restore")
                put("checkpoint", checkpoint)
                put("revision", requireNotNull(s.review).revision)
            },
        )
    }

    override suspend fun snapshot(s: CodeSession): CodeSession {
        require(s.review == null)
        val base = requireNotNull(s.interruptedBase).also { require(it.isNotBlank()) }
        return interrupted(s, "snapshot", base).also { require(it.state == "blocked" && it.review != null) }
    }

    override suspend fun recover(s: CodeSession): CodeSession =
        interrupted(s, "recover", requireNotNull(s.review).revision).also { require(it.state == "review" && it.review != null) }

    private suspend fun interrupted(
        s: CodeSession,
        action: String,
        revision: String,
    ): CodeSession {
        require(s.state == "blocked" && revision.isNotBlank())
        return fetch<CodeSession>(
            "${at(s)}/actions",
            buildJsonObject {
                put("action", action)
                put("requestId", UUID.randomUUID().toString())
                put("version", s.version)
                put("revision", revision)
            },
        ).also { require(it.id == s.id && it.version > s.version) }
    }

    override suspend fun discuss(
        s: CodeSession,
        question: String?,
    ) = fetch<Messages>(
        "${at(s)}/side",
        question?.let {
            buildJsonObject {
                put("requestId", UUID.randomUUID().toString())
                put("question", it)
            }
        },
    ).messages

    override suspend fun run(
        s: CodeSession,
        input: String,
    ): TerminalResult = fetch("${at(s)}/terminal", command(s) { put("command", input) })

    private fun lease(
        s: CodeSession,
        op: String,
        shell: Shell?,
        line: String? = null,
        debugOnly: Boolean = false,
    ) = buildJsonObject {
        require(!debugOnly || op == "open")
        put("op", op)
        if (debugOnly) put("debugOnly", true)
        if (op == "open") put("version", s.version) else put("id", requireNotNull(shell).id)
        if (op == "interrupt" || op == "line") {
            require(!requireNotNull(shell).debugOnly)
            put("sequence", shell.sequence)
        }
        if (op == "line") {
            require(!line.isNullOrBlank() && line.none { it.isISOControl() })
            put("line", line)
        }
    }

    override suspend fun shell(
        s: CodeSession,
        op: String,
        shell: Shell?,
        line: String?,
        debugOnly: Boolean,
    ) = fetch<Shell>("${at(s)}/shell", lease(s, op, shell, line, debugOnly)).also {
        require(op == "open" || (it.id == shell?.id && it.sequence >= shell.sequence && it.revision == shell.revision))
    }

    override suspend fun debug(
        s: CodeSession,
        shell: Shell,
        request: DebugRequest,
    ): Shell {
        require(shell.dap && request.allowed(shell.debug, shell.adapters))
        val result = fetch<Shell>("${at(s)}/shell", request.payload(shell.id, shell.sequence))
        if (result.id != shell.id || result.sequence <= shell.sequence || result.revision != shell.revision || !result.dap) {
            throw CodeFailure(409)
        }
        return result
    }

    override suspend fun close(
        s: CodeSession,
        shell: Shell,
    ) {
        require(fetch<JsonObject>("${at(s)}/shell", lease(s, "close", shell))["closed"]?.jsonPrimitive?.boolean == true)
    }
}
