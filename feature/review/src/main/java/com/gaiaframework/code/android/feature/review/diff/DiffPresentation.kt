package com.gaiaframework.code.android.feature.review.diff

import com.gaiaframework.code.FilePatch
import com.gaiaframework.code.PatchLine

data class DiffOptions(
    val split: Boolean = false,
    val wrap: Boolean = false,
    val words: Boolean = true,
    val whitespace: Boolean = false,
    val imports: Boolean = false,
) {
    val filtered get() = imports || whitespace
}

internal data class DiffCell(
    val line: PatchLine,
    val highlight: IntRange? = null,
)

internal data class DiffRow(
    val left: DiffCell?,
    val right: DiffCell? = null,
)

internal data class DiffPresentation(
    val split: Boolean,
    val rows: List<DiffRow>,
    val hidden: Int,
)

internal data class DiffColumn(
    val cells: List<DiffCell?>,
    val numbers: List<Int?>,
)

/** One gutter per pane. A unified row points into the new file unless the line was deleted. */
internal fun DiffPresentation.columns(): List<DiffColumn> {
    val left = rows.map { it.left }
    if (!split) {
        return listOf(DiffColumn(left, left.map { it?.line?.let { line -> line.new ?: line.old } }))
    }
    val right = rows.map { it.right }
    return listOf(DiffColumn(left, left.map { it?.line?.old }), DiffColumn(right, right.map { it?.line?.new }))
}

private val importLine = Regex("""^\s*(?:import\s+|from\s+\S+\s+import\s+|using\s+[A-Za-z_][\w.]*\s*;|#\s*include\s*[<"])""")

private fun String.tokenPoint(index: Int) = getOrNull(index)?.let { it.isLetterOrDigit() || it == '_' } == true

/** Highlight only the changed span, expanded to the containing identifiers. */
internal fun changedWords(
    text: String,
    partner: String,
): IntRange? {
    if (text.length > 4096 || partner.length > 4096) return null
    var start = text.commonPrefixWith(partner).length
    val suffix = minOf(text.commonSuffixWith(partner).length, text.length - start, partner.length - start)
    var end = text.length - suffix
    if (start == end) return null
    while (start > 0 && text.tokenPoint(start) && text.tokenPoint(start - 1)) start--
    while (end < text.length && text.tokenPoint(end) && text.tokenPoint(end - 1)) end++
    return start until end
}

private val PatchLine.code get() = text.drop(1).replace("\t", "    ")
private val PatchLine.deletion get() = old != null && new == null
private val PatchLine.addition get() = old == null && new != null

/** Keep original Git line numbers, signs and ordering. Only contiguous -/+ blocks
 * can form pairs. Never pair across headers, context or no-newline markers. */
internal fun FilePatch.present(options: DiffOptions): DiffPresentation {
    val split = options.split && lines.any { it.old != null } && lines.any { it.new != null }
    return DiffRows(options, split).build(lines)
}

private class DiffRows(
    private val options: DiffOptions,
    private val split: Boolean,
) {
    private val rows = mutableListOf<DiffRow>()
    private var hidden = 0

    private fun cell(
        line: PatchLine?,
        partner: PatchLine? = null,
    ): DiffCell? {
        if (line == null) return null
        if (line.old == null && line.new == null) return DiffCell(line)
        if (options.imports &&
            importLine.containsMatchIn(line.code) ||
            options.whitespace &&
            partner != null &&
            line.code.filterNot(Char::isWhitespace) == partner.code.filterNot(Char::isWhitespace)
        ) {
            hidden++
            return null
        }
        val words = if (options.words && partner != null) changedWords(line.code, partner.code) else null
        return DiffCell(line, words?.let { it.first + 1..it.last + 1 })
    }

    fun build(lines: List<PatchLine>): DiffPresentation {
        var index = 0
        while (index < lines.size) {
            val current = lines[index]
            if (!current.deletion && !current.addition) {
                cell(current)?.let { rows += DiffRow(it, it.takeIf { split }) }
                index++
                continue
            }
            val start = index
            while (index < lines.size && lines[index].deletion) index++
            val middle = index
            while (index < lines.size && lines[index].addition) index++
            val removed = lines.subList(start, middle)
            val added = lines.subList(middle, index)
            appendChanges(removed, added)
        }
        return DiffPresentation(split, rows, hidden)
    }

    private fun appendChanges(
        removed: List<PatchLine>,
        added: List<PatchLine>,
    ) {
        val following = mutableListOf<DiffRow>()
        repeat(maxOf(added.size, removed.size)) { offset ->
            val before = removed.getOrNull(offset)
            val after = added.getOrNull(offset)
            val left = cell(before, after)
            val right = cell(after, before)
            if (split) {
                if (left != null || right != null) rows += DiffRow(left, right)
            } else {
                if (left != null) rows += DiffRow(left)
                if (right != null) following += DiffRow(right)
            }
        }
        rows += following
    }
}
