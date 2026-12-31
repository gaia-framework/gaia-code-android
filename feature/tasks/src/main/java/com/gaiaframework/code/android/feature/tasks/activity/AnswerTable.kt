package com.gaiaframework.code.android.feature.tasks.activity

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.node.Code
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as MarkdownText

/** Validate the displayed number as well as the destination. Unsupported links remain readable source. */
internal fun Link.pullRequestLink(verified: Set<String>): AnswerPart? {
    if (destination !in verified) return null
    val label = (firstChild as? MarkdownText)?.literal ?: return null
    if (firstChild !== lastChild) return null
    val number = "#" + destination.substringAfterLast('/')
    val repository = destination.removePrefix("https://github.com/").substringBefore("/pull/")
    if (label != number && label != "PR $number" && label != "$repository $number") return null
    return AnswerPart(label, link = destination)
}

private fun Node.children() = generateSequence(firstChild) { it.next }

private fun Node.cell(verified: Set<String>): AnswerPart? {
    val child = firstChild ?: return AnswerPart("")
    if (child !== lastChild) return null
    return when (child) {
        is MarkdownText -> AnswerPart(child.literal)
        is Code -> AnswerPart(child.literal, code = true)
        is StrongEmphasis ->
            (child.firstChild as? MarkdownText)
                ?.takeIf { it === child.lastChild }
                ?.let { AnswerPart(it.literal, strong = true) }
        is Link -> child.pullRequestLink(verified)
        else -> null
    }
}

/** Bound the eager layout. Keep complex or unsupported tables as original Markdown. */
internal fun TableBlock.answerTable(verified: Set<String>): AnswerPart? {
    val rows = mutableListOf<List<AnswerPart>>()
    for (row in children().flatMap { it.children() }) {
        val cells = mutableListOf<AnswerPart>()
        for (cell in row.children()) {
            if (cells.size >= 6) return null
            val part = cell.cell(verified) ?: return null
            if (part.text.length > 140) return null
            cells += part
        }
        if (cells.isEmpty() || rows.size >= 33) return null
        rows += cells
    }
    if (rows.size < 2) return null
    return AnswerPart("", block = true, table = rows)
}

@Composable
internal fun AnswerTable(rows: List<List<AnswerPart>>) {
    val colors = MaterialTheme.colorScheme
    val accent = SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline)
    Surface(
        modifier = Modifier.padding(vertical = 8.dp),
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerLow,
    ) {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            rows.forEachIndexed { index, row ->
                val header = index == 0
                val style = if (header) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium
                Row(
                    Modifier.background(if (header) colors.surfaceContainerHighest else Color.Transparent).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    row.forEachIndexed { column, cell ->
                        val label =
                            buildAnnotatedString {
                                if (cell.link != null) {
                                    withLink(LinkAnnotation.Url(cell.link, TextLinkStyles(accent))) { append(cell.text) }
                                } else {
                                    append(cell.text)
                                }
                            }
                        val width = if (column == 0) 144.dp else 110.dp
                        Text(label, Modifier.width(width).padding(10.dp), style = style)
                    }
                }
            }
        }
    }
}
