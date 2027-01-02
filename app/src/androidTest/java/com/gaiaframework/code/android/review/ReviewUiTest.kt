package com.gaiaframework.code.android.review

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCheck
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTransport
import com.gaiaframework.code.android.BuildConfig
import com.gaiaframework.code.android.core.data.network.CodeHttp
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.data.network.endpoint
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.core.model.EditorDraft
import com.gaiaframework.code.android.feature.review.CheckStatusCard
import com.gaiaframework.code.android.feature.review.diff.PatchView
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.tasks.composer.Start
import com.gaiaframework.code.android.feature.workbench.Workbench
import com.gaiaframework.code.android.fixtures.useFixture
import com.gaiaframework.code.patches
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ReviewUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun checkActionsFollowCurrentRevisionAndDraftRecovery() {
        val review = CodeReview("first", "", checks = listOf(CodeCheck("unit tests", "passed")))
        val task = CodeSession("demo", "Review", "Calendar", "topic", "Lab", "one", "review", 1, "now", review = review)
        val access = CodeCapabilities(enabled = true, version = 1, canReview = true, actions = setOf("rerun"))
        val draft = EditorDraft("calendar.kt", "first", 1, "Draft")
        val ui = WorkbenchState(selected = task, access = access, recovered = listOf(draft), reviewingDraft = true)
        val state = mutableStateOf(ui)
        val model = WorkbenchViewModel(HttpConnections)
        compose.setContent {
            AppTheme { CheckStatusCard(state.value, checkNotNull(state.value.selected), model.review) }
        }
        compose.onNodeWithText("Rerun checks").assertIsNotEnabled()
        compose.onNodeWithText("View check output").assertIsEnabled()
        compose.runOnIdle { state.value = ui.copy(reviewingDraft = false) }
        compose.onNodeWithText("Rerun checks").assertIsEnabled()

        compose.runOnIdle { state.value = ui.copy(checkout = Checkout.CHANGED, reviewingDraft = false) }
        compose.onNodeWithText("Rerun checks").assertIsEnabled()
        compose.runOnIdle { state.value = ui.copy(checkout = Checkout.CHANGED, access = access.copy(actions = emptySet())) }
        compose.onNodeWithText("Rerun checks").assertDoesNotExist()
        compose.onNodeWithText("This session cannot run checks.", substring = true).assertExists()

        compose.runOnIdle { state.value = ui.copy(selected = task.copy(state = "running")) }
        compose.onNodeWithText("Workspace checks").assertDoesNotExist()
        compose.onNodeWithText("Rerun checks").assertDoesNotExist()
        val updated = task.copy(review = CodeReview("next", ""))
        compose.runOnIdle { state.value = ui.copy(selected = updated, reviewingDraft = false) }
        compose.onNodeWithText("Saved revision next").assertIsDisplayed()
        compose.onNodeWithText("No check results for this revision").assertIsDisplayed()
        compose.onNodeWithText("Run checks").assertIsEnabled()
        compose.onNodeWithText("View check output").assertDoesNotExist()
    }

    private fun capture(stage: String) {
        if (InstrumentationRegistry.getArguments().getString("codeScreenshots") != "true") return
        val runner = InstrumentationRegistry.getInstrumentation()
        compose.mainClock.advanceTimeBy(400L)
        compose.waitForIdle()
        val bitmap =
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                compose.runOnUiThread {
                    val view =
                        android.view.inspector.WindowInspector
                            .getGlobalWindowViews()
                            .last { it.isShown && it.width > 0 && it.height > 0 }
                    val frame = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
                    view.draw(android.graphics.Canvas(frame))
                    frame
                }
            } else {
                compose
                    .onAllNodes(isRoot())
                    .onLast()
                    .captureToImage()
                    .asAndroidBitmap()
            }
        val file = java.io.File(runner.targetContext.cacheDir, "code-$stage.png")
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    /** Optional QA-only peer. The caller supplies a single transient grant in the app-private cache. */
    @Test fun authorizedRoutineReview() {
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("qaReviewPort")?.toIntOrNull()
        org.junit.Assume.assumeTrue(port != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        require(context.packageName.endsWith(".qa.pilot89") && BuildConfig.DEBUG)
        val input = java.io.File(context.cacheDir, "pilot-grant")
        val grant = input.useFixture { it.readText().trim() }
        val root = endpoint("http://127.0.0.1:$port")
        val transport = CodeHttp(root, grant)
        val reads = mutableListOf<String>()
        val readOnly =
            CodeTransport { path, body ->
                check(body == null)
                reads.add(path)
                transport.exchange(path, null)
            }
        val model = WorkbenchViewModel(HttpConnections)
        runBlocking { model.pairing.signIn(HttpWorkspace(readOnly), root.toString(), null) }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }
        compose.onNodeWithText("Routines").performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 20_000) { !model.state.value.busy }
        val routine = requireNotNull(model.state.value.catalog).first { it.kind == "maintenance" && it.history.isNotEmpty() }
        val recent = routine.history.first { it.state == "review" && it.savedChecks == "passed" }
        compose.onNodeWithText(routine.name).performScrollTo().performClick()
        compose.onAllNodesWithText("Completed · Checks passed")[0].performScrollTo().performClick()
        compose.waitUntil(timeoutMillis = 20_000) { !model.state.value.busy }
        val task = requireNotNull(model.state.value.selected)
        check(task.id == recent.id && task.state == "review")
        val review = requireNotNull(task.review)
        check(review.diff.isNotBlank() && review.files.isNotEmpty() && review.checks.any { it.status == "passed" })
        check("code/routines" in reads && "code/sessions/${recent.id}" in reads)
        compose.onNodeWithText("Changes").performClick()
        compose.onNodeWithContentDescription("Fold file").performScrollTo().assertExists()
        capture("live-review")
    }

    @Test fun routineHistoryOpensOnlyTheCurrentTask() {
        val caps = """{"version":1,"enabled":true,"canReview":true,"routines":true,
            "targets":[{"id":"pc","name":"Calendar","host":"Lab","branch":"main"}]}"""
        val list = """{"routines":[{"id":"test","name":"Daily calendar","targetId":"pc","kind":"checks","prompt":"","revision":"r1",
            "recentRuns":[{"id":"demo","state":"review","updatedAt":"2026-01-01T00:00:00Z","savedChecks":"failed"}]}]}"""
        val task = """{"id":"demo","title":"Check results","repository":"Calendar","branch":"topic","host":"Lab","model":"one",
            "state":"review","version":4,"updatedAt":"now","targetId":"pc"}"""
        var available = false
        val client =
            HttpWorkspace { path, body ->
                check(body == null)
                when (path) {
                    "code/capabilities" -> CodeReply(200, caps)
                    "code/sessions" -> CodeReply(200, if (available) """{"sessions":[$task]}""" else """{"sessions":[]}""")
                    "code/routines" -> CodeReply(200, list)
                    "code/sessions/demo" -> CodeReply(200, task)
                    else -> error(path)
                }
            }
        val model = WorkbenchViewModel(HttpConnections)
        runBlocking { model.pairing.signIn(client, "local", null) }
        compose.setContent {
            val ui = model.state.collectAsState().value
            AppTheme { Workbench(ui, model) {} }
        }
        capture("sessions")
        compose.onNodeWithText("Routines").performClick()
        compose.onNodeWithText("Daily calendar").performClick()
        compose.onNodeWithText("Completed · Checks failed").performScrollTo()
        capture("history")
        available = true
        compose.onNodeWithText("Completed · Checks failed").performClick()
        compose.waitForIdle()
        assertEquals(
            "demo",
            model.state.value.selected
                ?.id,
        )
        capture("session")
    }

    @Test
    fun approvedRoutineAndGithubChecks() {
        val caps = """{"version":1,"enabled":true,"canReview":true,"routines":true,"ci":true,
            "targets":[{"id":"pc","name":"Calendar","host":"Lab","branch":"main"}]}"""
        val routine =
            org.json.JSONObject(
                """{"id":"test","name":"Daily calendar","targetId":"pc","model":"one","kind":"review","prompt":"Audit only","revision":"r1"}""",
            )
        val task = """{"id":"demo","title":"Check results","repository":"Calendar","branch":"topic","host":"Lab","model":"one",
            "state":"review","version":4,"updatedAt":"now","targetId":"pc","github":true,"pushed":"abc","commitSha":"next"}"""
        val checks = """{"sha":"abc","state":"pending","checks":[{"name":"Build","status":"passed"}],"truncated":true}"""
        val writes = mutableListOf<String>()
        val client =
            HttpWorkspace { path, body ->
                if (body != null) writes += body
                when (path) {
                    "code/capabilities" -> CodeReply(200, caps)
                    "code/sessions" -> CodeReply(200, """{"sessions":[]}""")
                    "code/routines" -> if (body == null) CodeReply(200, """{"routines":[$routine]}""") else CodeReply(202, task)
                    "code/schedules" -> {
                        if (org.json.JSONObject(requireNotNull(body)).has("cancel")) {
                            routine.remove("schedule")
                        } else {
                            val batch = """{"id":"batch","nextAt":"2027-01-02T03:00:00Z","remaining":2,"intervalMinutes":60}"""
                            routine.put("schedule", org.json.JSONObject(batch))
                        }
                        CodeReply(200, """{"routines":[$routine]}""")
                    }
                    "code/sessions/demo/ci" -> CodeReply(200, checks)
                    "code/sessions/demo" -> CodeReply(200, task)
                    else -> error(path)
                }
            }
        val studio = WorkbenchViewModel(HttpConnections)
        runBlocking { studio.pairing.signIn(client, "local", null) }
        compose.setContent {
            val ui = studio.state.collectAsState().value
            AppTheme { Workbench(ui, studio) {} }
        }
        compose.onNodeWithText("Routines").performClick()
        compose.onNodeWithText("Daily calendar").performClick()
        compose.onNodeWithText("Audit only").assertExists()
        compose.onNodeWithText("review · one").assertExists()
        assertEquals(0, writes.size)
        compose.onNodeWithText("Schedule runs").assertDoesNotExist()
        val before = writes.size
        compose.onNodeWithText("Run once").performClick()
        compose.onNodeWithContentDescription("Organize session").performClick()
        compose.onNodeWithText("GitHub checks").performClick()
        capture("checks")
        compose.onNodeWithText("GitHub checks · Pending").assertExists()
        compose.onNodeWithText("These checks cover an earlier commit.").assertExists()
        compose.onNodeWithText("Passed").assertExists()
        compose.onNodeWithText("Only part of the check list is available.").assertExists()
        compose.onNodeWithText("Refresh checks").performClick()
        compose.onNodeWithText("Build").assertExists()
        assertEquals(before + 1, writes.size)
        assertEquals("r1", org.json.JSONObject(writes.last()).getString("revision"))
    }

    @Test
    fun unifiedFilesShareOneGutterAcrossAdditionsAndRemovals() {
        val patch =
            CodeReview(
                "sample",
                """diff --git a/new.md b/new.md
@@ -0,0 +1,2 @@
+First line
+Added
diff --git a/old.md b/old.md
@@ -1,2 +0,0 @@
-First line
-Deleted
diff --git a/both.md b/both.md
@@ -11,2 +11,2 @@
 Context
-Before
+After""",
            )
        val files = patch.patches()
        compose.setContent {
            AppTheme {
                Column {
                    files.forEach { PatchView(it) }
                }
            }
        }
        compose.onAllNodesWithText("\n\n1\n2").assertCountEquals(2)
        compose.onNodeWithText("\n\n11\n12\n12").assertExists()
        compose.onNodeWithText("\n\n11\n12\n").assertDoesNotExist()
        compose.onNodeWithText("\n\n11\n\n12").assertDoesNotExist()
        compose.onAllNodesWithText("\n\n\n").assertCountEquals(0)
    }

    @Test
    fun selectFollowUpAndRecoverFromDisconnectedLocalAgent() {
        val caps = """{"version":1,"enabled":true,"canReview":true,"models":["one","two"],"turnModels":true,"worktreeStatus":true,
            "targets":[{"id":"pc","name":"Example","host":"Local Agent · Laptop","branch":"main","local":true}]}"""
        var task = """{"id":"demo","title":"Task","repository":"Example","branch":"topic","host":"Lab","model":"one",
            "state":"review","version":4,"updatedAt":"now","targetId":"pc","review":{"revision":"r","diff":""}}"""
        var offline = true
        var submitted: String? = null
        val client =
            HttpWorkspace { path, body ->
                when (path) {
                    "code/capabilities" -> CodeReply(200, caps)
                    "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                    "code/sessions/demo" -> CodeReply(200, task)
                    "code/sessions/demo/freshness" ->
                        if (offline) {
                            CodeReply(
                                503,
                                "",
                            )
                        } else {
                            CodeReply(200, """{"current":true,"version":4}""")
                        }
                    "code/sessions/demo/turns" -> {
                        submitted = org.json.JSONObject(requireNotNull(body)).getString("model")
                        task = task.replace("one", "two")
                        CodeReply(200, task)
                    }
                    else -> error(path)
                }
            }
        val studio = WorkbenchViewModel(HttpConnections)
        runBlocking { studio.pairing.signIn(client, "local", "demo") }
        compose.setContent {
            val ui = studio.state.collectAsState().value
            AppTheme { Workbench(ui, studio) {} }
        }
        compose.onNodeWithText("Local Agent offline. Reconnect it to verify the saved review.").assertExists()
        offline = false
        compose.runOnIdle { studio.navigation.refresh() }
        compose.onNodeWithText("Local Agent offline", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Model · one").assertIsDisplayed().performClick()
        compose.onNodeWithText("two").performClick()
        compose.onNodeWithText("Follow-up instructions").performTextReplacement("Review")
        compose
            .onNodeWithContentDescription("Send follow-up")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        compose.waitUntil(5_000) {
            val state = studio.state.value
            !state.busy && state.selected?.model == "two" && state.taskDraft.isEmpty()
        }
        compose.onNodeWithText("Model · two").assertExists()
        assertEquals("two", submitted)
    }

    @Test fun interruptedChangesAreShownBeforeSeparateConfirmation() {
        val caps = """{"version":1,"enabled":true,"canReview":true,"interactive":true,"actions":["snapshot","recover"],
            "targets":[{"id":"pc","name":"Calendar","host":"Laptop","branch":"main","interactive":true}]}"""
        var task = """{"id":"demo","title":"Task","repository":"Example","branch":"topic","host":"Lab","model":"one",
            "state":"blocked","version":4,"updatedAt":"now","targetId":"pc","interruptedBase":"base"}"""
        val writes = mutableListOf<String>()
        val client =
            HttpWorkspace { path, body ->
                when (path) {
                    "code/capabilities" -> CodeReply(200, caps)
                    "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                    "code/sessions/demo" -> CodeReply(200, task)
                    "code/sessions/demo/actions" -> {
                        val action = org.json.JSONObject(requireNotNull(body)).getString("action")
                        writes += action
                        val next = org.json.JSONObject(task)
                        next.remove("interruptedBase")
                        next.put("version", 4 + writes.size)
                        val review =
                            org.json
                                .JSONObject()
                                .put("revision", "rev")
                                .put("diff", "@@ -0,0 +1 @@\n+Saved line")
                        next.put("review", review)
                        if (action == "recover") next.put("state", "review")
                        task = next.toString()
                        CodeReply(200, task)
                    }
                    else -> error(path)
                }
            }
        val studio = WorkbenchViewModel(HttpConnections)
        runBlocking { studio.pairing.signIn(client, "local", "demo") }
        compose.setContent {
            val ui = studio.state.collectAsState().value
            AppTheme { Workbench(ui, studio) {} }
        }
        compose.onNodeWithText("Recover checkout").assertDoesNotExist()
        compose.onNodeWithText("Inspect retained files").performClick()
        compose.onNodeWithText("Saved line", substring = true).assertExists()
        compose.onNodeWithText("Recover checkout").performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("snapshot"), writes)
        compose.onNodeWithText("Recover checkout").performClick()
        compose.onNodeWithText("Recover").performClick()
        compose.onNodeWithText("Recover checkout").assertDoesNotExist()
        assertEquals(listOf("snapshot", "recover"), writes)
    }

    @Test fun explicitRetryRetainsDraftAndUsesSameStartRequest() {
        val caps = """{"version":1,"enabled":true,"canCreate":true,"models":["sample"],"reasoningEfforts":{"sample":["high"]},
            "targets":[{"id":"one","name":"Calendar","host":"Managed","branch":"main"}]}"""
        val response = """{"id":"demo","title":"Task","repository":"Example","branch":"topic","host":"Lab",
            "model":"sample","state":"running","version":1,"updatedAt":"now","targetId":"one"}"""
        val posts = mutableListOf<String>()
        val client =
            HttpWorkspace { path, body ->
                when {
                    path == "code/capabilities" -> CodeReply(200, caps)
                    path == "code/sessions" && body == null -> CodeReply(200, """{"sessions":[]}""")
                    path == "code/sessions" -> {
                        posts += requireNotNull(body)
                        if (posts.size == 1) CodeReply(503, "") else CodeReply(200, response)
                    }
                    else -> error("Unexpected request")
                }
            }
        val studio = WorkbenchViewModel(HttpConnections)
        runBlocking { studio.pairing.signIn(client, "local", null) }
        studio.tasks.compose()
        compose.setContent {
            val ui = studio.state.collectAsState().value
            AppTheme { ui.newTask?.let { Start(requireNotNull(ui.access), studio.tasks, it, ui.busy, ui.error) } }
        }
        compose.onNodeWithContentDescription("Model, sample").performScrollTo().performClick()
        compose.onNodeWithText("High").performClick()
        compose.onNodeWithText("Instructions").performScrollTo().performTextInput("Review my changes")
        compose.onNodeWithText("Start").performClick()
        compose.onNodeWithText("Review my changes").assertExists()
        compose.onNodeWithText("Retry uses the same request ID.").assertExists()
        compose.runOnIdle { studio.navigation.refresh() }
        compose.runOnIdle { assertEquals(1, posts.size) }
        compose.onNodeWithText("Retry").performClick()
        compose.onNodeWithText("Instructions").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(2, posts.size)
            assertEquals(posts.first(), posts.last())
            assertEquals("high", org.json.JSONObject(posts.first()).getString("reasoningEffort"))
            assertEquals(
                "demo",
                studio.state.value.selected
                    ?.id,
            )
        }
    }

    @Test
    fun selectLocalAgentIndependentlyOfManagedTargetWithSameName() {
        val caps = """{"version":1,"enabled":true,"canCreate":true,"model":"first","models":["first","second"],
            "targets":[{"id":"managed","name":"Calendar","host":"Managed","branch":"main"},
            {"id":"laptop","name":"Calendar","host":"Local Agent · Laptop","branch":"develop","local":true}]}"""
        val client =
            HttpWorkspace { path, body ->
                check(body == null)
                when (path) {
                    "code/capabilities" -> CodeReply(200, caps)
                    "code/sessions" -> CodeReply(200, """{"sessions":[]}""")
                    else -> error("Unexpected request")
                }
            }
        val studio = WorkbenchViewModel(HttpConnections)
        runBlocking { studio.pairing.signIn(client, "local", null) }
        studio.tasks.compose()
        compose.setContent {
            val ui = studio.state.collectAsState().value
            AppTheme { Start(requireNotNull(ui.access), studio.tasks, requireNotNull(ui.newTask)) }
        }
        val local = hasText("Calendar") and hasText("develop") and hasText("Local Agent · Laptop")
        compose.onNodeWithContentDescription("Choose repository").performScrollTo().performClick()
        compose.onNode(local).performClick()
        compose.onNodeWithText("Local Agent · Laptop").assertExists()
        compose.onNodeWithText("Base develop").assertExists()
        compose.onNodeWithText("Model · first").performClick()
        compose.onNodeWithText("second").performClick()
        compose.onNodeWithText("Model · second").assertExists()
        capture("new")
        assertEquals(
            "laptop",
            studio.state.value.newTask
                ?.targetId,
        )
        assertEquals(
            "second",
            studio.state.value.newTask
                ?.model,
        )
    }
}
