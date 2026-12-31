package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.CHAT_TARGET
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.RepositorySelection
import com.gaiaframework.code.SessionPermissions
import com.gaiaframework.code.android.feature.session.media.AttachmentDraft
import com.gaiaframework.code.android.feature.session.media.ids
import com.gaiaframework.code.validTaskBranch
import java.util.UUID

data class NewTask(
    val targetId: String,
    val model: String?,
    val prompt: String = "",
    val attempted: CodeCommand? = null,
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
    val attachTo: CodeSession? = null,
) {
    val chatOnly get() = targetId == CHAT_TARGET
    val textOnly get() = chatOnly || attachTo != null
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

    internal fun selection() = RepositorySelection(targetId, requestedBranch, requestedAccess, baseBranch, additionalTargetIds)

    val retry: CodeCommand? get() =
        when (val command = attempted) {
            is CodeCommand.Start -> command.takeIf { attachTo == null && matchesStart(it) }
            is CodeCommand.Turn -> command.takeIf { matchesAttachment(it) }
            else -> null
        }

    private fun matchesAttachment(turn: CodeCommand.Turn): Boolean {
        val expected = turn.attach ?: return false
        return turn.session == attachTo &&
            turn.prompt == prompt.trim() &&
            turn.model == model &&
            turn.reasoningEffort == reasoningEffort &&
            expected.targetId == targetId &&
            expected.branchName == requestedBranch &&
            expected.baseBranch == baseBranch &&
            expected.accessMode == requestedAccess &&
            expected.additionalTargetIds == additionalTargetIds
    }

    private fun matchesStart(it: CodeCommand.Start): Boolean =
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
