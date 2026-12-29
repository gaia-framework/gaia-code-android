package com.gaiaframework.code.android.feature.tasks.composer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.android.feature.session.media.inputsFor
import com.gaiaframework.code.matchingModels

internal fun effortName(level: String?) =
    when (level) {
        null -> "Auto"
        "xhigh" -> "Extra high"
        else -> level.replaceFirstChar { it.uppercase() }
    }

@Composable internal fun GenerationControls(
    models: List<String>,
    selected: String,
    enabled: Boolean,
    access: CodeCapabilities,
    effort: String?,
    chooseModel: (String) -> Unit,
    chooseEffort: (String?) -> Unit,
) {
    val options = remember(models) { models.distinct() }
    val levels = access.effortsFor(selected)
    val current = effort?.takeIf { it in levels }
    val label = effortName(current).takeIf { levels.isNotEmpty() }
    val selectable = options.size > 1 || options.isNotEmpty() && selected !in options
    if (!selectable && label == null) {
        Text(
            selected,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        return
    }

    var open by remember(options, enabled) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    BoxWithConstraints {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = maxWidth < 285.dp * scale
        val inlineWidth = if (label.orEmpty().length > 5) 185.dp else 145.dp
        val stacked = label != null && maxWidth < inlineWidth * scale
        val name = if (compact && label != null) selected.substringAfter('/') else selected
        OutlinedButton(
            onClick = {
                focus.clearFocus()
                open = true
            },
            enabled = enabled,
            contentPadding = PaddingValues(start = 12.dp, end = 6.dp),
            modifier =
                Modifier.semantics {
                    contentDescription = "Model, $selected"
                    if (label != null) stateDescription = "Reasoning effort, $label"
                },
        ) {
            Column(Modifier.weight(1f, fill = false)) {
                val title = if (label == null) "Model · $name" else name
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (stacked) Text(label, style = MaterialTheme.typography.labelSmall)
            }
            if (!stacked && label != null) {
                Text(" · $label", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.ArrowDropDown, null)
        }
    }
    if (!open) return

    AlertDialog(
        modifier = Modifier.imePadding(),
        title = { Text("Model") },
        onDismissRequest = { open = false },
        confirmButton = { TextButton({ open = false }) { Text("Done") } },
        text = {
            var query by remember { mutableStateOf("") }
            val matches = remember(options, query) { options.matchingModels(query) }
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (selectable) {
                    SearchModels(matches, selected, access, query, { query = it }) { name ->
                        if (name != selected) chooseModel(name)
                        if (access.effortsFor(name).isEmpty()) open = false
                    }
                } else {
                    ModelLabel(selected, access)
                }
                if (levels.isNotEmpty() && (!selectable || selected in matches)) {
                    HorizontalDivider()
                    Text("Reasoning effort", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (listOf(null) + levels).forEach { level ->
                            FilterChip(
                                selected = level == current,
                                onClick = {
                                    chooseEffort(level)
                                    open = false
                                },
                                label = { Text(effortName(level)) },
                            )
                        }
                    }
                    Text("Auto uses the model’s default.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
    )
}

@Composable private fun SearchModels(
    matches: List<String>,
    selected: String,
    access: CodeCapabilities,
    query: String,
    update: (String) -> Unit,
    choose: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = update,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Search models") },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton({ update("") }) { Icon(Icons.Outlined.Close, "Clear model search") }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
    )
    if (matches.isEmpty()) Text("No matching models", style = MaterialTheme.typography.bodyMedium)
    key(query) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 210.dp).selectableGroup()) {
            items(matches, key = { it }) { name ->
                val active = name == selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(active, role = Role.RadioButton) {
                            focus.clearFocus()
                            choose(name)
                        }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(active, onClick = null)
                    ModelLabel(name, access)
                }
            }
        }
    }
}

@Composable
private fun ModelLabel(
    name: String,
    access: CodeCapabilities,
) {
    Column {
        Text(name, style = MaterialTheme.typography.bodyLarge)
        if (access.mediaInputs.isNotEmpty()) {
            val support =
                remember(name, access.mediaInputs) {
                    val inputs = access.inputsFor(name)
                    buildList {
                        if ("image" in inputs) add("Images")
                        if ("audio" in inputs) add("Audio")
                        if ("video" in inputs) add("Video")
                    }.joinToString(" · ").ifEmpty { "Text only" }
                }
            Text(support, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
