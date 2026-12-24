package com.gaiaframework.code.android.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.TaskActions
import com.gaiaframework.code.android.feature.session.WorkbenchState

@Composable fun Questions(
    ui: WorkbenchState,
    model: TaskActions,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Caption("Ask about this checkout without changing files. Each question can incur a model charge.")
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(ui.messages) { message ->
                Text(message.question, style = MaterialTheme.typography.titleMedium)
                Text(message.answer)
            }
        }
        OutlinedTextField(ui.question, model::ask, Modifier.fillMaxWidth(), enabled = !ui.busy, maxLines = 4, label = {
            Text("Ask a side question")
        }, trailingIcon = {
            Tool(Icons.AutoMirrored.Outlined.Send, "Ask", ui.question.isNotBlank() && !ui.busy) { model.discuss() }
        })
    }
}
