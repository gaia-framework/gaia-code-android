package com.gaiaframework.code.android.feature.session.conversation

import com.gaiaframework.code.ActivityDetail
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeRoutine
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTarget
import com.gaiaframework.code.QuestionResponse
import com.gaiaframework.code.ReasoningChoice
import com.gaiaframework.code.RunEntry
import com.gaiaframework.code.SessionPermissions
import com.gaiaframework.code.ToolApproval
import com.gaiaframework.code.ToolDecision
import com.gaiaframework.code.VoiceMessage
import com.gaiaframework.code.android.feature.session.NewTask
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.android.feature.session.StopState
import com.gaiaframework.code.android.feature.session.editor.EditorActions
import com.gaiaframework.code.android.feature.session.initialMode
import com.gaiaframework.code.android.feature.session.loadBranches
import com.gaiaframework.code.android.feature.session.media.AttachmentActions
import com.gaiaframework.code.android.feature.session.media.AttachmentDraft
import com.gaiaframework.code.android.feature.session.media.ids
import com.gaiaframework.code.android.feature.session.projects.NavigationActions
import com.gaiaframework.code.android.feature.session.projects.RepositoryActions
import com.gaiaframework.code.android.feature.session.projects.WorkflowActions
import com.gaiaframework.code.android.feature.session.validWorkspace
import com.gaiaframework.code.canInspectCi
import com.gaiaframework.code.sameWorkAs
import com.gaiaframework.code.stopAndRefresh
import com.gaiaframework.code.validReply
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

class TaskActions internal constructor(
    private val store: SessionStore,
    private val navigation: NavigationActions,
    private val editor: EditorActions,
) {
    val turns = store.turns
    val agents = store.agents
    val browserActivity = store.browser.activity
    val media = AttachmentActions(store)
    val workflows = WorkflowActions(store, navigation)
    val repositories = RepositoryActions(store, navigation)

    /** A composition owns this cancellable read. Unrelated updates may advance the session version. */
    suspend fun activityDetail(
        runId: String,
        entry: RunEntry,
    ): ActivityDetail? {
        val service = store.api ?: return null
        val session = turns.source(entry) ?: return null
        val owner = store.generation

        fun current(): Boolean {
            val selected = turns.source(entry) ?: return false
            return owner == store.generation &&
                store.api === service &&
                store.ui.access?.canReview == true &&
                selected.id == session.id &&
                selected.targetId == session.targetId &&
                selected.history.any { it.activity?.let { run -> run.id == runId && entry in run.entries } == true }
        }
        if (!entry.hasDetail || entry.kind != "tool" || entry.id == null || !current()) return null
        return try {
            service.sessions.activityDetail(session, entry).takeIf { current() }
        } catch (failure: CodeFailure) {
            if (store.api === service && owner == store.generation && failure.status in setOf(401, 403)) store.handle(failure)
            if (failure.status == 404) null else throw failure
        }
    }

    fun openActivityFile(entry: RunEntry) {
        val ui = store.ui
        val path = entry.path ?: return
        if (!ui.interactive || ui.busy || !ui.verified || ui.shell != null || entry.kind != "tool") return
        if (turns.source(entry) == null) return
        if (path == ui.opened?.path) editor.panel(Panel.FILES) else editor.open(path)
    }

    fun reply(
        questionId: String,
        text: String,
    ) {
        val ui = store.ui
        val question = ui.selected?.question ?: return
        if (ui.canAnswer && question.id == questionId && question.items == null) store.ui = ui.copy(agentReply = text)
    }

    fun questionPage(
        groupId: String,
        index: Int,
    ) {
        val ui = store.ui
        val drafts = ui.questionDrafts ?: return
        if (ui.canAnswer && drafts.groupId == groupId) {
            store.ui = ui.copy(questionDrafts = drafts.move(index))
            store.answers.changed()
        }
    }

    /** A late voice draft must not switch questions as the keyboard opens, before the first keystroke. */
    fun focusQuestion(
        groupId: String,
        itemId: String,
    ) {
        val ui = store.ui
        val drafts = ui.questionDrafts ?: return
        if (!ui.canAnswer || groupId != drafts.groupId || drafts.current?.id != itemId) return
        store.ui = ui.copy(questionDrafts = drafts.move(drafts.index))
    }

    /** A null edit selects the current spoken answer, while an empty edit deliberately clears the field. */
    fun answerDraft(
        groupId: String,
        itemId: String,
        draft: AnswerDraft?,
    ) {
        val ui = store.ui
        val drafts = ui.questionDrafts ?: return
        if (!ui.canAnswer || groupId != drafts.groupId || drafts.current?.id != itemId) return
        val next = drafts.edit(itemId, draft)
        store.ui = ui.copy(questionDrafts = if (draft?.skipped == true) next.move(next.index + 1) else next)
        store.answers.changed()
    }

    fun answer(
        questionId: String,
        skip: Boolean = false,
    ) {
        val ui = store.ui
        val session = ui.selected ?: return
        val access = ui.access ?: return
        val service = store.api ?: return
        val question = session.question ?: return
        if (!ui.canAnswer || question.id != questionId) return

        val response =
            when {
                question.items != null -> {
                    val drafts = ui.questionDrafts ?: return
                    if (skip || drafts.groupId != questionId || drafts.items != question.items) return
                    drafts.response() ?: return
                }
                skip -> QuestionResponse.Skip
                validReply(ui.agentReply) -> QuestionResponse.Reply(ui.agentReply)
                else -> return
            }

        store.once {
            // An interrupted POST may have reached the agent. Only a fresh detail can reopen the controls.
            store.ui = store.ui.copy(answerPending = true)
            val updated = service.sessions.answer(session, access, questionId, response)
            if (store.api === service) store.update(updated)
        }
    }

    fun decide(
        proposal: ToolApproval,
        decision: ToolDecision,
    ) {
        val service = store.api ?: return
        val ui = store.ui
        val session = ui.selected ?: return
        val access = ui.access ?: return
        if (!ui.canDecide || ui.proposal != proposal || proposal.id.isBlank()) return
        if (decision == ToolDecision.APPROVE && !proposal.reviewable) return

        store.once {
            // Unknown delivery must be reconciled by a fresh read. The decision itself is never retried.
            store.ui = store.ui.copy(decisionPending = true)
            val next =
                try {
                    service.sessions.decide(session, access, proposal, decision)
                } catch (failure: CodeFailure) {
                    if (!failure.conflict) throw failure
                    service.sessions.detail(session.id)
                }
            if (store.api === service) store.update(next)
        }
    }

    fun chooseModel(name: String) {
        val ui = store.ui
        val session = ui.selected ?: return
        val next = ui.access?.turnModel(name) ?: return
        if (ui.busy || !session.resumable && !session.canQueue || next == ui.composerModel) return
        store.ui = ui.copy(approvedDebugVersion = null, turnModel = next.takeUnless { it == session.model }, reasoningChoice = null)
    }

    fun chooseReasoning(effort: String?) {
        val ui = store.ui
        val session = ui.selected ?: return
        val model = ui.composerModel ?: return
        if (ui.busy || !session.resumable && !session.canQueue) return
        if (effort != null && effort !in ui.access?.effortsFor(model).orEmpty()) return
        store.ui = ui.copy(reasoningChoice = ReasoningChoice(model, effort))
    }

    fun approveDebug(approved: Boolean) {
        val ui = store.ui
        if (!ui.busy && ui.canApproveDebug) {
            permissions(approved, ui.nextPermissions.copy(debug = false))
        }
    }

    fun permissions(
        thisTurn: Boolean,
        choice: SessionPermissions,
    ) {
        val ui = store.ui
        if (ui.busy || !ui.manualPermissions || ui.permissionOptions.restrict(choice) != choice) return
        if (thisTurn && (!ui.canApproveDebug || choice.debug)) return
        store.ui = ui.copy(approvedDebugVersion = ui.selected?.version.takeIf { thisTurn }, permissionDraft = choice)
    }

    fun revokePermissions(
        id: String,
        version: Long,
    ) {
        val service = store.api ?: return
        val ui = store.ui
        val session = ui.selected ?: return
        val access = ui.access ?: return
        if (ui.busy || ui.savedPermissions == null || session.id != id || session.version != version) return
        store.once {
            store.ui = store.ui.copy(permissionDraft = null, approvedDebugVersion = null)
            val next =
                try {
                    service.sessions.revokePermissions(session, access)
                } catch (failure: CodeFailure) {
                    if (!failure.conflict) throw failure
                    // A stale version needs review. Never submit again against a different snapshot.
                    service.sessions.detail(id)
                }
            if (store.api !== service) return@once
            store.update(next)
            if (next.permissions?.enabled == true) {
                store.ui = store.ui.copy(error = "This task changed. Review its current permissions before revoking again.")
            }
        }
    }

    fun draft(text: String) {
        val ui = store.ui
        store.ui = ui.copy(taskDraft = text, attemptedSteer = ui.attemptedSteer?.takeIf { it.prompt == text.trim() })
    }

    private fun editableSession(
        session: CodeSession,
        deferredQuestionId: String?,
    ): CodeSession? {
        val ui = store.ui
        val selected = ui.selected ?: return null
        if (ui.busy || ui.newTask != null || !ui.showsFollowUp(deferredQuestionId)) return null

        return selected.takeIf { it.id == session.id && it.targetId == session.targetId && it.host == session.host }
    }

    /** Ignore a late IME callback after leaving the task or opening an approval. */
    fun editFollowUp(
        session: CodeSession,
        deferredQuestionId: String?,
        text: String,
    ) {
        if (editableSession(session, deferredQuestionId) != null) draft(text)
    }

    /** Resolve by absolute row again on tap. Never carry text from a stale or evicted row. */
    fun insertMessage(
        session: CodeSession,
        index: Int,
        message: HistoryMessage,
        deferredQuestionId: String?,
    ): Boolean {
        val ui = store.ui
        val selected = editableSession(session, deferredQuestionId) ?: return false
        if (ui.access?.canReview != true || index !in 0 until selected.turnCount) return false

        val turn = turns.window.value.turn(selected, index) ?: return false
        val activeTurn = selected.active && index == selected.turnCount - 1
        if (message == HistoryMessage.REPLY && (turn.summary.isBlank() || activeTurn)) return false
        if (message == HistoryMessage.PROMPT && turn.prompt.isBlank()) return false

        val combined = appendMessage(ui.taskDraft, turn, message)
        if (combined == null) {
            store.ui = ui.copy(error = "Adding this message would exceed 4,000 characters. Your draft is unchanged.")
            return false
        }

        draft(combined)
        return true
    }

    /** A saved call can change pages between composition and a tap. Keep the displayed receipt formatting. */
    fun insertVoiceMessage(
        session: CodeSession,
        source: VoiceMessage,
        text: String,
    ): Boolean {
        val selected = editableSession(session, null) ?: return false
        val audio = store.speech?.state?.value ?: return false
        if (audio.active || selected.question != null || selected.queuedPrompt != null || source !in audio.messages || text.isBlank()) {
            return false
        }
        val ui = store.ui
        val prefix = if (ui.taskDraft.isBlank()) "" else ui.taskDraft + "\n"
        if (text.length > FOLLOW_UP_LIMIT - prefix.length) {
            store.ui = ui.copy(error = "Adding this message would exceed 4,000 characters. Your draft is unchanged.")
            return false
        }
        draft(prefix + text)
        return true
    }

    fun recoverGuidance(
        session: CodeSession,
        index: Int,
        id: String,
        deferredQuestionId: String?,
    ): Boolean {
        val ui = store.ui
        val selected = editableSession(session, deferredQuestionId) ?: return false
        if (ui.access?.canReview != true || index !in 0 until selected.turnCount) return false
        val turn = turns.window.value.turn(selected, index) ?: return false
        val item = ui.guidance(index, turn).singleOrNull { it.id == id && it.status == "undelivered" } ?: return false
        if (item.prompt.isBlank()) return false
        if (ui.taskDraft.trim() == item.prompt) return true

        val prompt = if (ui.taskDraft.isBlank()) item.prompt else ui.taskDraft + "\n\n" + item.prompt
        if (prompt.length > FOLLOW_UP_LIMIT) {
            store.ui = ui.copy(error = "Adding this guidance would exceed 4,000 characters. Your draft is unchanged.")
            return false
        }
        draft(prompt)
        return true
    }

    fun ask(text: String) {
        store.ui = store.ui.copy(question = text)
    }

    fun compose() {
        val access = store.ui.access ?: return
        if (!access.canCreate || store.ui.dirty || store.ui.busy || store.ui.shell != null) return
        val id = access.initialTargetId ?: return
        val model = access.model?.takeIf { it in access.models } ?: access.models.singleOrNull()
        val mode = access.targets.singleOrNull { it.id == id }?.initialMode ?: "workspace"
        store.ui = store.ui.copy(newTask = NewTask(id, model, accessMode = mode))
    }

    fun attach(
        session: CodeSession,
        targetId: String,
    ) {
        val ui = store.ui
        val access = ui.access ?: return
        if (!access.canCreate || !access.repositoryOptional || !session.chatOnly || !session.resumable || ui.selected != session) return
        if (ui.dirty || ui.busy || ui.shell != null || ui.newTask != null || ui.attachments.isNotEmpty()) return
        val target = access.targets.singleOrNull { it.id == targetId } ?: return
        val next =
            NewTask(
                targetId,
                access.turnModel(ui.turnModel),
                ui.taskDraft,
                reasoningEffort = ui.turnEffort,
                accessMode = target.initialMode,
                attachTo = session,
            )
        store.ui = ui.copy(newTask = next)
    }

    suspend fun branches(target: CodeTarget) = store.loadBranches(target)

    fun draft(task: NewTask?) {
        val ui = store.ui
        if (ui.busy) return
        val supported = ui.access?.effortsFor(task?.resolvedModel(ui.access)).orEmpty()
        val effort = task?.reasoningEffort?.takeIf { task.model == ui.newTask?.model && it in supported }
        if (task != null && task.attachTo != ui.newTask?.attachTo) return
        val sameTarget = task?.targetId == ui.newTask?.targetId
        val target = ui.access?.targets?.singleOrNull { it.id == task?.targetId }
        val mode = if (sameTarget) task?.accessMode else target?.initialMode
        val grant = task?.permissions?.takeIf { sameTarget && mode != "read" } ?: SessionPermissions.Off
        val permissions = ui.access.permissionOptions(task?.targetId).restrict(grant)
        val workspace =
            when {
                task == null || ui.access == null || mode == "read" -> null
                task.targetId != ui.newTask?.targetId || task.delegation != ui.newTask.delegation ->
                    "shared".takeIf { ui.access.supportsAgentWorkspace(task.delegation, task.targetId, it) }
                else -> task.agentWorkspace?.takeIf { ui.access.supportsAgentWorkspace(task.delegation, task.targetId, it) }
            }
        val draft =
            task?.copy(
                reasoningEffort = effort,
                permissions = permissions,
                delegation = task.delegation?.takeUnless { mode == "read" || task.textOnly },
                agentWorkspace = workspace,
                branchName = if (sameTarget) task.branchName else "",
                accessMode = mode ?: "workspace",
                baseBranch = task.baseBranch?.takeIf { sameTarget && it != target?.branch },
                branchOptions = task.branchOptions?.takeIf { sameTarget && it.target == target },
                additionalTargetIds = task.additionalTargetIds?.takeIf { sameTarget },
                allowDebug = sameTarget && mode != "read" && task.allowDebug,
            )
        store.ui = ui.copy(newTask = draft)
    }

    fun catalog(open: Boolean) {
        if (!open) {
            store.ui = store.ui.copy(catalog = null, workflow = null)
            return
        }
        val service = store.api ?: return
        val access = store.ui.access ?: return
        if (!access.routines || !store.ui.canStartRoutine) return
        store.once {
            val result = service.sessions.routines(access)
            if (store.api == service) store.ui = store.ui.copy(catalog = result, workflow = null)
        }
    }

    fun openRun(id: String) {
        if (!store.ui.canStartRoutine ||
            store.ui.catalog
                .orEmpty()
                .none { routine -> routine.history.any { it.id == id } }
        ) {
            return
        }
        store.ui = store.ui.copy(catalog = null, workflow = null)
        navigation.reconcile(id)
    }

    fun runRoutine(routine: CodeRoutine) {
        val service = store.api ?: return
        val access = store.ui.access ?: return
        if (!routine.ready || !store.ui.canStartRoutine || routine !in store.ui.catalog.orEmpty() || routine.target(access) == null) return
        store.ui = store.ui.copy(catalog = null, workflow = null)
        store.once {
            val result = service.sessions.submit(CodeCommand.RunRoutine(routine, access))
            if (store.api === service) selectCreated(result)
        }
    }

    fun inspectCi(open: Boolean) {
        store.ui = store.ui.copy(hosted = null)
        if (!open) return
        val service = store.api ?: return
        val access = store.ui.access ?: return
        val session = store.ui.selected ?: return
        if (!session.canInspectCi(access)) return
        store.once {
            val result = service.sessions.ci(session, access)
            val current = store.ui.selected ?: return@once
            if (store.api !== service || current.id != session.id || current.targetId != session.targetId) return@once
            if (current.pushed == result.sha && current.canInspectCi(store.ui.access)) store.ui = store.ui.copy(hosted = result)
        }
    }

    private fun NewTask.canStartWith(access: CodeCapabilities): Boolean {
        if (!validWorkspace(access) || !canUseBranch(access)) return false
        if (!access.supportsDelegation(delegation)) return false
        if (!access.supportsAgentWorkspace(delegation, targetId, agentWorkspace)) return false
        if (allowDebug && access.targets.none { it.id == targetId && it.agentDebug && !it.local }) return false
        if (allowDebug && permissions.debug) return false
        return access.permissionOptions(targetId).restrict(permissions) == permissions
    }

    /** Typed tasks and routines start outside a project. Reveal the new session even from a filtered list. */
    private suspend fun selectCreated(result: CodeSession) {
        store.ui = store.ui.showRecentSessions()
        store.select(result)
    }

    fun start() {
        val service = store.api ?: return
        val draft = store.ui.newTask ?: return
        val access = store.ui.access ?: return

        if (!access.canCreate || store.ui.dirty || store.ui.shell != null) return
        if (draft.prompt.isBlank() || draft.model != null && draft.model !in access.models) return
        if (draft.attachTo != null && !draft.canAttach()) return
        if (!draft.canStartWith(access)) return

        store.once {
            if (!media.prepare(draft.attachments, draft.resolvedModel(access))) return@once
            val command = draft.retry ?: draft.command()
            store.ui = store.ui.copy(newTask = draft.copy(attempted = command))
            val result = service.sessions.submit(command)
            if (store.api !== service) return@once
            if (draft.attachTo == null) selectCreated(result) else selectAttached(draft, result)
        }
    }

    private suspend fun selectAttached(
        draft: NewTask,
        result: CodeSession,
    ) {
        if (!draft.canAttach() || result.id != draft.attachTo?.id || result.targetId != draft.targetId) throw CodeFailure(409)
        store.ui = store.ui.copy(taskDraft = "")
        store.select(result)
    }

    private fun NewTask.canAttach() =
        attachTo?.let { it == store.ui.selected && it.chatOnly && it.resumable && prompt.trim().length <= FOLLOW_UP_LIMIT } == true

    private fun NewTask.command(): CodeCommand {
        val session = attachTo
        if (session != null) {
            return CodeCommand.Turn(session, prompt.trim(), model, reasoningEffort = reasoningEffort, attach = selection())
        }
        return CodeCommand.Start(
            targetId,
            prompt.trim(),
            model,
            allowDebug,
            reasoningEffort,
            permissions.takeIf { it.enabled },
            attachments.ids,
            delegation,
            agentEdits,
            agentWorkspace,
            branchName = requestedBranch,
            accessMode = requestedAccess,
            baseBranch = baseBranch,
            additionalTargetIds = additionalTargetIds,
        )
    }

    fun steer(
        session: CodeSession,
        deferredQuestionId: String?,
    ) {
        if (editableSession(session, deferredQuestionId) != null) store.steer(session)
    }

    fun queue(attempt: String) {
        val ui = store.ui
        if (ui.proposal != null) return
        val session = ui.selected ?: return
        val service = store.api ?: return
        val text = ui.taskDraft.trim()
        if (ui.dirty || ui.shell != null || !session.canQueue || session.attempt != attempt || text.length !in 1..FOLLOW_UP_LIMIT) return
        val model = ui.access?.turnModel(ui.turnModel)
        val command =
            ui.attemptedQueue?.takeIf {
                it.session.id == session.id &&
                    it.session.attempt == attempt &&
                    it.prompt == text &&
                    it.attachmentIds == ui.attachments.ids &&
                    it.model == model &&
                    it.reasoningEffort == ui.turnEffort
            } ?: CodeCommand.Queue(session, text, model, ui.turnEffort, ui.attachments.ids)
        store.once {
            if (!media.prepare(ui.attachments, ui.composerModel)) return@once
            store.ui = store.ui.copy(attemptedQueue = command)
            val result = service.sessions.submit(command)
            if (store.api !== service) return@once
            store.update(result)
            if (store.ui.taskDraft.trim() == text && store.ui.attachments == ui.attachments) {
                store.ui =
                    store.ui.copy(
                        taskDraft = "",
                        attachments = emptyList(),
                        turnModel = null,
                        reasoningChoice = null,
                        attemptedQueue = null,
                    )
            }
        }
    }

    fun stop(rendered: CodeSession) {
        val service = store.api ?: return
        val selected = store.ui.selected ?: return
        if (store.ui.busy || !rendered.stoppable || !selected.stoppable || !selected.sameWorkAs(rendered)) return

        val command = CodeCommand.Stop(rendered)
        store.once(onFailure = ::stopFailed) {
            store.ui = store.ui.copy(stopState = StopState.REQUESTED)
            // Do not hold the entire workspace busy for the timeout used by long-running checks.
            val next = withTimeoutOrNull(20_000) { service.sessions.stopAndRefresh(command) } ?: throw IOException()
            if (service !== store.api) return@once
            store.update(next)
        }
    }

    private fun stopFailed(error: Exception) {
        val failure = error as? CodeFailure
        if (failure != null && failure.status in 400..499 && failure.status !in setOf(408, 409)) {
            store.ui = store.ui.copy(stopState = null)
            store.handle(error)
            return
        }
        // An ambiguous write must not disable automatic detail polling.
        store.ui = store.ui.copy(stopState = StopState.UNCERTAIN)
    }

    /** Only the main composer's Send button supplies the snapshot displayed at the time of the tap. */
    fun task(displayed: CodeSession? = null) {
        val service = store.api ?: return
        val s = store.ui.selected ?: return
        if (displayed != null && displayed != s) return
        if (store.ui.proposal != null ||
            s.openQuestion != null &&
            store.ui.access?.questions == true
        ) {
            return
        }
        if (!s.resumable || store.ui.dirty || store.ui.shell != null || store.ui.taskDraft.isBlank()) return
        val prompt = store.ui.taskDraft.trim()
        val attachments = store.ui.attachments
        if (prompt.length > FOLLOW_UP_LIMIT) return
        val model = store.ui.access?.turnModel(store.ui.turnModel)
        val effort = store.ui.turnEffort
        val allowDebug = store.ui.allowDebug
        val githubHead = displayed?.reviewedGithubHead
        val permissions =
            store.ui.nextPermissions.takeIf {
                store.ui.manualPermissions && (it.enabled || store.ui.savedPermissions != null)
            }
        val retry =
            store.ui.attemptedTurn?.takeIf {
                it.session.id == s.id &&
                    it.session.version == s.version &&
                    it.githubHead == githubHead &&
                    it.prompt == prompt &&
                    it.attachmentIds == attachments.ids &&
                    it.model == model &&
                    it.reasoningEffort == effort &&
                    it.permissions == permissions &&
                    it.allowDebug == allowDebug
            }
        val command =
            retry ?: CodeCommand.Turn(
                s,
                prompt,
                model,
                allowDebug,
                effort,
                permissions,
                attachments.ids,
                githubHead = githubHead,
            )
        store.once {
            if (!media.prepare(attachments, model ?: s.model)) return@once
            store.ui = store.ui.copy(attemptedTurn = command)
            val result = service.sessions.submit(command)
            if (store.api !== service) return@once
            store.update(result)
            clearSubmittedDraft(prompt, attachments)
        }
    }

    private fun clearSubmittedDraft(
        prompt: String,
        attachments: List<AttachmentDraft>,
    ) {
        if (store.ui.taskDraft.trim() != prompt || store.ui.attachments != attachments) return
        store.ui =
            store.ui.copy(
                taskDraft = "",
                attachments = emptyList(),
                turnModel = null,
                reasoningChoice = null,
                attemptedTurn = null,
                permissionDraft = null,
                approvedDebugVersion = null,
            )
    }

    fun discuss() {
        val service = store.api ?: return
        val s = store.ui.selected ?: return
        if (Panel.SIDE !in store.ui.panels || store.ui.question.isBlank()) return
        store.once {
            val answers = service.discuss(s, store.ui.question.trim())
            store.ui = store.ui.copy(messages = answers, question = "")
        }
    }
}
