package com.gaiaframework.code.android.feature.session.projects

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeRoutine
import com.gaiaframework.code.CodeWorkflow
import com.gaiaframework.code.RoutineStep
import com.gaiaframework.code.WorkflowChange
import com.gaiaframework.code.android.feature.session.SessionStore

data class WorkflowEditor(
    val current: CodeWorkflow? = null,
    val steps: List<RoutineStep> = emptyList(),
    val pending: WorkflowChange? = null,
    val loaded: Boolean = false,
) {
    val editable get() = loaded && current?.running != true && pending == null
    val ids get() = steps.map { it.routine.id }

    fun accepts(routine: CodeRoutine): Boolean =
        editable && steps.size < 8 && routine.id !in ids && (routine.requiresPassing == null || routine.requiresPassing in ids)
}

class WorkflowActions internal constructor(
    private val store: SessionStore,
    private val navigation: NavigationActions,
) {
    private val ui get() = store.ui
    private val editor get() = ui.workflow?.takeIf { ui.canStartRoutine && ui.access?.workflows == true && ui.catalog != null }

    fun show() {
        if (!ui.canStartRoutine || ui.access?.workflows != true || ui.catalog == null) return
        store.ui = ui.copy(workflow = WorkflowEditor())
        refresh()
    }

    fun close() {
        if (!ui.busy) store.ui = ui.copy(workflow = null)
    }

    fun add(routine: CodeRoutine) {
        val form = editor ?: return
        if (!form.accepts(routine) || routine !in ui.catalog.orEmpty() || routine.target(ui.access) == null) return
        store.ui = ui.copy(workflow = form.copy(steps = form.steps + RoutineStep(routine)))
    }

    fun removeLast() {
        val form = editor?.takeIf { it.editable } ?: return
        store.ui = ui.copy(workflow = form.copy(steps = form.steps.dropLast(1)))
    }

    fun dependency(
        index: Int,
        id: String,
    ) {
        val form = editor?.takeIf { it.editable } ?: return
        val step = form.steps.getOrNull(index) ?: return
        if (id == step.routine.requiresPassing || id !in form.ids.take(index)) return
        val gates = if (id in step.after) step.after - id else step.after + id
        val updated = form.steps.toMutableList()
        updated[index] = step.copy(after = gates)
        store.ui = ui.copy(workflow = form.copy(steps = updated))
    }

    fun openTask(id: String) {
        val flow = editor?.current ?: return
        if (flow.steps.none { it.taskId == id }) return
        store.ui = ui.copy(catalog = null, workflow = null)
        navigation.reconcile(id)
    }

    fun refresh() = request(null)

    fun start() {
        val form = editor?.takeIf { it.editable && it.steps.size in 2..8 } ?: return
        if (form.steps.any { it.routine !in ui.catalog.orEmpty() }) return
        request(WorkflowChange.Start(form.steps, ui.access ?: return))
    }

    fun cancel(id: String) {
        val form = editor ?: return
        val active = form.current?.takeIf { it.id == id && it.running && form.pending == null } ?: return
        request(WorkflowChange.Cancel(active))
    }

    fun retry() {
        val pending = editor?.pending ?: return
        request(pending)
    }

    private fun request(change: WorkflowChange?) {
        val service = store.api ?: return
        val form = editor ?: return
        val access = ui.access ?: return
        store.once {
            val fresh = service.sessions.capabilities()
            if (service !== store.api) return@once
            if (!fresh.supported ||
                !fresh.workflows ||
                !fresh.routines ||
                fresh.targets != access.targets ||
                access.interactive &&
                !fresh.interactive ||
                access.canReview &&
                !fresh.canReview
            ) {
                throw CodeFailure(403)
            }
            if (change != null) store.ui = ui.copy(workflow = form.copy(pending = change))
            val flow = service.sessions.workflow(fresh, change)
            if (service !== store.api) return@once
            val catalog = ui.catalog.orEmpty()
            if (flow?.steps?.any { step ->
                    catalog.none { it.id == step.id && it.revision == step.revision && it.target(fresh) != null }
                } == true
            ) {
                throw CodeFailure(409)
            }
            store.ui = ui.copy(workflow = WorkflowEditor(current = flow, loaded = true))
        }
    }
}
