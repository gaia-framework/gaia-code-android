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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable fun CaptureImage(
    data: String,
    description: String,
) {
    val bitmap by produceState<ImageBitmap?>(null, data) {
        value = null
        value = withContext(Dispatchers.Default) { decodeCapture(data) }
    }
    bitmap?.let { image ->
        var expanded by remember(image) { mutableStateOf(false) }
        Image(
            image,
            description,
            Modifier
                .fillMaxWidth()
                .height(180.dp)
                .clickable(onClickLabel = "Expand capture") { expanded = true },
        )
        if (expanded) {
            Dialog({ expanded = false }, DialogProperties(usePlatformDefaultWidth = false)) {
                Surface(Modifier.fillMaxSize()) {
                    Column {
                        TextButton({ expanded = false }) { Text("Close capture") }
                        Image(image, "Expanded " + description.replaceFirstChar { it.lowercase() }, Modifier.fillMaxWidth().weight(1f))
                    }
                }
            }
        }
    }
}

fun decodeCapture(data: String): ImageBitmap? {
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
    if (bounds.outWidth * bounds.outHeight > 5000000) return null
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}
