package com.gaiaframework.code.android.feature.review

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.RelatedTask

private val pullRequestUrl = Regex("""https://github\.com/([a-zA-Z0-9-]+/[a-zA-Z0-9_.-]+)/pull/([1-9]\d*)""")

internal class LinkedPullRequest(
    val link: String,
    val label: String,
    val sha: String?,
)

/** Only a link for this task’s configured GitHub repository may open outside the app. */
internal fun CodeSession.linkedPullRequest(): LinkedPullRequest? {
    val repo = destination?.substringBefore(" / ")?.removePrefix("github.com/") ?: return null
    if (!github) return null
    return githubLink(pullRequest, pullRequestReady, mergedSha, pushed, repo)
}

/** Never turn arbitrary model-provided URLs into repository actions. */
fun CodeSession.reviewedPullRequests(): Set<String> =
    buildSet {
        linkedPullRequest()?.let { add(it.link) }
        for (child in relatedTasks) {
            githubLink(child.pullRequest, child.pullRequestReady, child.mergedSha)?.let { add(it.link) }
        }
    }

private fun githubLink(
    url: String?,
    ready: Boolean,
    mergedSha: String?,
    pushed: String? = null,
    repository: String? = null,
): LinkedPullRequest? {
    val link = url ?: return null
    val (target, number) = pullRequestUrl.matchEntire(link)?.destructured ?: return null
    if (target.substringAfter('/') in setOf(".", "..")) return null
    if (repository != null && !target.equals(repository, ignoreCase = true)) return null
    val label =
        when {
            mergedSha != null -> "PR #$number · Merged"
            ready -> "PR #$number · Ready for review"
            else -> "Draft PR #$number"
        }
    return LinkedPullRequest(link, label, mergedSha ?: pushed)
}

/** A child summary has no destination or authority to change the PR. Only an exact GitHub pull URL is navigable. */
@Composable
fun RelatedPullRequest(task: RelatedTask) {
    val request = githubLink(task.pullRequest, task.pullRequestReady, task.mergedSha)
    if (request != null) {
        OpenPullRequest(request, request.label)
    } else if (task.pullRequest != null) {
        Text("PR link unavailable", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
fun PrimaryPullRequest(task: CodeSession) {
    val request = task.linkedPullRequest()
    if (request != null) {
        OpenPullRequest(request, request.label)
    } else if (task.pullRequest != null) {
        Text("PR link unavailable", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
internal fun PullRequestHeader(
    request: LinkedPullRequest,
    expanded: Boolean,
    toggle: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth / LocalDensity.current.fontScale
        val showSha = !expanded && width >= 408.dp
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .clickable(role = Role.Button, onClickLabel = if (expanded) "Hide pull request" else "Show pull request", onClick = toggle)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.AccountTree, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(request.label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (showSha && !request.sha.isNullOrBlank()) {
                Text(
                    request.sha.take(8),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                )
            }
            if (width >= 238.dp) {
                Text("Details", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            Icon(
                if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
    if (expanded) HorizontalDivider()
}

@Composable
internal fun OpenPullRequest(
    request: LinkedPullRequest,
    label: String = "Open on GitHub",
) {
    val handler = LocalUriHandler.current
    var noBrowser by remember(request.link) { mutableStateOf(false) }
    TextButton(onClick = {
        try {
            handler.openUri(request.link)
        } catch (_: IllegalArgumentException) {
            noBrowser = true
        }
    }) {
        Text(label)
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.padding(start = 6.dp).size(16.dp))
    }
    if (noBrowser) {
        SelectionContainer { Text("Couldn’t open a browser. Copy this link instead.\n${request.link}") }
    }
}
