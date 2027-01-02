package com.gaiaframework.code.android.feature.workbench.speech

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.code.SpeechChoice
import com.gaiaframework.code.SpeechModel
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.android.core.domain.Appearance
import com.gaiaframework.code.android.feature.session.speech.SpeechActions
import com.gaiaframework.code.android.feature.session.speech.SpeechState
import com.gaiaframework.code.android.feature.tasks.composer.GitHubSettings
import com.gaiaframework.code.android.feature.tasks.speech.CallBar
import com.gaiaframework.code.android.feature.tasks.speech.VOICE_CONFIRMATION_HINT
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun SpeechPanel(
    title: String,
    close: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier =
                Modifier
                    .padding(12.dp)
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .heightIn(max = 780.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    Tool(Icons.Outlined.Close, "Close", click = close)
                }
                content()
            }
        }
    }
}

@Composable
internal fun SpeechSettings(
    server: String,
    state: SpeechState,
    actions: SpeechActions,
    repositories: (() -> Unit)?,
    trusted: Boolean,
    expiresAt: Instant?,
    close: () -> Unit,
    disconnect: () -> Unit,
) {
    val settings = state.preferences
    val catalog = state.catalog
    SpeechPanel("Settings", close) {
        if (state.active) CallBar(state, actions)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AccountSettings(server, catalog?.account, trusted, expiresAt, repositories)
            Section("Appearance") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (mode in Appearance.entries) {
                        FilterChip(
                            settings.appearance == mode,
                            onClick = { actions.update(settings.copy(appearance = mode)) },
                            enabled = !state.loading,
                            label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                        )
                    }
                }
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (catalog != null && !state.loading) {
                Section("Read aloud") {
                    SpeechSelector("Reading", catalog.tts, settings.reading) { actions.update(settings.copy(reading = it)) }
                    if (state.readingChoice != null) Caption("Read aloud sends this answer to the selected provider.")
                }
                Section("Voice calls") {
                    if (state.active) {
                        val choice = state.callingChoice
                        val model = choice?.let { catalog.calls.find(it::matches) }
                        if (model != null) {
                            Text("${providerName(model.provider)} · ${model.displayName()}", style = MaterialTheme.typography.titleSmall)
                        }
                        Caption("End this call to switch the calling model or voice.")
                    } else {
                        SpeechSelector("Call", catalog.calls, settings.calling) { actions.update(settings.copy(calling = it)) }
                    }
                    if (state.callingChoice != null) {
                        Caption(
                            "Say “Code task, …” to start work with this task’s permissions or “Code steer, …” to guide work in progress.",
                        )
                        Caption(VOICE_CONFIRMATION_HINT)
                        Caption("GAIA saves transcripts and assistant audio. Review publishing on screen.")
                    }
                }
            }
            Caption(
                if (catalog?.account.isNullOrBlank()) {
                    "No account name is available. Changes apply to this connection only."
                } else {
                    "These preferences apply to this account on this device."
                },
            )
            TextButton(actions::refresh, enabled = !state.loading && !state.active) { Text("Refresh speech options") }
            TextButton(disconnect) {
                Icon(Icons.AutoMirrored.Outlined.Logout, null)
                Text(if (trusted) "Sign out and forget this device" else "Disconnect", Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun Section(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                title,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}

@Composable
private fun SpeechSelector(
    label: String,
    options: List<SpeechModel>,
    choice: SpeechChoice?,
    select: (SpeechChoice) -> Unit,
) {
    if (choice == null || options.isEmpty()) {
        Caption("Unavailable on this server.")
        return
    }
    val groups = remember(options) { options.groupBy { it.provider } }
    val models = groups[choice.provider].orEmpty()
    Selector("$label provider", choice.provider, groups.keys.toList(), ::providerName) { provider ->
        if (provider != choice.provider) select(groups.getValue(provider).first().select())
    }
    if (models.isEmpty()) {
        Caption("Your saved provider is unavailable. Choose another to continue.")
        return
    }
    val model = models.find(choice::matches)
    if (model == null) {
        Selector("$label model", choice.model, models.map { it.model }, { it }) { name ->
            select(models.first { it.model == name }.select())
        }
        Caption("Your saved model is unavailable. Choose another to continue.")
        return
    }
    val voice = model.voices.firstOrNull { it.id == choice.voice }
    Selector("$label model", model, models, SpeechModel::displayName) {
        if (it != model) select(it.select(choice.voice))
    }
    if (voice == null) {
        Selector("$label voice", choice.voice, model.voices.map { it.id }, { it }) { select(model.select(it)) }
        Caption("Your saved voice is unavailable. Choose another to continue.")
    } else {
        Selector("$label voice", voice, model.voices, { it.label.ifBlank { it.id } }) { select(model.select(it.id)) }
    }
}

internal fun providerName(id: String): String =
    when (id.lowercase()) {
        "openai" -> "OpenAI"
        "azure" -> "Azure"
        "google" -> "Google"
        "gemini" -> "Gemini"
        "elevenlabs" -> "ElevenLabs"
        "xai" -> "xAI"
        "meta" -> "Meta"
        "vertex" -> "Vertex AI"
        else -> id
    }

/** Keep the original provider-qualified ID on the wire. */
internal fun SpeechModel.displayName(): String {
    val value = label.ifBlank { model }
    for (separator in listOf(":", "/", " · ", " — ", " - ")) {
        val prefix = provider + separator
        if (value.startsWith(prefix, ignoreCase = true)) return value.drop(prefix.length).trim().ifBlank { value }
    }
    return value
}

@Composable
private fun <T> Selector(
    label: String,
    selected: T,
    options: List<T>,
    text: (T) -> String,
    choose: (T) -> Unit,
) {
    var open by remember(options) { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { open = true },
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface,
        ) {
            Row(
                Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Caption(label)
                    Text(text(selected), style = MaterialTheme.typography.titleSmall)
                }
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { item ->
                DropdownMenuItem(
                    text = { Text(text(item)) },
                    trailingIcon = { if (item == selected) Icon(Icons.Outlined.Check, null) },
                    onClick = {
                        open = false
                        choose(item)
                    },
                )
            }
        }
    }
}

@Composable
private fun AccountSettings(
    server: String,
    account: String?,
    trusted: Boolean,
    expiresAt: Instant?,
    repositories: (() -> Unit)?,
) {
    Section("Account") {
        Text(account?.takeIf { it.isNotBlank() } ?: "Paired with GAIA", style = MaterialTheme.typography.titleMedium)
        Caption(server.removeSuffix("/api/v1/"))
        if (trusted) {
            Caption("Trusted device · Manage access in GAIA Assistant → Code → Pair → Paired devices.")
        } else if (expiresAt != null) {
            val format = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())
            Caption("Temporary pairing · Current access ends ${format.format(expiresAt)}.")
        }
        if (repositories != null) TextButton(repositories) { Text("GitHub repositories") }
        GitHubSettings(server)
    }
}
