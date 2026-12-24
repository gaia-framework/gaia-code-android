package com.gaiaframework.code.android.feature.editor

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.DebugAction
import com.gaiaframework.code.DebugRequest
import com.gaiaframework.code.DebugSnapshot
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.core.designsystem.decodeCapture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable internal fun BrowserPreview(
    debug: DebugSnapshot?,
    ready: Boolean,
    send: (DebugRequest) -> Unit,
) {
    val data = debug?.screenshot
    val image by produceState<ImageBitmap?>(null, data) {
        value = null
        if (data != null) value = withContext(Dispatchers.Default) { decodeCapture(data) }
    }
    var x by remember(data) { mutableStateOf("") }
    var y by remember(data) { mutableStateOf("") }
    val interactive = ready && DebugAction.CLICK.available(debug)
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            { send(DebugRequest(DebugAction.CAPTURE)) },
            enabled = ready && DebugAction.CAPTURE.available(debug),
        ) { Text("Capture page") }
        debug?.page?.takeIf { it.isNotBlank() }?.let { Caption(it.take(512)) }
        image?.let { bitmap ->
            Caption(if (debug?.paused == true) "Continue to interact with the page." else "Tap to choose a point, then confirm the click.")
            Image(
                bitmap,
                "Isolated browser viewport",
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .pointerInput(interactive) {
                        if (interactive) {
                            detectTapGestures { offset ->
                                x = (offset.x * 1280 / size.width).toInt().coerceIn(0, 1279).toString()
                                y = (offset.y * 720 / size.height).toInt().coerceIn(0, 719).toString()
                            }
                        }
                    },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val keyboard = KeyboardOptions(keyboardType = KeyboardType.Number)
                OutlinedTextField(
                    x,
                    { if (it.length <= 4 && it.all(Char::isDigit)) x = it },
                    Modifier.weight(1f),
                    keyboardOptions = keyboard,
                    label = { Text("X") },
                    enabled = interactive,
                )
                OutlinedTextField(
                    y,
                    { if (it.length <= 3 && it.all(Char::isDigit)) y = it },
                    Modifier.weight(1f),
                    keyboardOptions = keyboard,
                    label = { Text("Y") },
                    enabled = interactive,
                )
                val valid = (x.toIntOrNull() ?: -1) in 0..1279 && (y.toIntOrNull() ?: -1) in 0..719
                Button({
                    send(DebugRequest(DebugAction.CLICK, x = x.toInt(), y = y.toInt()))
                    x = ""
                    y = ""
                }, enabled = interactive && valid) { Text("Click") }
            }
        }
        if (data == null) Caption("Capture the isolated browser at 1280 × 720.")
    }
}
