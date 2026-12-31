package com.gaiaframework.code.android.feature.tasks.composer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeTarget
import com.gaiaframework.code.MAX_ADDITIONAL_TARGETS
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.NewTask

@Composable
internal fun ChooseTarget(
    targets: List<CodeTarget>,
    selected: String,
    cancel: () -> Unit,
    clear: (() -> Unit)? = null,
    imports: (() -> Unit)? = null,
    choose: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text("Repository and host") },
        text = {
            TargetList(targets) { target ->
                val checked = selected == target.id
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(checked, role = Role.RadioButton) { choose(target.id) }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RadioButton(checked, null)
                    RepositoryIdentity(target.name, target.branch, target.host)
                }
            }
        },
        confirmButton = { TextButton(cancel) { Text("Cancel") } },
        dismissButton = {
            if (clear != null) TextButton(clear) { Text("Use chat only") }
            if (imports != null) TextButton(imports) { Text("Import from GitHub") }
        },
    )
}

@Composable
private fun TargetList(
    targets: List<CodeTarget>,
    row: @Composable (CodeTarget) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    val matches =
        remember(targets, search) {
            val query = search.trim()
            targets.filter { it.name.contains(query, true) || it.host.contains(query, true) }
        }
    Column {
        if (targets.size > 5) {
            OutlinedTextField(search, { search = it }, label = { Text("Find a repository or host") }, singleLine = true)
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            if (matches.isEmpty()) item { Caption("No matching repositories") }
            items(matches, key = { it.id }) { target ->
                row(target)
                HorizontalDivider()
            }
        }
    }
}

@Composable
internal fun AdditionalTargets(
    targets: List<CodeTarget>,
    draft: NewTask,
    enabled: Boolean,
    update: (NewTask) -> Unit,
) {
    var choosing by remember(targets, draft.targetId, enabled) { mutableStateOf(false) }
    val selected = draft.additionalTargetIds
    TextButton({ choosing = true }, enabled = enabled) {
        Text("Additional repositories · ${selected?.size ?: "All eligible"}")
    }
    if (choosing) {
        var all by remember { mutableStateOf(selected == null) }
        var scope by remember { mutableStateOf(selected.orEmpty().intersect(targets.map { it.id }.toSet())) }
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("Additional repositories") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Caption("Allow this task to use other repositories when requested. Select none to keep it in the current repository.")
                    Choice(all, true, { all = it }) { Text("All eligible repositories") }
                    if (!all) {
                        Caption("${scope.size} of $MAX_ADDITIONAL_TARGETS selected")
                        TargetList(targets) { target ->
                            val checked = target.id in scope
                            val available = checked || scope.size < MAX_ADDITIONAL_TARGETS
                            Choice(checked, available, { scope = if (it) scope + target.id else scope - target.id }) {
                                RepositoryIdentity(target.name, target.branch, target.host)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button({
                    choosing = false
                    update(draft.copy(additionalTargetIds = if (all) null else scope.sorted()))
                }) { Text("Apply") }
            },
            dismissButton = { TextButton({ choosing = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Choice(
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
    label: @Composable () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(checked, enabled, role = Role.Checkbox, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Checkbox(checked, null, enabled = enabled)
        label()
    }
}
