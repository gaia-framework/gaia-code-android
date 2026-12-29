package com.gaiaframework.code.android.editor

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorTest : WorkbenchFixture() {
    @Test fun editingConflictKeepsDraftAndNeverReplays() =
        runTest {
            var writes = 0
            val model = WorkbenchViewModel(HttpConnections)
            model.pairing.signIn(
                service { path, body ->
                    assertEquals("code/sessions/demo/file", path)
                    assertTrue(body!!.contains("digest"))
                    writes++
                    CodeReply(409, "")
                },
                "local",
                "demo",
            )
            model.editor.panel(Panel.FILES)
            model.editor.open("a b")
            model.editor.edit("edited")
            model.editor.save()
            assertEquals("edited", model.state.value.buffer)
            assertNotNull(model.state.value.error)
            model.navigation.poll()
            assertEquals(1, writes)
        }

    @Test fun shellExpiresWithoutReplayingLine() =
        runTest {
            var requests = 0
            val model = WorkbenchViewModel(HttpConnections)
            model.pairing.signIn(
                service { _, body ->
                    requests++
                    if (body!!.contains(
                            "open",
                        )
                    ) {
                        CodeReply(200, """{"id":"shell","sequence":1,"output":"","revision":"r"}""")
                    } else {
                        CodeReply(409, "")
                    }
                },
                "local",
                "demo",
            )
            model.editor.panel(Panel.TERMINAL)
            model.editor.terminal("open")
            model.editor.input("pwd")
            model.editor.terminal("line")
            model.navigation.poll()
            assertEquals(2, requests)
            assertNull(model.state.value.shell)
            assertTrue(model.state.value.reconnect)
        }
}
