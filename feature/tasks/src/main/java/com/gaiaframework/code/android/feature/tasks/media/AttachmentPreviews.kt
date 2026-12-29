package com.gaiaframework.code.android.feature.tasks.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.MemoryFile
import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.android.feature.session.media.AttachmentActions
import com.gaiaframework.code.android.feature.session.media.AttachmentDraft
import com.gaiaframework.code.media.CodeAttachment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream

private val decoding = Semaphore(2)

@Composable
internal fun DraftFiles(
    drafts: List<AttachmentDraft>,
    enabled: Boolean,
    remove: (String) -> Unit,
) {
    val state = rememberLazyListState()
    var previousCount by remember { mutableIntStateOf(drafts.size) }
    LaunchedEffect(drafts.size) {
        val added = drafts.size > previousCount
        previousCount = drafts.size
        if (added && drafts.size > 1) state.scrollToItem(drafts.lastIndex)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val pairWidth = ((maxWidth - 8.dp) / 2).coerceAtLeast(128.dp)
        LazyRow(Modifier.fillMaxWidth(), state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(drafts, key = { it.file.id }) { draft ->
                val file = draft.file
                val local = remember(draft) { AttachmentSource.Local(draft) }
                FileChip(file, local, compactWidth = pairWidth.takeIf { drafts.size > 1 }) {
                    IconButton({ remove(file.id) }, enabled = enabled) {
                        Icon(Icons.Outlined.Close, "Remove ${file.name}", Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun SavedFiles(
    taskId: String,
    files: List<CodeAttachment>,
    actions: AttachmentActions,
    pending: Boolean,
) {
    if (files.isEmpty()) return
    val source = remember(taskId, actions) { AttachmentSource.Saved(taskId, actions) }
    LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        items(files.distinctBy { it.id }.filter { it.valid }, key = { it.id }) { file ->
            FileChip(file, source, pending) {}
        }
    }
}

@Composable private fun FileChip(
    file: CodeAttachment,
    source: AttachmentSource,
    pending: Boolean = false,
    compactWidth: Dp? = null,
    action: @Composable () -> Unit,
) {
    var opened by remember(source, file.id) { mutableStateOf(false) }
    val spacing = if (compactWidth == null) 8.dp else 4.dp
    // Leave the 48 dp remove action intact, even in a narrow creation sheet.
    val available = compactWidth?.let { it - 48.dp - spacing * 3 }
    val iconSize =
        if (file.kind == "image") {
            available?.let { (it - 44.dp).coerceIn(28.dp, 44.dp) } ?: 44.dp
        } else {
            20.dp
        }
    val labelWidth = available?.let { (it - iconSize).coerceIn(36.dp, 132.dp) } ?: 132.dp
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .clickable(role = Role.Button, onClickLabel = "Preview ${file.name}") { opened = true }
                    .heightIn(min = 52.dp)
                    .padding(horizontal = spacing, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing),
            ) {
                if (file.kind == "image") {
                    ImagePreview(file, source, thumbnail = true, pending = pending, thumbnailSize = iconSize)
                } else {
                    val icon = if (file.kind == "audio") Icons.Outlined.AudioFile else Icons.Outlined.VideoFile
                    Icon(icon, file.kind, Modifier.size(iconSize))
                }
                FileLabel(file.name, labelWidth, compactWidth != null)
            }
            action()
        }
    }
    if (opened) {
        AlertDialog(
            onDismissRequest = { opened = false },
            title = { Text(file.name, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis) },
            text = {
                if (file.kind == "image") {
                    ImagePreview(file, source, thumbnail = false, pending = pending)
                } else {
                    PlayableFile(file, source)
                }
            },
            dismissButton = {
                Text(Formatter.formatFileSize(LocalContext.current, file.size.toLong()), Modifier.padding(12.dp))
            },
            confirmButton = { TextButton({ opened = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun FileLabel(
    name: String,
    width: Dp,
    compact: Boolean,
) {
    val modifier = Modifier.widthIn(max = width)
    val dot = name.lastIndexOf('.')
    if (!compact || dot <= 0 || name.lastIndex - dot !in 1..5) {
        Text(
            name,
            modifier,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium,
        )
        return
    }

    // Wrap before the extension, preserving the entire filename for TalkBack and the preview.
    val label = MaterialTheme.typography.labelSmall
    Column(modifier.clearAndSetSemantics { text = AnnotatedString(name) }) {
        Text(name.substring(0, dot), maxLines = 1, overflow = TextOverflow.Ellipsis, style = label)
        Text(
            name.substring(dot + 1).uppercase(),
            style = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable private fun ImagePreview(
    file: CodeAttachment,
    source: AttachmentSource,
    thumbnail: Boolean,
    pending: Boolean,
    thumbnailSize: Dp = 44.dp,
) {
    key(file, source) {
        var bitmap by remember { mutableStateOf<ImageBitmap?>(null) }
        var loading by remember { mutableStateOf(true) }
        var preparing by remember { mutableStateOf(false) }
        LaunchedEffect(pending) {
            if (bitmap != null) return@LaunchedEffect
            loading = true
            preparing = false
            try {
                bitmap = preview(file, source, if (thumbnail) 160 else 1600)
            } catch (error: CancellationException) {
                throw error
            } catch (error: CodeFailure) {
                preparing = error.status == 409
            } catch (_: Exception) {
                // Keep the name and the action available for a retry.
            } finally {
                loading = false
            }
        }
        val box = if (thumbnail) Modifier.size(thumbnailSize) else Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 450.dp)
        Box(box.clip(MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
            val value = bitmap
            when {
                value != null ->
                    Image(
                        value,
                        if (thumbnail) file.name else "Preview of ${file.name}",
                        box,
                        contentScale = if (thumbnail) ContentScale.Crop else ContentScale.Fit,
                    )
                loading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                thumbnail -> Icon(Icons.Outlined.Image, null)
                preparing -> Text("This image is still being prepared. Try again in a moment.")
                else -> Text("Couldn’t preview this image. Close and try again.")
            }
        }
    }
}

/** Processing can finish after the first task snapshot. Never hold a decode slot while waiting. */
private suspend fun preview(
    file: CodeAttachment,
    source: AttachmentSource,
    bound: Int,
): ImageBitmap? {
    var attempt = 0
    while (true) {
        try {
            return decoding.withPermit { image(file, source, bound) }
        } catch (failure: CodeFailure) {
            if (failure.status != 409 || attempt == 4) throw failure
            delay(250L shl attempt++)
        }
    }
}

internal sealed interface AttachmentSource {
    class Local(
        val draft: AttachmentDraft,
    ) : AttachmentSource

    class Saved(
        val task: String,
        val actions: AttachmentActions,
    ) : AttachmentSource
}

private suspend fun image(
    file: CodeAttachment,
    source: AttachmentSource,
    bound: Int,
): ImageBitmap? =
    when (source) {
        is AttachmentSource.Local -> withContext(Dispatchers.IO) { decode(bound, source.draft.open) }
        is AttachmentSource.Saved -> {
            val memory = MemoryFile(null, file.size)
            try {
                fillMemory(file, source, memory)
                withContext(Dispatchers.IO) { decode(bound) { memory.inputStream } }
            } finally {
                memory.close()
            }
        }
    }

private fun decode(
    bound: Int,
    open: () -> InputStream,
): ImageBitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, options) }
    val edge = maxOf(options.outWidth, options.outHeight)
    if (edge !in 1..65_535) return null
    options.inJustDecodeBounds = false
    while (edge / options.inSampleSize.coerceAtLeast(1) > bound) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    val bitmap = open().use { BitmapFactory.decodeStream(it, null, options) } ?: return null
    if (options.outMimeType != "image/jpeg") return bitmap.asImageBitmap()

    // Phone cameras often keep the sensor orientation in the pixels and label the rotation in EXIF.
    val orientation =
        try {
            open().use { ExifInterface(it) }
        } catch (_: IOException) {
            return bitmap.asImageBitmap()
        }
    if (!orientation.isFlipped && orientation.rotationDegrees == 0) return bitmap.asImageBitmap()

    val transform =
        Matrix().apply {
            if (orientation.isFlipped) postScale(-1f, 1f)
            postRotate(orientation.rotationDegrees.toFloat())
        }
    val upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true)
    if (upright !== bitmap) bitmap.recycle()
    return upright.asImageBitmap()
}

/** Anonymous shared memory keeps media out of both the Java heap and persistent storage. */
internal suspend fun fillMemory(
    file: CodeAttachment,
    source: AttachmentSource,
    destination: MemoryFile,
) {
    var offset = 0
    when (source) {
        is AttachmentSource.Local ->
            withContext(Dispatchers.IO) {
                source.draft.open().use { input ->
                    val buffer = ByteArray(32 * 1024)
                    while (offset < file.size) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer, 0, minOf(file.size - offset, buffer.size))
                        require(read > 0)
                        destination.writeBytes(buffer, 0, offset, read)
                        offset += read
                    }
                    require(input.read() == -1)
                }
            }
        is AttachmentSource.Saved ->
            source.actions.download(source.task, file) { bytes ->
                destination.writeBytes(bytes, 0, offset, bytes.size)
                offset += bytes.size
            }
    }
    require(offset == file.size)
}
