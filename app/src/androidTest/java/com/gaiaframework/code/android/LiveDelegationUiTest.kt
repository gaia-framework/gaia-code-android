package com.gaiaframework.code.android

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.SessionPermissions
import com.gaiaframework.code.android.core.data.CodeHttp
import com.gaiaframework.code.android.core.data.HttpConnections
import com.gaiaframework.code.android.core.data.HttpWorkspace
import com.gaiaframework.code.android.core.data.endpoint
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Opt-in disposable lab with no external publishing and a synthetic managed repository. */
class LiveDelegationUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val context = runner.targetContext
    private val model = WorkbenchViewModel(HttpConnections)
    private val ui get() = model.state.value

    @Test fun optInAndInspectTheFinishedAssignment() {
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("agentPort")?.toIntOrNull()
        assumeTrue(port != null)
        check(requireNotNull(port) in 1024..65535 && BuildConfig.DEBUG && context.packageName.endsWith(".qa.pass24"))
        val mode = requireNotNull(args.getString("agentMode"))
        check(mode == "team" || mode == "standard")
        val file = File(context.cacheDir, "agent-lab")
        val service =
            try {
                HttpWorkspace(CodeHttp(endpoint("http://127.0.0.1:$port"), file.readText().trim()))
            } finally {
                file.delete()
            }
        runBlocking { model.pairing.signIn(service, "local", null) }
        val access = requireNotNull(ui.access)
        val chosen = args.getString("agentModel") ?: "openai/gpt-5.4-mini"
        val target = access.targets.single { it.id == "interactive" && !it.local }
        check(target.autoApproveTools == listOf("code_workspace"))
        check(access.supportsDelegation(mode) && chosen in access.models)

        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            val state = model.state.collectAsState().value
            AppTheme { Workbench(state, model) {} }
        }
        compose.runOnIdle {
            model.tasks.compose()
            val auto = SessionPermissions(debug = false, autoApprove = true)
            model.tasks.draft(requireNotNull(ui.newTask).copy(targetId = target.id, model = chosen, permissions = auto))
        }
        compose.onNodeWithText("Delegation · Off").performScrollTo().performClick()
        compose.onNodeWithText(if (mode == "team") "Agent team" else "Subagents").performClick()
        val delegate =
            if (mode == "team") {
                "Use team_plan and team_assign to assign two ready tasks in the agent team. " +
                    "Use team_read and accept results via team_decide."
            } else {
                "Use subagent_spawn twice with only name and task to start two independent subagents. " +
                    "Omit assistantId entirely. Then use subagent_wait to collect their reports."
            }
        val prompt =
            "Android review. $delegate One worker named Dates should compute 12+27. Another named Times should compute 12*27. " +
                "No repository work or commands are needed. You must actually delegate and wait for both, " +
                "then use code_workspace report to state both results and which worker produced each."
        compose.onNodeWithText("Instructions").performScrollTo().performTextReplacement(prompt)
        compose.onNodeWithText("Start").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(210_000) { ui.selected?.resumable == true || ui.selected?.approval != null || ui.error != null }
        val session = requireNotNull(ui.selected)
        check(session.state == "review" && session.delegation == mode && session.approval == null)
        val refreshed = runBlocking { service.sessions.detail(session.id) }
        val workers = requireNotNull(refreshed.history.single().activity).agents
        check(workers.size >= 2)
        check(workers.all { it.status == "completed" && it.name.isNotBlank() && it.task.isNotBlank() })
        check(workers.all { (it.team != null) == (mode == "team") })

        compose.onNodeWithTag("conversation-turns").performScrollToNode(hasText("Agents"))
        compose.onNodeWithText("Agents").performScrollTo().performClick()
        compose.onNodeWithText("Finished").assertIsDisplayed()
        compose.onNodeWithText(workers.first().name).performClick()
        compose.onNodeWithText(workers.first().task).performScrollTo().assertIsDisplayed()
        if (args.getString("conversationShots") == "true" && android.os.Build.HARDWARE == "ranchu") {
            runner.uiAutomation.waitForIdle(250, 3000)
            val bitmap = checkNotNull(runner.uiAutomation.takeScreenshot())
            File(context.cacheDir, "live-$mode.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        compose.onNodeWithContentDescription("Close agents").performClick()
    }
}
