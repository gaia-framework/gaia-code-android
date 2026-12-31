package com.gaiaframework.code.android.projects

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.tasks.composer.Start
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class BranchPickerUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun open(name: String) {
        compose.onNode(hasText("Starting branch") and hasText(name)).performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5000) { compose.onAllNodes(hasText("Search branches")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun fiveHundredBranchesStayScrollableAndSearchPreservesOrUpdatesOnlyTheBase() {
        val names = (1..499).joinToString(",") { "\"feature/calendar-$it\"" }
        var count = 0
        val service =
            HttpWorkspace { path, body ->
                check(body == null)
                when (path) {
                    "code/capabilities" ->
                        CodeReply(
                            200,
                            """{"version":1,"enabled":true,"canCreate":true,"models":["model"],"customBranches":true,"targets":[
                               {"id":"web","name":"Calendar","branch":"main","host":"Managed Docker"}]}""",
                        )
                    "code/sessions" -> CodeReply(200, """{"sessions":[]}""")
                    "code/targets/web/branches" -> {
                        count++
                        CodeReply(200, """{"defaultBranch":"main","branches":["main",$names],"truncated":true}""")
                    }
                    else -> error(path)
                }
            }
        val studio = WorkbenchViewModel(HttpConnections)
        runBlocking { studio.pairing.signIn(service, "local", null) }
        studio.tasks.compose()
        compose.setContent {
            val state = studio.state.collectAsState().value
            AppTheme { Start(requireNotNull(state.access), studio.tasks, requireNotNull(state.newTask)) }
        }
        compose.onNodeWithContentDescription("More settings").performScrollTo().performClick()
        compose.onNodeWithText("Task branch (optional)").performScrollTo().performTextInput("feature/overnight")
        open("main")
        compose.onNodeWithText("Search covers the first 500 branches.").assertIsDisplayed()
        compose.onNodeWithText("feature/calendar-499").assertDoesNotExist()
        compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog())).performScrollToIndex(499)
        compose.onNodeWithText("feature/calendar-499").assertIsDisplayed()
        compose
            .onAllNodesWithText("Cancel")
            .onLast()
            .assertIsDisplayed()
            .performClick()
        assertNull(requireNotNull(studio.state.value.newTask).baseBranch)

        open("main")
        compose.onNodeWithText("Search branches").performTextInput("missing")
        compose.onNodeWithText("No matching branches").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear branch search").performClick()
        compose.onNodeWithText("Search branches").performTextInput("CALENDAR-496")
        compose.onNodeWithText("Search branches").performImeAction()
        compose.onNodeWithText("feature/calendar-496").performClick()
        val selected = requireNotNull(studio.state.value.newTask)
        assertEquals("feature/calendar-496", selected.baseBranch)
        assertEquals("feature/overnight", selected.requestedBranch)

        open("feature/calendar-496")
        compose.onNode(hasText("feature/calendar-496") and isSelectable()).assertIsDisplayed().assertIsSelected()
        compose.onNodeWithText("Search branches").performTextInput("MAIN")
        compose.onNode(hasText("main") and hasText("Default")).performScrollTo().performClick()
        assertNull(requireNotNull(studio.state.value.newTask).baseBranch)
        assertEquals(3, count)
    }
}
