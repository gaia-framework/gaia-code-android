package com.gaiaframework.code.android.editor

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenFilesTest : WorkbenchFixture() {
    private val paths = (1..128).map { "guide-$it.md" } + "theme.css"
    private val revisions = mutableMapOf<String, String>()
    private var version = 4
    private val saved = mutableListOf<String>()

    private suspend fun openWorkspace(): WorkbenchViewModel {
        val model = WorkbenchViewModel(HttpConnections)
        val service =
            HttpWorkspace { route, body ->
                val snapshot = task.replace("\"version\":4", "\"version\":$version")
                val reply =
                    when {
                        route == "code/capabilities" -> permissions
                        route == "code/sessions" -> """{"sessions":[$snapshot]}"""
                        route == "code/sessions/demo" -> snapshot
                        route.startsWith("code/sessions/demo/tree?") -> """{"files":[${paths.joinToString { "\"$it\"" }}]}"""
                        route.startsWith("code/sessions/demo/file?") -> {
                            val path = route.substringAfter("path=")
                            check(path in paths)
                            val revision = revisions[path] ?: "original"
                            """{"path":"$path","content":"content","revision":"$revision"}"""
                        }
                        route == "code/sessions/demo/file" -> {
                            saved.add(requireNotNull(body))
                            version++
                            task.replace("\"version\":4", "\"version\":$version")
                        }
                        else -> error(route)
                    }
                CodeReply(200, reply)
            }
        model.pairing.signIn(service, "local", "demo")
        model.editor.panel(Panel.FILES)
        return model
    }

    @Test fun eachFileKeepsItsDraftAndViewBeyondSixTabs() =
        runTest {
            val model = openWorkspace()
            val editor = model.editor
            paths.forEachIndexed { index, path ->
                editor.open(path)
                editor.edit("edit-$index")
                editor.preview(index % 2 == 0)
            }
            assertEquals(paths, model.state.value.recentFiles)
            assertEquals("edit-128", editor.stylesheet("theme.css"))
            paths.withIndex().reversed().forEach { (index, path) ->
                editor.open(path)
                val ui = model.state.value
                assertEquals("edit-$index", ui.buffer)
                assertEquals(index % 2 == 0, ui.previewModes[path])
                assertTrue(ui.canSaveFile)
            }
            assertEquals("edit-128", editor.stylesheet("theme.css"))
            editor.discard()
            assertEquals(paths.drop(1), model.state.value.recentFiles)
            assertTrue(model.state.value.modified(paths.last()))
            assertTrue(saved.isEmpty())
        }

    @Test fun cleanTabCannotSaveOrDiscardAnInactiveEdit() =
        runTest {
            val model = openWorkspace()
            val editor = model.editor
            editor.open(paths.first())
            editor.edit("first")
            editor.open(paths.last())
            assertFalse(model.state.value.activeDirty)
            assertTrue(model.state.value.dirty)
            assertFalse(model.state.value.canSaveFile)
            editor.save()
            model.navigation.selectId(null)
            editor.open(null)
            assertEquals("first", model.state.value.buffer)
            assertTrue(saved.isEmpty())
            editor.edit("content")
            assertFalse(model.state.value.dirty)
        }

    @Test fun savingOneTabRechecksTheOthersAndBlocksAChangedFile() =
        runTest {
            val model = openWorkspace()
            val editor = model.editor
            paths.take(3).forEach { path ->
                editor.open(path)
                editor.edit("new $path")
            }
            revisions[paths.first()] = "different"
            editor.save()
            assertEquals(1, saved.size)
            assertTrue(saved.first().contains("new guide-3.md"))
            assertEquals("new guide-2.md", model.state.value.buffer)
            assertTrue(model.state.value.canSaveFile)
            editor.save()
            assertEquals(2, saved.size)
            assertTrue(saved.last().contains("new guide-2.md"))
            assertEquals("new guide-1.md", model.state.value.buffer)
            assertFalse(model.state.value.canSaveFile)
            assertTrue(
                model.state.value.error
                    .orEmpty()
                    .contains("changed"),
            )
            editor.save()
            assertEquals(2, saved.size)
            assertNull(model.state.value.merge)
        }
}
