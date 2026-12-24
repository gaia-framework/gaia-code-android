package com.gaiaframework.code.android

import android.graphics.Bitmap
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeTransport
import com.gaiaframework.code.android.core.data.CodeHttp
import com.gaiaframework.code.android.core.data.HttpConnections
import com.gaiaframework.code.android.core.data.HttpWorkspace
import com.gaiaframework.code.android.core.data.endpoint
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Opt-in isolated fixtures. Synthetic Git writes require an explicit mode and a specific disposable emulator target. */
class ManagedWorkspaceUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val model = WorkbenchViewModel(HttpConnections)
    private val ui get() = model.state.value
    private val runner get() = InstrumentationRegistry.getInstrumentation()
    private val args get() = InstrumentationRegistry.getArguments()

    private val adapters =
        mapOf(
            "node" to ("demo.js" to 2),
            "python" to ("demo.py" to 2),
            "typescript" to ("demo.ts" to 2),
            "browser" to ("App.tsx" to 4),
            "dotnet" to ("Program.cs" to 2),
            "dotnet-release" to ("Program.cs" to 1),
            "cpp" to ("demo.cpp" to 4),
            "go" to ("demo.go" to 4),
            "rust" to ("demo.rs" to 3),
            "java" to ("Demo.java" to 4),
        )

    private fun ready() {
        compose.waitUntil(timeoutMillis = 60000) { !ui.busy && !ui.fileBrowser.loading }
        compose.waitForIdle()
        check(ui.error == null) { ui.error.orEmpty() }
    }

    private fun tap(label: String) {
        compose.onNodeWithText(label).performClick()
        ready()
    }

    private fun capture(name: String) {
        if (args.getString("codeScreenshots") != "true" || Build.HARDWARE != "ranchu") return
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        runner.waitForIdleSync()
        // The platform window animation runs outside the Compose test clock.
        android.os.SystemClock.sleep(400)
        val bitmap = runner.uiAutomation.takeScreenshot()
        val file = File(runner.targetContext.cacheDir, "managed-$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun managedGuest() {
        val port = args.getString("managedPort")?.toIntOrNull()
        assumeTrue(port != null)
        require(BuildConfig.DEBUG && (Build.HARDWARE == "ranchu" || runner.targetContext.packageName.endsWith(".qa.pilot89")))
        val file = File(runner.targetContext.cacheDir, "managed-pair")
        val fixture =
            try {
                JSONObject(file.readText())
            } finally {
                file.delete()
            }
        val id = fixture.getString("id")
        val mode = args.getString("managedMode") ?: "workspace"
        val adapter = mode.removePrefix("adapter-").takeIf { mode.startsWith("adapter-") && it in adapters }
        val gitWrite = mode in setOf("merge-save", "rebase-apply")
        if (gitWrite) require(Build.HARDWARE == "ranchu" && args.getString("allowFixtureWrite") == "android85")
        val root = endpoint("http://127.0.0.1:$port")
        val grant = runBlocking { HttpWorkspace(CodeHttp(root)).pair(fixture.getString("code")) }
        val http = CodeHttp(root, grant.token)
        val guarded =
            CodeTransport { path, body ->
                if (body != null) {
                    val op = JSONObject(body)
                    when (path) {
                        "code/sessions/$id/terminal" ->
                            check(
                                op.getString("extensionId") in setOf("browser-metrics-phone", "browser-metrics-tablet"),
                            )
                        "code/sessions/$id/shell" -> {
                            check(op.getString("op") in setOf("open", "read", "debug", "close"))
                            if (op.getString("op") == "debug") {
                                if (adapter == null) validateDebug(op, mode == "node") else validateAdapter(op, adapter)
                            }
                        }
                        "code/sessions/$id/file" -> {
                            check(mode == "merge-save" && ui.selected?.targetId == "android85")
                            check(op.getString("path") == "note.md" && op.getString("content") == "Android merged.\n")
                            check(op.getString("mergeRevision") == ui.merge?.mergeRevision)
                        }
                        "code/sessions/$id/rebase" -> {
                            check(
                                (mode == "rebase-apply" && ui.selected?.targetId == "android85") ||
                                    (mode == "rebase" && !op.getBoolean("apply")),
                            )
                        }
                        else -> error("Unexpected write")
                    }
                }
                http.exchange(path, body)
            }
        val service = HttpWorkspace(guarded)
        try {
            runBlocking { model.pairing.signIn(service, root.toString(), id) }
            check(ui.selected?.id == id)
            compose.setContent {
                val state = model.state.collectAsState().value
                AppTheme { Workbench(state, model) {} }
            }
            if (gitWrite) {
                check(ui.selected?.targetId == "android85")
                if (mode == "merge-save") mergeSave() else inspectRebase(apply = true)
                return
            }
            if (adapter != null) {
                check(ui.selected?.targetId == "metrics")
                tap("Terminal")
                verifyAdapter(adapter)
                return
            }
            if (mode == "rebase") {
                inspectRebase()
                return
            }
            if (mode == "node") {
                tap("Terminal")
                debugger(node = true)
                return
            }
            check(ui.selected?.targetId == "metrics")
            if (mode == "debug") {
                tap("Terminal")
                debugger()
                return
            }
            capture("task")
            tap("Changes")
            tap("Compare revisions")
            capture("picker")
            tap("Compare")
            check(ui.range != null && ui.currentReview?.base == ui.range?.from)
            capture("range")
            tap("Files")
            tap("hello.js")
            tap("Compare with target")
            check(ui.merge != null)
            capture("merge")
            tap("Incoming")
            tap("Use in editor")
            check(ui.buffer == ui.merge?.theirs)
            capture("editor")
            compose.runOnUiThread { model.editor.discard() }
            ready()
            tap("Terminal")
            tap("Workspace extensions")
            tap("Choose an extension")
            val size = if (args.getString("tablet") == "true") "tablet" else "phone"
            tap("Check index.html · $size")
            tap("Run extension")
            check(
                ui.guest
                    ?.result
                    ?.evidence
                    ?.viewport == size,
            )
            compose.waitUntil(10000) {
                runCatching { compose.onNodeWithContentDescription("Isolated guest capture").assertExists() }.isSuccess
            }
            capture("evidence")
            compose.onNodeWithContentDescription("Isolated guest capture").performClick()
            compose.onNodeWithContentDescription("Expanded isolated guest capture").assertExists()
            tap("Close capture")
            tap("Done")
            if (args.getString("managedDebug") == "true") debugger()
        } finally {
            val task = ui.selected
            val shell = ui.shell
            runBlocking {
                try {
                    if (task != null && shell != null) service.close(task, shell)
                } finally {
                    HttpWorkspace(http).revoke()
                }
            }
        }
    }

    private fun mergeSave() {
        val old = requireNotNull(ui.selected)
        tap("Files")
        tap("note.md")
        tap("Compare with target")
        val merge = requireNotNull(ui.merge)
        check(merge.conflicts == 1 && merge.ours.trim() == "Android revision." && merge.theirs.trim() == "Android upstream.")
        capture("merge-conflict")
        tap("Incoming")
        tap("Use in editor")
        compose.onNode(hasSetTextAction()).performTextReplacement("Android merged.\n")
        tap("Save")
        check(!ui.dirty && requireNotNull(ui.selected).version > old.version)
        tap("Files")
        tap("note.md")
        check(ui.buffer == "Android merged.\n")
        capture("merge-saved")
    }

    private fun inspectRebase(apply: Boolean = false) {
        tap("Changes")
        compose.onNodeWithText("Preview rebase").performScrollTo().performClick()
        ready()
        capture("rebase")
        repeat(8) {
            val plan = requireNotNull(ui.rebase).plan
            if (plan.preview.ready) {
                tap("Review and apply")
                compose.onNodeWithText("Apply rebase").assertExists()
                capture("rebase-ready")
                if (apply) {
                    val old = requireNotNull(ui.selected)
                    check(plan.preview.commits == 1 && !plan.preview.upToDate && old.pushed == null)
                    tap("Apply rebase")
                    check(ui.rebase == null && requireNotNull(ui.selected).version > old.version)
                    tap("Files")
                    tap("note.md")
                    check(ui.buffer == "Android merged.\n")
                    capture("rebase-applied")
                } else {
                    tap("Back")
                    tap("Cancel")
                }
                return
            }
            plan.preview.conflicts.indices.forEach { index ->
                compose.onAllNodesWithText("Keep task")[index].performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            }
            tap("Preview choices")
        }
        error("Rebase did not converge within the fixture limit")
    }

    private fun validateAdapter(
        op: JSONObject,
        runtime: String,
    ) {
        check(!op.has("line"))
        when (op.getString("action")) {
            "start" -> {
                check(op.getString("runtime") == runtime && op.getString("mode") == "run")
                check(op.getString("path") == adapters.getValue(runtime).first)
                check(op.getJSONArray("lines").getInt(0) == adapters.getValue(runtime).second)
            }
            "watch" -> check(op.getString("expression") == "n")
            "capture" -> check(runtime == "browser")
            "click" -> check(runtime == "browser" && op.getInt("x") == 19 && op.getInt("y") == 17)
            "continue", "stop" -> Unit
            else -> error("Unexpected adapter operation")
        }
    }

    private fun verifyAdapter(runtime: String) {
        val (path, line) = adapters.getValue(runtime)
        tap("Open terminal")
        val runtimes = requireNotNull(ui.shell).runtimes
        val item = runtimes.single { it.id == runtime }
        tap("Debugger")
        if (runtimes.size > 3) tap("Runtime · " + runtimes.first().label)
        tap(item.label)
        compose.onNodeWithText("Script path").performScrollTo().performTextReplacement(path)
        compose.onNodeWithText("Breakpoint line").performScrollTo().performTextReplacement(line.toString())
        debugAction("Set breakpoint")
        debugAction("Start debugger")
        awaitPause()
        var skips = 0
        while (ui.shell?.debug?.line != line && skips++ < 4) {
            val previous = requireNotNull(ui.shell?.debug)
            check(previous.reason == "entry" || previous.reason == "step") {
                "Unexpected pause before line $line: ${previous.line}, verified ${previous.breakpoints}"
            }
            debugAction("Continue")
            awaitPause()
        }
        val debug = requireNotNull(ui.shell?.debug)
        check(debug.line == line && debug.runtime == runtime && debug.frames.isNotEmpty())
        capture(runtime + "-paused")
        if (runtime == "dotnet-release") {
            // Optimization can fold n away and merge both statements into one sequence point.
            check(debug.breakpoints.contains(line))
            debugAction("Stop debugger")
            tap("Back to terminal")
            tap("Close terminal")
            check(ui.shell == null)
            return
        }
        check(debug.variables.any { it.name == "n" && it.value == "3" })
        tap("Variables")
        compose.onNodeWithText("Variable path").performScrollTo().performTextReplacement("n")
        debugAction("Watch")
        check(
            ui.shell
                ?.debug
                ?.watches
                ?.any { it.name == "n" && it.value == "3" } == true,
        )
        if (runtime == "browser") {
            debugAction("Continue")
            tap("Browser")
            debugAction("Capture page")
            val before = requireNotNull(ui.shell?.debug?.screenshot)
            compose.waitUntil(10000) {
                runCatching { compose.onNodeWithContentDescription("Isolated browser viewport").assertExists() }.isSuccess
            }
            capture("chromium-before")
            compose.onNodeWithText("X").performScrollTo().performTextReplacement("19")
            compose.onNodeWithText("Y").performScrollTo().performTextReplacement("17")
            debugAction("Click")
            val after = requireNotNull(ui.shell?.debug?.screenshot)
            check(after != before)
            capture("chromium-after")
        }
        debugAction("Stop debugger")
        tap("Back to terminal")
        tap("Close terminal")
        check(ui.shell == null)
    }

    private fun validateDebug(
        op: JSONObject,
        node: Boolean,
    ) {
        check(!op.has("line"))
        check(op.getString("action") in setOf("start", "continue", "next", "stop"))
        if (op.getString("action") == "start") {
            check(op.getString("runtime") == if (node) "node" else "python")
            check(op.getString("path") == if (node) "hello.js" else "debug.py")
        }
    }

    private fun debugger(node: Boolean = false) {
        tap("Open terminal")
        check(ui.shell?.dap == true)
        tap("Debugger")
        val runtimes = requireNotNull(ui.shell).runtimes
        if (runtimes.size > 3) tap("Runtime · " + runtimes.first().label)
        tap(if (node) "Node.js" else "Python")
        compose.onNodeWithText("Script path").performTextReplacement(if (node) "hello.js" else "debug.py")
        compose.onNodeWithText("Breakpoint line").performScrollTo().performTextReplacement("2")
        compose.onNodeWithText("Set breakpoint").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Start debugger").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        ready()
        awaitPause()
        if (node) {
            check(ui.shell?.debug?.line == 1)
            debugAction("Step over")
            awaitPause()
        } else if (ui.shell?.debug?.line == 1) {
            debugAction("Continue")
            awaitPause()
        }
        check(ui.shell?.debug?.line == 2)
        check(
            ui.shell
                ?.debug
                ?.breakpoints
                ?.contains(2) == true,
        )
        compose.onNodeWithText("Paused at line 2").assertExists()
        capture("debugger")
        tap("Variables")
        if (node) {
            check(
                ui.shell
                    ?.debug
                    ?.variables
                    ?.any { it.name == "count" && it.value == "30" } == true,
            )
            compose.onNodeWithText("count").assertExists()
            compose.onNodeWithText("30").assertExists()
        }
        check(
            !ui.shell
                ?.debug
                ?.variables
                .isNullOrEmpty(),
        )
        capture("variables")
        tap("Stack")
        check(
            !ui.shell
                ?.debug
                ?.frames
                .isNullOrEmpty(),
        )
        if (!node) {
            debugAction("Step over")
            awaitPause()
            check(ui.shell?.debug?.line == 3)
        }
        debugAction("Stop debugger")
        tap("Back to terminal")
        tap("Close terminal")
        check(ui.shell == null)
    }

    private fun debugAction(label: String) {
        compose.onNodeWithText(label).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        ready()
    }

    private fun awaitPause() {
        repeat(110) {
            val snapshot = ui.shell?.debug
            if (snapshot?.paused == true && ui.shell?.awaitingInspection == false) return
            check(
                snapshot?.active == true,
            ) { "Debugger ended before requested pause. State ${snapshot?.state}, points ${snapshot?.breakpoints}" }
            runBlocking {
                delay(350)
                model.navigation.poll()
            }
            ready()
        }
        error("No pause reported for state " + ui.shell?.debug?.state + ", line " + ui.shell?.debug?.line)
    }
}
