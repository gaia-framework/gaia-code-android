package com.gaiaframework.code.android

import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import org.junit.Assert
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import java.io.File

class LabTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private lateinit var model: WorkbenchViewModel

    private fun ready(check: (WorkbenchState) -> Boolean = { true }) {
        compose.waitUntil(timeoutMillis = 60000) {
            val s = model.state.value
            require(s.error == null) { s.error.orEmpty() }
            !s.busy && !s.fileBrowser.loading && check(s)
        }
        compose.waitForIdle()
    }

    private fun step(action: WorkbenchViewModel.() -> Unit) {
        compose.runOnIdle { model.action() }
        ready()
    }

    private fun tab(label: String) {
        compose.onNodeWithText(label).performClick()
        ready()
    }

    private fun cycle() {
        val scenario = compose.activityRule.scenario
        scenario.moveToState(Lifecycle.State.CREATED)
        scenario.moveToState(Lifecycle.State.RESUMED)
        scenario.recreate()
        scenario.onActivity { Assert.assertSame(model, ViewModelProvider(it)[WorkbenchViewModel::class.java]) }
        ready()
    }

    private fun capture(tag: String) {
        val runner = InstrumentationRegistry.getInstrumentation()
        runner.uiAutomation.waitForIdle(250, 3000)
        val bitmap = checkNotNull(runner.uiAutomation.takeScreenshot())
        File(runner.targetContext.getExternalFilesDir(null), "code-$tag.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }

    private fun connect(requiredId: String? = null) {
        val args = InstrumentationRegistry.getArguments()
        Assume.assumeTrue(args.containsKey("port"))
        compose.activityRule.scenario.onActivity { model = ViewModelProvider(it)[WorkbenchViewModel::class.java] }
        compose.onNodeWithText("Server URL").performTextReplacement("http://127.0.0.1:" + args.getString("port") + "/api/v1/")
        val code =
            if (requiredId == null) {
                requireNotNull(args.getString("nonce"))
            } else {
                val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "pair.tmp")
                try {
                    file.readText().trim()
                } finally {
                    file.delete()
                }
            }
        compose.onNodeWithText("Pairing code").performTextInput(code)
        compose
            .onNodeWithText("Connect")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        ready { ui -> if (requiredId == null) ui.sessions.size == 1 else ui.sessions.any { it.id == requiredId } }
    }

    /** Only act on an explicit, disposable task on the developer's local test server. */
    @Test fun stopRunningTask() {
        val args = InstrumentationRegistry.getArguments()
        val runner = InstrumentationRegistry.getInstrumentation()
        Assume.assumeTrue(BuildConfig.DEBUG && runner.targetContext.packageName == "com.gaiaframework.code.android.qa.pass24")
        Assume.assumeTrue(args.containsKey("stopTaskId") && args.containsKey("stopAttempt"))
        val id = requireNotNull(args.getString("stopTaskId")).also { require(it.isNotBlank()) }
        val attempt = requireNotNull(args.getString("stopAttempt")).also { require(it.isNotBlank()) }
        connect(id)
        step { navigation.selectId(id) }
        ready { it.selected?.id == id }
        val selected = requireNotNull(model.state.value.selected)
        check(selected.stoppable && selected.attempt == attempt)

        fun shot(name: String) {
            val image = compose.onRoot().captureToImage().asAndroidBitmap()
            File(runner.targetContext.cacheDir, "lab-$name.png").outputStream().use {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        }

        val stop = compose.onNodeWithContentDescription("Stop task")
        stop.assertIsEnabled()
        shot("running")
        val beforeStop = model.state.value.selected
        check(beforeStop?.attempt == attempt)
        stop.performClick()
        ready { it.selected?.active == false }
        val result = requireNotNull(model.state.value.selected)
        Assert.assertEquals(id, result.id)
        Assert.assertEquals("stopped", result.state)
        Assert.assertNull(result.queuedPrompt)
        Assert.assertNull(result.approval)
        Assert.assertNull(result.question)
        stop.assertDoesNotExist()
        shot("stopped")
    }

    private fun resize(tablet: Boolean) {
        val runner = InstrumentationRegistry.getInstrumentation()
        val size = if (tablet) "1920x1200" else "reset"
        val density = if (tablet) "260" else "reset"
        listOf("wm size $size", "wm density $density").forEach { command ->
            ParcelFileDescriptor.AutoCloseInputStream(runner.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
        }
        compose.waitUntil(timeoutMillis = 15000) {
            (runner.targetContext.resources.configuration.screenWidthDp >= 800) == tablet
        }
        runner.uiAutomation.waitForIdle(300, 5000)
        cycle()
    }

    private fun verifyResizing(
        item: String,
        original: String,
    ) {
        val draft = original + "\nLocal draft only"
        try {
            step { editor.edit(draft) }
            resize(true)
            Assert.assertEquals(
                item,
                model.state.value.selected
                    ?.id,
            )
            Assert.assertEquals(draft, model.state.value.buffer)
            compose.onNodeWithText("Find a file").assertExists()
            capture("resize")
            resize(false)
            Assert.assertEquals(
                item,
                model.state.value.selected
                    ?.id,
            )
            Assert.assertEquals(draft, model.state.value.buffer)
            step { editor.edit(original) }
            step { navigation.selectId(null) }
            compose.onNodeWithText("New task").performClick()
            val last = requireNotNull(model.state.value.access).targets.last()
            val details = hasText(last.name) and hasText(last.branch + " · " + last.host)
            compose.onNode(details).performScrollTo().performClick()
            compose.onNodeWithText("Instructions").performTextInput("Local draft only")
            cycle()
            Assert.assertEquals(
                last.id,
                model.state.value.newTask
                    ?.targetId,
            )
            Assert.assertEquals(
                "Local draft only",
                model.state.value.newTask
                    ?.prompt,
            )
            compose.onNodeWithText("Cancel").performClick()
            ready { it.newTask == null }
        } finally {
            if (model.state.value.opened != null) step { editor.edit(original) }
        }
    }

    @Test fun localCheckout() {
        connect()
        val item =
            model.state.value.sessions
                .single()
        step { navigation.selectId(item.id) }
        val session = requireNotNull(model.state.value.selected)
        val target = requireNotNull(model.state.value.access).targets.single { it.id == session.targetId }
        Assert.assertTrue(target.host.startsWith("Local Agent · "))
        Assert.assertTrue(model.state.value.verified)
        val access = requireNotNull(model.state.value.access)
        if (access.canChooseTurnModel && session.resumable) {
            val alternate = access.models.first { it != session.model }
            compose.onNodeWithContentDescription("Model, " + session.model).performScrollTo().performClick()
            compose.onNodeWithText(alternate).performClick()
            if (access.effortsFor(alternate).isNotEmpty()) compose.onNodeWithText("Done").performClick()
            step { tasks.draft("Private draft for resize test") }
            step { navigation.refresh() }
            cycle()
            Assert.assertEquals(alternate, model.state.value.turnModel)
            Assert.assertEquals("Private draft for resize test", model.state.value.taskDraft)
            Assert.assertEquals(
                session.model,
                model.state.value.selected
                    ?.model,
            )
            compose.onNodeWithContentDescription("Model, " + alternate).assertExists()
            step { tasks.draft("") }
        }
        Assert.assertTrue(session.review?.checks?.isNotEmpty() == true)
        if (target.local) {
            compose.onNodeWithText("Terminal").assertDoesNotExist()
            Assert.assertTrue(!model.state.value.canRestore)
        }
        tab("Changes")
        Assert.assertTrue(
            model.state.value.currentReview
                ?.files
                ?.isNotEmpty() == true,
        )
        capture("local-changes")
        tab("Files")
        val path = requireNotNull(session.review).files.map { it.path }.first { it in model.state.value.files }
        step { editor.open(path) }
        Assert.assertEquals(
            path,
            model.state.value.opened
                ?.path,
        )
        cycle()
        Assert.assertEquals(
            path,
            model.state.value.opened
                ?.path,
        )
        verifyResizing(item.id, model.state.value.buffer)
        step { navigation.selectId(null) }
        compose.onNodeWithText("New task").performClick()
        val row = hasText(target.name) and hasText(target.branch + " · " + target.host)
        compose.onNode(row).performScrollTo().performClick()
        compose.onNode(row).assertIsSelected()
        Assert.assertEquals(
            target.id,
            model.state.value.newTask
                ?.targetId,
        )
        compose.onNodeWithText("Cancel").performClick()
        ready { it.newTask == null }
    }

    @Test fun retainedLab() {
        connect()
        val args = InstrumentationRegistry.getArguments()
        val item =
            model.state.value.sessions
                .single()
        if (model.state.value.selected == null) compose.onNodeWithText(item.title).performClick()
        ready { it.selected?.id == item.id }
        tab("Changes")
        ReviewScope.entries.forEach { scope ->
            compose.onNodeWithText(scope.title).performScrollTo().performClick()
            ready { it.scope == scope || scope == ReviewScope.LAST && it.missingLast }
        }
        tab("Branch")
        capture("diff")
        cycle()
        Assert.assertEquals(
            item.id,
            model.state.value.selected
                ?.id,
        )
        tab("Files")
        compose.onNodeWithText("Find a file").performTextInput("docs/testing.md")
        ready { "docs/testing.md" in it.files }
        compose.onNodeWithText("testing.md").performClick()
        ready { it.opened?.path == "docs/testing.md" }
        val original = model.state.value.buffer
        Assert.assertTrue(original.isNotEmpty())
        capture("editor")
        if (args.getString("resize") == "true") verifyResizing(item.id, original)
        if (args.getString("exercise") != "true") return
        val updated = original + "\n<!-- Android disposable review -->\n"
        step { editor.edit(updated) }
        cycle()
        Assert.assertEquals(updated, model.state.value.buffer)
        compose.onNodeWithText("Save").performClick()
        ready { it.panel == Panel.CHANGES }
        step { review.scope(ReviewScope.UNSTAGED) }
        step { review.stage(requireNotNull(state.value.selected), "docs/testing.md", true) }
        step { review.scope(ReviewScope.STAGED) }
        Assert.assertTrue(
            model.state.value.currentReview!!
                .diff
                .contains("Android disposable review"),
        )
        step { review.stage(requireNotNull(state.value.selected), "docs/testing.md", false) }
        tab("Files")
        step { editor.open("docs/testing.md") }
        Assert.assertEquals(updated, model.state.value.buffer)
        step { editor.edit(original) }
        step { editor.save() }
        tab("Files")
        step { editor.open("docs/testing.md") }
        Assert.assertEquals(original, model.state.value.buffer)
        val project = requireNotNull(args.getString("project"))

        fun change(action: ProjectChange) = step { navigation.project(requireNotNull(state.value.projects), action) }
        change(ProjectChange.Create(project))
        val group = requireNotNull(model.state.value.projects).projects.single()
        change(ProjectChange.Assign(item.id, group.id))
        change(ProjectChange.Pin(item.id, true))
        change(ProjectChange.PinProject(group.id, true))
        Assert.assertTrue(requireNotNull(model.state.value.projects).item(item.id)?.pinned == true)
        change(ProjectChange.Pin(item.id, false))
        change(ProjectChange.Assign(item.id, null))
        change(ProjectChange.Remove(group.id))
        tab("Terminal")
        compose.onNodeWithText("Open terminal").performClick()
        ready { it.shell != null }
        try {
            fun command(input: String) {
                compose.onNodeWithText("Command").performTextInput(input)
                compose.onNodeWithContentDescription("Run").performClick()
                ready { it.line.isEmpty() }
            }
            command("cd src")
            cycle()
            command("pwd")
            ready { it.shell?.output?.contains("/src") == true }
            command("echo ANDROID_SHELL_OK")
            ready { it.shell?.output?.contains("ANDROID_SHELL_OK") == true }
            capture("shell")
        } finally {
            step { editor.terminal("close") }
        }
    }

    @Test fun startJob() {
        connect()
        if (model.state.value.selected != null) step { navigation.selectId(null) }
        compose.onNodeWithText("New task").performClick()
        compose.onNodeWithText("Example App · Terminal lab").performClick()
        compose.onNodeWithContentDescription("Model, openai/gpt-6-luna").assertExists()
        compose
            .onNodeWithText(
                "Instructions",
            ).performTextInput(
                "Review docs/testing.md and inspect two example tests. Summarize each in a short sentence, without editing files.",
            )
        compose.onNodeWithText("Start").performClick()
        ready { it.selected != null }
        compose.waitForIdle()
        Assert.assertEquals(
            "openai/gpt-6-luna",
            model.state.value.selected
                ?.model,
        )
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
    }

    @Test fun reopenJob() {
        connect()
        ready { it.selected != null }
        Assert.assertEquals(
            model.state.value.sessions
                .single()
                .id,
            model.state.value.selected
                ?.id,
        )
        ready { it.selected?.active == false }
        Assert.assertEquals(
            "review",
            model.state.value.selected
                ?.state,
        )
        capture("restored")
        compose.onNodeWithContentDescription("Open workspace tab").performClick()
        tab("Side chat")
        compose.onNodeWithText("Ask a side question").performTextInput("Which file was requested for inspection? Give only the file path.")
        compose.onNodeWithContentDescription("Ask").performClick()
        ready { it.messages.isNotEmpty() }
        Assert.assertTrue(
            model.state.value.messages
                .last()
                .answer
                .isNotBlank(),
        )
        capture("discussion")
    }
}
