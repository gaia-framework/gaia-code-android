package com.gaiaframework.code.android.feature.editor.preview

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.BrowserInput
import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.DebugAction
import com.gaiaframework.code.DebugRequest
import com.gaiaframework.code.DebugSnapshot
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.loadCapture

private data class Frame(
    val data: String,
    val bitmap: ImageBitmap?,
    val viewport: BrowserViewport,
)

@Composable
internal fun BrowserPreview(
    debug: DebugSnapshot?,
    ready: Boolean,
    send: (DebugRequest) -> Unit,
    enhanced: Boolean,
    updates: BrowserRefresh? = null,
    layout: BrowserLayout? = null,
    needsCapture: Boolean = false,
) {
    val live = updates != null
    val data = debug?.screenshot
    val viewport = debug?.viewport ?: BrowserViewport.legacy
    val expectedSize = if (debug?.resizable == true) IntSize(viewport.width, viewport.height) else null
    // Keep the last frame visible while the next JPEG is decoded. Only the displayed frame accepts input.
    val frame by produceState<Frame?>(null, data, expectedSize) {
        value = data?.let { Frame(it, loadCapture(it, expectedSize), viewport) }
    }
    val capture = ready && DebugAction.CAPTURE.available(debug)
    val interactive =
        ready &&
            !needsCapture &&
            DebugAction.CLICK.available(debug) &&
            frame?.data == data &&
            frame?.viewport == debug?.viewport &&
            frame?.bitmap != null
    val supportsInput = enhanced && debug?.browserInput != false
    val inputReady = interactive && DebugAction.BROWSER_INPUT.available(debug)
    val input = { command: BrowserInput -> send(DebugRequest(DebugAction.BROWSER_INPUT, input = command)) }
    val refresh = { send(DebugRequest(DebugAction.CAPTURE)) }
    val watchGestures = Modifier.watchBrowserGestures(updates)
    // Keep browser navigation reachable while scrolling between the page and the input controls.
    if (live) {
        if (needsCapture) {
            CaptureReminder("Refresh view", capture, refresh)
        } else {
            BrowserNavigation(viewport, supportsInput, inputReady, input, capture, refresh)
        }
    }
    Column(watchGestures.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!live && needsCapture) {
            CaptureReminder("Capture page", capture, refresh)
        } else if (!live) {
            OutlinedButton(refresh, enabled = capture) { Text("Capture page") }
        }
        val bitmap = frame?.bitmap
        when {
            data == null ->
                Caption(
                    if (debug?.state == "starting") {
                        "Starting browser…"
                    } else if (live) {
                        "Waiting for the page. Refresh to request a new frame."
                    } else {
                        "Capture the isolated browser at ${viewport.width} × ${viewport.height}."
                    },
                )
            bitmap == null -> Caption(if (frame?.data == data) "Frame unavailable. Try capturing again." else "Loading page…")
            else -> {
                PreviewFrame(
                    debug,
                    data,
                    bitmap,
                    frame?.viewport ?: viewport,
                    viewport,
                    PreviewControls(ready, interactive, supportsInput, inputReady, needsCapture),
                    send,
                    input,
                    updates,
                    layout,
                )
            }
        }
    }
}

@Composable
private fun CaptureReminder(
    action: String,
    enabled: Boolean,
    refresh: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Input paused", style = MaterialTheme.typography.titleSmall)
                Text("This view may be out of date.", style = MaterialTheme.typography.bodySmall)
            }
            Button(refresh, enabled = enabled) { Text(action) }
        }
    }
}

private fun browserPoint(
    coordinate: Float,
    displayed: Int,
    actual: Int,
) = (coordinate * actual / displayed).toInt().coerceIn(0, actual - 1)

@Composable
private fun Viewport(
    bitmap: ImageBitmap,
    viewport: BrowserViewport,
    interactive: Boolean,
    dimmed: Boolean,
    swipe: Boolean,
    click: (Int, Int) -> Unit,
    scroll: (BrowserInput) -> Unit,
    modifier: Modifier,
) {
    val onTap by rememberUpdatedState(click)
    val onScroll by rememberUpdatedState(scroll)
    Image(
        bitmap,
        "Isolated browser viewport",
        modifier
            .aspectRatio(viewport.width.toFloat() / viewport.height)
            .pointerInput(bitmap, viewport, interactive) {
                if (interactive) {
                    detectTapGestures {
                        onTap(browserPoint(it.x, size.width, viewport.width), browserPoint(it.y, size.height, viewport.height))
                    }
                }
            }.pointerInput(bitmap, viewport, swipe) {
                if (!swipe) return@pointerInput
                var start = Offset.Zero
                var distance = Offset.Zero
                detectDragGestures(
                    onDragStart = {
                        start = it
                        distance = Offset.Zero
                    },
                    onDrag = { change, delta ->
                        change.consume()
                        distance -= delta
                    },
                    onDragEnd = {
                        val dx = (distance.x * viewport.width / size.width).toInt().coerceIn(-1200, 1200)
                        val dy = (distance.y * viewport.height / size.height).toInt().coerceIn(-1200, 1200)
                        if (dx != 0 || dy != 0) {
                            val x = browserPoint(start.x, size.width, viewport.width)
                            val y = browserPoint(start.y, size.height, viewport.height)
                            onScroll(BrowserInput.Scroll(x, y, dx, dy, viewport))
                        }
                    },
                )
            },
        alpha = if (dimmed) 0.55f else 1f,
    )
}

@Composable
private fun Coordinates(
    viewport: BrowserViewport,
    x: String,
    y: String,
    changeX: (String) -> Unit,
    changeY: (String) -> Unit,
    interactive: Boolean,
    send: (DebugRequest) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val keyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
        OutlinedTextField(
            x,
            { if (it.length <= 4 && it.all(Char::isDigit)) changeX(it) },
            Modifier.weight(1f),
            keyboardOptions = keyboard,
            label = { Text("X") },
            enabled = interactive,
        )
        OutlinedTextField(
            y,
            { if (it.length <= 4 && it.all(Char::isDigit)) changeY(it) },
            Modifier.weight(1f),
            keyboardOptions = keyboard,
            label = { Text("Y") },
            enabled = interactive,
        )
        val valid = viewport.contains(x.toIntOrNull() ?: -1, y.toIntOrNull() ?: -1)
        Button({
            send(DebugRequest(DebugAction.CLICK, x = x.toInt(), y = y.toInt(), viewport = viewport))
            changeX("")
            changeY("")
        }, enabled = interactive && valid) { Text("Click") }
    }
}

private fun Modifier.watchBrowserGestures(updates: BrowserRefresh?) =
    pointerInput(updates) {
        if (updates == null) return@pointerInput
        try {
            awaitPointerEventScope {
                while (true) {
                    updates.touching = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                }
            }
        } finally {
            updates.touching = false
        }
    }

private data class PreviewControls(
    val ready: Boolean,
    val interactive: Boolean,
    val supportsInput: Boolean,
    val inputReady: Boolean,
    val needsCapture: Boolean,
)

@Composable
private fun PreviewFrame(
    debug: DebugSnapshot,
    data: String,
    bitmap: ImageBitmap,
    frameSize: BrowserViewport,
    viewport: BrowserViewport,
    controls: PreviewControls,
    send: (DebugRequest) -> Unit,
    input: (BrowserInput) -> Unit,
    updates: BrowserRefresh?,
    layout: BrowserLayout?,
) {
    val live = updates != null
    val (ready, interactive, supportsInput, inputReady, needsCapture) = controls
    var x by remember(data) { mutableStateOf("") }
    var y by remember(data) { mutableStateOf("") }
    var zoomed by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val zoom = if (zoomed) Modifier.horizontalScroll(rememberScrollState()).width(maxWidth * 2) else Modifier.fillMaxWidth()
        Viewport(
            bitmap,
            frameSize,
            interactive,
            dimmed = needsCapture,
            swipe = inputReady && !zoomed,
            click = { px, py ->
                if (live) {
                    send(DebugRequest(DebugAction.CLICK, x = px, y = py, viewport = viewport))
                } else {
                    x = px.toString()
                    y = py.toString()
                }
            },
            scroll = input,
            modifier = zoom,
        )
    }
    if (live && supportsInput && debug.state == "running") {
        BrowserKeyboard(inputReady, input, updates, paused = needsCapture)
    }
    when {
        needsCapture -> Unit
        debug.paused -> Caption("Continue in the debugger to interact with this page.")
        !live -> {
            Caption("Tap to choose a point, then confirm the click.")
            Coordinates(viewport, x, y, { x = it }, { y = it }, interactive, send)
        }
        supportsInput && zoomed -> Caption("Drag to pan. Use the arrows to scroll the page.")
        supportsInput -> Caption("Tap to click or swipe to scroll. Use test data only.")
        else -> Caption("Tap to click. This host supports clicks and refresh only.")
    }
    if (!live && supportsInput && debug.state == "running") {
        if (!needsCapture) BrowserNavigation(viewport, true, inputReady, input)
        BrowserKeyboard(inputReady, input, updates, paused = needsCapture)
    }
    if (needsCapture) return
    if (updates != null && debug.state == "running") RefreshToggle(updates)
    PreviewDisplayOptions(debug, layout, viewport, ready, zoomed) { zoomed = !zoomed }
}

@Composable
private fun PreviewDisplayOptions(
    debug: DebugSnapshot,
    layout: BrowserLayout?,
    viewport: BrowserViewport,
    ready: Boolean,
    zoomed: Boolean,
    toggleZoom: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (layout != null) BrowserLayoutButton(layout, viewport, ready)
        TextButton(toggleZoom) { Text(if (zoomed) "Fit page" else "Zoom in") }
        if (!debug.page.isNullOrBlank()) {
            TextButton({ expanded = !expanded }) { Text(if (expanded) "Hide page text" else "Page text") }
        }
    }
    if (expanded && !debug.page.isNullOrBlank()) {
        SelectionContainer { Caption(debug.page.orEmpty()) }
    }
}
