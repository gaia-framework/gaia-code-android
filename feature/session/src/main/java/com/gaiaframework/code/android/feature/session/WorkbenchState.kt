package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeRoutine
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.HostedCi
import com.gaiaframework.code.MergePreview
import com.gaiaframework.code.ReasoningChoice
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.RevisionRange
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.SessionPermissions
import com.gaiaframework.code.android.core.model.EditorDraft
import com.gaiaframework.code.android.core.model.Exchange
import com.gaiaframework.code.android.core.model.FileBrowser
import com.gaiaframework.code.android.core.model.Shell
import com.gaiaframework.code.android.core.model.Source
import com.gaiaframework.code.android.feature.session.conversation.QuestionDrafts
import com.gaiaframework.code.android.feature.session.editor.DraftStorage
import com.gaiaframework.code.android.feature.session.editor.FileEdit
import com.gaiaframework.code.android.feature.session.editor.GuestReport
import com.gaiaframework.code.android.feature.session.editor.ReadingPosition
import com.gaiaframework.code.android.feature.session.media.AttachmentDraft
import com.gaiaframework.code.android.feature.session.media.UploadProgress
import com.gaiaframework.code.android.feature.session.projects.LinkedTasks
import com.gaiaframework.code.android.feature.session.projects.RepositoryBrowser
import com.gaiaframework.code.android.feature.session.projects.SessionFilter
import com.gaiaframework.code.android.feature.session.projects.WorkflowEditor
import com.gaiaframework.code.android.feature.session.review.RebaseReview
import com.gaiaframework.code.browser.supportsBrowser
import com.gaiaframework.code.browser.workspacePreviewReady
import com.gaiaframework.code.extensions
import com.gaiaframework.code.managed
import java.time.Instant

enum class Panel(
    val title: String,
) {
    TASK("Task"),
    CHANGES("Changes"),
    CHECKS("Checks"),
    FILES("Files"),
    TERMINAL("Terminal"),
    SIDE("Side chat"),
    LIVE("Live app"),
    BROWSER("Browser"),
}

data class RestoreDecision(
    val task: CodeSession,
    val checkpoint: String,
    val preview: CodeReview,
)

enum class StopState {
    REQUESTED,
    UNCERTAIN,
    STILL_RUNNING,
    CHANGED,
}

data class WorkbenchState(
    val linked: LinkedTasks? = null,
    val catalog: List<CodeRoutine>? = null,
    val workflow: WorkflowEditor? = null,
    val hosted: HostedCi? = null,
    val repositories: RepositoryBrowser? = null,
    val access: CodeCapabilities? = null,
    val server: String = "",
    val pairingEnds: Instant? = null,
    val trusted: Boolean = false,
    val restoring: Boolean = false,
    val autoRetry: Boolean = false,
    val approval: com.gaiaframework.code.DeviceApproval? = null,
    val temporaryAvailable: Boolean = false,
    val removalPending: Boolean = false,
    val sessions: List<CodeSession> = emptyList(),
    val projects: CodeProjects? = null,
    val selected: CodeSession? = null,
    val panel: Panel = Panel.TASK,
    val tabs: List<Panel> = listOf(Panel.CHANGES, Panel.FILES, Panel.TERMINAL),
    val busy: Boolean = false,
    val error: String? = null,
    val scope: ReviewScope = ReviewScope.BRANCH,
    val diff: CodeReview? = null,
    val range: RevisionRange? = null,
    val rebase: RebaseReview? = null,
    val merge: MergePreview? = null,
    val guest: GuestReport? = null,
    val missingLast: Boolean = false,
    val restore: RestoreDecision? = null,
    val fileBrowser: FileBrowser = FileBrowser(),
    val recovered: List<EditorDraft> = emptyList(),
    val reviewingDraft: Boolean = false,
    val draftStorage: DraftStorage = DraftStorage.TEMPORARY,
    val opened: Source? = null,
    val parked: Map<String, FileEdit> = emptyMap(),
    val recentFiles: List<String> = emptyList(),
    val previewModes: Map<String, Boolean> = emptyMap(),
    val readingPositions: Map<String, ReadingPosition> = emptyMap(),
    val buffer: String = "",
    val editedAt: Long? = null,
    val shell: Shell? = null,
    val unconfirmedBrowserLease: String? = null,
    val output: String = "",
    val messages: List<Exchange> = emptyList(),
    val taskDraft: String = "",
    val attachments: List<AttachmentDraft> = emptyList(),
    val upload: UploadProgress? = null,
    val approvedDebugVersion: Long? = null,
    val permissionDraft: SessionPermissions? = null,
    val attemptedTurn: CodeCommand.Turn? = null,
    val attemptedQueue: CodeCommand.Queue? = null,
    val attemptedSteer: CodeCommand.Steer? = null,
    val turnModel: String? = null,
    val reasoningChoice: ReasoningChoice? = null,
    val checkout: Checkout = Checkout.CURRENT,
    val browser: SessionBrowser = SessionBrowser(),
    val sessionFilter: SessionFilter = SessionFilter.ALL,
    val sidebarStale: Boolean = false,
    val newTask: NewTask? = null,
    val question: String = "",
    val agentReply: String = "",
    val questionDrafts: QuestionDrafts? = null,
    val answerPending: Boolean = false,
    val decisionPending: Boolean = false,
    val stopState: StopState? = null,
    val line: String = "",
    val reconnect: Boolean = false,
    val canRetryPairing: Boolean = false,
    val reconnecting: Boolean = false,
) {
    val composerModel get() = access?.turnModel(turnModel) ?: selected?.model
    val turnEffort get() = access?.reasoningFor(composerModel, reasoningChoice, selected)
    val pendingDraft get() = if (reviewingDraft) recovered.firstOrNull() else null
    val files get() = fileBrowser.files
    val verified get() = checkout == Checkout.CURRENT
    val activeDirty get() = opened != null && buffer != opened.content
    val dirty get() = activeDirty || parked.isNotEmpty()
    val reviewActionsEnabled get() = !busy && !dirty && pendingDraft == null && shell == null && error == null
    val proposal get() = selected?.approval?.takeIf { access?.toolApprovals == true && selected.state == "running" }
    private val canRespond get() = !busy && !decisionPending && !answerPending && !dirty && shell == null
    val canDecide get() = proposal != null && canRespond
    val canAnswer get() =
        access?.questions == true &&
            selected?.openQuestion != null &&
            (selected.question?.items == null || (access.groupedQuestions && questionDrafts?.groupId == selected.question?.id)) &&
            canRespond

    fun canRename(session: CodeSession) = access?.renameSessions == true && !busy && (selected?.id != session.id || !dirty && shell == null)

    fun modified(path: String) = path in parked || (opened?.path == path && activeDirty) || recovered.any { it.path == path }

    val managed get() = access?.let { selected?.managed(it) } == true
    val extensions get() = access?.let { selected?.extensions(it) }.orEmpty()
    val canPreviewMerge get() =
        managed && access?.mergePreview == true && shell == null && verified && opened != null && editedAt == selected?.version
    val canSaveFile get() =
        pendingDraft == null &&
            verified &&
            interactive &&
            !busy &&
            editedAt == selected?.version &&
            activeDirty &&
            shell == null &&
            (merge == null || canPreviewMerge && merge.resolved(buffer))
    private val target get() = access?.targets?.singleOrNull { it.id == selected?.targetId }
    val interactive get() =
        selected?.state == "review" && selected.accessMode != "read" && access?.interactive == true && target?.interactive == true
    val canBrowse get() = selected != null && access?.supportsBrowser(selected) == true
    val workspacePreviewBlocker: String?
        get() =
            when {
                selected?.active == true -> "Wait for this turn to finish before opening a workspace preview."
                selected?.workspacePreviewReady != true -> "Workspace preview needs a saved review for this task."
                dirty -> "Save or discard your edits in Files before opening a workspace preview."
                else -> null
            }

    private val blocked get() =
        selected?.state == "blocked" &&
            access?.canReview == true &&
            access.interactive &&
            target?.interactive == true &&
            !dirty &&
            shell == null
    val canSnapshot get() =
        blocked &&
            "snapshot" in access?.actions.orEmpty() &&
            selected?.review == null &&
            !selected?.interruptedBase.isNullOrBlank()
    val canRecover get() =
        blocked &&
            "recover" in access?.actions.orEmpty() &&
            scope == ReviewScope.BRANCH &&
            selected?.review?.let { !it.truncated && it.revision.isNotBlank() } == true
    val canStartRoutine get() = !busy && !dirty && shell == null && taskDraft.isBlank() && rebase == null
    val canOpenRelated get() =
        access?.canReview == true &&
            canStartRoutine &&
            newTask == null &&
            linked == null &&
            question.isBlank() &&
            line.isBlank() &&
            attachments.isEmpty() &&
            restore == null
    val supportsLinks get() = access?.let { it.supported && it.projects && it.canReview } == true
    val canLink get() =
        supportsLinks &&
            canStartRoutine &&
            question.isBlank() &&
            line.isBlank() &&
            newTask == null &&
            restore == null &&
            catalog == null &&
            hosted == null
    val canApproveDebug get() =
        selected?.accessMode != "read" &&
            target?.agentDebug == true &&
            target?.local == false &&
            selected?.resumable == true &&
            selected.queuedPrompt == null &&
            selected.routine == null
    val allowDebug get() = canApproveDebug && approvedDebugVersion == selected?.version
    val debugOnly get() = target?.local == true || shell?.debugOnly == true
    val canTerminal get() = interactive && (target?.local == false || target?.shell == true)
    val canDebug get() =
        canShell &&
            shell?.dap == true &&
            !shell.awaitingInspection &&
            (managed || shell.debugOnly) &&
            !dirty &&
            line.isEmpty()
    val canShell get() = canTerminal && target?.shell == true
    val visibleShell get() = shell.takeIf { canShell && (panel == Panel.TERMINAL || panel == Panel.LIVE) }
    val browserNeedsCapture get() =
        shell != null && shell.id == unconfirmedBrowserLease && shell.debug?.let { it.runtime == "browser" && it.active } == true
    val refreshableBrowser get() =
        visibleShell?.takeIf { lease ->
            panel == Panel.LIVE &&
                !browserNeedsCapture &&
                verified &&
                lease.revision == selected?.review?.revision &&
                canDebug &&
                !busy &&
                error == null &&
                lease.debug?.runtime == "browser" &&
                lease.debug?.state == "running" &&
                lease.debug?.screenshot != null
        }
    val canRestore get() =
        interactive && pendingDraft == null && target?.local == false && selected?.review != null && "restore" in access?.actions.orEmpty()
    val panels get() =
        buildList {
            add(Panel.TASK)
            if (access?.canReview == true && selected?.review != null) {
                add(Panel.CHANGES)
                if (selected.state == "review") add(Panel.CHECKS)
            }
            if (interactive || dirty) add(Panel.FILES)
            if (canTerminal) add(Panel.TERMINAL)
            if (access?.sideChat == true && selected?.state == "review" && !selected.chatOnly) add(Panel.SIDE)
            if (canShell) add(Panel.LIVE)
            if (canBrowse) add(Panel.BROWSER)
        }

    val openTabs get() = tabs.filter { it in panels }

    internal fun showRecentSessions() = copy(browser = SessionBrowser(), sessionFilter = SessionFilter.ALL)

    internal fun revealPanel() = if (panel == Panel.TASK || panel in tabs) this else copy(tabs = tabs + panel)

    internal fun closingPanel(): WorkbenchState {
        if (panel == Panel.TASK) return this
        return copy(tabs = tabs - panel, panel = Panel.TASK)
    }

    private fun NewTask.withAccess(
        next: CodeCapabilities,
        unchanged: Boolean,
    ) = copy(
        allowDebug = allowDebug && unchanged,
        permissions = if (unchanged) permissions else SessionPermissions.Off,
        reasoningEffort = reasoningEffort?.takeIf { it in next.effortsFor(resolvedModel(next)) },
    )

    fun withAccess(next: CodeCapabilities): WorkbenchState {
        val retainScope = next.canReview && next.reviewScopes
        val updated =
            copy(
                access = next,
                agentReply = if (next.questions) agentReply else "",
                questionDrafts = questionDrafts.takeIf { next.questions && next.groupedQuestions },
                answerPending = next.questions && answerPending,
                decisionPending = next.toolApprovals && decisionPending,
                approvedDebugVersion = approvedDebugVersion.takeIf { access == next },
                permissionDraft = permissionDraft.takeIf { access == next },
                newTask = newTask?.withAccess(next, access == next),
                rebase = rebase.takeIf { access == next },
                guest = guest.takeIf { access == next },
                range = range?.takeIf { selected != null && it.available(selected, next) && retainScope },
                hosted = hosted.takeIf { access == next },
                repositories = repositories.takeIf { next.managedRepositories },
                catalog = catalog.takeIf { access == next },
                workflow = workflow.takeIf { access == next && next.workflows },
                linked = linked.takeIf { next.canReview && next.projects && next.supported && next.targets == access?.targets },
                turnModel = next.turnModel(turnModel),
                reasoningChoice =
                    reasoningChoice?.takeIf {
                        it.model == (next.turnModel(turnModel) ?: selected?.model) &&
                            (it.effort == null || it.effort in next.effortsFor(it.model))
                    },
                diff = diff.takeIf { retainScope },
                scope = if (retainScope) scope else ReviewScope.BRANCH,
                missingLast = retainScope && missingLast,
            )
        return updated.retainWorkspace(next == access)
    }

    private fun retainWorkspace(unchanged: Boolean): WorkbenchState =
        copy(
            recentFiles = if (interactive && unchanged) recentFiles else recentFiles.filter(::modified),
            readingPositions = if (interactive && unchanged) readingPositions else emptyMap(),
            panel = if (panel in panels) panel else Panel.TASK,
            restore = restore.takeIf { canRestore },
            shell = shell.takeIf { canShell },
            line = if (canTerminal) line else "",
            output = if (canTerminal) output else "",
            reconnect = reconnect && canShell,
        )

    val currentReview get() = if (scope == ReviewScope.BRANCH && range == null) selected?.review else diff
}
