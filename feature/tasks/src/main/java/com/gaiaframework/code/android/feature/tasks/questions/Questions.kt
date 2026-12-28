package com.gaiaframework.code.android.feature.tasks.questions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.conversation.TaskActions

@Composable fun Questions(
    ui: WorkbenchState,
    model: TaskActions,
) {
    val focus = LocalFocusManager.current
    val messages = rememberLazyListState()
    LaunchedEffect(ui.messages.size) {
        if (ui.messages.isNotEmpty()) messages.scrollToItem(ui.messages.lastIndex)
    }
    Column(Modifier.fillMaxSize().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyColumn(Modifier.weight(1f), state = messages, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (ui.messages.isEmpty()) {
                item { Caption("Ask about this checkout without changing files.") }
            }
            items(ui.messages) { message ->
                Text(message.question, style = MaterialTheme.typography.titleMedium)
                SelectionContainer { Text(message.answer) }
            }
        }
        Caption("Model charges may apply.")
        OutlinedTextField(ui.question, model::ask, Modifier.fillMaxWidth(), enabled = !ui.busy, maxLines = 4, label = {
            Text("Ask a side question")
        }, trailingIcon = {
            Tool(Icons.Outlined.ArrowUpward, "Ask", ui.question.isNotBlank() && !ui.busy) {
                focus.clearFocus()
                model.discuss()
            }
        })
    }
}
