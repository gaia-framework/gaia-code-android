package com.gaiaframework.code.android.editor

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.data.network.decodePage
import com.gaiaframework.code.android.core.model.FileBrowser
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FileBrowserTest {
    @Before fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun stop() {
        Dispatchers.resetMain()
    }

    private val task = """{"id":"demo","title":"Task","repository":"Example","branch":"topic","host":"Lab",
        "model":"one","state":"review","version":4,"updatedAt":"today","targetId":"pc"}"""
    private val caps = """{"version":1,"enabled":true,"interactive":true,"canReview":true,
        "targets":[{"id":"pc","name":"App","host":"Lab","branch":"topic","interactive":true}]}"""
    private val root = "code/sessions/demo/tree?limit=250"

    private suspend fun files(request: suspend (String) -> CodeReply): WorkbenchViewModel {
        val peer =
            HttpWorkspace { path, body ->
                assertNull(body)
                when (path) {
                    "code/capabilities" -> CodeReply(200, caps)
                    "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                    "code/sessions/demo" -> CodeReply(200, task)
                    else -> request(path)
                }
            }
        val model = WorkbenchViewModel(HttpConnections)
        model.pairing.signIn(peer, "local", "demo")
        model.editor.panel(Panel.FILES)
        return model
    }

    @Test fun debounceEscapesPathAndOpaqueCursorsWithoutMixingResults() =
        runTest {
            val calls = mutableListOf<String>()
            val query = "$root&q=A%2Bb%2F%23%20k%26"
            val model =
                files { path ->
                    calls += path
                    when (path) {
                        root -> CodeReply(200, """{"files":["root.txt"]}""")
                        query -> CodeReply(200, """{"files":["a+B/# k&.kt","a+B/# k&.kt"],"next":"a+/=&?"}""")
                        "$query&cursor=a%2B%2F%3D%26%3F" -> CodeReply(200, """{"files":["a+B/# k&2.kt"]}""")
                        else -> error(path)
                    }
                }
            model.editor.searchFiles("A")
            advanceTimeBy(200)
            model.editor.searchFiles("A+b/# k&")
            advanceTimeBy(200)
            assertEquals(listOf(root), calls)
            advanceTimeBy(100)
            assertEquals(listOf("a+B/# k&.kt"), model.state.value.files)
            model.editor.moveFiles(true)
            assertEquals(listOf("a+B/# k&2.kt"), model.state.value.files)
            assertEquals(2, model.state.value.fileBrowser.pageNumber)
            model.editor.moveFiles(true)
            model.editor.moveFiles(false)
            assertEquals(query, calls.last())
            assertEquals(4, calls.size)
            model.editor.searchFiles("x".repeat(513))
            assertEquals("A+b/# k&", model.state.value.fileBrowser.query)
        }

    @Test fun staleOrRepeatedCursorRequiresManualReset() =
        runTest {
            var repeat = false
            val model =
                files { path ->
                    if (path == root || repeat) CodeReply(200, """{"files":["visible"],"next":"again"}""") else CodeReply(409, "")
                }
            for (repeated in listOf(false, true)) {
                repeat = repeated
                model.editor.moveFiles(true)
                assertTrue(
                    model.state.value.fileBrowser.error
                        ?.contains("changed") == true,
                )
                assertTrue(
                    model.state.value.files
                        .isEmpty(),
                )
                model.editor.retryFiles()
                assertEquals(listOf("visible"), model.state.value.files)
            }
        }

    @Test fun oldSearchIsCancelledAndCannotReplaceOrDiscardDraft() =
        runTest {
            val stopped = CompletableDeferred<Unit>()
            val model =
                files { path ->
                    when (path) {
                        root -> CodeReply(200, """{"files":["main"]}""")
                        "code/sessions/demo/file?path=main" -> CodeReply(200, """{"path":"main","content":"saved","revision":"r"}""")
                        "$root&q=slow" ->
                            try {
                                awaitCancellation()
                            } finally {
                                stopped.complete(Unit)
                            }
                        "$root&q=fast" -> CodeReply(200, """{"files":["fast"]}""")
                        else -> error(path)
                    }
                }
            model.editor.open("main")
            model.editor.edit("unsaved")
            model.editor.searchFiles("slow")
            advanceTimeBy(300)
            assertFalse(model.state.value.busy)
            model.editor.searchFiles("fast")
            advanceTimeBy(300)
            runCurrent()
            assertTrue(stopped.isCompleted)
            assertEquals(listOf("fast"), model.state.value.files)
            model.editor.open("fast")
            assertEquals(
                "main",
                model.state.value.opened
                    ?.path,
            )
            assertEquals("unsaved", model.state.value.buffer)
        }

    @Test fun switchingTasksCancelsTheInFlightRead() =
        runTest {
            val stopped = CompletableDeferred<Unit>()
            val model =
                files {
                    try {
                        awaitCancellation()
                    } finally {
                        stopped.complete(Unit)
                    }
                }
            model.navigation.selectId(null)
            runCurrent()
            assertTrue(stopped.isCompleted)
            assertNull(model.state.value.selected)
            assertTrue(
                model.state.value.files
                    .isEmpty(),
            )
        }

    @Test fun legacyFiftyThousandPathsStayPagedAndSearchable() =
        runTest {
            val paths = (0 until 50000).map { "src/f$it.kt" }
            val data = Json.encodeToString(mapOf("files" to paths))
            val first = decodePage(Json, data, FileBrowser())
            assertEquals(250, first.files.size)
            val cache = requireNotNull(first.legacy)
            val next = requireNotNull(FileBrowser(page = first).move(true))
            val second = cache.window(next)
            assertEquals(paths.subList(250, 500), second.files)
            val match = cache.window(next.search("F49999"))
            assertEquals(listOf("src/f49999.kt"), match.files)
            assertNull(match.next)
        }
}
