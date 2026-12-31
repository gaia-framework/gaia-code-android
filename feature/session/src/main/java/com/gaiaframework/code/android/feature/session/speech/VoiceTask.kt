package com.gaiaframework.code.android.feature.session.speech

import com.gaiaframework.code.VoiceCheckout
import com.gaiaframework.code.VoiceTask
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.permissionOptions
import com.gaiaframework.code.android.feature.session.validWorkspace

/** Validate the selected target again after the Android microphone permission prompt. */
fun WorkbenchState.voiceTask(checkout: VoiceCheckout?): VoiceTask? {
    val draft = newTask ?: return null
    if (draft.textOnly) return null
    val catalog = access ?: return null
    val target = catalog.targets.singleOrNull { it.id == draft.targetId } ?: return null
    if (!catalog.canCreate || dirty || shell != null || draft.attempted != null || draft.allowDebug) return null
    if (!catalog.supportsDelegation(draft.delegation) || !draft.canUseBranch(catalog)) return null
    if (draft.accessMode == "full" || !draft.validWorkspace(catalog)) return null
    if (!catalog.supportsAgentWorkspace(draft.delegation, draft.targetId, draft.agentWorkspace)) return null
    val model = draft.resolvedModel(catalog) ?: return null
    if (model != catalog.model && model !in catalog.models) return null
    if (draft.reasoningEffort != null && draft.reasoningEffort !in catalog.effortsFor(model)) return null
    if (catalog.permissionOptions(target.id).restrict(draft.permissions) != draft.permissions) return null
    val project = browser.projectId?.takeIf { id -> projects?.projects?.any { it.id == id } == true }
    return VoiceTask(
        target.id,
        model,
        draft.reasoningEffort,
        draft.permissions.takeIf { it.enabled },
        project,
        if (target.local) checkout?.base ?: return null else null,
        draft.delegation,
        draft.agentEdits,
        draft.agentWorkspace,
        branchName = draft.requestedBranch,
        accessMode = draft.requestedAccess,
        baseBranch = draft.baseBranch,
        additionalTargetIds = draft.additionalTargetIds,
    )
}
