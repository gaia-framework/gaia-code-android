package com.gaiaframework.code.android.feature.session.conversation

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.CodeSessions
import com.gaiaframework.code.CodeTurn
import com.gaiaframework.code.RunAgent
import com.gaiaframework.code.RunEntry
import com.gaiaframework.code.TurnPage
import com.gaiaframework.code.android.feature.session.SessionStore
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

/** Visible pages take priority, followed by one look-ahead on each side. */
internal fun pagesNear(
    first: Int,
    last: Int,
    historyStart: Int,
): Set<Int> =
    buildSet {
        if (first < 0 || last < first || historyStart <= 0) return@buildSet
        val edge = historyStart - 1
        for (offset in pageStart(first)..minOf(last, edge) step PAGE_SIZE) {
            if (first <= edge) add(offset)
        }
        if (last < edge) add(pageStart(last + minOf(PREFETCH, edge - last)))
        val previous = (first - PREFETCH).coerceAtLeast(0)
        if (previous <= edge) add(pageStart(previous))
    }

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

    internal fun agents(activityId: String): List<RunAgent> {
        val task = store.ui.selected ?: return emptyList()
        val visible =
            sequence {
                yieldAll(task.history)
                for ((offset, page) in cache.value.pages) {
                    for ((index, turn) in page.history.withIndex()) {
                        if (offset + index < task.historyStart) yield(turn)
                    }
                }
            }
        return visible
            .firstOrNull { it.activity?.id == activityId }
            ?.activity
            ?.agents
            .orEmpty()
            .distinctBy { it.id }
    }

    suspend fun load(
        first: Int,
        last: Int = first,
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
        val requests = pagesNear(first, last, session.historyStart)
        for (offset in requests) {
            if (!needsPage(offset, session.historyStart, retry)) continue
            if (!current()) return
            if (!loadPage(api.sessions, session, offset, anchor, requests, ::current)) return
        }
    }

    /** A missing page is retryable. A changed task or lost access stops the entire prefetch. */
    private suspend fun loadPage(
        api: CodeSessions,
        session: CodeSession,
        offset: Int,
        anchor: Int,
        requests: Set<Int>,
        current: () -> Boolean,
    ): Boolean {
        try {
            val page = withContext(Dispatchers.IO) { api.history(session.id, offset) }
            coroutineContext.ensureActive()
            if (!current()) return false
            cachePage(session, page, offset, anchor)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (!current()) return false
            if ((error as? CodeFailure)?.status in setOf(401, 403)) {
                store.handle(error)
                return false
            }
            cache.value = cache.value.copy(failed = cache.value.failed.intersect(requests) + offset)
        }
        return true
    }

    private fun needsPage(
        offset: Int,
        historyStart: Int,
        retry: Boolean,
    ): Boolean {
        val required = minOf(PAGE_SIZE, historyStart - offset)
        val window = cache.value
        return window.pages[offset]?.history?.size != required && (retry || offset !in window.failed)
    }

    private fun cachePage(
        session: CodeSession,
        page: TurnPage,
        offset: Int,
        anchor: Int,
    ) {
        if (page.historyStart != offset || page.historyTotal < session.turnCount || page.history.isEmpty()) throw CodeFailure(409)
        // Never cache a still-mutable final turn from an overlapping page.
        val stable = page.copy(history = page.history.take(session.historyStart - offset))
        cache.value = cache.value.withPage(stable, anchor)
    }
}
