package com.gaiaframework.code.android.feature.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.core.designsystem.Caption

private fun CodeSession.publicationState(): String =
    when {
        !mergedSha.isNullOrBlank() -> "Merge commit · ${mergedSha.orEmpty().take(12)}"
        commitSha.isNullOrBlank() && pushed.isNullOrBlank() -> "No push recorded"
        commitSha.isNullOrBlank() -> "Last push · ${pushed.orEmpty().take(12)}"
        pushed == commitSha -> "Pushed · ${pushed.orEmpty().take(12)}"
        else -> "Committed locally · ${commitSha.orEmpty().take(12)}"
    }

@Composable
fun PublicationStatus(
    task: CodeSession,
    busy: Boolean,
    inspectCi: (() -> Unit)?,
    actions: @Composable () -> Unit = {},
) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        val request = task.linkedPullRequest()
        if (task.pullRequest != null && request == null) {
            Text(
                "Couldn’t verify the pull request for this repository. Refresh the task.",
                Modifier.padding(12.dp),
                color = MaterialTheme.colorScheme.error,
            )
            return@OutlinedCard
        }
        var expanded by remember(task.id, task.pullRequest, task.pushed) { mutableStateOf(false) }
        if (request != null) {
            PullRequestHeader(request, expanded) { expanded = !expanded }
            if (!expanded) return@OutlinedCard
        }
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (request == null) Text(if (task.github) "GitHub" else "Git", style = MaterialTheme.typography.titleSmall)
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    task.destination?.let { Caption(it) }
                    Caption(task.publicationState())
                    if (task.pushed != null && task.commitSha != null && task.pushed != task.commitSha && task.mergedSha == null) {
                        Caption("Last push · ${task.pushed.orEmpty().take(12)}")
                    }
                }
            }
            if (task.github && task.githubActions == null && task.pullRequest == null) {
                Caption("Review this commit in GAIA Assistant to publish it on GitHub.")
            }
            if (request != null || inspectCi != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    request?.let { OpenPullRequest(it) }
                    if (inspectCi != null) TextButton(inspectCi, enabled = !busy) { Text("GitHub checks") }
                }
            }
            actions()
        }
    }
}

@Composable
internal fun PublicationPrompt(
    action: CodeAction,
    task: CodeSession,
    base: String?,
) {
    when (action) {
        CodeAction.RERUN -> return
        CodeAction.COMMENT -> {
            Text("Saved with this task in GAIA. This won’t post a comment on GitHub.")
            return
        }
        CodeAction.COMMIT -> {
            Text("Commit the full reviewed change on this task branch. Partial staging blocks the commit.")
            return
        }
        else -> Unit
    }
    val destination = requireNotNull(task.destination)
    Text(destination.replaceFirst(" / ", "\n"), style = MaterialTheme.typography.titleSmall)
    if (destination.substringAfter(" / ", "").substringBefore(" → ") != task.branch) Caption("Task branch · ${task.branch}")
    task.linkedPullRequest()?.let { Text(it.label, style = MaterialTheme.typography.bodyMedium) }
    CommitIdentity(task.host, requireNotNull(task.commitSha))
    when (action) {
        CodeAction.PUSH -> Text("Push this commit to the task branch? This may start remote checks.")
        CodeAction.DRAFT -> Text("Open a draft pull request into $base for this pushed commit?")
        CodeAction.READY -> Text("This pull request targets $base. Marking it ready can notify reviewers and start checks.")
        CodeAction.MERGE -> Text("This will update $base. Type ${task.branch} to confirm.", color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun CommitIdentity(
    host: String,
    sha: String,
) {
    var expanded by remember(sha) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(host)
            Caption("Commit ${sha.take(12)}")
        }
        if (sha.length > 12) {
            IconButton({ expanded = !expanded }) {
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    if (expanded) "Hide full commit ID" else "Show full commit ID",
                )
            }
        }
    }
    if (expanded) {
        SelectionContainer { Text(sha, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
    }
}

internal val CodeAction.fieldLabel
    get() =
        when (this) {
            CodeAction.COMMENT -> "Note"
            CodeAction.COMMIT -> "Commit message"
            CodeAction.DRAFT -> "Pull request title (up to 200 characters)"
            CodeAction.MERGE -> "Task branch"
            else -> null
        }

internal fun CodeAction.accepts(
    input: String,
    session: CodeSession,
) = when (this) {
    CodeAction.DRAFT -> CodeDecision.draftTitleValid(input)
    CodeAction.COMMIT -> input.isNotBlank() && input.trim().length <= 500
    CodeAction.COMMENT -> input.isNotBlank()
    CodeAction.MERGE -> input == session.branch
    else -> input.isEmpty()
}

internal val CodeAction.confirmationLabel
    get() =
        when (this) {
            CodeAction.COMMENT -> "Save note"
            CodeAction.DRAFT -> "Open draft"
            CodeAction.READY -> "Mark ready"
            CodeAction.MERGE -> "Confirm merge"
            else -> "Confirm $wireName"
        }
