package com.gaiaframework.code.android.feature.tasks.composer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.ForkRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable internal fun RepositoryIdentity(
    name: String,
    branch: String?,
    host: String,
    compact: Boolean = false,
) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val typography = MaterialTheme.typography
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            name,
            style = if (compact) typography.labelMedium else typography.titleSmall,
            color = if (compact) color else MaterialTheme.colorScheme.onSurface,
            maxLines = if (compact) 1 else 2,
            overflow = TextOverflow.Ellipsis,
        )
        // Keep scrolling rows aligned. A proportional font otherwise makes the same length
        // branch ID wrap the host to a second line in some rows and not in others.
        if (branch != null && compact && LocalDensity.current.fontScale <= 1.3f) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IdentityValue(Icons.Outlined.ForkRight, "Branch", branch, Modifier.weight(1f), compact)
                IdentityValue(Icons.Outlined.Computer, "Host", host, Modifier.weight(1f), compact)
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (branch != null) IdentityValue(Icons.Outlined.ForkRight, "Branch", branch, Modifier, compact)
                IdentityValue(Icons.Outlined.Computer, "Host", host, Modifier, compact)
            }
        }
    }
}

@Composable private fun IdentityValue(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier,
    compact: Boolean,
) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, label, Modifier.size(15.dp), tint = color)
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = color,
            maxLines = if (compact) 1 else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
