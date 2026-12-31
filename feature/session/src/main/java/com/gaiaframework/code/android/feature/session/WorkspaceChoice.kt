package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeTarget
import com.gaiaframework.code.MAX_ADDITIONAL_TARGETS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI

val CodeTarget.taskModes: List<String>
    get() = accessModes?.let { advertised -> listOf("read", "workspace", "full").filter { it in advertised } } ?: listOf("workspace")

val CodeTarget.initialMode: String
    get() = if ("workspace" !in taskModes && "read" in taskModes) "read" else "workspace"

val CodeTarget.startingBranches: List<String>
    get() = if (local) listOf(branch) else (listOf(branch) + baseBranches.filter { it.isNotBlank() }).distinct()

class BranchOptions internal constructor(
    internal val target: CodeTarget,
    val names: List<String> = target.startingBranches,
    val truncated: Boolean = false,
    val retry: Boolean = false,
)

internal suspend fun SessionStore.loadBranches(target: CodeTarget): BranchOptions? {
    val service = api ?: return null
    val sheet = ui.newTask?.sheetId ?: return null

    fun current() =
        api === service &&
            ui.newTask?.let { it.sheetId == sheet && it.targetId == target.id } == true &&
            ui.access?.targets?.contains(target) == true

    if (!current()) return null
    return try {
        val live = withContext(Dispatchers.IO) { service.sessions.branches(target.id) }
        when {
            !current() -> null
            live == null -> BranchOptions(target)
            live.defaultBranch != target.branch -> BranchOptions(target, retry = true)
            else -> BranchOptions(target, live.branches.distinct(), live.truncated)
        }
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        if (!current()) return null
        if (error is CodeFailure && (error.status == 401 || error.status == 403)) {
            handle(error)
            return null
        }
        BranchOptions(target, retry = true)
    }
}

fun CodeCapabilities.relatedTo(target: CodeTarget): List<CodeTarget> {
    val ids = target.relatedTargetIds.toSet() - target.id
    return targets.filter { it.id in ids }.distinctBy { it.id }
}

/** Never widen an explicit selection when a device disconnects or the host's grants change. */
fun NewTask.validWorkspace(access: CodeCapabilities): Boolean {
    if (textOnly && (!access.repositoryOptional || allowDebug || permissions.enabled || delegation != null || agentEdits)) return false
    if (textOnly && attachments.isNotEmpty()) return false
    if (chatOnly) {
        return attachTo == null && requestedBranch == null && requestedAccess == null && baseBranch == null && additionalTargetIds == null
    }
    val target = access.targets.singleOrNull { it.id == targetId } ?: return false
    val offered = branchOptions?.takeIf { it.target == target }?.names ?: target.startingBranches
    if (accessMode !in target.taskModes || baseBranch != null && baseBranch !in offered) return false
    if (accessMode == "read" && (permissions.enabled || allowDebug || delegation != null || agentEdits)) return false
    val requested = additionalTargetIds ?: return true
    val eligible = access.relatedTo(target).map { it.id }.toSet()
    return requested.size <= MAX_ADDITIONAL_TARGETS && requested.size == requested.distinct().size && eligible.containsAll(requested)
}

/** Construct the same-origin Assistant route from the paired API. Never forward a query, fragment or credentials. */
fun githubSettingsLink(server: String): String? {
    val api = runCatching { URI(server) }.getOrNull() ?: return null
    if (api.scheme != "https" || api.host.isNullOrBlank() || api.userInfo != null) return null
    if (api.rawQuery != null || api.rawFragment != null || api.port !in -1..65535 || api.port == 0) return null
    return api.resolve("/integrations/github").toASCIIString()
}
