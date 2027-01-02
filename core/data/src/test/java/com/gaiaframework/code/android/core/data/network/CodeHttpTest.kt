package com.gaiaframework.code.android.core.data.network

import com.gaiaframework.code.android.core.domain.VerificationRequired
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

class CodeHttpTest {
    @Test fun publicProofAndAuthenticatedEnrollmentNeverShareCredentials() =
        runBlocking {
            MockWebServer().use { server ->
                server.start()
                val public = CodeHttp(server.url("/api/v1/"))
                val paired = CodeHttp(server.url("/api/v1/"), "temporary")
                for (path in listOf("code/devices/policy", "code/devices/resume", "code/devices/challenge", "code/devices/forget")) {
                    val body = if (path.endsWith("/policy")) null else "{}"
                    check(runCatching { paired.exchange(path, body) }.isFailure)
                    server.enqueue(
                        MockResponse
                            .Builder()
                            .code(200)
                            .body("{}")
                            .build(),
                    )
                    public.exchange(path, body)
                    assertEquals(null, server.takeRequest().headers["Authorization"])
                }
                check(runCatching { public.exchange("code/devices/enroll", "{}") }.isFailure)
                server.enqueue(
                    MockResponse
                        .Builder()
                        .code(403)
                        .body("""{"reason":"recent_login"}""")
                        .build(),
                )
                check(runCatching { paired.exchange("code/devices/enroll", "{}") }.exceptionOrNull() is VerificationRequired)
                assertEquals("Bearer temporary", server.takeRequest().headers["Authorization"])
                assertEquals(5, server.requestCount)
            }
        }

    @Test fun expiredConnectionsCanRetryOnlyWorkspaceReads() =
        runBlocking {
            MockWebServer().use { server ->
                server.start()
                val http = CodeHttp(server.url("/api/v1/"), "synthetic")
                val timedOut = MockResponse.Builder().code(408).build()
                val success =
                    MockResponse
                        .Builder()
                        .code(200)
                        .body("{}")
                        .build()
                for (path in listOf("code/capabilities", "code/projects", "code/sessions?cursor=two", "code/sessions/demo")) {
                    server.enqueue(timedOut)
                    server.enqueue(success)
                    assertEquals(200, http.exchange(path, null).status)
                }
                server.enqueue(timedOut)
                server.enqueue(timedOut)
                server.enqueue(success)
                assertEquals(408, http.exchange("code/sessions/demo/shell", null).status)
                assertEquals(408, http.exchange("code/sessions", "{}").status)
                assertEquals(10, server.requestCount)
            }
        }

    @Test fun promptSendsUseFreshConnectionsAndNeverReplayOnUnavailable() =
        runBlocking {
            MockWebServer().use { server ->
                server.start()
                val http = CodeHttp(server.url("/api/v1/"), "synthetic")
                val ok =
                    MockResponse
                        .Builder()
                        .code(200)
                        .body("{}")
                        .build()
                server.enqueue(ok)
                val unavailable =
                    MockResponse
                        .Builder()
                        .code(503)
                        .addHeader("Retry-After", "0")
                        .build()
                server.enqueue(unavailable)
                server.enqueue(unavailable)
                server.enqueue(ok)
                http.exchange("code/sessions", null)
                assertEquals(503, http.exchange("code/sessions", "{}").status)
                assertEquals(503, http.exchange("code/sessions/demo/turns", "{}").status)
                assertEquals(3, server.requestCount)
                assertEquals(3, List(3) { server.takeRequest().connectionIndex }.distinct().size)
            }
        }

    @Test fun retryAfterZeroCannotResubmitATap() =
        runBlocking {
            MockWebServer().use { server ->
                server.start()
                val issue = mutableListOf<UnavailableReason>()
                val http = CodeHttp(server.url("/api/v1/"), "synthetic") { issue.add(it) }
                server.enqueue(
                    MockResponse
                        .Builder()
                        .code(503)
                        .setHeader("Retry-After", "0")
                        .body("""{"error":"The browser did not respond. Refresh the view before sending more input."}""")
                        .build(),
                )
                server.enqueue(MockResponse.Builder().code(200).build())
                val reply = http.exchange("code/sessions/qa/shell", """{"op":"debug","action":"click","x":120,"y":275}""")
                assertEquals(503, reply.status)
                assertEquals("", reply.json)
                assertEquals(1, server.requestCount)
                assertEquals(listOf(UnavailableReason.BROWSER_RESPONSE), issue)
            }
        }

    @Test fun diagnosticsKeepOnlyKnownBrowserReasons() =
        runBlocking {
            MockWebServer().use { server ->
                server.start()
                val issue = mutableListOf<UnavailableReason>()
                val http = CodeHttp(server.url("/api/v1/"), "synthetic") { issue.add(it) }
                val reasons =
                    listOf(
                        UnavailableReason.BROWSER_INPUT_UNCONFIRMED,
                        UnavailableReason.BROWSER_CAPTURE_UNAVAILABLE,
                        UnavailableReason.BROWSER_DISCONNECTED,
                    )
                for (reason in reasons) {
                    server.enqueue(
                        MockResponse
                            .Builder()
                            .code(503)
                            .body("""{"reason":"${reason.name.lowercase()}","error":"private payload"}""")
                            .build(),
                    )
                    val reply = http.exchange("code/sessions/qa/shell", """{"op":"read"}""")
                    assertEquals("", reply.json)
                    assertEquals(reason, issue.last())
                }
            }
        }

    @Test fun unknownServerErrorsAreNeverEchoed() =
        runBlocking {
            MockWebServer().use { server ->
                server.start()
                val issue = mutableListOf<UnavailableReason>()
                val http = CodeHttp(server.url("/api/v1/"), "synthetic") { issue.add(it) }
                for (body in listOf("""{"error":"private payload"}""", "upstream", "A".repeat(8192))) {
                    server.enqueue(
                        MockResponse
                            .Builder()
                            .code(503)
                            .body(body)
                            .build(),
                    )
                    val reply = http.exchange("code/sessions/qa/shell", """{"op":"read"}""")
                    assertEquals("", reply.json)
                    assertEquals(503, reply.status)
                    assertEquals(UnavailableReason.UNKNOWN, issue.last())
                }
            }
        }
}
