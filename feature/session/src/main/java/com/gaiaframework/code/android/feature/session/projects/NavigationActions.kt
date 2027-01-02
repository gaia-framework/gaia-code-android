package com.gaiaframework.code.android.feature.session.projects

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeHandoff
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.RelatedTask
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.acknowledgment
import com.gaiaframework.code.android.core.domain.WorkspaceRepository
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.asSummary
import com.gaiaframework.code.android.feature.session.connection.RECONNECT
import com.gaiaframework.code.android.feature.session.editor.EditorActions
import com.gaiaframework.code.validSessionTitle
import com.gaiaframework.code.withSnapshot
import kotlinx.coroutines.CancellationException
import java.io.IOException

class NavigationActions internal constructor(
    private val store: SessionStore,
    private val editor: EditorActions,
) {
    private var listRead = 0L

    fun dismiss() {
        store.ui = store.ui.copy(error = null)
    }

    fun filter(browser: SessionBrowser) {
        val ui = store.ui
        store.ui =
            ui.copy(
                browser = browser,
                sessionFilter = if (browser.archived != ui.browser.archived) SessionFilter.ALL else ui.sessionFilter,
            )
    }

    fun filterStatus(filter: SessionFilter) {
        store.ui = store.ui.copy(sessionFilter = filter)
    }

    private suspend fun loadList(service: WorkspaceRepository) {
        val read = ++listRead
        val owner = store.generation
        val list = service.sessions.sessions()
        if (owner != store.generation || store.api !== service || listRead != read) return
        val projects = if (store.ui.access?.projects == true) service.sessions.projects() else null
        if (owner != store.generation || store.api !== service || listRead != read) return
        val updated = store.ui.copy(sessions = list, projects = projects)
        val linked =
            updated.linked?.takeIf { pair ->
                val choices = pair.choices(updated).associateBy { it.id }
                pair.ids.all { id ->
                    val row = choices[id] ?: return@all false
                    val task = pair.details[id]?.session
                    task == null || row.targetId == task.targetId
                }
            }
        store.ui = updated.copy(linked = linked, reconnecting = false, sidebarStale = false)
    }

    internal suspend fun reloadRepositories(
        service: WorkspaceRepository,
        removedTarget: String? = null,
    ) {
        val owner = store.generation
        val access = service.sessions.capabilities()
        if (owner != store.generation || store.api !== service || !retainAccess(access, removedTarget)) return
        store.ui = store.ui.withAccess(access)
        loadList(service)
    }

    fun openHandoff(route: CodeHandoff) {
        if (store.ui.busy || store.ui.access == null) return
        if (!route.matches(store.ui.server)) {
            store.ui = store.ui.copy(error = "Connect to the same GAIA server to open this session.")
            return
        }
        openSessionLink(route.sessionId)
    }

    fun openSessionLink(sessionId: String) {
        if (CodeHandoff.link(sessionId) == null || store.ui.busy || store.ui.access == null) return
        if (!store.ui.canStartRoutine ||
            store.ui.linked != null ||
            store.ui.newTask != null ||
            store.ui.question.isNotBlank() ||
            store.ui.line.isNotBlank() ||
            store.ui.attachments.isNotEmpty() ||
            store.ui.restore != null
        ) {
            store.ui = store.ui.copy(error = "Finish your draft, review or terminal session before reopening from GAIA.")
            return
        }
        reconcile(sessionId)
    }

    fun refresh() = reconcile(null, foreground = store.ui.selected == null)

    fun openRelated(
        parentId: String,
        child: RelatedTask,
        destination: Panel = Panel.TASK,
    ) {
        val ui = store.ui
        val parent = ui.selected ?: return
        if (!ui.canOpenRelated || parent.id != parentId || parent.relatedTasks.singleOrNull { it.id == child.id } != child) return
        if (destination !in setOf(Panel.TASK, Panel.CHANGES, Panel.CHECKS)) return
        reconcile(child.id, related = child, destination = destination)
    }

    /** Open only the task returned for this draft and preserve typed instructions for manual review. */
    fun openVoiceTask(id: String) {
        val draft = store.ui.newTask ?: return
        val service = store.api ?: return
        if (store.ui.busy || store.ui.dirty || store.ui.shell != null) return
        store.once {
            val result = service.sessions.detail(id)
            if (service !== store.api || store.ui.newTask != draft) return@once
            if (result.targetId != draft.targetId) throw CodeFailure(409)
            if (store.adoptVoiceTask(result, draft)) loadList(service)
        }
    }

    internal fun reconcile(
        requested: String?,
        foreground: Boolean = false,
        related: RelatedTask? = null,
        destination: Panel = Panel.TASK,
    ) {
        val service = store.api ?: return
        store.once(onFailure = if (foreground) ::readFailed else store::handle) {
            val access = service.sessions.capabilities()
            if (store.api !== service || !retainAccess(access)) return@once
            store.ui = store.ui.withAccess(access)
            loadList(service)
            if (requested == null) refreshSelection(service) else openRequested(service, access, requested, related)
            if (related != null &&
                store.api === service &&
                store.ui.selected?.id == related.id &&
                destination in store.ui.panels
            ) {
                store.ui = store.ui.copy(panel = destination)
            }
        }
    }

    private suspend fun openRequested(
        service: WorkspaceRepository,
        access: CodeCapabilities,
        requested: String,
        related: RelatedTask?,
    ) {
        val entry = store.ui.sessions.singleOrNull { it.id == requested }
        if (entry == null || access.archive && store.ui.projects?.archived(entry) == true) {
            if (store.ui.selected?.id == requested) store.clearSelection()
            store.ui = store.ui.copy(error = "This session is unavailable for the connected account.")
            return
        }
        if (related != null && (!access.canReview || entry.targetId != related.targetId)) throw CodeFailure(409)
        val detail = service.sessions.detail(requested)
        if (detail.id != requested || detail.version < entry.version || detail.targetId != entry.targetId) throw CodeFailure(409)
        if (related != null && (detail.targetId != related.targetId || detail.version < related.version)) throw CodeFailure(409)
        if (detail.id == store.ui.selected?.id) {
            store.update(detail)
            store.ui = store.ui.copy(panel = Panel.TASK)
        } else {
            store.select(detail)
        }
    }

    private suspend fun refreshSelection(service: WorkspaceRepository) {
        val previous = store.ui.selected ?: return
        if (store.ui.sessions.none { it.id == previous.id }) {
            store.select(null)
            return
        }
        store.update(service.sessions.detail(previous.id))
        if (store.ui.panel == Panel.FILES && store.ui.interactive && store.ui.fileBrowser.needsLoad) {
            editor.requestFiles(store.ui.fileBrowser)
        }
    }

    fun selectId(id: String?) {
        val service = store.api ?: return
        if (store.ui.dirty || store.ui.busy || store.ui.shell != null) return
        if (id == null) {
            store.clearSelection()
            return
        }
        if (store.ui.sessions.any { it.id == id }) store.once { store.select(service.sessions.detail(id)) }
    }

    fun rename(
        session: CodeSession,
        title: String,
    ) {
        val service = store.api ?: return
        val ui = store.ui
        val access = ui.access ?: return
        if (!ui.canRename(session) || !validSessionTitle(title) || title.trim() == session.title) return
        val current = ui.sessions.singleOrNull { it.id == session.id }
        if (current?.title != session.title || current.targetId != session.targetId) {
            store.ui = ui.copy(error = "This session changed. Refresh before renaming it.")
            return
        }
        store.once {
            val result = service.sessions.rename(current, access, title)
            if (store.api !== service) return@once
            if (ui.projects?.archived(current) == true) {
                // A title change also advances the archive marker and the project catalog version.
                loadList(service)
                return@once
            }
            if (store.ui.selected?.id == result.id) {
                store.update(result)
            } else {
                store.ui = store.ui.copy(sessions = store.ui.sessions.withSnapshot(result.asSummary()))
            }
        }
    }

    private fun canArchive(session: CodeSession): Boolean {
        if (store.ui.access?.archive != true || store.ui.dirty || store.ui.shell != null) return false
        return store.ui.sessions.any { it.id == session.id && it.version == session.version && !it.active }
    }

    fun project(
        catalog: CodeProjects,
        change: ProjectChange,
    ) {
        val service = store.api ?: return
        if (store.ui.projects != catalog) return
        if (change is ProjectChange.AcknowledgeFailure) {
            val task = store.ui.sessions.singleOrNull { it.id == change.sessionId } ?: return
            val expected = task.acknowledgment(store.ui.access, catalog) ?: return
            if (expected.failureId != change.failureId || expected.acknowledged != change.acknowledged) return
        }
        val archive = change as? ProjectChange.Archive
        if (archive != null && !canArchive(archive.session)) return
        store.once {
            try {
                store.ui = store.ui.copy(projects = service.sessions.changeProjects(catalog.version, change))
                if (archive?.archived == true && archive.session.id == store.ui.selected?.id) store.select(null)
            } catch (e: CodeFailure) {
                if (e.conflict) {
                    loadList(service)
                    refreshSelection(service)
                }
                throw e
            }
        }
    }

    suspend fun poll(forceDetail: Boolean = false) {
        val service = store.api ?: return
        val s = store.ui.selected
        if (store.ui.busy) return
        // Even the task list, a completed task or an open error can outlive a revoked pairing.
        val call = store.speech?.state?.value
        val voiceActive = call?.active == true && store.ui.newTask == null
        if (s == null || store.ui.error != null || (!forceDetail && !voiceActive && !s.needsDetail())) {
            pollAccess(service)
        } else {
            pollSelected(service, s)
        }
    }

    private suspend fun pollAccess(service: WorkspaceRepository) {
        val before = store.ui
        val generation = store.generation
        try {
            val access = service.sessions.capabilities()
            if (generation != store.generation || store.api !== service || !retainAccess(access) || !canRefresh(before)) return
            refreshSessions(service, before)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val revoked = (e as? CodeFailure)?.status in setOf(401, 403)
            val current = store.ui
            if (generation == store.generation &&
                store.api === service &&
                (revoked || current.error == null && !current.busy)
            ) {
                readFailed(e)
            }
        }
    }

    private suspend fun refreshSessions(
        service: WorkspaceRepository,
        before: WorkbenchState,
    ) {
        val needsList = before.reconnecting || before.sessions.any { it.needsUpdates }
        if (before.selected == null && before.error == null && needsList) {
            refreshSummaries(service, before)
        } else if (before.reconnecting) {
            store.ui = store.ui.copy(reconnecting = false)
        }
    }

    /** One paged list refresh for the visible sidebar, never a detail request per background task. */
    suspend fun pollSidebar() {
        val service = store.api ?: return
        val before = store.ui
        val selected = before.selected ?: return
        if (before.busy || before.error != null || before.sessions.none { it.id != selected.id && it.needsUpdates }) return
        val generation = store.generation
        try {
            refreshSummaries(service, before)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (generation != store.generation || store.api !== service) return
            if ((e as? CodeFailure)?.status in setOf(401, 403)) {
                store.handle(e)
            } else if (canRefresh(before)) {
                store.ui = store.ui.copy(sidebarStale = true)
            }
        }
    }

    private fun canRefresh(before: WorkbenchState): Boolean {
        val current = store.ui
        return !current.busy &&
            current.selected?.id == before.selected?.id &&
            current.access == before.access &&
            current.projects == before.projects &&
            current.error == before.error
    }

    private suspend fun refreshSummaries(
        service: WorkspaceRepository,
        before: WorkbenchState,
    ) {
        val generation = store.generation
        val read = ++listRead
        val list = service.sessions.sessions()
        val catalog = if (before.access?.projects == true) service.sessions.projects() else null
        if (read != listRead || generation != store.generation || store.api !== service || !canRefresh(before)) return
        val current = store.ui
        val selected = current.selected
        val sessions = current.sessions.refreshSummaries(list, selected?.id)
        if (selected != null && sessions.none { it.id == selected.id && it.host == selected.host && it.targetId == selected.targetId }) {
            store.clearSelection()
            store.ui = store.ui.copy(sessions = sessions, error = "This session is unavailable for the connected account.")
            return
        }
        store.ui =
            current.copy(
                sessions = sessions,
                projects = catalog,
                reconnecting = current.selected != null && current.reconnecting,
                sidebarStale = false,
            )
    }

    private suspend fun pollSelected(
        service: WorkspaceRepository,
        selected: CodeSession,
    ) {
        val epoch = store.generation
        val lease = store.ui.visibleShell

        fun samePairing() = epoch == store.generation && store.api === service

        fun valid() =
            samePairing() &&
                !store.ui.busy &&
                !store.ui.answerPending &&
                !store.ui.decisionPending &&
                selected == store.ui.selected &&
                lease == store.ui.visibleShell
        try {
            if (lease != null) {
                val next = service.shell(selected, "read", lease)
                if (valid()) store.ui = store.ui.copy(shell = next)
            } else {
                pollDetail(service, selected, ::valid)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Navigating away invalidates a snapshot, but a denial still applies to this pairing.
            when {
                samePairing() && (e as? CodeFailure)?.status in setOf(401, 403) -> store.handle(e)
                !valid() -> return
                lease == null -> readFailed(e)
                else -> {
                    store.ui = store.ui.copy(shell = null, reconnect = true)
                    store.handle(e)
                }
            }
        }
    }

    private suspend fun pollDetail(
        service: WorkspaceRepository,
        selected: CodeSession,
        valid: () -> Boolean,
    ) {
        val next = service.sessions.detail(selected.id)
        val verification = service.sessions.checkout(next, store.ui.access)
        if (!valid() || next.version < selected.version) return
        store.applySnapshot(next, verification, passive = true)
        if (next.version > selected.version && store.ui.panel == Panel.FILES && store.ui.interactive && !store.ui.dirty) {
            editor.panel(Panel.FILES)
        }
    }

    /** A passive refresh must invalidate retained workspace data just like a foreground reload. */
    private fun retainAccess(
        next: CodeCapabilities,
        removedTarget: String? = null,
    ): Boolean {
        val previous = store.ui.access
        // The server derives interactive from the remaining targets. Only the acknowledged removal
        // of the last interactive import can explain that change without a pairing downgrade.
        val removedLast =
            removedTarget != null &&
                previous?.managedRepositories == true &&
                next.managedRepositories &&
                previous.targets.singleOrNull { it.interactive }?.id == removedTarget &&
                next.targets.none { it.interactive || it.id == removedTarget }
        val lostAccess = previous?.interactive == true && !next.interactive && !removedLast
        when {
            store.ui.trusted && (!next.supported || lostAccess || previous?.canReview == true && !next.canReview) ->
                store.handle(CodeFailure(403))
            !next.supported -> store.clear(RECONNECT)
            lostAccess || previous?.canReview == true && !next.canReview ->
                store.clear("Access changed. Connect again to continue.")
            else -> return true
        }
        return false
    }

    private fun CodeSession.needsDetail() = active || question != null || approval != null || state == "review" || state == "blocked"

    // A transient read failure must leave snapshot polling alive. Never replay a mutation here.
    private fun readFailed(error: Exception) {
        val status = (error as? CodeFailure)?.status
        if (error is IOException && (status == null || status >= 500 || status == 408)) {
            store.ui = store.ui.copy(reconnecting = true)
        } else {
            store.handle(error)
        }
    }
}
