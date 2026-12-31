package com.gaiaframework.code.android.feature.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeReview
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.FilePatch
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.review.diff.DiffOptions
import com.gaiaframework.code.android.feature.review.diff.DiffSettings
import com.gaiaframework.code.android.feature.review.diff.PatchView
import com.gaiaframework.code.android.feature.review.diff.RangePicker
import com.gaiaframework.code.android.feature.review.diff.diffSaver
import com.gaiaframework.code.android.feature.review.recovery.RebaseDialog
import com.gaiaframework.code.android.feature.review.recovery.RecoveryDecision
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.review.ReviewActions
import com.gaiaframework.code.android.feature.session.review.canConfirm
import com.gaiaframework.code.android.feature.session.review.canRebase
import com.gaiaframework.code.android.feature.session.review.canStage
import com.gaiaframework.code.android.feature.session.review.hunks
import com.gaiaframework.code.android.feature.session.review.publishes
import com.gaiaframework.code.canInspectCi
import com.gaiaframework.code.patches

@Composable fun Changes(
    ui: WorkbenchState,
    model: ReviewActions,
    s: CodeSession,
    inspectCi: (() -> Unit)? = null,
) {
    val access = ui.access ?: return
    val review = ui.currentReview ?: return
    val patches = remember(review) { review.patches().map { it.copy(lines = it.displayLines()) } }
    var display by rememberSaveable(s.id, stateSaver = diffSaver) { mutableStateOf(DiffOptions(wrap = true)) }
    val expansion = remember(s.id, ui.scope, ui.range, patches) { List(patches.size) { mutableStateOf(true) } }
    var filter by remember(s.id, ui.scope, ui.range, review.revision) { mutableStateOf("") }
    val matches =
        remember(patches, filter) {
            val query = filter.trim()
            patches.indices.filter { index ->
                val patch = patches[index]
                patch.header.contains(query, ignoreCase = true) ||
                    patch.file?.previous?.contains(query, ignoreCase = true) == true
            }
        }
    val branch = ui.scope == ReviewScope.BRANCH && ui.range == null
    val enabled = ui.reviewActionsEnabled
    val wholeChange = enabled && !display.filtered && filter.isBlank()
    val actions =
        CodeAction.entries.filter {
            branch && it != CodeAction.RERUN && it.canConfirm(s, access) && ui.checkout.allows(it)
        }
    var decision by remember(s.id, access) { mutableStateOf<Pending?>(null) }
    ui.rebase?.let { RebaseDialog(ui, it, model.rebase) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        reviewHeader(ui, model, s, access, branch, enabled)
        item { ReviewSummary(ui, review, patches.isEmpty(), showRevision = !branch || s.state != "review" || !access.canReview) }
        if (patches.isNotEmpty()) item { DiffSettings(display) { display = it } }
        if (patches.size > 1) {
            item {
                ChangeFilter(matches, expansion, filter) { filter = it }
            }
        }
        items(matches, key = { "patch-$it" }) { index ->
            ReviewPatch(ui, model, s, patches[index], display, expansion[index], enabled, CodeAction.COMMENT in actions) {
                decision = it
            }
        }
        val (publish, local) = actions.partition { it.publishes }
        if (local.isNotEmpty()) {
            item { ReviewActionsRow(s, local, enabled, wholeChange) { decision = it } }
        }
        if (branch && access.canReview && (s.commitSha != null || s.pullRequest != null || s.canInspectCi(access))) {
            item {
                PublicationStatus(s, ui.busy, inspectCi?.takeIf { s.canInspectCi(access) }) {
                    if (publish.isNotEmpty()) ReviewActionsRow(s, publish, enabled, wholeChange) { decision = it }
                }
            }
        }
        reviewFooter(ui, model, s, branch)
    }
    decision?.let { d ->
        val current = d.session == s && enabled && d.action in actions && (d.action == CodeAction.COMMENT || wholeChange)
        ReviewDecision(d, current, patches, model, access) { decision = null }
    }
}

private data class Pending(
    val session: CodeSession,
    val action: CodeAction,
    val path: String? = null,
    val line: Int? = null,
)

private val CodeAction.title get() =
    when (this) {
        CodeAction.COMMIT -> "Commit changes"
        CodeAction.PUSH -> "Push commit"
        CodeAction.DRAFT -> "Open draft pull request"
        CodeAction.READY -> "Mark ready for review"
        CodeAction.MERGE -> "Merge pull request"
        CodeAction.COMMENT -> "Add note"
        CodeAction.RERUN -> "Rerun checks"
    }

private fun LazyListScope.reviewHeader(
    ui: WorkbenchState,
    model: ReviewActions,
    s: CodeSession,
    access: CodeCapabilities,
    branch: Boolean,
    enabled: Boolean,
) {
    if (access.reviewScopes && s.state == "review") {
        item { ReviewScopes(ui, model) }
        if (ui.managed && access.ranges) item { RangePicker(ui, model, s) }
    }
    if (branch && s.state == "review") item { CheckStatusCard(ui, s, model) }
    if (ui.canRebase) {
        item {
            OutlinedButton(model.rebase::inspect, enabled = enabled) { Text("Preview rebase") }
        }
    }
}

@Composable
private fun ReviewSummary(
    ui: WorkbenchState,
    review: CodeReview,
    empty: Boolean,
    showRevision: Boolean,
) {
    Text(
        if (review.files.size == 1) {
            "1 changed file"
        } else {
            "${review.files.size} changed files"
        },
        style = MaterialTheme.typography.titleMedium,
    )
    if (showRevision) Caption("Revision " + review.revision.take(12))
    if (ui.interactive && (ui.scope == ReviewScope.STAGED || ui.scope == ReviewScope.UNSTAGED)) {
        Caption("Staging organizes changes for review. To commit, stage all changes or leave everything unstaged.")
    }
    if (ui.missingLast) Caption("No last-turn snapshot was saved for this session.")
    if (review.truncated) Text("Some changes are omitted.", color = MaterialTheme.colorScheme.error)
    if (empty) Text("No changes in this scope.")
}

@Composable
private fun ChangeFilter(
    matches: List<Int>,
    expansion: List<MutableState<Boolean>>,
    filter: String,
    change: (String) -> Unit,
) {
    val anyOpen = matches.any { expansion[it].value }
    val focus = LocalFocusManager.current
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(
            onClick = {
                focus.clearFocus()
                matches.forEach { expansion[it].value = !anyOpen }
            },
            enabled = matches.isNotEmpty(),
        ) {
            Text(if (anyOpen) "Collapse all" else "Expand all")
        }
        if (filter.isNotEmpty()) {
            TextButton({
                focus.clearFocus()
                change("")
            }) { Text("Clear filter") }
        }
    }
    OutlinedTextField(
        value = filter,
        onValueChange = change,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Filter changed files") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        shape = MaterialTheme.shapes.medium,
        singleLine = true,
    )
    if (matches.isEmpty()) Caption("No files match your filter.")
    if (filter.isNotBlank()) Caption("Clear the file filter before approving the full change.")
}

@Composable
private fun ReviewPatch(
    ui: WorkbenchState,
    model: ReviewActions,
    s: CodeSession,
    patch: FilePatch,
    display: DiffOptions,
    expansion: MutableState<Boolean>,
    enabled: Boolean,
    canComment: Boolean,
    decide: (Pending) -> Unit,
) {
    val path = patch.file?.path
    PatchView(
        patch,
        if (enabled && canComment) {
            { p, n -> decide(Pending(s, CodeAction.COMMENT, p, n)) }
        } else {
            null
        },
        options = display,
        expansion = expansion,
        hunks = ui.hunks(patch),
        busy = !enabled || display.filtered,
        onHunk = { model.stageHunk(s, it) },
    ) {
        val stage = ui.scope == ReviewScope.UNSTAGED
        val action = if (stage) "stage" else "unstage"
        if (path != null && ui.access?.actions?.contains(action) == true && ui.canStage(stage, path)) {
            TextButton(
                { model.stage(s, path, stage) },
                enabled = enabled && !display.filtered,
            ) { Text(if (stage) "Stage file" else "Unstage file") }
        }
    }
}

private fun LazyListScope.reviewFooter(
    ui: WorkbenchState,
    model: ReviewActions,
    s: CodeSession,
    branch: Boolean,
) {
    if (s.state == "blocked") item { RecoveryDecision(ui, model, s) }
    if (!branch) item { Caption("Switch to Branch to review the complete patch and approve changes.") }
    if (s.comments.isNotEmpty()) {
        item { Text("Task notes", style = MaterialTheme.typography.titleSmall) }
    }
    items(s.comments) { comment ->
        Caption(
            (comment.path ?: "General") + (comment.line?.let { " · Line $it" } ?: "") +
                if (comment.revision == s.review?.revision) "" else " · Earlier revision",
        )
        Text(comment.body)
    }
}

@Composable
private fun ReviewDecision(
    d: Pending,
    current: Boolean,
    patches: List<FilePatch>,
    model: ReviewActions,
    access: CodeCapabilities,
    dismiss: () -> Unit,
) {
    var body by remember(d) { mutableStateOf("") }
    var line by remember(d) { mutableStateOf(d.line?.toString().orEmpty()) }
    val fieldLabel = d.action.fieldLabel
    AlertDialog(onDismissRequest = dismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, title = {
        Text(d.action.title)
    }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!current) {
                Text(
                    "This review changed. Review the new revision before continuing.",
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (!d.action.publishes) {
                Text(d.session.repository + " · " + d.session.branch)
                Caption(d.session.host)
                Caption("Revision " + d.session.review?.revision)
                d.session.review?.let { Caption(it.changeSummary) }
            }
            val base = d.session.baseBranch ?: access.targets.singleOrNull { it.id == d.session.targetId }?.branch
            PublicationPrompt(d.action, d.session, base)
            d.path?.let { path ->
                Text(path)
                OutlinedTextField(line, { line = it }, label = { Text("Line number") }, singleLine = true)
            }
            if (fieldLabel != null) {
                OutlinedTextField(
                    body,
                    { body = it },
                    label = { Text(fieldLabel) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = d.action == CodeAction.DRAFT || d.action == CodeAction.MERGE,
                    isError = body.isNotEmpty() && !d.action.accepts(body, d.session),
                )
            }
        }
    }, confirmButton = {
        val validLine =
            d.path == null ||
                patches.any { p ->
                    p.file?.path == d.path && p.lines.any { it.new != null && it.new == line.toIntOrNull() }
                }
        Button({
            model.decide(CodeDecision(d.session, d.action, access, body.trim().ifBlank { null }, d.path, line.toIntOrNull()))
            dismiss()
        }, enabled = current && d.action.accepts(body, d.session) && validLine) { Text(d.action.confirmationLabel) }
    }, dismissButton = { TextButton(dismiss) { Text("Cancel") } })
}

@Composable
private fun ReviewScopes(
    ui: WorkbenchState,
    model: ReviewActions,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ReviewScope.entries.forEach { scope ->
            FilterChip(
                ui.range == null && ui.scope == scope,
                { model.scope(scope) },
                label = { Text(scope.title) },
                enabled =
                    !ui.busy && !(ui.missingLast && scope == ReviewScope.LAST),
            )
        }
    }
}

@Composable
private fun ReviewActionsRow(
    s: CodeSession,
    actions: List<CodeAction>,
    enabled: Boolean,
    wholeChange: Boolean,
    decide: (Pending) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.forEach { a ->
            OutlinedButton(
                { decide(Pending(s, a)) },
                enabled = if (a == CodeAction.COMMENT) enabled else wholeChange,
            ) { Text(a.title) }
        }
    }
}
