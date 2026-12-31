package com.gaiaframework.code.android.feature.session.conversation

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.SessionPermissions
import com.gaiaframework.code.android.feature.session.WorkbenchState

/** Derive options for one exact checkout. Never assume another target has the same policy. */
data class PermissionOptions(
    val supportsDebug: Boolean,
    val session: Boolean,
    val tools: List<String>,
) {
    val available get() = supportsDebug || tools.isNotEmpty()

    fun restrict(grant: SessionPermissions) =
        SessionPermissions(
            debug = session && supportsDebug && grant.debug,
            autoApprove = session && tools.isNotEmpty() && grant.autoApprove,
        )
}

fun CodeCapabilities?.permissionOptions(id: String?): PermissionOptions {
    val target = this?.targets?.singleOrNull { it.id == id }
    val session = this?.supported == true && sessionPermissions && target != null
    val tools = if (session) target.autoApproveTools.filter(String::isNotBlank).distinct() else emptyList()
    return PermissionOptions(
        supportsDebug = target?.agentDebug == true && !target.local,
        session = session,
        tools = tools,
    )
}

val WorkbenchState.permissionOptions get() = access.permissionOptions(selected?.takeUnless { it.accessMode == "read" }?.targetId)

val WorkbenchState.manualPermissions
    get() = selected?.let { !it.chatOnly && it.resumable && it.queuedPrompt == null && it.routine == null } == true

/** Only a signed-in paired client can explicitly reuse a stored grant on a manual turn. */
val WorkbenchState.savedPermissions
    get() = selected?.permissions?.takeIf { access?.sessionPermissions == true && it.enabled }

val WorkbenchState.nextPermissions
    get() = permissionOptions.restrict(permissionDraft ?: savedPermissions ?: SessionPermissions.Off)
