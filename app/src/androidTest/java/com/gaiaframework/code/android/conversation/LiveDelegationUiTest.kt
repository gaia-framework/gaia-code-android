package com.gaiaframework.code.android.conversation

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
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
import com.gaiaframework.code.RunAgent
import com.gaiaframework.code.SessionPermissions
import com.gaiaframework.code.android.BuildConfig
import com.gaiaframework.code.android.core.data.network.CodeHttp
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.data.network.endpoint
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import com.gaiaframework.code.android.fixtures.captureQaWindow
import com.gaiaframework.code.android.fixtures.useFixture
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Opt-in disposable lab with no external publishing and a synthetic managed repository. */
class LiveDelegationUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val context = runner.targetContext
    private val model = WorkbenchViewModel(HttpConnections)
    private val ui get() = model.state.value

    @Test fun optInAndInspectTheFinishedAssignment() {
        val port = args.getString("agentPort")?.toIntOrNull()
        assumeTrue(port != null)
        check(requireNotNull(port) in 1024..65535 && BuildConfig.DEBUG && context.packageName.endsWith(".qa.pass24"))
        val mode = requireNotNull(args.getString("agentMode"))
        val edits = args.getString("agentEdits") == "true"
        val workspace = if (edits) args.getString("agentWorkspace") ?: "isolated" else null
        check(workspace == null || workspace == "shared" || workspace == "isolated")
        check(mode == "team" || mode == "standard")
        val file = File(context.cacheDir, "agent-lab")
        val service = file.useFixture { HttpWorkspace(CodeHttp(endpoint("http://127.0.0.1:$port"), it.readText().trim())) }
        val savedId = args.getString("agentSession")
        runBlocking { model.pairing.signIn(service, "local", savedId) }
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            val state = model.state.collectAsState().value
            AppTheme { Workbench(state, model) {} }
        }
        if (savedId == null) start(mode, workspace)
        val session = requireNotNull(ui.selected)
        check(session.state == "review" && session.delegation == mode && session.approval == null)
        val refreshed = runBlocking { service.sessions.detail(session.id) }
        val workers = requireNotNull(refreshed.history.single().activity).agents
        check(workers.size >= 2)
        check(workers.all { it.status == "completed" && it.name.isNotBlank() && it.task.isNotBlank() })
        check(workers.all { (it.team != null) == (mode == "team") })
        check(refreshed.agentEdits == edits)
        val shared = refreshed.agentWorkspace == "shared"
        if (edits) checkWorkerChanges(workers, shared, savedId, workspace)

        val tag =
            when {
                shared -> "shared-$mode"
                edits -> "parallel-$mode"
                else -> "live-$mode"
            }
        inspectWorkers(workers, tag, edits, shared)
        if (shared) checkSharedOptions(mode, requireNotNull(refreshed.targetId))
    }

    private fun checkWorkerChanges(
        workers: List<RunAgent>,
        shared: Boolean,
        savedId: String?,
        workspace: String?,
    ) {
        val actualWorkspace = if (shared) "shared" else "isolated"
        if (savedId == null) check(actualWorkspace == workspace)
        check(workers.all { it.workspace == actualWorkspace && it.integration == "applied" })
        val paths = workers.flatMap { it.changes }.map { it.path }.toSet()
        if (savedId == null) check(paths == setOf("dates.md", "times.md")) else check(paths.size >= 2)
    }

    private fun inspectWorkers(
        workers: List<RunAgent>,
        tag: String,
        edits: Boolean,
        shared: Boolean,
    ) {
        compose.onNodeWithTag("conversation-turns").performScrollToNode(hasText("Agents"))
        capture("$tag-task")
        compose.onNodeWithText("Agents").performScrollTo().performClick()
        compose.onNodeWithText("Finished").assertIsDisplayed()
        capture("$tag-list")
        val inspector = model.tasks.agents
        for ((index, worker) in workers.withIndex()) {
            compose.onNodeWithText(worker.name).performScrollTo().performClick()
            compose.waitUntil(10000) { inspector.state.value?.loaded == true }
            val details = requireNotNull(inspector.state.value)
            check(details.selected == worker && details.messages.isNotEmpty())
            compose.onNodeWithTag("agent-details").assertIsDisplayed()
            if (edits) {
                val label = if (shared) "Changes applied" else "Imported by lead"
                compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
            }
            capture(if (index == 0) tag else "$tag-$index")
            if (index == 0) {
                val transcript = compose.onNodeWithTag("agent-transcript")
                transcript.performScrollToNode(hasTestTag("agent-message:${details.messages.last().id}"))
                capture("$tag-end")
            }
            compose.onNodeWithContentDescription("Back to agents").performClick()
        }
        compose.onNodeWithContentDescription("Close agents").performClick()
    }

    private fun checkSharedOptions(
        mode: String,
        targetId: String,
    ) {
        compose.runOnIdle {
            model.tasks.compose()
            model.tasks.draft(requireNotNull(ui.newTask).copy(targetId = targetId))
        }
        val label = if (mode == "team") "Agent team" else "Subagents"
        compose.onNodeWithText("Delegation · Off").performScrollTo().performClick()
        compose.onNodeWithText(label).performScrollTo().performClick()
        check(ui.newTask?.agentWorkspace == "shared")
        capture("shared-options")
        compose.onNode(hasText("$label · Shared workspace") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Separate worktrees").assertIsDisplayed()
        capture("shared-menu")
        compose.onNodeWithText("Advice only").performScrollTo().performClick()
        check(ui.newTask?.agentEdits == false)
    }

    private fun start(
        mode: String,
        requested: String?,
    ) {
        val access = requireNotNull(ui.access)
        val chosen = args.getString("agentModel") ?: "openai/gpt-5.4-mini"
        val target = access.targets.single { it.id == "interactive" && !it.local }
        check(target.autoApproveTools.all { it == "code_workspace" })
        check(access.supportsDelegation(mode) && chosen in access.models)

        compose.runOnIdle {
            model.tasks.compose()
            val permissions = SessionPermissions(debug = false, autoApprove = "code_workspace" in target.autoApproveTools)
            model.tasks.draft(requireNotNull(ui.newTask).copy(targetId = target.id, model = chosen, permissions = permissions))
        }
        compose.onNodeWithText("Delegation · Off").performScrollTo().performClick()
        compose.onNodeWithText(if (mode == "team") "Agent team" else "Subagents").performClick()
        check(access.supportsAgentWorkspace(mode, target.id, requested))
        if (ui.newTask?.agentWorkspace != requested) {
            val label = if (mode == "team") "Agent team" else "Subagents"
            compose.onNode(hasText("$label · ", substring = true) and hasClickAction()).performScrollTo().performClick()
            val option =
                when (requested) {
                    "shared" -> "Shared workspace"
                    "isolated" -> "Separate worktrees"
                    else -> "Advice only"
                }
            compose.onNodeWithText(option).performScrollTo().performClick()
            check(ui.newTask?.agentWorkspace == requested)
        }
        val delegate =
            if (mode == "team") {
                "Use team_plan and team_assign to assign two ready tasks in the agent team. " +
                    "Use team_read and accept results via team_decide."
            } else {
                "Use subagent_spawn twice with only name and task to start two independent subagents. " +
                    "Omit assistantId entirely. Then use subagent_wait to collect their reports."
            }
        val prompt =
            if (requested != null) {
                "Android example. $delegate Start both before waiting. Only workers may author files. " +
                    "Dates must use code_agent_draft write with revision new to create dates.md containing Monday. " +
                    "Times must use code_agent_draft write with revision new to create times.md containing Noon. " +
                    "Review each diff with code_agent_changes. Import only pending accepted files using code_workspace " +
                    "write, the exact path, empty content and applyRevision for revision. Do not reimport applied files. " +
                    "Run code_workspace check and report what was integrated. Do not publish."
            } else {
                "Android review. $delegate One worker named Dates should compute 12+27. Another named Times should compute 12*27. " +
                    "No repository work or commands are needed. You must actually delegate and wait for both, " +
                    "then use code_workspace report to state both results and which worker produced each."
            }
        compose.onNodeWithText("Instructions").performScrollTo().performTextReplacement(prompt)
        compose.onNodeWithText("Start").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(210_000) { ui.selected?.resumable == true || ui.selected?.approval != null || ui.error != null }
    }

    private fun capture(tag: String) {
        if (args.getString("conversationShots") != "true") return
        compose.waitForIdle()
        val bitmap =
            if (android.os.Build.HARDWARE == "ranchu") {
                runner.uiAutomation.waitForIdle(250, 3000)
                checkNotNull(runner.uiAutomation.takeScreenshot())
            } else {
                if (tag == "shared-menu") return
                compose.captureQaWindow()
            }
        File(context.cacheDir, "$tag.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
