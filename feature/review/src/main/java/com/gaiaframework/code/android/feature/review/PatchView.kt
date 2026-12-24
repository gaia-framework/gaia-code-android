package com.gaiaframework.code.android.feature.review

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.FilePatch
import com.gaiaframework.code.android.feature.session.HunkSelection
import com.gaiaframework.code.android.feature.session.ReviewHunk

@Composable fun PatchView(
    patch: FilePatch,
    comment: ((String, Int) -> Unit)? = null,
    hunks: List<ReviewHunk> = emptyList(),
    busy: Boolean = false,
    onHunk: (HunkSelection) -> Unit = {},
    action: @Composable () -> Unit = {},
) {
    var expanded by remember(patch.header) { mutableStateOf(true) }
    val colors = MaterialTheme.colorScheme
    val file = patch.file
    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (expanded)"Fold file" else "Expand file")
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                file?.previous?.let { Text("From $it", style = MaterialTheme.typography.bodySmall) }
                Text(
                    patch.header,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = if (expanded) 8 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            file?.let { Text(it.status, style = MaterialTheme.typography.labelMedium) }
            action()
        }
        if (expanded) {
            HorizontalDivider()
            if (patch.lines.isEmpty()) Text("No patch text available.", Modifier.padding(12.dp))
            if (hunks.isEmpty()) {
                PatchBody(patch)
            } else {
                hunks.forEachIndexed { index, hunk ->
                    val label = if (hunk.selection.stage) "Stage hunk" else "Unstage hunk"
                    val position = "${index + 1} of ${hunks.size}"
                    Row(
                        Modifier.fillMaxWidth().background(colors.surfaceContainer).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Hunk $position", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        TextButton(
                            onClick = { onHunk(hunk.selection) },
                            enabled = !busy,
                            modifier = Modifier.semantics { contentDescription = "$label $position in ${patch.header}" },
                        ) { Text(label) }
                    }
                    PatchBody(hunk.patch)
                }
            }
            if (comment != null && file != null && patch.lines.any { it.new != null }) {
                TextButton({ comment(file.path, patch.lines.first { it.new != null }.new!!) }) { Text("Comment on a line") }
            }
        }
    }
}

@Composable private fun PatchBody(patch: FilePatch) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val added = if (colors.surface.luminance() < 0.4f) Color(0xFF91E8B4) else Color(0xFF006835)
    val removed = colors.error
    val lines =
        remember(patch, colors, type) {
            androidx.compose.ui.text.buildAnnotatedString {
                patch.lines.forEachIndexed { index, row ->
                    if (index != 0) append('\n')
                    val color =
                        when {
                            row.new != null && row.old == null -> added
                            row.old != null && row.new == null -> removed
                            else -> colors.onSurface
                        }
                    pushStyle(
                        androidx.compose.ui.text
                            .SpanStyle(
                                color = color,
                                background = if (color == colors.onSurface) Color.Transparent else color.copy(alpha = 0.12f),
                            ),
                    )
                    append(row.text.replace("\t", "    "))
                    pop()
                }
            }
        }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        if (patch.lines.isNotEmpty()) {
            val gutters = remember(patch) { patch.gutters() }
            gutters.forEachIndexed { index, gutter ->
                val shade = if (index == 0) colors.surfaceContainerHigh else colors.surfaceContainer
                Text(
                    gutter,
                    Modifier.background(shade).padding(horizontal = 6.dp),
                    style = type,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    softWrap = false,
                )
            }
            SelectionContainer(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                Text(lines, Modifier.padding(horizontal = 6.dp), style = type, softWrap = false)
            }
        }
    }
}
