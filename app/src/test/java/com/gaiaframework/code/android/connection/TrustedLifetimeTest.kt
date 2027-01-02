package com.gaiaframework.code.android.connection

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.domain.DeviceLocked
import com.gaiaframework.code.android.core.domain.DeviceVault
import com.gaiaframework.code.android.core.domain.GrantVault
import com.gaiaframework.code.android.core.domain.WorkspaceConnections
import com.gaiaframework.code.android.core.model.DraftTarget
import com.gaiaframework.code.android.core.model.Grant
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

class TrustedLifetimeTest : WorkbenchFixture() {
    private var now = Instant.parse("2035-02-01T00:00:00Z")
    private val id = "f".repeat(64)
    private var proofs = 0
    private var currentTask = task
    private var allowed = permissions
    private val followUps = mutableMapOf<DraftTarget, String>()
    private var reads = 0
    private var unavailable = false
    private var locked = false
    private var revoked = false
    private var denied = false
    private var wait: CompletableDeferred<Unit>? = null

    private val vault =
        object : GrantVault, DeviceVault {
            override val device get() = this
            override val label = "Lab"
            override var enrolled = true
            override val present get() = enrolled
            override val removalPending = false
            override val server = "https://qa.invalid/api/v1/"
            override val selected = "demo"

            override fun saveSelection(
                server: String,
                session: String?,
            ) = Unit

            override suspend fun createKey() = error("Already enrolled")

            override suspend fun enroll(
                server: String,
                id: String,
            ) = error("Already enrolled")

            override suspend fun identity(server: String): String {
                if (locked) throw DeviceLocked()
                return id
            }

            override suspend fun sign(
                server: String,
                id: String,
                challenge: String,
            ) = "s".repeat(86)

            override suspend fun remember(
                server: String,
                grant: Grant,
            ) = error("Never save the bearer")

            override suspend fun restore(server: String) = error("Not a legacy grant")

            override suspend fun saveFollowUp(
                target: DraftTarget,
                text: String?,
            ) {
                check(enrolled)
                if (text == null) followUps.remove(target) else followUps[target] = text
            }

            override suspend fun readFollowUp(target: DraftTarget): String? {
                check(enrolled)
                reads++
                return followUps[target]
            }

            override fun forget() {
                followUps.clear()
                enrolled = false
            }

            override suspend fun sendRemovals(connections: WorkspaceConnections) = true
        }

    private val connections =
        object : WorkspaceConnections {
            override fun normalize(server: String) = server

            override fun open(
                server: String,
                grant: Grant?,
            ) = HttpWorkspace { path, _ ->
                check(grant == null)
                when (path) {
                    "code/devices/challenge" -> {
                        if (unavailable) throw IOException()
                        if (revoked) CodeReply(401, "") else CodeReply(200, """{"challenge":"GAIA-Code-v1.$id.next"}""")
                    }
                    "code/devices/resume" -> {
                        proofs++
                        wait?.await()
                        CodeReply(200, """{"token":"gc_${"x".repeat(43)}","expiresAt":"${now.plusSeconds(3600)}"}""")
                    }
                    else -> error("Unexpected request")
                }
            }

            override fun trusted(
                server: String,
                access: suspend (Boolean) -> Grant,
            ) = HttpWorkspace { path, body ->
                check(body == null)
                access(false)
                when (path) {
                    "code/capabilities" -> CodeReply(200, allowed)
                    "code/sessions" -> CodeReply(200, """{"sessions":[$currentTask]}""")
                    "code/sessions/demo" -> if (denied) CodeReply(403, "") else CodeReply(200, currentTask)
                    else -> error("Unexpected operation during restore")
                }
            }
        }

    private fun open(): WorkbenchViewModel {
        val model = WorkbenchViewModel(connections) { now }
        model.pairing.initialize(vault, vault.server, vault.selected)
        return model
    }

    @Test fun overnightAndDayLongIdleNeverNeedAnotherCode() =
        runTest {
            val model = open()
            assertEquals(
                "demo",
                model.state.value.selected
                    ?.id,
            )
            val start = now
            now = start.plusSeconds(59 * 60)
            model.pairing.visible()
            assertEquals(1, proofs)
            listOf(61, 480, 720, 1440, 2880).forEachIndexed { index, minutes ->
                now = start.plusSeconds(minutes * 60L)
                model.pairing.foreground()
                assertTrue(model.state.value.trusted)
                assertEquals(
                    "demo",
                    model.state.value.selected
                        ?.id,
                )
                assertEquals(index + 2, proofs)
            }
            model.pairing.disconnect()
            assertFalse(vault.present)
        }

    @Test fun unattendedRunningTaskDoesNotKeepTrustedAccessAlive() =
        runTest {
            currentTask = task.replace("\"review\",", "\"running\",")
            val model = open()
            assertTrue(
                model.state.value.selected
                    ?.active == true,
            )
            val start = now
            for (minutes in 55L..59L) {
                now = start.plusSeconds(minutes * 60)
                model.pairing.visible()
                assertEquals(1, proofs)
            }
            // A passive read can hit the deadline before the workbench's next visibility tick.
            now = start.plusSeconds(3600)
            model.navigation.poll()
            assertEquals(1, proofs)
            assertNull(model.state.value.access)
            assertTrue(model.state.value.canRetryPairing && vault.enrolled)
            assertFalse(model.state.value.autoRetry)
            model.pairing.retryPairing()
            assertEquals(2, proofs)
            assertTrue(
                model.state.value.selected
                    ?.active == true,
            )
            now = now.plusSeconds(3500)
            model.pairing.interaction()
            assertEquals(3, proofs)
            model.pairing.disconnect()
        }

    @Test fun trustedFollowUpSurvivesIdleExpiryAndRelaunchWithoutSending() =
        runTest {
            val model = open()
            val text = "  unchanged\n  indentation"
            model.tasks.draft(text)
            assertEquals(text, followUps.values.single())
            now = now.plusSeconds(3601)
            model.pairing.visible()
            assertNull(model.state.value.access)
            assertTrue(
                model.state.value.taskDraft
                    .isEmpty(),
            )
            unavailable = true
            model.pairing.retryPairing()
            assertTrue(
                model.state.value.taskDraft
                    .isEmpty(),
            )
            assertEquals(text, followUps.values.single())
            unavailable = false
            model.pairing.retryPairing()
            assertEquals(text, model.state.value.taskDraft)
            val relaunched = open()
            assertEquals(text, relaunched.state.value.taskDraft)
            relaunched.tasks.draft("")
            assertTrue(followUps.isEmpty())
            relaunched.tasks.draft("other")
            relaunched.pairing.disconnect()
            assertTrue(followUps.isEmpty())
        }

    @Test fun followUpIsHiddenUntilTheSameTaskAndTargetAreAuthorized() =
        runTest {
            val model = open()
            model.tasks.draft("pending")
            val before = reads
            denied = true
            assertTrue(
                open()
                    .state.value.taskDraft
                    .isEmpty(),
            )
            denied = false
            allowed = permissions.replace("\"one\"", "\"other\"")
            assertTrue(
                open()
                    .state.value.taskDraft
                    .isEmpty(),
            )
            assertEquals(before, reads)
            allowed = permissions
            assertTrue(open().state.value.taskDraft == "pending")
            revoked = true
            assertTrue(
                open()
                    .state.value.taskDraft
                    .isEmpty(),
            )
            assertTrue(followUps.isEmpty())
        }

    @Test fun repeatedForegroundEventsShareAProofAndOpeningTheTaskSendsNoWrites() =
        runTest {
            wait = CompletableDeferred()
            val model = open()
            repeat(5) { model.pairing.foreground() }
            assertEquals(1, proofs)
            assertNull(model.state.value.access)
            wait?.complete(Unit)
            assertNotNull(model.state.value.access)
            assertEquals(
                "demo",
                model.state.value.selected
                    ?.id,
            )
            model.pairing.disconnect()
        }

    @Test fun coalescesActiveRefreshAndNeverReopensAfterSignOut() =
        runTest {
            val model = open()
            now = now.plusSeconds(3500)
            wait = CompletableDeferred()
            repeat(6) { model.pairing.interaction() }
            assertEquals(2, proofs)
            model.pairing.disconnect()
            wait?.complete(Unit)
            assertNull(model.state.value.access)
            assertFalse(vault.enrolled)
        }

    @Test fun lockedOfflineAndWorkspaceDenialKeepAuthorizedDraftsUntilDeviceRevocation() =
        runTest {
            locked = true
            val model = open()
            assertTrue(vault.enrolled && model.state.value.canRetryPairing)
            locked = false
            unavailable = true
            model.pairing.foreground()
            assertTrue(vault.enrolled && model.state.value.autoRetry)
            unavailable = false
            denied = true
            model.pairing.retryPairing()
            assertNotNull(model.state.value.access)
            assertNull(model.state.value.selected)
            assertTrue(vault.enrolled)
            revoked = true
            now = now.plusSeconds(7200)
            model.pairing.foreground()
            assertFalse(vault.enrolled)
            assertNull(model.state.value.access)
        }
}
