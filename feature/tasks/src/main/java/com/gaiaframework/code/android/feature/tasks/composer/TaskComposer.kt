package com.gaiaframework.code.android.feature.tasks.composer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ScheduleSend
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.feature.session.StopState
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.FOLLOW_UP_LIMIT
import com.gaiaframework.code.android.feature.session.conversation.TaskActions
import com.gaiaframework.code.android.feature.session.conversation.canSteer
import com.gaiaframework.code.android.feature.session.conversation.manualPermissions
import com.gaiaframework.code.android.feature.session.conversation.nextPermissions
import com.gaiaframework.code.android.feature.session.conversation.permissionOptions
import com.gaiaframework.code.android.feature.session.conversation.savedPermissions
import com.gaiaframework.code.android.feature.session.conversation.showsFollowUp
import com.gaiaframework.code.android.feature.session.media.inputsFor
import com.gaiaframework.code.android.feature.session.media.invalidFor
import com.gaiaframework.code.android.feature.tasks.activity.InlineQuestion
import com.gaiaframework.code.android.feature.tasks.activity.currentContext
import com.gaiaframework.code.android.feature.tasks.media.AttachmentField
import com.gaiaframework.code.android.feature.tasks.media.SavedFiles
import com.gaiaframework.code.android.feature.tasks.questions.OpenQuestionButton
import com.gaiaframework.code.android.feature.tasks.questions.QuestionReader
import com.gaiaframework.code.android.feature.tasks.questions.ToolApprovalCard

@Composable internal fun TaskComposer(
    session: CodeSession,
    ui: WorkbenchState,
    model: TaskActions,
    editor: FollowUpEditor,
    call: (@Composable () -> Unit)?,
    liveControls: (@Composable () -> Unit)?,
) {
    val stopping = session.state == "stopping" || ui.stopState == StopState.REQUESTED
    val request = ui.proposal?.takeUnless { stopping }
    val question = session.question?.takeIf { !stopping && ui.access?.questions == true }
    var viewingQuestion by remember(session.id, request?.id, question?.id) { mutableStateOf(false) }
    val showApproval = request != null && (question == null || !viewingQuestion)
    val queued = session.queuedPrompt?.takeUnless { stopping }
    val latest = session.history.lastOrNull()
    val context =
        remember(session.compaction?.state, latest?.activity) {
            if (session.compaction?.state == "compacting") null else latest?.activity?.currentContext
        }
    val later = editor.later
    var reading by rememberSaveable(session.id, question?.id, request?.id) { mutableStateOf(false) }
    if (reading && question != null) {
        QuestionReader(ui, model, question, liveControls) { reading = false }
    }
    val composing = ui.showsFollowUp(editor.deferredQuestionId)
    val ready = !ui.busy && !ui.dirty && ui.shell == null
    val length = ui.taskDraft.trim().length
    val inputs = ui.access.inputsFor(ui.composerModel)
    val submit = ready && length in 1..FOLLOW_UP_LIMIT && ui.attachments.invalidFor(inputs) == null
    val showSteer = composing && ui.canSteer && length > 0
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val scale = density.fontScale.coerceAtLeast(1f)
        // An IME resize must not remove the field while the user is typing.
        val keyboard = with(density) { WindowInsets.ime.getBottom(this).toDp() }
        val short = maxHeight + keyboard < 185.dp * scale.coerceAtMost(1.4f)
        val shortcut = short && question != null && (!later || request != null)
        val approvalShortcut = short && request != null && !ui.decisionPending
        val approvalLabel = maxWidth >= 280.dp * scale + 144.dp
        val minimumModel = 124.dp * scale
        val runButtons = if (showSteer && session.canQueue) 152.dp * scale else 96.dp * scale
        val controls =
            (if (ui.manualPermissions) 80.dp * scale else 0.dp) +
                (if (context != null) 48.dp else 0.dp) +
                (if (showSteer) runButtons else 48.dp) +
                (if (session.stoppable) 48.dp else 0.dp)
        val showPicker = composing && queued == null
        val stacked = showPicker && maxWidth < minimumModel + controls
        val contextByModel = stacked && showSteer
        val picker: @Composable () -> Unit = {
            val access = ui.access
            if (showPicker && access != null) {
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

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Keep the action row reachable with a long prompt, an approval, or the keyboard open.
            Column(
                modifier =
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(
                            key(session.id, question?.id, ui.questionDrafts?.index, showApproval) { rememberScrollState() },
                        ),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (stopping || ui.stopState != null) StopStatus(ui.stopState)
                if (showApproval && !reading && !approvalShortcut) {
                    val viewQuestion: (() -> Unit)? = question?.let { { viewingQuestion = true } }
                    ToolApprovalCard(request, ui, model, viewQuestion)
                }
                ui.savedPermissions?.let { grant ->
                    key(session.id, session.version) {
                        SavedPermissions(grant, !ui.busy) { model.revokePermissions(session.id, session.version) }
                    }
                }
                if (question != null && !showApproval && !shortcut && !reading) {
                    InlineQuestion(ui, model, question, request != null || !later, liveControls != null, expand = { reading = true }) {
                        if (request != null) viewingQuestion = false else editor.later = !later
                    }
                }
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
                            SavedFiles(session.id, session.queuedAttachments, model.media, pending = true)
                        }
                    }
                }
                if (composing) {
                    val attachable = (session.canQueue || session.resumable) && ui.access?.mediaInputs?.isNotEmpty() == true
                    val upload = ui.upload.takeIf { ui.newTask == null }
                    AttachmentField(model.media, attachable, inputs, ui.attachments, !ui.busy, upload) { attach ->
                        FollowUpField(editor, session, ui, call, attach) { model.editFollowUp(session, editor.deferredQuestionId, it) }
                    }
                }
                if (contextByModel && latest != null && context != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { picker() }
                        ContextButton(latest, context)
                    }
                } else if (stacked) {
                    picker()
                }
            }
            if (shortcut || approvalShortcut || composing || session.stoppable || stopping || context != null || call != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (approvalShortcut) {
                        ToolApprovalCard(request, ui, model, compact = true, showLabel = approvalLabel)
                    }
                    if (shortcut) {
                        Box(Modifier.weight(1f)) { OpenQuestionButton { reading = true } }
                    } else if (!stacked) {
                        Box(Modifier.weight(1f)) { picker() }
                    }
                    if (composing && ui.manualPermissions) {
                        key(session.id, session.version) {
                            SessionAccess(ui.permissionOptions, ui.nextPermissions, ui.allowDebug, !ui.busy, true, model::permissions)
                        }
                    }
                    if (stacked) Spacer(Modifier.weight(1f))
                    if (!contextByModel && latest != null && context != null) ContextButton(latest, context)
                    if (!composing) call?.invoke()
                    if (session.stoppable && !stopping) {
                        FilledIconButton(
                            onClick = { model.stop(session) },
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
                    if (showSteer) {
                        SteerActions(
                            enabled = submit,
                            steer = { model.steer(session, editor.deferredQuestionId) },
                            queue = session.attempt?.takeIf { session.canQueue }?.let { attempt -> { model.queue(attempt) } },
                        )
                    } else if (composing) {
                        val attempt = session.attempt
                        if (session.resumable) {
                            FilledIconButton({ model.task() }, enabled = submit) {
                                Icon(Icons.Outlined.ArrowUpward, "Send follow-up", Modifier.size(24.dp))
                            }
                        } else if (session.canQueue && attempt != null && length > 0) {
                            FilledIconButton({ model.queue(attempt) }, enabled = submit) {
                                Icon(Icons.AutoMirrored.Outlined.ScheduleSend, "Queue follow-up", Modifier.size(22.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SteerActions(
    enabled: Boolean,
    steer: () -> Unit,
    queue: (() -> Unit)?,
) {
    val padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    Button(
        onClick = steer,
        enabled = enabled,
        contentPadding = padding,
        modifier =
            Modifier.padding(start = 4.dp).semantics {
                contentDescription = "Steer current run"
                onClick(label = "Apply guidance now", action = null)
            },
    ) { Text("Steer") }

    if (queue != null) {
        FilledTonalButton(
            onClick = queue,
            enabled = enabled,
            contentPadding = padding,
            modifier =
                Modifier.padding(start = 8.dp).semantics {
                    contentDescription = "Queue follow-up"
                    onClick(label = "Send after this run", action = null)
                },
        ) { Text("Queue") }
    }
}

@Composable private fun StopStatus(state: StopState?) {
    val label =
        when (state) {
            null, StopState.REQUESTED -> "Stopping task…"
            StopState.UNCERTAIN -> "Checking whether the task stopped…"
            StopState.STILL_RUNNING -> "Still running. Tap Stop to try again."
            StopState.CHANGED -> "This task changed. Review the current run before stopping it."
        }
    Text(
        label,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
