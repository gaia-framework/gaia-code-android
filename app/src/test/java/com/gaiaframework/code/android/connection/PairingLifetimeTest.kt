package com.gaiaframework.code.android.connection

import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.domain.WorkspaceConnections
import com.gaiaframework.code.android.core.model.Grant
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.WorkbenchFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

class PairingLifetimeTest : WorkbenchFixture() {
    private val initial = Instant.now().plusSeconds(3600)
    private var now = initial.minusSeconds(3600)
    private var attempts = 0

    private fun connected(
        renewable: Boolean = true,
        running: Boolean = false,
        response: suspend () -> CodeReply,
    ): WorkbenchViewModel {
        val current = if (running) task.replace(""""state":"review"""", """"state":"running"""") else task
        val factory =
            object : WorkspaceConnections {
                override fun normalize(server: String) = server

                override fun open(
                    server: String,
                    grant: Grant?,
                ) = HttpWorkspace { route, body ->
                    when (route) {
                        "code/exchange" -> {
                            check(grant == null)
                            val flag = if (renewable) ""","renewable":true""" else ""
                            CodeReply(200, """{"token":"gc_${"x".repeat(43)}","expiresAt":"$initial"$flag}""")
                        }
                        "code/capabilities" -> CodeReply(200, permissions)
                        "code/sessions" -> CodeReply(200, """{"sessions":[$current]}""")
                        "code/sessions/demo" -> CodeReply(200, current)
                        "code/renew" -> {
                            check(grant?.renewable == true && body == "{}")
                            attempts++
                            response()
                        }
                        "code/logout" -> CodeReply(204, "")
                        else -> error("Unexpected request")
                    }
                }
            }
        val model = WorkbenchViewModel(factory) { now }
        model.pairing.connect("local", "single-use", "demo")
        assertNotNull(model.state.value.selected)
        return model
    }

    @Test fun nonRenewableAndIdlePairingsExpireWithoutTraffic() =
        runTest {
            listOf(false, true).forEach { renewable ->
                now = initial.minusSeconds(3600)
                val model = connected(renewable) { error("Should not renew") }
                model.pairing.interaction()
                now = initial.minusSeconds(60)
                if (!renewable) model.pairing.interaction()
                model.pairing.visible()
                assertEquals(initial, model.state.value.pairingEnds)
                now = initial
                model.pairing.foreground()
                assertNull(model.state.value.access)
                val error = model.state.value.error
                assertTrue(error?.contains("Reconnect") == true)
            }
            assertEquals(0, attempts)
        }

    @Test fun onlyOneRenewalNearExpiryAndTheServerCanEndRenewability() =
        runTest {
            val reply = CompletableDeferred<CodeReply>()
            val model = connected { reply.await() }
            model.pairing.interaction()
            model.pairing.visible()
            assertEquals(0, attempts)
            now = initial.minusSeconds(295)
            model.pairing.interaction()
            repeat(4) { model.pairing.visible() }
            assertEquals(1, attempts)
            val cap = initial.plusSeconds(1200)
            reply.complete(CodeReply(200, """{"expiresAt":"$cap","renewable":false}"""))
            now = initial.plusSeconds(1100)
            model.pairing.interaction()
            model.pairing.visible()
            assertEquals(1, attempts)
            assertEquals(cap, model.state.value.pairingEnds)
            assertNotNull(model.state.value.access)
            now = cap
            model.pairing.visible()
            assertNull(model.state.value.access)
        }

    @Test fun visibleRunningTaskThrottlesRenewalAfterAnUnconfirmedResponse() =
        runTest {
            val model = connected(running = true) { throw IOException() }
            now = initial.minusSeconds(240)
            repeat(6) { model.pairing.visible() }
            assertEquals(1, attempts)
            for (remaining in listOf(230L, 200L, 140L, 130L)) {
                now = initial.minusSeconds(remaining)
                model.pairing.visible()
            }
            assertEquals(4, attempts)
            assertEquals(initial, model.state.value.pairingEnds)
            now = initial
            model.pairing.visible()
            assertNull(model.state.value.selected)
        }

    @Test fun visibleRunningTaskCanRecoverFromAConnectionLossBeforeExpiry() =
        runTest {
            val updated = initial.plusSeconds(3600)
            val model =
                connected(running = true) {
                    if (attempts == 1) throw IOException()
                    CodeReply(200, """{"expiresAt":"$updated","renewable":true}""")
                }
            now = initial.minusSeconds(60)
            model.pairing.visible()
            now = initial.minusSeconds(45)
            model.pairing.visible()
            assertEquals(2, attempts)
            now = initial.plusSeconds(1)
            model.pairing.visible()
            assertNotNull(model.state.value.selected)
            assertNull(model.state.value.pairingEnds)
        }

    @Test fun firstInteractionAfterIdleRenewsBeforeTheNextPoll() =
        runTest {
            val updated = initial.plusSeconds(3600)
            val model = connected { CodeReply(200, """{"expiresAt":"$updated","renewable":true}""") }
            now = initial.minusSeconds(15)
            model.pairing.visible()
            assertEquals(initial, model.state.value.pairingEnds)
            assertEquals(0, attempts)
            model.pairing.interaction()
            assertEquals(1, attempts)
            now = initial.plusSeconds(30)
            model.pairing.visible()
            assertNotNull(model.state.value.selected)
            assertNull(model.state.value.pairingEnds)
        }

    @Test fun denialClearsWorkspaceImmediately() =
        runTest {
            val model = connected(running = true) { CodeReply(401, "") }
            now = initial.minusSeconds(60)
            model.pairing.visible()
            assertEquals(1, attempts)
            assertNull(model.state.value.access)
            assertNull(model.state.value.selected)
        }
}
