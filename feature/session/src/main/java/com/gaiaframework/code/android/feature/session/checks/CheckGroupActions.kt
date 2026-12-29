package com.gaiaframework.code.android.feature.session.checks

import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeSessions
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.android.feature.session.projects.LinkResult
import com.gaiaframework.code.android.feature.session.projects.LinkedRequests
import com.gaiaframework.code.android.feature.session.projects.LinkedTask
import com.gaiaframework.code.android.feature.session.projects.NavigationActions
import kotlinx.coroutines.CancellationException

class CheckGroupActions internal constructor(
    private val store: SessionStore,
    private val navigation: NavigationActions,
    private val publish: (Map<String, LinkedTask>) -> Unit,
) {
    private val ui get() = store.ui
    private val current get() = ui.linked?.takeIf { ui.canLink && ui.canCheckGroups && !it.locked }

    fun toggle(id: String) {
        val pair = current ?: return
        if (!ui.projects?.checkBatch.isNullOrEmpty()) return
        val selection = pair.group.selection
        val next =
            when {
                id in selection -> selection - id
                selection.size >= 8 || pair.choices(ui).none { it.id == id && it.state == "review" } -> return
                else -> selection + id
            }
        store.ui = ui.copy(linked = pair.copy(group = CheckGroup(selection = next)))
    }

    fun open(id: String) {
        val pair = current ?: return
        if (ui.projects?.checkBatch?.none { it.sessionId == id } != false || pair.choices(ui).none { it.id == id }) return
        store.ui = ui.copy(linked = null)
        navigation.reconcile(id)
    }

    fun forget() {
        val pair = current ?: return
        val projects = ui.projects?.takeIf { it.checkBatch.isNotEmpty() } ?: return
        val api = store.api?.sessions ?: return
        store.once {
            authorize(api)
            val next = api.changeProjects(projects.version, ProjectChange.ForgetCheckBatch)
            ensureConnected(api)
            if (next.version <= projects.version || next.checkBatch.isNotEmpty()) throw CodeFailure(409)
            val group = CheckGroup(notice = "Group cleared. Running tasks continue.")
            store.ui = ui.copy(projects = next, linked = pair.copy(group = group))
        }
    }

    fun refresh() = inspect(resultsOnly = true)

    fun run() = inspect(resultsOnly = false)

    private fun inspect(resultsOnly: Boolean) {
        val pair = current ?: return
        val projects = ui.projects ?: return
        val api = store.api?.sessions ?: return
        val saved = projects.checkBatch.isNotEmpty()
        val ids = if (saved) projects.checkBatch.map { it.sessionId } else pair.group.selection
        if (saved && !projects.validCheckBatch || !saved && resultsOnly || ids.size !in 2..8) return
        val rows = pair.groupRows(ui, ids)
        if (rows.size != ids.size || rows.distinctBy { it.id }.size != ids.size) return
        store.once {
            update(pair.group.copy(results = emptyMap(), notice = null))
            val access = authorize(api)
            if (saved) confirm(api, projects)
            val items = loadGroup(api, access, rows)
            if (resultsOnly) {
                showResults(api, projects, items)
                return@once
            }
            val catalog = if (saved) projects else save(api, projects, rows, items)
            dispatch(api, catalog, items)
        }
    }

    private suspend fun loadGroup(
        api: CodeSessions,
        access: CodeCapabilities,
        rows: List<CodeSession>,
    ): Map<String, LinkedTask> {
        val worker = LinkedRequests(api, access)
        val items = rows.chunked(2).flatMap { chunk -> worker.load(chunk).toList() }.toMap()
        ensureConnected(api)
        if (items.values.any { it.result == LinkResult.DENIED }) throw CodeFailure(403)
        return items
    }

    private suspend fun showResults(
        api: CodeSessions,
        projects: CodeProjects,
        items: Map<String, LinkedTask>,
    ) {
        confirm(api, projects)
        val results = projects.checkBatch.associate { it.sessionId to it.result(items.getValue(it.sessionId)) }
        update(CheckGroup(results = results, notice = "Latest results for these revisions. Refresh again while tasks are running."))
        publish(items)
    }

    private suspend fun save(
        api: CodeSessions,
        projects: CodeProjects,
        rows: List<CodeSession>,
        items: Map<String, LinkedTask>,
    ): CodeProjects {
        if (items.values.any { !it.canCheck(ui) }) throw CodeFailure(409)
        val reviews = rows.map { requireNotNull(items[it.id]?.session) }
        val catalog = api.changeProjects(projects.version, ProjectChange.SaveCheckBatch(reviews))
        ensureConnected(api)
        if (!catalog.validCheckBatch ||
            catalog.version <= projects.version ||
            catalog.checkBatch.size != reviews.size ||
            catalog.checkBatch.zip(reviews).any { (receipt, task) -> !receipt.matches(task) }
        ) {
            throw CodeFailure(409)
        }
        store.ui = ui.copy(projects = catalog)
        return catalog
    }

    private suspend fun dispatch(
        api: CodeSessions,
        catalog: CodeProjects,
        items: Map<String, LinkedTask>,
    ) {
        val status = mutableMapOf<String, String>()
        val pending =
            catalog.checkBatch.filter { receipt ->
                val item = items.getValue(receipt.sessionId)
                val ready = item.canCheck(ui) && receipt.matches(requireNotNull(item.session))
                status[receipt.sessionId] = if (ready) "Not sent" else "Skipped · review changed or unavailable"
                ready
            }
        var accepted = 0
        update(CheckGroup(results = status.toMap()))
        for (chunk in pending.chunked(2)) {
            // Re-read both the grant and the saved IDs before every pair, including after a reconnect.
            val access = authorize(api)
            confirm(api, catalog)
            val commands =
                chunk.associate { receipt ->
                    val task = requireNotNull(items.getValue(receipt.sessionId).session)
                    receipt.sessionId to CodeCommand.Review(CodeDecision(task, CodeAction.RERUN, access), receipt)
                }
            val result = LinkedRequests(api, access).submitChecks(commands, items)
            ensureConnected(api)
            if (result.values.any { it.result == LinkResult.DENIED }) throw CodeFailure(403)
            status.putAll(result.mapValues { it.value.requestStatus })
            accepted += result.values.count { it.result == LinkResult.ACCEPTED }
            update(CheckGroup(results = status.toMap()))
            publish(result)
        }
        val notice =
            if (pending.isEmpty()) {
                "No unchanged reviews remain. Refresh results to see the latest checks."
            } else {
                "$accepted of ${pending.size} requests accepted. Refresh results to see the checks."
            }
        update(CheckGroup(results = status, notice = notice))
    }

    private fun update(group: CheckGroup) {
        val pair = ui.linked ?: return
        store.ui = ui.copy(linked = pair.copy(group = group))
    }

    private suspend fun authorize(api: CodeSessions): CodeCapabilities {
        val access = api.capabilities()
        ensureConnected(api)
        if (!access.allowsGroups(requireNotNull(ui.access))) throw CodeFailure(403)
        store.ui = ui.withAccess(access)
        return access
    }

    private suspend fun confirm(
        api: CodeSessions,
        catalog: CodeProjects,
    ) {
        val current = api.projects()
        ensureConnected(api)
        if (current != catalog) {
            store.ui = ui.copy(projects = current)
            update(CheckGroup(notice = "The saved group or projects changed. Refresh linked tasks before continuing."))
            throw CodeFailure(409)
        }
    }

    private fun ensureConnected(api: CodeSessions) {
        if (store.api?.sessions !== api || ui.linked == null) throw CancellationException("Connection changed")
    }
}
