package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeTurn
import com.gaiaframework.code.RunEntry
import com.gaiaframework.code.TurnPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

private const val PAGE_SIZE = 40
private const val CACHE_PAGES = 4
private const val PREFETCH = 12

/** Absolute indices stay stable while a poll replaces the most recent turns. */
@ConsistentCopyVisibility
data class TurnWindow internal constructor(
    internal val pages: Map<Int, TurnPage> = emptyMap(),
    internal val failed: Set<Int> = emptySet(),
) {
    fun turn(
        session: CodeSession,
        index: Int,
    ): CodeTurn? {
        if (index >= session.historyStart) return session.history.getOrNull(index - session.historyStart)
        val offset = pageStart(index)
        return pages[offset]?.history?.getOrNull(index - offset)
    }

    fun unavailable(index: Int) = pageStart(index) in failed

    internal fun withPage(
        page: TurnPage,
        anchor: Int,
    ): TurnWindow {
        val next = pages + (page.historyStart to page)
        val visible = next.keys.sortedBy { kotlin.math.abs(it - anchor) }.take(CACHE_PAGES)
        return copy(pages = next.filterKeys { it in visible }, failed = failed - page.historyStart)
    }

    /** Only entries still accessible in the viewer may be opened. */
    internal fun sessionFor(
        session: CodeSession,
        entry: RunEntry,
    ): CodeSession? {
        fun matches(turn: CodeTurn) = turn.activity?.entries?.contains(entry) == true
        if (session.history.any(::matches)) return session
        for ((start, page) in pages) {
            val index = page.history.indexOfFirst(::matches)
            if (index >= 0 && start + index < session.historyStart) {
                return session.copy(history = page.history, historyStart = start, historyTotal = page.historyTotal)
            }
        }
        return null
    }
}

private fun pageStart(index: Int) = index / PAGE_SIZE * PAGE_SIZE

/** A read-only viewport. No work is queued behind mutations or a running agent. */
class TurnHistory internal constructor(
    private val store: SessionStore,
) {
    private val cache = MutableStateFlow(TurnWindow())
    val window = cache.asStateFlow()
    private var epoch = 0L

    internal fun reset() {
        epoch++
        cache.value = TurnWindow()
    }

    internal fun source(entry: RunEntry): CodeSession? {
        val task = store.ui.selected ?: return null
        return cache.value.sessionFor(task, entry)
    }

    suspend fun load(
        first: Int,
        retry: Boolean = false,
    ) {
        val api = store.api ?: return
        val session = store.ui.selected ?: return
        if (session.historyStart == 0 || store.ui.access?.canReview != true) return
        val owner = epoch

        fun current() =
            owner == epoch &&
                store.api === api &&
                store.ui.selected?.id == session.id &&
                store.ui.access?.canReview == true

        val anchor = pageStart(first)
        val requests =
            listOf(first, first + PREFETCH, first - PREFETCH)
                .filter { it in 0 until session.historyStart }
                .map(::pageStart)
                .distinct()
        for (offset in requests) {
            val required = minOf(PAGE_SIZE, session.historyStart - offset)
            if (cache.value.pages[offset]
                    ?.history
                    ?.size == required ||
                !retry &&
                offset in cache.value.failed
            ) {
                continue
            }
            if (!current()) return
            try {
                val page = withContext(Dispatchers.IO) { api.sessions.history(session.id, offset) }
                coroutineContext.ensureActive()
                if (!current()) return
                if (page.historyStart != offset || page.historyTotal < session.turnCount || page.history.isEmpty()) throw CodeFailure(409)
                // Never cache a still-mutable final turn from an overlapping page.
                val stable = page.copy(history = page.history.take(session.historyStart - offset))
                cache.value = cache.value.withPage(stable, anchor)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (!current()) return
                if ((error as? CodeFailure)?.status in setOf(401, 403)) {
                    store.handle(error)
                    return
                }
                cache.value = cache.value.copy(failed = cache.value.failed.intersect(requests.toSet()) + offset)
            }
        }
    }
}
