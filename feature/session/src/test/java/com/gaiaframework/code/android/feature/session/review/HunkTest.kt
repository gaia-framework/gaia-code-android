package com.gaiaframework.code.android.feature.session.review

import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeFile
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTarget
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.patches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HunkTest {
    private val patch = """diff --git a/file b/file
index 0..1 100644
--- a/file
+++ b/file
@@ -1 +1 @@
-red
+blue
@@ -8,0 +9,2 @@ fun main()
+second
+third"""
    private val review = CodeReview("scope", patch, base = "tree", files = listOf(CodeFile("file", "M")))
    private val session =
        CodeSession("a", "A", "repo", "main", "pc", "one", "review", 2, "now", review = review.copy(revision = "branch"), targetId = "pc")
    private val caps =
        CodeCapabilities(
            enabled = true,
            version = 1,
            canReview = true,
            reviewScopes = true,
            interactive = true,
            actions = setOf("stageHunk", "unstageHunk"),
            targets = listOf(CodeTarget("pc", "repo", "main", "lab", interactive = true)),
        )
    private val state =
        WorkbenchState(access = caps, selected = session, panel = Panel.CHANGES, scope = ReviewScope.UNSTAGED, diff = review)

    private fun WorkbenchState.parts(): List<ReviewHunk> {
        val file = checkNotNull(diff).patches().single()
        return hunks(file.copy(lines = file.displayLines()))
    }

    @Test fun selectorBindsExactComparisonAndPreservesAllCodeLines() {
        val parts = state.parts()
        assertEquals(review.patches().single().displayLines(), parts.flatMap { it.patch.lines })
        assertEquals("tree:scope:@@ -1 +1 @@", parts.first().selection.selector)
        val selection = parts.last().selection
        assertEquals("tree:scope:@@ -8,0 +9,2 @@", selection.selector)
        assertTrue(state.matches(selection))
        val index = state.copy(scope = ReviewScope.STAGED)
        assertTrue(index.matches(selection.copy(stage = false)))
        assertFalse(index.matches(selection))
        assertFalse(state.matches(selection.copy(path = "other")))
        assertFalse(state.copy(diff = review.copy(base = "new")).matches(selection))
        assertFalse(state.copy(diff = review.copy(revision = "new")).matches(selection))
    }

    @Test fun rejectsUnverifiedOrIncompleteEvidenceAndUnsupportedActions() {
        listOf(
            state.copy(scope = ReviewScope.BRANCH),
            state.copy(checkout = Checkout.OFFLINE),
            state.copy(access = caps.copy(actions = setOf("stage"))),
            state.copy(access = caps.copy(interactive = false)),
            state.copy(diff = review.copy(truncated = true)),
            state.copy(diff = review.copy(base = null)),
            state.copy(diff = review.copy(files = listOf(CodeFile("file", "A")))),
            state.copy(diff = review.copy(diff = patch.replace("index ", "old mode "))),
            state.copy(diff = review.copy(diff = patch.replace("blue", "b\uFFFDue"))),
            state.copy(diff = review.copy(diff = patch.replace("@@ -8,0 +9,2 @@", "@@ -1 +1 @@"))),
        ).forEach { assertTrue(it.parts().isEmpty()) }
    }
}
