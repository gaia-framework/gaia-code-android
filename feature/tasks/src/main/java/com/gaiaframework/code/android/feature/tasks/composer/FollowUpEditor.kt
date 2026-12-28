package com.gaiaframework.code.android.feature.tasks.composer

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.FOLLOW_UP_LIMIT
import com.gaiaframework.code.android.feature.session.conversation.canSteer

/** Only focus and IME state live here. The session store continues to own the draft. */
internal class FollowUpEditor(
    laterState: MutableState<Boolean>,
    private val questionId: String?,
) {
    var later by laterState
    val deferredQuestionId get() = questionId?.takeIf { later }
    var requestFocus by mutableStateOf(false)
}

@Composable
internal fun rememberFollowUpEditor(session: CodeSession): FollowUpEditor {
    val questionId = session.question?.id
    val later = rememberSaveable(session.id, session.targetId, session.host, questionId) { mutableStateOf(false) }
    return remember(later) { FollowUpEditor(later, questionId) }
}

@Composable
internal fun FollowUpField(
    editor: FollowUpEditor,
    session: CodeSession,
    ui: WorkbenchState,
    call: (@Composable () -> Unit)?,
    attach: (@Composable () -> Unit)?,
    update: (String) -> Unit,
) {
    var editing by remember(editor) { mutableStateOf(TextFieldValue()) }
    val focus = remember(editor) { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val text = ui.taskDraft
    // Preserve selection and IME composition for normal edits. External changes place the caret at the end.
    val value = if (editing.text == text) editing else TextFieldValue(text, TextRange(text.length))
    if (editing !== value) SideEffect { editing = value }
    val tooLong = text.trim().length > FOLLOW_UP_LIMIT
    val label =
        when {
            ui.canSteer && session.canQueue -> "Steer or queue"
            ui.canSteer -> "Guide this run"
            session.canQueue -> "Queue a follow-up"
            else -> "Follow-up instructions"
        }

    OutlinedTextField(
        value = value,
        onValueChange = {
            editing = it
            if (text != it.text) update(it.text)
        },
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        enabled = !ui.busy,
        label = { Text(label) },
        isError = tooLong,
        maxLines = 4,
        shape = MaterialTheme.shapes.large,
        leadingIcon = attach,
        trailingIcon = call,
    )
    if (tooLong) Text("Use up to 4,000 characters.", color = MaterialTheme.colorScheme.error)

    if (editor.requestFocus) {
        LaunchedEffect(editor) {
            editor.requestFocus = false
            if (!ui.busy && focus.requestFocus()) keyboard?.show()
        }
    }
}
