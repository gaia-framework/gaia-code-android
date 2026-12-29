package com.gaiaframework.code.android.feature.tasks.composer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.SessionPermissions
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.NewTask
import com.gaiaframework.code.android.feature.session.conversation.TaskActions
import com.gaiaframework.code.android.feature.session.conversation.permissionOptions
import com.gaiaframework.code.android.feature.session.media.UploadProgress
import com.gaiaframework.code.android.feature.session.media.inputsFor
import com.gaiaframework.code.android.feature.session.media.invalidFor
import com.gaiaframework.code.android.feature.tasks.agents.DelegationPicker
import com.gaiaframework.code.android.feature.tasks.media.AttachmentField

@Composable fun Start(
    access: CodeCapabilities,
    model: TaskActions,
    draft: NewTask,
    busy: Boolean = false,
    error: String? = null,
    call: (@Composable () -> Unit)? = null,
    upload: UploadProgress? = null,
) {
    val valid = access.canCreate && access.targets.any { it.id == draft.targetId } && (draft.model == null || draft.model in access.models)
    val current = draft.model ?: access.model ?: access.models.singleOrNull()
    val inputs = access.inputsFor(current)
    EntryDialog(
        "New task",
        "Instructions",
        draft.prompt,
        { model.draft(draft.copy(prompt = it)) },
        if (busy) {
            "Please wait…"
        } else if (draft.retry != null) {
            "Retry"
        } else {
            "Start"
        },
        { model.draft(null) },
        busy,
        valid &&
            draft.attachments.invalidFor(inputs) == null &&
            access.supportsDelegation(draft.delegation) &&
            access.supportsAgentWorkspace(draft.delegation, draft.targetId, draft.agentWorkspace),
        customField = {
            AttachmentField(model.media, access.mediaInputs.isNotEmpty(), inputs, draft.attachments, !busy, upload) { attach ->
                OutlinedTextField(
                    draft.prompt,
                    { model.draft(draft.copy(prompt = it)) },
                    Modifier.fillMaxWidth(),
                    enabled = !busy,
                    label = { Text("Instructions") },
                    minLines = 3,
                    maxLines = 6,
                    leadingIcon = attach,
                    trailingIcon = call,
                )
            }
        },
        details = {
            if (!valid) Text("Choose an available target and model.", color = MaterialTheme.colorScheme.error)
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            if (!busy && draft.attempted != null) {
                Caption(if (draft.retry != null) "Retry uses the same request ID." else "These changes start a separate task.")
            }
            GenerationControls(
                models = access.models,
                selected = current ?: "Default",
                enabled = !busy,
                access = access,
                effort = draft.reasoningEffort,
                chooseModel = { model.draft(draft.copy(model = it, allowDebug = false)) },
                chooseEffort = { model.draft(draft.copy(reasoningEffort = it)) },
            )
            Text("Repository and host", style = MaterialTheme.typography.labelLarge)
            Column(Modifier.selectableGroup()) {
                access.targets.forEach { t ->
                    val selected = draft.targetId == t.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .selectable(selected, enabled = !busy, role = Role.RadioButton) {
                                if (!selected) {
                                    model.draft(draft.copy(targetId = t.id, allowDebug = false, permissions = SessionPermissions.Off))
                                }
                            }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected, null)
                        Column(Modifier.padding(start = 12.dp)) {
                            RepositoryIdentity(t.name, t.branch, t.host)
                            if (t.local) {
                                Caption("Uses an approved local checkout. Only configured checks can run.")
                            } else {
                                Caption("GAIA runs this task in a separate checkout on the managed server.")
                            }
                        }
                    }
                }
            }
            SessionAccess(access.permissionOptions(draft.targetId), draft.permissions, draft.allowDebug, !busy, false) { turn, grant ->
                model.draft(draft.copy(allowDebug = turn, permissions = grant))
            }
            DelegationPicker(access, draft, !busy, model::draft)
        },
    ) {
        model.start()
    }
}
