package com.gaiaframework.code.android.feature.tasks.questions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.ToolApproval
import com.gaiaframework.code.ToolDecision
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.TaskActions
import com.gaiaframework.code.android.feature.tasks.activity.shortTime

private const val REVIEW_ACTIONS = "Review actions"

@Composable internal fun ToolApprovalCard(
    request: ToolApproval,
    ui: WorkbenchState,
    actions: TaskActions,
    viewQuestion: (() -> Unit)? = null,
    compact: Boolean = false,
    showLabel: Boolean = false,
) {
    // Dismiss on replacement or loss of access so a decision can only target what was reviewed.
    var expanded by remember(request, ui.selected?.id, ui.decisionPending) { mutableStateOf(false) }
    val count = if (request.tools.size == 1) "1 action" else "${request.tools.size} actions"
    if (compact) {
        if (showLabel) {
            TextButton({ expanded = true }, enabled = !ui.busy) {
                Icon(Icons.Outlined.Shield, REVIEW_ACTIONS)
                Text("Review", Modifier.padding(start = 8.dp))
            }
        } else {
            Tool(Icons.Outlined.Shield, REVIEW_ACTIONS, !ui.busy) { expanded = true }
        }
    } else {
        Surface(
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.tertiaryContainer,
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Shield, null)
                    Text("Approval needed · $count", style = MaterialTheme.typography.titleSmall)
                }
                Text(request.summary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (ui.decisionPending) {
                    Text(if (ui.busy) "Sending your decision…" else "Refresh the task to confirm the result.")
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        Button({ expanded = true }, enabled = !ui.busy) { Text(REVIEW_ACTIONS) }
                        if (viewQuestion != null) {
                            TextButton(viewQuestion, enabled = !ui.busy) { Text("View question") }
                        }
                    }
                }
            }
        }
    }
    if (!expanded) return

    fun send(decision: ToolDecision) {
        expanded = false
        actions.decide(request, decision)
    }
    AlertDialog(
        onDismissRequest = { expanded = false },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(REVIEW_ACTIONS, Modifier.weight(1f))
                IconButton({ expanded = false }) { Icon(Icons.Outlined.Close, "Review later") }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(request.summary)
                Text("Requested at ${shortTime(request.createdAt)} · $count", style = MaterialTheme.typography.labelMedium)
                request.tools.forEachIndexed { index, tool ->
                    HorizontalDivider()
                    Text("${index + 1}. ${tool.name}", style = MaterialTheme.typography.titleSmall)
                    Text(tool.summary)
                    tool.detail?.takeIf { it.isNotBlank() }?.let {
                        SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                    }
                }
                HorizontalDivider()
                Text(
                    when {
                        !request.reviewable -> "Some details are missing. Reject this request or refresh the task."
                        !ui.canDecide -> "Finish your edits and close the terminal before deciding."
                        else -> "Your choice applies once, to every action listed here."
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            val enabled = ui.canDecide && request.id.isNotBlank()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                OutlinedButton({ send(ToolDecision.REJECT) }, enabled = enabled) { Text("Reject") }
                Button({ send(ToolDecision.APPROVE) }, enabled = enabled && request.reviewable) { Text("Approve once") }
            }
        },
    )
}
