package com.gaiaframework.code.android.feature.session.review

import com.gaiaframework.code.FilePatch
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.patches

data class HunkSelection(
    val path: String,
    val stage: Boolean,
    val selector: String,
)

data class ReviewHunk(
    val patch: FilePatch,
    val selection: HunkSelection,
)

private val hunkPattern = Regex("""^@@ -[0-9]+(?:,[0-9]+)? \+[0-9]+(?:,[0-9]+)? @@""")

fun WorkbenchState.canStage(
    stage: Boolean,
    path: String,
): Boolean {
    val caps = access ?: return false
    val required = if (stage) ReviewScope.UNSTAGED else ReviewScope.STAGED
    return caps.supported &&
        caps.canReview &&
        caps.reviewScopes &&
        panel == Panel.CHANGES &&
        verified &&
        interactive &&
        !dirty &&
        pendingDraft == null &&
        shell == null &&
        error == null &&
        scope == required &&
        selected?.review != null &&
        diff?.files?.singleOrNull { it.path == path } != null
}

// Only offer actions on complete, unambiguous modified-file patches. Keep the scope's two
// trees separate from the task's full review revision, which guards the outer command.
fun WorkbenchState.hunks(patch: FilePatch): List<ReviewHunk> {
    val file = patch.file ?: return emptyList()
    val stage = scope == ReviewScope.UNSTAGED
    val scoped = diff ?: return emptyList()
    val base = scoped.base ?: return emptyList()
    val actions = access?.actions.orEmpty()
    if (!canStage(stage, file.path) ||
        "stageHunk" !in actions ||
        "unstageHunk" !in actions ||
        file.status != "M" ||
        file.previous != null ||
        scoped.truncated ||
        base.isBlank() ||
        scoped.revision.isBlank() ||
        patch.lines.any { '\uFFFD' in it.text || it.text.startsWith("old mode ") || it.text.startsWith("new mode ") }
    ) {
        return emptyList()
    }
    val offsets = patch.lines.indices.filter { patch.lines[it].text.startsWith("@@") }
    if (offsets.firstOrNull() != 0) return emptyList()
    val seen = mutableSetOf<String>()
    return offsets.mapIndexed { index, start ->
        val header = hunkPattern.find(patch.lines[start].text)?.value ?: return emptyList()
        val selector = "$base:${scoped.revision}:$header"
        if (selector.length > 200 || !seen.add(header)) return emptyList()
        val end = offsets.getOrNull(index + 1) ?: patch.lines.size
        ReviewHunk(patch.copy(lines = patch.lines.subList(start, end)), HunkSelection(file.path, stage, selector))
    }
}

fun WorkbenchState.matches(selection: HunkSelection): Boolean {
    val patch = diff?.patches()?.singleOrNull { it.file?.path == selection.path } ?: return false
    return hunks(patch.copy(lines = patch.displayLines())).any { it.selection == selection }
}
