package com.gaiaframework.code.android.feature.tasks.activity

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.CopyText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.Code
import org.commonmark.node.Document
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Heading
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.StrongEmphasis
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser

internal data class AnswerPart(
    val text: String,
    val code: Boolean = false,
    val block: Boolean = false,
    val strong: Boolean = false,
    val link: String? = null,
    val table: List<List<AnswerPart>>? = null,
)

private val answerParser by lazy {
    Parser
        .builder()
        .extensions(listOf(TablesExtension.create()))
        .includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES)
        .build()
}

// CommonMark's literal normalizes newlines and strips indentation. Display and copy the
// original body instead, omitting only the line break that introduces the closing fence.
private fun FencedCodeBlock.sourceBody(source: String): String? {
    if (parent !is Document || closingFenceLength == null || sourceSpans.size < 2) return null

    val opening = sourceSpans.first()
    val ending = sourceSpans.last()
    var start = opening.inputIndex + opening.length
    var end = ending.inputIndex
    if (start >= end || end > source.length) return null

    if (source[start] == '\r') start++
    if (start < end && source[start] == '\n') start++
    if (end > start && source[end - 1] == '\n') end--
    if (end > start && source[end - 1] == '\r') end--

    return source.substring(start, end)
}

private fun String.hasAnswerMarkup() = '`' in this || "~~~" in this || "**" in this || "__" in this || "](" in this || '|' in this

// Render simple labels such as **Scope:**. Keep complex or multiline emphasis intact
// instead of flattening nested code, links or other markup into a partial label.
private fun StrongEmphasis.label(source: String): AnswerPart? {
    if (parent !is Paragraph && parent !is Heading) return null
    val text = firstChild as? org.commonmark.node.Text ?: return null
    if (text !== lastChild) return null

    val span = sourceSpans.singleOrNull() ?: return null
    val start = span.inputIndex
    val end = start + span.length
    if (span.length <= 4 || start < 0 || end > source.length) return null

    val marker = source.substring(start, start + 2)
    if ((marker != "**" && marker != "__") || !source.startsWith(marker, end - 2)) return null
    return AnswerPart(source.substring(start + 2, end - 2), strong = true)
}

private fun Node.nextAnswerNode(): Node? {
    if (this !is StrongEmphasis && this !is TableBlock && firstChild != null) return firstChild
    var ancestor: Node? = this
    while (ancestor != null && ancestor.next == null) ancestor = ancestor.parent
    return ancestor?.next
}

private fun Node.answerPart(
    source: String,
    pullRequests: Set<String>,
): AnswerPart? =
    when {
        this is Code -> AnswerPart(literal, code = true)
        this is FencedCodeBlock -> sourceBody(source)?.let { AnswerPart(it, code = true, block = true) }
        this is StrongEmphasis -> label(source)
        this is Link && parent is Paragraph -> pullRequestLink(pullRequests)
        this is TableBlock && parent is Document -> answerTable(pullRequests)
        else -> null
    }

// Use source offsets so a repeated string or an escaped delimiter cannot target the wrong text.
internal fun answerParts(
    source: String,
    pullRequests: Set<String> = emptySet(),
): List<AnswerPart> {
    if (!source.hasAnswerMarkup()) return listOf(AnswerPart(source))
    val result = mutableListOf<AnswerPart>()
    val document = answerParser.parse(source)
    var cursor = 0
    var node: Node? = document.firstChild

    while (node != null) {
        val part = node.answerPart(source, pullRequests)
        if (part != null && node.sourceSpans.isNotEmpty()) {
            val start = node.sourceSpans.first().inputIndex
            val last = node.sourceSpans.last()
            if (cursor < start) {
                val prefix = source.substring(cursor, start)
                val bullet = part.link != null && prefix.endsWith("- ") && (start == 2 || source[start - 3] == '\n')
                result += AnswerPart(if (bullet) prefix.dropLast(2) + "• " else prefix)
            }
            result += part
            cursor = last.inputIndex + last.length
        }

        node = node.nextAnswerNode()
    }

    if (cursor < source.length) result += AnswerPart(source.substring(cursor))
    return result
}

@Composable
internal fun AnswerText(
    source: String,
    style: TextStyle,
    pullRequests: Set<String> = emptySet(),
) {
    if (!source.hasAnswerMarkup()) {
        Prose(AnnotatedString(source), style)
        return
    }
    val plain = remember(source) { listOf(AnswerPart(source)) }
    var parts by remember(source, pullRequests) { mutableStateOf(plain) }
    LaunchedEffect(source, pullRequests) {
        parts = withContext(Dispatchers.Default) { runCatching { answerParts(source, pullRequests) }.getOrDefault(plain) }
    }
    val background = MaterialTheme.colorScheme.surfaceContainerHigh
    val inline = SpanStyle(fontFamily = FontFamily.Monospace, background = background)
    val strong = SpanStyle(fontWeight = FontWeight.Bold)
    Column {
        var start = 0
        for (end in 0..parts.size) {
            if (end < parts.size && !parts[end].block) continue
            if (end > start) {
                val prose = parts.prose(start, end, inline, strong, MaterialTheme.colorScheme.primary)
                if (prose.isNotEmpty()) Prose(prose, style)
            }
            if (end < parts.size) {
                val part = parts[end]
                if (part.table != null) AnswerTable(part.table) else CodeSample(part.text)
            }
            start = end + 1
        }
    }
}

private val paragraphBreak = Regex("\\r?\\n[ \\t]*\\r?\\n")

/** Preserve inline annotations and single line breaks. Keep very long answers in one selectable text layout. */
internal fun AnnotatedString.paragraphs(): List<AnnotatedString> {
    val breaks = paragraphBreak.findAll(text).take(100).toList()
    if (breaks.isEmpty() || breaks.size == 100) return listOf(this)
    return buildList {
        var start = 0
        for (separator in breaks) {
            val end = separator.range.first
            if (start < end) add(this@paragraphs.subSequence(start, end))
            start = separator.range.last + 1
            while (start < this@paragraphs.length && this@paragraphs[start] in "\r\n") start++
        }
        if (start < this@paragraphs.length) add(this@paragraphs.subSequence(start, this@paragraphs.length))
    }
}

@Composable
private fun Prose(
    text: AnnotatedString,
    style: TextStyle,
) {
    val paragraphs = remember(text) { text.paragraphs() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        paragraphs.forEach { Text(it, style = style) }
    }
}

private fun List<AnswerPart>.prose(
    start: Int,
    end: Int,
    inline: SpanStyle,
    strong: SpanStyle,
    accent: Color,
) = buildAnnotatedString {
    for (i in start until end) {
        val part = this@prose[i]
        when {
            part.code -> withStyle(inline) { append(part.text) }
            part.link != null -> {
                val link = SpanStyle(color = accent, textDecoration = TextDecoration.Underline)
                withLink(LinkAnnotation.Url(part.link, TextLinkStyles(link))) { append(part.text) }
            }
            part.strong -> withStyle(strong) { append(part.text) }
            else -> append(part.betweenBlocks(i == start && start > 0, i == end - 1 && end < this@prose.size))
        }
    }
}

private fun AnswerPart.betweenBlocks(
    afterBlock: Boolean,
    beforeBlock: Boolean,
): String {
    val content = if (afterBlock) text.trimStart('\r', '\n') else text
    return if (beforeBlock) content.trimEnd('\r', '\n') else content
}

@Composable
private fun CodeSample(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(Modifier.fillMaxWidth()) {
            Text(
                text,
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(12.dp),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            )

            if (text.isNotEmpty()) CopyText("Copy code", text, "Code copied")
        }
    }
}
