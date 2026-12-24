package com.gaiaframework.code.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.FilePatch
import com.gaiaframework.code.ReviewScope
import com.gaiaframework.code.patches

@Composable internal fun PatchView(
    patch: FilePatch,
    comment: ((String, Int) -> Unit)? = null,
    hunks: List<ReviewHunk> = emptyList(),
    busy: Boolean = false,
    onHunk: (HunkSelection) -> Unit = {},
    action: @Composable () -> Unit = {},
) {
    var expanded by remember(patch.header) { mutableStateOf(true) }
    val colors = MaterialTheme.colorScheme
    val file = patch.file
    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (expanded)"Fold file" else "Expand file")
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                file?.previous?.let { Text("From $it", style = MaterialTheme.typography.bodySmall) }
                Text(
                    patch.header,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = if (expanded) 8 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            file?.let { Text(it.status, style = MaterialTheme.typography.labelMedium) }
            action()
        }
        if (expanded) {
            HorizontalDivider()
            if (patch.lines.isEmpty()) Text("No patch text available.", Modifier.padding(12.dp))
            if (hunks.isEmpty()) {
                PatchBody(patch)
            } else {
                hunks.forEachIndexed { index, hunk ->
                    val label = if (hunk.selection.stage) "Stage hunk" else "Unstage hunk"
                    val position = "${index + 1} of ${hunks.size}"
                    Row(
                        Modifier.fillMaxWidth().background(colors.surfaceContainer).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Hunk $position", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        TextButton(
                            onClick = { onHunk(hunk.selection) },
                            enabled = !busy,
                            modifier = Modifier.semantics { contentDescription = "$label $position in ${patch.header}" },
                        ) { Text(label) }
                    }
                    PatchBody(hunk.patch)
                }
            }
            if (comment != null && file != null && patch.lines.any { it.new != null }) {
                TextButton({ comment(file.path, patch.lines.first { it.new != null }.new!!) }) { Text("Comment on a line") }
            }
        }
    }
}

@Composable private fun PatchBody(patch: FilePatch) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val added = if (colors.surface.luminance() < 0.4f) Color(0xFF91E8B4) else Color(0xFF006835)
    val removed = colors.error
    val lines =
        remember(patch, colors, type) {
            androidx.compose.ui.text.buildAnnotatedString {
                patch.lines.forEachIndexed { index, row ->
                    if (index != 0)append('\n')
                    val color =
                        when {
                            row.new != null && row.old == null -> added
                            row.old != null && row.new == null -> removed
                            else -> colors.onSurface
                        }
                    pushStyle(
                        androidx.compose.ui.text
                            .SpanStyle(
                                color = color,
                                background = if (color == colors.onSurface) Color.Transparent else color.copy(alpha = 0.12f),
                            ),
                    )
                    append(row.text.replace("\t", "    "))
                    pop()
                }
            }
        }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        if (patch.lines.isNotEmpty()) {
            val gutters = remember(patch) { patch.gutters() }
            gutters.forEachIndexed { index, gutter ->
                val shade = if (index == 0) colors.surfaceContainerHigh else colors.surfaceContainer
                Text(
                    gutter,
                    Modifier.background(shade).padding(horizontal = 6.dp),
                    style = type,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    softWrap = false,
                )
            }
            SelectionContainer(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                Text(lines, Modifier.padding(horizontal = 6.dp), style = type, softWrap = false)
            }
        }
    }
}

@Composable internal fun Changes(
    ui: StudioState,
    model: Studio,
    s: CodeSession,
) {
    val access = ui.access ?: return
    val review = ui.currentReview ?: return
    val patches = remember(review) { review.patches().map { it.copy(lines = it.displayLines()) } }
    val branch = ui.scope == ReviewScope.BRANCH
    val enabled = !ui.busy && !ui.dirty && ui.shell == null && ui.error == null
    val actions = CodeAction.entries.filter { it.available(s, access) && branch && ui.checkout.allows(it) }
    var decision by remember(s.id) { mutableStateOf<Pending?>(null) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        if (access.reviewScopes && s.state == "review") {
            item {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReviewScope.entries.forEach { scope ->
                        FilterChip(
                            ui.scope == scope,
                            { model.scope(scope) },
                            label = { Text(scope.title) },
                            enabled =
                                !ui.busy && !(ui.missingLast && scope == ReviewScope.LAST),
                        )
                    }
                }
            }
        }
        item {
            Text(
                if (review.files.size ==
                    1
                ) {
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
            if (ui.missingLast)Caption("No last-turn snapshot was saved for this session.")
            if (review.truncated)Text("Some changes are omitted.", color = MaterialTheme.colorScheme.error)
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
        if (actions.isNotEmpty()) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    actions.forEach { a ->
                        OutlinedButton({
                            if (a == CodeAction.RERUN) model.decide(CodeDecision(s, a, access)) else decision = Pending(s, a)
                        }, enabled = enabled) { Text(a.title) }
                    }
                }
            }
        }
        if (s.state == "blocked") item { RecoveryDecision(ui, model, s) }
        if (!branch) item { Caption("Switch to Branch to review the complete patch and approve changes.") }
        items(s.comments) { comment ->
            Caption(
                (comment.path ?: "General") + (comment.line?.let { " · Line $it" } ?: "") +
                    if (comment.revision == s.review?.revision)"" else " · Earlier revision",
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
                if (push)Text("Push ${d.session.commitSha} to ${d.session.destination}?")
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

@Composable private fun RecoveryDecision(
    ui: StudioState,
    model: Studio,
    task: CodeSession,
) {
    val review = task.review ?: return
    var pending by remember(task.id) { mutableStateOf<CodeSession?>(null) }
    if (!ui.canRecover) {
        Caption(if (review.truncated) "This review is incomplete. Recovery is disabled." else "Recovery is unavailable for this checkout.")
        return
    }
    Caption("Recovery checks that the retained checkout matches this review. Run checks separately afterwards.")
    OutlinedButton({ pending = task }, enabled = !ui.busy && ui.error == null) { Text("Recover checkout") }
    pending?.let { saved ->
        val current = saved == task && !ui.busy && ui.error == null
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Recover this checkout?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${saved.repository} · ${saved.branch}")
                    Caption(saved.host)
                    Caption("Revision " + saved.review?.revision)
                    if (current) {
                        Text("Verify these files and return to review. No instructions or commands will be replayed.")
                    } else {
                        Text("The review changed. Check the latest changes before continuing.", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button({
                    pending = null
                    model.recover(saved)
                }, enabled = current) { Text("Recover") }
            },
            dismissButton = { TextButton({ pending = null }) { Text("Cancel") } },
        )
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
        CodeAction.COMMENT -> "Add comment"
        CodeAction.RERUN -> "Rerun checks"
    }
