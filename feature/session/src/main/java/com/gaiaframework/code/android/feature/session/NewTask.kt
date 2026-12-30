package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.SessionPermissions
import com.gaiaframework.code.android.feature.session.media.AttachmentDraft
import com.gaiaframework.code.android.feature.session.media.ids
import com.gaiaframework.code.validTaskBranch
import java.util.UUID

data class NewTask(
    val targetId: String,
    val model: String?,
    val prompt: String = "",
    val attempted: CodeCommand.Start? = null,
    val allowDebug: Boolean = false,
    val reasoningEffort: String? = null,
    val permissions: SessionPermissions = SessionPermissions.Off,
    val attachments: List<AttachmentDraft> = emptyList(),
    val sheetId: String = UUID.randomUUID().toString(),
    val delegation: String? = null,
    val agentWorkspace: String? = null,
    val branchName: String = "",
    val accessMode: String = "workspace",
    val baseBranch: String? = null,
    val additionalTargetIds: List<String>? = null,
    val branchOptions: BranchOptions? = null,
) {
    val agentEdits get() = agentWorkspace != null
    val requestedBranch get() = branchName.trim().ifEmpty { null }
    val requestedAccess get() = accessMode.takeUnless { it == "workspace" }

    fun canUseBranch(access: CodeCapabilities): Boolean {
        val branch = requestedBranch ?: return true
        val target = access.targets.singleOrNull { it.id == targetId } ?: return false
        return access.customBranches && validTaskBranch(branch, baseBranch ?: target.branch)
    }

    /** Prefer the draft selection, then the server default. An ambiguous catalog has no implicit choice. */
    fun resolvedModel(access: CodeCapabilities?): String? = model ?: access?.model ?: access?.models?.singleOrNull()

    val retry get() =
        attempted?.takeIf {
            it.targetId == targetId &&
                it.branchName == requestedBranch &&
                it.accessMode == requestedAccess &&
                it.baseBranch == baseBranch &&
                it.additionalTargetIds == additionalTargetIds &&
                it.model == model &&
                it.reasoningEffort == reasoningEffort &&
                it.prompt == prompt.trim() &&
                it.attachmentIds == attachments.ids &&
                it.delegation == delegation &&
                it.agentWorkspace == agentWorkspace &&
                (it.permissions ?: SessionPermissions.Off) == permissions &&
                it.allowDebug == allowDebug
        }
}
