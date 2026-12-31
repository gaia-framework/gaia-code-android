package com.gaiaframework.code.android.feature.tasks.agents

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import com.gaiaframework.code.android.feature.session.NewTask

private fun label(mode: String?) =
    when (mode) {
        null -> "Off"
        "standard" -> "Subagents"
        "team" -> "Agent team"
        else -> "Unavailable"
    }

private fun workspaceLabel(workspace: String?) =
    when (workspace) {
        "shared" -> "Shared workspace"
        "isolated" -> "Separate worktrees"
        else -> "Advice only"
    }

@Composable
internal fun DelegationPicker(
    access: CodeCapabilities,
    draft: NewTask,
    enabled: Boolean,
    change: (NewTask) -> Unit,
) {
    val selected = draft.delegation
    val modes = listOf(null, "standard", "team").filter(access::supportsDelegation)
    if (modes.size == 1 && selected == null) return

    val spaces =
        listOf("shared", "isolated", null).filter {
            (it == null || draft.accessMode != "read") && access.supportsAgentWorkspace(selected, draft.targetId, it)
        }
    val canChoose = spaces.size > 1 || draft.agentEdits
    val title =
        if (canChoose) {
            "${label(selected)} · ${workspaceLabel(draft.agentWorkspace)}"
        } else {
            "Delegation · ${label(selected)}"
        }
    var open by remember(enabled, title, modes, spaces) { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { open = true },
            enabled = enabled,
            modifier = Modifier.semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
        ) {
            Icon(Icons.Outlined.Groups, null)
            Text(title, Modifier.weight(1f, fill = false).padding(start = 8.dp))
            Icon(Icons.Outlined.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Options("Delegation", modes, selected, ::label) {
                open = false
                change(draft.copy(delegation = it))
            }
            if (canChoose) {
                HorizontalDivider()
                Options("Workspace", spaces, draft.agentWorkspace, ::workspaceLabel) {
                    open = false
                    change(draft.copy(agentWorkspace = it))
                }
            }
        }
    }
    if (!access.supportsDelegation(selected) || draft.agentWorkspace !in spaces) {
        Text("This option is no longer available. Select another mode.", color = MaterialTheme.colorScheme.error)
    } else if (selected != null) {
        val local = access.targets.singleOrNull { it.id == draft.targetId }?.local == true
        val description =
            when (draft.agentWorkspace) {
                "shared" -> "Agents edit task files directly. Revision and approval checks still apply."
                "isolated" -> "Agents edit separate copies. The lead reviews and imports changes."
                else -> "Agents can advise for this task. Only the lead can edit files."
            }
        val localNotice = if (local && draft.agentEdits) " Temporary server worktrees use files read by the lead." else ""
        Caption(description + localNotice)
    }
}

@Composable
private fun Options(
    title: String,
    values: List<String?>,
    selected: String?,
    label: (String?) -> String,
    select: (String?) -> Unit,
) {
    Text(
        title,
        Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
    values.forEach { value ->
        DropdownMenuItem(
            text = { Text(label(value)) },
            trailingIcon = { if (selected == value) Icon(Icons.Outlined.Check, "Selected") },
            onClick = { select(value) },
        )
    }
}
