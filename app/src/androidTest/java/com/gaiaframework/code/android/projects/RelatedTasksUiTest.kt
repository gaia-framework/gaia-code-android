package com.gaiaframework.code.android.projects

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RelatedTasksUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun relatedRepositoriesAreReadOnlyAndOpenTheAuthorizedChild() = openChild(false)

    @Test
    fun searchAcrossBranchesAndOpenTheScopedDiff() = openChild(true)

    private fun openChild(search: Boolean) {
        val access = """{"enabled":true,"version":1,"canReview":true,"targets":[
            {"id":"web","name":"Web","host":"Lab","branch":"main"},
            {"id":"api","name":"API","host":"Studio","branch":"main"}]}"""
        val parent = """{"id":"one","title":"Calendar","repository":"Web","branch":"feature/web","host":"Lab","targetId":"web",
            "state":"review","model":"one","version":1,"updatedAt":"now"}"""
        val child = """{"id":"two","title":"Update API","repository":"API","branch":"feature/api","host":"Studio","targetId":"api",
            "state":"review","model":"one","version":3,"updatedAt":"now","review":{"revision":"new","diff":"test"}}"""
        val link = "https://github.com/sample/calendar/pull/42"
        val extra =
            if (search) {
                (1..5).joinToString("") {
                    """{"id":"demo$it","targetId":"demo$it","repository":"Extra $it","host":"Lab","branch":"feature/extra$it",
                       "version":1,"state":"running","needsInput":false},"""
                }
            } else {
                ""
            }
        val detail =
            parent.dropLast(1) + ""","relatedTasks":[
                {"id":"two","targetId":"api","repository":"API","host":"Studio","branch":"feature/api","version":3,
                 "state":"review","needsInput":false,"checks":["failed"],"changedFiles":1,"pullRequest":"$link"},
                $extra
                {"id":"mail","targetId":"email","repository":"Mail","host":"Lab","branch":"feature/mail","version":1,
                 "state":"running","needsInput":true,"pullRequest":"https://github.com.attacker.example/team/mail/pull/2"}]}"""
        var lists = 0
        val service =
            HttpWorkspace { path, body ->
                check(body == null)
                when (path) {
                    "code/capabilities" -> CodeReply(200, access)
                    "code/sessions" -> {
                        val rows = if (++lists == 1) parent else "$parent,$child"
                        CodeReply(200, """{"sessions":[$rows]}""")
                    }
                    "code/sessions/one" -> CodeReply(200, detail)
                    "code/sessions/two" -> CodeReply(200, child)
                    else -> error(path)
                }
            }
        val opened = mutableListOf<String>()
        val handler =
            object : UriHandler {
                override fun openUri(uri: String) {
                    opened += uri
                }
            }
        val model = WorkbenchViewModel(HttpConnections)
        runBlocking { model.pairing.signIn(service, "local", "one") }
        compose.setContent {
            val ui = model.state.collectAsState().value
            CompositionLocalProvider(LocalUriHandler provides handler) {
                AppTheme { Workbench(ui, model) {} }
            }
        }
        compose.onNodeWithText("Draft PR #42").assertDoesNotExist()
        val count = if (search) "8 repositories" else "3 repositories"
        compose.onNodeWithText("Workspace checks").assertDoesNotExist()
        compose.onNodeWithText(count).performScrollTo().performClick()
        compose.onNodeWithText("Web · Current").assertIsSelected()
        if (search) {
            val field = compose.onNodeWithText("Repository, host or branch")
            val height = compose.onNodeWithText("Done").getUnclippedBoundsInRoot().top
            field.performTextInput("FEATURE/API")
            assertEquals(height, compose.onNodeWithText("Done").getUnclippedBoundsInRoot().top)
            compose.onNodeWithText("Web · Current").assertDoesNotExist()
        } else {
            compose.onNodeWithText("Needs you").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("PR link unavailable").assertExists()
        }
        compose.onNodeWithText("Mark ready for review").assertDoesNotExist()
        compose.onNodeWithText("Draft PR #42").performScrollTo().performClick()
        assertEquals(listOf(link), opened)
        compose.onNodeWithText("Checks failed").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(if (search) "1 file" else "Studio · feature/api").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5000) {
            val selected = model.state.value.selected
            selected?.id == "two"
        }
        assertTrue(lists >= 2)
        compose.onNodeWithText(count).assertDoesNotExist()
        assertEquals(if (search) Panel.CHANGES else Panel.TASK, model.state.value.panel)
    }
}
