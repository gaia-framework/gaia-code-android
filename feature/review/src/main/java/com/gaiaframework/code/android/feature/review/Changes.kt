package com.gaiaframework.code.android.feature.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.ReviewActions
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.canRebase
import com.gaiaframework.code.android.feature.session.canStage
import com.gaiaframework.code.android.feature.session.hunks
import com.gaiaframework.code.patches

@Composable fun Changes(
    ui: WorkbenchState,
    model: ReviewActions,
    s: CodeSession,
) {
    val access = ui.access ?: return
    val review = ui.currentReview ?: return
    val patches = remember(review) { review.patches().map { it.copy(lines = it.displayLines()) } }
    val branch = ui.scope == ReviewScope.BRANCH && ui.range == null
    val enabled = !ui.busy && !ui.dirty && ui.shell == null && ui.error == null
    val actions =
        CodeAction.entries.filter {
            it != CodeAction.RERUN &&
                it != CodeAction.DRAFT &&
                !(it == CodeAction.PUSH && s.github) &&
                it.available(s, access) &&
                branch &&
                ui.checkout.allows(it)
        }
    var decision by remember(s.id) { mutableStateOf<Pending?>(null) }
    ui.rebase?.let { RebaseDialog(ui, it, model.rebase) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        if (access.reviewScopes && s.state == "review") {
            item {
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
            if (ui.managed && access.ranges) item { RangePicker(ui, model, s) }
        }
        if (branch && s.state == "review") item { CheckStatusCard(ui, s, model) }
        if (ui.canRebase) {
            item {
                OutlinedButton(model.rebase::inspect, enabled = enabled) { Text("Preview rebase") }
            }
        }
        item {
            Text(
                if (review.files.size == 1) {
                    "1 changed file"
                } else {
                    "${review.files.size} changed files"
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Caption("Revision " + review.revision.take(12))
            if (ui.interactive && (ui.scope == ReviewScope.STAGED || ui.scope == ReviewScope.UNSTAGED)) {
                Caption("Staging organizes changes for review. To commit, stage all changes or leave everything unstaged.")
            }
            if (ui.missingLast) Caption("No last-turn snapshot was saved for this session.")
            if (review.truncated) Text("Some changes are omitted.", color = MaterialTheme.colorScheme.error)
            if (patches.isEmpty()) Text("No changes in this scope.")
        }
        items(patches) { patch ->
            val path = patch.file?.path
            PatchView(
                patch,
                if (enabled && CodeAction.COMMENT in actions) {
                    {
                        p,
                        n,
                        ->
                        decision = Pending(s, CodeAction.COMMENT, p, n)
                    }
                } else {
                    null
                },
                hunks = ui.hunks(patch),
                busy = ui.busy,
                onHunk = { model.stageHunk(s, it) },
            ) {
                val stage = ui.scope == ReviewScope.UNSTAGED
                val action = if (stage) "stage" else "unstage"
                if (path != null && action in access.actions && ui.canStage(stage, path)) {
                    TextButton({ model.stage(s, path, stage) }, enabled = enabled) { Text(if (stage) "Stage file" else "Unstage file") }
                }
            }
        }
        if (branch && s.github && s.commitSha != null) {
            item { Caption(s.pullRequest ?: "Review the commit in GAIA Assistant to push or open a draft pull request.") }
        }
        if (actions.isNotEmpty()) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    actions.forEach { a ->
                        OutlinedButton({ decision = Pending(s, a) }, enabled = enabled) { Text(a.title) }
                    }
                }
            }
        }
        if (s.state == "blocked") item { RecoveryDecision(ui, model, s) }
        if (!branch) item { Caption("Switch to Branch to review the complete patch and approve changes.") }
        items(s.comments) { comment ->
            Caption(
                (comment.path ?: "General") + (comment.line?.let { " · Line $it" } ?: "") +
                    if (comment.revision == s.review?.revision) "" else " · Earlier revision",
            )
            Text(comment.body)
        }
    }
    decision?.let { d ->
        val current = d.session == s && enabled && d.action in actions
        var body by remember(d) { mutableStateOf("") }
        var line by remember(d) { mutableStateOf(d.line?.toString().orEmpty()) }
        val push = d.action == CodeAction.PUSH
        AlertDialog(onDismissRequest = { decision = null }, title = { Text(d.action.title) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!current) {
                    Text(
                        "This review changed. Review the new revision before continuing.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(d.session.repository + " · " + d.session.branch)
                Caption(d.session.host)
                Caption("Revision " + d.session.review?.revision)
                d.session.review?.let { Caption(it.changeSummary) }
                if (d.action == CodeAction.COMMIT) {
                    Text(
                        "Commit all reviewed changes locally. Partial staging blocks the commit. Pushing needs separate approval.",
                    )
                }
                if (push) Text("Push ${d.session.commitSha} to ${d.session.destination}?")
                d.path?.let { path ->
                    Text(path)
                    OutlinedTextField(line, { line = it }, label = { Text("Line number") }, singleLine = true)
                }
                if (!push) {
                    OutlinedTextField(
                        body,
                        { body = it },
                        label = { Text(if (d.action == CodeAction.COMMENT)"Comment" else "Commit message") },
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
                decision = null
            }, enabled = current && (push || body.isNotBlank()) && validLine) { Text("Confirm ${d.action.wireName}") }
        }, dismissButton = { TextButton({ decision = null }) { Text("Cancel") } })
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
        CodeAction.COMMENT -> "Add comment"
        CodeAction.RERUN -> "Rerun checks"
    }
