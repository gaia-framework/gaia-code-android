package com.gaiaframework.code.android.feature.tasks.speech

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.CopyText
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.feature.session.speech.CallStatus
import com.gaiaframework.code.android.feature.session.speech.SpeechActions
import com.gaiaframework.code.android.feature.session.speech.SpeechState
import com.gaiaframework.code.android.feature.tasks.activity.AnswerText
import com.gaiaframework.code.android.feature.tasks.activity.ReplyAudioButton
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

const val VOICE_CONFIRMATION_HINT = "When GAIA asks, check what it heard. Say “confirm instruction” or “cancel instruction”."

@Composable
fun CallBar(
    state: SpeechState,
    actions: SpeechActions,
) {
    val label =
        when (state.status) {
            CallStatus.IDLE -> return
            CallStatus.CONNECTING -> "Connecting…"
            CallStatus.LIVE -> if (state.muted) "Microphone muted" else "In call"
            CallStatus.ENDING -> "Ending call…"
        }

    val choice = state.callingChoice
    val model = choice?.let { state.catalog?.calls?.find(it::matches) }
    val voice = model?.voices?.find { it.id == choice.voice }

    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(label, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall)
                if (voice != null || state.loudspeaker) {
                    val detail = if (state.loudspeaker) "Speaker" else voice?.label.orEmpty()
                    Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconToggleButton(
                checked = state.loudspeaker,
                onCheckedChange = actions::useLoudspeaker,
                enabled = state.status == CallStatus.LIVE,
            ) {
                Icon(Icons.AutoMirrored.Outlined.VolumeUp, if (state.loudspeaker) "Use system audio" else "Use speaker")
            }
            Tool(
                if (state.muted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                if (state.muted) "Unmute" else "Mute",
                state.status == CallStatus.LIVE,
                actions::mute,
            )
            FilledIconButton(
                onClick = actions::hangUp,
                enabled = state.status != CallStatus.ENDING,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error),
            ) {
                Icon(Icons.Outlined.CallEnd, "End call")
            }
        }
    }
}

@Composable
fun NewTaskConversation(
    repository: String,
    state: SpeechState,
    actions: SpeechActions,
) {
    val list = rememberLazyListState()
    val rows = remember(state.messages) { state.messages.callLines() }
    LaunchedEffect(rows.lastOrNull()?.key) {
        if (rows.isNotEmpty()) list.scrollToItem(rows.size)
    }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CallBar(state, actions)
        LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(repository, style = MaterialTheme.typography.titleMedium)
                Caption(if (state.created == null) "Say “Code task, …” to start coding." else "Opening the new task…")
            }
            callRows(rows, state, actions, null)
        }
    }
}

internal fun LazyListScope.callRows(
    rows: List<CallLine>,
    state: SpeechState,
    actions: SpeechActions,
    draft: ((CallLine) -> Unit)?,
) {
    items(rows, key = { "voice-" + it.key }) { line ->
        CallMessage(line, state, actions, draft)
    }
}

@Composable
private fun spokenAt(
    at: String,
    withDate: Boolean = true,
): String? =
    remember(at, withDate) {
        runCatching {
            val format =
                if (withDate) {
                    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
                } else {
                    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
                }
            format.withZone(ZoneId.systemDefault()).format(Instant.parse(at))
        }.getOrNull()
    }

@Composable
internal fun CallDisclosure(
    expanded: Boolean,
    call: CallGroup? = null,
    toggle: () -> Unit,
) {
    val nested = call != null
    val title =
        when {
            call == null -> "Call history"
            call.callId == null -> "Earlier transcripts"
            else -> "Voice call"
        }
    val time = call?.startedAt?.let { spokenAt(it) }
    val timedCall = call?.callId != null && time != null
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = if (nested) 32.dp else 0.dp)
            .heightIn(min = 48.dp)
            .clickable(
                role = Role.Button,
                onClickLabel = if (expanded) "Collapse $title" else "Expand $title",
                onClick = toggle,
            ).semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!nested) {
            Icon(Icons.Outlined.Headphones, null)
        } else if (timedCall) {
            Icon(Icons.Outlined.Call, title, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(
                if (timedCall) time.orEmpty() else title,
                style = if (nested) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
            )
            if (!expanded && call?.preview != null) {
                Text(
                    call.preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(if (expanded) Icons.Outlined.KeyboardArrowDown else Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
}

@Composable
private fun CallMessage(
    line: CallLine,
    state: SpeechState,
    actions: SpeechActions,
    draft: ((CallLine) -> Unit)?,
) {
    val message = line.source
    val self = message.speaker == "user"
    val whenSpoken = message.at?.let { spokenAt(it, withDate = false) }
    Box(Modifier.fillMaxWidth(), contentAlignment = if (self) Alignment.TopEnd else Alignment.TopStart) {
        Surface(
            modifier = if (self) Modifier.padding(start = 32.dp) else Modifier,
            shape = if (self) MaterialTheme.shapes.large else RectangleShape,
            color = if (self) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = if (self) Modifier.padding(horizontal = 14.dp, vertical = 10.dp) else Modifier,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val speaker =
                    if (self) {
                        "You"
                    } else if (line.receipt) {
                        "Task status"
                    } else {
                        "Voice assistant"
                    }
                Caption(speaker + (whenSpoken?.let { " · $it" } ?: ""))
                SelectionContainer {
                    val style = MaterialTheme.typography.bodyMedium
                    if (self) Text(line.text, style = style) else AnswerText(line.text, style)
                }
                if (!self || (!state.active && draft != null)) {
                    CallMessageActions(line, self, state, actions, draft)
                }
            }
        }
    }
}

@Composable
private fun CallMessageActions(
    line: CallLine,
    self: Boolean,
    state: SpeechState,
    actions: SpeechActions,
    draft: ((CallLine) -> Unit)?,
) {
    val message = line.source
    FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
        if (!self && line.text.isNotBlank()) {
            CopyText(if (line.receipt) "Copy task status" else "Copy voice reply", line.text)
        }
        if (!self && message.clip) {
            ReplyAudioButton(
                playing = state.replaying == message.id,
                enabled = !state.active,
                playLabel = "Play original voice reply",
                stopLabel = "Stop original voice reply",
                stop = actions::stopPlayback,
            ) { actions.replay(message) }
        }
        if (!state.active && draft != null && line.text.isNotBlank()) {
            Tool(Icons.Outlined.Edit, "Add to draft") { draft(line) }
        }
    }
}
