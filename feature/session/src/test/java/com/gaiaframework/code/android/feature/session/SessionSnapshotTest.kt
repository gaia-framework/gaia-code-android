package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.model.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionSnapshotTest {
    private val task = CodeSession("one", "Task", "repo", "topic", "host", "m", "review", 2, "now", review = CodeReview("r", "patch"))
    private val original = WorkbenchState(selected = task, access = CodeCapabilities(canReview = true))

    @Test fun rejectOlderOrUnrelatedSnapshots() {
        for (invalid in listOf(task.copy(version = 1), task.copy(id = "other"))) {
            val failure = assertThrows(CodeFailure::class.java) { original.withSession(invalid, Checkout.CURRENT) }
            assertEquals(409, failure.status)
        }
    }

    @Test fun editsCannotFollowATaskToAnotherHostOrTarget() {
        val edited = original.copy(opened = Source("a", "old", "digest"), buffer = "new", editedAt = 2)
        for (other in listOf(task.copy(host = "other"), task.copy(targetId = "different"))) {
            val error = assertThrows(CodeFailure::class.java) { edited.withSession(other, Checkout.CURRENT) }
            assertEquals(409, error.status)
        }
    }

    @Test fun incomingRevisionPreservesUnsavedTextAndOldSavePrecondition() {
        val edited = original.copy(opened = Source("a", "old", "digest"), buffer = "new", editedAt = 2, panel = Panel.FILES)
        val refreshed = edited.withSession(task.copy(version = 3), Checkout.CHANGED)
        assertTrue(refreshed.dirty)
        assertEquals("new", refreshed.buffer)
        assertEquals(2L, refreshed.editedAt)
        assertEquals(3L, refreshed.selected?.version)
        assertEquals(Panel.FILES, refreshed.panel)
        assertEquals(Checkout.CHANGED, refreshed.checkout)
    }

    @Test fun unsentFollowUpStaysOnItsOriginalHostAndTargetAcrossRefreshes() {
        val draft = original.copy(taskDraft = "> Earlier reply\n\nPlease check the tests.")
        val refreshed = task.copy(version = 3)

        for (other in listOf(refreshed.copy(host = "other"), refreshed.copy(targetId = "different"))) {
            val error = assertThrows(CodeFailure::class.java) { draft.withSession(other, Checkout.CURRENT) }
            assertEquals(409, error.status)
            assertEquals(other, original.withSession(other, Checkout.CURRENT).selected)
        }

        assertEquals(draft.taskDraft, draft.withSession(refreshed, Checkout.CURRENT).taskDraft)
    }

    @Test fun snapshotsWithoutReviewPermissionNeverExposeDiffOrHistory() {
        val restricted = original.copy(access = CodeCapabilities(canReview = false))
        val next = restricted.withSession(task.copy(version = 3, checkpoints = listOf("private")), Checkout.CURRENT)
        assertNull(next.selected?.review)
        assertTrue(requireNotNull(next.selected).checkpoints.isEmpty())
        assertNull(next.sessions.single().review)
    }
}
