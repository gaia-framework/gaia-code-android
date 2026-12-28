package com.gaiaframework.code.android.media

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeProject
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeTarget
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.SessionPermissions
import com.gaiaframework.code.VoiceCheckout
import com.gaiaframework.code.android.feature.session.NewTask
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.speech.voiceTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceTaskTest {
    private val target = CodeTarget("lab", "Project", "main", "Managed", agentDebug = true, autoApproveTools = listOf("code_workspace"))
    private val caps =
        CodeCapabilities(
            enabled = true,
            version = 1,
            canCreate = true,
            targets = listOf(target),
            sessionPermissions = true,
            models = listOf("model"),
            reasoningEfforts = mapOf("model" to listOf("high")),
        )
    private val grant = SessionPermissions(debug = true, autoApprove = true)
    private val draft = NewTask("lab", "model", "Unsent", reasoningEffort = "high", permissions = grant)
    private val ui =
        WorkbenchState(
            newTask = draft,
            access = caps,
            projects = CodeProjects(1L, listOf(CodeProject("p1", "Work", false)), emptyList()),
            browser = SessionBrowser(projectId = "p1"),
        )

    @Test fun manualPicksRetainTheirExactProjectAndGrant() {
        val task = requireNotNull(ui.voiceTask(null))
        assertEquals("p1", task.projectId)
        assertEquals("high", task.reasoningEffort)
        assertEquals(grant, task.permissions)
        assertNull(task.expectedBase)
        assertNull(ui.copy(projects = null).voiceTask(null)?.projectId)
    }

    @Test fun oneTurnDebugUnavailableToolsAndStaleModelsAreNeverPromoted() {
        assertNull(ui.copy(newTask = draft.copy(allowDebug = true)).voiceTask(null))
        assertNull(ui.copy(access = caps.copy(sessionPermissions = false)).voiceTask(null))
        assertNull(ui.copy(access = caps.copy(targets = listOf(target.copy(autoApproveTools = emptyList())))).voiceTask(null))
        assertNull(ui.copy(access = caps.copy(reasoningEfforts = emptyMap())).voiceTask(null))
        assertNull(ui.copy(access = caps.copy(models = listOf("replacement"))).voiceTask(null))
        assertNull(ui.copy(access = caps.copy(canCreate = false)).voiceTask(null))
    }

    @Test fun onlyALocalCheckoutAcceptsAnInspectedBase() {
        val plain = draft.copy(permissions = SessionPermissions.Off)
        val local = ui.copy(newTask = plain, access = caps.copy(targets = listOf(target.copy(local = true))))
        val base = VoiceCheckout("a".repeat(40), 2, true)
        assertNull(local.voiceTask(null))
        assertEquals(base.base, local.voiceTask(base)?.expectedBase)
        assertNull(local.voiceTask(base)?.permissions)
        assertNull(ui.voiceTask(base)?.expectedBase)
    }
}
