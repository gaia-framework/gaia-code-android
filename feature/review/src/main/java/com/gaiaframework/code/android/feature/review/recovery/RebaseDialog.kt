package com.gaiaframework.code.android.feature.review.recovery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.RebaseSide
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.review.RebaseActions
import com.gaiaframework.code.android.feature.session.review.RebaseReview
import com.gaiaframework.code.android.feature.session.review.canRebase

@Composable internal fun RebaseDialog(
    ui: WorkbenchState,
    review: RebaseReview,
    actions: RebaseActions,
) {
    val plan = review.plan
    val preview = plan.preview
    val enabled = ui.canRebase && !ui.busy && ui.error == null && ui.selected == plan.task
    var confirm by remember(plan) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = actions::close, title = {
        Text(
            when {
                preview.upToDate -> "Branch is up to date"
                confirm -> "Rewrite this branch?"
                preview.ready -> "Rebase ready"
                else -> "Rebase conflicts"
            },
        )
    }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(plan.task.repository + " · " + plan.task.branch, style = MaterialTheme.typography.titleSmall)
            Caption("Task " + preview.head.take(12) + " · Base " + preview.base.take(12))
            Caption("Target " + preview.target.take(12) + " · Commits to replay " + preview.commits)
            when {
                preview.upToDate -> Text("The task already includes the latest target revision. No rebase is needed.")
                confirm -> Text("This rewrites the task’s unpublished commits on the target. Review the result and run checks again.")
                preview.ready -> Text("Review the proposed replay and any choices below. Nothing has been applied or published.")
                preview.conflicts.isEmpty() -> Text("The server could not prepare this rebase. Close and refresh the task.")
                else -> Text("Keep task uses the replayed commit. Keep target uses upstream plus earlier replays.")
            }
            plan.choices.forEach { (id, side) ->
                if (preview.conflicts.none { it.id == id }) {
                    Caption(
                        review.conflicts[id]
                            ?.paths
                            .orEmpty()
                            .joinToString(" → ") + " · " + side.title,
                    )
                }
            }
            preview.conflicts.forEach { item ->
                OutlinedCard {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.kind.replaceFirstChar { it.uppercase() } + " conflict", style = MaterialTheme.typography.titleSmall)
                        item.paths.forEach { Text(it) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RebaseSide.entries.forEach { side ->
                                FilterChip(
                                    plan.choices[item.id] == side,
                                    { actions.choose(review, item.id, side) },
                                    label = { Text(side.title) },
                                    enabled = enabled,
                                )
                            }
                        }
                    }
                }
            }
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        when {
            preview.upToDate -> Unit
            confirm -> Button({ actions.apply(review) }, enabled = enabled) { Text("Apply rebase") }
            preview.ready -> Button({ confirm = true }, enabled = enabled) { Text("Review and apply") }
            else ->
                Button({ actions.preview(review) }, enabled = enabled && plan.complete && preview.conflicts.isNotEmpty()) {
                    Text("Preview choices")
                }
        }
    }, dismissButton = {
        TextButton({ if (confirm) confirm = false else actions.close() }, enabled = !ui.busy) {
            Text(
                if (preview.upToDate) {
                    "Close"
                } else if (confirm) {
                    "Back"
                } else {
                    "Cancel"
                },
            )
        }
    })
}

private val RebaseSide.title get() = if (this == RebaseSide.TASK) "Keep task" else "Keep target"
