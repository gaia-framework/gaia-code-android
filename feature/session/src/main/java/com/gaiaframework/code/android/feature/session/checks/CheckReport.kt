package com.gaiaframework.code.android.feature.session.checks

import com.gaiaframework.code.CodeCheck
import com.gaiaframework.code.CodeReview

enum class CheckOutcome(
    val title: String,
) {
    PASSED("Checks passed"),
    FAILED("Checks failed"),
    INCOMPLETE("Checks incomplete"),
    MISSING("No check results for this revision"),
}

val CodeCheck.resultLabel get() =
    when (status) {
        "passed" -> "Passed"
        "failed" -> "Failed"
        else -> "Incomplete"
    }

class CheckReport(
    review: CodeReview,
) {
    val revision = review.revision
    private val checks = review.checks
    private val failed = checks.count { it.status == "failed" }
    private val passed = checks.count { it.status == "passed" }
    private val incomplete = checks.size - passed - failed

    val outcome =
        when {
            checks.isEmpty() -> CheckOutcome.MISSING
            failed > 0 -> CheckOutcome.FAILED
            incomplete > 0 -> CheckOutcome.INCOMPLETE
            else -> CheckOutcome.PASSED
        }

    val counts =
        listOfNotNull(
            "$passed passed".takeIf { passed > 0 },
            "$failed failed".takeIf { failed > 0 },
            "$incomplete incomplete".takeIf { incomplete > 0 },
        ).joinToString(" · ")

    val runLabel = if (checks.isEmpty()) "Run checks" else "Rerun checks"

    val guidance =
        when (outcome) {
            CheckOutcome.PASSED ->
                if (review.files.isEmpty() && review.diff.isBlank() && !review.truncated) {
                    "No files changed in this revision."
                } else {
                    "Review the changes before committing."
                }
            CheckOutcome.FAILED -> "Inspect the failed checks, fix the problem and rerun."
            CheckOutcome.INCOMPLETE -> "Some checks have no final result. Refresh or rerun them."
            CheckOutcome.MISSING -> "Run checks to verify this revision."
        }
}
