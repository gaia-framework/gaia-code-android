package com.gaiaframework.code.android.feature.tasks.agents

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.android.core.designsystem.Caption

private fun label(mode: String?) =
    when (mode) {
        null -> "Off"
        "standard" -> "Subagents"
        "team" -> "Agent team"
        else -> "Unavailable"
    }

@Composable
internal fun DelegationPicker(
    access: CodeCapabilities,
    selected: String?,
    enabled: Boolean,
    select: (String?) -> Unit,
) {
    val modes = listOf(null, "standard", "team").filter(access::supportsDelegation)
    if (modes.size == 1 && selected == null) return

    var open by remember(enabled, selected, modes) { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { open = true },
            enabled = enabled,
            modifier = Modifier.semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
        ) {
            Icon(Icons.Outlined.Groups, null)
            Text("Delegation · ${label(selected)}", Modifier.padding(start = 8.dp))
            Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            modes.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(label(mode)) },
                    trailingIcon = { if (selected == mode) Icon(Icons.Outlined.Check, "Selected") },
                    onClick = {
                        open = false
                        select(mode)
                    },
                )
            }
        }
    }
    if (!access.supportsDelegation(selected)) {
        Text("This option is no longer available. Select another mode.", color = MaterialTheme.colorScheme.error)
    } else if (selected != null) {
        val action =
            if (selected == "team") {
                "A team of specialists reviews related assignments."
            } else {
                "Specialists analyze independent assignments."
            }
        Caption("$action Only the lead can act on the repository. This applies for the whole task.")
    }
}
