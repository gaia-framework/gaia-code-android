package com.gaiaframework.code.android.core.designsystem

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

// Decoding several proof images together can briefly allocate all full-size bitmaps at once.
private val decoder = Dispatchers.Default.limitedParallelism(1)

private data class DecodedCapture(
    val bitmap: ImageBitmap,
    val sampled: Boolean,
)

@Composable fun CaptureImage(
    data: String,
    description: String,
) {
    val height = 180.dp
    val previewHeight = with(LocalDensity.current) { height.roundToPx() }
    val bitmap by produceState<DecodedCapture?>(null, data, previewHeight) {
        value = null
        value = withContext(decoder) { decodeCapture(data, null, previewHeight) }
    }
    bitmap?.let { capture ->
        val image = capture.bitmap
        var expanded by remember(image) { mutableStateOf(false) }
        Image(
            image,
            description,
            Modifier
                .fillMaxWidth()
                .height(height)
                .clickable(onClickLabel = "Expand capture") { expanded = true },
        )
        if (expanded) {
            val full by produceState(image, data) {
                if (capture.sampled) value = loadCapture(data) ?: image
            }
            Dialog({ expanded = false }, DialogProperties(usePlatformDefaultWidth = false)) {
                Surface(Modifier.fillMaxSize()) {
                    Column {
                        TextButton({ expanded = false }) { Text("Close capture") }
                        Image(full, "Expanded " + description.replaceFirstChar { it.lowercase() }, Modifier.fillMaxWidth().weight(1f))
                    }
                }
            }
        }
    }
}

suspend fun loadCapture(
    data: String,
    expectedSize: IntSize? = null,
    thumbnailHeight: Int? = null,
    allowUniformScaling: Boolean = false,
): ImageBitmap? = withContext(decoder) { decodeCapture(data, expectedSize, thumbnailHeight, allowUniformScaling)?.bitmap }

internal fun IntSize.matchesCapture(
    actual: IntSize,
    allowUniformScaling: Boolean,
): Boolean {
    if (this == actual) return true
    if (!allowUniformScaling || width <= 0 || height <= 0) return false

    // Either edge can round to a whole pixel when scaling. Reject stretched or rotated frames.
    val error = abs(actual.width.toLong() * height - actual.height.toLong() * width)
    return error <= maxOf(width, height)
}

// Keep large, verified browser frames within the same decoded memory budget as ordinary captures.
private fun sampleSize(
    pixels: Int,
    height: Int,
    thumbnailHeight: Int?,
): Int {
    var sample = if (pixels > 5_000_000) 2 else 1
    if (thumbnailHeight != null && thumbnailHeight > 0) {
        while (height / (sample * 2) >= thumbnailHeight) sample *= 2
    }
    return sample
}

private fun decodeCapture(
    data: String,
    expectedSize: IntSize?,
    thumbnailHeight: Int?,
    allowUniformScaling: Boolean = false,
): DecodedCapture? {
    if (!data.startsWith("/9j/") || data.length > 2800000) return null
    val bytes =
        try {
            Base64.decode(data, Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            return null
        }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outMimeType != "image/jpeg" || bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096) return null
    if (expectedSize != null && !expectedSize.matchesCapture(IntSize(bounds.outWidth, bounds.outHeight), allowUniformScaling)) return null
    val pixels = bounds.outWidth * bounds.outHeight
    if (pixels > 8_388_608 || (pixels > 5_000_000 && expectedSize == null)) return null
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(pixels, bounds.outHeight, thumbnailHeight) }
    val result = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
    return DecodedCapture(result.asImageBitmap(), options.inSampleSize > 1)
}
