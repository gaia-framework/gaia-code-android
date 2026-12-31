package com.gaiaframework.code.android.feature.session.projects

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.ManagedRepositories
import com.gaiaframework.code.REPOSITORY_QUERY_LIMIT
import com.gaiaframework.code.RepositoryChange
import com.gaiaframework.code.RepositoryOperation
import com.gaiaframework.code.android.core.domain.WorkspaceRepository
import com.gaiaframework.code.android.feature.session.SessionStore
import com.gaiaframework.code.android.feature.session.WorkbenchState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class RepositoryBrowser(
    val imported: Boolean,
    val query: String = "",
    val page: Int = 1,
    val catalog: ManagedRepositories? = null,
    val error: String? = null,
    val notice: String? = null,
    val saving: Boolean = false,
) {
    val loading get() = catalog == null && error == null
}

fun WorkbenchState.inUse(targetId: String) =
    selected?.targetId == targetId ||
        newTask?.targetId == targetId ||
        targetId in newTask?.additionalTargetIds.orEmpty() ||
        sessions.any { it.targetId == targetId && it.active }

class RepositoryActions internal constructor(
    private val store: SessionStore,
    private val navigation: NavigationActions,
) {
    private var search: Job? = null

    fun open(imported: Boolean = false) {
        val ui = store.ui
        if (ui.busy || ui.repositories != null || ui.access?.managedRepositories != true) return
        load(RepositoryBrowser(imported))
    }

    fun dismiss() {
        if (store.ui.repositories?.saving == true) return
        search?.cancel()
        store.ui = store.ui.copy(repositories = null)
    }

    fun show(imported: Boolean) {
        val current = store.ui.repositories ?: return
        if (!current.saving && current.imported != imported) load(RepositoryBrowser(imported))
    }

    fun find(query: String) {
        val current = store.ui.repositories ?: return
        if (current.saving || current.imported || query.length > REPOSITORY_QUERY_LIMIT || query.any(Char::isISOControl)) return
        if (current.query != query) load(RepositoryBrowser(false, query), debounce = true)
    }

    fun page(forward: Boolean) {
        val current = store.ui.repositories ?: return
        val catalog = current.catalog ?: return
        if (current.saving || current.imported || (forward && !catalog.hasMore) || (!forward && current.page <= 1)) return
        load(RepositoryBrowser(false, current.query, current.page + if (forward) 1 else -1))
    }

    fun reload() {
        val current = store.ui.repositories ?: return
        if (current.saving || current.loading || store.ui.busy) return
        load(RepositoryBrowser(current.imported, current.query, current.page), reconcile = true)
    }

    private fun load(
        next: RepositoryBrowser,
        debounce: Boolean = false,
        reconcile: Boolean = false,
    ) {
        val service = store.api ?: return
        if (store.ui.access?.managedRepositories != true) return
        val owner = store.generation
        search?.cancel()
        store.ui = store.ui.copy(repositories = next)

        fun current() = store.generation == owner && store.api === service && store.ui.repositories == next
        search =
            store.scope.launch {
                if (debounce) delay(350)
                fetchCatalog(next, service, reconcile, ::current)
            }
    }

    private suspend fun fetchCatalog(
        next: RepositoryBrowser,
        service: WorkspaceRepository,
        reconcile: Boolean,
        current: () -> Boolean,
    ) {
        try {
            if (reconcile) navigation.reloadRepositories(service)
            if (!current()) return
            val result = service.sessions.repositories(next.query, next.page)
            if (current()) store.ui = store.ui.copy(repositories = next.copy(catalog = result))
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (current()) failed(error)
        }
    }

    fun apply(change: RepositoryChange) {
        val ui = store.ui
        val state = ui.repositories ?: return
        val service = store.api ?: return
        if (ui.busy || state.saving || ui.access?.managedRepositories != true || state.catalog?.permits(change) != true) return
        if (change.operation == RepositoryOperation.REMOVE && ui.inUse(requireNotNull(change.item.targetId))) return
        val saving = state.copy(saving = true, notice = null)
        store.ui = ui.copy(repositories = saving)
        store.once(::failed) {
            service.sessions.changeRepository(change)
            if (store.api !== service || store.ui.repositories != saving) return@once
            val removedTarget = change.item.targetId.takeIf { change.operation == RepositoryOperation.REMOVE }
            navigation.reloadRepositories(service, removedTarget)
            if (store.api !== service || store.ui.repositories != saving) return@once
            val notice =
                when (change.operation) {
                    RepositoryOperation.IMPORT -> "Ready to use in Managed Docker."
                    RepositoryOperation.REFRESH -> "Source updated for new tasks."
                    RepositoryOperation.REMOVE -> "Import removed from GAIA."
                }
            load(RepositoryBrowser(true, notice = notice))
        }
    }

    private fun failed(error: Exception) {
        val current = store.ui.repositories ?: return
        val message =
            when ((error as? CodeFailure)?.status) {
                401 -> return store.handle(error)
                403 -> "Check your GitHub connection and repository permissions in GAIA Assistant."
                409 -> "The repository or import list changed. Reload before trying again."
                422 -> "Check the repository and search text, then reload."
                429 -> "Too many requests. Wait a moment before reloading."
                else ->
                    if (current.saving) {
                        "Couldn’t confirm the change. Reload the list before trying again."
                    } else {
                        "Couldn’t load repositories. Check your connection and reload."
                    }
            }
        store.ui = store.ui.copy(repositories = current.copy(saving = false, catalog = null, error = message))
    }
}
