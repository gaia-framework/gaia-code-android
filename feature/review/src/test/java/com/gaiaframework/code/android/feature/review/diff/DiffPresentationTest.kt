package com.gaiaframework.code.android.feature.review.diff

import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.patches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiffPresentationTest {
    private val patch =
        CodeReview(
            "sample",
            """diff --git a/demo.kt b/demo.kt
@@ -3,4 +3,5 @@
-import test.one
-val a=1
-val oldCount = 24
+import test.two
+val a = 1
+val newCount = 24
+return a
 same
@@ -49 +50 @@
-before
+after""",
        ).patches().single()

    @Test fun unifiedNumbersFollowTheNewFileExceptForDeletions() {
        val column = patch.present(DiffOptions()).columns().single()
        assertEquals(listOf(null, null, 3, 4, 5, 3, 4, 5, 6, 7, null, 49, 50), column.numbers)
        assertEquals(6, column.cells[9]?.line?.old)
        assertEquals(" same", column.cells[9]?.line?.text)
    }

    @Test fun splitColumnsKeepEachSideAndAlignUnpairedLines() {
        val (before, after) = patch.present(DiffOptions(split = true)).columns()
        assertEquals(listOf(null, null, 3, 4, 5, null, 6, null, 49), before.numbers)
        assertEquals(listOf(null, null, 3, 4, 5, 6, 7, null, 50), after.numbers)
    }

    @Test fun activityCapturesKeepHunkNumbersAndUnknownHeaders() {
        val body = "@@ -2 +2 @@\n-old\n+new"
        val header = "=".repeat(67) + "\n--- a/item.kt\n+++ b/item.kt\n"
        val file = activityPatches(header + body, "item.kt").single()
        assertEquals(listOf("@@ -2 +2 @@", "-old", "+new"), file.lines.map { it.text })
        assertEquals(2, file.lines[1].old)
        assertEquals(2, file.lines[2].new)
        val other = activityPatches(header + body, "different.kt").single()
        assertEquals("+++ b/item.kt", other.lines[2].text)
    }

    @Test fun pairedRowsKeepNativeNumbersAndHeaderBoundaries() {
        val view = patch.present(DiffOptions(split = true))
        assertTrue(view.split)
        assertEquals(0, view.hidden)
        assertEquals(listOf(null, null, 3, 4, 5, null, 6, null, 49), view.rows.map { it.left?.line?.old })
        assertEquals(listOf(null, null, 3, 4, 5, 6, 7, null, 50), view.rows.map { it.right?.line?.new })
        assertNull(view.rows[5].left)
        val before = checkNotNull(view.rows[4].left)
        assertEquals("oldCount", before.line.text.substring(checkNotNull(before.highlight)))
    }

    @Test fun filteringIsOnlyAPresentationAndDoesNotShiftComments() {
        val view = patch.present(DiffOptions(imports = true, whitespace = true))
        assertEquals(4, view.hidden)
        assertEquals(
            listOf("-val oldCount = 24", "+val newCount = 24", "+return a"),
            view.rows
                .drop(2)
                .take(3)
                .map { it.left?.line?.text },
        )
        assertEquals(5, view.rows.firstNotNullOf { it.left?.line?.new })
        assertEquals(patch.lines, patch.present(DiffOptions()).rows.map { it.left?.line })
        assertTrue(patch.present(DiffOptions(words = false)).rows.all { it.left?.highlight == null })
    }

    @Test fun oneSidedFileAndMetadataNeverAcquireEmptyColumns() {
        val addition = CodeReview("r", "@@ -0,0 +1,2 @@\n+import sample\n+line\n\\ No newline at end of file").patches().single()
        val view = addition.present(DiffOptions(split = true, imports = true))
        assertFalse(view.split)
        assertEquals(1, view.hidden)
        assertEquals(
            2,
            view.rows[1]
                .left
                ?.line
                ?.new,
        )
        assertEquals(
            "\\ No newline at end of file",
            view.rows
                .last()
                .left
                ?.line
                ?.text,
        )
    }

    @Test fun avoidsSpuriousHighlightsForEqualHugeOrInsertedWords() {
        assertNull(changedWords("abc", "abc"))
        assertNull(changedWords("abc", "abcdef"))
        assertNull(changedWords("a".repeat(4097), "b"))
        assertEquals(0..2, changedWords("123", "120"))
        assertEquals(1..2, changedWords("a🙂b", "a😄b"))
    }
}
