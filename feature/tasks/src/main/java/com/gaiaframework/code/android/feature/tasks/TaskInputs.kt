package com.gaiaframework.code.android.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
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
    multiline: Boolean = false,
    details: @Composable () -> Unit = {},
    accept: () -> Unit,
) {
    AlertDialog(onDismissRequest = { if (!busy) dismiss() }, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            details()
            OutlinedTextField(
                text,
                onChange,
                Modifier.fillMaxWidth(),
                enabled = !busy,
                label = { Text(label) },
                singleLine = !multiline,
                minLines = if (multiline) 3 else 1,
                maxLines = if (multiline) 6 else 1,
            )
        }
    }, confirmButton = {
        Button(accept, enabled = !busy && valid && text.isNotBlank()) { Text(action) }
    }, dismissButton = { TextButton(dismiss, enabled = !busy) { Text("Cancel") } })
}

@Composable internal fun ModelPicker(
    options: List<String>,
    current: String,
    enabled: Boolean,
    choose: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, enabled = enabled) {
            Text("Model · " + current, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            options.distinct().forEach { name ->
                DropdownMenuItem({ Text(name) }, {
                    choose(name)
                    open = false
                }, trailingIcon = { if (name == current) Icon(Icons.Outlined.Check, "Selected") })
            }
        }
    }
}
