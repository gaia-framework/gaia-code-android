package com.gaiaframework.code.android.feature.tasks

import org.junit.Assert.assertEquals
import org.junit.Test

class AnswerTextTest {
    @Test fun multilineFencesAndInlineCodeAreRecognizedWithoutChangingTheCode() {
        val input = "Read `hello.js`\r\n\r\n```js\r\nconsole.log('ready');\r\n```\r\nNo edits."
        val pieces = answerParts(input)

        assertEquals(listOf("Read ", "hello.js", "\r\n\r\n", "console.log('ready');", "\r\nNo edits."), pieces.map { it.text })
        assertEquals(listOf(false, true, false, true, false), pieces.map { it.code })
        assertEquals("console.log('ready');", pieces.single { it.block }.text)
    }

    @Test fun incompleteFencesAndEscapedCodeRemainLiteral() {
        for (source in listOf("plain", "```kt\nprintln(1)", "literal \\`", "<a href=\"#\">sample</a>")) {
            assertEquals(listOf(AnswerPart(source)), answerParts(source))
        }
    }
}
