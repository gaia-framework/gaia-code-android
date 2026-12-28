package com.gaiaframework.code.android.preview

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Debug
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.BuildConfig
import com.gaiaframework.code.android.MainActivity
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.designsystem.loadCapture
import com.gaiaframework.code.android.feature.session.Panel
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.ref.WeakReference

/** Isolated QA build only. Device-wide orientation, caches and other apps are never changed. */
class ViewerLifecycleUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val report get() = File(context.cacheDir, "viewer-memory.csv")
    private val pages = mutableListOf<WeakReference<WebView>>()
    private val hosts = mutableListOf<WeakReference<MainActivity>>()
    private val callbacks = mutableListOf<WeakReference<WebViewClient>>()
    private val frames = mutableListOf<WeakReference<Bitmap>>()
    private lateinit var model: WorkbenchViewModel
    private val ui get() = model.state.value

    private fun viewModel() = compose.runOnUiThread { ViewModelProvider(compose.activity)[WorkbenchViewModel::class.java] }

    private fun fixture(): HttpWorkspace {
        val access = """{"version":1,"enabled":true,"interactive":true,"canReview":true,
            "targets":[{"id":"t","name":"Lab","branch":"topic","host":"Lab","interactive":true}]}"""
        val task = """{"id":"a","title":"Review release notes","targetId":"t","repository":"App","branch":"gaia/a","host":"Lab",
            "model":"m","state":"review","version":4,"updatedAt":"now","commitSha":"head","commitRevision":"tree",
            "review":{"revision":"tree","base":"base","diff":"patch"}}"""
        val sources =
            mapOf(
                "README.md" to "# Release notes\n\n" + "A short **Markdown** paragraph.\n\n".repeat(100),
                "index.html" to "<h1>Review</h1>" + "<p>A short HTML paragraph.</p>".repeat(100),
            )
        return HttpWorkspace { path, body ->
            check(body == null)
            when {
                path == "code/capabilities" -> CodeReply(200, access)
                path == "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                path == "code/sessions/a" -> CodeReply(200, task)
                path.startsWith("code/sessions/a/tree?") -> CodeReply(200, """{"files":["README.md","index.html"]}""")
                path.startsWith("code/sessions/a/file?path=") -> {
                    val file = path.substringAfter("path=")
                    val data = JSONObject().put("content", sources.getValue(file)).put("revision", "blob").put("path", file)
                    CodeReply(200, data.toString())
                }
                else -> error("Unexpected route in viewer lifecycle fixture")
            }
        }
    }

    private fun currentPage(view: View): WebView? {
        if (view is WebView) return view
        if (view !is ViewGroup) return null
        return (0 until view.childCount).firstNotNullOfOrNull { currentPage(view.getChildAt(it)) }
    }

    private fun awaitPage() {
        compose.waitUntil(10_000) {
            compose.runOnUiThread {
                val page = currentPage(compose.activity.window.decorView)
                page != null && page.progress == 100 && page.contentHeight > 0 && page.title == "GAIA document"
            }
        }
        compose.runOnUiThread {
            val page = checkNotNull(currentPage(compose.activity.window.decorView))
            if (pages.lastOrNull()?.get() !== page) {
                pages.add(WeakReference(page))
                callbacks.add(WeakReference(page.webViewClient))
                val host = compose.activity
                if (hosts.lastOrNull()?.get() !== host) hosts.add(WeakReference(host))
            }
        }
    }

    private fun rotate(
        request: Int,
        expected: Int,
    ) {
        compose.activityRule.scenario.onActivity { it.requestedOrientation = request }
        compose.waitUntil(10_000) {
            runCatching { compose.activity.resources.configuration.orientation == expected }.getOrDefault(false)
        }
        compose.waitForIdle()
        check(viewModel() === model)
        awaitPage()
    }

    private fun retiredPagesReachable() =
        pages.any { it.get() != null } || callbacks.any { it.get() != null } || frames.any { it.get() != null }

    private fun retiredHostCount() = hosts.count { it.get()?.isDestroyed == true }

    private fun sample(stage: String) {
        compose.waitForIdle()
        Runtime.getRuntime().gc()
        Runtime.getRuntime().runFinalization()
        Runtime.getRuntime().gc()
        val memory = Debug.MemoryInfo()
        Debug.getMemoryInfo(memory)
        val cache =
            context.cacheDir
                .walkTopDown()
                .filter { it.isFile && it != report }
                .sumOf { it.length() }
        report.appendText(
            listOf(
                stage,
                memory.totalPss,
                memory.getMemoryStat("summary.java-heap"),
                memory.getMemoryStat("summary.native-heap"),
                memory.getMemoryStat("summary.graphics"),
                cache,
                pages.size,
                pages.count { it.get() != null },
                callbacks.count { it.get() != null },
                frames.size,
                frames.count { it.get() != null },
                ui.recentFiles.size,
                ui.parked.size,
                ui.readingPositions.size,
                pages.mapIndexedNotNull { index, ref -> ref.get()?.let { index + 1 } }.joinToString("|"),
                hosts.size,
                retiredHostCount(),
            ).joinToString(",") + "\n",
        )
    }

    private fun jpeg(): String {
        val image = Bitmap.createBitmap(2048, 1024, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream()
        image.compress(Bitmap.CompressFormat.JPEG, 85, bytes)
        image.recycle()
        return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
    }

    private fun loadImages(encoded: String) =
        runBlocking {
            val small = checkNotNull(loadCapture(encoded, thumbnailHeight = 240)).asAndroidBitmap()
            val full = checkNotNull(loadCapture(encoded, IntSize(2048, 1024))).asAndroidBitmap()
            check(small.height == 256 && full.height == 1024)
            check(small.allocationByteCount * 16 <= full.allocationByteCount)
            check(loadCapture(encoded, IntSize(2048, 1023)) == null)
            frames.add(WeakReference(small))
            frames.add(WeakReference(full))
        }

    @Test fun reopenPreviewsRotateAndResumeWithoutLosingDraftOrRetainingClosedFiles() {
        assumeTrue(context.packageName == "com.gaiaframework.code.android.qa.pass24" && BuildConfig.DEBUG)
        compose.waitForIdle()
        model = viewModel()
        runBlocking { model.pairing.signIn(fixture(), "local", "a") }
        compose.runOnUiThread { model.editor.panel(Panel.FILES) }
        compose.waitUntil(10_000) { ui.files.isNotEmpty() && !ui.busy }
        report.writeText(
            "stage,pssKiB,javaKiB,nativeKiB,graphicsKiB,cacheBytes,pages,reachablePages,reachableCallbacks," +
                "images,reachableImages,tabs,parked,positions,reachablePageNumbers,hosts,retiredHosts\n",
        )
        sample("initial")
        val encoded = jpeg()
        repeat(12) { index ->
            val path = if (index % 2 == 0) "README.md" else "index.html"
            compose.runOnUiThread { model.editor.open(path) }
            awaitPage()
            val original = ui.buffer
            if (index == 1) {
                val draft = "$original<p>Unsaved local note</p>"
                compose.runOnUiThread {
                    model.editor.preview(false)
                    model.editor.edit(draft)
                }
                compose.waitForIdle()
                compose.runOnUiThread { model.editor.preview(true) }
                awaitPage()
                repeat(3) {
                    rotate(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)
                    rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
                }
                compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
                compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
                awaitPage()
                check(ui.buffer == draft && ui.activeDirty)
                sample("resumed")
                compose.runOnUiThread { model.editor.edit(original) }
            }
            compose.runOnUiThread { model.editor.open(null) }
            compose.waitUntil(10_000) { ui.opened == null && !ui.busy }
            compose.waitForIdle()
            compose.runOnUiThread {
                check(currentPage(compose.activity.window.decorView) == null)
                check(pages.none { it.get()?.isAttachedToWindow == true })
            }
            check(ui.recentFiles.isEmpty() && !ui.dirty && ui.previewModes.isEmpty() && ui.readingPositions.isEmpty())
            loadImages(encoded)
            if (index in setOf(1, 5, 11)) sample("closed-${index + 1}")
        }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        sample("background")
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        sample("returned")
        // Give Chromium and the view hierarchy time to retire any pending frame callbacks.
        // Poll weak references outside the collector's stack so the test cannot keep a page alive.
        for (delay in listOf(500L, 1500L, 3000L)) {
            if (!retiredPagesReachable() && retiredHostCount() == 0) break
            Thread.sleep(delay)
            sample("idle-after-${delay}ms")
        }
        // Recreate an empty host separately from tab changes to distinguish a retired
        // orientation's window from a preview still owned by the retained view model.
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
        check(viewModel() === model)
        sample("recreated-empty")
        compose.runOnUiThread {
            check(currentPage(compose.activity.window.decorView) == null)
            check(pages.none { it.get()?.isAttachedToWindow == true })
        }
        check(ui.recentFiles.isEmpty() && ui.parked.isEmpty() && ui.readingPositions.isEmpty())
        check(!retiredPagesReachable()) { "A closed preview, navigation callback or capture survived recreation" }
        // Chromium 101–105's AwWindowCoverageTracker checks the list before removing
        // the final entry. It retains the DecorView even when no previews survive.
        // Track this separately from the strict all-engine preview assertions above.
        val engine =
            WebView
                .getCurrentWebViewPackage()
                ?.versionName
                ?.substringBefore('.')
                ?.toIntOrNull()
        if (engine == null || engine !in 101..105) {
            check(retiredHostCount() == 0) { "A retired preview activity survived rotation and host recreation" }
        }
    }
}
