package com.gaiaframework.code.android.projects

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

class WorkspaceChoiceUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun workspaceSettingsUseOnlyOfferedScopesAndResetOnHostChange() {
        val service =
            HttpWorkspace { path, body ->
                check(body == null)
                when (path) {
                    "code/capabilities" ->
                        CodeReply(
                            200,
                            """{"version":1,"enabled":true,"canCreate":true,"models":["model"],"customBranches":true,"targets":[
                              {"id":"web","name":"Calendar","branch":"main","host":"Managed Docker","baseBranches":["main","develop"],
                               "accessModes":["read","workspace"],"relatedTargetIds":["api"]},
                              {"id":"api","name":"API","branch":"main","host":"Local Agent","local":true,"accessModes":["workspace","full"]}]}""",
                        )
                    "code/sessions" -> CodeReply(200, """{"sessions":[]}""")
                    "code/targets/web/branches" -> CodeReply(404, "")
                    "code/targets/api/branches" ->
                        CodeReply(200, """{"branches":["main","develop","release/next"],"defaultBranch":"main","truncated":true}""")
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
        val studio = WorkbenchViewModel(HttpConnections)
        runBlocking { studio.pairing.signIn(service, "local", null) }
        studio.tasks.compose()
        compose.setContent {
            val ui = studio.state.collectAsState().value
            CompositionLocalProvider(LocalUriHandler provides handler) {
                AppTheme {
                    Start(requireNotNull(ui.access), studio.tasks, requireNotNull(ui.newTask), server = "https://gaia.test/api/v1/")
                }
            }
        }
        compose.onNodeWithContentDescription("More settings").performScrollTo().performClick()
        compose.onNode(hasText("Starting branch") and hasText("main")).performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5000) { compose.onAllNodes(hasText("develop")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("develop").performClick()
        compose.onNodeWithText("Additional repositories · All eligible").performScrollTo().performClick()
        compose.onNodeWithText("All eligible repositories").performClick()
        compose.onNodeWithText("Apply").performClick()
        assertEquals(
            emptyList<String>(),
            studio.state.value.newTask
                ?.additionalTargetIds,
        )
        assertEquals(
            "develop",
            studio.state.value.newTask
                ?.baseBranch,
        )
        compose.onNodeWithText("Workspace access").performScrollTo().performClick()
        compose.onNodeWithText("Full access").assertDoesNotExist()
        compose.onNodeWithText("Manage GitHub connection").performScrollTo().performClick()
        assertEquals(listOf("https://gaia.test/integrations/github"), opened)
        compose.onNodeWithText("Read only").performScrollTo().performClick()
        compose.onAllNodesWithText("Cancel").onLast().performClick()
        assertEquals("workspace", requireNotNull(studio.state.value.newTask).accessMode)
        compose.onNodeWithText("Workspace access").performScrollTo().performClick()
        compose.onNodeWithText("Read only").performScrollTo().performClick()
        compose.onNodeWithText("Apply").performClick()
        compose.onNodeWithText("Read only").performScrollTo().assertIsDisplayed()
        assertEquals("read", requireNotNull(studio.state.value.newTask).requestedAccess)
        compose.onNodeWithContentDescription("Choose repository").performScrollTo().performClick()
        compose.onNode(hasText("API") and hasAnyAncestor(isDialog())).performClick()
        val task = requireNotNull(studio.state.value.newTask)
        assertEquals("api", task.targetId)
        assertEquals("workspace", task.accessMode)
        assertNull(task.baseBranch)
        assertNull(task.branchOptions)
        assertNull(task.additionalTargetIds)
        compose.onNodeWithContentDescription("More settings").performScrollTo().performClick()
        compose.onNode(hasText("Starting branch") and hasText("main")).performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 5000) { compose.onAllNodes(hasText("Search branches")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Search branches").performTextInput("NEXT")
        compose.onNodeWithText("develop").assertDoesNotExist()
        compose.onNodeWithText("release/next").performScrollTo().performClick()
        compose.onNode(hasText("Starting branch") and hasText("release/next")).performScrollTo().assertIsDisplayed()
        assertEquals("release/next", requireNotNull(studio.state.value.newTask).baseBranch)
        compose.onNodeWithText("Workspace access").performScrollTo().performClick()
        compose.onNodeWithText("Read only").assertDoesNotExist()
        compose.onNodeWithText("Full access").performScrollTo().performClick()
        compose.onNodeWithText("Full access").assertIsSelected()
        compose.onAllNodesWithText("Cancel").onLast().performClick()
        assertNull(requireNotNull(studio.state.value.newTask).requestedAccess)
        compose.onNodeWithText("Workspace access").performScrollTo().performClick()
        compose.onNodeWithText("Full access").performScrollTo().performClick()
        compose.onNodeWithText("Use full access").performClick()
        assertEquals(
            "full",
            studio.state.value.newTask
                ?.accessMode,
        )
        compose.onNodeWithText("Full access").performScrollTo().performClick()
        compose.onNodeWithText("Workspace access").performScrollTo().performClick()
        compose.onNodeWithText("Apply").performClick()
        assertNull(requireNotNull(studio.state.value.newTask).requestedAccess)
        compose.onNodeWithText("Workspace access").performScrollTo().performClick()
        compose.onNodeWithText("Full access").performScrollTo().performClick()
        compose.onNodeWithText("Use full access").performClick()
        compose.onNodeWithContentDescription("Choose repository").performScrollTo().performClick()
        compose.onNode(hasText("Calendar") and hasAnyAncestor(isDialog())).performClick()
        val reset = requireNotNull(studio.state.value.newTask)
        assertEquals("web", reset.targetId)
        assertEquals("workspace", reset.accessMode)
        assertNull(reset.baseBranch)
        assertNull(reset.branchOptions)
    }
}
