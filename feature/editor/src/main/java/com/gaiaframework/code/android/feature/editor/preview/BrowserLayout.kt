package com.gaiaframework.code.android.feature.editor.preview

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.code.BrowserInput
import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.DebugAction
import com.gaiaframework.code.DebugRequest
import com.gaiaframework.code.android.core.designsystem.Caption
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Stable
internal class BrowserLayout {
    var desktop by mutableStateOf(false)
}

/** The guest uses CSS pixels. A keyboard must never cause the web page to reflow under the user's finger. */
@Composable
internal fun BrowserPane(content: @Composable (BrowserViewport) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val width = maxWidth.value.roundToInt()
        val height = maxHeight.value.roundToInt()
        // Two 48 dp toolbars and an input row with spacing. Short landscape panes scroll to the keyboard.
        val controls = if (height >= 560) 176 else 104
        val measured = BrowserViewport.fit(width, height - controls)
        var pane by remember { mutableStateOf(measured) }
        LaunchedEffect(keyboard, measured) {
            if (!keyboard) pane = measured
        }
        content(pane)
    }
}

@Composable
internal fun ResizeBrowser(
    layout: BrowserLayout,
    pane: BrowserViewport,
    viewport: BrowserViewport?,
    sequence: Long,
    ready: Boolean,
    send: (DebugRequest) -> Unit,
) {
    val target = if (layout.desktop) BrowserViewport.legacy else pane
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var requested by remember(target) { mutableStateOf(false) }
    // Bind the resize to the same visible lease as clicks. An ignored resize must not start a request loop.
    LaunchedEffect(lifecycle, sequence, target, ready, viewport) {
        if (!ready || requested || viewport == null || viewport == target) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(300)
            if (!requested) {
                requested = true
                send(DebugRequest(DebugAction.BROWSER_INPUT, input = BrowserInput.Resize(target)))
            }
        }
    }
}

@Composable
internal fun BrowserLayoutButton(
    layout: BrowserLayout,
    viewport: BrowserViewport,
    ready: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = { layout.desktop = !layout.desktop },
            enabled = ready,
        ) {
            Text(if (layout.desktop) "Fit pane" else "Desktop layout")
        }
        Caption("${viewport.width} × ${viewport.height}")
    }
}
