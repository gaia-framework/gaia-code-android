package com.gaiaframework.code.android.feature.editor.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.BrowserInput
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.Confirm
import com.gaiaframework.code.android.core.designsystem.Tool
import com.gaiaframework.code.browser.BrowserCommand
import com.gaiaframework.code.browser.BrowserSession
import com.gaiaframework.code.browser.BrowserTab
import com.gaiaframework.code.browser.BrowserTarget
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun BrowserAddress(
    page: BrowserSession,
    target: BrowserTarget,
    newTab: Boolean,
    dismiss: () -> Unit,
    send: (BrowserCommand) -> Unit,
) {
    var address by remember { mutableStateOf(if (newTab) "" else page.address) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (newTab) "New tab" else "Go to address") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AddressField(target, address, true) { address = it }
            }
        },
        confirmButton = {
            Button({ send(BrowserCommand.navigate(target, address, newTab)) }, enabled = target.accepts(address)) { Text("Go") }
        },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun BrowserTabs(
    page: BrowserSession,
    newTab: Boolean,
    dismiss: () -> Unit,
    add: () -> Unit,
    send: (BrowserCommand) -> Unit,
) {
    var closing by remember { mutableStateOf<BrowserTab?>(null) }
    val duplicates =
        remember(page.tabs) {
            page.tabs
                .groupingBy { it.title }
                .eachCount()
                .filterValues { it > 1 }
                .keys
        }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (page.kind == "chrome") "Shared Chrome tabs" else "Browser tabs") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                if (page.kind == "chrome") {
                    item {
                        Caption("Only shared tabs appear here. Switching here leaves Chrome on the same tab.")
                    }
                }
                itemsIndexed(page.tabs) { index, tab ->
                    val label = tab.title.ifBlank { "Untitled page" }
                    val title = if (tab.title in duplicates) "Tab ${index + 1} · $label" else label
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!tab.active && page.allows("selectTab")) {
                            TextButton({ send(BrowserCommand.tab(tab.id, false)) }, Modifier.weight(1f)) {
                                Text(title, Modifier.fillMaxWidth())
                            }
                        } else {
                            Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(title)
                                if (tab.active) Caption("Current tab")
                            }
                        }
                        if (page.allows("closeTab")) Tool(Icons.Outlined.Close, "Close $title") { closing = tab }
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { if (newTab) Button(add) { Text("New tab") } },
        dismissButton = { TextButton(dismiss) { Text("Done") } },
    )
    closing?.let { tab ->
        Confirm("Close tab?", tab.title, "Close tab", { closing = null }) { send(BrowserCommand.tab(tab.id, true)) }
    }
}

@Composable
internal fun BrowserTyping(
    page: BrowserSession,
    dismiss: () -> Unit,
    send: (BrowserCommand) -> Unit,
) {
    var value by remember { mutableStateOf("") }
    val desktop = page.kind == "computer"
    val valid = BrowserInput.validText(value)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (desktop) "Desktop keyboard" else "Browser keyboard") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (page.allows("text")) {
                    Caption("Tap a field first. Avoid entering passwords or sensitive information.")
                    OutlinedTextField(
                        value,
                        { value = it },
                        label = { Text(if (desktop) "Type on desktop" else "Type into page") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                        isError = value.isNotEmpty() && !valid,
                    )
                    if (value.isNotEmpty() && !valid) Caption("Use up to ${BrowserInput.MAX_TEXT} printable characters.")
                }
                if (page.allows("key") && value.isEmpty()) {
                    FlowRow {
                        BrowserInput.supportedKeys().forEach { key ->
                            TextButton({ send(BrowserCommand.key(key)) }) { Text(key) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (page.allows("text")) Button({ send(BrowserCommand.text(value)) }, enabled = valid) { Text("Send text") }
        },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun BrowserEvents(
    page: BrowserSession,
    dismiss: () -> Unit,
) {
    val time = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (page.kind == "computer") "Desktop activity" else "Browser activity") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text(page.label, style = MaterialTheme.typography.titleMedium)
                    if (page.address.isNotBlank()) Text(page.address)
                    Caption("${page.width} × ${page.height}")
                    if (!page.agentAllowed) Caption("Agent control is unavailable for this destination.")
                }
                if (page.events.isEmpty()) item { Caption("No actions recorded yet.") }
                items(page.events.asReversed()) { event ->
                    Column {
                        val stamp = remember(event.at) { runCatching { time.format(Instant.parse(event.at)) }.getOrDefault(event.at) }
                        Caption(event.actor.replaceFirstChar { it.uppercase() } + " · " + stamp)
                        Text(event.title)
                    }
                }
            }
        },
        confirmButton = { TextButton(dismiss) { Text("Done") } },
    )
}
