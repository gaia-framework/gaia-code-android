package com.gaiaframework.code.android.feature.tasks.projects

import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.RelatedTask

/** Child rows summarize the last snapshot. A tap resolves the authorized session again. */
internal class RepositoryItem(
    val name: String,
    val host: String,
    val branch: String,
    private val state: String,
    private val needsInput: Boolean,
    private val files: Int?,
    private val checks: List<String>,
    private val partial: Boolean,
    private val saved: Boolean = false,
    val child: RelatedTask? = null,
) {
    val failed = "failed" in checks
    val alert = needsInput || state == "failed" || state == "blocked" || failed
    val status =
        when {
            needsInput -> "Needs you"
            saved -> "Saved review · Refresh to verify"
            state == "review" && failed -> "Review"
            else -> taskStatusLabel(state)
        }
    val diff =
        when {
            partial -> "Partial diff"
            files == null -> null
            files == 1 -> "1 file"
            else -> "$files files"
        }
    val results =
        when {
            state != "review" || files == null && checks.isEmpty() && !partial -> null
            saved -> "Saved checks"
            failed -> "Checks failed"
            checks.isEmpty() -> "No checks"
            checks.any { it != "passed" } -> "Incomplete checks"
            checks.size == 1 -> "1 check passed"
            else -> "${checks.size} checks passed"
        }

    fun matches(query: String) = listOf(name, host, branch).any { it.contains(query, ignoreCase = true) }
}

internal fun CodeSession.repositoryRows(verified: Boolean): List<RepositoryItem> =
    buildList {
        val snapshot = review?.takeUnless { active }
        add(
            RepositoryItem(
                repository,
                host,
                branch,
                state,
                openQuestion != null || openApproval != null,
                snapshot?.files?.size,
                snapshot?.checks?.map { it.status }.orEmpty(),
                snapshot != null && (snapshot.truncated || snapshot.files.isEmpty() && snapshot.diff.isNotBlank()),
                saved = snapshot != null && !verified,
            ),
        )
        relatedTasks.forEach { task ->
            add(
                RepositoryItem(
                    task.repository,
                    task.host,
                    task.branch,
                    task.state,
                    task.needsInput && task.state in setOf("running", "review"),
                    task.changedFiles,
                    task.checks,
                    task.truncated,
                    child = task,
                ),
            )
        }
    }
