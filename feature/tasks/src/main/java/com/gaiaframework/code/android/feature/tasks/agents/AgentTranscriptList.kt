package com.gaiaframework.code.android.feature.tasks.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.RunAgent
import com.gaiaframework.code.agents.AgentMessage
import com.gaiaframework.code.agents.AgentRole
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.agents.AgentPanel
import com.gaiaframework.code.android.feature.session.agents.TranscriptRequest
import com.gaiaframework.code.android.feature.tasks.activity.AnswerText
import com.gaiaframework.code.android.feature.tasks.activity.dateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal fun LazyListScope.transcript(
    panel: AgentPanel,
    agent: RunAgent,
    load: (TranscriptRequest) -> Unit,
) {
    item("heading") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Transcript", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            when {
                panel.unavailable -> Caption("No further transcript is available for this assignment.")
                panel.failed != null -> Caption("Couldn’t load messages. Your place is saved.")
                !panel.loaded -> CircularProgressIndicator(Modifier.size(24.dp))
                panel.messages.isEmpty() -> Caption(if (agent.active) "Waiting for agent updates…" else "No messages were recorded.")
            }
            if (panel.hasEarlier || panel.failed == TranscriptRequest.LATEST) {
                PageButton(
                    panel,
                    if (panel.failed ==
                        TranscriptRequest.LATEST
                    ) {
                        TranscriptRequest.LATEST
                    } else {
                        TranscriptRequest.EARLIER
                    },
                    load,
                )
            }
        }
    }
    items(panel.messages, key = { "message:" + it.id }, contentType = { it.role }) { message ->
        Message(agent.name, message)
    }
    if (panel.hasNewer) {
        item("newer") { PageButton(panel, TranscriptRequest.NEWER, load) }
    }
}

@Composable
private fun PageButton(
    panel: AgentPanel,
    request: TranscriptRequest,
    load: (TranscriptRequest) -> Unit,
) {
    val label =
        when {
            panel.loading == request -> "Loading…"
            panel.failed == request -> "Retry"
            request == TranscriptRequest.EARLIER -> "Earlier messages"
            else -> "More recent messages"
        }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        OutlinedButton({ load(request) }, enabled = panel.loading == null) { Text(label) }
    }
}

@Composable
private fun Message(
    name: String,
    message: AgentMessage,
) {
    val stamp = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT) }
    val at = dateTime(message.at, stamp)
    val modifier = Modifier.fillMaxWidth().testTag("agent-message:${message.id}")
    when (message.role) {
        AgentRole.LEAD -> {
            Box(modifier.padding(start = 24.dp), contentAlignment = Alignment.TopEnd) {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column(
                        Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Caption("Lead · $at")
                        SelectionContainer { Text(message.text, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
        }
        AgentRole.ASSISTANT -> {
            Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Caption("$name · $at")
                SelectionContainer { AnswerText(message.text, MaterialTheme.typography.bodyMedium) }
            }
        }
        AgentRole.TOOL -> {
            Surface(modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Terminal, null, Modifier.size(16.dp))
                        Caption("Tool · $at")
                    }
                    SelectionContainer {
                        Text(message.text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
        AgentRole.STATUS -> {
            Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Caption("Status · $at")
                SelectionContainer { Text(message.text, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}
