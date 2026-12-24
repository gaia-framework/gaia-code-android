package com.gaiaframework.code.android.feature.session

import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeCommand
import com.gaiaframework.code.CodeProjects
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeRoutine
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.HostedCi
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.SessionBrowser
import com.gaiaframework.code.android.core.model.Exchange
import com.gaiaframework.code.android.core.model.FileBrowser
import com.gaiaframework.code.android.core.model.Shell
import com.gaiaframework.code.android.core.model.Source

enum class Panel(
    val title: String,
) {
    TASK("Task"),
    CHANGES("Changes"),
    FILES("Files"),
    TERMINAL("Terminal"),
    SIDE("Side chat"),
}

data class RestoreDecision(
    val task: CodeSession,
    val checkpoint: String,
    val preview: CodeReview,
)

data class NewTask(
    val targetId: String,
    val model: String?,
    val prompt: String = "",
    val attempted: CodeCommand.Start? = null,
) {
    val retry get() = attempted?.takeIf { it.targetId == targetId && it.model == model && it.prompt == prompt.trim() }
}

data class WorkbenchState(
    val linked: LinkedTasks? = null,
    val catalog: List<CodeRoutine>? = null,
    val hosted: HostedCi? = null,
    val access: CodeCapabilities? = null,
    val server: String = "",
    val sessions: List<CodeSession> = emptyList(),
    val projects: CodeProjects? = null,
    val selected: CodeSession? = null,
    val panel: Panel = Panel.TASK,
    val busy: Boolean = false,
    val error: String? = null,
    val scope: ReviewScope = ReviewScope.BRANCH,
    val diff: CodeReview? = null,
    val missingLast: Boolean = false,
    val restore: RestoreDecision? = null,
    val fileBrowser: FileBrowser = FileBrowser(),
    val opened: Source? = null,
    val buffer: String = "",
    val editedAt: Long? = null,
    val shell: Shell? = null,
    val output: String = "",
    val messages: List<Exchange> = emptyList(),
    val taskDraft: String = "",
    val attemptedTurn: CodeCommand.Turn? = null,
    val turnModel: String? = null,
    val checkout: Checkout = Checkout.CURRENT,
    val browser: SessionBrowser = SessionBrowser(),
    val newTask: NewTask? = null,
    val question: String = "",
    val line: String = "",
    val reconnect: Boolean = false,
    val canRetryPairing: Boolean = false,
) {
    val files get() = fileBrowser.files
    val verified get() = checkout == Checkout.CURRENT
    val dirty get() = opened != null && buffer != opened.content
    private val target get() = access?.targets?.singleOrNull { it.id == selected?.targetId }
    val interactive get() = selected?.state == "review" && access?.interactive == true && target?.interactive == true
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
    val canStartRoutine get() = !busy && !dirty && shell == null && taskDraft.isBlank()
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
    val canTerminal get() = interactive && target?.local == false
    val canShell get() = canTerminal && target?.shell == true
    val canRestore get() =
        interactive && target?.local == false && selected?.review != null && "restore" in access?.actions.orEmpty()
    val panels get() =
        buildList {
            add(Panel.TASK)
            if (access?.canReview == true && selected?.review != null) add(Panel.CHANGES)
            if (interactive || dirty) add(Panel.FILES)
            if (canTerminal) add(Panel.TERMINAL)
            if (access?.sideChat == true && selected?.state == "review") add(Panel.SIDE)
        }

    fun withAccess(next: CodeCapabilities): WorkbenchState {
        val retainScope = next.canReview && next.reviewScopes
        val updated =
            copy(
                access = next,
                hosted = hosted.takeIf { access == next },
                catalog = catalog.takeIf { access == next },
                linked = linked.takeIf { next.canReview && next.projects && next.supported && next.targets == access?.targets },
                turnModel = next.turnModel(turnModel),
                diff = diff.takeIf { retainScope },
                scope = if (retainScope) scope else ReviewScope.BRANCH,
                missingLast = retainScope && missingLast,
            )
        return updated.copy(
            panel = if (panel in updated.panels) panel else Panel.TASK,
            restore = restore.takeIf { updated.canRestore },
            shell = shell.takeIf { updated.canShell },
            line = if (updated.canTerminal) line else "",
            output = if (updated.canTerminal) output else "",
            reconnect = reconnect && updated.canShell,
        )
    }

    val currentReview get() = if (scope == ReviewScope.BRANCH) selected?.review else diff
}
