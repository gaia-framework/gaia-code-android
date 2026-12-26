package com.gaiaframework.code.android.feature.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.EditorActions
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState

@Composable
internal fun DocumentTools(
    ui: WorkbenchState,
    model: EditorActions,
    preview: Boolean,
    showPreview: (Boolean) -> Unit,
    browse: (() -> Unit)?,
) {
    val context = LocalContext.current
    val file = ui.opened ?: return
    val text = ui.buffer
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (browse != null) Tool(Icons.Outlined.FolderOpen, "Browse files", !ui.busy, browse)
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (documentType(file.path) != null) {
                FilterChip(preview, { showPreview(true) }, label = { Text("Preview") })
                FilterChip(!preview, { showPreview(false) }, label = { Text("Source") })
            }
        }
        if (ui.canShell && documentType(file.path) == DocumentType.HTML) {
            Tool(Icons.Outlined.PlayArrow, "Run app", !ui.busy) { model.panel(Panel.LIVE) }
        }
        Tool(Icons.Outlined.ContentCopy, "Copy page", text.isNotEmpty()) {
            val clip = ClipData.newPlainText("GAIA Code", text)
            clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Page source copied", Toast.LENGTH_SHORT).show()
        }
    }
    if (ui.recentFiles.size > 1) FileTabs(ui, model)
}
