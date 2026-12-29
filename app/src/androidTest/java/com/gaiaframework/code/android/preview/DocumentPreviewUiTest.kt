package com.gaiaframework.code.android.preview

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.android.BuildConfig
import com.gaiaframework.code.android.core.data.network.CodeHttp
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.data.network.HttpWorkspace
import com.gaiaframework.code.android.core.data.network.endpoint
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.feature.workbench.Workbench
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DocumentPreviewUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val model = WorkbenchViewModel(HttpConnections)
    private val markdown =
        """
        # Release notes

        A focused review of the **workspace** update.

        ## Verification

        | Check | Status |
        | --- | --- |
        | Build | Passed |
        | Unit tests | Passed |

        > The release branch is ready for review.

        [Open the launch page](index.html)
        """.trimIndent()
    private val html =
        """
        <link rel="stylesheet" href="theme.css">
        <main>
          <small>GAIA CODE</small>
          <h1>Ready for review</h1>
          <p>Everything is in place for this release.</p>
          <section><strong>25</strong> scenarios passed</section>
          <a href="README.md">Release notes</a>
        </main>
        """.trimIndent()
    private val css =
        """
        body { margin: 0; background: #eff4ff; color: #192b4a; }
        main { margin: 1rem; padding: 1.5rem; background: #fff; border-radius: 18px; }
        small { font-weight: 700; letter-spacing: .12em; color: #305ca4; }
        h1 { font-size: 1.85rem; line-height: 1.15; }
        section { padding: 14px; margin: 20px 0; border-radius: 14px; background: #d7f6e9; color: #164d40; }
        strong { font-size: 1.65rem; }
        a { color: #305ca4; }
        """.trimIndent()
    private val sources = mapOf("README.md" to markdown, "index.html" to html, "theme.css" to css)
    private val references =
        mapOf(
            "references.html" to
                """<section style="height:230vh">Contents</section><main id="release" style="min-height:150vh">
                   <a href="sections.md#details">Back to details</a></main>""",
            "sections.md" to "# Quick navigation\n\n" + "Review section\n\n".repeat(65) + "## Details\n\n" + "Details\n\n".repeat(67),
        )
    private val guides = (1..12).map { "guide-$it.md" }
    private val reads = mutableListOf<String>()

    private fun start(multiple: Boolean = false) {
        val access = """{"version":1,"enabled":true,"interactive":true,"canReview":true,
            "targets":[{"id":"t","name":"Lab","branch":"topic","host":"Lab","interactive":true}]}"""
        val task = """{"id":"a","title":"Review release notes","targetId":"t","repository":"App","branch":"gaia/a","host":"Lab",
            "model":"m","state":"review","version":4,"updatedAt":"now","commitSha":"head","commitRevision":"tree",
            "review":{"revision":"tree","base":"base","diff":"patch"}}"""
        val fixture =
            HttpWorkspace { path, body ->
                check(body == null)
                when {
                    path == "code/capabilities" -> CodeReply(200, access)
                    path == "code/sessions" -> CodeReply(200, """{"sessions":[$task]}""")
                    path == "code/sessions/a" -> CodeReply(200, task)
                    path.startsWith("code/sessions/a/tree?") ->
                        CodeReply(200, """{"files":["README.md","index.html","theme.css","references.html","sections.md"]}""")
                    path.startsWith("code/sessions/a/file?path=") -> {
                        val file = path.substringAfter("path=")
                        reads.add(file)
                        val data =
                            JSONObject()
                                .put(
                                    "content",
                                    sources[file] ?: references.getValue(file),
                                ).put("revision", "blob")
                                .put("path", file)
                        CodeReply(200, data.toString())
                    }
                    else -> error(path)
                }
            }
        val port = InstrumentationRegistry.getArguments().getString("previewPort")?.toIntOrNull()
        if (port == null) {
            runBlocking { model.pairing.signIn(fixture, "local", "a") }
        } else {
            startPhysical(port, multiple)
        }
        compose.setContent {
            val state = model.state.collectAsState().value
            AppTheme { Workbench(state, model) {} }
        }
        compose.onNodeWithText("Files").performClick()
        compose.waitUntil(15_000) { "README.md" in model.state.value.files }
    }

    /** Only the isolated multi-file lab can save its two synthetic guides. */
    private fun startPhysical(
        port: Int,
        multiple: Boolean,
    ) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "com.gaiaframework.code.android.qa.pass24" && BuildConfig.DEBUG)
        val file = File(context.cacheDir, "document-lab")
        val input =
            try {
                JSONObject(file.readText())
            } finally {
                file.delete()
            }
        val root = endpoint("http://127.0.0.1:$port")
        val connection = CodeHttp(root, input.getString("token"))
        val session = input.getString("id")
        val host =
            HttpWorkspace { path, body ->
                if (body != null) {
                    check(multiple && input.optBoolean("saveGuides") && path == "code/sessions/$session/file")
                    val request = JSONObject(body)
                    val guide = request.getString("path")
                    check(guide == guides.first() || guide == guides.last())
                    check(request.getString("content") == editedGuide(guide))
                }
                if ("/file?path=" in path) {
                    val name = path.substringAfter("/file?path=")
                    check(name in sources || name in references || multiple && name in guides)
                    reads.add(name)
                }
                connection.exchange(path, body)
            }
        runBlocking { model.pairing.signIn(host, root.toString(), session) }
    }

    private fun browser(view: View): WebView? {
        if (view is WebView) return view
        if (view !is ViewGroup) return null
        return (0 until view.childCount).firstNotNullOfOrNull { browser(view.getChildAt(it)) }
    }

    private var previousPage: WebView? = null

    private fun awaitPage() {
        // A paired read can publish its new path before Compose replaces the old AndroidView.
        compose.waitUntil(15_000) {
            compose.runOnUiThread {
                val page = browser(compose.activity.window.decorView)
                page != null &&
                    page !== previousPage &&
                    page.progress == 100 &&
                    page.contentHeight > 0 &&
                    page.title == "GAIA document"
            }
        }
        compose.runOnUiThread {
            val web = checkNotNull(browser(compose.activity.window.decorView))
            previousPage = web
            assertFalse(web.settings.javaScriptEnabled)
            assertFalse(web.settings.allowFileAccess)
            assertFalse(web.settings.allowContentAccess)
            assertTrue(web.settings.blockNetworkLoads)
        }
    }

    /** Capture only the fixture activity, never another app or the physical device screen. */
    private fun capture(name: String) {
        val runner = InstrumentationRegistry.getInstrumentation()
        if (InstrumentationRegistry.getArguments().getString("pageShots") != "true") return
        compose.waitForIdle()
        android.os.SystemClock.sleep(450)
        if (name == "android-picker") {
            val dialog = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
            File(runner.targetContext.cacheDir, "$name.png").outputStream().use { dialog.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return
        }
        val window = compose.activity.window
        val root = window.decorView
        val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val ready = CountDownLatch(1)
        try {
            var copied = false
            PixelCopy.request(
                window,
                image,
                { result ->
                    copied = result == PixelCopy.SUCCESS
                    ready.countDown()
                },
                Handler(Looper.getMainLooper()),
            )
            check(ready.await(5, TimeUnit.SECONDS))
            // Test-only software surfaces can have no queued frame for PixelCopy.
            // Capture the Compose root only, so the surrounding workspace is preserved.
            val result = if (copied) image else compose.onRoot().captureToImage().asAndroidBitmap()
            File(runner.targetContext.cacheDir, "$name.png").outputStream().use { result.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            image.recycle()
        }
    }

    @Test fun previewReflectsUnsavedSourceAndRetainsDraftAcrossFiles() {
        start()
        compose.onNodeWithText("README.md").performClick()
        awaitPage()
        capture("android-markdown")
        val expand = compose.onAllNodes(hasContentDescription("Expand workspace"))
        if (expand.fetchSemanticsNodes().isNotEmpty()) expand[0].performClick()
        compose.onNodeWithText("Source").performClick()
        capture("android-source")
        val draft = "# Unsaved change\n\n" + model.state.value.buffer
        compose.onNode(hasSetTextAction() and hasText(model.state.value.buffer)).performTextReplacement(draft)
        compose.onNodeWithText("Preview").performClick()
        awaitPage()
        val browse = compose.onAllNodes(hasContentDescription("Browse files"))
        if (browse.fetchSemanticsNodes().isNotEmpty()) {
            browse[0].performClick()
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("index.html"))
        }
        compose.onNodeWithText("index.html").performClick()
        compose.waitUntil(15_000) {
            model.state.value.opened
                ?.path == "index.html" &&
                !model.state.value.busy
        }
        awaitPage()
        capture("android-html")
        assertTrue(reads.contains("theme.css"))
        compose.onAllNodesWithText("• README.md")[0].performClick()
        assertEquals(draft, model.state.value.buffer)
        assertTrue(model.state.value.dirty)
        assertEquals(listOf("README.md", "index.html", "theme.css"), reads)
    }

    private fun waitForScroll(test: (WebView) -> Boolean) {
        compose.waitUntil(10_000) {
            compose.runOnUiThread {
                browser(compose.activity.window.decorView)?.let(test) == true
            }
        }
    }

    /** Dispatch inside the fixture WebView only. The first visible line is a link in both fixtures. */
    private fun tapFirstLine() {
        compose.runOnUiThread {
            val web = checkNotNull(browser(compose.activity.window.decorView))
            val density = web.resources.displayMetrics.density
            val now = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, 44f * density, 27f * density, 0)
                web.dispatchTouchEvent(event)
                event.recycle()
            }
        }
    }

    @Test fun linksReachSectionsAndKeepDraftAcrossDocuments() {
        start()
        compose.onNodeWithText("README.md").performClick()
        awaitPage()
        compose.onNodeWithText("Source").performClick()
        val draft = "[Site design](references.html#release)\n\n# Unsaved review"
        compose.onNode(hasSetTextAction() and hasText(model.state.value.buffer)).performTextReplacement(draft)
        compose.onNodeWithText("Preview").performClick()
        awaitPage()
        tapFirstLine()
        compose.waitUntil(15_000) {
            model.state.value.opened
                ?.path == "references.html"
        }
        awaitPage()
        waitForScroll { it.scrollY > it.height }
        capture("android-html-anchor")
        tapFirstLine()
        compose.waitUntil(15_000) {
            model.state.value.opened
                ?.path == "sections.md"
        }
        awaitPage()
        waitForScroll { it.scrollY > it.height }
        capture("android-markdown-anchor")
        // Move away from the fragment to prove we restore an offset, not just the original anchor.
        compose.runOnUiThread {
            checkNotNull(browser(compose.activity.window.decorView)).scrollTo(0, 700)
        }
        waitForScroll { it.scrollY in 698..702 }
        compose.onNodeWithText("Source").performClick()
        compose.onNodeWithText("Preview").performClick()
        awaitPage()
        waitForScroll { it.scrollY in 698..702 }
        compose.onNodeWithText("• README.md").performClick()
        assertEquals(draft, model.state.value.buffer)
        assertTrue(model.state.value.activeDirty)
    }

    @Test fun longDocumentSupportsInPageLinksAndRepeatedHeadings() {
        start()
        compose.onNodeWithText("README.md").performClick()
        awaitPage()
        val source =
            "[Last section](#release-1199)\n\n" +
                ("## Release\n\n" + "Read **documentation** and check the release. ".repeat(3) + "\n\n").repeat(1200)
        assertTrue(source.length > 170_000)
        val started = SystemClock.elapsedRealtime()
        compose.runOnUiThread { model.editor.edit(source) }
        compose.waitUntil(15_000) { model.state.value.activeDirty }
        compose.runOnUiThread { model.editor.preview(true) }
        awaitPage()
        waitForScroll { it.contentHeight > 100_000 }
        tapFirstLine()
        waitForScroll { it.scrollY > 100_000 }
        val elapsed = SystemClock.elapsedRealtime() - started
        android.util.Log.i("GaiaDocumentTest", "Rendered and navigated ${source.length} characters in $elapsed ms")
        capture("android-long")
    }

    private fun editedGuide(path: String) = "# Edited $path\n\n**Unsaved review**\n\n- [x] Preview\n- [ ] Publish\n"

    @Test fun multipleEditableTabsAndIndependentSaves() {
        val live = InstrumentationRegistry.getArguments().getString("previewPort") != null
        start(multiple = true)
        val files = if (live) guides else listOf("README.md", "index.html")
        for (path in files) {
            compose.runOnUiThread { model.editor.open(path) }
            compose.waitUntil(12_000) {
                model.state.value.opened
                    ?.path == path &&
                    !model.state.value.busy
            }
            compose.onNodeWithText("Source").performClick()
            compose.onNode(hasSetTextAction() and hasText(model.state.value.buffer)).performTextReplacement(editedGuide(path))
        }
        assertEquals(files, model.state.value.recentFiles)
        assertTrue(files.all { model.state.value.modified(it) })
        compose.onNodeWithContentDescription("Open files").performClick()
        compose.onNodeWithText("Filter open files").performTextReplacement(files.first().substringBeforeLast('.') + ".")
        capture("android-picker")
        compose.onNodeWithText(files.first()).performClick()
        compose.waitUntil(5_000) {
            model.state.value.opened
                ?.path == files.first()
        }
        assertEquals(editedGuide(files.first()), model.state.value.buffer)
        compose.onNodeWithText("Preview").performClick()
        awaitPage()
        capture("android-edited")
        if (live) {
            compose.onNodeWithText("Save").performClick()
            compose.waitUntil(15_000) {
                model.state.value.opened
                    ?.path == files.last() &&
                    !model.state.value.busy
            }
            assertTrue(model.state.value.canSaveFile)
            assertEquals(editedGuide(files.last()), model.state.value.buffer)
            compose.onNodeWithText("Save").performClick()
            compose.waitUntil(15_000) {
                model.state.value.opened
                    ?.path == files[files.lastIndex - 1] &&
                    !model.state.value.busy
            }
            assertEquals(10, files.count { model.state.value.modified(it) })
            assertEquals(files, model.state.value.recentFiles)
            capture("android-sibling")
        }
    }
}
