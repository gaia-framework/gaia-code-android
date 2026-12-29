package com.gaiaframework.code.android.feature.session.conversation

import com.gaiaframework.code.AgentQuestion
import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.QuestionItem
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.withSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionDraftsTest {
    private val items = listOf(QuestionItem("a", "Color?"), QuestionItem("b", "Size?"), QuestionItem("c", "Shape?"))
    private val request = AgentQuestion("group", "Color?", items = items)
    private val empty = requireNotNull(QuestionDrafts.start(request))
    private val access = CodeCapabilities(questions = true, groupedQuestions = true)
    private val task = CodeSession("task", "Example", "repo", "topic", "host", "m", "running", 2, "now", question = request)

    @Test
    fun requiresAnAnswerOrExplicitSkipForEveryItemAndReview() {
        val first = empty.edit("a", AnswerDraft("Blue"))
        assertEquals(first, first.edit("c", AnswerDraft("Wrong item")))
        assertEquals(first, first.move(-1))
        assertNull(first.move(3).response())
        val second = first.move(1).edit("b", AnswerDraft(skipped = true))
        val last = second.move(2).edit("c", AnswerDraft(" Round "))
        assertTrue(last.complete)
        assertNull(last.response())
        val review = last.move(3)
        val result = requireNotNull(review.response())
        assertEquals(listOf("a", "b", "c"), result.answers.map { it.id })
        assertEquals(listOf("Blue", null, "Round"), result.answers.map { it.answer })
        assertNull(
            review
                .move(0)
                .edit("a", AnswerDraft(" "))
                .move(3)
                .response(),
        )
        assertNull(
            review
                .move(1)
                .edit("b", AnswerDraft("x".repeat(4001)))
                .move(3)
                .response(),
        )
    }

    @Test
    fun followsVoiceToFirstPendingQuestionUntilManualNavigation() {
        val spoken = listOf(items[0].copy(draft = "Red"), items[1].copy(skipped = true), items[2])
        val current = requireNotNull(empty.sync(request.copy(items = spoken)))
        assertEquals(2, current.index)
        val done = request.copy(items = spoken.dropLast(1) + items[2].copy(draft = "Square"))
        assertTrue(requireNotNull(current.sync(done)).reviewing)
        val edited =
            current
                .move(0)
                .edit("a", AnswerDraft(""))
                .move(1)
                .edit("b", AnswerDraft("Small"))
        val merged = requireNotNull(edited.sync(done))
        assertEquals(1, merged.index)
        assertEquals("", merged.answer(items[0]).text)
        assertFalse(merged.complete)
        val restored = merged.move(0).edit("a", null).move(3)
        assertEquals(listOf("Red", "Small", "Square"), requireNotNull(restored.response()).answers.map { it.answer })
    }

    @Test
    fun matchingTypedAnswersAndSkippedEditsDoNotConflictWithSpokenDrafts() {
        val incoming = request.copy(items = listOf(items[0].copy(draft = "Blue"), items[1].copy(skipped = true), items[2]))
        val merged = requireNotNull(empty.sync(incoming))
        val local =
            merged
                .move(0)
                .edit("a", AnswerDraft(" Blue "))
                .move(1)
                .edit("b", AnswerDraft("Before skipping", skipped = true))

        assertFalse(local.items.any(local::differsFromVoice))
        val changed = local.move(0).edit("a", AnswerDraft("Red"))
        assertTrue(changed.differsFromVoice(changed.items.first()))
        assertTrue(changed.move(1).edit("b", AnswerDraft()).differsFromVoice(changed.items[1]))
    }

    @Test
    fun aChangedPromptCannotReuseTheAnswerToAnEarlierQuestion() {
        val draft = empty.edit("a", AnswerDraft("Blue"))
        val changedText = items.toMutableList().also { it[0] = it[0].copy(text = "Name?") }
        val changedOptions = items.toMutableList().also { it[0] = it[0].copy(options = listOf("Red", "Green")) }

        for (next in listOf(request.copy(id = "next"), request.copy(items = changedText), request.copy(items = changedOptions))) {
            val updated = requireNotNull(draft.sync(next))
            assertEquals(next.id, updated.groupId)
            assertNull(updated.saved())
            assertFalse(updated.complete)
        }
    }

    @Test
    fun locksSubmissionToTheVisibleGroupAndPairing() {
        val active = WorkbenchState(access = access).withSession(task, Checkout.CURRENT)
        val editing = active.copy(questionDrafts = empty.edit("a", AnswerDraft("Blue")).move(1))
        val next = editing.withSession(task.copy(version = 3), Checkout.CURRENT)
        assertEquals(editing.questionDrafts, next.questionDrafts)
        val replaced = next.withSession(task.copy(question = request.copy(id = "different"), version = 4), Checkout.CURRENT)
        assertEquals("", requireNotNull(replaced.questionDrafts).answer(items[0]).text)
        assertNull(next.withSession(task.copy(version = 4, question = null), Checkout.CURRENT).questionDrafts)
        val revoked = editing.withAccess(access.copy(groupedQuestions = false))
        assertNull(revoked.questionDrafts)
        assertFalse(revoked.canAnswer)
        val malformed = task.copy(question = request.copy(items = emptyList()))
        assertFalse(WorkbenchState(access = access).withSession(malformed, Checkout.CURRENT).canAnswer)
    }
}
