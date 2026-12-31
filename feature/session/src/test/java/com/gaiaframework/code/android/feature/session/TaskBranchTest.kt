package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCheck
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTarget
import com.gaiaframework.code.VoiceCheckout
import com.gaiaframework.code.android.feature.session.review.canConfirm
import com.gaiaframework.code.android.feature.session.speech.voiceTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskBranchTest {
    private val target = CodeTarget("desk", "Calendar", "main", "Agent", local = true)
    private val access =
        CodeCapabilities(
            enabled = true,
            version = 1,
            canCreate = true,
            canReview = true,
            customBranches = true,
            actions = setOf("push"),
            targets = listOf(target),
            models = listOf("model"),
        )

    @Test
    fun branchIsRevalidatedBeforeVoiceAndChangingItStartsANewRequest() {
        val branch = "feature/cal"
        val draft = NewTask(target.id, "model", "Task", branchName = branch)
        val state = WorkbenchState(access = access, newTask = draft)
        val checkout = VoiceCheckout("tip", 0, true)
        val voice = requireNotNull(state.voiceTask(checkout))
        assertEquals(branch, voice.branchName)
        assertEquals("tip", voice.expectedBase)
        assertNull(state.voiceTask(null))
        assertNull(state.copy(access = access.copy(customBranches = false)).voiceTask(checkout))
        assertFalse(draft.copy(branchName = target.branch).canUseBranch(access))
        assertNull(draft.copy(branchName = " ").requestedBranch)
        val attempt = CodeCommand.Start(target.id, "Task", "model", branchName = branch)
        val retry = draft.copy(attempted = attempt)
        assertSame(attempt, retry.retry)
        assertNull(retry.copy(branchName = "fix/cal").retry)
    }

    @Test
    fun pairedAppCannotUseLegacyAssistantPublishingPermission() {
        val managed = access.copy(targets = listOf(target.copy(local = false)))
        val task =
            CodeSession(
                "demo",
                "Task",
                target.name,
                "feature/cal",
                "Managed Docker",
                "model",
                "review",
                1,
                "today",
                targetId = target.id,
                review = CodeReview("revision", "+changes", checks = listOf(CodeCheck("test", "passed"))),
                github = true,
                destination = "owner/calendar",
                commitSha = "a".repeat(40),
                commitRevision = "revision",
            )
        assertFalse(CodeAction.PUSH.canConfirm(task, managed))
        assertFalse(CodeAction.PUSH.canConfirm(task.copy(githubActions = emptySet()), managed))
        assertTrue(CodeAction.PUSH.canConfirm(task.copy(githubActions = setOf("push")), managed))
    }
}
