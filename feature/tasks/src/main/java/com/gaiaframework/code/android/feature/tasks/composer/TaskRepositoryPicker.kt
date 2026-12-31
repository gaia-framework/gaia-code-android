package com.gaiaframework.code.android.feature.tasks.composer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CHAT_TARGET
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeTarget
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.BranchOptions
import com.gaiaframework.code.android.feature.session.NewTask
import com.gaiaframework.code.android.feature.session.relatedTo

private const val CHOOSE_REPOSITORY = "Choose repository"

@Composable
internal fun TaskRepositoryPicker(
    access: CodeCapabilities,
    draft: NewTask,
    enabled: Boolean,
    branches: suspend (CodeTarget) -> BranchOptions?,
    update: (NewTask) -> Unit,
) {
    val target = access.targets.singleOrNull { it.id == draft.targetId }
    var expanded by rememberSaveable(draft.sheetId, draft.targetId) { mutableStateOf(false) }
    var choosing by remember(draft.sheetId, draft.targetId, enabled) { mutableStateOf(false) }
    if (draft.chatOnly && access.targets.isEmpty()) {
        Caption("Chat without a repository.")
        return
    }
    val optional = access.repositoryOptional && draft.attachTo == null
    val canClear = optional && !draft.chatOnly && draft.attachments.isEmpty()
    Text(if (optional) "Repository (optional)" else "Repository and host", style = MaterialTheme.typography.labelLarge)
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        val canChoose = enabled && (canClear || access.targets.size > 1 || target == null)
        RepositoryRow(target, draft, expanded, enabled, canChoose, { choosing = true }) { expanded = !expanded }
        if (!expanded && target != null) BranchSummary(access, draft)
    }
    if (choosing) {
        val clear: (() -> Unit)? =
            if (canClear) {
                {
                    choosing = false
                    update(draft.copy(targetId = CHAT_TARGET))
                }
            } else {
                null
            }
        ChooseTarget(access.targets, draft.targetId, { choosing = false }, clear) { id ->
            choosing = false
            if (id != draft.targetId) update(draft.copy(targetId = id))
        }
    }
    if (target != null && expanded) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Caption(
                if (target.local) {
                    "GAIA starts in a separate worktree on this computer."
                } else {
                    "GAIA starts in a separate checkout on the managed server."
                },
            )
            StartingBranch(target, draft, enabled, branches, update)
            if (access.customBranches || draft.requestedBranch != null) {
                TaskBranchField(draft, access, enabled) { update(draft.copy(branchName = it)) }
            }
            if (target.relatedTargetIds.isNotEmpty() || draft.additionalTargetIds != null) {
                AdditionalTargets(access.relatedTo(target), draft, enabled, update)
            }
        }
    }
}

@Composable
private fun RepositoryRow(
    target: CodeTarget?,
    draft: NewTask,
    expanded: Boolean,
    enabled: Boolean,
    canChoose: Boolean,
    choose: () -> Unit,
    toggle: () -> Unit,
) {
    val focus = LocalFocusManager.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clickable(enabled = canChoose, role = Role.Button, onClickLabel = CHOOSE_REPOSITORY) {
                    focus.clearFocus()
                    choose()
                }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                if (target == null) {
                    Text(CHOOSE_REPOSITORY)
                    if (draft.chatOnly) Caption("Chat now or add a repository later.")
                } else {
                    val base = if (expanded) null else "Base ${draft.baseBranch ?: target.branch}"
                    RepositoryIdentity(target.name, base, target.host)
                }
            }
            if (canChoose) Icon(Icons.Outlined.ExpandMore, CHOOSE_REPOSITORY)
        }
        if (target != null) {
            IconButton(
                onClick = {
                    focus.clearFocus()
                    toggle()
                },
                enabled = enabled,
                modifier = Modifier.semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
            ) { Icon(Icons.Outlined.MoreHoriz, "More settings") }
        }
    }
}

@Composable
private fun BranchSummary(
    access: CodeCapabilities,
    draft: NewTask,
) {
    if (!access.customBranches && draft.requestedBranch == null && draft.additionalTargetIds == null) return
    Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp)) {
        if (access.customBranches || draft.requestedBranch != null) {
            val branch = draft.requestedBranch ?: "Automatic"
            val valid = draft.canUseBranch(access)
            Text(
                if (valid) "Task branch · $branch" else "Invalid task branch · $branch",
                style = MaterialTheme.typography.labelMedium,
                color = if (valid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
        }
        draft.additionalTargetIds?.let {
            val scope =
                when (it.size) {
                    0 -> "Only this repository"
                    1 -> "1 additional repository"
                    else -> "${it.size} additional repositories"
                }
            Caption(scope)
        }
    }
}

@Composable
private fun TaskBranchField(
    draft: NewTask,
    access: CodeCapabilities,
    enabled: Boolean,
    update: (String) -> Unit,
) {
    val valid = draft.canUseBranch(access)
    val focus = LocalFocusManager.current
    OutlinedTextField(
        draft.branchName,
        update,
        Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text("Task branch (optional)") },
        placeholder = { Text("feature/calendar") },
        trailingIcon = {
            if (draft.branchName.isNotEmpty()) {
                IconButton({ update("") }, enabled = enabled) { Icon(Icons.Outlined.Close, "Use automatic branch") }
            }
        },
        singleLine = true,
        isError = !valid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        supportingText = {
            when {
                !access.customBranches -> Text("Custom branches are unavailable. Clear the name to continue.")
                !valid -> Text("Choose a new branch such as feature/calendar, up to 128 characters.")
                else -> Text("Leave blank to use gaia/<task ID>.")
            }
        },
    )
}
