package com.gaiaframework.code.android.feature.review

import com.gaiaframework.code.CodeSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PullRequestTest {
    private val task =
        CodeSession(
            "task",
            "Calendar",
            "Calendar",
            "topic",
            "Managed Docker",
            "model",
            "review",
            2,
            "now",
            destination = "github.com/Team/calendar / topic → main",
            github = true,
            commitSha = "local",
            pushed = "published",
            pullRequest = "https://github.com/team/calendar/pull/31",
        )

    @Test fun summaryIdentifiesThePublishedCommitEvenAfterLocalEdits() {
        val draft = requireNotNull(task.linkedPullRequest())
        assertEquals("Draft PR #31", draft.label)
        assertEquals("published", draft.sha)
        val ready = task.copy(pullRequestReady = true)
        assertEquals("PR #31 · Ready for review", ready.linkedPullRequest()?.label)
        val merged = requireNotNull(ready.copy(mergedSha = "merged").linkedPullRequest())
        assertEquals("PR #31 · Merged", merged.label)
        assertEquals("merged", merged.sha)
    }

    @Test fun otherSitesRepositoriesAndAmbiguousPathsNeverBecomeLinks() {
        assertNull(task.copy(github = false).linkedPullRequest())
        assertNull(task.copy(destination = "team/mail").linkedPullRequest())
        listOf(
            null,
            "https://github.com.evil.example/team/calendar/pull/31",
            "http://github.com/team/calendar/pull/31",
            "https://github.com/team/calendar/pull/31?redirect=other",
            "https://github.com/team/calendar/pull/0",
        ).forEach { assertNull(task.copy(pullRequest = it).linkedPullRequest()) }
    }
}
