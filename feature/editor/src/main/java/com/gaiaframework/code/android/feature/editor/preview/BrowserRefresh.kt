package com.gaiaframework.code.android.feature.editor.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption

/** Per-pane opt-in. Never persisted across apps, leases, navigation or browser errors. */
@Stable
class BrowserRefresh {
    internal var enabled by mutableStateOf(false)
    internal var touching by mutableStateOf(false)
    internal var composing by mutableStateOf(false)
    internal var choosingKey by mutableStateOf(false)
    internal val idle get() = !touching && !composing && !choosingKey
    val active get() = enabled && idle
}

@Composable
internal fun RefreshToggle(updates: BrowserRefresh) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
            value = updates.enabled,
            role = Role.Switch,
            onValueChange = { updates.enabled = it },
        ),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Live refresh", style = MaterialTheme.typography.titleSmall)
            Caption(if (updates.enabled && updates.composing) "Paused while typing" else "Every 4s while idle")
        }
        Switch(checked = updates.enabled, onCheckedChange = null)
    }
}
