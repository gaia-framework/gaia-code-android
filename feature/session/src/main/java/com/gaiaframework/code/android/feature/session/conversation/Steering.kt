package com.gaiaframework.code.android.feature.session.conversation

import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.SteeringMessage
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.sameWorkAs

/** A queued turn may already have started by the time a lost receipt is recovered. */
internal fun CodeCommand.Steer.receipt(snapshot: CodeSession): SteeringMessage? {
    if (snapshot.id != session.id || snapshot.host != session.host || snapshot.targetId != session.targetId) return null

    fun matches(item: SteeringMessage) = item.id == requestId && item.prompt == prompt
    return snapshot.steering.firstOrNull(::matches)
        ?: snapshot.history.asReversed().firstNotNullOfOrNull { it.steering.firstOrNull(::matches) }
}

private fun SessionStore.steeringFailed(error: Exception) {
    if (error is CodeFailure && error.conflict) {
        ui = ui.copy(error = "Not delivered. Your draft is saved here. Refresh to check the current run.")
    } else {
        handle(error)
    }
}

/** Steering never changes the queued turn or the selected model, effort or permissions. */
internal fun SessionStore.steer(rendered: CodeSession) {
    val current = ui
    val access = current.access ?: return
    val session = current.selected ?: return
    val service = api ?: return
    val text = current.taskDraft.trim()
    if (!current.canSteer || current.busy || current.dirty || current.shell != null || current.newTask != null) return
    if (!rendered.canSteer(access) || !session.sameWorkAs(rendered) || text.length !in 1..FOLLOW_UP_LIMIT) return

    val command =
        current.attemptedSteer?.takeIf { session.sameWorkAs(it.session) && it.prompt == text }
            ?: CodeCommand.Steer(session, text, access)

    once(onFailure = ::steeringFailed) {
        ui = ui.copy(attemptedSteer = command)
        val next = service.sessions.submit(command)
        if (api !== service || ui.selected?.id != session.id) return@once

        update(next)
        if (api !== service || ui.selected?.id != session.id) return@once
        if (command.receipt(next) == null) {
            ui = ui.copy(error = "Delivery unconfirmed. Refresh before trying again.")
        }
    }
}
