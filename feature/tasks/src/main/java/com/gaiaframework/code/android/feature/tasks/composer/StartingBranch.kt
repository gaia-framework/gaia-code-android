package com.gaiaframework.code.android.feature.tasks.composer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeTarget
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.BranchOptions
import com.gaiaframework.code.android.feature.session.NewTask

@Composable
internal fun StartingBranch(
    target: CodeTarget,
    draft: NewTask,
    enabled: Boolean,
    load: suspend (CodeTarget) -> BranchOptions?,
    update: (NewTask) -> Unit,
) {
    val focus = LocalFocusManager.current
    val selected = draft.baseBranch ?: target.branch
    var choosing by remember(draft.sheetId, target, enabled) { mutableStateOf(false) }
    OutlinedButton(
        {
            focus.clearFocus()
            choosing = true
        },
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("Starting branch", style = MaterialTheme.typography.labelMedium)
            Text(
                selected,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
        }
        Icon(Icons.Outlined.ExpandMore, null)
    }
    if (!choosing) return
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember(attempt) { mutableStateOf<BranchOptions?>(null) }
    LaunchedEffect(target, attempt) { result = load(target) }
    AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text("Starting branch") },
        text = {
            val options = result
            if (options == null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Caption("Loading branches for ${target.name}…")
                }
            } else {
                BranchList(options, selected, target.branch) { name ->
                    update(draft.copy(baseBranch = name.takeUnless { it == target.branch }, branchOptions = options))
                    choosing = false
                }
            }
        },
        dismissButton = { if (result?.retry == true) TextButton({ attempt++ }) { Text("Retry") } },
        confirmButton = { TextButton({ choosing = false }) { Text("Cancel") } },
    )
}

@Composable
private fun BranchList(
    options: BranchOptions,
    selected: String,
    default: String,
    choose: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    val matches = remember(query, options) { options.names.filter { it.contains(query.trim(), ignoreCase = true) } }
    val scroll =
        remember(query, options) {
            val index = if (query.isBlank()) matches.indexOf(selected) else 0
            LazyListState(firstVisibleItemIndex = index.coerceAtLeast(0))
        }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            query,
            { query = it },
            Modifier.fillMaxWidth(),
            label = { Text("Search branches") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton({ query = "" }) { Icon(Icons.Outlined.Close, "Clear branch search") }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        )
        when {
            options.retry -> Caption("Couldn’t refresh. Showing branches from setup.")
            options.truncated -> Caption("Search covers the first ${options.names.size} branches.")
        }
        if (matches.isEmpty()) Caption("No matching branches")
        LazyColumn(Modifier.heightIn(max = 288.dp).selectableGroup(), state = scroll) {
            items(matches, key = { it }) { branch ->
                val checked = branch == selected
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(checked, role = Role.RadioButton) { choose(branch) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RadioButton(checked, null)
                    Column {
                        Text(branch)
                        if (branch == default) Caption("Default")
                    }
                }
            }
        }
    }
}
