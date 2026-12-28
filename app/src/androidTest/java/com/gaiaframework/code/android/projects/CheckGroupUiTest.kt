package com.gaiaframework.code.android.projects

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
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

/** Only for dedicated disposable group and workflow labs. Pairings are supplied and revoked by the host test. */
class CheckGroupUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val model = WorkbenchViewModel(HttpConnections)
    private val state get() = model.state.value
    private val writes = mutableListOf<String>()

    private fun settle() {
        compose.waitForIdle()
        compose.waitUntil(25_000) { !state.busy }
        compose.waitForIdle()
        check(state.error == null) { state.error.orEmpty() }
    }

    private fun tap(label: String) {
        compose.onNode(hasText(label) and hasAnyAncestor(isDialog())).performScrollTo().performClick()
        settle()
    }

    private fun linked() {
        compose.onNodeWithContentDescription("Linked tasks").performClick()
        settle()
    }

    @Test fun runWorkflow() {
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("workflowPort")?.toIntOrNull()
        assumeTrue(port != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        require(context.packageName == "com.gaiaframework.code.android.qa.pilot89" && BuildConfig.DEBUG)
        val file = File(context.cacheDir, "workflow")
        val input =
            try {
                JSONObject(file.readText())
            } finally {
                file.delete()
            }
        val root = endpoint("http://127.0.0.1:$port")
        val connection = CodeHttp(root, input.getString("token"))
        val ids = listOf("storefront-check", "catalog-check", "metrics-check", "downstream")
        val service =
            HttpWorkspace { path, body ->
                if (body != null) {
                    check(path == "code/workflow" && writes.isEmpty())
                    val rows = JSONObject(body).getJSONArray("steps")
                    check(List(rows.length()) { rows.getJSONObject(it).getString("id") } == ids)
                    check(rows.getJSONObject(3).getJSONArray("after").getString(0) == ids[2])
                    writes.add(path)
                }
                connection.exchange(path, body)
            }
        runBlocking { model.pairing.signIn(service, root.toString(), null) }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }
        compose.onNodeWithText("Routines").performScrollTo().performClick()
        settle()
        check(state.catalog?.all { it.kind == "checks" && it.id in ids } == true)
        tap("Workflow")
        compose.onNodeWithText("Add Check after Metrics").assertIsNotEnabled()
        tap("Add Check Storefront")
        tap("Add Check Catalog")
        tap("Add Check Metrics")
        tap("Add Check after Metrics")
        compose.onNodeWithText("Wait for Check Metrics to pass · Required").assertIsNotEnabled()
        compose.onNodeWithText("Start workflow (4)").performClick()
        settle()
        val workflow = checkNotNull(state.workflow?.current)
        for (attempt in 1..30) {
            if (state.workflow?.current?.running == false) break
            Thread.sleep(700)
            compose.onNodeWithContentDescription("Refresh workflow").performClick()
            settle()
        }
        val result = checkNotNull(state.workflow?.current)
        check(result.id == workflow.id && result.state == "complete" && writes.size == 1)
        check(result.steps.map { it.state } == listOf("passed", "passed", "failed", "blocked"))
        check(result.steps.last().taskId == null)
        if (args.getString("codeScreenshots") == "true") {
            val bitmap = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
            File(context.cacheDir, "managed-workflow.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun runAndResume() {
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("groupPort")?.toIntOrNull()
        assumeTrue(port != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        require(context.packageName == "com.gaiaframework.code.android.qa.pilot89" && BuildConfig.DEBUG)
        val file = File(context.cacheDir, "check-group")
        val input =
            try {
                JSONObject(file.readText())
            } finally {
                file.delete()
            }
        val root = endpoint("http://127.0.0.1:$port")
        val connection = CodeHttp(root, input.getString("token"))
        val ids = input.getJSONArray("ids").let { a -> List(a.length()) { a.getString(it) }.toSet() }
        require(ids.size == 3)
        val transport =
            CodeTransport { path, body ->
                if (body != null) {
                    val op = JSONObject(body)
                    val action = op.getString("action")
                    when (action) {
                        "saveCheckBatch" -> {
                            require(path == "code/projects")
                            val rows = op.getJSONArray("reviews")
                            require(List(rows.length()) { rows.getJSONObject(it).getString("sessionId") }.toSet() == ids)
                        }
                        "forgetCheckBatch" -> require(path == "code/projects")
                        "rerun" -> {
                            val receipt = checkNotNull(state.projects).checkBatch.single { it.requestId == op.getString("requestId") }
                            require(receipt.sessionId in ids && path == "code/sessions/${receipt.sessionId}/actions")
                            require(receipt.version == op.getLong("version") && receipt.revision == op.getString("revision"))
                        }
                        else -> error("Unexpected write")
                    }
                    writes.add(action)
                }
                connection.exchange(path, body)
            }
        runBlocking { model.pairing.signIn(HttpWorkspace(transport), root.toString(), ids.first()) }
        check(state.sessions.map { it.id }.toSet() == ids && state.sessions.all { it.state == "review" })
        check(checkNotNull(state.projects).checkBatch.isEmpty())
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }
        linked()
        tap("Check a group of tasks")
        state.sessions.forEach { tap("${it.repository} · ${it.title}") }
        tap("Run selected checks (3)")
        check(writes == listOf("saveCheckBatch", "rerun", "rerun", "rerun"))
        compose.onNodeWithContentDescription("Close linked tasks").performClick()
        settle()
        linked()
        tap("Saved check group · 3")
        for (attempt in 1..10) {
            tap("Refresh results")
            val reports = checkNotNull(state.linked).group.results.values
            if (reports.count { it.startsWith("Checks passed") } == 2 && reports.singleOrNull { it.startsWith("Checks failed") } != null) {
                break
            }
            Thread.sleep(500)
        }
        val reports = checkNotNull(state.linked).group.results.values
        check(reports.count { it.startsWith("Checks passed") } == 2 && reports.count { it.startsWith("Checks failed") } == 1)
        if (args.getString("codeScreenshots") == "true") {
            val bitmap = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
            File(context.cacheDir, "managed-group.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        tap("Resume unchanged checks")
        check(writes.size == 4)
        tap("Forget group")
        check(writes.last() == "forgetCheckBatch" && checkNotNull(state.projects).checkBatch.isEmpty())
    }
}
