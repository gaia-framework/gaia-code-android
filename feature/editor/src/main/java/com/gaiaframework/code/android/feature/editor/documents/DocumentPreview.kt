package com.gaiaframework.code.android.feature.editor.documents

import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gaiaframework.code.android.core.designsystem.Caption
import com.gaiaframework.code.android.feature.session.editor.EditorActions
import com.gaiaframework.code.android.feature.session.editor.ReadingPosition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

// Chromium may not deliver the next visual frame if the preview closes while loading.
// Its pending callback must not hold the page, its WebView or the hosting activity.
private class RestorePreviewScroll(
    view: WebView,
    private val y: Int,
) : WebView.VisualStateCallback() {
    private val target = WeakReference(view)

    override fun onComplete(requestId: Long) {
        val view = target.get() ?: return
        if (view.isAttachedToWindow) view.scrollTo(0, y)
    }
}

// Own only this document. Pausing WebView's global timers would affect other windows.
private class PreviewResources(
    private val owner: LifecycleOwner,
) : DefaultLifecycleObserver {
    private var web: WebView? = null
    var pendingLayout: View.OnLayoutChangeListener? = null
    var lastVisibleY: Int? = null

    fun attach(view: WebView) {
        web = view
        owner.lifecycle.addObserver(this)
    }

    override fun onResume(owner: LifecycleOwner) {
        web?.onResume()
    }

    override fun onPause(owner: LifecycleOwner) {
        web?.onPause()
    }

    fun release(host: FrameLayout) {
        val view = web ?: return
        owner.lifecycle.removeObserver(this)
        web = null
        pendingLayout?.let(view::removeOnLayoutChangeListener)
        pendingLayout = null
        view.setOnScrollChangeListener(null)
        view.setDownloadListener(null)
        // The client closes over the page and file navigation handler. Release those even if
        // Chromium is still retiring the renderer or the page never received its first layout.
        view.webViewClient = WebViewClient()
        view.stopLoading()
        // A retired Compose layout can retain its interop holder after rotation. Keep
        // just an empty host there and detach the WebView before destroying it.
        host.removeView(view)
        view.destroy()
    }
}

@Composable
internal fun DocumentPreview(
    path: String,
    text: String,
    type: DocumentType,
    model: EditorActions,
    taskId: String?,
    position: ReadingPosition?,
    canRun: Boolean,
) {
    val surface = MaterialTheme.colorScheme.surface
    val dark = surface.luminance() < 0.5f
    val owner = LocalLifecycleOwner.current
    key(taskId, path, text, dark, owner) {
        var error by remember { mutableStateOf(false) }
        val page by produceState<RenderedPage?>(null) {
            try {
                val document = withContext(Dispatchers.Default) { parseDocument(type, path, text) }
                value = document.render(type, dark, model::stylesheet)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
            }
        }
        val ready = page
        Column(Modifier.fillMaxSize()) {
            when {
                error -> Text("This preview is unavailable. Open Source to read the file.")
                ready == null -> LinearProgressIndicator()
                else -> {
                    if (ready.partial) Caption("Some styles were unavailable in this checkout.")
                    if (ready.needsScript) {
                        Caption(
                            if (canRun) {
                                "This page may need JavaScript. Choose Run app (▶) for an isolated session."
                            } else {
                                "This page may need JavaScript. This host only offers a static preview."
                            },
                        )
                    }
                    val resources = remember { PreviewResources(owner) }
                    AndroidView(
                        factory = { context ->
                            val web =
                                WebView(context).apply {
                                    // A wrap-content WebView has no initial viewport for CSS vh units.
                                    layoutParams =
                                        ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                        )
                                    setBackgroundColor(surface.toArgb())
                                    setOnScrollChangeListener { view, _, y, _, _ ->
                                        if (view.isAttachedToWindow && view.height > 0) resources.lastVisibleY = y
                                    }
                                    resources.attach(this)
                                    displayDocument(ready, position, resources) { link ->
                                        model.openDocument(link.path, link.section)
                                    }
                                }
                            FrameLayout(context).apply { addView(web) }
                        },
                        modifier = Modifier.fillMaxSize(),
                        onRelease = {
                            resources.release(it)
                            resources.lastVisibleY?.let { y -> model.rememberScroll(taskId, path, y) }
                        },
                    )
                }
            }
        }
    }
}

/** A static, in-memory page. Even a subresource that survives sanitizing and CSP never reaches the network. */
@Suppress("DEPRECATION")
private fun WebView.displayDocument(
    page: RenderedPage,
    position: ReadingPosition?,
    resources: PreviewResources,
    open: (DocumentLink) -> Unit,
) {
    settings.apply {
        javaScriptEnabled = false
        domStorageEnabled = false
        databaseEnabled = false
        allowContentAccess = false
        allowFileAccess = false
        allowFileAccessFromFileURLs = false
        allowUniversalAccessFromFileURLs = false
        blockNetworkLoads = true
        loadsImagesAutomatically = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        cacheMode = WebSettings.LOAD_NO_CACHE
        setGeolocationEnabled(false)
        builtInZoomControls = true
        displayZoomControls = false
    }
    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    isSaveEnabled = false
    setDownloadListener { _, _, _, _, _ -> }
    webViewClient =
        object : WebViewClient() {
            private var initial = true

            override fun onPageFinished(
                view: WebView,
                url: String,
            ) {
                if (!initial || position == null) return
                initial = false
                if (position.scrollY > 0) {
                    view.postVisualStateCallback(0, RestorePreviewScroll(view, position.scrollY))
                }
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                if (!request.isForMainFrame) return true
                val url = request.url.toString()
                if (url.startsWith(PREVIEW_ROOT + "#")) return false
                if (request.hasGesture()) page.links[url]?.let(open)
                return true
            }

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse {
                val base = request.url.toString().substringBefore('#')
                if (request.isForMainFrame && base == PREVIEW_ROOT) {
                    return WebResourceResponse("text/html", "UTF-8", page.html.byteInputStream())
                }
                return WebResourceResponse("text/plain", "UTF-8", 403, "Offline preview", emptyMap(), null)
            }
        }
    // Deliver a real document URL so Chromium applies the fragment during its first layout.
    // shouldInterceptRequest serves only this WebView's in-memory page and never delegates.
    val suffix = position?.section?.let { "#" + Uri.encode(it) }.orEmpty()
    val destination = PREVIEW_ROOT + suffix
    addOnLayoutChangeListener(
        object : View.OnLayoutChangeListener {
            override fun onLayoutChange(
                view: View,
                left: Int,
                top: Int,
                right: Int,
                bottom: Int,
                oldLeft: Int,
                oldTop: Int,
                oldRight: Int,
                oldBottom: Int,
            ) {
                if (right <= left || bottom <= top) return
                view.removeOnLayoutChangeListener(this)
                resources.pendingLayout = null
                loadUrl(destination)
            }
        }.also { resources.pendingLayout = it },
    )
}
