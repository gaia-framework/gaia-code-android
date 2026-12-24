package com.gaiaframework.code.android

import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTransport
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Serializable internal class Grant(
    val token: String,
    val expiresAt: String,
) {
    init {
        require(token.matches(Regex("gc_[A-Za-z0-9_-]{43}")))
    }
}

@Serializable internal data class Source(
    val path: String,
    val content: String,
    val revision: String,
)

@Serializable internal data class TerminalResult(
    val output: String,
    val exitCode: Int,
    val session: CodeSession,
)

@Serializable internal data class Shell(
    val id: String,
    val sequence: Long,
    val output: String,
    val revision: String,
)

@Serializable internal data class Exchange(
    val question: String,
    val answer: String,
)

@Serializable private class Messages(
    val messages: List<Exchange>,
)

internal fun endpoint(input: String): HttpUrl {
    val url = input.trim().toHttpUrl()
    require(url.isHttps || (BuildConfig.DEBUG && url.host == "127.0.0.1"))
    require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null)
    require(url.encodedPath.trimEnd('/') in listOf("", "/api/v1"))
    return url.newBuilder().encodedPath("/api/v1/").build()
}

private val network by lazy {
    OkHttpClient
        .Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .readTimeout(150, TimeUnit.SECONDS)
        .callTimeout(155, TimeUnit.SECONDS)
        .build()
}

internal class CodeHttp(
    private val root: HttpUrl,
    private val bearer: String? = null,
) : CodeTransport {
    override suspend fun exchange(
        relativePath: String,
        jsonBody: String?,
    ): CodeReply {
        val url = requireNotNull(root.resolve(relativePath))
        require(url.scheme == root.scheme && url.host == root.host && url.port == root.port)
        require(url.encodedPath.startsWith("/api/v1/code/") && url.username.isEmpty() && url.password.isEmpty())
        require((relativePath == "code/exchange") == (bearer == null))
        val req =
            Request
                .Builder()
                .url(url)
                .apply {
                    if (jsonBody != null) post(jsonBody.toRequestBody("application/json".toMediaType()))
                    if (bearer != null) header("Authorization", "Bearer $bearer")
                }.build()
        return suspendCancellableCoroutine { c ->
            val call = network.newCall(req)
            c.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(
                        call: Call,
                        e: IOException,
                    ) {
                        c.resumeWithException(e)
                    }

                    override fun onResponse(
                        call: Call,
                        response: Response,
                    ) {
                        try {
                            response.use {
                                val body = if (it.isSuccessful) it.body.string() else ""
                                c.resume(CodeReply(it.code, body))
                            }
                        } catch (error: IOException) {
                            c.resumeWithException(error)
                        }
                    }
                },
            )
        }
    }
}

internal class Workspace(
    private val transport: CodeTransport,
) {
    val sessions = CodeClient(transport)
    private val json = Json { ignoreUnknownKeys = true }

    private suspend inline fun <reified T> fetch(
        route: String,
        body: JsonObject? = null,
    ): T {
        val result = transport.exchange("code/$route", body?.toString())
        if (result.status !in 200..299) throw CodeFailure(result.status)
        return json.decodeFromString<T>(result.json)
    }

    suspend fun pair(code: String): Grant =
        fetch<Grant>("exchange", buildJsonObject { put("code", code.trim()) }).also {
            require(Instant.parse(it.expiresAt) > Instant.now())
        }

    suspend fun revoke() {
        if (transport.exchange("code/logout", "{}").status !in setOf(200, 204, 401)) throw IOException()
    }

    private fun segment(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun at(s: CodeSession): String {
        require(s.id.isNotBlank() && s.id !in listOf(".", "..") && '/' !in s.id && '\\' !in s.id)
        return "sessions/${segment(s.id)}"
    }

    suspend fun tree(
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

    suspend fun source(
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

    suspend fun save(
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

    suspend fun stage(
        s: CodeSession,
        path: String,
        stage: Boolean,
        hunk: String? = null,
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

    suspend fun preview(
        s: CodeSession,
        checkpoint: String,
    ): CodeReview {
        require(checkpoint in s.checkpoints)
        return fetch("${at(s)}/restore-preview?checkpoint=${segment(checkpoint)}")
    }

    suspend fun restore(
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

    suspend fun snapshot(s: CodeSession): CodeSession {
        require(s.review == null)
        val base = requireNotNull(s.interruptedBase).also { require(it.isNotBlank()) }
        return interrupted(s, "snapshot", base).also { require(it.state == "blocked" && it.review != null) }
    }

    suspend fun recover(s: CodeSession): CodeSession =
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

    suspend fun discuss(
        s: CodeSession,
        question: String? = null,
    ) = fetch<Messages>(
        "${at(s)}/side",
        question?.let {
            buildJsonObject {
                put("requestId", UUID.randomUUID().toString())
                put("question", it)
            }
        },
    ).messages

    suspend fun run(
        s: CodeSession,
        input: String,
    ): TerminalResult = fetch("${at(s)}/terminal", command(s) { put("command", input) })

    private fun lease(
        s: CodeSession,
        op: String,
        shell: Shell?,
        line: String? = null,
    ) = buildJsonObject {
        put("op", op)
        if (op == "open") put("version", s.version) else put("id", requireNotNull(shell).id)
        if (op == "interrupt" || op == "line") put("sequence", requireNotNull(shell).sequence)
        if (op == "line") {
            require(!line.isNullOrBlank() && line.none { it.isISOControl() })
            put("line", line)
        }
    }

    suspend fun shell(
        s: CodeSession,
        op: String,
        shell: Shell?,
        line: String? = null,
    ) = fetch<Shell>("${at(s)}/shell", lease(s, op, shell, line)).also {
        require(op == "open" || (it.id == shell?.id && it.sequence >= shell.sequence))
    }

    suspend fun close(
        s: CodeSession,
        shell: Shell,
    ) {
        require(fetch<JsonObject>("${at(s)}/shell", lease(s, "close", shell))["closed"]?.jsonPrimitive?.boolean == true)
    }
}
