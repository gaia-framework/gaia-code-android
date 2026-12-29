package com.gaiaframework.code.android.conversation

import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.SessionPermissions
import com.gaiaframework.code.android.BuildConfig
import com.gaiaframework.code.android.core.data.network.CodeHttp
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.data.network.endpoint
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Opt-in only. Use a disposable loopback QA server with a single synthetic interactive checkout. */
class LiveSessionAccessUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val model = WorkbenchViewModel(HttpConnections)
    private val ui get() = model.state.value
    private val grant = SessionPermissions(debug = true, autoApprove = true)
    private val prompt = "Use code_workspace read to read hello.js. Report what it prints. Do not edit or publish."

    /** Disposable read-only task only. The one-use code never enters the instrumentation command line. */
    @Test fun submitGroupedQuestionsOnTheSelectedTask() {
        val args = InstrumentationRegistry.getArguments()
        val id = args.getString("groupedSession")
        assumeTrue(id != null)
        val port = requireNotNull(args.getString("groupedPort")).toInt()
        check(port in 1024..65535 && !id.isNullOrBlank())
        check(context.packageName == "com.gaiaframework.code.android.qa.pass24" && BuildConfig.DEBUG)
        val file = File(context.cacheDir, "question-lab")
        val code =
            try {
                file.readText().trim()
            } finally {
                file.delete()
            }
        compose.runOnUiThread { model.pairing.connect("http://127.0.0.1:$port", code, id) }
        compose.waitUntil(20_000) { !ui.busy }
        check(ui.selected?.id == id && ui.canAnswer && ui.proposal == null)
        val items = requireNotNull(ui.questionDrafts).items
        check(items.map { it.text } == listOf("Which time zone?", "Which theme?", "Which format?"))
        compose.setContent {
            val state = model.state.collectAsState().value
            AppTheme { Workbench(state, model) {} }
        }
        try {
            compose.onNodeWithText("1 of 3").performScrollTo().assertIsDisplayed()
            capture("group-live")
            compose.onNodeWithText("UTC").performScrollTo().performClick()
            compose.onNodeWithText("Next").performScrollTo().performClick()
            compose.onNodeWithText("2 of 3").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Light").performScrollTo().performClick()
            compose.onNodeWithText("Next").performScrollTo().performClick()
            compose.onNodeWithText("3 of 3").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Brief").performScrollTo().performClick()
            compose.onNodeWithText("Review answers").performScrollTo().performClick()
            compose.onNodeWithText("Submit all").performScrollTo().assertIsDisplayed()
            capture("group-live-review")
            compose.onNodeWithText("Submit all").performClick()
            compose.waitUntil(20_000) { !ui.busy }
            check(ui.error == null && ui.selected?.id == id && ui.selected?.question == null)
            capture("group-live-sent")
        } finally {
            compose.runOnUiThread { model.pairing.disconnect() }
        }
    }

    @Test fun searchCreateInspectAndRevoke() {
        val port = InstrumentationRegistry.getArguments().getString("sessionAccessPort")?.toIntOrNull()
        assumeTrue(port != null)
        check(requireNotNull(port) in 1024..65535)
        check(context.packageName == "com.gaiaframework.code.android.qa.pass24" && BuildConfig.DEBUG)
        val file = File(context.cacheDir, "session-access-lab")
        val root = endpoint("http://127.0.0.1:$port")
        val service =
            try {
                HttpWorkspace(CodeHttp(root, file.readText().trim()))
            } finally {
                file.delete()
            }
        runBlocking { model.pairing.signIn(service, root.toString(), null) }
        val access = requireNotNull(ui.access)
        val target = access.targets.single()
        check(access.sessionPermissions && target.agentDebug && target.id == "interactive" && !target.local)
        check(target.autoApproveTools == listOf("code_workspace"))
        val selected = requireNotNull(access.model)
        check("low" in access.effortsFor(selected) && access.models.size > 1)
        compose.runOnUiThread {
            compose.activity.enableEdgeToEdge()
            compose.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        compose.setContent {
            val state = model.state.collectAsState().value
            AppTheme { Workbench(state, model) {} }
        }
        chooseModelAndPermissions(selected)
        compose.onNodeWithText("Instructions").performScrollTo().performTextReplacement(prompt)
        check(ui.newTask?.permissions == grant && ui.newTask?.reasoningEffort == "low")
        compose.onNodeWithText("Start").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(150_000) { ui.selected?.resumable == true || ui.selected?.approval != null || ui.error != null }
        val result = requireNotNull(ui.selected)
        check(result.state == "review" && result.permissions == grant && result.approval == null)
        check(result.model == selected && result.reasoningEffort == "low" && result.review?.files?.isEmpty() == true)
        val activity = requireNotNull(result.history.single().activity)
        check(activity.entries.any { it.text.startsWith("Auto-approved") })
        compose.onNodeWithText("Debugging and Auto · Session").assertIsDisplayed()
        capture("live-session")
        compose.onNodeWithText("Revoke").performClick()
        compose.onNodeWithText("Revoke now").performClick()
        compose.waitUntil(15_000) { ui.selected?.permissions == null && !ui.busy }
        val updated = runBlocking { service.sessions.detail(result.id) }
        check(updated.permissions == null && updated.version > result.version)
        compose.onNodeWithText("Ask").assertIsDisplayed()
        capture("live-revoked")
    }

    private fun chooseModelAndPermissions(selected: String) {
        compose.onNodeWithText("New task").performClick()
        compose.onNodeWithContentDescription("Model, $selected").performClick()
        val search = compose.onNodeWithText("Search models")
        search.performTextReplacement(selected.substringAfter('/').uppercase())
        search.performImeAction()
        compose.onNodeWithText("Reasoning effort").assertIsDisplayed()
        compose.onNodeWithText("Low").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Ask").performScrollTo().performClick()
        compose.onNodeWithText("Session").performClick()
        compose.onNodeWithText("Auto").performScrollTo().performClick()
        compose.onNodeWithText("code_workspace").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("This includes file edits", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Apply").performClick()
        capture("live-create", dialog = true)
    }

    private fun capture(
        name: String,
        dialog: Boolean = false,
    ) {
        compose.waitForIdle()
        val node = if (dialog) compose.onNode(isDialog()) else compose.onRoot()
        val image = node.captureToImage().asAndroidBitmap()
        File(context.cacheDir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
