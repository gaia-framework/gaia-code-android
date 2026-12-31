package com.gaiaframework.code.android.feature.tasks.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.HostedCi
import com.gaiaframework.code.ciLabel

@Composable
fun HostedChecks(
    result: HostedCi,
    commit: String?,
    inspect: (Boolean) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { inspect(false) },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("GitHub checks · ${ciLabel(result.state)}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Last push · ${result.sha.take(12)}", style = MaterialTheme.typography.bodySmall)
                if (commit != null && commit != result.sha) Text("These checks cover an earlier commit.")
                if (result.checks.isEmpty()) Text("GitHub hasn’t reported any checks for this push.")
                result.checks.forEach { check ->
                    Column {
                        Text(check.name, style = MaterialTheme.typography.titleSmall)
                        val colors = MaterialTheme.colorScheme
                        Text(ciLabel(check.status), color = if (check.status == "failed") colors.error else colors.onSurfaceVariant)
                    }
                }
                if (result.truncated) Text("Only part of the check list is available.")
            }
        },
        confirmButton = { TextButton({ inspect(false) }) { Text("Done") } },
        dismissButton = { TextButton({ inspect(true) }) { Text("Refresh checks") } },
    )
}
