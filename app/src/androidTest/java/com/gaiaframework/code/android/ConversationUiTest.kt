package com.gaiaframework.code.android

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.HttpConnections
import com.gaiaframework.code.android.core.data.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant

class ConversationUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val model = WorkbenchViewModel(HttpConnections)
    private val start = Instant.now().minusSeconds(94)
    private var version = 4
    private var queued = false
    private var stopped = false
    private var rich = false
    private var oneSummary = false
    private var approval = false
    private val decisions = mutableListOf<String>()
    private val editId = "7ff11ba0-d9e6-41a9-8d3b-1b198488e062"
    private val checkId = "2cd53887-682f-4d28-a034-41e40dec0132"
    private val activityReads = mutableListOf<String>()

    private fun tools(finished: Boolean): String {
        val state = if (finished) "completed" else "running"
        return """{"kind":"tool","text":"Read tests","at":"$start","operation":"read","path":"test/urls.ts","state":"completed"},
            {"kind":"tool","text":"Edited URL handling","at":"${start.plusSeconds(11)}","operation":"edit","path":"src/api/urls.ts",
             "id":"$editId","state":"completed","additions":2,"deletions":1,"hasDetail":true},
            {"kind":"tool","text":"Ran tests","at":"${start.plusSeconds(44)}","operation":"check","command":"npm test -- urls",
             "id":"$checkId","state":"$state","hasDetail":$finished}"""
    }

    private fun task(
        finished: Boolean,
        question: Boolean,
    ): String {
        val finishedAt = start.plusSeconds(92)
        val summary = "The new validation rejects malformed URLs and keeps existing API prefixes. All 12 tests passed."
        val status =
            when {
                stopped -> "stopped"
                finished -> "completed"
                else -> "running"
            }
        val state = if (status == "completed") "review" else status
        val usage = if (finished) ""","finishedAt":"$finishedAt","inputTokens":5407,"outputTokens":516""" else ""
        val result = if (finished) ""","summary":"$summary"""" else ""
        val compact = if (finished) """,{"kind":"compaction","text":"Context automatically compacted","at":"$finishedAt"}""" else ""
        val request =
            if (question) {
                ""","question":{"id":"question","text":"Which examples should the URL guide cover?","options":["Both","Local","Hosted"]}"""
            } else {
                ""
            }
        val followUp =
            if (queued) {
                ""","queuedPrompt":"Update the integration tests.","queuedModel":"Atlas","queuedReasoningEffort":"medium""""
            } else {
                ""
            }
        val events =
            """{"kind":"tool","text":"Read src/api/urls.ts","at":"$start"},
            {"kind":"reasoning","text":"The same helper handles local and hosted URLs.","at":"${start.plusSeconds(12)}"},
            {"kind":"tool","text":"Updated src/api/urls.ts","at":"${start.plusSeconds(38)}"},
            {"kind":"reasoning","text":"Tests cover missing slashes and existing prefixes.","at":"${start.plusSeconds(43)}"},
            {"kind":"progress","text":"Running URL validation tests","at":"${start.plusSeconds(52)}"}"""
        val proposal =
            if (approval) {
                ""","approval":{"id":"a1","summary":"Update the helper and check the result.","createdAt":"$start",
                "tools":[{"name":"code_workspace","summary":"Edit URL parsing","detail":"src/api/urls.ts"},
                {"name":"code_workspace","summary":"Run the URL tests","detail":"npm test -- urls"}]}"""
            } else {
                ""
            }
        val progress =
            when {
                rich -> tools(finished)
                oneSummary -> """{"kind":"reasoning","text":"Only one summary.","at":"$start"}"""
                else -> events
            }
        val accuracy = if (finished) "measured" else "estimated"
        return """{"id":"demo","title":"Validate API URLs","repository":"Example App","branch":"gaia/urls","targetId":"one",
            "host":"Managed","model":"Luna","state":"$state","attempt":"attempt-1","version":$version,"updatedAt":"now","reasoningEffort":"low",
            "history":[{"prompt":"Check how API URLs are handled, update validation and run the tests.",
            "model":"Luna","reasoningEffort":"low","activity":{"id":"run-1","status":"$status","startedAt":"$start"$usage,
            "context":{"inputTokens":4200,"windowTokens":16000,"reservedOutputTokens":4000,"usableTokens":12000,
            "accuracy":"$accuracy","at":"${start.plusSeconds(50)}"},"entries":[$progress$compact]}$result}]
            $request$followUp$proposal}"""
    }

    private fun open(
        finished: Boolean = false,
        question: Boolean = false,
    ) {
        val service =
            HttpWorkspace { path, body ->
                val response =
                    when (path) {
                        "code/capabilities" ->
                            """{"version":1,"enabled":true,"canReview":true,"questions":true,"renameSessions":true,
                            "toolApprovals":true,"interactive":$rich,
                            "targets":[{"id":"one","name":"Lab","branch":"topic","host":"Lab","interactive":$rich,"agentDebug":true}],
                            "turnModels":true,"models":["Luna","Atlas","Basic"],
                            "reasoningEfforts":{"Luna":["low","medium","high","xhigh"],"Atlas":["low","medium"]}}"""
                        "code/sessions" -> """{"sessions":[${task(finished, question)}]}"""
                        "code/sessions/demo" -> task(finished, question)
                        "code/sessions/demo/approval" -> {
                            val input = JSONObject(requireNotNull(body))
                            check(approval && input.getString("approvalId") == "a1" && input.length() == 2)
                            decisions += input.getString("decision")
                            version++
                            approval = false
                            task(finished, question)
                        }
                        "code/sessions/demo/activity/$editId" -> {
                            check(body == null)
                            activityReads += editId
                            val patch =
                                """diff --git a/src/api/urls.ts b/src/api/urls.ts
                                    |--- a/src/api/urls.ts
                                    |+++ b/src/api/urls.ts
                                    |@@ -14,3 +14,4 @@
                                    | function parse(url: string) {
                                    |-  return url
                                    |+  const api = new URL(url)
                                    |+  return api.href
                                    | }
                                """.trimMargin()
                            JSONObject().put("patch", patch).put("truncated", false).toString()
                        }
                        "code/sessions/demo/activity/$checkId" -> {
                            check(body == null)
                            activityReads += checkId
                            """{"output":"PASS test/urls.ts\n12 tests passed in 1.4 s","truncated":false}"""
                        }
                        "code/sessions/demo/tree?limit=250&q=src%2Fapi%2Furls.ts",
                        "code/sessions/demo/tree?limit=250",
                        -> """{"files":["src/api/urls.ts"]}"""
                        "code/sessions/demo/file?path=src%2Fapi%2Furls.ts" ->
                            """{"path":"src/api/urls.ts","content":"function parse(url: string) {}","revision":"digest"}"""
                        "code/sessions/demo/queue" -> {
                            val input = JSONObject(requireNotNull(body))
                            check(input.getString("attempt") == "attempt-1")
                            check(input.getString("prompt") == "Update the integration tests.")
                            check(!queued && input.getString("model") == "Atlas")
                            check(input.getString("reasoningEffort") == "medium")
                            version++
                            queued = true
                            task(finished, question)
                        }
                        "code/sessions/demo/stop" -> {
                            check(JSONObject(requireNotNull(body)).getString("attempt") == "attempt-1")
                            version++
                            stopped = true
                            queued = false
                            task(finished, question)
                        }
                        else -> error("Unexpected request")
                    }
                CodeReply(200, response)
            }
        runBlocking { model.pairing.signIn(service, "local", "demo") }
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }
    }

    /** Only capture the test composition, never the device screen or other applications. */
    private fun capture(
        name: String,
        dialog: Boolean = false,
    ) {
        val runner = InstrumentationRegistry.getInstrumentation()
        if (InstrumentationRegistry.getArguments().getString("conversationShots") != "true") return
        check(runner.targetContext.packageName == "com.gaiaframework.code.android.qa.pass24" && BuildConfig.DEBUG)
        compose.waitForIdle()
        SystemClock.sleep(350)
        val node = if (dialog) compose.onNode(isDialog()) else compose.onRoot()
        val image = node.captureToImage().asAndroidBitmap()
        File(runner.targetContext.cacheDir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun runningShowsLatestProgressAndOnlyDisclosesPublicSummariesOnDemand() {
        open()
        compose.onNodeWithText("Working for", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Running URL validation tests").assertIsDisplayed()
        compose.onNodeWithText("Read src/api/urls.ts").assertDoesNotExist()
        compose.onNodeWithText("The same helper", substring = true).assertDoesNotExist()
        capture("running")
        compose.onNodeWithText("Working for", substring = true).performClick()
        compose.onNodeWithText("Read src/api/urls.ts").assertIsDisplayed()
        compose.onNodeWithText("Show reasoning (2)").performClick()
        compose.onNodeWithText("The same helper", substring = true).assertIsDisplayed()
        capture("expanded")
        compose.onNodeWithText("Luna", substring = true).performClick()
        compose.onNodeWithText("Atlas").performClick()
        compose.onNodeWithText("Medium").performScrollTo().performClick()
        compose.onNodeWithText("Queue a follow-up").performTextReplacement("Update the integration tests.")
        compose.onNodeWithContentDescription("Queue follow-up").performClick()
        compose.onNodeWithText("Up next · Atlas · Medium").assertIsDisplayed()
        compose.onNodeWithText("Update the integration tests.").assertIsDisplayed()
        capture("queued")
        compose.onNodeWithContentDescription("Stop task").performClick()
        compose.runOnIdle { check(stopped) }
    }

    @Test fun singleSummaryUsesSingularDisclosureAndBackReturnsToSessions() {
        oneSummary = true
        open(finished = true)
        compose.onNodeWithText("Show reasoning").performClick()
        compose.onNodeWithText("Only one summary.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Validate API URLs").assertIsDisplayed()
        capture("sessions")
    }

    @Test fun effortTracksTheSelectedModelAndSurvivesRefresh() {
        open(finished = true)
        compose.onNodeWithContentDescription("Model, Luna").performClick()
        compose.onNodeWithText("Reasoning effort").assertIsDisplayed()
        capture("picker", dialog = true)
        compose.onNodeWithText("Extra high").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Refresh").performClick()
        compose.onNodeWithText("Extra high", substring = true).assertIsDisplayed()
        compose.runOnIdle { check(model.state.value.turnEffort == "xhigh") }
        capture("effort")
        compose.onNodeWithText("Luna", substring = true).performClick()
        compose.onNodeWithText("Atlas").performClick()
        compose.onNodeWithText("Extra high").assertDoesNotExist()
        compose.onNodeWithText("Medium").performScrollTo().performClick()
        compose.onNodeWithText("Atlas", substring = true).performClick()
        compose.onNodeWithText("Basic").performClick()
        capture("unsupported")
        compose.onNodeWithText("Basic", substring = true).performClick()
        compose.onNodeWithText("Reasoning effort").assertDoesNotExist()
        compose.onNodeWithText("Luna").performClick()
        compose.onNodeWithText("Auto").performScrollTo().performClick()
        compose.runOnIdle { check(model.state.value.turnEffort == null) }
    }

    @Test fun approveOneProposalWithoutAnsweringAQuestion() {
        approval = true
        open(question = true)
        compose.onNodeWithText("Your reply").assertDoesNotExist()
        capture("approval")
        compose.onNodeWithText("Review actions").performClick()
        compose.onNodeWithText("src/api/urls.ts").assertIsDisplayed()
        compose.onNodeWithText("npm test -- urls").performScrollTo().assertIsDisplayed()
        capture("approval-details", dialog = true)
        compose.onNodeWithContentDescription("Review later").performClick()
        compose.runOnIdle { check(decisions.isEmpty()) }
        compose.onNodeWithText("Review actions").performClick()
        compose.onNodeWithText("Approve once").performClick()
        compose.onNodeWithText("Your reply").assertIsDisplayed()
        compose.runOnIdle { check(decisions.single() == "approve") }
    }

    @Test fun rejectIsExplicitAndNeverChangesDebugPermission() {
        approval = true
        open()
        compose.onNodeWithText("Review actions").performClick()
        compose.onNodeWithText("Reject").performClick()
        compose.onNodeWithText("Review actions").assertDoesNotExist()
        compose.runOnIdle {
            check(decisions.single() == "reject")
            check(!model.state.value.allowDebug)
        }
    }

    @Test fun debuggingIsOffUntilConfirmedAndChangingModelsResetsIt() {
        open(finished = true)
        compose.onNodeWithContentDescription("Permissions").performClick()
        capture("permissions", dialog = true)
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { check(!model.state.value.allowDebug) }
        compose.onNodeWithContentDescription("Permissions").performClick()
        compose.onNodeWithText("Allow this turn").performClick()
        compose.onNodeWithText("Debug on").assertIsDisplayed()
        compose.runOnIdle { model.tasks.draft("Check the updated helper.") }
        capture("debug-on")
        compose.onNodeWithContentDescription("Model, Luna").performClick()
        compose.onNodeWithText("Basic").performClick()
        compose.onNodeWithText("Debug on").assertDoesNotExist()
        compose.runOnIdle { check(!model.state.value.allowDebug) }
    }

    @Test fun activitySurvivesCompletionAndInspectReportsCounts() {
        open(finished = true)
        compose.onNodeWithText("Worked for 1m 32s").assertIsDisplayed()
        compose.onNodeWithText("Context automatically compacted").assertIsDisplayed()
        capture("completed")
        compose.onNodeWithContentDescription("Run options").performClick()
        compose.onNodeWithText("Inspect run details").performClick()
        compose.onNodeWithText("Completed").assertIsDisplayed()
        compose.onNodeWithText("Reasoning effort").assertIsDisplayed()
        compose.onNodeWithText("Input tokens").assertIsDisplayed()
        compose.onNodeWithText("516").assertIsDisplayed()
        capture("inspector", dialog = true)
        compose.onNodeWithText("Close").performClick()
    }

    @Test fun questionIsInlineAlongsideTheTask() {
        open(question = true)
        compose.onNodeWithText("Both").performClick()
        compose.onNodeWithContentDescription("Send reply").assertIsDisplayed()
        capture("question")
    }

    @Test fun groupTogglesInlinePatchAndOutputAndSurvivesRefresh() {
        rich = true
        open(finished = true)
        val group = compose.onNodeWithText("Read a file, edited a file, ran a command")
        val file = compose.onNodeWithText("src/api/urls.ts")
        val command = compose.onNodeWithText("npm test -- urls")
        file.assertDoesNotExist()
        capture("group")
        group.performClick()
        compose.onNodeWithText("+2").assertIsDisplayed()
        compose.onNodeWithText("−1").assertIsDisplayed()
        check(activityReads.isEmpty())
        capture("tools")
        file.performClick()
        compose.onNodeWithText("+  const api", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Copy patch").performScrollTo().assertIsDisplayed()
        capture("diff")
        compose.onNodeWithContentDescription("Refresh").performClick()
        compose.onNodeWithText("-  return url", substring = true).assertIsDisplayed()
        file.performClick()
        command.performClick()
        compose.onNodeWithContentDescription("Copy command").assertIsDisplayed()
        compose.onNodeWithContentDescription("Copy output").assertIsDisplayed()
        compose.onNodeWithText("PASS test/", substring = true).performScrollTo().assertIsDisplayed()
        capture("output")
        command.performClick()
        group.performClick()
        compose.onNodeWithContentDescription("Refresh").performClick()
        file.assertDoesNotExist()
        check(activityReads == listOf(editId, checkId))
        compose.onNodeWithText("35%").performClick()
        compose.onNodeWithText("Last request · 35% measured").assertIsDisplayed()
        compose.onNodeWithText("Entire run").assertIsDisplayed()
        capture("context", dialog = true)
        compose.onNodeWithText("Close").performClick()
        group.performClick()
        compose.onNodeWithContentDescription("Open src/api/urls.ts").performClick()
        compose.waitUntil(5000) {
            model.state.value.opened
                ?.path == "src/api/urls.ts"
        }
        capture("file")
    }

    @Test fun runningToolAndEstimatedContextAreIdentified() {
        rich = true
        open()
        compose.onNodeWithText("Read a file, edited a file, running a command").performClick()
        compose.onNodeWithText("Running · ", substring = true).assertIsDisplayed()
        capture("tools-running")
        compose.onNodeWithText("≈35%").performClick()
        compose.onNodeWithText("Last request · 35% estimated").assertIsDisplayed()
        check(activityReads.isEmpty())
    }
}
