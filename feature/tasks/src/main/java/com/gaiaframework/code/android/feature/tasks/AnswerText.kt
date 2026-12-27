package com.gaiaframework.code.android.feature.tasks

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.CopyText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.commonmark.node.Code
import org.commonmark.node.Document
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Node
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser

internal data class AnswerPart(
    val text: String,
    val code: Boolean = false,
    val block: Boolean = false,
)

private val codeParser by lazy {
    Parser.builder().includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES).build()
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

// Preserve all prose and ignore HTML, links and images. Only code notation changes in the view.
// Use source offsets so a repeated string or an escaped delimiter cannot target the wrong text.
internal fun answerParts(source: String): List<AnswerPart> {
    if ('`' !in source && "~~~" !in source) return listOf(AnswerPart(source))
    val result = mutableListOf<AnswerPart>()
    val document = codeParser.parse(source)
    var cursor = 0
    var node: Node? = document.firstChild

    while (node != null) {
        val part =
            when {
                node is Code -> AnswerPart(node.literal, code = true)
                node is FencedCodeBlock -> node.sourceBody(source)?.let { AnswerPart(it, code = true, block = true) }
                else -> null
            }

        if (part != null && node.sourceSpans.isNotEmpty()) {
            val start = node.sourceSpans.first().inputIndex
            val last = node.sourceSpans.last()
            if (cursor < start) result += AnswerPart(source.substring(cursor, start))
            result += part
            cursor = last.inputIndex + last.length
        }

        if (node.firstChild != null) {
            node = node.firstChild
        } else {
            while (node != null && node.next == null) node = node.parent
            node = node?.next
        }
    }

    if (cursor < source.length) result += AnswerPart(source.substring(cursor))
    return result
}

@Composable
internal fun AnswerText(
    source: String,
    style: TextStyle,
) {
    if ('`' !in source && "~~~" !in source) {
        Text(source, style = style)
        return
    }
    val plain = remember(source) { listOf(AnswerPart(source)) }
    var parts by remember(source) { mutableStateOf(plain) }
    LaunchedEffect(source) {
        parts = withContext(Dispatchers.Default) { runCatching { answerParts(source) }.getOrDefault(plain) }
    }
    val background = MaterialTheme.colorScheme.surfaceContainerHigh
    val inline = SpanStyle(fontFamily = FontFamily.Monospace, background = background)
    Column {
        var start = 0
        for (end in 0..parts.size) {
            if (end < parts.size && !parts[end].block) continue
            if (end > start) {
                val prose =
                    buildAnnotatedString {
                        for (i in start until end) {
                            val part = parts[i]
                            if (part.code) {
                                withStyle(inline) { append(part.text) }
                            } else {
                                var text = part.text
                                if (i == start && start > 0) text = text.trimStart('\r', '\n')
                                if (i == end - 1 && end < parts.size) text = text.trimEnd('\r', '\n')
                                append(text)
                            }
                        }
                    }
                if (prose.isNotEmpty()) Text(prose, style = style)
            }
            if (end < parts.size) CodeSample(parts[end].text)
            start = end + 1
        }
    }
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
