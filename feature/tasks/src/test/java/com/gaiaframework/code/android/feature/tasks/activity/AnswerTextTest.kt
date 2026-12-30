package com.gaiaframework.code.android.feature.tasks.activity

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import org.junit.Assert.assertEquals
import org.junit.Test

class AnswerTextTest {
    @Test
    fun paragraphsPreserveSoftBreaksAndVerifiedLinkAnnotations() {
        val url = "https://github.com/example/demo/pull/3"
        val text =
            buildAnnotatedString {
                append("Updated\nchecks\r\n\r\n\n")
                withLink(LinkAnnotation.Url(url)) { append("Demo #3") }
            }
        val blocks = text.paragraphs()
        assertEquals(listOf("Updated\nchecks", "Demo #3"), blocks.map { it.text })
        val links = blocks.last().getLinkAnnotations(0, 7)
        assertEquals(LinkAnnotation.Url(url), links.single().item)
        val large = AnnotatedString("a\n\n".repeat(500))
        assertEquals(listOf(large), large.paragraphs())
    }

    @Test
    fun repeatedStrongLabelsAndUnicodeKeepTheirOwnPositions() {
        val input = "- **Scope:** Saved\r\n- __Files:__ 草稿\r\n- **Scope:** Reviewed"

        assertEquals(
            listOf(
                AnswerPart("- "),
                AnswerPart("Scope:", strong = true),
                AnswerPart(" Saved\r\n- "),
                AnswerPart("Files:", strong = true),
                AnswerPart(" 草稿\r\n- "),
                AnswerPart("Scope:", strong = true),
                AnswerPart(" Reviewed"),
            ),
            answerParts(input),
        )
    }

    @Test
    fun strongLabelsNeverRewriteCodeOrItsCopyPayload() {
        val code = "  **Scope:**\r\n\t__filename__  "
        val input = "**Scope:** `**Scope:**`\r\n\r\n~~~md\r\n$code\r\n~~~"
        val parts = answerParts(input)

        assertEquals("Scope:", parts.single { it.strong }.text)
        assertEquals("**Scope:**", parts.single { it.code && !it.block }.text)
        assertEquals(code, parts.single { it.block }.text)
    }

    @Test
    fun unsupportedOrEscapedEmphasisKeepsTheExactSource() {
        val examples =
            listOf(
                "**unfinished",
                "file__name__suffix",
                "\\*\\*literal\\*\\*",
                "**one\r\ntwo**",
                "[**link**](https://example.com)",
                "**Read `sample.kt` and *report***",
                "**See [the docs](docs.md)**",
                "***nested***",
            )
        for (source in examples) {
            assertEquals(listOf(AnswerPart(source)), answerParts(source))
        }
    }

    @Test
    fun multilineFencesAndInlineCodeAreRecognizedWithoutChangingTheCode() {
        val input = "Read `hello.js`\r\n\r\n```js\r\nconsole.log('ready');\r\n```\r\nNo edits."
        val pieces = answerParts(input)

        assertEquals(listOf("Read ", "hello.js", "\r\n\r\n", "console.log('ready');", "\r\nNo edits."), pieces.map { it.text })
        assertEquals(listOf(false, true, false, true, false), pieces.map { it.code })
        assertEquals("console.log('ready');", pieces.single { it.block }.text)
    }

    @Test
    fun fencedCopyKeepsSourceWhitespaceAndOnlyExcludesOneBoundaryNewline() {
        val first = "   val title = \"草稿\"  \r\n\tprint(title)\r\n"
        val second = "npm run check"
        val input = "  ~~~kt\r\n$first\r\n  ~~~\r\nUse this next\n```sh\n$second\n```\n```sh\npartial"
        val parts = answerParts(input)

        assertEquals(listOf(first, second), parts.filter { it.block }.map { it.text })
        assertEquals("\n```sh\npartial", parts.last().text)
    }

    @Test
    fun emptyAndNestedDelimitersUseTheActualClosingFence() {
        val code = "\n```sh\necho okay\n```"
        val input = "````md\n$code\n````\n~~~\n~~~"

        assertEquals(listOf(code, ""), answerParts(input).filter { it.block }.map { it.text })
    }

    @Test
    fun incompleteFencesAndEscapedCodeRemainLiteral() {
        for (source in listOf("plain", "```kt\nprintln(1)", "literal \\`", "<a href=\"#\">sample</a>")) {
            assertEquals(listOf(AnswerPart(source)), answerParts(source))
        }
    }
}
