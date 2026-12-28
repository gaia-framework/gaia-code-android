package com.gaiaframework.code.android.projects

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeTransport
import com.gaiaframework.code.android.BuildConfig
import com.gaiaframework.code.android.core.data.network.CodeHttp
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.data.network.endpoint
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Opt-in host test. Only an unpin of the temporary QA project can leave the device. */
class ProjectHandoffUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun sharedReviewAndProjectPin() {
        val port = InstrumentationRegistry.getArguments().getString("qaProjectPort")?.toIntOrNull()
        assumeTrue(port != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        require(context.packageName == "com.gaiaframework.code.android.qa.pilot89" && BuildConfig.DEBUG)
        val file = File(context.cacheDir, "project-handoff")
        val input =
            try {
                JSONObject(file.readText())
            } finally {
                file.delete()
            }
        val id = input.getString("sessionId")
        val project = input.getString("projectId")
        val name = input.getString("name")
        require(name.startsWith("Handoff QA "))
        val root = endpoint("http://127.0.0.1:$port")
        val connection = CodeHttp(root, input.getString("token"))
        var writes = 0
        val transport =
            CodeTransport { path, body ->
                if (body != null) {
                    val operation = JSONObject(body)
                    check(path == "code/projects" && operation.getString("action") == "pinProject")
                    check(operation.getString("projectId") == project && !operation.getBoolean("pinned"))
                    check(++writes == 1)
                }
                connection.exchange(path, body)
            }
        val model = WorkbenchViewModel(HttpConnections)
        runBlocking { model.pairing.signIn(HttpWorkspace(transport), root.toString(), null) }
        val catalog = checkNotNull(model.state.value.projects)
        check(catalog.projects.single { it.id == project && it.name == name }.pinned)
        check(catalog.item(id)?.projectId == project)
        val session =
            model.state.value.sessions
                .single { it.id == id }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }
        compose.onNodeWithText("All projects").performScrollTo().performClick()
        compose.onNodeWithText("Pinned · $name").performClick()
        compose.onNodeWithText("Pinned project · $name · 1").performScrollTo().assertExists()
        compose.onNodeWithText(session.title).performScrollTo().performClick()
        compose.waitUntil(20_000) { !model.state.value.busy }
        val reopened = checkNotNull(model.state.value.selected)
        check(reopened.id == id && reopened.state == "review" && reopened.version == input.getLong("version"))
        val review = checkNotNull(reopened.review)
        check(review.revision == input.getString("revision") && review.files.isNotEmpty() && review.diff.isNotBlank())
        compose.onNodeWithText("Changes").performClick()
        compose.onNodeWithContentDescription("Fold file").performScrollTo().assertExists()
        check(writes == 0)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText(name).performScrollTo().performClick()
        compose.onNodeWithText("Unpin project").performClick()
        compose.waitUntil(20_000) { !model.state.value.busy }
        val updated = checkNotNull(model.state.value.projects)
        check(writes == 1 && !updated.projects.single { it.id == project }.pinned)
        check(updated.item(id)?.projectId == project)
        compose.onNodeWithText("$name · 1").performScrollTo().assertExists()
    }
}
