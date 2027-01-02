package com.gaiaframework.code.android.connection

import android.content.Context
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.android.MainActivity
import com.gaiaframework.code.android.core.data.storage.GrantStore
import com.gaiaframework.code.android.core.model.DraftTarget
import com.gaiaframework.code.android.core.model.EditorDraft
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.security.KeyStore

/** Run scripts/scenarios/trusted-device.ts on a dedicated emulator. No real account is involved. */
class TrustedDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val args get() = InstrumentationRegistry.getArguments()
    private lateinit var model: WorkbenchViewModel
    private lateinit var vault: GrantStore
    private val server get() = "http://127.0.0.1:" + args.getString("trustPort") + "/api/v1/"
    private val composer get() = args.getString("followUp") == "true"
    private val target get() = DraftTarget(server, "lab", "one", "demo")

    @Before fun initialize() {
        Assume.assumeTrue(args.containsKey("trustPort"))
        compose.activityRule.scenario.onActivity {
            model = ViewModelProvider(it)[WorkbenchViewModel::class.java]
            vault = GrantStore(it.getSharedPreferences("navigation", Context.MODE_PRIVATE))
        }
    }

    private fun waitFor(check: (WorkbenchState) -> Boolean) {
        compose.waitUntil(timeoutMillis = 30_000) {
            val ui = model.state.value
            !ui.busy && check(ui)
        }
        compose.waitForIdle()
    }

    private fun assertNoBearerStored() {
        val prefs = compose.activity.getSharedPreferences("navigation", Context.MODE_PRIVATE)
        assertFalse(prefs.contains("sealed_grant"))
        assertFalse(prefs.all.values.any { "gc_" in it.toString() || "protected draft" in it.toString() })
    }

    @Test fun approve() {
        compose.onNodeWithText("Server URL").performScrollTo().performTextReplacement(server)
        compose.onNodeWithText("Pairing code").performScrollTo().performClick()
        val label = "Stay signed in on this device"
        compose.waitUntil(timeoutMillis = 12_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().size == 1 }
        compose
            .onNodeWithText(label)
            .performScrollTo()
            .assertIsOff()
            .performClick()
            .assertIsOn()
        // Wait for the server-policy reflow and keyboard focus before entering the one-time value.
        compose.onNodeWithText("Pairing code").performScrollTo().performTextReplacement(requireNotNull(args.getString("nonce")))
        compose
            .onNodeWithText("Connect")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        waitFor { it.approval != null }
        assertNoBearerStored()
        val matching = requireNotNull(model.state.value.approval).verificationCode
        assertTrue(Regex("[0-9]{6}").matches(matching))
        compose.onNodeWithText(matching).assertExists()
        compose.onNodeWithText("I’ve approved").performScrollTo().performClick()
        waitFor { it.approval != null && it.error != null }
        assertTrue(model.state.value.access == null)
        compose.onNodeWithText("I’ve approved").performScrollTo().performClick()
        waitFor { it.access != null && it.trusted }
        runBlocking {
            assertTrue(runCatching { vault.device.identity("https://other.invalid/api/v1/") }.isFailure)
            vault.saveDraft(target, "test.kt", EditorDraft("test.kt", "rev", 1, "protected draft"))
        }
        if (composer) {
            compose.runOnIdle { model.navigation.selectId(target.task) }
            waitFor { it.selected?.id == target.task }
            compose.runOnIdle { model.tasks.draft("protected draft follow-up") }
            compose.waitUntil(timeoutMillis = 10000) {
                runBlocking { vault.readFollowUp(target) != null } && vault.selected == target.task
            }
        }
        assertNoBearerStored()
    }

    @Test fun restore() {
        waitFor { it.access != null && it.trusted }
        assertNoBearerStored()
        runBlocking {
            if (composer) {
                assertTrue(model.state.value.taskDraft == "protected draft follow-up")
                assertTrue(runCatching { vault.readFollowUp(target.copy(host = "other")) }.isFailure)
                assertTrue(vault.readFollowUp(target.copy(task = "other")) == null)
                assertTrue(vault.readFollowUp(target.copy(server = "https://other.invalid")) == null)
            }
            assertEquals("protected draft", vault.readDrafts(target).single().text)
            assertTrue(runCatching { vault.readDrafts(target.copy(host = "other")) }.isFailure)
        }
    }

    @Test fun forgetOffline() {
        waitFor { it.access != null && it.trusted }
        compose.runOnIdle { model.pairing.disconnect() }
        waitFor { it.access == null && it.removalPending }
        assertFalse(vault.present)
        val prefs = compose.activity.getSharedPreferences("navigation", Context.MODE_PRIVATE)
        assertFalse(prefs.all.keys.any { it.startsWith("sealed_follow_up.") })
        assertTrue(vault.device.removalPending)
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        assertFalse(keys.containsAlias("gaia.code.trusted.sign.v2"))
        assertFalse(keys.containsAlias("gaia.code.trusted.drafts.v2"))
        assertNoBearerStored()
    }

    @Test fun retryRemoval() {
        waitFor { !vault.device.removalPending }
        assertFalse(vault.present)
        assertTrue(model.state.value.access == null)
    }
}
