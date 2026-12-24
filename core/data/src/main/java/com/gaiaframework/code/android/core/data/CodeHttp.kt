package com.gaiaframework.code.android.core.data

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.CodeTransport
import kotlinx.coroutines.suspendCancellableCoroutine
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

class CodeHttp(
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
