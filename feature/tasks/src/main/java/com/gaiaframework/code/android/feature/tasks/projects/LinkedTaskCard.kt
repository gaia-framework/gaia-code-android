package com.gaiaframework.code.android.feature.tasks.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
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
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.review.PublicationStatus
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.checks.CheckReport
import com.gaiaframework.code.android.feature.session.checks.resultLabel
import com.gaiaframework.code.android.feature.session.projects.HANDOFF_LIMIT
import com.gaiaframework.code.android.feature.session.projects.HandoffDraft
import com.gaiaframework.code.android.feature.session.projects.LinkResult
import com.gaiaframework.code.android.feature.session.projects.LinkedActions
import com.gaiaframework.code.android.feature.session.projects.LinkedTask
import com.gaiaframework.code.android.feature.session.projects.LinkedTasks
import com.gaiaframework.code.android.feature.tasks.composer.GenerationControls
import com.gaiaframework.code.android.feature.tasks.composer.RepositoryIdentity
import com.gaiaframework.code.android.feature.tasks.questions.DebugApproval

@Composable
internal fun LinkedTaskCard(
    ui: WorkbenchState,
    pair: LinkedTasks,
    id: String,
    item: LinkedTask,
    actions: LinkedActions,
) {
    val task = item.session
    val enabled = !ui.busy && pair.draft == null
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item.result?.let { result ->
                val status =
                    when (result) {
                        LinkResult.ACCEPTED -> "Accepted. Refresh to check progress."
                        LinkResult.UNCERTAIN -> "No confirmation. Retry the same request or refresh."
                        LinkResult.UNAVAILABLE -> "Couldn’t load this task. Refresh to try again."
                        LinkResult.DENIED -> "Task unavailable. Check your access."
                        LinkResult.OUTDATED -> "Task changed. Refresh before trying again."
                        LinkResult.REJECTED -> "Request declined. Refresh and review the task."
                    }
                Text(
                    status,
                    color =
                        if (result ==
                            LinkResult.ACCEPTED
                        ) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                )
            }
            if (task == null) return@Column
            RepositoryIdentity(task.repository, task.branch, task.host)
            Text(task.title, style = MaterialTheme.typography.titleSmall)
            Caption(task.model + " · " + taskStatusLabel(task.state))
            val message = taskMessage(task.state, task.message)
            message?.let { Text(it) }
            task.history.lastOrNull()?.summary?.takeIf { it.isNotBlank() && it.trim() != message }?.let {
                Disclosure("Last agent summary") { it }
            }
            task.review?.let { Evidence(it) }
            if (task.pullRequest != null && ui.access?.canReview == true) {
                PublicationStatus(task, ui.busy, inspectCi = null)
            }
            when {
                item.checkout == Checkout.CHANGED -> Caption("Files changed. Rerun checks before sending a handoff.")
                item.checkout == Checkout.OFFLINE -> Caption("Local Agent offline. Refresh after reconnecting.")
                item.checkout == Checkout.UNVERIFIED -> Caption("Refresh to verify the local checkout.")
                task.queuedPrompt != null -> Caption("Instructions already queued.")
                task.routine != null -> Caption("Routine runs cannot receive handoffs.")
            }
            HorizontalDivider()
            OutlinedButton({ actions.openTask(id) }, Modifier.fillMaxWidth(), enabled = enabled && !pair.uncertain) { Text("Open task") }
            if (item.result == LinkResult.UNCERTAIN) {
                val verified = item.checkout == Checkout.CURRENT || item.checkout == Checkout.CHANGED
                Button({ actions.retry(id) }, Modifier.fillMaxWidth(), enabled = enabled && verified) {
                    Text("Retry request")
                }
            } else {
                OutlinedButton(
                    { actions.rerun(id) },
                    Modifier.fillMaxWidth(),
                    enabled = enabled && item.canCheck(ui),
                ) { Text("Rerun checks") }
            }
            val draft = pair.draft
            if (draft?.destination == id) {
                Handoff(ui, pair, draft, item, actions)
            } else if (item.canReceive(ui) && pair.peer(id) != null) {
                Button({ actions.prepare(id) }, Modifier.fillMaxWidth(), enabled = enabled && !pair.uncertain) {
                    Text("Prepare handoff here")
                }
            }
        }
    }
}

@Composable
private fun Evidence(review: CodeReview) {
    HorizontalDivider()
    Caption("Saved review · " + review.revision.take(10) + if (review.truncated) " · Incomplete" else "")
    if (review.files.isNotEmpty()) {
        Disclosure("Changed files (" + review.files.size + ")") { review.files.joinToString("\n") { it.status + " · " + it.path } }
    }
    val report = remember(review) { CheckReport(review) }
    Text(report.outcome.title, style = MaterialTheme.typography.titleSmall)
    Caption(report.guidance)
    review.checks.forEach { check ->
        Disclosure(check.resultLabel + " · " + check.name) {
            val output = check.output.orEmpty()
            if (output.length > 8000) "…" + output.takeLast(8000) else output.ifBlank { "No output recorded." }
        }
    }
}

@Composable
private fun Disclosure(
    label: String,
    body: () -> String,
) {
    var expanded by remember(label) { mutableStateOf(false) }
    TextButton({ expanded = !expanded }) { Text((if (expanded) "− " else "+ ") + label) }
    if (expanded) {
        SelectionContainer {
            Text(
                body(),
                Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

@Composable
private fun Handoff(
    ui: WorkbenchState,
    pair: LinkedTasks,
    draft: HandoffDraft,
    item: LinkedTask,
    actions: LinkedActions,
) {
    val target = item.session ?: return
    val access = ui.access ?: return
    Text("Send to " + target.repository + " · " + target.branch, style = MaterialTheme.typography.titleSmall)
    OutlinedTextField(
        draft.prompt,
        actions::edit,
        Modifier.fillMaxWidth(),
        enabled = !ui.busy,
        minLines = 3,
        maxLines = 7,
        label = { Text("Instructions") },
        supportingText = { Text(draft.prompt.length.toString() + " / " + HANDOFF_LIMIT) },
    )
    if (pair.summary(target.id) != null) {
        TextButton(actions::insertSummary, enabled = !ui.busy && draft.prompt.isEmpty()) { Text("Insert other task’s summary") }
    }
    val models = item.models(access)
    GenerationControls(
        models,
        draft.model,
        !ui.busy,
        access,
        draft.reasoningEffort,
        actions::selectModel,
        actions::selectReasoning,
    )
    if (item.canApproveDebug(ui)) {
        DebugApproval(draft.allowDebug, !ui.busy, onChange = actions::approveDebug)
    }
    Caption("Review for private details. This starts a new turn that can edit the destination and run checks.")
    Button(actions::sendHandoff, Modifier.fillMaxWidth(), enabled = !ui.busy && pair.canSend(ui)) { Text("Send handoff") }
    TextButton(actions::cancel, enabled = !ui.busy) { Text("Cancel handoff") }
}
