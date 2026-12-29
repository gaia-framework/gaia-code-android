package com.gaiaframework.code.android.feature.tasks.questions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.QuestionItem
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.AnswerDraft
import com.gaiaframework.code.android.feature.session.conversation.QuestionDrafts
import com.gaiaframework.code.android.feature.session.conversation.TaskActions
import com.gaiaframework.code.android.feature.tasks.activity.Hint
import com.gaiaframework.code.android.feature.tasks.speech.VOICE_CONFIRMATION_HINT

/** Share navigation between the compact card header and the full-screen reader. */
@Composable
internal fun QuestionPager(
    group: QuestionDrafts,
    model: TaskActions,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val index = group.index
    val count = group.items.size
    Row(modifier, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Tool(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous question", enabled && index > 0) {
            model.questionPage(group.groupId, index - 1)
        }
        Text(
            "${index + 1} of $count",
            Modifier.padding(horizontal = 3.dp).semantics {
                contentDescription = "Question ${index + 1} of $count"
                liveRegion = LiveRegionMode.Polite
            },
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Tool(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next question", enabled && index + 1 < count) {
            model.questionPage(group.groupId, index + 1)
        }
    }
}

@Composable
internal fun GroupQuestions(
    ui: WorkbenchState,
    model: TaskActions,
    group: QuestionDrafts,
    inCall: Boolean,
    fullScreen: Boolean,
) {
    val count = group.items.size
    val index = group.index
    val enabled = ui.canAnswer
    val page = { to: Int -> model.questionPage(group.groupId, to) }
    val item = group.current

    if (item == null) {
        if (fullScreen) Text("Review answers", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        ReviewAnswers(group, enabled, page)
        SubmitAnswers(ui, model, group, inCall)
        return
    }

    val draft = group.answer(item)
    val spoken = group.voice(item)
    val edit = { value: AnswerDraft? -> model.answerDraft(group.groupId, item.id, value) }
    val focus = LocalFocusManager.current
    val review = group.complete || index + 1 == count
    val advance = {
        focus.clearFocus()
        page(if (review) count else index + 1)
    }

    if (fullScreen) QuestionPager(group, model, enabled, Modifier.fillMaxWidth())
    key(item.id) {
        Text(item.text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        if (inCall) VoiceQuestionHelp()
        VoiceDraft(group, item, spoken, enabled, edit)
        if (!draft.skipped && item.options.isNotEmpty()) {
            AnswerOptions(item, draft, enabled, edit)
        }

        // Bring the actions into view with the field when the keyboard opens.
        val reveal = remember { BringIntoViewRequester() }
        var focused by remember { mutableStateOf(false) }
        val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)

        LaunchedEffect(focused, keyboard, spoken, review, group.differsFromVoice(item)) {
            if (focused && keyboard > 0) {
                // Wait for the text field’s own cursor reveal and the new window insets.
                withFrameNanos { }
                reveal.bringIntoView()
            }
        }

        Column(
            Modifier.fillMaxWidth().bringIntoViewRequester(reveal),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!draft.skipped) {
                val tooLong = draft.text.trim().length > 4000
                OutlinedTextField(
                    value = draft.text,
                    onValueChange = { edit(AnswerDraft(it)) },
                    modifier =
                        Modifier.fillMaxWidth().onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused) model.focusQuestion(group.groupId, item.id)
                        },
                    enabled = enabled,
                    label = { Text("Your reply") },
                    suffix =
                        if (focused && keyboard > 0 && !fullScreen) {
                            {
                                Text(
                                    "${index + 1} / $count",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.semantics { contentDescription = "Reply to question ${index + 1} of $count" },
                                )
                            }
                        } else {
                            null
                        },
                    keyboardOptions = KeyboardOptions(imeAction = if (review) ImeAction.Done else ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { advance() }, onDone = { advance() }),
                    isError = tooLong,
                    maxLines = 4,
                    shape = MaterialTheme.shapes.medium,
                )
                if (tooLong) Text("Use up to 4,000 characters.", color = MaterialTheme.colorScheme.error)
            } else if (group.edited(item)) {
                Hint("Skipped")
            }
            AnswerActions(draft, enabled, review, edit, advance)
        }
    }
}

@Composable
private fun VoiceQuestionHelp() {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = !open }) {
        Icon(Icons.Outlined.Mic, null, Modifier.padding(end = 6.dp))
        Text(if (open) "Hide voice commands" else "Voice commands")
    }
    if (open) {
        Hint(
            "Say “Code answer” and your reply or “Code skip question”. " +
                "Move with “Code previous question”, “Code next question” or “Code question two”. " +
                "Say “Code review answers” before “Code submit answers”. Submit here to include typed edits.",
        )
        Hint(VOICE_CONFIRMATION_HINT)
    }
}

@Composable
private fun ReviewAnswers(
    group: QuestionDrafts,
    enabled: Boolean,
    page: (Int) -> Unit,
) {
    if (!group.complete) Hint("Answer or skip each question before submitting.")
    group.items.forEachIndexed { index, item ->
        val draft = group.answer(item)
        HorizontalDivider()
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(enabled, role = Role.Button, onClickLabel = "Edit answer ${index + 1}") { page(index) }
                .heightIn(min = 48.dp)
                .padding(vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${index + 1}. ${item.text}", style = MaterialTheme.typography.bodyMedium)
                val answer =
                    when {
                        draft.skipped -> "Skipped"
                        !draft.resolved -> if (draft.text.isBlank()) "Needs an answer" else "Answer too long"
                        else -> draft.text.trim()
                    }
                Text(
                    answer,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (draft.resolved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            Icon(Icons.Outlined.Edit, "Edit answer ${index + 1}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SubmitAnswers(
    ui: WorkbenchState,
    model: TaskActions,
    group: QuestionDrafts,
    inCall: Boolean,
) {
    val followUp = ui.selected?.state == "review" && ui.proposal == null
    val localEdits = group.items.any(group::differsFromVoice)
    val canSpeak = inCall && group.complete && !localEdits

    if (inCall && localEdits) {
        Hint("Submit here to include edits on this device. “Code submit answers” sends only the voice drafts.")
    } else if (canSpeak) {
        Hint(
            if (followUp) "Say “Code submit answers” or tap below to start a follow-up." else "You can also say “Code submit answers”.",
        )
    }
    if (ui.proposal != null) {
        Hint("Submitting answers won’t approve the action.")
    } else if (followUp && !canSpeak) {
        Hint("Submitting answers starts a follow-up.")
    }

    Button(
        { model.answer(group.groupId) },
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = ui.canAnswer && group.complete,
    ) {
        Text("Submit all")
    }
}

@Composable
private fun VoiceDraft(
    group: QuestionDrafts,
    item: QuestionItem,
    spoken: AnswerDraft,
    enabled: Boolean,
    edit: (AnswerDraft?) -> Unit,
) {
    if (spoken.resolved && !group.edited(item)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Mic, null, Modifier.padding(end = 6.dp))
            Hint(if (spoken.skipped) "Skipped by voice" else "Draft from voice call")
        }
    } else if (spoken.resolved && group.differsFromVoice(item)) {
        if (!spoken.skipped) Hint("Voice draft · ${spoken.text}")
        TextButton({ edit(null) }, enabled = enabled) {
            Text(if (spoken.skipped) "Use skip from voice call" else "Use voice draft")
        }
    }
}

@Composable
private fun AnswerOptions(
    item: QuestionItem,
    draft: AnswerDraft,
    enabled: Boolean,
    edit: (AnswerDraft) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item.options.forEach { option ->
            FilterChip(
                selected = draft.text == option,
                onClick = { edit(AnswerDraft(option)) },
                modifier = Modifier.heightIn(min = 48.dp),
                enabled = enabled,
                label = { Text(option, Modifier.padding(vertical = 6.dp)) },
            )
        }
    }
}

@Composable
private fun AnswerActions(
    draft: AnswerDraft,
    enabled: Boolean,
    review: Boolean,
    edit: (AnswerDraft) -> Unit,
    advance: () -> Unit,
) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            { edit(draft.copy(skipped = !draft.skipped)) },
            enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(if (draft.skipped) "Undo skip" else "Skip")
        }
        Button(
            advance,
            enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(if (review) "Review answers" else "Next")
        }
    }
}
