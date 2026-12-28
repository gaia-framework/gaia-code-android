package com.gaiaframework.code.android.feature.editor.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.android.feature.session.browser.BrowserController

@Composable
fun SharedBrowser(
    taskId: String,
    controller: BrowserController,
    workspaceBlocker: String?,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(taskId, lifecycle, controller) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { controller.watch(taskId) }
    }
    val state by controller.state.collectAsStateWithLifecycle()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 260.dp
        val viewport = BrowserViewport.fit(maxWidth.value.toInt(), (maxHeight.value - if (compact) 52 else 105).toInt())
        val page = state.page
        Column(Modifier.fillMaxSize()) {
            val alert = state.error ?: state.notice?.takeIf { page != null || state.catalog == null }
            if (alert != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val color = if (state.error == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                    Text(alert, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = color)
                    TextButton(controller::refresh, enabled = !state.busy) { Text("Refresh") }
                }
            }
            when {
                state.catalog == null -> {
                    if (state.error == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    }
                }
                page == null -> BrowserDestinations(state, controller, viewport, workspaceBlocker)
                else ->
                    key(page.id) {
                        var zoom by remember(page.activeTab?.id, page.address) { mutableStateOf(false) }
                        BrowserControls(page, state, controller, viewport, compact, zoom) { zoom = !zoom }
                        HorizontalDivider()
                        if (state.paused) {
                            Column(
                                Modifier.fillMaxSize().padding(14.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("View paused", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    if (page.kind == "computer") {
                                        "You still have desktop control."
                                    } else {
                                        "The browser stays open. Agent work can continue."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                TextButton(controller::refresh, enabled = !state.busy) { Text("Resume view") }
                            }
                        } else {
                            if (zoom) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Drag to pan", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                    TextButton({ zoom = false }) { Text(if (page.kind == "computer") "Fit desktop" else "Fit page") }
                                }
                            }
                            // Do not retain another tab's image while its replacement decodes.
                            key(page.activeTab?.id, page.address) {
                                BrowserCanvas(page, state.ready, zoom, controller)
                            }
                        }
                    }
            }
        }
        // Keep progress out of the layout so in-flight input never shifts the target frame.
        if (state.busy && state.catalog != null) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}
