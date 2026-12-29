package com.gaiaframework.code.android.feature.session.agents

import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.RunAgent
import com.gaiaframework.code.android.feature.session.SessionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

@ConsistentCopyVisibility
data class AgentPanel internal constructor(
    val activityId: String,
    val agents: List<RunAgent>,
    val selectedId: String? = null,
    val loading: TranscriptRequest? = null,
    val failed: TranscriptRequest? = null,
    val unavailable: Boolean = false,
    internal val window: TranscriptWindow = TranscriptWindow(),
) {
    val selected get() = agents.firstOrNull { it.id == selectedId }
    val messages get() = window.messages
    val loaded get() = window.loaded
    val hasEarlier get() = window.hasEarlier && !unavailable
    val hasNewer get() = window.hasNewer && !unavailable
    val following get() = window.following && !unavailable && failed == null
}

/** A read-only destination tied to the current pairing, task, activity and selected assignment. */
class AgentInspector internal constructor(
    private val store: SessionStore,
) {
    private val panel = MutableStateFlow<AgentPanel?>(null)
    val state = panel.asStateFlow()
    private var epoch = 0L

    fun open(activityId: String) {
        if (store.api == null || store.ui.access?.canReview != true) return
        val agents = store.turns.agents(activityId)
        if (agents.isEmpty()) return
        epoch++
        panel.value = AgentPanel(activityId, agents, agents.singleOrNull()?.id)
    }

    fun inspect(id: String) {
        val current = panel.value ?: return
        if (current.agents.none { it.id == id }) return
        epoch++
        panel.value = AgentPanel(current.activityId, current.agents, id)
    }

    fun back() {
        val current = panel.value ?: return
        if (current.selectedId == null || current.agents.size == 1) return close()
        epoch++
        panel.value = AgentPanel(current.activityId, current.agents)
    }

    fun close() {
        epoch++
        panel.value = null
    }

    internal fun sync() {
        val current = panel.value ?: return
        val agents = store.turns.agents(current.activityId)
        if (agents.isEmpty()) return close()
        if (current.selectedId != null && agents.none { it.id == current.selectedId }) {
            epoch++
            panel.value = AgentPanel(current.activityId, agents)
        } else if (agents != current.agents) {
            panel.value = current.copy(agents = agents)
        }
    }

    /** Refreshes are owned by a visible, resumed screen. Never block normal task mutations. */
    suspend fun load(request: TranscriptRequest = TranscriptRequest.LATEST) {
        val current = panel.value ?: return
        val agentId = current.selectedId ?: return
        val service = store.api ?: return
        val taskId = store.ui.selected?.id ?: return
        if (store.ui.access?.canReview != true || current.loading != null) return
        if (request == TranscriptRequest.EARLIER && !current.hasEarlier) return
        if (request == TranscriptRequest.NEWER && !current.hasNewer) return

        val owner = epoch

        fun active() = epoch == owner && service === store.api && taskId == store.ui.selected?.id && store.ui.access?.canReview == true

        panel.value = current.copy(loading = request, failed = null)
        try {
            val transcript =
                withContext(Dispatchers.IO) {
                    service.sessions.agentTranscript(taskId, current.activityId, agentId, current.window.cursor(request))
                }
            coroutineContext.ensureActive()
            if (!active()) return
            panel.value = panel.value?.copy(window = current.window.withPage(request, transcript), unavailable = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (!active()) return
            when ((failure as? CodeFailure)?.status) {
                401, 403 -> store.handle(failure)
                404 -> panel.value = panel.value?.copy(unavailable = true)
                else -> panel.value = panel.value?.copy(failed = request)
            }
        } finally {
            if (active()) panel.value = panel.value?.copy(loading = null)
        }
    }
}
