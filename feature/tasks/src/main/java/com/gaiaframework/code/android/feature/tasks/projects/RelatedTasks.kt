package com.gaiaframework.code.android.feature.tasks.projects

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.RelatedTask
import com.gaiaframework.code.android.feature.review.PrimaryPullRequest
import com.gaiaframework.code.android.feature.review.reviewedPullRequests
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.checks.CheckOutcome
import com.gaiaframework.code.android.feature.session.checks.CheckReport
import com.gaiaframework.code.needsAttention

internal fun RelatedTask.needsAttention(ui: WorkbenchState): Boolean {
    val task = ui.sessions.firstOrNull { it.id == id && it.targetId == targetId && it.version >= version }
    if (task != null) return task.needsAttention(ui.projects, ui.access)
    if (state in setOf("stopped", "stopping", "cancelled")) return false
    val archived = ui.access?.archive == true && ui.projects?.item(id)?.archivedVersion == version
    if (archived && state !in setOf("queued", "running")) return false
    return needsInput || state == "blocked" || state == "failed" || "failed" in checks
}

private fun Int.files() = if (this == 1) "1 changed file" else "$this changed files"

@Composable
internal fun RelatedTasks(
    session: CodeSession,
    ui: WorkbenchState,
    live: Boolean,
    onPanel: (Panel) -> Unit,
    open: (RelatedTask, Panel) -> Unit,
) {
    var showList by remember(session.id) { mutableStateOf(false) }
    val tasks = session.relatedTasks
    val review = session.review?.takeIf { session.state == "review" && ui.panel != Panel.CHANGES && ui.panel != Panel.CHECKS }
    if (review == null && tasks.isEmpty()) return
    val available = !ui.busy && !live
    OutlinedCard(Modifier.fillMaxWidth()) {
        if (tasks.isNotEmpty()) {
            val attention = tasks.count { it.needsAttention(ui) }
            val links = session.reviewedPullRequests().size
            val detail =
                when {
                    attention > 0 -> "Needs attention · $attention"
                    links == 1 -> "1 pull request"
                    links > 1 -> "$links pull requests"
                    else -> null
                }
            SummaryRow("${tasks.size + 1} repositories", true, detail, attention > 0) { showList = true }
        } else if (review != null) {
            val report = CheckReport(review)
            val incomplete = review.truncated || review.files.isEmpty() && review.diff.isNotBlank()
            val files = if (incomplete) "View changes" else review.files.size.files()
            SummaryRow(files, available, detail = if (review.truncated) "Partial review" else null) { onPanel(Panel.CHANGES) }
            HorizontalDivider()
            val checkStatus =
                when (ui.checkout) {
                    Checkout.CHANGED -> "Checkout changed"
                    Checkout.UNVERIFIED -> "Saved results · Not verified"
                    Checkout.OFFLINE -> "Saved results · Local Agent offline"
                    Checkout.CURRENT -> report.outcome.title
                }
            SummaryRow("Workspace checks", available, checkStatus, report.outcome == CheckOutcome.FAILED) { onPanel(Panel.CHECKS) }
            if (session.pullRequest != null) {
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) { PrimaryPullRequest(session) }
            }
        }
    }
    if (showList && tasks.isNotEmpty()) {
        RepositoryList(session, ui, live, { showList = false }) { child, panel ->
            showList = false
            if (child != null) open(child, panel) else onPanel(panel)
        }
    }
}

@Composable
private fun SummaryRow(
    label: String,
    enabled: Boolean,
    detail: String? = null,
    alert: Boolean = false,
    open: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = open)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (alert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
}
