package com.gaiaframework.code.android.feature.session.review

import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.RevisionRange
import com.gaiaframework.code.android.core.domain.WorkspaceRepository
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.RestoreDecision
import com.gaiaframework.code.android.feature.session.SessionStore

class ReviewActions internal constructor(
    private val store: SessionStore,
) {
    val rebase = RebaseActions(store)

    fun decide(decision: CodeDecision) {
        val service = store.api ?: return
        val recovery = decision.action == CodeAction.RERUN && decision.session.state == "failed"
        if (!canSubmit(decision, recovery)) return
        store.once {
            if (recovery && !checkoutCurrent(service, decision.session)) return@once
            val result =
                try {
                    service.sessions.submit(CodeCommand.Review(decision))
                } catch (error: CodeFailure) {
                    if (recovery && error.conflict) store.update(service.sessions.detail(decision.session.id))
                    throw error
                }
            if (store.api === service) store.update(result)
        }
    }

    private fun canSubmit(
        decision: CodeDecision,
        recovery: Boolean,
    ): Boolean {
        val ui = store.ui
        val access = ui.access ?: return false
        if (recovery && (!ui.verified || ui.reconnecting)) return false
        return ui.selected == decision.session &&
            ui.scope == ReviewScope.BRANCH &&
            ui.reviewActionsEnabled &&
            ui.range == null &&
            ui.checkout.allows(decision.action) &&
            decision.action.canConfirm(decision.session, access)
    }

    private suspend fun checkoutCurrent(
        service: WorkspaceRepository,
        task: CodeSession,
    ): Boolean {
        val fresh = service.sessions.checkout(task, store.ui.access)
        if (store.api !== service || store.ui.selected != task) return false
        if (fresh == Checkout.CURRENT) return true
        store.ui = store.ui.copy(checkout = fresh, error = "Refresh the checkout and inspect the current changes before trying again.")
        return false
    }

    fun range(range: RevisionRange) {
        val service = store.api ?: return
        val task = store.ui.selected ?: return
        val access = store.ui.access ?: return
        if (!access.reviewScopes || !range.available(task, access)) return
        store.once {
            val patch = service.sessions.range(task, access, range)
            if (store.api === service) store.ui = store.ui.copy(scope = ReviewScope.BRANCH, diff = patch, range = range)
        }
    }

    fun scope(scope: ReviewScope) {
        val service = store.api ?: return
        val s = store.ui.selected ?: return
        if (store.ui.access?.reviewScopes != true || s.state != "review") return
        store.once {
            val patch =
                try {
                    service.sessions.review(s.id, scope)
                } catch (failure: CodeFailure) {
                    if (scope != ReviewScope.LAST || failure.status != 404) throw failure
                    store.ui = store.ui.copy(missingLast = true)
                    return@once
                }
            if (scope == ReviewScope.BRANCH && patch.revision != s.review?.revision) throw CodeFailure(409)
            store.ui = store.ui.copy(scope = scope, diff = patch, range = null)
        }
    }

    fun preview(
        s: CodeSession,
        checkpoint: String,
    ) {
        val service = store.api ?: return
        if (store.ui.selected != s || store.ui.dirty || store.ui.shell != null || !store.ui.canRestore) return
        store.once {
            val patch = service.preview(s, checkpoint)
            store.ui = store.ui.copy(restore = RestoreDecision(s, checkpoint, patch))
        }
    }

    fun cancelRestore() {
        store.ui = store.ui.copy(restore = null)
    }

    fun restore(decision: RestoreDecision) {
        val service = store.api ?: return
        if (store.ui.restore != decision ||
            store.ui.selected != decision.task ||
            store.ui.dirty ||
            store.ui.shell != null ||
            !store.ui.canRestore ||
            decision.preview.truncated
        ) {
            return
        }
        cancelRestore()
        store.once { store.update(service.restore(decision.task, decision.checkpoint)) }
    }

    fun snapshot(s: CodeSession) {
        val service = store.api ?: return
        if (store.ui.selected != s || !store.ui.canSnapshot) return
        store.once {
            store.update(service.snapshot(s))
            store.ui = store.ui.copy(panel = Panel.CHANGES)
        }
    }

    fun recover(s: CodeSession) {
        val service = store.api ?: return
        if (store.ui.selected != s || !store.ui.canRecover || store.ui.panel != Panel.CHANGES || store.ui.error != null) return
        store.once { store.update(service.recover(s)) }
    }

    fun stage(
        s: CodeSession,
        path: String,
        stage: Boolean,
    ) {
        val service = store.api ?: return
        val action = if (stage) "stage" else "unstage"
        if (s != store.ui.selected ||
            action !in
            store.ui.access
                ?.actions
                .orEmpty() ||
            !store.ui.canStage(stage, path)
        ) {
            return
        }
        store.once { store.update(service.stage(s, path, stage)) }
    }

    fun stageHunk(
        s: CodeSession,
        selection: HunkSelection,
    ) {
        val service = store.api ?: return
        if (s != store.ui.selected || !store.ui.matches(selection)) return
        val scope = store.ui.scope
        store.once {
            val next = service.stage(s, selection.path, selection.stage, selection.selector)
            if (next.id != s.id || next.version <= s.version) throw CodeFailure(409)
            store.update(next)
            if (store.api == service && store.ui.selected?.version == next.version && store.ui.interactive && store.ui.verified) {
                val refreshed = service.sessions.review(next.id, scope)
                if (store.api == service &&
                    store.ui.selected?.version == next.version
                ) {
                    store.ui = store.ui.copy(scope = scope, diff = refreshed)
                }
            }
        }
    }
}
