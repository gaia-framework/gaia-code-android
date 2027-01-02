package com.gaiaframework.code.android.connection

import android.content.Context
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.android.MainActivity
import com.gaiaframework.code.android.core.data.storage.GrantStore
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert
import org.junit.Assume
import org.junit.Rule
import org.junit.Test

/** Host supplies a disposable local nonce, never a production pairing code. */
class PairingTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val args get() = InstrumentationRegistry.getArguments()
    private lateinit var model: WorkbenchViewModel
    private lateinit var store: GrantStore

    private fun initialize() {
        Assume.assumeTrue(args.containsKey("authPort"))
        compose.activityRule.scenario.onActivity {
            model = ViewModelProvider(it)[WorkbenchViewModel::class.java]
            store = GrantStore(it.getSharedPreferences("navigation", Context.MODE_PRIVATE))
        }
    }

    private fun waitFor(check: (WorkbenchState) -> Boolean) {
        compose.waitUntil(timeoutMillis = 30000) {
            val ui = model.state.value
            !ui.busy && check(ui)
        }
        compose.waitForIdle()
    }

    private val server get() = "http://127.0.0.1:" + args.getString("authPort") + "/api/v1/"

    private fun connected(ui: WorkbenchState): Boolean {
        val access = ui.access ?: return false
        return if (args.getString("reviewOnly") ==
            "true"
        ) {
            access.supported && access.canReview && !access.interactive
        } else {
            access.interactive
        }
    }

    private fun connect(keep: Boolean) {
        compose.onNodeWithText("Server URL").performScrollTo().performTextReplacement(server)
        compose.onNodeWithText("Pairing code").performScrollTo().performTextInput(requireNotNull(args.getString("nonce")))
        val checkbox = compose.onNodeWithText("Stay connected until this pairing expires")
        checkbox.performScrollTo().assertIsOff()
        if (keep) checkbox.performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithText("Connect").fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithText("Connect").performScrollTo().performClick()
        waitFor(::connected)
        Assert.assertEquals(keep, store.present)
        Assert.assertNull(model.state.value.error)
    }

    /** Run via scripts/scenarios/routine-recovery.ts with a managed, checks-only QA routine. */
    @Test fun startChecks() {
        initialize()
        Assume.assumeTrue(args.getString("recovery") == "true")
        connect(true)
        compose.onNodeWithText("Routines").performScrollTo().performClick()
        waitFor { it.catalog != null }
        val routine = requireNotNull(model.state.value.catalog).single()
        check(routine.checksOnly)
        compose.onNodeWithText(routine.name).performScrollTo().performClick()
        compose.onNodeWithText("Configured checks · No model").assertExists()
        compose.onNodeWithText("Run once").performClick()
        waitFor { it.selected != null }
        val task = requireNotNull(model.state.value.selected)
        val prefs = compose.activity.getSharedPreferences("navigation", Context.MODE_PRIVATE)
        compose.waitUntil(timeoutMillis = 10_000) { prefs.getString("selected", null) == task.id }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
    }

    @Test fun recoverChecks() {
        initialize()
        Assume.assumeTrue(args.getString("recovery") == "true")
        waitFor { it.canRetryPairing }
        check(
            model.state.value.sessions
                .isEmpty() &&
                store.present,
        )
        compose.onNodeWithText("Retry saved connection").performScrollTo().performClick()
        waitFor { it.selected?.state == "review" }
        val task = requireNotNull(model.state.value.selected)
        check(
            model.state.value.sessions
                .single()
                .id == task.id,
        )
        check(requireNotNull(task.review).checks.any { it.status == "passed" })
        compose.activityRule.scenario.recreate()
        waitFor { it.selected?.id == task.id }
        compose.onNodeWithText("Changes").performClick()
        compose.onNodeWithText("No changes in this scope.").performScrollTo().assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Task").assertExists()
    }

    @Test fun optIn() {
        initialize()
        connect(true)
        runBlocking {
            Assert.assertTrue(runCatching { store.restore("https://other.invalid/api/v1/") }.isFailure)
            Assert.assertTrue(store.restore(server).token.startsWith("gc_"))
        }
    }

    @Test fun afterOutage() {
        initialize()
        waitFor { it.canRetryPairing }
        Assert.assertNull(model.state.value.access)
        Assert.assertTrue(
            model.state.value.sessions
                .isEmpty(),
        )
        Assert.assertTrue(store.present)
        compose.onNodeWithText("Retry saved connection").performScrollTo().performClick()
        waitFor(::connected)
        Assert.assertTrue(store.present)
    }

    @Test fun reopen() {
        initialize()
        waitFor(::connected)
        Assert.assertEquals(server, model.state.value.server)
        Assert.assertTrue(store.present)
        Assert.assertNull(model.state.value.shell)
        Assert.assertNull(model.state.value.opened)
        Assert.assertTrue(
            model.state.value.taskDraft
                .isEmpty(),
        )
    }

    private fun waitForPairingEnd() {
        // Expiry and revocation share the same reconnect prompt.
        waitFor { it.access == null && !it.canRetryPairing && it.error?.contains("Reconnect") == true }
        Assert.assertFalse(store.present)
        Assert.assertTrue(
            model.state.value.sessions
                .isEmpty(),
        )
    }

    @Test fun afterRevocation() {
        initialize()
        waitForPairingEnd()
        connect(true)
        waitForPairingEnd()
        connect(false)
        compose.runOnIdle { model.pairing.disconnect() }
        waitFor { it.access == null }
        Assert.assertFalse(store.present)
    }
}
