package com.gaiaframework.code.android.feature.session.review

import com.gaiaframework.code.RebaseConflict
import com.gaiaframework.code.RebasePlan
import com.gaiaframework.code.RebaseSide
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.canRebase

data class RebaseReview(
    val plan: RebasePlan,
    val conflicts: Map<String, RebaseConflict> = plan.preview.conflicts.associateBy { it.id },
)

val WorkbenchState.canRebase: Boolean
    get() =
        panel == Panel.CHANGES &&
            scope == ReviewScope.BRANCH &&
            range == null &&
            verified &&
            !dirty &&
            pendingDraft == null &&
            shell == null &&
            restore == null &&
            access?.let { selected?.canRebase(it) } == true

class RebaseActions internal constructor(
    private val store: SessionStore,
) {
    private val ui get() = store.ui

    fun close() {
        if (!ui.busy) store.ui = ui.copy(rebase = null)
    }

    fun inspect() {
        val service = store.api ?: return
        val task = ui.selected ?: return
        val access = ui.access ?: return
        if (!ui.canRebase || ui.rebase != null || ui.error != null) return
        store.once {
            val preview = service.sessions.rebase(task, access)
            if (store.api === service) store.ui = ui.copy(rebase = RebaseReview(preview))
        }
    }

    private fun current(review: RebaseReview) =
        ui.canRebase && !ui.busy && ui.error == null && ui.rebase === review && review.plan.task == ui.selected

    fun choose(
        review: RebaseReview,
        id: String,
        side: RebaseSide,
    ) {
        if (!current(review) ||
            review.plan.preview.ready ||
            review.plan.preview.conflicts
                .none { it.id == id }
        ) {
            return
        }
        store.ui = ui.copy(rebase = review.copy(plan = review.plan.choose(id, side)))
    }

    fun preview(review: RebaseReview) {
        val service = store.api ?: return
        val access = ui.access ?: return
        val plan = review.plan
        if (!current(review) || !plan.complete || plan.preview.ready || plan.preview.conflicts.isEmpty()) return
        store.once {
            val next = service.sessions.rebase(plan.task, access, plan)
            if (store.api !== service) return@once
            store.ui = ui.copy(rebase = RebaseReview(next, review.conflicts + next.preview.conflicts.associateBy { it.id }))
        }
    }

    fun apply(review: RebaseReview) {
        val service = store.api ?: return
        val access = ui.access ?: return
        if (!current(review) || !review.plan.preview.ready || review.plan.preview.upToDate) return
        store.once {
            store.ui = ui.copy(rebase = null)
            val updated = service.sessions.applyRebase(review.plan, access)
            if (store.api === service) store.update(updated)
        }
    }
}
