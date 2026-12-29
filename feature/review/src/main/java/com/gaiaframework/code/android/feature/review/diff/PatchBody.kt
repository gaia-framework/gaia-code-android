package com.gaiaframework.code.android.feature.review.diff

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.FilePatch
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.patches

internal fun activityPatches(
    diff: String,
    path: String?,
): List<FilePatch> =
    CodeReview("", diff).patches().map { patch ->
        // The single-file capture may have a unified header without Git's diff --git line.
        val lines = patch.displayLines()
        val redundant =
            path != null &&
                lines.size > 3 &&
                lines[0].text == "=".repeat(67) &&
                lines[1].text in setOf("--- a/$path", "--- /dev/null") &&
                lines[2].text == "+++ b/$path" &&
                lines[3].text.startsWith("@@ ")
        patch.copy(lines = if (redundant) lines.drop(3) else lines)
    }

/** Read-only tool capture. Bound text layout work for very long diffs without losing original line numbers. */
@Composable fun InlinePatch(
    diff: String,
    path: String?,
) {
    val patches = remember(diff, path) { activityPatches(diff, path) }
    val viewer = Modifier.heightIn(max = 344.dp)
    val options = DiffOptions(wrap = true)
    val small = patches.singleOrNull()?.takeIf { it.lines.size <= 160 }
    if (small != null) {
        Column(viewer.verticalScroll(rememberScrollState())) { PatchBody(small, options) }
    } else {
        val chunks = remember(patches) { patches.map { patch -> patch.lines.chunked(160).map { patch.copy(lines = it) } } }
        LazyColumn(viewer) {
            chunks.forEachIndexed { index, parts ->
                if (patches.size > 1) item { Caption(patches[index].header) }
                items(parts) { PatchBody(it, options) }
            }
        }
    }
}

private data class Half(
    val cells: List<DiffCell?>,
    val numbers: List<List<Int?>>,
)

private fun DiffPresentation.halves(): List<Half> {
    val left = rows.map { it.left }
    val before = left.map { it?.line?.old }
    if (split) {
        val right = rows.map { it.right }
        return listOf(Half(left, listOf(before)), Half(right, listOf(right.map { it?.line?.new })))
    }
    val after = left.map { it?.line?.new }
    return listOf(Half(left, listOf(before, after).filter { column -> column.any { it != null } }))
}

private fun DiffCell?.value() =
    this
        ?.line
        ?.text
        ?.replace("\t", "    ")
        .orEmpty()

/** Measure whole columns together, rather than composing thousands of Text nodes.
 * Blank continuations keep the gutter and both halves aligned after wrapping.
 */
private fun Half.rowHeights(
    width: Int,
    style: TextStyle,
    measurer: TextMeasurer,
): IntArray {
    val heights = IntArray(cells.size) { 1 }
    if (width <= 0) return heights
    val text = cells.joinToString("\n") { it.value() }
    val layout = measurer.measure(text, style, constraints = Constraints(maxWidth = width))
    var offset = 0
    cells.forEachIndexed { index, cell ->
        val end = offset + cell.value().length
        heights[index] = 1 + layout.getLineForOffset(end) - layout.getLineForOffset(offset)
        offset = end + 1
    }
    return heights
}

private fun Half.code(
    colors: ColorScheme,
    heights: IntArray,
    wrapped: IntArray,
) = buildAnnotatedString {
    val added = if (colors.surface.luminance() < 0.4f) Color(0xFF91E8B4) else Color(0xFF006835)
    cells.forEachIndexed { index, cell ->
        if (index > 0) append('\n')
        val start = length
        append(cell.value())
        val line = cell?.line
        val color =
            when {
                line?.new != null && line.old == null -> added
                line?.old != null && line.new == null -> colors.error
                else -> null
            }
        if (color != null) {
            addStyle(SpanStyle(color = color, background = color.copy(alpha = 0.11f)), start, length)
            cell?.highlight?.let {
                addStyle(SpanStyle(background = color.copy(alpha = 0.32f)), start + it.first, start + it.last + 1)
            }
        }
        repeat(heights[index] - wrapped[index]) { append('\n') }
    }
}

@Composable
internal fun PatchBody(
    patch: FilePatch,
    options: DiffOptions,
) {
    val view = remember(patch, options) { patch.present(options) }
    if (view.hidden > 0) Caption("Hidden lines: ${view.hidden}")
    if (view.rows.isEmpty()) return
    val style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val halves = remember(view) { view.halves() }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        val digits =
            remember(halves) {
                halves.flatMap { it.numbers }.maxOfOrNull { column -> (column.filterNotNull().maxOrNull() ?: 0).toString().length } ?: 1
            }
        val pad = with(density) { 6.dp.roundToPx() * 2 }
        val gutter = measurer.measure("0".repeat(digits), style).size.width + pad
        val halfWidth = constraints.maxWidth / halves.size
        val available = halfWidth - gutter * halves.first().numbers.size - pad
        val wrap = options.wrap && available > pad
        val width = if (wrap) available else 0
        val wrapped = remember(halves, width, style, measurer) { halves.map { it.rowHeights(width, style, measurer) } }
        val heights =
            remember(wrapped) {
                IntArray(view.rows.size) { row -> wrapped.maxOf { it[row] } }
            }
        Row(Modifier.fillMaxWidth()) {
            halves.forEachIndexed { side, half ->
                DisplayHalf(half, style, wrap, gutter, heights, wrapped[side], with(density) { halfWidth.toDp() })
            }
        }
    }
}

@Composable
private fun DisplayHalf(
    half: Half,
    style: TextStyle,
    wrap: Boolean,
    gutter: Int,
    heights: IntArray,
    wrapped: IntArray,
    halfWidth: Dp,
) {
    val colors = MaterialTheme.colorScheme
    val lines = remember(half, colors, heights, wrapped) { half.code(colors, heights, wrapped) }
    val width = with(LocalDensity.current) { gutter.toDp() }
    Row(Modifier.width(halfWidth)) {
        half.numbers.forEachIndexed { index, column ->
            val numbers =
                remember(column, heights) {
                    buildString {
                        column.forEachIndexed { row, number ->
                            if (row > 0) append('\n')
                            if (number != null) append(number.toString())
                            repeat(heights[row] - 1) { append('\n') }
                        }
                    }
                }
            val shade = if (index == 0) colors.surfaceContainerHigh else colors.surfaceContainer
            Text(
                numbers,
                Modifier.width(width).background(shade).padding(horizontal = 6.dp),
                style = style,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.End,
                softWrap = false,
            )
        }
        val scrolling = if (wrap) Modifier else Modifier.horizontalScroll(rememberScrollState())
        SelectionContainer(Modifier.weight(1f).then(scrolling)) {
            Text(lines, Modifier.padding(horizontal = 6.dp), style = style, softWrap = wrap)
        }
    }
}
