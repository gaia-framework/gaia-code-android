package com.gaiaframework.code.android.projects

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class RelatedTasksTest : WorkbenchFixture() {
    private val parent =
        task.dropLast(1) + ""","relatedTasks":[{"id":"child","targetId":"two","host":"Lab","repository":"Example",
            "branch":"topic","state":"running","needsInput":false,"version":4}]}"""
    private val child = task.replace("demo", "child").replace("\"targetId\":\"one\"", "\"targetId\":\"two\"")

    @Test
    fun taskSwitchRequiresMembershipCurrentVersionAndTheSameTarget() =
        runTest {
            listOf(
                child.replace("\"version\":4", "\"version\":3"),
                child.replace("\"two\"", "\"another\""),
            ).forEach { stale ->
                val model = WorkbenchViewModel(HttpConnections)
                var lists = 0
                val api =
                    HttpWorkspace { path, body ->
                        check(body == null)
                        when (path) {
                            "code/capabilities" -> CodeReply(200, permissions)
                            "code/sessions" -> {
                                lists++
                                CodeReply(200, """{"sessions":[$task,$child]}""")
                            }
                            "code/sessions/demo" -> CodeReply(200, parent)
                            "code/sessions/child" -> CodeReply(200, stale)
                            else -> error(path)
                        }
                    }
                model.pairing.signIn(api, "local", "demo")
                val selected = requireNotNull(model.state.value.selected)
                val link = selected.relatedTasks.single()
                model.navigation.openRelated("other", link)
                model.navigation.openRelated(selected.id, link.copy(id = "unlisted"))
                model.tasks.draft("Keep this draft")
                model.navigation.openRelated(selected.id, link)
                assertEquals(1, lists)
                model.tasks.draft("")
                model.navigation.openRelated(selected.id, link)
                assertEquals(2, lists)
                assertEquals("demo", requireNotNull(model.state.value.selected).id)
                assertNotNull(model.state.value.error)
            }
        }
}
