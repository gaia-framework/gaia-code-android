package com.gaiaframework.code.android.core.designsystem

import android.content.ClipData
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Paths come directly from the workspace, never from a shortened tab title or a Git patch header. */
@Composable
fun CopyPath(
    path: String,
    showLabel: Boolean = false,
) {
    if (path.isBlank()) return

    CopyText(
        icon = Icons.Outlined.FileCopy,
        label = "Copy path",
        copiedLabel = "Path copied",
        text = path,
        showLabel = showLabel,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CopyText(
    label: String,
    text: String,
    copiedLabel: String = "Copied",
    showLabel: Boolean = false,
    icon: ImageVector = Icons.Outlined.ContentCopy,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember(text) { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<Job?>(null) }

    fun copy() {
        feedback?.cancel()
        feedback =
            scope.launch {
                val clip = ClipData.newPlainText(label, text)
                clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }

                try {
                    clipboard.setClipEntry(ClipEntry(clip))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: RuntimeException) {
                    copied = false
                    Toast.makeText(context, "Couldn’t copy to the clipboard", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                // Android 13 and later provide their own system clipboard confirmation.
                if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, copiedLabel, Toast.LENGTH_SHORT).show()
                copied = true
                delay(1_500)
                copied = false
            }
    }

    val glyph = if (copied) Icons.Outlined.Check else icon
    if (showLabel) {
        TextButton(onClick = ::copy, enabled = text.isNotEmpty()) {
            Icon(glyph, null, Modifier.size(18.dp))
            Text(label, Modifier.padding(start = 6.dp))
        }
        return
    }

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        Tool(glyph, label, text.isNotEmpty(), ::copy)
    }
}
