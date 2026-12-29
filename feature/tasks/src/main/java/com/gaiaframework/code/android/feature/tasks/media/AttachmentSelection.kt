package com.gaiaframework.code.android.feature.tasks.media

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.gaiaframework.code.android.feature.session.media.AttachmentDraft
import com.gaiaframework.code.android.feature.session.media.SelectionFailure
import com.gaiaframework.code.media.CodeAttachment
import java.util.UUID

internal fun readSelection(
    resolver: ContentResolver,
    uris: List<Uri>,
): List<AttachmentDraft> {
    if (uris.size > CodeAttachment.MAX_FILES) throw SelectionFailure("Attach up to 20 files per message.")
    return uris.distinct().map { resolver.readAttachment(it) }
}

private fun ContentResolver.readAttachment(uri: Uri): AttachmentDraft {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val mime =
        when (val source = getType(uri)?.lowercase()) {
            "image/jpg" -> "image/jpeg"
            "audio/x-wav", "audio/wave" -> "audio/wav"
            "audio/x-m4a", "audio/m4a" -> "audio/mp4"
            else -> source.orEmpty()
        }
    val limit = CodeAttachment.byteLimit(mime)
    if (limit == 0) throw SelectionFailure("Choose a JPEG, PNG, WebP, WAV, MP3, M4A or MP4 file.")

    val (name, size) = metadata(uri)
    val open = { requireNotNull(openInputStream(uri)) }
    val bytes =
        size?.takeIf { it > 0 } ?: open().use { source ->
            // Cloud pickers and clipboard providers may not report a size.
            val buffer = ByteArray(32 * 1024)
            var total = 0L
            while (total <= limit) {
                val read = source.read(buffer)
                if (read <= 0) break
                total += read
            }
            total
        }
    if (bytes <= 0) throw SelectionFailure("That file is empty.")
    if (bytes > limit) throw SelectionFailure("Choose a smaller file. The limit for this type is " + limit / 1_048_576 + " MiB.")

    val label =
        name
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.filterNot(Char::isISOControl)
            ?.trim()
            ?.take(180)
            ?.dropLastWhile(Char::isHighSurrogate)
            ?.trimEnd()
            ?.takeIf { it.isNotBlank() }
            ?: "Attachment." + mime.substringAfter('/')
    val file = CodeAttachment(UUID.randomUUID().toString(), label, mime, bytes.toInt())
    return AttachmentDraft(file, open)
}

private fun ContentResolver.metadata(uri: Uri): Pair<String?, Long?> {
    var name: String? = null
    var size: Long? = null
    val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    query(uri, columns, null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val title = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (title >= 0) name = cursor.getString(title)
            val length = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (length >= 0 && !cursor.isNull(length)) size = cursor.getLong(length)
        }
    }
    return name to size
}
