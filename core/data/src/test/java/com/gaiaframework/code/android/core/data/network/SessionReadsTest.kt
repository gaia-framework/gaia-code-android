package com.gaiaframework.code.android.core.data.network

import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeReply
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionReadsTest {
    @Test fun listPagesProjectsAndDetailRunOutsideTheCallingThread() =
        runBlocking {
            val owner = Thread.currentThread()
            val task = """{"id":"one","title":"First","repository":"repo","branch":"main","host":"lab",
                "model":"m","state":"review","version":1,"updatedAt":"now","origin":"chat"}"""
            val client =
                CodeClient { path, _ ->
                    assertNotSame(owner, Thread.currentThread())
                    val result =
                        when (path) {
                            "code/sessions" -> """{"sessions":[$task],"next":"page2"}"""
                            "code/sessions?origin=chat" -> """{"sessions":[$task]}"""
                            "code/sessions?cursor=page2" -> """{"sessions":[${task.replace("one", "two")}]}"""
                            "code/projects" -> """{"version":1,"projects":[],"items":[]}"""
                            "code/sessions/one" -> task
                            else -> error(path)
                        }
                    CodeReply(200, result)
                }
            val reads = SessionReads(client)
            assertEquals(listOf("one", "two"), reads.sessions().map { it.id })
            assertEquals("one", reads.sessions("chat").single().id)
            assertEquals(1L, reads.projects().version)
            assertEquals("First", reads.detail("one").title)
            assertSame(owner, Thread.currentThread())
        }

    @Test fun leavingTheScreenCancelsTheInFlightRead() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val ended = CompletableDeferred<Unit>()
            val client =
                CodeClient { _, _ ->
                    started.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        ended.complete(Unit)
                    }
                }
            val read = launch { SessionReads(client).detail("one") }
            withTimeout(5_000) {
                started.await()
                read.cancelAndJoin()
            }
            assertTrue(ended.isCompleted)
        }
}
