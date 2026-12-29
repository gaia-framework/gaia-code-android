package com.gaiaframework.code.android.editor

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.android.core.data.network.CodeHttp
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.data.network.endpoint
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** scripts/scenarios/large-files.ts only routes to a loopback synthetic repository. */
class FileNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun browseLargeRepository() {
        val port = InstrumentationRegistry.getArguments().getString("peerPort")?.toIntOrNull()
        assumeTrue(port != null)
        val root = endpoint("http://127.0.0.1:$port")
        val model = WorkbenchViewModel(HttpConnections)
        runBlocking { model.pairing.signIn(HttpWorkspace(CodeHttp(root, "synthetic")), root.toString(), "demo") }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }

        fun ready(check: (WorkbenchState) -> Boolean) {
            compose.waitUntil(timeoutMillis = 15000) {
                val ui = model.state.value
                check(ui) && !ui.busy && !ui.fileBrowser.loading
            }
            compose.waitForIdle()
        }

        compose.onNodeWithText("Files").performClick()
        ready { it.files.size == 250 }
        compose.onNodeWithText("Item0.kt").assertExists()
        compose.onNodeWithContentDescription("Next files").performClick()
        ready { it.fileBrowser.pageNumber == 2 }
        compose.onNodeWithText("Item250.kt").assertExists()
        compose.onNodeWithContentDescription("Previous files").performClick()
        ready { it.fileBrowser.pageNumber == 1 }
        compose.onNodeWithText("Item0.kt").assertExists()
        val search = compose.onNodeWithText("Find a file")
        search.performTextReplacement("TEMP")
        search.performTextReplacement("a+b/FEATURE #99999")
        search.performImeAction()
        val path = "src/A+B/Feature #99999.kt"
        ready { it.files == listOf(path) }
        compose.onNodeWithText("Feature #99999.kt").performClick()
        ready { it.opened?.path == path }
        assertEquals("Synthetic source", model.state.value.buffer)
        compose.onNodeWithContentDescription("Close file").performClick()
        ready { it.opened == null }
        compose.onNodeWithText("Feature #99999.kt").assertExists()
        compose.onNodeWithContentDescription("Clear file search").performClick()
        ready { it.files.size == 250 }
        compose.onNodeWithContentDescription("Next files").performClick()
        ready { it.fileBrowser.error != null }
        compose.onNodeWithText("Reload files").performClick()
        ready { it.files.size == 250 }
        compose.onNodeWithText("Page 1").assertExists()
    }
}
