package com.gaiaframework.code.android.core.data.network

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.CodeTransport
import com.gaiaframework.code.android.core.data.BuildConfig
import com.gaiaframework.code.android.core.domain.VerificationRequired
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

fun endpoint(input: String): HttpUrl {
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

// An idle connection can close while the task list is open. Let OkHttp recover reads on a
// fresh connection, sharing the pool and timeouts. Commands always use the single-send client.
private val snapshots by lazy { network.newBuilder().retryOnConnectionFailure(true).build() }

// Typing a prompt or confirming an import can outlast an idle connection. Keep these commands off the read pool
// without enabling an automatic replay of a task if the server lost the response.
private val submissions by lazy {
    network.newBuilder().connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS)).build()
}

private fun Request.isWorkspaceSnapshot(): Boolean {
    if (method != "GET") return false
    val path = url.encodedPath.removePrefix("/api/v1/code/")
    return path == "capabilities" ||
        path == "projects" ||
        path == "github/repositories" ||
        path == "sessions" ||
        path.startsWith("sessions/") &&
        '/' !in path.substringAfter('/')
}

// OkHttp can follow HTTP 503 + Retry-After: 0 even when connection retries are off.
// A server may already have sent a click or accepted a task when its reply is lost.
private class SingleSend(
    json: String,
) : RequestBody() {
    private val body = json.toRequestBody("application/json".toMediaType())

    override fun contentType() = body.contentType()

    override fun contentLength() = body.contentLength()

    override fun writeTo(sink: BufferedSink) = body.writeTo(sink)

    override fun isOneShot() = true
}

enum class UnavailableReason {
    BROWSER_INPUT_UNCONFIRMED,
    BROWSER_CAPTURE_UNAVAILABLE,
    BROWSER_DISCONNECTED,
    BROWSER_RESPONSE,
    LOCAL_AGENT,
    DEBUG_START,
    GUEST_START,
    SECURITY_PROFILE,
    UNKNOWN,
}

private fun classifyUnavailable(response: Response): UnavailableReason {
    val label =
        runCatching {
            val body = response.peekBody(4096).string()
            val result = Json.parseToJsonElement(body).jsonObject
            when (result["reason"]?.jsonPrimitive?.content) {
                "browser_input_unconfirmed" -> return UnavailableReason.BROWSER_INPUT_UNCONFIRMED
                "browser_capture_unavailable" -> return UnavailableReason.BROWSER_CAPTURE_UNAVAILABLE
                "browser_disconnected" -> return UnavailableReason.BROWSER_DISCONNECTED
            }
            result["error"]?.jsonPrimitive?.content
        }.getOrNull()
    return when (label) {
        "The browser did not respond. Refresh the view before sending more input." -> UnavailableReason.BROWSER_RESPONSE
        "Local Agent unavailable. Reconnect it and verify the checkout." -> UnavailableReason.LOCAL_AGENT
        "The isolated debugger could not start. Verify Docker and the configured image digest on this host." ->
            UnavailableReason.DEBUG_START
        "The interactive guest could not start." -> UnavailableReason.GUEST_START
        "Provision the browser seccomp profile on this host." -> UnavailableReason.SECURITY_PROFILE
        else -> UnavailableReason.UNKNOWN
    }
}

private fun verificationRequired(response: Response): Boolean {
    val reason =
        runCatching {
            Json
                .parseToJsonElement(response.peekBody(4096).string())
                .jsonObject["reason"]
                ?.jsonPrimitive
                ?.content
        }.getOrNull()
    return reason in setOf("recent_login", "stronger_authentication", "phishing_resistant")
}

class CodeHttp(
    private val root: HttpUrl,
    private val bearer: String? = null,
    private val onUnavailable: ((UnavailableReason) -> Unit)? = null,
) : CodeTransport {
    private fun request(
        relativePath: String,
        jsonBody: String?,
    ): Request {
        val url = requireNotNull(root.resolve(relativePath))
        require(url.scheme == root.scheme && url.host == root.host && url.port == root.port)
        require(url.encodedPath.startsWith("/api/v1/code/") && url.username.isEmpty() && url.password.isEmpty())
        val public =
            relativePath in
                setOf(
                    "code/exchange",
                    "code/devices/policy",
                    "code/devices/challenge",
                    "code/devices/resume",
                    "code/devices/forget",
                )
        require(public == (bearer == null))
        if (public) require((relativePath == "code/devices/policy") == (jsonBody == null))
        return Request
            .Builder()
            .url(url)
            .apply {
                if (jsonBody != null) post(SingleSend(jsonBody))
                if (bearer != null) header("Authorization", "Bearer $bearer")
            }.build()
    }

    private fun prepareCall(
        relativePath: String,
        jsonBody: String?,
    ): Call {
        val request = request(relativePath, jsonBody)
        val client =
            when {
                request.isWorkspaceSnapshot() -> snapshots
                jsonBody != null &&
                    (relativePath == "code/sessions" || relativePath == "code/github/repositories" || relativePath.endsWith("/turns")) ->
                    submissions
                else -> network
            }
        val call = client.newCall(request)
        if (relativePath.startsWith("code/devices/")) call.timeout().timeout(12, TimeUnit.SECONDS)
        if (jsonBody != null && relativePath.startsWith("code/sessions/") && relativePath.endsWith("/stop")) {
            // Make room for a status read before the caller releases its short Stop deadline.
            call.timeout().timeout(8, TimeUnit.SECONDS)
        }
        return call
    }

    override suspend fun exchange(
        relativePath: String,
        jsonBody: String?,
    ): CodeReply {
        val call = prepareCall(relativePath, jsonBody)
        return suspendCancellableCoroutine { c ->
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
                                if (it.code == 403 && verificationRequired(it)) throw VerificationRequired()
                                if (it.code == 503) onUnavailable?.invoke(classifyUnavailable(it))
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
