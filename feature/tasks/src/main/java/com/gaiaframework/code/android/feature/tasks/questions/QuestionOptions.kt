package com.gaiaframework.code.android.feature.tasks.questions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun QuestionOptions(
    options: List<String>,
    reply: String,
    enabled: Boolean,
    select: (String) -> Unit,
) {
    if (options.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = reply == option,
                onClick = { select(option) },
                modifier = Modifier.heightIn(min = 48.dp),
                enabled = enabled,
                label = { Text(option, Modifier.padding(vertical = 6.dp)) },
            )
        }
    }
}
