package com.gaiaframework.code.android.editor

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.data.storage.GrantStore
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.core.domain.WorkspaceConnections
import com.gaiaframework.code.android.core.model.DraftTarget
import com.gaiaframework.code.android.core.model.Grant
import com.gaiaframework.code.android.core.model.GrantValidity
import com.gaiaframework.code.android.feature.editor.files.Files
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.session.conversation.AnswerDraft
import com.gaiaframework.code.android.feature.session.editor.DraftStorage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

class DraftRecoveryUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val preferences by lazy { compose.activity.getSharedPreferences("draft.instrumentation", Context.MODE_PRIVATE) }
    private val server = "https://draft.invalid/api"
    private val target = DraftTarget(server, "Lab", "pc", "demo")
    private val path = "draft.txt"
    private val edited = "Stored only on this device."
    private val guides = (1..12).map { "note-$it.md" }
    private var writes = 0
    private var revision = "digest"
    private var version = 4
    private var mergeTip = "tip"
    private var grouped = false

    private val factory =
        object : WorkspaceConnections {
            override fun normalize(server: String) = server

            override fun open(
                server: String,
                grant: Grant?,
            ) = HttpWorkspace { route, body ->
                if (body != null) writes++
                val question =
                    if (grouped) {
                        """{"id":"group","text":"Please review","items":[{"id":"one","text":"Which target?"},
                            {"id":"two","text":"Which tests?","draft":"Smoke tests"}]}"""
                    } else {
                        "null"
                    }
                val task = """{"id":"demo","title":"Draft","repository":"Example","branch":"main","host":"Lab",
                "question":$question,
                "model":"sample","state":"review","version":$version,"updatedAt":"now","targetId":"pc","review":{"revision":"r","diff":"ok"}}"""
                CodeReply(
                    200,
                    when (route) {
                        "code/capabilities" ->
                            """{"version":1,"enabled":true,"interactive":true,"canReview":true,"mergePreview":true,
                    "questions":$grouped,"groupedQuestions":$grouped,
                    "targets":[{"id":"pc","name":"Example","branch":"main","host":"Lab","interactive":true,"shell":true}]}"""
                        "code/sessions" -> """{"sessions":[$task]}"""
                        "code/sessions/demo" -> task
                        "code/sessions/demo/tree?limit=250" -> """{"files":["$path",${guides.joinToString { "\"$it\"" }}]}"""
                        "code/sessions/demo/file?path=$path" -> """{"path":"$path","content":"original","revision":"$revision"}"""
                        "code/sessions/demo/file?path=$path&merge=target" ->
                            """{"path":"$path","revision":"$revision","mergeRevision":"$mergeTip","base":"base","ours":"original",
                            "theirs":"incoming","merged":"auto","conflicts":0}"""
                        "code/sessions/demo/file" -> task
                        else -> {
                            val file = route.substringAfter("/file?path=")
                            check(file in guides)
                            """{"path":"$file","content":"original","revision":"digest"}"""
                        }
                    },
                )
            }
        }

    private fun resume(): WorkbenchViewModel {
        val model = WorkbenchViewModel(factory)
        compose.runOnUiThread { model.pairing.initialize(GrantStore(preferences), server, "demo") }
        compose.waitUntil(10_000) { !model.state.value.busy }
        assertEquals(
            "demo",
            model.state.value.selected
                ?.id,
        )
        compose.runOnUiThread { model.editor.panel(Panel.FILES) }
        compose.waitUntil(5_000) { path in model.state.value.files }
        return model
    }

    private fun connect() {
        val vault = GrantStore(preferences)
        vault.forget()
        runBlocking { vault.remember(server, Grant("gc_" + "d".repeat(43), Instant.now().plusSeconds(600).toString(), true)) }
    }

    private fun seed(merge: Boolean = false) {
        connect()
        val model = resume()
        compose.runOnUiThread { model.editor.open(path) }
        compose.waitUntil(5_000) { model.state.value.opened != null }
        if (merge) {
            compose.runOnUiThread { model.editor.tools.preview() }
            compose.waitUntil(5_000) { model.state.value.merge != null }
        }
        compose.runOnUiThread {
            model.editor.input("never run this")
            repeat(15) { model.editor.edit("temporary $it") }
            model.editor.edit(edited)
        }
        compose.waitUntil(10_000) { model.state.value.draftStorage == DraftStorage.SAVED }
        val raw = preferences.all.toString()
        assertFalse(raw.contains(edited) || raw.contains(path) || raw.contains("never run"))
        assertEquals(0, writes)
    }

    private fun show(model: WorkbenchViewModel) {
        compose.setContent {
            AppTheme { Files(model.state.collectAsState().value, model.editor) }
        }
        compose.onNodeWithText(edited).assertExists()
    }

    // Supply -e draftPhase seed and then -e draftPhase recover to launch these
    // halves in different instrumentation processes. Also runs as one ordinary UI test.
    @Test fun restoresOnlyIntoTheEditorThenRemovesOnSave() {
        val phase = InstrumentationRegistry.getArguments().getString("draftPhase")
        if (phase != "recover") seed()
        if (phase == "seed") return
        val model = resume()
        show(model)
        assertNull(model.state.value.opened)
        assertTrue(
            model.state.value.line
                .isEmpty(),
        )
        assertNull(model.state.value.shell)
        compose.onNodeWithText("Restore draft").performClick()
        compose.waitUntil(5_000) { model.state.value.dirty }
        assertEquals(edited, model.state.value.buffer)
        assertEquals(0, writes)
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) { !model.state.value.busy }
        assertEquals(1, writes)
        val vault = GrantStore(preferences)
        assertTrue(runBlocking { vault.readDrafts(target).isEmpty() })
        vault.forget()
    }

    @Test fun groupedAnswersSurviveRestartAndAreRemovedWhenResolved() {
        val phase = InstrumentationRegistry.getArguments().getString("answersPhase")
        grouped = true
        val vault = GrantStore(preferences)
        if (phase != "recover") {
            connect()
            val model = resume()
            compose.runOnUiThread {
                model.tasks.answerDraft("group", "one", AnswerDraft("Private target"))
                model.tasks.questionPage("group", 1)
            }
            compose.waitUntil(10_000) { runBlocking { vault.readAnswers(target)?.index == 1 } }
            assertFalse(preferences.all.toString().contains("Private target"))
            assertEquals(setOf("one"), runBlocking { vault.readAnswers(target)?.edits?.keys })
            assertNull(runBlocking { vault.readAnswers(target.copy(task = "another")) })
            if (phase == "seed") return
        }
        val restored = resume()
        val answers = requireNotNull(restored.state.value.questionDrafts)
        assertEquals(1, answers.index)
        assertEquals("Private target", answers.answer(answers.items.first()).text)
        assertEquals("Smoke tests", answers.answer(answers.items.last()).text)
        assertEquals(0, writes)
        grouped = false
        version++
        compose.runOnUiThread { restored.navigation.refresh() }
        compose.waitUntil(10_000) { !restored.state.value.busy && restored.state.value.questionDrafts == null }
        compose.waitUntil(10_000) { runBlocking { vault.readAnswers(target) == null } }
        vault.forget()
    }

    @Test fun independentRecoveryAfterRestart() {
        val phase = InstrumentationRegistry.getArguments().getString("multiPhase")
        if (phase != "recover") {
            connect()
            val model = resume()
            for (file in guides) {
                compose.runOnUiThread { model.editor.open(file) }
                compose.waitUntil(5_000) {
                    model.state.value.opened
                        ?.path == file &&
                        !model.state.value.busy
                }
                compose.runOnUiThread {
                    repeat(5) { model.editor.edit("coalescing $it") }
                    model.editor.edit("Private document $file")
                }
            }
            compose.waitUntil(30_000) {
                val ui = model.state.value
                ui.draftStorage == DraftStorage.SAVED && ui.parked.values.all { it.storage == DraftStorage.SAVED }
            }
            val raw = preferences.all.toString()
            assertFalse(raw.contains("Private document") || raw.contains("note-"))
            assertEquals(guides.size, runBlocking { GrantStore(preferences).readDrafts(target) }.size)
            if (phase == "seed") return
        }
        val restored = resume()
        assertEquals(guides.size, restored.state.value.recovered.size)
        for (file in guides) {
            compose.runOnUiThread {
                restored.editor.reviewDraft(file)
                restored.editor.restoreDraft()
            }
            compose.waitUntil(5_000) {
                restored.state.value.opened
                    ?.path == file &&
                    !restored.state.value.busy
            }
            assertEquals("Private document $file", restored.state.value.buffer)
        }
        assertEquals(0, writes)
        compose.runOnUiThread { restored.editor.discard() }
        compose.waitUntil(5_000) { !restored.state.value.busy }
        assertEquals(
            guides.dropLast(1).last(),
            restored.state.value.opened
                ?.path,
        )
        compose.runOnUiThread { restored.editor.save() }
        compose.waitUntil(5_000) { !restored.state.value.busy }
        assertEquals(1, writes)
        val vault = GrantStore(preferences)
        val remaining = runBlocking { vault.readDrafts(target) }
        assertEquals(guides.dropLast(2).toSet(), remaining.map { it.path }.toSet())
        vault.forget()
        assertFalse(preferences.all.keys.any { it.startsWith("sealed_editor.") })
    }

    @Test fun legacyDraftAndNewFilesCoexist() {
        seed()
        val newKey = preferences.all.keys.single { it.startsWith("sealed_editor.v2.") }
        // The previous release sealed one record per task with the same payload and binding.
        val encrypted = preferences.getString(newKey, null)
        check(
            preferences
                .edit()
                .remove(newKey)
                .putString("sealed_editor.v1.demo", encrypted)
                .commit(),
        )
        val model = resume()
        assertEquals(
            edited,
            model.state.value.pendingDraft
                ?.text,
        )
        compose.runOnUiThread { model.editor.open(guides.first()) }
        compose.waitUntil(5_000) {
            model.state.value.opened
                ?.path == guides.first()
        }
        compose.runOnUiThread { model.editor.edit("Another draft") }
        compose.waitUntil(10_000) { model.state.value.draftStorage == DraftStorage.SAVED }
        val vault = GrantStore(preferences)
        assertEquals(setOf(edited, "Another draft"), runBlocking { vault.readDrafts(target).map { it.text }.toSet() })
        vault.forget()
    }

    @Test fun changesBlockRestoreAndExplicitDiscardForgetsText() {
        seed()
        revision = "changed"
        val model = resume()
        show(model)
        compose.onNodeWithText("Restore draft").performClick()
        compose.waitUntil(5_000) { model.state.value.error != null }
        assertNull(model.state.value.opened)
        assertEquals(
            edited,
            model.state.value.pendingDraft
                ?.text,
        )
        compose.onNodeWithText("Discard draft").performClick()
        compose.onNodeWithText("Discard").performClick()
        compose.waitUntil(5_000) { !model.state.value.busy }
        assertNull(model.state.value.pendingDraft)
        assertEquals(0, writes)
        val vault = GrantStore(preferences)
        assertTrue(runBlocking { vault.readDrafts(target).isEmpty() })
        vault.forget()
    }

    @Test fun recoveryRequiresTheExactMergeTargetBeforeReopening() {
        seed(merge = true)
        val model = resume()
        show(model)
        mergeTip = "moved"
        compose.onNodeWithText("Restore draft").performClick()
        compose.waitUntil(5_000) { model.state.value.error != null }
        assertNull(model.state.value.opened)
        mergeTip = "tip"
        compose.onNodeWithText("Restore draft").performClick()
        compose.waitUntil(5_000) { model.state.value.dirty }
        assertEquals(
            "tip",
            model.state.value.merge
                ?.mergeRevision,
        )
        assertEquals(0, writes)
        compose.runOnUiThread { model.editor.edit("original") }
        compose.waitUntil(5_000) { model.state.value.draftStorage == DraftStorage.TEMPORARY }
        val vault = GrantStore(preferences)
        assertTrue(runBlocking { vault.readDrafts(target).isEmpty() })
        vault.forget()
    }

    @Test fun renewedDeadlineSurvivesReopenWithoutRebindingLocalDrafts() {
        seed()
        val vault = GrantStore(preferences)
        runBlocking {
            val expiry = Instant.now().plusSeconds(3600).toString()
            vault.updateValidity(server, GrantValidity(expiry, false))
            val reopened = GrantStore(preferences)
            val result = reopened.restore(server)
            assertEquals(expiry, result.expiresAt)
            assertFalse(result.renewable)
            assertFalse(preferences.all.toString().contains(expiry))
            assertEquals(edited, reopened.readDrafts(target).single().text)
            assertTrue(runCatching { reopened.restore("https://other.invalid") }.isFailure)
        }
        vault.forget()
        assertFalse(preferences.all.keys.any { it.startsWith("sealed_") })
    }

    @Test fun staleTaskAndDifferentIdentityCannotRestore() {
        seed()
        version++
        show(resume())
        compose.onNodeWithText("Restore draft").assertIsNotEnabled()
        val vault = GrantStore(preferences)
        runBlocking {
            assertNull(vault.readDrafts(target.copy(server = "https://other.invalid")).singleOrNull())
            assertNull(vault.readDrafts(target.copy(task = "other")).singleOrNull())
            assertNull(runCatching { vault.readDrafts(target.copy(host = "other")).singleOrNull() }.getOrNull())
            vault.remember(server, Grant("gc_" + "z".repeat(43), Instant.now().plusSeconds(60).toString()))
            assertNull(runCatching { vault.readDrafts(target).singleOrNull() }.getOrNull())
        }
        vault.forget()
        assertEquals(0, writes)
        assertFalse(preferences.all.keys.any { it.startsWith("sealed_editor.") })
    }
}
