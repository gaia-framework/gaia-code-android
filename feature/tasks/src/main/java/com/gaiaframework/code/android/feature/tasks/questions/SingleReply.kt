package com.gaiaframework.code.android.feature.tasks.questions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.AgentQuestion
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.TaskActions
import com.gaiaframework.code.validReply

@Composable
internal fun SingleReply(
    ui: WorkbenchState,
    model: TaskActions,
    question: AgentQuestion,
) {
    QuestionOptions(question.options, ui.agentReply, ui.canAnswer) { model.reply(question.id, it) }

    val tooLong = ui.agentReply.trim().length > 4000
    val note =
        when {
            tooLong -> "Use up to 4,000 characters."
            ui.proposal != null -> "Answering won’t approve the action."
            ui.selected?.state == "review" -> "A reply starts a follow-up."
            else -> "If the task finishes first, your reply starts a follow-up."
        }
    val reveal = remember { BringIntoViewRequester() }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
    var focused by remember { mutableStateOf(false) }

    LaunchedEffect(focused, keyboard, tooLong) {
        if (focused && keyboard > 0) {
            withFrameNanos { }
            reveal.bringIntoView()
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 280.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val actions: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ model.answer(question.id, skip = true) }, enabled = ui.canAnswer) { Text("Skip") }
                FilledIconButton({ model.answer(question.id) }, enabled = ui.canAnswer && validReply(ui.agentReply)) {
                    Icon(Icons.Outlined.ArrowUpward, "Send reply", Modifier.size(24.dp))
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().bringIntoViewRequester(reveal),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedTextField(
                value = ui.agentReply,
                onValueChange = { model.reply(question.id, it) },
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
                enabled = ui.canAnswer,
                label = { Text("Your reply") },
                trailingIcon = if (stacked) null else actions,
                isError = tooLong,
                maxLines = 3,
                shape = MaterialTheme.shapes.large,
            )
            if (stacked) Row(Modifier.align(Alignment.End)) { actions() }
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = if (tooLong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
