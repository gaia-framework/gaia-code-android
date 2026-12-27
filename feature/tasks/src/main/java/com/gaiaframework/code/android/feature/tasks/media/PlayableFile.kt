package com.gaiaframework.code.android.feature.tasks.media

import android.media.AudioAttributes
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.MemoryFile
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.gaiaframework.code.CodeFailure
import com.gaiaframework.code.media.CodeAttachment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation

private class MemorySource(
    private val memory: MemoryFile,
) : MediaDataSource() {
    override fun getSize(): Long = memory.length().toLong()

    override fun readAt(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        size: Int,
    ): Int {
        if (position !in 0 until getSize()) return -1
        return memory.readBytes(buffer, position.toInt(), offset, minOf(size, memory.length() - position.toInt()))
    }

    override fun close() = Unit
}

@Composable
internal fun PlayableFile(
    file: CodeAttachment,
    source: AttachmentSource,
) {
    var current by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var ratio by remember { mutableFloatStateOf(16f / 9f) }

    // One owner releases the player and its backing memory on cancellation, including during downloads.
    LaunchedEffect(file, source) {
        var memory: MemoryFile? = null
        var player: MediaPlayer? = null
        try {
            val bytes = MemoryFile(null, file.size)
            memory = bytes
            fillMemory(file, source, bytes)
            val clip = MediaPlayer()
            player = clip
            clip.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            clip.setDataSource(MemorySource(bytes))
            clip.setOnPreparedListener {
                if (it.videoHeight > 0 && it.videoWidth > 0) ratio = it.videoWidth.toFloat() / it.videoHeight
                current = it
            }
            clip.setOnCompletionListener { playing = false }
            clip.setOnErrorListener { _, _, _ ->
                failed = true
                true
            }
            clip.prepareAsync()
            awaitCancellation()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: CodeFailure) {
            preparing = error.status == 409
            failed = true
        } catch (_: Exception) {
            failed = true
        } finally {
            current = null
            player?.release()
            memory?.close()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        if (playing) {
            runCatching { current?.pause() }
            playing = false
        }
    }
    val clip = current
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            preparing -> Text("This file is still being prepared. Try again in a moment.")
            failed -> Text("Couldn’t play this file. Check the format or open it again.")
            clip == null -> CircularProgressIndicator()
            else -> {
                if (file.kind == "video") {
                    Box(Modifier.fillMaxWidth().heightIn(max = 320.dp), contentAlignment = Alignment.Center) {
                        AndroidView(
                            factory = { context ->
                                SurfaceView(context).apply {
                                    holder.addCallback(
                                        object : SurfaceHolder.Callback {
                                            override fun surfaceCreated(holder: SurfaceHolder) {
                                                if (current === clip) clip.setDisplay(holder)
                                            }

                                            override fun surfaceChanged(
                                                holder: SurfaceHolder,
                                                format: Int,
                                                width: Int,
                                                height: Int,
                                            ) = Unit

                                            override fun surfaceDestroyed(holder: SurfaceHolder) {
                                                if (current === clip) clip.setDisplay(null)
                                            }
                                        },
                                    )
                                }
                            },
                            modifier = Modifier.aspectRatio(ratio),
                        )
                    }
                }
                FilledIconButton(onClick = {
                    try {
                        if (playing) clip.pause() else clip.start()
                        playing = !playing
                    } catch (_: IllegalStateException) {
                        failed = true
                    }
                }) {
                    if (playing) Icon(Icons.Filled.Pause, "Pause") else Icon(Icons.Filled.PlayArrow, "Play")
                }
            }
        }
    }
}
