package com.gaiaframework.code.android.projects

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.RepositoryChange
import com.gaiaframework.code.RepositoryOperation
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepositoryActionsTest : WorkbenchFixture() {
    private val model by lazy { WorkbenchViewModel(HttpConnections) }
    private val targets get() = requireNotNull(model.state.value.access).targets
    private val repositories get() = model.tasks.repositories
    private val state get() = requireNotNull(model.state.value.repositories)
    private val target = """{"id":"calendar","name":"demo/calendar","host":"Managed Docker","branch":"main","interactive":true}"""
    private val repo = """"repository":"demo/calendar","repositoryId":"55","private":true,"branch":"main""""
    private val sha = "c".repeat(40)
    private val saved = """{$repo,"revision":"$sha","targetId":"calendar","updatedAt":"2026-12-30T00:00:00Z"}"""
    private var installed = false
    private var writes = 0
    private var conflict = false
    private val api =
        HttpWorkspace { path, body ->
            when {
                path == "code/capabilities" ->
                    CodeReply(
                        200,
                        """{"enabled":true,"version":1,"managedRepositories":true,"repositoryOptional":true,
                        "canCreate":true,"canReview":true,"interactive":$installed,"targets":[${if (installed) target else ""}]}""",
                    )
                path == "code/sessions" -> CodeReply(200, """{"sessions":[]}""")
                path == "code/github/repositories?page=1" ->
                    CodeReply(
                        200,
                        """{"connected":true,"limit":3,"page":1,"hasMore":false,
                        "imported":[${if (installed) saved else ""}],"available":[{$repo}]}""",
                    )
                path == "code/github/repositories" -> {
                    writes++
                    if (conflict) {
                        CodeReply(409, "")
                    } else {
                        installed = requireNotNull(body).contains("import")
                        CodeReply(200, """{"ok":true}""")
                    }
                }
                else -> error(path)
            }
        }

    @Test
    fun importUpdatesChoicesWithoutChangingChatOrGrantingPermissions() =
        runTest {
            model.pairing.signIn(api, "local", null)
            assertTrue(targets.isEmpty())
            model.tasks.compose()
            val draft = requireNotNull(model.state.value.newTask).copy(prompt = "Continue here")
            model.tasks.draft(draft)
            repositories.open()
            val item = requireNotNull(state.catalog).available.single()
            repositories.apply(RepositoryChange(RepositoryOperation.IMPORT, item))
            assertTrue(state.imported)
            assertEquals("calendar", targets.single().id)
            assertEquals(draft, model.state.value.newTask)
            val remove = RepositoryChange(RepositoryOperation.REMOVE, requireNotNull(state.catalog).imported.single())
            repositories.apply(remove.copy(item = remove.item.copy(revision = "b".repeat(40))))
            assertEquals(1, writes)
            repositories.apply(remove)
            assertTrue(targets.isEmpty())
            assertFalse(requireNotNull(model.state.value.access).interactive)
            assertFalse(installed)
            assertEquals(2, writes)
            repositories.dismiss()
            assertNull(model.state.value.repositories)
        }

    @Test
    fun unexplainedAccessLossStillClearsThePairing() =
        runTest {
            installed = true
            model.pairing.signIn(api, "local", null)
            installed = false
            model.navigation.refresh()
            assertNull(model.state.value.access)
        }

    @Test
    fun staleResponseRequiresReadBeforeAnotherWrite() =
        runTest {
            model.pairing.signIn(api, "local", null)
            repositories.open()
            val change = RepositoryChange(RepositoryOperation.IMPORT, requireNotNull(state.catalog).available.single())
            conflict = true
            repositories.apply(change)
            assertNotNull(state.error)
            repositories.apply(change)
            repositories.reload()
            assertNull(state.error)
            assertEquals(1, writes)
            model.pairing.disconnect()
            repositories.apply(change)
            assertNull(model.state.value.repositories)
            assertEquals(1, writes)
        }
}
