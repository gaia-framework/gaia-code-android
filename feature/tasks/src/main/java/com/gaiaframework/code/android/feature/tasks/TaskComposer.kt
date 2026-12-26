package com.gaiaframework.code.android.feature.tasks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ScheduleSend
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTurn
import com.gaiaframework.code.android.feature.session.TaskActions
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.manualPermissions
import com.gaiaframework.code.android.feature.session.nextPermissions
import com.gaiaframework.code.android.feature.session.permissionOptions
import com.gaiaframework.code.android.feature.session.savedPermissions

@Composable internal fun TaskComposer(
    session: CodeSession,
    ui: WorkbenchState,
    model: TaskActions,
    call: (@Composable () -> Unit)?,
) {
    val request = ui.proposal
    val question = session.question?.takeIf { ui.access?.questions == true && request == null }
    val queued = session.queuedPrompt
    val latest = session.history.lastOrNull()
    val context = if (session.compaction?.state == "compacting") null else latest?.activity?.currentContext?.percent
    var later by rememberSaveable(question?.id) { mutableStateOf(false) }
    val composing =
        when {
            request != null || queued != null -> false
            question == null -> session.canQueue || session.resumable
            else -> later && session.canQueue
        }
    val ready = !ui.busy && !ui.dirty && ui.shell == null
    val length = ui.taskDraft.trim().length
    val submit = ready && length in 1..4000
    if (request != null) ToolApprovalCard(request, ui, model)
    ui.savedPermissions?.let { grant ->
        key(session.id, session.version) {
            SavedPermissions(grant, !ui.busy) { model.revokePermissions(session.id, session.version) }
        }
    }
    if (question != null) InlineQuestion(ui, model, question, !later) { later = !later }
    if (queued != null) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val reasoning = session.queuedReasoningEffort?.let { " · " + effortName(it) }.orEmpty()
                Text("Up next · ${session.queuedModel ?: session.model}$reasoning", style = MaterialTheme.typography.labelLarge)
                Text(queued, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (composing) {
        OutlinedTextField(
            ui.taskDraft,
            model::draft,
            Modifier.fillMaxWidth(),
            enabled = !ui.busy,
            label = { Text(if (session.canQueue) "Queue a follow-up" else "Follow-up instructions") },
            isError = length > 4000,
            maxLines = 4,
            shape = MaterialTheme.shapes.large,
            trailingIcon = call,
        )
        if (length > 4000) Text("Use up to 4,000 characters.", color = MaterialTheme.colorScheme.error)
    }
    if (composing || session.stoppable || context != null || call != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                val access = ui.access
                if (composing && access != null) {
                    val current = ui.composerModel ?: session.model
                    val models = if (access.canChooseTurnModel) access.models else listOf(current)
                    GenerationControls(
                        models,
                        current,
                        !ui.busy,
                        access,
                        ui.turnEffort,
                        model::chooseModel,
                        model::chooseReasoning,
                    )
                }
            }
            if (composing && ui.manualPermissions) {
                key(session.id, session.version) {
                    SessionAccess(ui.permissionOptions, ui.nextPermissions, ui.allowDebug, !ui.busy, true, model::permissions)
                }
            }
            if (latest != null && context != null) ContextButton(latest, context)
            if (!composing) call?.invoke()
            if (session.stoppable) {
                FilledIconButton(
                    onClick = { model.task(stop = true) },
                    enabled = !ui.busy,
                    colors =
                        IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                ) {
                    Icon(Icons.Filled.Stop, "Stop task", Modifier.size(24.dp))
                }
            }
            if (composing) {
                val attempt = session.attempt?.takeIf { session.canQueue }
                if (attempt == null) {
                    FilledIconButton({ model.task() }, enabled = submit) {
                        Icon(Icons.Outlined.ArrowUpward, "Send follow-up", Modifier.size(24.dp))
                    }
                } else if (length > 0) {
                    FilledIconButton({ model.queue(attempt) }, enabled = submit) {
                        Icon(Icons.AutoMirrored.Outlined.ScheduleSend, "Queue follow-up", Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}

@Composable private fun ContextButton(
    turn: CodeTurn,
    percent: Int,
) {
    val run = turn.activity ?: return
    val budget = run.currentContext ?: return
    val label = budget.displayPercent(percent)
    var inspect by rememberSaveable(run.id) { mutableStateOf(false) }
    Row(
        Modifier
            .semantics { contentDescription = "Context used on last request, $label. Inspect run details" }
            .clickable(role = Role.Button) { inspect = true }
            .padding(horizontal = 8.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        CircularProgressIndicator(
            progress = { budget.inputTokens.toFloat() / budget.usableTokens },
            modifier = Modifier.size(15.dp),
            strokeWidth = 2.dp,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (inspect) RunInspector(run, turn.model, turn.reasoningEffort) { inspect = false }
}
