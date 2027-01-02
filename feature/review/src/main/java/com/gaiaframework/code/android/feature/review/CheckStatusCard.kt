package com.gaiaframework.code.android.feature.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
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
import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.checks.CheckOutcome
import com.gaiaframework.code.android.feature.session.checks.CheckReport
import com.gaiaframework.code.android.feature.session.checks.resultLabel
import com.gaiaframework.code.android.feature.session.review.ReviewActions

@Composable fun CheckStatusCard(
    ui: WorkbenchState,
    task: CodeSession,
    actions: ReviewActions,
    showOutput: Boolean = false,
) {
    val review = task.review ?: return
    val access = ui.access ?: return
    if (task.state != "review" || !access.canReview) return
    val report = remember(review) { CheckReport(review) }
    val branch = ui.scope == ReviewScope.BRANCH && ui.range == null
    val permitted = CodeAction.RERUN.available(task, access)
    var expanded by remember(task.id, review.revision, showOutput) { mutableStateOf(showOutput) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val colors = MaterialTheme.colorScheme
            val color =
                when (report.outcome) {
                    CheckOutcome.FAILED -> colors.error
                    CheckOutcome.PASSED -> colors.primary
                    else -> colors.onSurface
                }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Workspace checks", style = MaterialTheme.typography.titleSmall)
                if (report.counts.isNotEmpty()) Text(report.counts, style = MaterialTheme.typography.bodyMedium, color = color)
            }
            if (report.outcome == CheckOutcome.MISSING) Text(report.outcome.title, style = MaterialTheme.typography.bodyMedium)
            Caption("Saved revision " + report.revision.take(10))
            val guidance =
                when {
                    task.checkConfigured == false -> "No check configured."
                    ui.checkout == Checkout.CHANGED && !permitted -> "These results are out of date. This session cannot run checks."
                    ui.checkout == Checkout.CHANGED && !branch -> "Open Changes → Branch to run checks on the current checkout."
                    ui.checkout == Checkout.CHANGED -> "Files have changed since this review. Run checks on the current checkout."
                    !ui.verified -> "Reconnect and refresh to verify the current checkout."
                    !permitted && report.outcome != CheckOutcome.PASSED -> "Checks cannot be run here. Refresh for the latest results."
                    !branch && report.outcome != CheckOutcome.PASSED -> "Open Changes → Branch to run checks for this revision."
                    task.commitRevision == review.revision && report.outcome == CheckOutcome.PASSED -> null
                    else -> report.guidance
                }
            guidance?.let { Caption(it) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (review.checks.isNotEmpty()) {
                    TextButton({ expanded = !expanded }) { Text(if (expanded) "Hide output" else "View check output") }
                }
                if (branch && permitted && ui.checkout.allows(CodeAction.RERUN)) {
                    OutlinedButton({ actions.decide(CodeDecision(task, CodeAction.RERUN, access)) }, enabled = ui.reviewActionsEnabled) {
                        Text(report.runLabel)
                    }
                }
            }
            if (expanded) {
                review.checks.sortedBy { it.status != "failed" }.forEach { check ->
                    Text(check.name + " · " + check.resultLabel, style = MaterialTheme.typography.titleSmall)
                    SelectionContainer {
                        Text(
                            check.output.orEmpty().ifBlank { "No output was recorded." },
                            Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}
