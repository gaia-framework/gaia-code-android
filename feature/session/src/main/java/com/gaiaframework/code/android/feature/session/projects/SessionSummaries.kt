package com.gaiaframework.code.android.feature.session.projects

import com.gaiaframework.code.CodeSession

internal val CodeSession.needsUpdates get() = active || question != null || approval != null

/**
 * Keep existing rows still while jobs race to update their timestamps. Explicit refresh restores
 * server order. Only the detail endpoint can advance the open task alongside its editor state.
 */
internal fun List<CodeSession>.refreshSummaries(
    incoming: List<CodeSession>,
    selectedId: String?,
): List<CodeSession> {
    val remaining = incoming.associateByTo(linkedMapOf()) { it.id }
    val retained =
        mapNotNull { current ->
            val next = remaining.remove(current.id)
            when {
                next == null -> null
                next.host != current.host || next.targetId != current.targetId -> next
                current.id == selectedId -> current
                next.version < current.version || next == current -> current
                else -> next
            }
        }
    return when {
        remaining.isNotEmpty() -> remaining.values + retained
        retained == this -> this
        else -> retained
    }
}
