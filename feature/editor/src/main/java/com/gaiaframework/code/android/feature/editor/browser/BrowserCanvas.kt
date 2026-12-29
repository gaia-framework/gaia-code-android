package com.gaiaframework.code.android.feature.editor.browser

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.BrowserViewport
import com.gaiaframework.code.android.core.designsystem.loadCapture
import com.gaiaframework.code.android.feature.session.browser.BrowserController
import com.gaiaframework.code.android.feature.session.browser.inputTarget
import com.gaiaframework.code.browser.BrowserCommand
import com.gaiaframework.code.browser.BrowserSession
import kotlin.math.roundToInt

private class DecodedPage(
    val jpeg: String?,
    val image: ImageBitmap?,
    val viewport: BrowserViewport,
)

@Composable
internal fun BrowserCanvas(
    page: BrowserSession,
    enabled: Boolean,
    zoomed: Boolean,
    controller: BrowserController,
) {
    val jpeg = page.jpeg
    val viewport = page.viewport
    val current by produceState<DecodedPage?>(null, jpeg, viewport, page.kind) {
        // Chrome can shrink large tab captures or return device pixels on HiDPI screens.
        // Input coordinates must always use the original CSS viewport.
        val size = IntSize(viewport.width, viewport.height)
        val image = jpeg?.let { loadCapture(it, size, allowUniformScaling = page.kind == "chrome") }
        value = DecodedPage(jpeg, image, viewport)
    }
    val frame = current
    val image = frame?.image
    val latest by rememberUpdatedState(page)
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            frame == null -> CircularProgressIndicator()
            image == null -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (jpeg == null) "Waiting for the page…" else "Couldn’t display this frame.")
                    TextButton(controller::refresh, enabled = enabled) { Text("Refresh view") }
                }
            }
            else -> {
                // Never send coordinates from a stale, partially decoded or letterboxed frame.
                val ready = enabled && frame.jpeg == jpeg && frame.viewport == viewport
                val tap = ready && page.allows("click")
                val drag = ready && !zoomed && page.allows("scroll")
                val ratio = frame.viewport.width.toFloat() / frame.viewport.height
                // Magnify locally without changing the shared layout. Swipes pan instead of sending scroll input.
                val zoom =
                    if (zoomed) {
                        Modifier
                            .horizontalScroll(rememberScrollState())
                            .verticalScroll(rememberScrollState())
                            .width(minOf(maxWidth, maxHeight * ratio) * 2f)
                    } else {
                        Modifier
                    }
                Image(
                    image,
                    page.activeTab?.title?.ifBlank { null } ?: page.label,
                    zoom
                        .aspectRatio(ratio)
                        .testTag("browser-canvas")
                        .pointerInput(tap, page.inputTarget) {
                            if (tap) {
                                detectTapGestures { position ->
                                    val (x, y) = position.point(size, viewport)
                                    controller.send(latest, BrowserCommand.click(x, y))
                                }
                            }
                        }.pointerInput(drag, page.inputTarget) {
                            if (drag) {
                                var origin = Offset.Zero
                                var travel = Offset.Zero
                                detectDragGestures(
                                    onDragStart = {
                                        origin = it
                                        travel = Offset.Zero
                                    },
                                    onDragEnd = {
                                        val (x, y) = origin.point(size, viewport)
                                        val dx = (-travel.x * viewport.width / size.width).roundToInt().coerceIn(-1200, 1200)
                                        val dy = (-travel.y * viewport.height / size.height).roundToInt().coerceIn(-1200, 1200)
                                        if (dx != 0 || dy != 0) {
                                            controller.send(latest, BrowserCommand.scroll(x, y, dx, dy))
                                        }
                                    },
                                ) { change, amount ->
                                    change.consume()
                                    travel += amount
                                }
                            }
                        },
                )
            }
        }
    }
}

private fun Offset.point(
    size: IntSize,
    viewport: BrowserViewport,
) = (x * viewport.width / size.width).toInt().coerceIn(0, viewport.width - 1) to
    (y * viewport.height / size.height).toInt().coerceIn(0, viewport.height - 1)
