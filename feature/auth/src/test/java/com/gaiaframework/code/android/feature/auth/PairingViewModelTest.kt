package com.gaiaframework.code.android.feature.auth

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.android.core.domain.GrantVault
import com.gaiaframework.code.android.core.domain.WorkspaceConnections
import com.gaiaframework.code.android.core.model.Grant
import com.gaiaframework.code.android.feature.session.WorkbenchState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PairingViewModelTest {
    private val vault =
        object : GrantVault {
            override var server = "https://a.invalid/"
            override var selected: String? = "prior"
            override val present = false

            override fun saveSelection(
                server: String,
                session: String?,
            ) {
                this.server = server
                selected = session
            }

            override suspend fun remember(
                server: String,
                grant: Grant,
            ) = error("No token writes")

            override suspend fun restore(server: String) = error("No token reads")

            override fun forget() = error("No revocation")
        }

    private val connections =
        object : WorkspaceConnections {
            override fun normalize(server: String): String {
                require(server.startsWith("https://"))
                return server.trimEnd('/') + "/"
            }

            override fun open(
                server: String,
                grant: Grant?,
            ) = error("No requests")
        }

    @Test fun resumeRequiresSameServerAndNoHandoff() {
        val model = PairingViewModel(vault, connections)
        model.changeServer("https://a.invalid")
        assertEquals("prior", model.resumeSelection(false))
        assertNull(model.resumeSelection(true))
        model.changeServer("https://b.invalid/")
        assertNull(model.resumeSelection(false))
        model.changeServer("bad")
        assertNull(model.resumeSelection(false))
    }

    @Test fun onlyConfirmedSignInUpdatesNavigationAndResetsOptIn() {
        val model = PairingViewModel(vault, connections)
        val ui = WorkbenchState(server = "https://b.invalid/", access = CodeCapabilities(enabled = true, version = 1))
        model.rememberDevice(true)
        model.rememberSelection(ui.copy(access = null))
        model.rememberSelection(ui.copy(busy = true))
        assertEquals("prior", vault.selected)
        model.rememberSelection(ui)
        assertNull(vault.selected)
        assertEquals(ui.server, vault.server)
        assertFalse(model.state.value.rememberDevice)
    }
}
