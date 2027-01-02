package com.gaiaframework.code.android.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.acknowledgment
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.showsFollowUp
import com.gaiaframework.code.android.feature.session.projects.NavigationActions
import com.gaiaframework.code.android.feature.session.review.ReviewActions

@Composable
internal fun FailureRecoveryCard(
    task: CodeSession,
    description: String,
    ui: WorkbenchState,
    review: ReviewActions,
    navigation: NavigationActions,
    onPanel: (Panel) -> Unit,
    focus: () -> Unit,
) {
    val access = ui.access ?: return
    val ready = ui.verified && !ui.reconnecting && ui.scope == ReviewScope.BRANCH && ui.range == null
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(description, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (task.canContinue == false) Text("The checkout is unavailable. Check access or start a new task.")
            if (!ready) Text("Reconnect the host and review the current branch before retrying.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (Panel.CHANGES in ui.panels) TextButton({ onPanel(Panel.CHANGES) }) { Text("View changes") }
                if (Panel.CHECKS in ui.panels && task.review?.checks?.isNotEmpty() == true) {
                    TextButton({ onPanel(Panel.CHECKS) }) { Text("View check output") }
                }
                if (CodeAction.RERUN.available(task, access)) {
                    OutlinedButton({
                        review.decide(CodeDecision(task, CodeAction.RERUN, access))
                    }, enabled = ui.reviewActionsEnabled && ready) {
                        Text(if (task.state == "failed") "Retry check" else "Rerun checks")
                    }
                }
                if (task.resumable && ui.showsFollowUp(null)) {
                    OutlinedButton(focus, enabled = !ui.busy) { Text("Continue") }
                }
            }
            FailureOrganization(ui, task, navigation)
        }
    }
}

@Composable
private fun FailureOrganization(
    ui: WorkbenchState,
    task: CodeSession,
    navigation: NavigationActions,
) {
    val access = ui.access ?: return
    val catalog = ui.projects ?: return
    task.acknowledgment(access, catalog)?.let { change ->
        val explanation =
            if (change.acknowledged) {
                "Clear this alert and keep the task in Recent. The failure stays in history."
            } else {
                "Alert cleared. The failure remains in history."
            }
        Text(explanation, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        TextButton({ navigation.project(catalog, change) }, enabled = !ui.busy) {
            Text(if (change.acknowledged) "Acknowledge failure" else "Undo acknowledgment")
        }
    }
    if (access.archive && !task.active) {
        val archive = !catalog.archived(task)
        TextButton({
            navigation.project(catalog, ProjectChange.Archive(task, archive))
        }, enabled = !ui.busy && !ui.dirty && ui.shell == null) {
            Text(if (archive) "Archive session" else "Restore session")
        }
    }
}
