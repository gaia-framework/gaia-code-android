package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeRoutine
import com.gaiaframework.code.QuestionResponse
import com.gaiaframework.code.canInspectCi
import com.gaiaframework.code.validReply

class TaskActions internal constructor(
    private val store: SessionStore,
    private val navigation: NavigationActions,
) {
    val workflows = WorkflowActions(store, navigation)

    fun reply(
        questionId: String,
        text: String,
    ) {
        val ui = store.ui
        if (ui.canAnswer && ui.selected?.question?.id == questionId) store.ui = ui.copy(agentReply = text)
    }

    fun answer(
        questionId: String,
        skip: Boolean = false,
    ) {
        val ui = store.ui
        val session = ui.selected ?: return
        val access = ui.access ?: return
        val service = store.api ?: return
        if (!ui.canAnswer || session.question?.id != questionId) return
        val response =
            when {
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

    fun chooseModel(name: String) {
        if (!store.ui.busy && store.ui.selected?.resumable == true) {
            store.ui =
                store.ui.copy(
                    approvedDebugVersion = null,
                    turnModel =
                        store.ui.access
                            ?.turnModel(name)
                            ?.takeUnless { it == store.ui.selected?.model },
                )
        }
    }

    fun approveDebug(approved: Boolean) {
        val ui = store.ui
        if (!ui.busy && ui.canApproveDebug) {
            store.ui = ui.copy(approvedDebugVersion = ui.selected?.version.takeIf { approved })
        }
    }

    fun draft(text: String) {
        store.ui = store.ui.copy(taskDraft = text)
    }

    fun ask(text: String) {
        store.ui = store.ui.copy(question = text)
    }

    fun compose() {
        val access = store.ui.access ?: return
        if (!access.canCreate || store.ui.dirty || store.ui.busy || store.ui.shell != null) return
        val first = access.targets.firstOrNull() ?: return
        store.ui = store.ui.copy(newTask = NewTask(first.id, access.model?.takeIf { it in access.models }))
    }

    fun draft(task: NewTask?) {
        if (!store.ui.busy) store.ui = store.ui.copy(newTask = task)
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
            if (store.api == service) store.select(result)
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
            if (store.api == service && store.ui.selected?.pushed == result.sha) store.ui = store.ui.copy(hosted = result)
        }
    }

    fun start() {
        val service = store.api ?: return
        val draft = store.ui.newTask ?: return
        val access = store.ui.access ?: return
        if (!access.canCreate || access.targets.none { it.id == draft.targetId } || store.ui.dirty || store.ui.shell != null) return
        if (draft.prompt.isBlank() || draft.model != null && draft.model !in access.models) return
        if (draft.allowDebug && access.targets.none { it.id == draft.targetId && it.agentDebug && !it.local }) return
        store.once {
            val command = draft.retry ?: CodeCommand.Start(draft.targetId, draft.prompt.trim(), draft.model, draft.allowDebug)
            store.ui = store.ui.copy(newTask = draft.copy(attempted = command))
            val result = service.sessions.submit(command)
            if (store.api === service) store.select(result)
        }
    }

    fun task(stop: Boolean = false) {
        val service = store.api ?: return
        val s = store.ui.selected ?: return
        if (stop && !s.stoppable) return
        if (!stop && s.question != null && store.ui.access?.questions == true) return
        if (!stop && (!s.resumable || store.ui.dirty || store.ui.shell != null || store.ui.taskDraft.isBlank())) return
        val prompt = store.ui.taskDraft.trim()
        val model = store.ui.access?.turnModel(store.ui.turnModel)
        val allowDebug = store.ui.allowDebug
        val retry =
            store.ui.attemptedTurn?.takeIf {
                it.session.id == s.id &&
                    it.session.version == s.version &&
                    it.prompt == prompt &&
                    it.model == model &&
                    it.allowDebug == allowDebug
            }
        val c = if (stop) CodeCommand.Stop(s) else retry ?: CodeCommand.Turn(s, prompt, model, allowDebug)
        store.once {
            if (c is CodeCommand.Turn) store.ui = store.ui.copy(attemptedTurn = c)
            store.update(service.sessions.submit(c))
            if (!stop &&
                store.ui.taskDraft.trim() == prompt
            ) {
                store.ui = store.ui.copy(taskDraft = "", turnModel = null, attemptedTurn = null, approvedDebugVersion = null)
            }
        }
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
