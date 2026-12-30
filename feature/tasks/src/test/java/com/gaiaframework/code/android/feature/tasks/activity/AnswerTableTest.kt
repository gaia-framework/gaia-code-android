package com.gaiaframework.code.android.feature.tasks.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerTableTest {
    private val url = "https://github.com/studio/calendar/pull/24"
    private val item = "[studio/calendar #24]($url)"

    @Test
    fun bulletLinksMatchTheActualTaskPullRequest() {
        val parts = answerParts("Opened drafts\n\n- $item", setOf(url))
        assertEquals("Opened drafts\n\n• ", parts.first().text)
        assertEquals(AnswerPart("studio/calendar #24", link = url), parts.last())
        listOf("[#9]($url)", "[else/calendar #24]($url)", "[$url]($url#unsafe)", "`$item`").forEach { source ->
            assertTrue(answerParts(source, setOf(url)).all { it.link == null })
        }
        assertEquals(listOf(AnswerPart(item)), answerParts(item))
    }

    @Test
    fun simpleTablesRenderOnceAndUnsupportedLinksStayAsSource() {
        val source = "| Repository | PR | State |\n| --- | --- | --- |\n| Mobile | [#24]($url) | Draft |"
        val block = answerParts(source, setOf(url)).single()
        assertTrue(block.block)
        val rows = requireNotNull(block.table)
        assertEquals(2, rows.size)
        assertEquals(AnswerPart("#24", link = url), rows[1][1])
        assertEquals("Draft", rows[1][2].text)
        assertNull(answerParts(source).single().table)
        assertEquals(source, answerParts(source).single().text)
    }
}
