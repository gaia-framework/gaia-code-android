package com.gaiaframework.code.android.core.designsystem

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector

@Composable fun Tool(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    click: () -> Unit,
) {
    IconButton(onClick = click, enabled = enabled) { Icon(icon, label) }
}

@Composable fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable fun Confirm(
    title: String,
    text: String,
    label: String,
    cancel: () -> Unit,
    accept: () -> Unit,
) {
    AlertDialog(onDismissRequest = cancel, title = {
        Text(title)
    }, text = { Text(text) }, confirmButton = { Button(accept) { Text(label) } }, dismissButton = { TextButton(cancel) { Text("Cancel") } })
}
