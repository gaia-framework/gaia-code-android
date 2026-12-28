package com.gaiaframework.code.android.feature.editor.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeExtension
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.CaptureImage
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.editor.GuestReport
import com.gaiaframework.code.android.feature.session.editor.ManagedActions

@Composable internal fun Extensions(
    ui: WorkbenchState,
    tools: ManagedActions,
) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, enabled = !ui.busy) { Text("Workspace extensions") }
    if (!open) return
    var expanded by remember { mutableStateOf(false) }
    var selected by remember(ui.extensions) { mutableStateOf<CodeExtension?>(ui.guest?.extension) }
    val extension = selected

    fun close() {
        if (!ui.busy) open = false
    }
    AlertDialog(onDismissRequest = ::close, title = { Text("Workspace extensions") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Caption("Isolated snapshot · No network · Treat the output as untrusted.")
            Column {
                OutlinedButton({ expanded = true }, Modifier.fillMaxWidth(), enabled = !ui.busy) {
                    Text(extension?.name ?: "Choose an extension")
                }
                DropdownMenu(expanded, { expanded = false }) {
                    ui.extensions.forEach { item ->
                        DropdownMenuItem({ Text(item.name) }, {
                            selected = item
                            expanded = false
                        })
                    }
                }
            }
            if (extension != null) {
                var details by remember(extension) { mutableStateOf(false) }
                TextButton({ details = !details }) { Text(if (details) "Hide image and command" else "Review image and command") }
                if (details) {
                    SelectionContainer {
                        Text(
                            extension.image + "\n" + extension.command,
                            Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
                ui.guest
                    ?.takeIf { report ->
                        report.extension == extension || report.checks.any { it.extension == extension }
                    }?.let { report ->
                        Evidence(report, extension) { selected = it }
                    }
                if (ui.pendingDraft != null) Caption("Review unsaved edits in Files before running an extension.")
            }
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        if (extension != null) {
            Button(
                { tools.run(extension) },
                enabled = !ui.busy && !ui.dirty && ui.pendingDraft == null && ui.verified && ui.error == null,
            ) {
                Text(if (ui.busy) "Running…" else "Run extension")
            }
        }
    }, dismissButton = { TextButton(::close, enabled = !ui.busy) { Text("Done") } })
}

@Composable private fun Evidence(
    report: GuestReport,
    selected: CodeExtension,
    select: (CodeExtension) -> Unit,
) {
    val result = report.result
    val check = report.checks.firstOrNull { it.extension == selected }
    val evidence = check?.evidence
    if (report.checks.size > 1) {
        Text("Compare viewports", style = MaterialTheme.typography.titleSmall)
        Caption("Same page and revision · simulated viewports")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            report.checks.forEach { item ->
                FilterChip(
                    item.extension == selected,
                    onClick = { select(item.extension) },
                    label = { Text(item.evidence.viewport.replaceFirstChar { it.uppercase() } + " · " + item.evidence.width + "px") },
                )
            }
        }
    }
    Text(
        "Snapshot " + report.revision.take(10) + " · Exit " + (check?.exitCode ?: result.exitCode),
        style = MaterialTheme.typography.titleSmall,
    )
    if (evidence == null) {
        SelectionContainer {
            Text(
                result.output.take(16000),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (result.output.length > 16000) Caption("Showing the first 16,000 characters.")
        return
    }
    Text(evidence.title + " · " + evidence.viewport)
    Caption("${evidence.width}px viewport · ${evidence.content}px content · ${evidence.missingAlt} images without alt text")
    if (evidence.content > evidence.width) Text("Content exceeds viewport width.", color = MaterialTheme.colorScheme.error)
    val data = evidence.jpeg ?: return
    CaptureImage(data, "Isolated guest capture")
}
