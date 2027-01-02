package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.domain.DeviceKeyLost
import com.gaiaframework.code.android.core.domain.DeviceLocked
import com.gaiaframework.code.android.core.domain.GrantVault
import com.gaiaframework.code.android.core.domain.SpeechDevice
import com.gaiaframework.code.android.core.domain.VerificationRequired
import com.gaiaframework.code.android.core.domain.WorkspaceRepository
import com.gaiaframework.code.android.core.model.DebugLaunch
import com.gaiaframework.code.android.feature.session.agents.AgentInspector
import com.gaiaframework.code.android.feature.session.browser.BrowserController
import com.gaiaframework.code.android.feature.session.connection.PairingLifetime
import com.gaiaframework.code.android.feature.session.connection.RECONNECT
import com.gaiaframework.code.android.feature.session.connection.RemovedDevice
import com.gaiaframework.code.android.feature.session.conversation.FollowUpRecovery
import com.gaiaframework.code.android.feature.session.conversation.QuestionDrafts
import com.gaiaframework.code.android.feature.session.conversation.QuestionRecovery
import com.gaiaframework.code.android.feature.session.conversation.TurnHistory
import com.gaiaframework.code.android.feature.session.editor.DraftRecovery
import com.gaiaframework.code.android.feature.session.editor.draftTarget
import com.gaiaframework.code.android.feature.session.media.AttachmentDraft
import com.gaiaframework.code.android.feature.session.speech.SpeechActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant

/** Main-thread owner of the authenticated workspace and its one mutation at a time. */
internal class SessionStore(
    val scope: CoroutineScope,
    val now: () -> Instant = Instant::now,
    device: SpeechDevice? = null,
) {
    val turns = TurnHistory(this)
    val agents = AgentInspector(this)
    val browser = BrowserController(this)
    val speech = device?.let { SpeechActions(this, it) }
    private val value = MutableStateFlow(WorkbenchState())
    val state = value.asStateFlow()
    var ui: WorkbenchState
        get() = value.value
        set(v) {
            val previous = value.value
            val changedTask =
                previous.selected?.id != v.selected?.id ||
                    previous.selected?.host != v.selected?.host ||
                    previous.selected?.targetId != v.selected?.targetId
            if (changedTask ||
                previous.access?.canReview != v.access?.canReview ||
                (v.selected?.historyStart ?: 0) < (previous.selected?.historyStart ?: 0)
            ) {
                turns.reset()
                agents.close()
            }
            // The new-task sheet changes the call destination but leaves the conversation underneath it.
            if (changedTask || previous.newTask?.targetId != v.newTask?.targetId || previous.newTask?.baseBranch != v.newTask?.baseBranch) {
                speech?.leave()
            } else if (previous.panel != v.panel) {
                // A call belongs to the task. Only one-off playback belongs to a panel.
                speech?.stopPlayback()
            }
            if (v.access?.groupedQuestions != true || !v.access.questions) questionDrafts.clear()
            if (changedTask || !v.canBrowse || v.panel != Panel.BROWSER && previous.panel == Panel.BROWSER) browser.hide()
            if (changedTask || !v.canBrowse || previous.selected?.browserActivity != v.selected?.browserActivity) {
                browser.updateCard(v.selected?.browserActivity.takeIf { v.canBrowse })
            }
            value.value = v.revealPanel()
            if (!changedTask && previous.taskDraft != v.taskDraft) followUps.changed()
            if (previous.selected !== v.selected) agents.sync()
            if (!changedTask && previous.questionDrafts != null && previous.questionDrafts.groupId != v.questionDrafts?.groupId) {
                previous.draftTarget?.let(answers::remove)
            }
        }

    // The in-memory cache also handles temporary sessions and attachments. Only trusted text may be sealed.
    private data class DraftOwner(
        val sessionId: String,
        val targetId: String?,
        val host: String,
    )

    private val CodeSession.draftOwner get() = DraftOwner(id, targetId, host)

    private class Draft(
        val text: String,
        val attachments: List<AttachmentDraft>,
    )

    private val unsent = mutableMapOf<DraftOwner, Draft>()
    private val questionDrafts = mutableMapOf<DraftOwner, QuestionDrafts>()

    var api: WorkspaceRepository? = null
        set(next) {
            if (field !== next) {
                agents.close()
                browser.hide()
                browser.updateCard(null)
                unsent.clear()
                questionDrafts.clear()
                answers.cancel()
            }
            field = next
        }

    private var operation: Job? = null
    var fileRead: Job? = null
    val lifetime = PairingLifetime(this, now)
    var vault: GrantVault? = null
    var pendingSelection: String? = null
    var generation = 0L
    val drafts = DraftRecovery(this)
    val answers = QuestionRecovery(this)
    val followUps = FollowUpRecovery(this)
    val launches = mutableMapOf<String, DebugLaunch>()

    var trustFailure: ((Exception) -> Unit)? = null

    fun clear(
        message: String? = null,
        forget: Boolean = true,
    ) {
        generation++
        speech?.clear()
        drafts.cancel()
        launches.clear()
        pendingSelection = null
        if (forget) {
            followUps.cancel()
            vault?.forget()
        }
        lifetime.cancel()
        operation?.cancel()
        fileRead?.cancel()
        api = null
        ui = WorkbenchState(error = message)
    }

    fun once(
        onFailure: (Exception) -> Unit = ::handle,
        block: suspend () -> Unit,
    ) {
        if (ui.busy) return
        val owner = generation
        ui = ui.copy(busy = true, error = null)
        operation =
            scope.launch {
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (owner == generation) onFailure(e)
                } finally {
                    if (owner == generation) ui = ui.copy(busy = false)
                }
            }
    }

    fun handle(e: Exception) {
        val status = (e as? CodeFailure)?.status
        val deviceError = e is RemovedDevice || e is VerificationRequired || e is DeviceKeyLost || e is DeviceLocked
        if (ui.trusted && (deviceError || status == 401 || status == 403)) {
            trustFailure?.invoke(e)
            return
        }
        if (status == 401) {
            clear(
                if (ui.access == null) {
                    "That code is invalid or expired. Request a new code."
                } else {
                    RECONNECT
                },
            )
            return
        }
        if (status == 403) {
            clear("Access was denied. Pair again with an authorized account.")
            return
        }
        ui =
            ui.copy(
                error =
                    when {
                        status == 409 -> "State changed or the checkout is busy. Refresh before trying again."
                        status == 404 -> "This item is no longer available. Refresh to see current data."
                        status == 429 -> "Too many requests. Try again in a moment."
                        status != null && status in 400..499 -> "Request declined. Review the current task and permissions."
                        ui.access == null -> "Check the server address and pairing code."
                        else -> "Couldn’t confirm the request. Refresh before repeating it."
                    },
            )
    }

    private fun rememberPrompt() {
        val selected = ui.selected ?: return
        if (ui.taskDraft.isNotBlank() || ui.attachments.isNotEmpty()) {
            unsent[selected.draftOwner] = Draft(ui.taskDraft, ui.attachments)
        }
        ui.questionDrafts?.let { questionDrafts[selected.draftOwner] = it }
    }

    fun clearSelection() {
        rememberPrompt()
        fileRead?.cancel()
        ui = withoutSelection()
    }

    private fun withoutSelection() =
        WorkbenchState(
            access = ui.access,
            pairingEnds = ui.pairingEnds,
            trusted = ui.trusted,
            server = ui.server,
            sessions = ui.sessions,
            projects = ui.projects,
            busy = ui.busy,
            browser = ui.browser,
            sessionFilter = ui.sessionFilter,
        )

    /** Bind a voice-created task in one transition, keeping only that call and the unsent draft. */
    suspend fun adoptVoiceTask(
        session: CodeSession,
        draft: NewTask,
    ): Boolean {
        val service = api ?: return false
        val verification = service.sessions.checkout(session, ui.access)
        val call = speech?.state?.value ?: return false
        if (api !== service || ui.newTask != draft || session.id != call.created || session.targetId != draft.targetId) return false
        fileRead?.cancel()
        rememberPrompt()
        turns.reset()
        agents.close()
        value.value =
            withoutSelection()
                .showRecentSessions()
                .withSession(session, verification)
                .copy(taskDraft = draft.prompt, attachments = draft.attachments)
        drafts.load()
        return true
    }

    suspend fun select(session: CodeSession?) {
        if (session != null && ui.sessions.any { it.id == session.id && it.version > session.version }) throw CodeFailure(409)
        clearSelection()
        if (session != null) {
            update(session)
            drafts.load()
        }
    }

    suspend fun update(next: CodeSession) {
        val service = api ?: return
        val verification = service.sessions.checkout(next, ui.access)
        if (api == service) applySnapshot(next, verification)
    }

    fun applySnapshot(
        next: CodeSession,
        verification: Checkout,
        passive: Boolean = false,
    ) {
        val restored = if (ui.selected == null) unsent.remove(next.draftOwner) else null
        val current = if (restored == null) ui else ui.copy(taskDraft = restored.text, attachments = restored.attachments)
        val updated = current.withSession(next, verification, passive)
        if (ui.selected?.version != next.version) fileRead?.cancel()
        val drafts = if (ui.selected == null) questionDrafts.remove(next.draftOwner) else null
        ui =
            if (drafts != null && updated.questionDrafts != null && next.question != null) {
                updated.copy(questionDrafts = drafts.sync(requireNotNull(next.question)))
            } else {
                updated
            }
    }
}
