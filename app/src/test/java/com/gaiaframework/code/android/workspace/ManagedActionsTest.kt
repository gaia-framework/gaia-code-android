package com.gaiaframework.code.android.workspace

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.RevisionRange
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.editor.MergeChoice
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagedActionsTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val ui get() = model.state.value
    private val writes = mutableListOf<String>()
    private var source = "blob"
    private var saveStatus = 200

    private suspend fun open() {
        val caps = permissions.dropLast(1) + ""","reviewScopes":true,"ranges":true,"mergePreview":true}"""
        val row = task.replace(""""revision":"r"""", """"revision":"r","base":"b"""")
        val service =
            HttpWorkspace { path, body ->
                when {
                    path == "code/capabilities" -> CodeReply(200, caps)
                    path == "code/sessions" -> CodeReply(200, """{"sessions":[$row]}""")
                    path == "code/sessions/demo" -> CodeReply(200, row)
                    path.endsWith("/tree?limit=250") -> CodeReply(200, """{"files":["main.js"]}""")
                    path.endsWith("/file?path=main.js") -> CodeReply(200, """{"path":"main.js","revision":"blob","content":"ours"}""")
                    path.endsWith("/file?path=main.js&merge=target") ->
                        CodeReply(
                            200,
                            """{"path":"main.js","revision":"$source","mergeRevision":"tip","base":"base","ours":"ours",
                    "theirs":"theirs","merged":"<<<<<<< Current\n=======\n>>>>>>> Incoming","conflicts":1}""",
                        )
                    path.endsWith("/diff?scope=range&from=b&to=r") -> CodeReply(200, """{"base":"b","revision":"r","diff":"custom"}""")
                    path.endsWith("/file") -> {
                        writes.add(requireNotNull(body))
                        CodeReply(saveStatus, row.replace(""""version":4""", """"version":5"""))
                    }
                    else -> error(path)
                }
            }
        model.pairing.signIn(service, "local", "demo")
        model.editor.panel(Panel.FILES)
        model.editor.open("main.js")
        model.editor.tools.preview()
    }

    @Test fun mergeSavesOnlyExplicitResolvedContentWithBothRevisions() =
        runTest {
            open()
            model.editor.tools.choose(MergeChoice.AUTO)
            assertTrue(ui.dirty)
            assertFalse(ui.canSaveFile)
            model.editor.save()
            assertTrue(writes.isEmpty())
            model.editor.edit("reviewed")
            assertTrue(ui.canSaveFile)
            model.editor.save()
            assertTrue(writes.single().contains(""""mergeRevision":"tip""""))
            assertTrue(writes.single().contains(""""content":"reviewed""""))
            assertNull(ui.merge)
            assertNull(ui.opened)
        }

    @Test fun staleSourceBlocksPreviewAndConflictingSaveKeepsText() =
        runTest {
            source = "other"
            open()
            assertNull(ui.merge)
            source = "blob"
            model.editor.tools.preview()
            model.editor.tools.choose(MergeChoice.INCOMING)
            assertTrue(writes.isEmpty())
            saveStatus = 409
            model.editor.save()
            assertEquals("theirs", ui.buffer)
            assertTrue(ui.dirty)
            assertEquals("tip", ui.merge?.mergeRevision)
        }

    @Test fun comparisonIsReadOnlyAndPreservesReviewedSnapshot() =
        runTest {
            open()
            model.editor.panel(Panel.CHANGES)
            model.review.range(RevisionRange("b", "r"))
            assertEquals("custom", ui.currentReview?.diff)
            assertEquals("ok", ui.selected?.review?.diff)
            assertTrue(writes.isEmpty())
        }
}
