package com.gaiaframework.code.android

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeHandoff
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeRoutine
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.HostedCi
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.canInspectCi
import com.gaiaframework.code.withSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.Duration
import java.time.Instant

internal enum class Panel(
    val title: String,
) {
    TASK("Task"),
    CHANGES("Changes"),
    FILES("Files"),
    TERMINAL("Terminal"),
    SIDE("Side chat"),
}

internal data class RestoreDecision(
    val task: CodeSession,
    val checkpoint: String,
    val preview: CodeReview,
)

internal data class NewTask(
    val targetId: String,
    val model: String?,
    val prompt: String = "",
    val attempted: CodeCommand.Start? = null,
) {
    val retry get() = attempted?.takeIf { it.targetId == targetId && it.model == model && it.prompt == prompt.trim() }
}

internal data class StudioState(
    val catalog: List<CodeRoutine>? = null,
    val hosted: HostedCi? = null,
    val access: CodeCapabilities? = null,
    val server: String = "",
    val sessions: List<CodeSession> = emptyList(),
    val projects: CodeProjects? = null,
    val selected: CodeSession? = null,
    val panel: Panel = Panel.TASK,
    val busy: Boolean = false,
    val error: String? = null,
    val scope: ReviewScope = ReviewScope.BRANCH,
    val diff: CodeReview? = null,
    val missingLast: Boolean = false,
    val restore: RestoreDecision? = null,
    val fileBrowser: FileBrowser = FileBrowser(),
    val opened: Source? = null,
    val buffer: String = "",
    val editedAt: Long? = null,
    val shell: Shell? = null,
    val output: String = "",
    val messages: List<Exchange> = emptyList(),
    val taskDraft: String = "",
    val attemptedTurn: CodeCommand.Turn? = null,
    val turnModel: String? = null,
    val checkout: Checkout = Checkout.CURRENT,
    val browser: SessionBrowser = SessionBrowser(),
    val newTask: NewTask? = null,
    val question: String = "",
    val line: String = "",
    val reconnect: Boolean = false,
    val canRetryPairing: Boolean = false,
) {
    val files get() = fileBrowser.files
    val verified get() = checkout == Checkout.CURRENT
    val dirty get() = opened != null && buffer != opened.content
    private val target get() = access?.targets?.singleOrNull { it.id == selected?.targetId }
    val interactive get() = selected?.state == "review" && access?.interactive == true && target?.interactive == true
    private val blocked get() =
        selected?.state == "blocked" &&
            access?.canReview == true &&
            access.interactive &&
            target?.interactive == true &&
            !dirty &&
            shell == null
    val canSnapshot get() =
        blocked &&
            "snapshot" in access?.actions.orEmpty() &&
            selected?.review == null &&
            !selected?.interruptedBase.isNullOrBlank()
    val canRecover get() =
        blocked &&
            "recover" in access?.actions.orEmpty() &&
            scope == ReviewScope.BRANCH &&
            selected?.review?.let { !it.truncated && it.revision.isNotBlank() } == true
    val canStartRoutine get() = !busy && !dirty && shell == null && taskDraft.isBlank()
    val canTerminal get() = interactive && target?.local == false
    val canShell get() = canTerminal && target?.shell == true
    val canRestore get() =
        interactive && target?.local == false && selected?.review != null && "restore" in access?.actions.orEmpty()
    val panels get() =
        buildList {
            add(Panel.TASK)
            if (access?.canReview == true && selected?.review != null) add(Panel.CHANGES)
            if (interactive || dirty) add(Panel.FILES)
            if (canTerminal) add(Panel.TERMINAL)
            if (access?.sideChat == true && selected?.state == "review") add(Panel.SIDE)
        }

    fun withAccess(next: CodeCapabilities): StudioState {
        val retainScope = next.canReview && next.reviewScopes
        val updated =
            copy(
                access = next,
                hosted = hosted.takeIf { access == next },
                catalog = catalog.takeIf { access == next },
                turnModel = next.turnModel(turnModel),
                diff = diff.takeIf { retainScope },
                scope = if (retainScope) scope else ReviewScope.BRANCH,
                missingLast = retainScope && missingLast,
            )
        return updated.copy(
            panel = if (panel in updated.panels) panel else Panel.TASK,
            restore = restore.takeIf { updated.canRestore },
            shell = shell.takeIf { updated.canShell },
            line = if (updated.canTerminal) line else "",
            output = if (updated.canTerminal) output else "",
            reconnect = reconnect && updated.canShell,
        )
    }

    val currentReview get() = if (scope == ReviewScope.BRANCH) selected?.review else diff
}

internal class Studio : ViewModel() {
    private val value = MutableStateFlow(StudioState())
    val state = value.asStateFlow()
    private var ui: StudioState
        get() = value.value
        set(v) {
            value.value = v
        }
    private var api: Workspace? = null
    private var operation: Job? = null
    private var fileRead: Job? = null
    private var expiry: Job? = null
    private var expiresAt: Instant? = null
    private var vault: GrantStore? = null
    private var pendingSelection: String? = null
    private var generation = 0L

    fun initialize(
        store: GrantStore,
        server: String,
        resume: String?,
    ) {
        if (vault != null) return
        vault = store
        if (store.present) restorePairing(store, server, resume)
    }

    fun retryPairing() {
        if (ui.access == null && ui.canRetryPairing) vault?.let { restorePairing(it, ui.server, pendingSelection) }
    }

    fun forgetPairing() {
        if (!ui.busy && ui.access == null) clear()
    }

    private fun restorePairing(
        store: GrantStore,
        server: String,
        resume: String?,
    ) {
        pendingSelection = resume
        once {
            try {
                val root = endpoint(server).toString()
                val grant = store.restore(root)
                useGrant(root, grant, resume)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val status = (e as? CodeFailure)?.status
                if (e is java.io.IOException && (status == null || status == 429 || status >= 500)) {
                    ui =
                        StudioState(
                            canRetryPairing = true,
                            server = server,
                            error = "Couldn’t reach your server. Retry the saved pairing or connect with a new code.",
                        )
                    return@once
                }
                val message =
                    when (status) {
                        401, 403 -> "Pairing expired or revoked. Get a new code to resume."
                        else -> "Couldn’t verify the saved pairing. Connect with a new code."
                    }
                clear(message)
            }
        }
    }

    fun foreground() {
        if (ui.access == null || expiresAt == null)return
        if (expiresAt?.isAfter(Instant.now()) != true) {
            clear("Pairing expired. Connect again to resume.")
        } else if (!ui.busy) {
            refresh()
        }
    }

    fun connect(
        url: String,
        code: String,
        resume: String?,
        remember: Boolean = false,
    ) {
        if (ui.access != null || code.isBlank() || ui.busy) return
        once {
            val root = endpoint(url)
            vault?.forget()
            pendingSelection = null
            ui = ui.copy(canRetryPairing = false, server = "")
            val grant = Workspace(CodeHttp(root)).pair(code)
            useGrant(root.toString(), grant, resume)
            if (remember) {
                try {
                    vault?.remember(root.toString(), grant)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    vault?.forget()
                    ui = ui.copy(error = "Connected for this session only. This device couldn’t store the pairing securely.")
                }
            }
        }
    }

    private suspend fun useGrant(
        root: String,
        grant: Grant,
        resume: String?,
    ) {
        val end = Instant.parse(grant.expiresAt)
        val remaining = Duration.between(Instant.now(), end).toMillis()
        if (remaining <= 0) throw CodeFailure(401)
        expiresAt = end
        expiry?.cancel()
        expiry =
            viewModelScope.launch {
                delay(remaining)
                clear("Pairing expired. Connect again to resume.")
            }
        try {
            signIn(Workspace(CodeHttp(endpoint(root), grant.token)), root, resume)
        } catch (e: Exception) {
            expiry?.cancel()
            expiresAt = null
            api = null
            throw e
        }
    }

    internal suspend fun signIn(
        service: Workspace,
        server: String,
        resume: String?,
    ) {
        val access = service.sessions.capabilities()
        if (!access.supported) throw CodeFailure(403)
        val sessions = service.sessions.sessions()
        val projects = if (access.projects) service.sessions.projects() else null
        val task =
            resume
                ?.takeIf { id -> sessions.any { it.id == id } }
                ?.let { service.sessions.detail(it) }
                ?.takeUnless { access.archive && projects?.archived(it) == true }
        val verified = task?.let { service.sessions.checkout(it, access) }
        pendingSelection = null
        api = service
        ui = StudioState(access = access, server = server, busy = ui.busy, sessions = sessions, projects = projects)
        if (task != null)applySnapshot(task, requireNotNull(verified))
    }

    fun disconnect() {
        val service = api
        val current = ui.selected
        val shell = ui.shell
        clear()
        if (service != null) {
            viewModelScope.launch {
                if (current != null && shell != null) runCatching { withTimeout(3000) { service.close(current, shell) } }
                try {
                    withTimeout(8000) { service.revoke() }
                } catch (_: Exception) {
                    if (ui.access == null) ui = ui.copy(error = "Signed out here. Could not verify server revocation.")
                }
            }
        }
    }

    private fun clear(message: String? = null) {
        generation++
        pendingSelection = null
        vault?.forget()
        expiresAt = null
        expiry?.cancel()
        operation?.cancel()
        fileRead?.cancel()
        api = null
        ui = StudioState(error = message)
    }

    fun dismiss() {
        ui = ui.copy(error = null)
    }

    fun filter(browser: SessionBrowser) {
        ui = ui.copy(browser = browser)
    }

    fun chooseModel(name: String) {
        if (!ui.busy && ui.selected?.resumable == true) {
            ui = ui.copy(turnModel = ui.access?.turnModel(name)?.takeUnless { it == ui.selected?.model })
        }
    }

    fun draft(text: String) {
        ui = ui.copy(taskDraft = text)
    }

    fun ask(text: String) {
        ui = ui.copy(question = text)
    }

    fun input(text: String) {
        ui = ui.copy(line = text)
    }

    fun edit(text: String) {
        ui = ui.copy(buffer = text)
    }

    private fun once(block: suspend () -> Unit) {
        if (ui.busy) return
        val owner = generation
        ui = ui.copy(busy = true, error = null)
        operation =
            viewModelScope.launch {
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (owner == generation) handle(e)
                } finally {
                    if (owner == generation) ui = ui.copy(busy = false)
                }
            }
    }

    private fun handle(e: Exception) {
        val status = (e as? CodeFailure)?.status
        if (status == 401) {
            clear(
                if (ui.access ==
                    null
                ) {
                    "That code is invalid or expired. Request a new code."
                } else {
                    "Pairing is no longer valid. Connect again."
                },
            )
            return
        }
        if (status == 403) {
            clear("Access was denied. Pair again with an authorized account.")
            return
        }
        ui =
            ui.copy(
                error =
                    when {
                        status == 409 -> "State changed or the checkout is busy. Refresh before trying again."
                        status == 404 -> "This item is no longer available. Refresh to see current data."
                        status == 429 -> "Too many requests. Try again in a moment."
                        status != null && status in 400..499 -> "Request declined. Review the current task and permissions."
                        ui.access == null -> "Check the server address and pairing code."
                        else -> "Couldn’t confirm the request. Refresh before repeating it."
                    },
            )
    }

    private suspend fun loadList(service: Workspace) {
        val list = service.sessions.sessions()
        val projects = if (ui.access?.projects == true) service.sessions.projects() else null
        ui = ui.copy(sessions = list, projects = projects)
    }

    fun openHandoff(route: CodeHandoff) {
        if (ui.busy || ui.access == null) return
        if (!route.matches(ui.server)) {
            ui = ui.copy(error = "Connect to the same GAIA server to open this session.")
            return
        }
        if (!ui.canStartRoutine || ui.newTask != null || ui.question.isNotBlank() || ui.line.isNotBlank() || ui.restore != null) {
            ui = ui.copy(error = "Finish your draft, review or terminal session before reopening from GAIA.")
            return
        }
        reconcile(route.sessionId)
    }

    fun refresh() = reconcile(null)

    private fun reconcile(requested: String?) {
        val service = api ?: return
        once {
            val access = service.sessions.capabilities()
            if (!access.supported) throw CodeFailure(401)
            if (ui.access?.interactive == true && !access.interactive || ui.access?.canReview == true && !access.canReview) {
                clear("Access changed. Connect again to continue.")
                return@once
            }
            ui = ui.withAccess(access)
            loadList(service)
            if (requested != null) {
                val entry = ui.sessions.singleOrNull { it.id == requested }
                if (entry == null || access.archive && ui.projects?.archived(entry) == true) {
                    if (ui.selected?.id == requested) clearSelection()
                    ui = ui.copy(error = "This session is unavailable for the connected account.")
                } else {
                    val detail = service.sessions.detail(requested)
                    if (detail.version < entry.version) throw CodeFailure(409)
                    if (detail.id == ui.selected?.id) {
                        update(detail)
                        ui = ui.copy(panel = Panel.TASK)
                    } else {
                        select(detail)
                    }
                }
                return@once
            }
            val previous = ui.selected ?: return@once
            if (ui.sessions.none { it.id == previous.id }) {
                select(null)
            } else {
                update(service.sessions.detail(previous.id))
                if (ui.panel == Panel.FILES && ui.interactive && ui.fileBrowser.needsLoad) requestFiles(ui.fileBrowser)
            }
        }
    }

    fun selectId(id: String?) {
        val service = api ?: return
        if (ui.dirty || ui.busy || ui.shell != null) return
        if (id == null) {
            clearSelection()
            return
        }
        if (ui.sessions.any { it.id == id }) once { select(service.sessions.detail(id)) }
    }

    private fun clearSelection() {
        fileRead?.cancel()
        ui =
            StudioState(
                access = ui.access,
                server = ui.server,
                sessions = ui.sessions,
                projects = ui.projects,
                busy = ui.busy,
                browser = ui.browser,
            )
    }

    private suspend fun select(session: CodeSession?) {
        clearSelection()
        if (session != null) update(session)
    }

    fun project(
        catalog: CodeProjects,
        change: ProjectChange,
    ) {
        val service = api ?: return
        if (ui.projects != catalog) return
        val archive = change as? ProjectChange.Archive
        if (archive != null) {
            if (ui.access?.archive != true || ui.dirty || ui.shell != null) return
            if (ui.sessions.none { it.id == archive.session.id && it.version == archive.session.version && !it.active }) return
        }
        once {
            try {
                ui = ui.copy(projects = service.sessions.changeProjects(catalog.version, change))
                if (archive?.archived == true && archive.session.id == ui.selected?.id) select(null)
            } catch (e: CodeFailure) {
                if (e.conflict)ui = ui.copy(projects = service.sessions.projects())
                throw e
            }
        }
    }

    private suspend fun update(next: CodeSession) {
        val service = api ?: return
        val verification = service.sessions.checkout(next, ui.access)
        if (api == service) applySnapshot(next, verification)
    }

    private fun applySnapshot(
        next: CodeSession,
        verification: Checkout,
    ) {
        val previous = ui.selected
        if (previous != null && (next.id != previous.id || next.version < previous.version)) throw CodeFailure(409)
        val changed = previous?.version != next.version
        if (changed) fileRead?.cancel()
        val selected =
            if (ui.access?.canReview ==
                true
            ) {
                next
            } else {
                next.copy(review = null, comments = emptyList(), history = emptyList(), checkpoints = emptyList())
            }
        val summary = selected.copy(review = null, history = emptyList(), comments = emptyList(), checkpoints = emptyList(), message = null)
        val status = ui.hosted?.takeIf { selected.canInspectCi(ui.access) && it.sha == selected.pushed }
        val updated = ui.copy(hosted = status, selected = selected, checkout = verification, sessions = ui.sessions.withSnapshot(summary))
        ui =
            if (changed) {
                updated.copy(
                    diff = null,
                    scope = ReviewScope.BRANCH,
                    missingLast = false,
                    fileBrowser = FileBrowser(query = ui.fileBrowser.query),
                    opened = ui.opened.takeIf { ui.dirty },
                    buffer = ui.buffer.takeIf { ui.dirty }.orEmpty(),
                    editedAt = ui.editedAt.takeIf { ui.dirty },
                    restore = null,
                    panel = if (ui.panel in updated.panels) ui.panel else Panel.TASK,
                )
            } else {
                updated
            }
    }

    fun compose() {
        val access = ui.access ?: return
        if (!access.canCreate || ui.dirty || ui.busy || ui.shell != null) return
        val first = access.targets.firstOrNull() ?: return
        ui = ui.copy(newTask = NewTask(first.id, access.model?.takeIf { it in access.models }))
    }

    fun draft(task: NewTask?) {
        if (!ui.busy) ui = ui.copy(newTask = task)
    }

    fun catalog(open: Boolean) {
        if (!open) {
            ui = ui.copy(catalog = null)
            return
        }
        val service = api ?: return
        val access = ui.access ?: return
        if (!access.routines || !ui.canStartRoutine) return
        once {
            val result = service.sessions.routines(access)
            if (api == service) ui = ui.copy(catalog = result)
        }
    }

    fun openRun(id: String) {
        if (!ui.canStartRoutine || ui.catalog.orEmpty().none { routine -> routine.history.any { it.id == id } }) return
        ui = ui.copy(catalog = null)
        reconcile(id)
    }

    fun runRoutine(routine: CodeRoutine) {
        val service = api ?: return
        val access = ui.access ?: return
        if (!ui.canStartRoutine || routine !in ui.catalog.orEmpty() || routine.target(access) == null) return
        ui = ui.copy(catalog = null)
        once {
            val result = service.sessions.submit(CodeCommand.RunRoutine(routine, access))
            if (api == service) select(result)
        }
    }

    fun inspectCi(open: Boolean) {
        ui = ui.copy(hosted = null)
        if (!open) return
        val service = api ?: return
        val access = ui.access ?: return
        val session = ui.selected ?: return
        if (!session.canInspectCi(access)) return
        once {
            val result = service.sessions.ci(session, access)
            if (api == service && ui.selected?.pushed == result.sha) ui = ui.copy(hosted = result)
        }
    }

    fun start() {
        val service = api ?: return
        val draft = ui.newTask ?: return
        val access = ui.access ?: return
        if (!access.canCreate || access.targets.none { it.id == draft.targetId } || ui.dirty || ui.shell != null) return
        if (draft.prompt.isBlank() || draft.model != null && draft.model !in access.models) return
        once {
            val command = draft.retry ?: CodeCommand.Start(draft.targetId, draft.prompt.trim(), draft.model)
            ui = ui.copy(newTask = draft.copy(attempted = command))
            val result = service.sessions.submit(command)
            if (api === service) select(result)
        }
    }

    fun task(stop: Boolean = false) {
        val service = api ?: return
        val s = ui.selected ?: return
        if (stop && !s.stoppable) return
        if (!stop && (!s.resumable || ui.dirty || ui.shell != null || ui.taskDraft.isBlank())) return
        val prompt = ui.taskDraft.trim()
        val model = ui.access?.turnModel(ui.turnModel)
        val retry =
            ui.attemptedTurn?.takeIf {
                it.session.id == s.id && it.session.version == s.version && it.prompt == prompt && it.model == model
            }
        val c = if (stop) CodeCommand.Stop(s) else retry ?: CodeCommand.Turn(s, prompt, model)
        once {
            if (c is CodeCommand.Turn) ui = ui.copy(attemptedTurn = c)
            update(service.sessions.submit(c))
            if (!stop && ui.taskDraft.trim() == prompt) ui = ui.copy(taskDraft = "", turnModel = null, attemptedTurn = null)
        }
    }

    fun decide(decision: CodeDecision) {
        val service = api ?: return
        if (ui.selected != decision.session || ui.scope != ReviewScope.BRANCH || ui.dirty) return
        if (!ui.checkout.allows(decision.action) || !decision.action.available(decision.session, ui.access ?: return)) return
        once { update(service.sessions.submit(CodeCommand.Review(decision))) }
    }

    fun scope(scope: ReviewScope) {
        val service = api ?: return
        val s = ui.selected ?: return
        if (ui.access?.reviewScopes != true || s.state != "review")return
        once {
            val patch =
                try {
                    service.sessions.review(s.id, scope)
                } catch (failure: CodeFailure) {
                    if (scope != ReviewScope.LAST || failure.status != 404) throw failure
                    ui = ui.copy(missingLast = true)
                    return@once
                }
            if (scope == ReviewScope.BRANCH && patch.revision != s.review?.revision) throw CodeFailure(409)
            ui = ui.copy(scope = scope, diff = patch)
        }
    }

    fun preview(
        s: CodeSession,
        checkpoint: String,
    ) {
        val service = api ?: return
        if (ui.selected != s || ui.dirty || ui.shell != null || !ui.canRestore)return
        once {
            val patch = service.preview(s, checkpoint)
            ui = ui.copy(restore = RestoreDecision(s, checkpoint, patch))
        }
    }

    fun cancelRestore() {
        ui = ui.copy(restore = null)
    }

    fun restore(decision: RestoreDecision) {
        val service = api ?: return
        if (ui.restore != decision ||
            ui.selected != decision.task ||
            ui.dirty ||
            ui.shell != null ||
            !ui.canRestore ||
            decision.preview.truncated
        ) {
            return
        }
        cancelRestore()
        once { update(service.restore(decision.task, decision.checkpoint)) }
    }

    fun snapshot(s: CodeSession) {
        val service = api ?: return
        if (ui.selected != s || !ui.canSnapshot) return
        once {
            update(service.snapshot(s))
            ui = ui.copy(panel = Panel.CHANGES)
        }
    }

    fun recover(s: CodeSession) {
        val service = api ?: return
        if (ui.selected != s || !ui.canRecover || ui.panel != Panel.CHANGES || ui.error != null) return
        once { update(service.recover(s)) }
    }

    fun stage(
        s: CodeSession,
        path: String,
        stage: Boolean,
    ) {
        val service = api ?: return
        val action = if (stage) "stage" else "unstage"
        if (s != ui.selected || action !in ui.access?.actions.orEmpty() || !ui.canStage(stage, path)) return
        once { update(service.stage(s, path, stage)) }
    }

    fun stageHunk(
        s: CodeSession,
        selection: HunkSelection,
    ) {
        val service = api ?: return
        if (s != ui.selected || !ui.matches(selection)) return
        val scope = ui.scope
        once {
            val next = service.stage(s, selection.path, selection.stage, selection.selector)
            if (next.id != s.id || next.version <= s.version) throw CodeFailure(409)
            update(next)
            if (api == service && ui.selected?.version == next.version && ui.interactive && ui.verified) {
                val refreshed = service.sessions.review(next.id, scope)
                if (api == service && ui.selected?.version == next.version) ui = ui.copy(scope = scope, diff = refreshed)
            }
        }
    }

    fun panel(panel: Panel) {
        val service = api ?: return
        val s = ui.selected ?: return
        if (panel !in ui.panels || ui.busy)return
        ui = ui.copy(panel = panel, error = null)
        if (panel == Panel.FILES && ui.fileBrowser.needsLoad && ui.interactive) requestFiles(ui.fileBrowser)
        if (panel == Panel.SIDE) once { ui = ui.copy(messages = service.discuss(s)) }
    }

    fun searchFiles(value: String) {
        if (value == ui.fileBrowser.query || value.length > FILE_QUERY_LIMIT) return
        requestFiles(ui.fileBrowser.search(value), debounce = value.isNotEmpty())
    }

    fun moveFiles(forward: Boolean) {
        ui.fileBrowser.move(forward)?.let { requestFiles(it) }
    }

    fun retryFiles() {
        if (ui.fileBrowser.error != null) requestFiles(FileBrowser(query = ui.fileBrowser.query))
    }

    private fun requestFiles(
        browser: FileBrowser,
        debounce: Boolean = false,
    ) {
        val service = api ?: return
        val task = ui.selected ?: return
        if (!ui.interactive || ui.panel != Panel.FILES) return
        fileRead?.cancel()
        val pending = browser.copy(loading = true, error = null)
        ui = ui.copy(fileBrowser = pending)
        fileRead =
            viewModelScope.launch {
                fun valid() =
                    api === service &&
                        ui.fileBrowser === pending &&
                        ui.interactive &&
                        ui.selected?.id == task.id &&
                        ui.selected?.version == task.version
                try {
                    if (debounce) delay(275)
                    val page = pending.legacy?.window(pending) ?: service.tree(task, pending)
                    ensureActive()
                    if (valid()) ui = ui.copy(fileBrowser = pending.received(page))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!valid()) return@launch
                    val status = (e as? CodeFailure)?.status
                    if (status == 401 || status == 403) {
                        handle(e)
                        return@launch
                    }
                    val error =
                        if (status == 409) {
                            "The file list changed. Start again from the first page."
                        } else {
                            "Couldn’t load files. Try the search again."
                        }
                    ui = ui.copy(fileBrowser = FileBrowser(query = pending.query, error = error))
                }
            }
    }

    fun discuss() {
        val service = api ?: return
        val s = ui.selected ?: return
        if (Panel.SIDE !in ui.panels || ui.question.isBlank())return
        once {
            val answers = service.discuss(s, ui.question.trim())
            ui = ui.copy(messages = answers, question = "")
        }
    }

    fun open(path: String?) {
        val service = api ?: return
        val s = ui.selected ?: return
        if (!ui.interactive || ui.dirty || ui.busy)return
        if (path == null) {
            ui = ui.copy(opened = null, buffer = "", editedAt = null)
            panel(Panel.FILES)
            return
        }
        if (path !in ui.files)return
        once {
            val file = service.source(s, path)
            ui = ui.copy(opened = file, buffer = file.content, editedAt = s.version)
        }
    }

    fun discard() {
        if (!ui.busy)ui = ui.copy(opened = null, buffer = "", editedAt = null, panel = Panel.TASK)
    }

    fun save() {
        val service = api ?: return
        val s = ui.selected ?: return
        val file = ui.opened ?: return
        if (!ui.verified || !ui.interactive || !ui.dirty || s.version != ui.editedAt)return
        once {
            val next = service.save(s, file, ui.buffer)
            update(next)
            ui = ui.copy(opened = null, buffer = "", editedAt = null, panel = Panel.CHANGES)
        }
    }

    fun terminal(op: String) {
        val service = api ?: return
        val s = ui.selected ?: return
        val lease = ui.shell
        if (op != "close" && !ui.canTerminal)return
        if (op != "run" && op != "close" && !ui.canShell)return
        val text = ui.line
        once {
            try {
                when (op) {
                    "run" -> {
                        require(text.isNotBlank() && lease == null)
                        val result = service.run(s, text)
                        update(result.session)
                        ui = ui.copy(output = result.output + "\nExit ${result.exitCode}", line = "")
                    }
                    "close" -> {
                        service.close(s, requireNotNull(lease))
                        ui = ui.copy(shell = null, line = "", reconnect = false)
                    }
                    "open", "line", "interrupt" -> {
                        val next = service.shell(s, op, if (op == "open") null else lease, text)
                        ui = ui.copy(shell = next, reconnect = false, line = if (op == "line") "" else ui.line)
                    }
                }
            } catch (e: Exception) {
                if (lease != null) ui = ui.copy(shell = null, reconnect = true)
                throw e
            }
        }
    }

    suspend fun poll() {
        val service = api ?: return
        val s = ui.selected
        if (ui.busy) return
        // Even the task list, a completed task or an open error can outlive a revoked pairing.
        if (s == null || ui.error != null || !s.active && s.state !in setOf("review", "blocked")) {
            try {
                val access = service.sessions.capabilities()
                if (api === service && !access.supported) clear("Pairing is no longer valid. Connect again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (api === service && ui.error == null && !ui.busy) handle(e)
            }
            return
        }
        val epoch = generation
        val lease = ui.shell.takeIf { ui.panel == Panel.TERMINAL && ui.canShell }

        fun valid() = epoch == generation && !ui.busy && s == ui.selected && lease == ui.shell.takeIf { ui.panel == Panel.TERMINAL }
        try {
            if (lease != null) {
                val next = service.shell(s, "read", lease)
                if (valid()) ui = ui.copy(shell = next)
            } else if (s.active || s.state == "review" || s.state == "blocked") {
                val next = service.sessions.detail(s.id)
                val verification = service.sessions.checkout(next, ui.access)
                if (valid() && next.version >= s.version) {
                    applySnapshot(next, verification)
                    if (next.version > s.version && ui.panel == Panel.FILES && ui.interactive && !ui.dirty) panel(Panel.FILES)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (valid()) {
                if (lease != null) ui = ui.copy(shell = null, reconnect = true)
                handle(e)
            }
        }
    }
}
