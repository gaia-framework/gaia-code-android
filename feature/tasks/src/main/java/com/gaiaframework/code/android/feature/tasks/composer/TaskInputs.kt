package com.gaiaframework.code.android.feature.tasks.composer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable internal fun EntryDialog(
    title: String,
    label: String,
    text: String,
    onChange: (String) -> Unit,
    action: String,
    dismiss: () -> Unit,
    busy: Boolean = false,
    valid: Boolean = true,
    details: @Composable () -> Unit = {},
    customField: (@Composable () -> Unit)? = null,
    accept: () -> Unit,
) {
    AlertDialog(modifier = Modifier.imePadding(), onDismissRequest = { if (!busy) dismiss() }, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            details()
            if (customField != null) {
                customField()
            } else {
                OutlinedTextField(
                    text,
                    onChange,
                    Modifier.fillMaxWidth(),
                    enabled = !busy,
                    label = { Text(label) },
                    singleLine = true,
                )
            }
        }
    }, confirmButton = {
        Button(accept, enabled = !busy && valid && text.isNotBlank()) { Text(action) }
    }, dismissButton = { TextButton(dismiss, enabled = !busy) { Text("Cancel") } })
}
