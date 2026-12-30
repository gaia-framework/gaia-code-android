package com.gaiaframework.code.android.conversation

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.BuildConfig
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import com.gaiaframework.code.android.fixtures.TestClipboard
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class ConversationUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val model = WorkbenchViewModel(HttpConnections)
    private val clipboard = TestClipboard()
    private var summary = "The new validation rejects malformed URLs and keeps existing API prefixes. All 12 tests passed."
    private val start = Instant.now().minusSeconds(94)
    private var version = 4
    private var queued = false
    private var steering = false
    private var steeringId: String? = null
    private var stopped = false
    private var answered = false
    private var grouped = false
    private var groupWrites = 0
    private var loseGroupReceipt = false
    private var stopping = false
    private var loseStopReply = false
    private var rich = false
    private var oneSummary = false
    private var longHistory = false
    private var sized = false
    private var approval = false
    private var questionText = "Which examples should the URL guide cover?"
    private var options = listOf("Both", "Local", "Hosted")
    private var policy = false
    private var granted = false
    private var revoked = 0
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

    private fun activityStatus(finished: Boolean): String =
        when {
            stopped -> "stopped"
            finished -> "completed"
            else -> "running"
        }

    private fun sessionState(status: String): String =
        when {
            status == "completed" -> "review"
            stopping -> "stopping"
            else -> status
        }

    private fun task(
        finished: Boolean,
        question: Boolean,
    ): String {
        val finishedAt = start.plusSeconds(92)
        val status = activityStatus(finished)
        val state = sessionState(status)
        val attempt = if (state == "running") ""","attempt":"attempt-1","steerable":$steering""" else ""
        val receipt =
            steeringId
                ?.let {
                    ""","steering":[{"id":"$it","prompt":"Check mobile","status":"applied","at":"$start"}]"""
                }.orEmpty()
        val usage = if (finished) ""","finishedAt":"$finishedAt","inputTokens":5407,"outputTokens":516""" else ""
        val result = if (finished) ""","summary":${JSONObject.quote(summary)}""" else ""
        val reviewMessage = if (finished) ""","message":"Ready for review"""" else ""
        val compact = if (finished) """,{"kind":"compaction","text":"Context automatically compacted","at":"$finishedAt"}""" else ""
        val request = questionPayload(question)
        val followUp =
            if (queued) {
                ""","queuedPrompt":"Update the integration tests.","queuedModel":"Atlas","queuedReasoningEffort":"medium""""
            } else {
                ""
            }
        val progress = progressEntries(finished)
        val proposal =
            if (approval) {
                ""","approval":{"id":"a1","summary":"Update the helper and check the result.","createdAt":"$start",
                "tools":[{"name":"code_workspace","summary":"Edit URL parsing","detail":"src/api/urls.ts"},
                {"name":"code_workspace","summary":"Run the URL tests","detail":"npm test -- urls"}]}"""
            } else {
                ""
            }

        val accuracy = if (finished) "measured" else "estimated"
        val review = if (sized && finished) ""","review":{"revision":"test","diff":"","checks":[]}""" else ""
        val grant = if (granted) ""","permissions":{"debug":true,"autoApprove":true}""" else ""
        return """{"id":"demo","title":"Validate API URLs","repository":"Example App","branch":"gaia/urls","targetId":"one",
            "host":"Managed","model":"Luna","state":"$state"$attempt,"version":$version,"updatedAt":"now","reasoningEffort":"low",
            "history":[{"prompt":"Check how API URLs are handled, update validation and run the tests.",
            "model":"Luna","reasoningEffort":"low"${recordedReplies()},"activity":{"id":"run-1","status":"$status","startedAt":"$start"$usage,
            "context":{"inputTokens":4200,"windowTokens":16000,"reservedOutputTokens":4000,"usableTokens":12000,
            "accuracy":"$accuracy","at":"${start.plusSeconds(if (finished) 92 else 50)}"},"entries":[$progress$compact]}$result}]
            $request$followUp$proposal$grant$review$reviewMessage$receipt}"""
    }

    private fun recordedReplies(): String {
        if (!grouped || !answered) return ""
        return ""","clarifications":[{"question":"Which environment?","answer":"Staging"},
            {"question":"Which checks should run?","answer":"Only the smoke tests"},
            {"question":"Should the examples include screenshots?"}]"""
    }

    private fun questionPayload(question: Boolean): String =
        if (grouped && !stopped && !answered) {
            ""","question":{"id":"group","text":"Which environment?","items":[
                {"id":"environment","text":"Which environment?","options":["Local","Staging"]},
                {"id":"checks","text":"Which checks should run?","options":["Unit tests","All tests"]},
                {"id":"docs","text":"Should the examples include screenshots?"}]}"""
        } else if (question && !stopped && !answered) {
            ""","question":{"id":"question","text":${JSONObject.quote(questionText)},"options":${JSONArray(options)}}"""
        } else {
            ""
        }

    private fun progressEntries(finished: Boolean): String {
        if (answered && grouped) {
            val answeredAt = start.plusSeconds(25)
            return """{"kind":"progress","text":"Reading the URL guide","at":"$start"},
                {"kind":"clarification","id":"clarification:0","text":"Question answered","at":"$answeredAt"},
                {"kind":"clarification","id":"clarification:1","text":"Question answered","at":"$answeredAt"},
                {"kind":"clarification","id":"clarification:2","text":"Question skipped","at":"$answeredAt"},
                {"kind":"progress","text":"Running smoke tests","at":"${start.plusSeconds(34)}"}"""
        }
        val events =
            """{"kind":"tool","text":"Read src/api/urls.ts","at":"$start"},
            {"kind":"reasoning","text":"The same helper handles local and hosted URLs.","at":"${start.plusSeconds(12)}"},
            {"kind":"tool","text":"Updated src/api/urls.ts","at":"${start.plusSeconds(38)}"},
            {"kind":"reasoning","text":"Tests cover missing slashes and existing prefixes.","at":"${start.plusSeconds(43)}"},
            {"kind":"progress","text":"Running URL validation tests","at":"${start.plusSeconds(52)}"}"""
        return when {
            longHistory ->
                (1..150).joinToString(",") { index ->
                    """{"kind":"reasoning","text":"Summary $index","at":"$start"},
                    {"kind":"progress","text":"Step $index","at":"$start"}"""
                }
            rich -> tools(finished)
            oneSummary -> """{"kind":"reasoning","text":"Only one summary.","at":"$start"}"""
            else -> events
        }
    }

    private fun recordAnswers(input: JSONObject) {
        if (grouped) {
            check(input.getString("questionId") == "group" && input.length() == 2)
            val replies = input.getJSONArray("answers")
            check(replies.length() == 3)
            check(replies.getJSONObject(0).getString("id") == "environment")
            check(replies.getJSONObject(0).getString("answer") == "Staging")
            check(replies.getJSONObject(1).getString("id") == "checks")
            check(replies.getJSONObject(1).getString("answer") == "Only the smoke tests")
            check(replies.getJSONObject(2).getString("id") == "docs")
            check(replies.getJSONObject(2).getBoolean("skip") && !replies.getJSONObject(2).has("answer"))
            groupWrites++
        } else {
            val expected = if (approval) "Local" else "Only local examples"
            check(input.getString("questionId") == "question")
            check(input.getString("answer") == expected && input.length() == 2)
        }
        answered = true
        version++
    }

    private fun conversationReply(
        path: String,
        body: String?,
        finished: Boolean,
        question: Boolean,
    ): CodeReply {
        val response =
            when (path) {
                "code/capabilities" ->
                    """{"version":1,"enabled":true,"canReview":true,"questions":true,"renameSessions":true,
                    "toolApprovals":true,"interactive":$rich,"sessionPermissions":$policy,"groupedQuestions":$grouped,"steering":$steering,
                    "targets":[{"id":"one","name":"Lab","branch":"topic","host":"Lab","interactive":$rich,"agentDebug":true,
                    "autoApproveTools":["workspace_debug_start"]}],
                    "turnModels":true,"models":["Luna","Atlas","Basic"],
                    "reasoningEfforts":{"Luna":["low","medium","high","xhigh"],"Atlas":["low","medium"]}}"""
                "code/sessions" -> """{"sessions":[${task(finished, question)}]}"""
                "code/sessions/demo" -> task(finished, question)
                "code/sessions/demo/turns" -> {
                    val input = JSONObject(requireNotNull(body))
                    val grant = input.getJSONObject("permissions")
                    check(input.getLong("version") == version.toLong() && !input.has("allowDebug"))
                    check(grant.getBoolean("debug") && grant.getBoolean("autoApprove"))
                    granted = true
                    version++
                    task(finished, question)
                }
                "code/sessions/demo/permissions" -> {
                    val input = JSONObject(requireNotNull(body))
                    val grant = input.getJSONObject("permissions")
                    check(input.getLong("version") == version.toLong() && input.length() == 2)
                    check(!grant.getBoolean("debug") && !grant.getBoolean("autoApprove"))
                    granted = false
                    revoked++
                    version++
                    task(finished, question)
                }
                "code/sessions/demo/answer" -> {
                    recordAnswers(JSONObject(requireNotNull(body)))
                    if (loseGroupReceipt) return CodeReply(503, "")
                    task(finished, question)
                }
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
                "code/sessions/demo/steer" -> {
                    val input = JSONObject(requireNotNull(body))
                    check(steeringId == null && input.length() == 3)
                    check(input.getString("attempt") == "attempt-1" && input.getString("prompt") == "Check mobile")
                    steeringId = input.getString("requestId")
                    version++
                    task(finished, question)
                }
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
                    queued = false
                    if (loseStopReply) {
                        stopping = true
                        return CodeReply(503, "")
                    }
                    stopped = true
                    task(finished, question)
                }
                else -> error("Unexpected request")
            }
        return CodeReply(200, response)
    }

    private fun open(
        finished: Boolean = false,
        question: Boolean = false,
        width: Int? = null,
        height: Int = 760,
        scale: Float = 1f,
    ) {
        sized = width != null
        val service = HttpWorkspace { path, body -> conversationReply(path, body, finished, question) }
        runBlocking { model.pairing.signIn(service, "local", "demo") }
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            val ui = model.state.collectAsState().value
            if (width == null) {
                AppTheme { Workbench(ui, model) {} }
            } else {
                BoxWithConstraints {
                    // Fit the entire test viewport even when its orientation differs from the device.
                    val fitted = minOf(constraints.maxWidth.toFloat() / width, constraints.maxHeight.toFloat() / height)
                    val density = Density(fitted, scale)
                    CompositionLocalProvider(LocalDensity provides density, LocalClipboard provides clipboard) {
                        Box(Modifier.size(width.dp, height.dp).testTag("scaled-window")) {
                            AppTheme(dark = width > 600) { Workbench(ui, model) {} }
                        }
                    }
                }
            }
        }
    }

    /** Only capture the test composition, never the device screen or other applications. */
    private fun capture(
        name: String,
        dialog: Boolean = false,
    ) {
        if (InstrumentationRegistry.getArguments().getString("conversationShots") != "true") return
        // Compose can capture dialogs only on API 28+. Keep all assertions on older devices.
        if (dialog && Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val runner = InstrumentationRegistry.getInstrumentation()
        check(runner.targetContext.packageName == "com.gaiaframework.code.android.qa.pass24" && BuildConfig.DEBUG)
        compose.waitForIdle()
        SystemClock.sleep(350)
        val node =
            when {
                dialog -> compose.onNode(isDialog())
                sized -> compose.onNodeWithTag("scaled-window")
                else -> compose.onRoot()
            }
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
        compose.onNodeWithText("Reasoning (2)").performClick()
        compose.onNodeWithText("The same helper", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Reasoning summary · 1 of 2").assertIsDisplayed()
        compose.onNodeWithText("Reasoning summary · 2 of 2").assertIsDisplayed()
        val first = compose.onNodeWithText("The same helper", substring = true).getUnclippedBoundsInRoot()
        val edit = compose.onNodeWithText("Updated src/api/urls.ts").getUnclippedBoundsInRoot()
        val second = compose.onNodeWithText("Tests cover missing", substring = true).getUnclippedBoundsInRoot()
        check(first.top < edit.top && edit.top < second.top)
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

    @Test fun lostStopResponseReconcilesPendingQuestionAndPreservesDraft() {
        loseStopReply = true
        open(question = true)
        compose.runOnIdle { model.tasks.draft("Keep my draft") }
        compose.onNodeWithContentDescription("Stop task").assertIsDisplayed().performClick()
        compose.onNodeWithText("Stopping task…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Stop task").assertDoesNotExist()
        compose.onNodeWithText("Which examples should the URL guide cover?").assertDoesNotExist()
        capture("stopping")
        compose.runOnIdle {
            stopping = false
            stopped = true
            version++
            runBlocking { model.navigation.poll() }
            val task = model.state.value.selected
            check(task?.state == "stopped")
            check(model.state.value.taskDraft == "Keep my draft")
        }
        compose.onNodeWithText("Stopping task…").assertDoesNotExist()
        capture("stopped")
    }

    @Test fun groupPreservesEachDraftAcrossApprovalNavigationAndSubmitsOnce() {
        grouped = true
        approval = true
        open()
        compose.onNodeWithText("View question").performScrollTo().performClick()
        compose.onNodeWithText("1 of 3").assertIsDisplayed()
        capture("group-inline")
        compose.onNodeWithText("Local").performScrollTo().performClick()
        compose.onNodeWithText("Next").performScrollTo().performClick()
        compose.onNodeWithText("2 of 3").assertIsDisplayed()
        compose.onNodeWithText("Your reply").performScrollTo().performTextReplacement("Only the smoke tests")
        compose.onNodeWithText("View approval").performScrollTo().performClick()
        compose.onNodeWithText("View question").performScrollTo().performClick()
        compose.onNodeWithText("Only the smoke tests").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Previous question").performScrollTo().performClick()
        compose.runOnIdle {
            val draft = requireNotNull(model.state.value.questionDrafts)
            check(draft.answer(requireNotNull(draft.current)).text == "Local")
        }
        compose.onNodeWithContentDescription("Next question").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Next question").performScrollTo().performClick()
        compose.onNodeWithText("3 of 3").assertIsDisplayed()
        compose.onNodeWithText("Review answers").performScrollTo().performClick()
        compose.onNodeWithText("Submit all").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithContentDescription("Edit answer 3").performScrollTo().performClick()
        compose.onNodeWithText("Skip").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Edit answer 1").performScrollTo().performClick()
        compose.onNodeWithText("Staging").performScrollTo().performClick()
        compose.onNodeWithText("Review answers").performScrollTo().performClick()
        compose.onNodeWithText("Submit all").performScrollTo().assertIsDisplayed()
        capture("group-review")
        compose.onNodeWithText("Submit all").performClick()
        compose.waitUntil(5000) {
            model.state.value.selected
                ?.question == null
        }
        compose.onNodeWithText("Review actions").performScrollTo().assertIsDisplayed()
        check(approval && decisions.isEmpty() && groupWrites == 1)
    }

    @Test fun recordedAnswersStayWithTheirQuestionsAtLargeText() {
        grouped = true
        answered = true
        open(finished = true, width = 320, height = 675, scale = 1.5f)
        compose.onNodeWithText("Which environment?").assertDoesNotExist()
        disclosure("Worked for 1m 32s", "Collapsed").performScrollTo().performClick()

        fun assertPair(
            question: String,
            answer: String,
        ) {
            val prompt = compose.onNodeWithText(question).performScrollTo().assertIsDisplayed()
            val reply = compose.onNodeWithText(answer).performScrollTo().assertIsDisplayed()
            val before = prompt.getUnclippedBoundsInRoot()
            val after = reply.getUnclippedBoundsInRoot()
            check(before.left == after.left && before.bottom <= after.top)
        }

        val before = compose.onNodeWithText("Reading the URL guide").getUnclippedBoundsInRoot()
        val first = compose.onNodeWithText("Which environment?").getUnclippedBoundsInRoot()
        check(before.bottom <= first.top && before.left == first.left)
        assertPair("Which environment?", "Staging")
        assertPair("Which checks should run?", "Only the smoke tests")
        assertPair("Should the examples include screenshots?", "Skipped")
        val after = compose.onNodeWithText("Running smoke tests").getUnclippedBoundsInRoot()
        check(compose.onNodeWithText("Skipped").getUnclippedBoundsInRoot().bottom <= after.top && after.left == first.left)
        compose.onNodeWithText("Question answered").assertDoesNotExist()
        compose.onNodeWithText("Question skipped").assertDoesNotExist()
        compose.onNodeWithText(summary).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Your reply").assertDoesNotExist()
        val noChecks = "No check results for this revision"
        compose.onNodeWithTag("conversation-turns").performScrollToNode(hasText(noChecks))
        compose.onNodeWithText(noChecks).assertIsDisplayed()
        compose.onNodeWithText("Run checks").assertDoesNotExist()
    }

    @Test fun liveRepliesExpandWithWorkingAndCollapseWithoutHidingProgress() {
        grouped = true
        answered = true
        open()
        val working = compose.onNodeWithText("Working for", substring = true)
        compose.onNodeWithText("Running smoke tests").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Staging").assertDoesNotExist()
        working.performScrollTo().performClick()
        val clock = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())
        val times = listOf(0L, 25L, 34L).map { clock.format(start.plusSeconds(it)) }
        // Several events can share a minute. The entire question group carries one timestamp.
        compose.onAllNodesWithText(times[1]).assertCountEquals(times.count { it == times[1] })
        compose.onNodeWithText("Staging").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Skipped").performScrollTo().assertIsDisplayed()
        working.performScrollTo().performClick()
        compose.onNodeWithText("Staging").assertDoesNotExist()
        compose.onNodeWithText("Running smoke tests").performScrollTo().assertIsDisplayed()
    }

    @Test fun groupSurvivesTaskSwitchAndLostReceiptWithoutResubmitting() {
        grouped = true
        loseGroupReceipt = true
        open(width = 600, height = 330, scale = 1.4f)
        compose.onNodeWithText("Open question").performClick()
        compose.onNodeWithText("Staging").performScrollTo().performClick()
        compose.onNodeWithText("Next").performScrollTo().performClick()
        compose.onNodeWithText("Your reply").performScrollTo().performTextReplacement("Only the smoke tests")
        capture("group-reader", dialog = true)
        compose.onNodeWithContentDescription("Close question").performClick()
        compose.runOnIdle { model.navigation.selectId(null) }
        compose.waitUntil(5000) { model.state.value.selected == null && !model.state.value.busy }
        compose.runOnIdle { model.navigation.selectId("demo") }
        compose.waitUntil(5000) {
            model.state.value.selected
                ?.id == "demo" &&
                !model.state.value.busy
        }
        compose.onNodeWithText("Open question").performClick()
        compose.onNodeWithText("2 of 3").assertIsDisplayed()
        compose.onNodeWithText("Only the smoke tests").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Next").performScrollTo().performClick()
        compose.onNodeWithText("Skip").performScrollTo().performClick()
        capture("group-full-review", dialog = true)
        compose.onNodeWithText("Submit all").performScrollTo().performClick()
        compose.waitUntil(5000) { model.state.value.answerPending && !model.state.value.busy }
        compose.runOnIdle {
            model.tasks.answer("group")
            model.navigation.refresh()
        }
        compose.waitUntil(5000) {
            model.state.value.selected
                ?.question == null
        }
        check(groupWrites == 1 && model.state.value.questionDrafts == null)
    }

    @Test fun groupedQuestionPagerWrapsWithApprovalAndEnlargedText() {
        grouped = true
        approval = true
        open(width = 326, height = 718, scale = 1.45f)
        compose.onNodeWithText("View question").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Question 1 of 3").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Previous question").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Next question").performScrollTo().performClick()
        compose.onNodeWithText("Which checks should run?").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("View approval").performScrollTo().assertIsDisplayed()
        capture("group-small")
        compose.onNodeWithContentDescription("Open full question").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Question 2 of 3").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Next question").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Question 3 of 3").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Next question").assertIsNotEnabled()
        check(groupWrites == 0 && approval && decisions.isEmpty())
    }

    @Test fun shortWindowKeepsStopAvailableWhileReadingAQuestion() {
        open(question = true, width = 600, height = 330, scale = 1.4f)
        val stop = compose.onNodeWithContentDescription("Stop task")
        stop.assertIsDisplayed()
        capture("short-question")
        compose.onNodeWithText("Open question").assertIsDisplayed().performClick()
        compose.onNodeWithText(questionText).assertIsDisplayed()
        compose.onNodeWithText("Both").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Send reply").performScrollTo().assertIsDisplayed()
        capture("short-open", dialog = true)
        compose.onNodeWithContentDescription("Close question").performClick()
        compose.runOnIdle { check(model.state.value.agentReply == "Both") }
        stop.performClick()
        compose.runOnIdle { check(stopped) }
    }

    @Test fun shortWindowCanReadBothTheApprovalAndTheQuestion() {
        approval = true
        open(question = true, width = 600, height = 330, scale = 1.4f)
        val review = compose.onNodeWithContentDescription("Review actions")
        review.assertIsDisplayed()
        compose.onNodeWithContentDescription("Stop task").assertIsDisplayed()
        capture("short-both")
        compose.onNodeWithText("Open question").assertIsDisplayed().performClick()
        compose.onNodeWithText(questionText).assertIsDisplayed()
        compose.onNodeWithText("Local").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Close question").performClick()
        review.performClick()
        compose.onNodeWithText("Approve once").assertIsDisplayed()
        compose.onNodeWithContentDescription("Review later").performClick()
        compose.runOnIdle {
            check(model.state.value.agentReply == "Local")
            check(approval && !answered && decisions.isEmpty())
        }
    }

    @Test fun longQuestionAndOptionsWrapWithApprovalAndLargeText() {
        approval = true
        questionText = "What test data should we use?\n\n" +
            "The following fixture comes from our test branch. ".repeat(12) +
            "\n" + "unbroken".repeat(18) + "\nInclude the final record?"
        // The full-screen reader can reach 760 dp on tablets. Force the second line to wrap there too.
        options = listOf("Only the local records", "Include this test ID:\n" + "ExampleLongID".repeat(10))
        open(question = true, width = 320, height = 810, scale = 1.5f)
        compose.onNodeWithText("View question").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Open full question").performScrollTo().performClick()

        fun assertWrapped(text: String) {
            compose.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { getLayout ->
                val layouts = mutableListOf<TextLayoutResult>()
                check(getLayout(layouts))
                val layout = layouts.single()
                check(layout.lineCount >= 3 && !layout.hasVisualOverflow) {
                    "Expected wrapped text without clipping, got ${layout.lineCount} lines in ${layout.size}"
                }
            }
        }

        assertWrapped(questionText)
        assertWrapped(options.last())
        capture("reader-text", dialog = true)
        compose
            .onNodeWithText(options.last())
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        capture("reader-choice", dialog = true)
        compose
            .onNodeWithText("Your reply")
            .performScrollTo()
            .performClick()
            .performTextReplacement("Include both sets")
        compose.onNodeWithContentDescription("Send reply").performScrollTo().assertIsDisplayed()
        capture("reader-ime", dialog = true)
        compose.onNodeWithContentDescription("Close question").performClick()
        compose.onNodeWithText("View approval").performScrollTo().performClick()
        compose.runOnIdle {
            check(model.state.value.agentReply == "Include both sets")
            check(model.state.value.proposal != null)
        }
    }

    @Test fun compactReasoningKeepsTheSameLabelAndShowsNumberedSummaries() {
        open(width = 340, height = 760, scale = 1.25f)
        val label = "Reasoning (2)"
        disclosure(label, "Collapsed").performScrollTo().performClick()
        disclosure(label, "Expanded").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Reasoning summary · 1 of 2").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Reasoning summary · 2 of 2").performScrollTo().assertIsDisplayed()
        capture("compact-summaries")
        disclosure(label, "Expanded").performScrollTo().performClick()
        compose.onNodeWithText("Reasoning summary · 1 of 2").assertDoesNotExist()
    }

    @Test fun numberedSummariesFoldIndependentlyAndKeepSurroundingSteps() {
        open()
        val first = "Reasoning summary · 1 of 2"
        val second = "Reasoning summary · 2 of 2"
        disclosure("Reasoning (2)", "Collapsed").performClick()
        disclosure(first, "Expanded").performScrollTo().performClick()
        disclosure(first, "Collapsed").assertIsDisplayed()
        compose.onNodeWithText("The same helper", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Read src/api/urls.ts").assertIsDisplayed()
        compose.onNodeWithText("Updated src/api/urls.ts").assertIsDisplayed()
        compose.onNodeWithText("Tests cover missing", substring = true).performScrollTo().assertIsDisplayed()
        capture("first-collapsed")
        disclosure(second, "Expanded").performScrollTo().performClick()
        disclosure(second, "Collapsed").assertIsDisplayed()
        compose.onNodeWithText("Tests cover missing", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Running URL validation tests").performScrollTo().assertIsDisplayed()
        capture("both-collapsed")

        disclosure("Reasoning (2)", "Expanded").performScrollTo().performClick()
        disclosure("Reasoning (2)", "Collapsed").performClick()
        disclosure(first, "Collapsed").performScrollTo().performClick()
        compose.onNodeWithText("The same helper", substring = true).assertIsDisplayed()
        disclosure(second, "Collapsed").performScrollTo().assertIsDisplayed()
        capture("second-collapsed")
    }

    @Test fun singleSummaryUsesSingularDisclosureAndBackReturnsToSessions() {
        oneSummary = true
        open(finished = true)
        compose.onNodeWithText("Reasoning").performClick()
        compose.onNodeWithText("Only one summary.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Validate API URLs").assertIsDisplayed()
        compose.onNodeWithText("Completed").assertIsDisplayed()
        compose.onNodeWithText("Ready for review").assertDoesNotExist()
        capture("sessions")
        compose.onNodeWithText("Search sessions").performTextInput("no match")
        compose.onNodeWithText("No matches").performScrollTo().assertIsDisplayed()
        compose
            .onNodeWithContentDescription("Clear search")
            .performScrollTo()
            .assertTouchHeightIsEqualTo(48.dp)
            .performClick()
        compose.onNodeWithText("Validate API URLs").performScrollTo().assertIsDisplayed()
    }

    private fun disclosure(
        title: String,
        state: String,
    ) = compose
        .onNodeWithText(title)
        .assertHeightIsAtLeast(48.dp)
        .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state))

    @Test fun inspectRunKeepsItsOwnAccessibleReasoningControl() {
        open(finished = true)
        disclosure("Reasoning (2)", "Collapsed").assertIsDisplayed()
        capture("reasoning-collapsed")
        compose.onNodeWithContentDescription("Run options").performClick()
        compose.onNodeWithText("Inspect run details").performClick()
        val dialog = hasAnyAncestor(isDialog())
        compose
            .onNode(dialog and hasText("Reasoning (2)"))
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
            .performClick()
        compose
            .onNode(dialog and hasText("Reasoning (2)"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        compose.onNodeWithText("Tests cover missing", substring = true).performScrollTo().assertIsDisplayed()
        capture("reasoning-inspect", dialog = true)
        val first = compose.onNode(dialog and hasText("Reasoning summary · 1 of 2"))
        first.performScrollTo().performClick()
        first.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        compose.onNodeWithText("The same helper", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Tests cover missing", substring = true).performScrollTo().assertIsDisplayed()
        capture("inspect-collapsed", dialog = true)
        compose.onNodeWithText("Close").performClick()
        disclosure("Reasoning (2)", "Collapsed").performClick()
        disclosure("Reasoning summary · 1 of 2", "Expanded").performScrollTo().assertIsDisplayed()
        disclosure("Reasoning (2)", "Expanded").performClick()
        compose.onNodeWithText("The same helper", substring = true).assertDoesNotExist()
    }

    @Test fun longTurnRendersOnDemandAndKeepsTheLastSummaryReachable() {
        longHistory = true
        open(finished = true)
        val label = "Reasoning (150)"
        repeat(3) {
            disclosure(label, "Collapsed").performClick()
            val lists = compose.onAllNodes(hasScrollToIndexAction())
            val timeline = lists[lists.fetchSemanticsNodes().lastIndex]
            // Make the nested viewport visible in the outer conversation before testing the inner scroll.
            timeline.performScrollTo().performScrollToIndex(0)
            compose.onNodeWithText("Summary 1").assertIsDisplayed()
            compose.onNodeWithText("Summary 150").assertDoesNotExist()
            val first = "Reasoning summary · 1 of 150"
            disclosure(first, "Expanded").performClick()
            timeline.performScrollToIndex(298)
            if (it == 0) capture("long-activity")
            compose.onNodeWithText("Summary 150").assertIsDisplayed()
            timeline.performScrollToIndex(0)
            disclosure(first, "Collapsed").assertIsDisplayed()
            compose.onNodeWithText("Summary 1").assertDoesNotExist()
            compose.onNodeWithText("Step 1").assertIsDisplayed()
            compose.onNodeWithText("Summary 2").assertIsDisplayed()
            disclosure(first, "Collapsed").performClick()
            compose.onNodeWithText("Summary 1").assertIsDisplayed()
            disclosure("Reasoning (150)", "Expanded").performScrollTo().performClick()
            compose.onNodeWithText("Summary 150").assertDoesNotExist()
            disclosure("Worked for 1m 32s", "Expanded").performScrollTo().performClick()
        }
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

    @Test fun modelSearchFiltersWithoutChangingTheSelection() {
        open(finished = true)
        compose.onNodeWithContentDescription("Model, Luna").performClick()
        val search = compose.onNodeWithText("Search models")
        search.performTextReplacement("No match")
        compose.onNodeWithText("No matching models").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear model search").performClick()
        search.performTextReplacement("ATl")
        search.performImeAction()
        compose.onNodeWithText("Basic").assertDoesNotExist()
        compose.onNodeWithText("Reasoning effort").assertDoesNotExist()
        compose.onNodeWithText("Atlas").assertIsDisplayed()
        capture("model-search", dialog = true)
        compose.onNodeWithText("Atlas").performClick()
        compose.onNodeWithText("Extra high").assertDoesNotExist()
        capture("matched-model", dialog = true)
        compose.onNodeWithText("Medium").performScrollTo().performClick()
        compose.runOnIdle { check(model.state.value.turnEffort == "medium") }
    }

    @Test fun optInToSessionPermissionsAndRevokeBetweenTurns() {
        policy = true
        open(finished = true)
        compose.onNodeWithText("Ask").performClick()
        compose.onNodeWithText("Session").performClick()
        compose.onNodeWithText("Auto").performScrollTo().performClick()
        compose.onNodeWithText("workspace_debug_start").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Mandatory approvals", substring = true).performScrollTo().assertIsDisplayed()
        capture("session-access", dialog = true)
        compose.onNodeWithText("Apply").performClick()
        compose.runOnIdle {
            check(!granted)
            model.tasks.draft("Inspect the helper.")
        }
        compose.onNodeWithText("Auto").assertIsDisplayed()
        compose.onNodeWithContentDescription("Send follow-up").performClick()
        compose.onNodeWithContentDescription("Refresh").performClick()
        compose.onNodeWithText("Debugging and Auto · Session").assertIsDisplayed()
        capture("session-active")
        compose.onNodeWithText("Revoke").performClick()
        compose.onNodeWithText("Revoke now").performClick()
        compose.runOnIdle { check(revoked == 1 && !granted) }
        compose.onNodeWithText("Ask").assertIsDisplayed()
    }

    @Test fun revokeDuringWorkNeverApprovesAnOutstandingRequest() {
        policy = true
        granted = true
        approval = true
        open()
        compose.onNodeWithText("Revoke").performClick()
        capture("revoke", dialog = true)
        compose.onNodeWithText("Revoke now").performClick()
        compose.runOnIdle { check(revoked == 1 && !granted && decisions.isEmpty()) }
        compose.onNodeWithText("Review actions").assertIsDisplayed()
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

    @Test
    fun quotingAReplyFocusesTheEditableDraftAfterTheQuote() {
        summary = "Line one\n\nLine three"
        open(finished = true)
        val draft = compose.onNodeWithText("Follow-up instructions")
        draft.performTextReplacement("Draft")
        val quote = compose.onNodeWithContentDescription("Quote reply")
        quote.performScrollTo().assertIsDisplayed().performClick()

        val expected = "Draft\n\n> Line one\n> \n> Line three\n\n"
        draft.assertIsFocused().assert(hasText(expected))
        draft.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(expected.length)))
        draft.performTextInput("Next")
        compose.runOnIdle { check(model.state.value.taskDraft == expected + "Next") }
    }

    @Test
    fun reusingAnActivePromptStartsAnEditableQueueDraftWithoutSendingIt() {
        open()
        val expected = requireNotNull(model.state.value.selected).history.single().prompt
        val reuse = compose.onNodeWithContentDescription("Reuse prompt")
        reuse.performScrollTo().assertIsDisplayed().performClick()

        val draft = compose.onNodeWithText("Queue a follow-up")
        draft.assertIsFocused().assert(hasText(expected))
        draft.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(expected.length)))
        compose.onNodeWithContentDescription("Queue follow-up").assertIsDisplayed()
        compose.runOnIdle { check(model.state.value.taskDraft == expected && !queued) }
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
        compose.onNodeWithContentDescription("Send reply").assertIsNotEnabled()
        compose.onNodeWithText("Both").performClick()
        compose.onNodeWithContentDescription("Send reply").assertIsDisplayed()
        capture("question")
    }

    @Test fun replyKeepsActionsAndFollowUpNoteTogetherWhileTyping() {
        open(question = true, width = 390, height = 810)
        val input = compose.onNodeWithText("Your reply")
        val send = compose.onNodeWithContentDescription("Send reply")
        val note = compose.onNodeWithText("If the task finishes first, your reply starts a follow-up.")
        input.performScrollTo().performClick().performTextInput("Only local examples")
        input.assertIsFocused()
        send.assertIsDisplayed()
        compose.onNodeWithText("Skip").assertIsDisplayed()
        val field = input.getUnclippedBoundsInRoot()
        val button = send.getUnclippedBoundsInRoot()
        check(button.right <= field.right && button.left >= (field.left + field.right) / 2)
        check(button.top >= field.top && button.bottom <= field.bottom)
        check(note.getUnclippedBoundsInRoot().top >= field.bottom)
        capture("reply-typing")
        send.performClick()
        compose.waitUntil(5000) {
            model.state.value.selected
                ?.question == null
        }
        compose.runOnIdle { check(answered) }
    }

    @Test fun replyExplainsLengthLimitAndRecoversWhenAnOptionIsSelected() {
        open(question = true)
        val send = compose.onNodeWithContentDescription("Send reply")
        compose.onNodeWithText("Your reply").performScrollTo().performTextReplacement("x".repeat(4001))
        compose.onNodeWithText("Use up to 4,000 characters.").performScrollTo().assertIsDisplayed()
        send.assertIsNotEnabled()
        compose.onNodeWithText("Local").performScrollTo().performClick()
        compose.onNodeWithText("Use up to 4,000 characters.").assertDoesNotExist()
        compose.runOnIdle { check(!answered && model.state.value.agentReply == "Local") }
    }

    @Test fun questionKeepsItsReplyWhenAnApprovalTemporarilyTakesPriority() {
        open(question = true)
        val question = compose.onNodeWithText("Which examples should the URL guide cover?")
        question.assertIsDisplayed()
        compose.runOnIdle { model.tasks.reply("question", "Only local examples") }
        compose.onNodeWithText("Only local examples").assertIsDisplayed()
        compose.runOnIdle {
            model.tasks.draft("Keep the draft")
            approval = true
            version++
            runBlocking { model.navigation.poll() }
        }
        question.assertDoesNotExist()
        compose.onNodeWithText("View question").performScrollTo().performClick()
        compose.onNodeWithText("Only local examples").assertIsDisplayed()
        compose.onNodeWithText("View approval").performClick()
        question.assertDoesNotExist()
        compose
            .onNodeWithText("Review actions")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.onNodeWithText("Reject").assertIsDisplayed().performClick()
        question.assertIsDisplayed()
        compose.onNodeWithText("Only local examples").assertIsDisplayed()
        compose.onNodeWithText("Later").performClick()
        compose.onNodeWithText("Keep the draft").assertIsDisplayed()
        compose.onNodeWithText("Reply").performClick()
        compose.onNodeWithText("Only local examples").assertIsDisplayed()
        capture("restored-reply")
    }

    @Test fun answeringWhileAnApprovalIsPendingDoesNotDecideIt() {
        approval = true
        open(question = true)
        compose.onNodeWithText("View question").assertIsDisplayed()
        capture("view-question")
        compose.onNodeWithText("View question").performClick()
        compose.onNodeWithText("Review actions").assertDoesNotExist()
        compose.onNodeWithText("Local").performClick()
        capture("view-approval")
        compose.onNodeWithContentDescription("Send reply").performClick()
        compose.onNodeWithText("Review actions").assertIsDisplayed()
        compose.onNodeWithText("View question").assertDoesNotExist()
        compose.runOnIdle { check(approval && answered && decisions.isEmpty()) }
    }

    @Test fun reviewQuestionUsesTheWholeReplyWidthAtLargeText() {
        open(finished = true, question = true, width = 320, height = 810, scale = 1.5f)
        compose.onNodeWithText("Ready for review").assertDoesNotExist()
        compose.onNodeWithText("Which examples should the URL guide cover?").performScrollTo().assertIsDisplayed()
        capture("review-question-start")
        compose.onNodeWithText("Both").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Send reply").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Your reply").assertIsDisplayed()
        val field = compose.onNodeWithText("Your reply").getUnclippedBoundsInRoot()
        val skip = compose.onNodeWithText("Skip").getUnclippedBoundsInRoot()
        check(skip.top >= field.bottom)
        compose.onNodeWithText("A reply starts a follow-up.").performScrollTo().assertIsDisplayed()
        capture("review-question")
    }

    @Test
    fun copyEachCompleteSnippetOrTheWholeAnswer() {
        val first = "  const url = new URL(input)\r\n  return url.host"
        val second = "npm run check"
        summary = "Update `urls.ts`\n```ts\r\n$first\r\n```\nThen run\n~~~sh\n$second\n~~~\n```js\npartial"
        open(finished = true, width = 390, height = 860)

        val snippets = compose.onAllNodesWithContentDescription("Copy code")
        compose.waitUntil(5_000) { snippets.fetchSemanticsNodes().size == 2 }
        compose.onNodeWithText("```js\npartial", substring = true).assertExists()
        snippets[0].performScrollTo().performClick()
        snippets[1].performScrollTo().performClick()
        capture("copy-code")
        compose.onNodeWithContentDescription("Copy answer").performScrollTo().performClick()

        compose.runOnIdle {
            val values =
                clipboard.entries.map {
                    it.clipData
                        .getItemAt(0)
                        .text
                        .toString()
                }
            check(values == listOf(first, second, summary))
        }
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
        compose.onNodeWithText("Copy path").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Copy patch").performScrollTo().assertIsDisplayed()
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
        checkContextIcon("35%", "measured")
        capture("context-ring")
        compose.onNodeWithContentDescription("Context window").performClick()
        compose.onNodeWithText("Last request · 35% measured").assertIsDisplayed()
        capture("context", dialog = true)
        compose.onNodeWithText("Inspect run").performClick()
        compose.onNodeWithText("Entire run").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        group.performClick()
        compose.onNodeWithContentDescription("Open src/api/urls.ts").performClick()
        compose.waitUntil(5000) {
            model.state.value.opened
                ?.path == "src/api/urls.ts"
        }
        capture("file")
    }

    private fun checkContextIcon(
        visibleText: String,
        accuracy: String,
    ) {
        compose.onNodeWithText(visibleText).assertDoesNotExist()
        compose
            .onNodeWithContentDescription("Context window")
            .assertIsDisplayed()
            .assertTouchWidthIsEqualTo(48.dp)
            .assertTouchHeightIsEqualTo(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "35% used on last request, $accuracy"))
    }

    @Test fun scaledTextKeepsTheModelAndPrimaryActionsReachable() {
        rich = true
        policy = true
        open(width = 320, scale = 1.6f)
        compose.runOnIdle { model.tasks.draft("Review only") }
        val queue = compose.onNodeWithContentDescription("Queue follow-up")
        queue.assertIsDisplayed()
        val ring = compose.onNodeWithContentDescription("Context window")
        val stop = compose.onNodeWithContentDescription("Stop task")
        val stopBounds = stop.fetchSemanticsNode().boundsInRoot
        check(ring.fetchSemanticsNode().boundsInRoot.right <= stopBounds.left)
        check(stopBounds.right <= queue.fetchSemanticsNode().boundsInRoot.left)
        capture("narrow-large-text")
        ring.performClick()
        compose.onNodeWithText("Last request · 35% estimated").assertIsDisplayed()
        capture("narrow-large-details", dialog = true)
    }

    @Test fun steeringAndQueueStayDistinctAtLargeText() {
        steering = true
        open(width = 320, scale = 2f)
        compose.runOnIdle { model.tasks.draft("Check mobile") }

        val steer = compose.onNodeWithContentDescription("Steer current run")
        val queue = compose.onNodeWithContentDescription("Queue follow-up")
        val stop = compose.onNodeWithContentDescription("Stop task")
        val ring = compose.onNodeWithContentDescription("Context window")
        ring.assertIsDisplayed()
        stop.assertIsDisplayed()
        steer.assertIsDisplayed().assert(hasText("Steer"))
        queue.assertIsDisplayed().assert(hasText("Queue"))
        val stopTarget = stop.fetchSemanticsNode().touchBoundsInRoot
        val steerTarget = steer.fetchSemanticsNode().touchBoundsInRoot
        val queueTarget = queue.fetchSemanticsNode().touchBoundsInRoot
        check(ring.fetchSemanticsNode().boundsInRoot.bottom <= queueTarget.top)
        check(stopTarget.right <= steerTarget.left) { "Overlapping Stop and Steer targets: $stopTarget, $steerTarget" }
        check(steerTarget.right <= queueTarget.left) { "Overlapping Steer and Queue targets: $steerTarget, $queueTarget" }
        capture("steering-large")

        steer.performClick()
        compose.waitUntil(5000) {
            model.state.value.taskDraft
                .isEmpty()
        }
        check(!steeringId.isNullOrBlank() && !queued)
        compose.onNodeWithText("Guidance delivered").performScrollTo().assertIsDisplayed()
    }

    @Test fun wideWindowKeepsTheContextActionInTheConversation() {
        rich = true
        open(finished = true, width = 1050, height = 780, scale = 1.1f)
        compose.onNodeWithText("Changes").performClick()
        compose.onNodeWithContentDescription("Context window").assertIsDisplayed()
        capture("wide-split")
        compose.onNodeWithContentDescription("Context window").performClick()
        compose.onNodeWithText("Last request · 35% measured").assertIsDisplayed()
        capture("wide-details", dialog = true)
    }

    @Test fun runningToolAndEstimatedContextAreIdentified() {
        rich = true
        open()
        compose.onNodeWithText("Read a file, edited a file, running a command").performClick()
        compose.onNodeWithText("Running · ", substring = true).assertIsDisplayed()
        capture("tools-running")
        checkContextIcon("≈35%", "estimated")
        compose.onNodeWithContentDescription("Context window").performClick()
        compose.onNodeWithText("Last request · 35% estimated").assertIsDisplayed()
        capture("estimated", dialog = true)
        check(activityReads.isEmpty())
    }
}
