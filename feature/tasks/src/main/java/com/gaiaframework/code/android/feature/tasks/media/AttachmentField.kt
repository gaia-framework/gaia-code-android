package com.gaiaframework.code.android.feature.tasks.media

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.android.feature.session.media.AttachmentActions
import com.gaiaframework.code.android.feature.session.media.AttachmentDraft
import com.gaiaframework.code.android.feature.session.media.UploadProgress
import com.gaiaframework.code.android.feature.session.media.invalidFor
import com.gaiaframework.code.media.CodeAttachment

@Composable
internal fun AttachmentField(
    actions: AttachmentActions,
    available: Boolean,
    inputs: Set<String>,
    files: List<AttachmentDraft>,
    enabled: Boolean,
    upload: UploadProgress?,
    field: @Composable ((@Composable () -> Unit)?) -> Unit,
) {
    if (!available && files.isEmpty()) {
        field(null)
        return
    }
    val context = LocalContext.current.applicationContext
    val resolver = context.contentResolver
    val target = actions.target
    var warning by remember(target, inputs, files) { mutableStateOf<String?>(null) }
    var menu by remember(target, enabled) { mutableStateOf(false) }

    fun choose(launch: () -> Unit) {
        menu = false
        warning = null
        actions.beginPicker(target)
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            actions.finishPicker(target)
            warning = "No file picker is available on this device."
        }
    }

    fun attach(uris: List<Uri>) {
        warning = null
        if (uris.isNotEmpty()) actions.add(target) { readSelection(resolver, uris) }
    }

    fun paste(): Boolean {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        if (clipboard?.primaryClipDescription?.hasMimeType("image/*") != true) return false
        val clip = clipboard.primaryClip ?: return false
        val items = (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }.filter { it.scheme == "content" }
        if (items.isEmpty()) return false
        attach(items)
        return true
    }

    fun picked(uris: List<Uri>) {
        if (actions.finishPicker(target)) attach(uris)
    }

    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(CodeAttachment.MAX_FILES), ::picked)
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::picked)
    val problem = files.invalidFor(inputs) ?: warning

    Column(
        Modifier.fillMaxWidth().onPreviewKeyEvent {
            enabled && available && it.type == KeyEventType.KeyDown && it.key == Key.V && it.isCtrlPressed && paste()
        },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (files.isNotEmpty()) {
            DraftFiles(files, enabled) { id -> actions.remove(target, id) }
        }
        AttachmentStatus(problem, upload, actions::cancelUpload)
        field {
            Box {
                IconButton(
                    onClick = {
                        if (inputs.isEmpty()) warning = "Switch to a model with image, audio or video support." else menu = true
                    },
                    enabled = enabled && available,
                ) {
                    Icon(Icons.Outlined.Add, "Attach media")
                }
                DropdownMenu(menu, { menu = false }) {
                    if ("image" in inputs) {
                        DropdownMenuItem(
                            text = { Text("Photos") },
                            leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, null) },
                            onClick = {
                                choose { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Paste image") },
                            leadingIcon = { Icon(Icons.Outlined.ContentPaste, null) },
                            onClick = {
                                menu = false
                                if (!paste()) warning = "Copy an image first."
                            },
                        )
                    }
                    if ("audio" in inputs) {
                        DropdownMenuItem(
                            text = { Text("Audio file") },
                            leadingIcon = { Icon(Icons.Outlined.AudioFile, null) },
                            onClick = {
                                choose {
                                    documents.launch(arrayOf("audio/mpeg", "audio/wav", "audio/x-wav", "audio/mp4", "audio/x-m4a"))
                                }
                            },
                        )
                    }
                    if ("video" in inputs) {
                        DropdownMenuItem(
                            text = { Text("Video") },
                            leadingIcon = { Icon(Icons.Outlined.VideoFile, null) },
                            onClick = {
                                choose { documents.launch(arrayOf("video/mp4")) }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachmentStatus(
    problem: String?,
    upload: UploadProgress?,
    cancel: () -> Unit,
) {
    if (problem != null) {
        Text(
            problem,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (upload != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Uploading ${upload.percent}% · ${upload.name}",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                LinearProgressIndicator(progress = { upload.percent / 100f }, modifier = Modifier.fillMaxWidth())
            }
            IconButton(onClick = cancel) {
                Icon(Icons.Outlined.Close, "Cancel upload")
            }
        }
    }
}
