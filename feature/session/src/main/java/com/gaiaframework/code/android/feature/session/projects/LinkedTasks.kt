package com.gaiaframework.code.android.feature.session.projects

import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.LinkedCheck
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.checks.CheckGroup

const val HANDOFF_LIMIT = 4000

val WorkbenchState.savedCheckPair: List<LinkedCheck>
    get() {
        if (access?.linkedChecks != true) return emptyList()
        val saved = projects?.linkedChecks.orEmpty()
        return saved
            .takeIf {
                it.size == 2 &&
                    it[0].sessionId != it[1].sessionId &&
                    it[0].requestId != it[1].requestId &&
                    it.all { entry -> entry.requestId.isNotBlank() && entry.version > 0 && entry.revision.isNotBlank() }
            }.orEmpty()
    }

data class HandoffDraft(
    val destination: String,
    val prompt: String,
    val model: String,
    val reasoningEffort: String? = null,
    val allowDebug: Boolean = false,
)

enum class LinkResult {
    ACCEPTED,
    UNCERTAIN,
    DENIED,
    OUTDATED,
    UNAVAILABLE,
    REJECTED,
}

data class LinkedTask(
    val session: CodeSession? = null,
    val checkout: Checkout = Checkout.UNVERIFIED,
    val result: LinkResult? = null,
    internal val retry: CodeCommand? = null,
) {
    private fun ready(ui: WorkbenchState): Boolean {
        val task = session ?: return false
        val access = ui.access ?: return false
        return ui.supportsLinks &&
            ui.error == null &&
            result != LinkResult.ACCEPTED &&
            retry == null &&
            task.state == "review" &&
            task.approval == null &&
            !task.review?.revision.isNullOrBlank() &&
            task.queuedPrompt.isNullOrEmpty() &&
            access.targets.singleOrNull { it.id == task.targetId } != null &&
            ui.linked?.choices(ui)?.any { it.id == task.id && it.version == task.version && it.targetId == task.targetId } == true
    }

    fun canCheck(ui: WorkbenchState) =
        ready(ui) &&
            checkout.allows(CodeAction.RERUN) &&
            CodeAction.RERUN.available(requireNotNull(session), requireNotNull(ui.access))

    fun canReceive(ui: WorkbenchState) =
        ready(ui) &&
            checkout == Checkout.CURRENT &&
            ui.access?.canCreate == true &&
            session?.routine == null &&
            session?.interruptedBase == null

    fun canApproveDebug(ui: WorkbenchState): Boolean {
        val target = ui.access?.targets?.singleOrNull { it.id == session?.targetId } ?: return false
        return target.agentDebug && !target.local && canReceive(ui)
    }

    fun models(access: CodeCapabilities): List<String> {
        val current = session?.model ?: return emptyList()
        return if (access.turnModels && access.models.isNotEmpty()) {
            access.models.distinct()
        } else {
            listOf(current).filter { access.models.isEmpty() || it in access.models }
        }
    }
}

data class LinkedTasks(
    val projectId: String? = null,
    val first: String? = null,
    val second: String? = null,
    val details: Map<String, LinkedTask> = emptyMap(),
    val draft: HandoffDraft? = null,
    val group: CheckGroup = CheckGroup(),
) {
    val ids get() = listOfNotNull(first, second)
    val complete get() = first != null && second != null && first != second
    val uncertain get() = details.values.any { it.result == LinkResult.UNCERTAIN }
    val locked get() = draft != null || uncertain

    fun pending(ui: WorkbenchState): List<LinkedCheck> {
        val saved = ui.savedCheckPair
        if (saved.map { it.sessionId } != ids) return emptyList()
        return saved.filter { entry ->
            val item = details[entry.sessionId] ?: return@filter false
            item.canCheck(ui) && entry.matches(requireNotNull(item.session))
        }
    }

    fun choices(ui: WorkbenchState) =
        ui.sessions.filter { task ->
            val membership = ui.projects?.item(task.id)
            (projectId == null || membership?.projectId == projectId) &&
                (membership?.archivedVersion ?: 0) < task.version
        }

    fun peer(id: String) = details[ids.singleOrNull { it != id }]?.session

    fun summary(id: String) =
        peer(id)
            ?.takeIf { it.state == "review" }
            ?.history
            ?.lastOrNull()
            ?.summary
            ?.takeIf { it.isNotBlank() && it.length <= HANDOFF_LIMIT }

    fun canSend(ui: WorkbenchState): Boolean {
        val handoff = draft ?: return false
        val target = details[handoff.destination] ?: return false
        val access = ui.access ?: return false
        return !uncertain &&
            target.canReceive(ui) &&
            (!handoff.allowDebug || target.canApproveDebug(ui)) &&
            peer(handoff.destination) != null &&
            handoff.prompt.isNotBlank() &&
            handoff.prompt.length <= HANDOFF_LIMIT &&
            handoff.model.isNotBlank() &&
            handoff.model in target.models(access)
    }
}
