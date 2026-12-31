package com.gaiaframework.code.android.feature.tasks.composer

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.NewTask
import com.gaiaframework.code.android.feature.session.conversation.FOLLOW_UP_LIMIT
import com.gaiaframework.code.android.feature.session.conversation.TaskActions
import com.gaiaframework.code.android.feature.session.conversation.permissionOptions
import com.gaiaframework.code.android.feature.session.media.UploadProgress
import com.gaiaframework.code.android.feature.session.media.inputsFor
import com.gaiaframework.code.android.feature.session.media.invalidFor
import com.gaiaframework.code.android.feature.session.validWorkspace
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
    server: String = "",
) {
    val current = draft.resolvedModel(access)
    val attaching = draft.attachTo != null
    val overLimit = attaching && draft.prompt.trim().length > FOLLOW_UP_LIMIT
    val links = LocalUriHandler.current
    val target = access.targets.singleOrNull { it.id == draft.targetId }
    val valid = access.canCreate && (target != null || draft.chatOnly) && (draft.model == null || draft.model in access.models)
    val inputs = access.inputsFor(current)
    EntryDialog(
        when {
            attaching -> "Attach repository"
            access.repositoryOptional -> "New session"
            else -> "New task"
        },
        "Instructions",
        draft.prompt,
        { model.draft(draft.copy(prompt = it)) },
        when {
            busy -> "Please wait…"
            draft.retry != null -> "Retry"
            attaching -> "Attach and send"
            draft.chatOnly -> "Start chat"
            else -> "Start"
        },
        { model.draft(null) },
        busy,
        valid &&
            !overLimit &&
            draft.validWorkspace(access) &&
            draft.canUseBranch(access) &&
            draft.attachments.invalidFor(inputs) == null &&
            access.supportsDelegation(draft.delegation) &&
            access.supportsAgentWorkspace(draft.delegation, draft.targetId, draft.agentWorkspace),
        customField = {
            val allowMedia = !draft.textOnly && access.mediaInputs.isNotEmpty()
            AttachmentField(model.media, allowMedia, inputs, draft.attachments, !busy, upload) { attach ->
                OutlinedTextField(
                    draft.prompt,
                    { model.draft(draft.copy(prompt = it)) },
                    Modifier.fillMaxWidth(),
                    enabled = !busy,
                    label = { Text(if (draft.chatOnly) "Message" else "Instructions") },
                    isError = overLimit,
                    minLines = 3,
                    maxLines = 6,
                    leadingIcon = attach,
                    trailingIcon = call.takeUnless { draft.textOnly || draft.accessMode == "full" },
                )
            }
        },
        details = {
            if (overLimit) Text("Use up to 4,000 characters.", color = MaterialTheme.colorScheme.error)
            if (attaching) Caption("Continue this chat in one repository. You can’t switch repositories after attaching.")
            if (!valid) Text("Choose an available target and model.", color = MaterialTheme.colorScheme.error)
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            if (!busy && draft.attempted != null) {
                Caption(if (draft.retry != null) "Retry uses the same request ID." else "Changes create a separate request.")
            }
            TaskRepositoryPicker(access, draft, !busy, model::branches, model::draft)
            if (access.managedRepositories) {
                TextButton({ model.repositories.open() }, enabled = !busy) {
                    Text("Import from GitHub")
                }
            }
            if (target != null && !draft.validWorkspace(access)) {
                Text("Review the available permissions, branches and repositories.", color = MaterialTheme.colorScheme.error)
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
            if (target?.accessModes != null) {
                WorkspaceAccess(target, draft.accessMode, !busy, server, links) { model.draft(draft.copy(accessMode = it)) }
            }
            if (!draft.textOnly && draft.accessMode != "read") {
                SessionAccess(access.permissionOptions(draft.targetId), draft.permissions, draft.allowDebug, !busy, false) { turn, grant ->
                    model.draft(draft.copy(allowDebug = turn, permissions = grant))
                }
            }
            if (!draft.textOnly && draft.accessMode != "read") DelegationPicker(access, draft, !busy, model::draft)
        },
    ) {
        model.start()
    }
}
