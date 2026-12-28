package com.gaiaframework.code.android.feature.tasks.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.browser.BrowserActivity

@Composable
internal fun BrowserActivityCard(
    item: BrowserActivity,
    enabled: Boolean,
    open: () -> Unit,
) {
    Surface(
        onClick = open,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Outlined.Language, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Browser · " + item.target, style = MaterialTheme.typography.titleSmall)
                if (item.title.isNotBlank()) {
                    Text(item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val owner = if (item.controller == "agent") "Agent in control" else "You’re in control"
                val events =
                    when (item.count) {
                        0 -> ""
                        1 -> " · 1 action"
                        else -> " · ${item.count} actions"
                    }
                Caption(owner + events)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Open browser")
        }
    }
}
