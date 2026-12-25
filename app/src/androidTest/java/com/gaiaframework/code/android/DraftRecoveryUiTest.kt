package com.gaiaframework.code.android

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.GrantStore
import com.gaiaframework.code.android.core.data.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.core.domain.WorkspaceConnections
import com.gaiaframework.code.android.core.model.DraftTarget
import com.gaiaframework.code.android.core.model.Grant
import com.gaiaframework.code.android.feature.editor.Files
import com.gaiaframework.code.android.feature.session.DraftStorage
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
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
    private var writes = 0
    private var revision = "digest"
    private var version = 4
    private var mergeTip = "tip"

    private val factory =
        object : WorkspaceConnections {
            override fun normalize(server: String) = server

            override fun open(
                server: String,
                grant: Grant?,
            ) = HttpWorkspace { route, body ->
                if (body != null) writes++
                val task = """{"id":"demo","title":"Draft","repository":"Example","branch":"main","host":"Lab",
                "model":"sample","state":"review","version":$version,"updatedAt":"now","targetId":"pc","review":{"revision":"r","diff":"ok"}}"""
                CodeReply(
                    200,
                    when (route) {
                        "code/capabilities" ->
                            """{"version":1,"enabled":true,"interactive":true,"canReview":true,"mergePreview":true,
                    "targets":[{"id":"pc","name":"Example","branch":"main","host":"Lab","interactive":true,"shell":true}]}"""
                        "code/sessions" -> """{"sessions":[$task]}"""
                        "code/sessions/demo" -> task
                        "code/sessions/demo/tree?limit=250" -> """{"files":["$path"]}"""
                        "code/sessions/demo/file?path=$path" -> """{"path":"$path","content":"original","revision":"$revision"}"""
                        "code/sessions/demo/file?path=$path&merge=target" ->
                            """{"path":"$path","revision":"$revision","mergeRevision":"$mergeTip","base":"base","ours":"original",
                            "theirs":"incoming","merged":"auto","conflicts":0}"""
                        "code/sessions/demo/file" -> task
                        else -> error(route)
                    },
                )
            }
        }

    private fun resume(): WorkbenchViewModel {
        val model = WorkbenchViewModel(factory)
        compose.runOnIdle { model.pairing.initialize(GrantStore(preferences), server, "demo") }
        compose.waitUntil(10_000) { !model.state.value.busy }
        assertEquals(
            "demo",
            model.state.value.selected
                ?.id,
        )
        compose.runOnIdle { model.editor.panel(Panel.FILES) }
        compose.waitUntil(5_000) { path in model.state.value.files }
        return model
    }

    private fun connect() {
        val vault = GrantStore(preferences)
        vault.forget()
        runBlocking { vault.remember(server, Grant("gc_" + "d".repeat(43), Instant.now().plusSeconds(600).toString())) }
    }

    private fun seed(merge: Boolean = false) {
        connect()
        val model = resume()
        compose.runOnIdle { model.editor.open(path) }
        compose.waitUntil(5_000) { model.state.value.opened != null }
        if (merge) {
            compose.runOnIdle { model.editor.tools.preview() }
            compose.waitUntil(5_000) { model.state.value.merge != null }
        }
        compose.runOnIdle {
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
        assertNull(runBlocking { vault.readDraft(target) })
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
        assertNull(runBlocking { vault.readDraft(target) })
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
        compose.runOnIdle { model.editor.edit("original") }
        compose.waitUntil(5_000) { model.state.value.draftStorage == DraftStorage.TEMPORARY }
        val vault = GrantStore(preferences)
        assertNull(runBlocking { vault.readDraft(target) })
        vault.forget()
    }

    @Test fun staleTaskAndDifferentIdentityCannotRestore() {
        seed()
        version++
        show(resume())
        compose.onNodeWithText("Restore draft").assertIsNotEnabled()
        val vault = GrantStore(preferences)
        runBlocking {
            assertNull(vault.readDraft(target.copy(server = "https://other.invalid")))
            assertNull(vault.readDraft(target.copy(task = "other")))
            assertNull(runCatching { vault.readDraft(target.copy(host = "other")) }.getOrNull())
            vault.remember(server, Grant("gc_" + "z".repeat(43), Instant.now().plusSeconds(60).toString()))
            assertNull(runCatching { vault.readDraft(target) }.getOrNull())
        }
        vault.forget()
        assertEquals(0, writes)
        assertFalse(preferences.all.keys.any { it.startsWith("sealed_editor.") })
    }
}
