package com.gaiaframework.code.android.feature.session.projects

import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.android.feature.session.asSummary
import com.gaiaframework.code.android.feature.session.checks.CheckGroupActions
import com.gaiaframework.code.withSnapshot

class LinkedActions internal constructor(
    private val store: SessionStore,
    private val navigation: NavigationActions,
) {
    val groups = CheckGroupActions(store, navigation, ::publish)
    private val ui get() = store.ui
    private val current get() = ui.linked?.takeIf { ui.canLink }

    fun open() {
        if (!ui.canLink || ui.linked != null) return
        store.ui = ui.copy(linked = LinkedTasks(first = ui.selected?.id))
        refresh()
    }

    fun close() {
        if (current == null) return
        store.ui = ui.copy(linked = null)
        navigation.refresh()
    }

    fun openTask(id: String) {
        val pair = current ?: return
        if (pair.locked || pair.details[id]?.session?.id != id) return
        store.ui = ui.copy(linked = null)
        navigation.reconcile(id)
    }

    fun project(id: String?) {
        val pair = current ?: return
        if (pair.locked || id != null && ui.projects?.projects?.none { it.id == id } != false) return
        store.ui = ui.copy(linked = LinkedTasks(projectId = id))
    }

    fun openSaved() {
        val pair = current ?: return
        val saved = ui.savedCheckPair
        if (pair.locked || saved.size != 2) return
        store.ui = ui.copy(linked = LinkedTasks(first = saved[0].sessionId, second = saved[1].sessionId))
        refresh()
    }

    fun forgetSaved() {
        val pair = current ?: return
        val projects = ui.projects ?: return
        if (pair.locked || ui.savedCheckPair.isEmpty()) return
        navigation.project(projects, ProjectChange.UnlinkChecks)
    }

    fun resumePending() {
        val pair = current ?: return
        val access = ui.access ?: return
        val pending = pair.pending(ui)
        if (pair.locked || pending.isEmpty()) return
        send(
            pair,
            pending.associate { entry ->
                val task = requireNotNull(pair.details[entry.sessionId]?.session)
                entry.sessionId to CodeCommand.Review(CodeDecision(task, CodeAction.RERUN, access), entry)
            },
        )
    }

    fun choose(
        index: Int,
        id: String,
    ) {
        val pair = current ?: return
        if (index !in 0..1 || pair.locked || id in pair.ids || pair.choices(ui).none { it.id == id }) return
        val next = if (index == 0) pair.copy(first = id) else pair.copy(second = id)
        store.ui = ui.copy(linked = next.copy(details = emptyMap()))
        if (next.complete) refresh()
    }

    fun refresh() {
        val pair = current ?: return
        if (pair.draft != null) return
        val service = store.api ?: return
        store.once {
            val access = service.sessions.capabilities()
            if (!access.supported || !access.projects || !access.canReview || ui.access?.interactive == true && !access.interactive) {
                throw CodeFailure(403)
            }
            val rows = service.sessions.sessions()
            val projects = service.sessions.projects()
            if (store.api !== service) return@once
            val next = ui.withAccess(access).copy(sessions = rows, projects = projects)
            val choices = pair.choices(next).associateBy { it.id }
            val first = pair.first?.takeIf { it in choices }
            val second = pair.second?.takeIf { it in choices }
            val selection = LinkedTasks(pair.projectId, first, second)
            val results =
                if (selection.complete) {
                    LinkedRequests(service.sessions, access).load(selection.ids.map(choices::getValue))
                } else {
                    emptyMap()
                }
            if (store.api !== service) return@once
            val details =
                results.mapValues { (id, result) ->
                    result.retainRetry(pair.details[id], choices.getValue(id))
                }
            store.ui = next.copy(linked = selection.copy(details = details))
            publish(details)
        }
    }

    private fun LinkedTask.retainRetry(
        previous: LinkedTask?,
        row: CodeSession,
    ): LinkedTask =
        when {
            previous?.retry == null -> this
            previous.session == session -> copy(result = LinkResult.UNCERTAIN, retry = previous.retry)
            result == LinkResult.UNAVAILABLE &&
                previous.session?.version == row.version &&
                previous.session.targetId == row.targetId ->
                previous.copy(checkout = Checkout.UNVERIFIED)
            else -> this
        }

    fun rerun(id: String? = null) {
        val pair = current ?: return
        val access = ui.access ?: return
        val ids = if (id == null) pair.ids else listOf(id)
        if (!pair.complete || pair.draft != null || ids.any { pair.details[it]?.canCheck(ui) != true }) return
        send(
            pair,
            ids.associateWith {
                val session = requireNotNull(pair.details.getValue(it).session)
                CodeCommand.Review(CodeDecision(session, CodeAction.RERUN, access))
            },
            save = id == null && access.linkedChecks,
        )
    }

    fun prepare(id: String) {
        val pair = current ?: return
        val target = pair.details[id] ?: return
        if (pair.locked || pair.peer(id) == null || !target.canReceive(ui)) return
        val destination = target.session ?: return
        val effort = ui.access?.reasoningFor(destination.model, null, destination)
        store.ui = ui.copy(linked = pair.copy(draft = HandoffDraft(id, "", destination.model, effort)))
    }

    fun edit(prompt: String) {
        val pair = current ?: return
        val draft = pair.draft ?: return
        if (prompt.length <= HANDOFF_LIMIT) store.ui = ui.copy(linked = pair.copy(draft = draft.copy(prompt = prompt)))
    }

    fun insertSummary() {
        val pair = current ?: return
        val draft = pair.draft ?: return
        if (draft.prompt.isEmpty()) pair.summary(draft.destination)?.let(::edit)
    }

    fun selectModel(name: String) {
        val pair = current ?: return
        val draft = pair.draft ?: return
        val access = ui.access ?: return
        if (name !in pair.details.getValue(draft.destination).models(access)) return
        if (draft.model == name) return
        val target = pair.details.getValue(draft.destination).session
        val effort = access.reasoningFor(name, null, target)
        store.ui = ui.copy(linked = pair.copy(draft = draft.copy(model = name, reasoningEffort = effort, allowDebug = false)))
    }

    fun selectReasoning(effort: String?) {
        val pair = current ?: return
        val draft = pair.draft ?: return
        val access = ui.access ?: return
        if (effort != null && effort !in access.effortsFor(draft.model)) return
        store.ui = ui.copy(linked = pair.copy(draft = draft.copy(reasoningEffort = effort)))
    }

    fun approveDebug(approved: Boolean) {
        val pair = current ?: return
        val draft = pair.draft ?: return
        if (approved && pair.details[draft.destination]?.canApproveDebug(ui) != true) return
        store.ui = ui.copy(linked = pair.copy(draft = draft.copy(allowDebug = approved)))
    }

    fun cancel() {
        val pair = current ?: return
        store.ui = ui.copy(linked = pair.copy(draft = null))
    }

    fun sendHandoff() {
        val pair = current ?: return
        val draft = pair.draft ?: return
        if (!pair.canSend(ui)) return
        val task = pair.details.getValue(draft.destination).session ?: return
        val effort = draft.reasoningEffort?.takeIf { it in ui.access?.effortsFor(draft.model).orEmpty() }
        val command = CodeCommand.Turn(task, draft.prompt.trim(), draft.model, draft.allowDebug, effort)
        send(pair, mapOf(task.id to command))
    }

    fun retry(id: String) {
        val pair = current ?: return
        val item = pair.details[id] ?: return
        val command = item.retry ?: return
        val eligibility = item.copy(retry = null)
        if (pair.draft != null || command is CodeCommand.Review && !eligibility.canCheck(ui)) return
        if (command is CodeCommand.Turn) {
            val access = ui.access ?: return
            if (!eligibility.canReceive(ui) || command.model !in eligibility.models(access)) return
            if (command.allowDebug && !eligibility.canApproveDebug(ui)) return
            if (command.reasoningEffort != null && command.reasoningEffort !in access.effortsFor(command.model)) return
        }
        send(pair, mapOf(id to command))
    }

    private fun send(
        pair: LinkedTasks,
        commands: Map<String, CodeCommand>,
        save: Boolean = false,
    ) {
        val service = store.api ?: return
        val access = ui.access ?: return
        store.once {
            val bound =
                if (save) {
                    val change = ProjectChange.LinkChecks(requireNotNull(pair.first), requireNotNull(pair.second))
                    val projects = service.sessions.changeProjects(requireNotNull(ui.projects).version, change)
                    if (store.api !== service) return@once
                    store.ui = ui.copy(projects = projects)
                    val saved = pair.pending(ui)
                    if (saved.size != 2) throw CodeFailure(409)
                    saved.associate { entry ->
                        val command = commands.getValue(entry.sessionId) as CodeCommand.Review
                        entry.sessionId to CodeCommand.Review(command.decision, entry)
                    }
                } else {
                    commands
                }
            val updates = LinkedRequests(service.sessions, access).submit(bound, pair)
            if (store.api !== service) return@once
            val draft = pair.draft?.takeIf { updates[it.destination]?.result == null }
            store.ui = ui.copy(linked = pair.copy(details = pair.details + updates, draft = draft))
            publish(updates)
        }
    }

    private fun publish(results: Map<String, LinkedTask>) {
        results.values.forEach { item ->
            val task = item.session ?: return@forEach
            if (ui.selected?.id == task.id) {
                if (task.version >= requireNotNull(ui.selected).version) store.applySnapshot(task, item.checkout)
            } else {
                store.ui = ui.copy(sessions = ui.sessions.withSnapshot(task.asSummary()))
            }
        }
    }
}
