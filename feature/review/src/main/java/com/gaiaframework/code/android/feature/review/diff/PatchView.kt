package com.gaiaframework.code.android.feature.review.diff

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.FilePatch
import com.gaiaframework.code.android.core.designsystem.CopyPath
import com.gaiaframework.code.android.feature.session.review.HunkSelection
import com.gaiaframework.code.android.feature.session.review.ReviewHunk

@Composable fun PatchView(
    patch: FilePatch,
    comment: ((String, Int) -> Unit)? = null,
    hunks: List<ReviewHunk> = emptyList(),
    busy: Boolean = false,
    onHunk: (HunkSelection) -> Unit = {},
    expansion: MutableState<Boolean> = remember(patch.header) { mutableStateOf(true) },
    options: DiffOptions = DiffOptions(),
    action: @Composable () -> Unit = {},
) {
    var expanded by expansion
    val colors = MaterialTheme.colorScheme
    val file = patch.file

    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clickable { expanded = !expanded }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (expanded) "Fold file" else "Expand file")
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
            }

            file?.let { CopyPath(it.path) }
        }

        // A separate action row keeps the file name readable on phones and with large text.
        Row(Modifier.align(Alignment.End)) { action() }

        if (expanded) {
            HorizontalDivider()
            if (patch.lines.isEmpty()) Text("No patch text available.", Modifier.padding(12.dp))
            if (hunks.isEmpty()) {
                PatchBody(patch, options)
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
                    PatchBody(hunk.patch, options)
                }
            }
            if (comment != null && file != null) {
                val line =
                    remember(patch, options) {
                        patch.present(options).rows.firstNotNullOfOrNull { it.right?.line?.new ?: it.left?.line?.new }
                    }
                if (line != null) TextButton({ comment(file.path, line) }) { Text("Comment on a line") }
            }
        }
    }
}
