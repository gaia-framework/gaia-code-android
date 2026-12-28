package com.gaiaframework.code.android.feature.editor.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.DebugAction
import com.gaiaframework.code.DebugRequest
import com.gaiaframework.code.DebugRuntime
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.model.Shell
import com.gaiaframework.code.android.feature.editor.debug.DebugFilePicker
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.editor.EditorActions

@Composable
fun LiveApp(
    ui: WorkbenchState,
    model: EditorActions,
    refresh: BrowserRefresh,
) {
    BrowserPane { pane -> LiveAppPanel(ui, model, refresh, pane) }
}

@Composable
private fun LiveAppPanel(
    ui: WorkbenchState,
    model: EditorActions,
    refresh: BrowserRefresh,
    pane: BrowserViewport,
) {
    val lease = ui.shell
    val debug = lease?.debug
    val browser = lease?.runtimes?.find { it.id == "browser" && "browser" in it.features }
    if (lease != null && browser != null && debug?.runtime == browser.id && debug.active && ui.canDebug) {
        val ready = !ui.busy && (ui.error == null || ui.browserNeedsCapture)
        val send = { request: DebugRequest -> model.debugger.send(lease, request) }
        // Request the first frame once. Never repeat a click, keystroke or lost acknowledgement.
        var requested by remember(lease.id, debug.state) { mutableStateOf(false) }
        LaunchedEffect(lease.id, debug.state, ready) {
            if (ready && !requested && !ui.browserNeedsCapture && debug.state == "running" && debug.screenshot == null) {
                requested = true
                send(DebugRequest(DebugAction.CAPTURE))
            }
        }
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    debug.path,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton({ model.panel(Panel.TERMINAL) }, enabled = !ui.busy) { Text("Debugger") }
                OutlinedButton({ send(DebugRequest(DebugAction.STOP)) }, enabled = !ui.busy) { Text("Stop app") }
            }
            key(lease.id, debug.path) {
                val supportsInput = "browserInput" in browser.features && debug.browserInput != false
                val responsive = supportsInput && debug.resizable && "browserViewport" in browser.features
                val layout = remember { BrowserLayout() }.takeIf { responsive }
                if (layout != null) {
                    ResizeBrowser(
                        layout,
                        pane,
                        debug.viewport,
                        lease.sequence,
                        ready && !ui.browserNeedsCapture && refresh.idle && debug.state == "running" && !debug.screenshot.isNullOrBlank(),
                        send,
                    )
                }
                BrowserPreview(debug, ready, send, supportsInput, updates = refresh, layout = layout, needsCapture = ui.browserNeedsCapture)
            }
        }
        return
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Run a web app", style = MaterialTheme.typography.titleMedium)
        Caption(
            "Run JavaScript in an isolated browser using a temporary copy of saved files. " +
                "Changes there are discarded. Use test data only.",
        )
        when {
            ui.dirty -> {
                Text("Save your drafts before running the app.")
                TextButton({ model.panel(Panel.FILES) }, enabled = !ui.busy) { Text("Return to files") }
            }
            ui.line.isNotEmpty() -> Text("Finish or clear the command in Terminal first.")
            lease == null -> {
                if (!ui.verified) Caption("Refresh the checkout before opening a snapshot.")
                Button({ model.terminal("open") }, enabled = !ui.busy && ui.verified) {
                    Text(if (ui.reconnect) "Reconnect" else "Open snapshot")
                }
            }
            debug?.active == true -> Text("A debugger is active. Stop it before starting another app.")
            !ui.verified || lease.revision != ui.selected?.review?.revision ->
                Text("Close the snapshot and reopen it with the current revision.")
            browser == null || !ui.canDebug -> Text("This host does not offer a browser runtime. HTML previews still work in Files.")
            else -> LaunchBrowser(ui, model, lease, browser, pane)
        }
        if (lease != null || ui.line.isNotEmpty()) {
            if (lease?.debugOnly == true && ui.managed && debug?.active != true) {
                Caption("Close this browser snapshot to open a command shell in Terminal.")
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ model.panel(Panel.TERMINAL) }, enabled = !ui.busy) {
                    Text(if (ui.debugOnly) "Open debugger" else "Go to terminal")
                }
                if (lease != null && debug?.active != true) {
                    TextButton({ model.terminal("close") }, enabled = !ui.busy) { Text("Close snapshot") }
                }
            }
        }
    }
}

@Composable
private fun LaunchBrowser(
    ui: WorkbenchState,
    model: EditorActions,
    lease: Shell,
    browser: DebugRuntime,
    pane: BrowserViewport,
) {
    val previous = lease.debug?.takeIf { it.runtime == browser.id }
    var entry by remember(lease.id, ui.opened?.path) {
        mutableStateOf(ui.opened?.path?.takeIf(browser::valid) ?: previous?.path.orEmpty())
    }
    val valid = browser.valid(entry)
    Caption("Snapshot · ${lease.revision.take(10)}")
    lease.idleTimeoutSeconds?.takeIf { it > 0 }?.let { seconds ->
        val duration = if (seconds % 60 == 0) "${seconds / 60} min" else "$seconds s"
        Caption("Keep this pane open to stay connected. Idle snapshots close after $duration.")
    }
    previous?.let {
        if (it.state == "error") {
            Text(it.exception ?: "The app stopped unexpectedly.", color = MaterialTheme.colorScheme.error)
            if (it.output.isNotBlank()) Caption(it.output.takeLast(512))
        } else {
            Caption("App stopped. The snapshot is still open.")
        }
    }
    OutlinedTextField(
        entry,
        { entry = it },
        Modifier.fillMaxWidth(),
        label = { Text("Entry file") },
        singleLine = true,
        placeholder = { Text("index.html") },
        isError = entry.isNotEmpty() && !valid,
        supportingText = { Text("Supported files · ${browser.extensions.joinToString()}") },
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                val mode = "run".takeIf { it in browser.modes }
                val viewport = pane.takeIf { "browserViewport" in browser.features }
                model.debugger.send(lease, DebugRequest(DebugAction.START, browser, entry, mode = mode, viewport = viewport))
            },
            enabled = !ui.busy && valid,
        ) { Text("Start app") }
        DebugFilePicker(browser, lease, model.debugger, !ui.busy) { entry = it }
    }
}
