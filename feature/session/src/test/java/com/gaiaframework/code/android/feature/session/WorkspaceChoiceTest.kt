package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTarget
import com.gaiaframework.code.SessionGroup
import com.gaiaframework.code.android.feature.session.projects.SessionFilter
import com.gaiaframework.code.android.feature.session.projects.SessionOverview
import com.gaiaframework.code.android.feature.session.speech.voiceTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceChoiceTest {
    private val target =
        CodeTarget(
            "web",
            "Web",
            "main",
            "Lab",
            accessModes = listOf("workspace", "read", "unknown"),
            baseBranches = listOf("main", "develop"),
            relatedTargetIds = listOf("api", "missing"),
        )
    private val access =
        CodeCapabilities(
            enabled = true,
            version = 1,
            canCreate = true,
            canReview = true,
            customBranches = true,
            model = "one",
            targets = listOf(target, target.copy(id = "api")),
        )
    private val draft = NewTask("web", "one", "Look", accessMode = "read", baseBranch = "develop", additionalTargetIds = listOf("api"))

    @Test
    fun explicitScopeIsBoundToTheReviewedHostAndRetry() {
        assertEquals(listOf("read", "workspace"), target.taskModes)
        assertEquals(listOf("main"), target.copy(local = true).startingBranches)
        assertEquals("read", target.copy(accessModes = listOf("read", "full")).initialMode)
        assertTrue(draft.validWorkspace(access))
        assertFalse(draft.copy(branchName = "develop").canUseBranch(access))
        assertFalse(draft.copy(allowDebug = true).validWorkspace(access))
        assertFalse(draft.copy(delegation = "team").validWorkspace(access))
        assertFalse(draft.copy(additionalTargetIds = listOf("missing")).validWorkspace(access))
        assertFalse(draft.validWorkspace(access.copy(targets = listOf(target))))
        assertFalse(draft.copy(accessMode = "full").validWorkspace(access))
        val sent = CodeCommand.Start("web", "Look", "one", accessMode = "read", baseBranch = "develop", additionalTargetIds = listOf("api"))
        val retry = draft.copy(attempted = sent)
        assertSame(sent, retry.retry)
        assertNull(retry.copy(baseBranch = null).retry)
        assertNull(retry.copy(accessMode = "workspace").retry)
        assertNull(retry.copy(additionalTargetIds = null).retry)
        val ui = WorkbenchState(access = access, newTask = draft)
        assertEquals("develop", ui.voiceTask(null)?.baseBranch)
        assertEquals(listOf("api"), ui.voiceTask(null)?.additionalTargetIds)
        val full = access.copy(targets = listOf(target.copy(accessModes = listOf("full"))))
        val request = draft.copy(accessMode = "full", additionalTargetIds = emptyList())
        assertTrue(request.validWorkspace(full))
        assertNull(ui.copy(access = full, newTask = request).voiceTask(null))
    }

    @Test
    fun liveOptionsBelongToOneLocalGrantAndCannotOverrideTheSelectedHost() {
        val local = target.copy(local = true, host = "Local Agent")
        val catalog = access.copy(targets = listOf(local))
        val draft = NewTask("web", "one", baseBranch = "release/next")
        assertFalse(draft.validWorkspace(catalog))
        val offered = draft.copy(branchOptions = BranchOptions(local, listOf("main", "release/next")))
        assertTrue(offered.validWorkspace(catalog))
        assertFalse(offered.copy(baseBranch = "develop").validWorkspace(catalog))
        assertFalse(offered.validWorkspace(access))
        assertFalse(offered.copy(branchName = "release/next").canUseBranch(catalog))
    }

    @Test
    fun repositoryGroupsNeverHideAnOrphanOrPendingAttention() {
        val lead = CodeSession("lead", "Week", "Web", "main", "Lab", "one", "review", 1L, "now")
        val child = lead.copy(id = "api", parentTaskId = "lead")
        val waiting = child.copy(id = "broken", state = "failed")
        val active = child.copy(id = "running", state = "running")
        val orphan = child.copy(id = "other", parentTaskId = "unloaded")
        val group = listOf(SessionGroup("Recent", listOf(child, waiting, lead, active, orphan), false))
        val all = SessionOverview(group, access, SessionFilter.ALL)
        assertEquals(listOf(waiting, lead, orphan), all.visible.single().sessions)
        assertEquals(group, SessionOverview(group, access, SessionFilter.ALL, groupChildren = false).visible)
        assertEquals(listOf(active), SessionOverview(group, access, SessionFilter.ACTIVE).visible.single().sessions)
    }

    @Test
    fun githubLinkUsesOnlyTheTrustedServerOrigin() {
        assertEquals("https://gaia.test:8443/integrations/github", githubSettingsLink("https://gaia.test:8443/api/v1/"))
        listOf("http://test", "https://key@host", "https://host/?token=unsafe", "file:///draft", "https://host#fake").forEach {
            assertNull(githubSettingsLink(it))
        }
    }
}
