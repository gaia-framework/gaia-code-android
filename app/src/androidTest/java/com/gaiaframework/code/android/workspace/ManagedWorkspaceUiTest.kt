package com.gaiaframework.code.android.workspace

import android.graphics.Bitmap
import android.os.Build
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Opt-in isolated fixtures. Synthetic Git writes require an explicit mode and an isolated build with a disposable target. */
class ManagedWorkspaceUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val model = WorkbenchViewModel(HttpConnections)
    private val ui get() = model.state.value
    private val runner get() = InstrumentationRegistry.getInstrumentation()
    private val isolatedHandset get() = BuildConfig.DEBUG && runner.targetContext.packageName.endsWith(".qa.pilot89")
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

    private data class ExtraProbe(
        val runtime: String,
        val path: String,
        val line: Int,
        val mode: String = "run",
        val source: String? = null,
    )

    private val extra =
        mapOf(
            "cc" to ExtraProbe("cpp", "Extra.cc", 4),
            "cxx" to ExtraProbe("cpp", "Extra.cxx", 4),
            "cjs" to ExtraProbe("node", "Extra.cjs", 2),
            "mjs" to ExtraProbe("node", "Extra.mjs", 2),
            "jsx" to ExtraProbe("browser", "Extra.jsx", 4),
            "js" to ExtraProbe("browser", "Extra.js", 3),
            "ts" to ExtraProbe("browser", "Extra.ts", 3),
            "dll" to ExtraProbe("dotnet", "compiled/Probe.dll", 2, source = "compiled/Program.cs"),
            "library" to ExtraProbe("dotnet", "server/Server.csproj", 4, source = "lib/Data.cs"),
            "server-debug" to ExtraProbe("dotnet", "server/Server.csproj", 5, source = "lib/Data.cs"),
            "server-release" to ExtraProbe("dotnet-release", "server/Server.csproj", 5, source = "lib/Data.cs"),
            "release" to ExtraProbe("dotnet-release", "Release.cs", 2),
            "release-project" to ExtraProbe("dotnet-release", "project/Probe.csproj", 2, source = "project/Program.cs"),
            "test-release" to ExtraProbe("dotnet-release", "Example.cs", 5, "test"),
            "c" to ExtraProbe("cpp", "demo.c", 4),
            "cts" to ExtraProbe("typescript", "demo.cts", 2),
            "mts" to ExtraProbe("typescript", "demo.mts", 2),
            "tsx" to ExtraProbe("typescript", "demo.tsx", 2),
            "test-node" to ExtraProbe("node", "example.test.js", 4, "test"),
            "test-python" to ExtraProbe("python", "example_test.py", 5, "test"),
            "test-typescript" to ExtraProbe("typescript", "example.test.ts", 4, "test"),
            "test-dotnet" to ExtraProbe("dotnet", "Example.cs", 5, "test"),
            "test-rust" to ExtraProbe("rust", "example.rs", 4, "test"),
            "test-go" to ExtraProbe("go", "sample_test.go", 5, "test"),
        )[args.getString("managedMode")?.removePrefix("probe-")]

    private val workbenchFixture get() = args.getString("managedMode") == "project-workbench"
    private val projectEntry get() =
        when (args.getString("managedMode")) {
            "project-workbench" -> "apps/code-frontend/index.html" to "apps/code-frontend/src/pages/Access.tsx"
            "project-browser" -> "index.html" to "src/App.tsx"
            "project-dotnet" -> "Demo/Demo.csproj" to "Demo/Program.cs"
            else -> null
        }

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
        if (args.getString("codeScreenshots") != "true" || (Build.HARDWARE != "ranchu" && !isolatedHandset)) return
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        runner.waitForIdleSync()
        // The platform window animation runs outside the Compose test clock.
        android.os.SystemClock.sleep(400)
        // On a handset capture only the active Compose root, never other apps or notifications.
        val bitmap =
            if (isolatedHandset) {
                val dialogs = compose.onAllNodes(isDialog())
                val surface = if (dialogs.fetchSemanticsNodes().isEmpty()) compose.onNode(isRoot()) else compose.onNode(isDialog())
                surface.captureToImage().asAndroidBitmap()
            } else {
                runner.uiAutomation.takeScreenshot()
            }
        val file = File(runner.targetContext.cacheDir, "managed-$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (!isolatedHandset) bitmap.recycle()
    }

    @Test fun managedGuest() {
        val port = args.getString("managedPort")?.toIntOrNull()
        assumeTrue(port != null)
        require(BuildConfig.DEBUG && (Build.HARDWARE == "ranchu" || isolatedHandset))
        if (isolatedHandset) compose.runOnUiThread { compose.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        val file = File(runner.targetContext.cacheDir, "managed-pair")
        val fixture =
            try {
                JSONObject(file.readText())
            } finally {
                file.delete()
            }
        val id = fixture.getString("id")
        val mode = args.getString("managedMode") ?: "workspace"
        val adapter =
            when {
                extra != null -> extra.runtime
                workbenchFixture -> "browser"
                projectEntry != null -> mode.removePrefix("project-")
                else -> mode.removePrefix("adapter-").takeIf { mode.startsWith("adapter-") && it in adapters }
            }
        val gitWrite = mode in setOf("merge-save", "rebase-apply", "rebase-matrix")
        if (gitWrite) require(args.getString("allowFixtureWrite") == "android85")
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
                                op.getString("extensionId") in
                                    setOf("browser-metrics-phone", "browser-metrics-tablet", "browser-metrics-desktop"),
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
                                (mode in setOf("rebase-apply", "rebase-matrix") && ui.selected?.targetId == "android85") ||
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
                if (mode == "merge-save") mergeSave() else inspectRebase(apply = true, matrix = mode == "rebase-matrix")
                return
            }
            if (adapter != null) {
                check(ui.selected?.targetId == if ((projectEntry == null && extra == null) || workbenchFixture) "metrics" else "android85")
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
            if (mode == "viewports") {
                compareViewports()
                return
            }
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

    private fun compareViewports() {
        tap("Terminal")
        tap("Workspace extensions")
        var selection = "Choose an extension"
        val sizes = listOf("phone", "tablet", "desktop")
        for (size in sizes) {
            tap(selection)
            selection = "Check index.html · $size"
            tap(selection)
            tap("Run extension")
            val result = checkNotNull(ui.guest?.result)
            check(result.exitCode == 0 && result.evidence?.viewport == size)
            check(!result.evidence?.jpeg.isNullOrBlank())
        }
        val reports = checkNotNull(ui.guest).checks
        check(reports.map { it.evidence.viewport } == sizes)
        val phone = reports.first().evidence
        compose.onNodeWithText("Phone · ${phone.width}px").performScrollTo().performClick()
        compose.onNodeWithText(phone.title + " · phone").assertExists()
        compose.onNodeWithText("Check index.html · phone").assertExists()
        compose.waitUntil(10000) {
            runCatching { compose.onNodeWithContentDescription("Isolated guest capture").assertExists() }.isSuccess
        }
        capture("comparison")
        tap("Done")
    }

    // The editor composes only visible rows. A larger fixture can put note.md
    // below the fold, especially on a phone with the keyboard visible.
    private fun openNote() {
        tap("Files")
        val search = compose.onNodeWithText("Find a file")
        search.performTextReplacement("note.md")
        search.performImeAction()
        compose.waitUntil(timeoutMillis = 15_000) { ui.files == listOf("note.md") && !ui.fileBrowser.loading }
        compose.onNode(hasText("note.md") and hasClickAction() and !hasSetTextAction()).performClick()
        ready()
    }

    private fun mergeSave() {
        val old = requireNotNull(ui.selected)
        openNote()
        tap("Compare with target")
        val merge = requireNotNull(ui.merge)
        check(merge.conflicts == 1 && merge.ours.trim() == "Android revision." && merge.theirs.trim() == "Android upstream.")
        capture("merge-conflict")
        tap("Incoming")
        tap("Use in editor")
        compose.onNode(hasSetTextAction()).performTextReplacement("Android merged.\n")
        tap("Save")
        check(!ui.dirty && requireNotNull(ui.selected).version > old.version)
        openNote()
        check(ui.buffer == "Android merged.\n")
        capture("merge-saved")
    }

    private fun inspectRebase(
        apply: Boolean = false,
        matrix: Boolean = false,
    ) {
        val resolved = mutableListOf<String>()
        tap("Changes")
        compose.onNodeWithText("Preview rebase").performScrollTo().performClick()
        ready()
        capture("rebase")
        repeat(8) {
            val plan = requireNotNull(ui.rebase).plan
            if (plan.preview.upToDate) {
                check(!apply)
                compose.onNodeWithText("Branch is up to date").assertExists()
                tap("Close")
                return
            }
            if (plan.preview.ready) {
                tap("Review and apply")
                compose.onNodeWithText("Apply rebase").assertExists()
                capture("rebase-ready")
                if (apply) {
                    val old = requireNotNull(ui.selected)
                    check(!plan.preview.upToDate && old.pushed == null)
                    if (matrix) {
                        check(plan.preview.commits == 2 && plan.choices.size == 2 && resolved == listOf("binary", "rename"))
                        val review = requireNotNull(old.review)
                        check(review.files.map { it.path }.toSet() == setOf("binary116.txt", "task116.txt"))
                        check(review.diff.contains("+Android revision."))
                        tap("Apply rebase")
                        val changed = requireNotNull(ui.selected)
                        check(ui.rebase == null && changed.version > old.version)
                        check(changed.review?.base == plan.preview.target && changed.pushed == null)
                        capture("rebase-matrix-applied")
                        return
                    }
                    check(plan.preview.commits == 1)
                    check(
                        old.review
                            ?.files
                            ?.singleOrNull()
                            ?.path == "note.md" &&
                            old.review?.diff?.contains("+Android merged.") == true,
                    )
                    tap("Apply rebase")
                    check(ui.rebase == null && requireNotNull(ui.selected).version > old.version)
                    openNote()
                    check(ui.buffer == "Android merged.\n")
                    capture("rebase-applied")
                } else {
                    tap("Back")
                    tap("Cancel")
                }
                return
            }
            if (matrix) {
                val conflict = plan.preview.conflicts.single()
                val expected =
                    when (conflict.kind) {
                        "binary" -> setOf("binary116.txt")
                        "rename" -> setOf("old116.txt", "target116.txt", "task116.txt")
                        else -> error("Unexpected conflict in fixture")
                    }
                check(conflict.paths.toSet() == expected)
                resolved += conflict.kind
                capture("rebase-" + conflict.kind)
            }
            plan.preview.conflicts.indices.forEach { index ->
                compose.onAllNodesWithText("Keep task")[index].performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            }
            tap("Preview choices")
        }
        error("Rebase did not converge within the fixture limit")
    }

    private fun chooseFile(path: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasText(path) and hasClickAction() and !hasSetTextAction()).fetchSemanticsNodes().size == 1
        }
        compose.onNode(hasText(path) and hasClickAction() and !hasSetTextAction()).performClick()
        ready()
    }

    private fun validateAdapter(
        op: JSONObject,
        runtime: String,
    ) {
        check(!op.has("line"))
        when (op.getString("action")) {
            "start" -> {
                check(op.getString("runtime") == runtime && op.getString("mode") == (extra?.mode ?: "run"))
                check(op.getString("path") == (projectEntry?.first ?: extra?.path ?: adapters.getValue(runtime).first))
                check(op.optString("breakpointPath") == (projectEntry?.second ?: extra?.source).orEmpty())
                check(op.getJSONArray("lines").getInt(0) == breakpointLine(runtime))
            }
            "watch" -> check(op.getString("expression") == "n")
            "frame" ->
                check(
                    serverProbe &&
                        ui.shell
                            ?.debug
                            ?.frames
                            ?.any { it.id == op.getInt("frameId") } == true,
                )
            "capture" -> check(runtime == "browser")
            "click" -> check(runtime == "browser" && op.getInt("x") == 19 && op.getInt("y") == 17)
            "continue", "stop" -> Unit
            else -> error("Unexpected adapter operation")
        }
    }

    private fun breakpointLine(runtime: String) = if (workbenchFixture) 36 else extra?.line ?: adapters.getValue(runtime).second

    private val serverProbe get() = extra?.path == "server/Server.csproj" && extra.line == 5

    private fun verifyAdapter(runtime: String) {
        val path = extra?.path ?: adapters.getValue(runtime).first
        val line = breakpointLine(runtime)
        tap("Open terminal")
        val runtimes = requireNotNull(ui.shell).runtimes
        val item = runtimes.single { it.id == runtime }
        tap("Debugger")
        if (runtimes.size > 3) tap("Runtime · " + runtimes.first().label)
        tap(item.label)
        if (extra?.mode == "test") debugAction("Test")
        if (projectEntry != null && !workbenchFixture) {
            val (entry, source) = requireNotNull(projectEntry)
            debugAction(if (runtime == "browser") "Find web apps" else "Find projects")
            chooseFile(entry)
            debugAction("Find breakpoint file")
            chooseFile(source)
        } else {
            compose.onNodeWithText("Script path").performScrollTo().performTextReplacement(projectEntry?.first ?: path)
            (projectEntry?.second ?: extra?.source)?.let { source ->
                compose.onNodeWithText("Breakpoint file (optional)").performScrollTo().performTextReplacement(source)
            }
        }
        compose.onNodeWithText("Breakpoint line").performScrollTo().performTextReplacement(line.toString())
        debugAction("Set breakpoint")
        debugAction("Start debugger")
        awaitPause()
        var skips = 0
        while (ui.shell?.debug?.sourceLine != line && skips++ < 4) {
            val previous = requireNotNull(ui.shell?.debug)
            // Some versions of lldb-dap pause in the dynamic loader with no workspace source.
            val frame = previous.selectedFrame
            val nativeLoader =
                runtime in setOf("cpp", "rust") &&
                    skips == 1 &&
                    frame != null &&
                    frame.path.isEmpty() &&
                    frame.line == 0 &&
                    frame.name.startsWith("___lldb_unnamed_symbol")
            check(previous.reason == "entry" || previous.reason == "step" || nativeLoader) {
                "Unexpected pause before line $line: ${previous.reason}, ${previous.selectedFrame}, verified ${previous.breakpoints}"
            }
            debugAction("Continue")
            awaitPause()
        }
        val debug = requireNotNull(ui.shell?.debug)
        check(
            debug.sourceLine == line &&
                debug.sourcePath == (projectEntry?.second ?: extra?.source ?: path) &&
                debug.runtime == runtime &&
                debug.frames.isNotEmpty(),
        )
        capture(args.getString("managedMode").orEmpty().removePrefix("adapter-") + "-paused")
        if (serverProbe) {
            verifyServer(runtime == "dotnet-release")
            return
        }
        if (workbenchFixture) {
            check(debug.variables.any { it.name == "Studio" })
            tap("Variables")
            capture("workbench-variables")
            debugAction("Stop debugger")
            tap("Back to terminal")
            tap("Close terminal")
            check(ui.shell == null)
            return
        }
        if (runtime == "dotnet-release") {
            // Optimization can fold n away and merge both statements into one sequence point.
            check(debug.breakpoints.contains(line) || debug.points.orEmpty().any { it.path == debug.sourcePath && it.line == line })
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

    private fun verifyServer(release: Boolean) {
        val stop = requireNotNull(ui.shell?.debug)
        val label = if (release) "server-release" else "server-debug"
        tap("Variables")
        if (release) {
            check(stop.variables.isEmpty() && "Locals unavailable for this Release frame" in stop.output)
            compose.onNodeWithText("No locals are available for this frame.", substring = true).assertExists()
        } else {
            check(stop.variables.any { it.name == "n" && it.value == "3" })
            check("Locals unavailable" !in stop.output)
        }
        compose.onNodeWithText("Variable path").performScrollTo().performTextReplacement("n")
        debugAction("Watch")
        val expected = if (release) "Locals unavailable" else "3"
        check(
            ui.shell
                ?.debug
                ?.watches
                ?.singleOrNull { it.name == "n" }
                ?.value == expected,
        )
        if (release) compose.onNodeWithText(expected).assertExists()
        capture("$label-variables")
        tap("Stack")
        val top = requireNotNull(stop.selectedFrame)
        check(top.path == "lib/Data.cs" && top.line == 5)
        compose.onNodeWithText("lib/Data.cs · Line 5").assertExists()
        capture("$label-stack")
        val caller = stop.frames.firstOrNull { it.path == "server/Program.cs" }
        if (caller != null) {
            debugAction(caller.name)
            check(
                ui.shell
                    ?.debug
                    ?.selectedFrame
                    ?.id == caller.id,
            )
            debugAction(top.name)
            check(
                ui.shell
                    ?.debug
                    ?.selectedFrame
                    ?.id == top.id,
            )
        }
        val inspected = requireNotNull(ui.shell?.debug)
        check(inspected.watches.singleOrNull { it.name == "n" }?.value == expected)
        val warnings = inspected.output.lines().count { "GAIA Code: Locals unavailable" in it }
        check(warnings == if (release) 1 else 0)
        debugAction("Continue")
        tap("Output")
        for (attempt in 1..45) {
            val snapshot = requireNotNull(ui.shell?.debug)
            check(snapshot.active && !snapshot.paused)
            if ("Now listening on:" in snapshot.output) {
                val lines = snapshot.output.substringBefore("Now listening on:").lines()
                check(lines.any { it.trim() == "3" })
                capture("$label-running")
                debugAction("Stop debugger")
                tap("Back to terminal")
                tap("Close terminal")
                check(ui.shell == null)
                return
            }
            runBlocking {
                delay(350)
                model.navigation.poll()
            }
            ready()
        }
        error("The test server did not start listening after Continue")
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
