package com.gaiaframework.code.android.editor

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeFile
import com.gaiaframework.code.FilePatch
import com.gaiaframework.code.PatchLine
import com.gaiaframework.code.android.core.data.network.HttpConnections
import com.gaiaframework.code.android.core.designsystem.AppTheme
import com.gaiaframework.code.android.core.model.Source
import com.gaiaframework.code.android.feature.editor.files.Files
import com.gaiaframework.code.android.feature.review.diff.PatchView
import com.gaiaframework.code.android.feature.session.WorkbenchState
import com.gaiaframework.code.android.feature.session.WorkbenchViewModel
import com.gaiaframework.code.android.fixtures.TestClipboard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class CopyPathUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val clipboard = TestClipboard()
    private val path = "src/A+B/Été #12.kt"

    @Test
    fun copyPathAndPageKeepTheUnsavedBufferSeparate() {
        val model = WorkbenchViewModel(HttpConnections)
        val source = "fun greeting() = \"Welcome\""
        val ui = WorkbenchState(opened = Source(path, "", "b15e0f"), buffer = source)

        compose.setContent {
            CompositionLocalProvider(LocalClipboard provides clipboard) {
                AppTheme(dark = false) {
                    Column(Modifier.padding(12.dp)) { Files(ui, model.editor) }
                }
            }
        }

        compose.onNodeWithText("$path •").assertExists()
        capture("file-toolbar")
        copy("Copy path", path)
        capture("file-path")
        copy("Copy page", source)
        compose.onNodeWithText("$path •").assertExists()
    }

    @Test
    fun renamedFileCopiesItsDestinationEvenWhenFolded() {
        val patch =
            FilePatch(
                CodeFile(path, "R", previous = "src/Old.kt"),
                path,
                listOf(PatchLine("@@ -1 +1 @@"), PatchLine("-old", 1), PatchLine("+new", new = 1)),
            )

        compose.setContent {
            CompositionLocalProvider(LocalClipboard provides clipboard) {
                AppTheme(dark = true) {
                    Column(Modifier.padding(12.dp)) { PatchView(patch) }
                }
            }
        }

        copy("Copy path", path)
        compose.onNodeWithText("+new", substring = true).assertIsDisplayed()
        capture("renamed-path")

        compose.onNodeWithContentDescription("Fold file").performClick()
        copy("Copy path", path)
        compose.onNodeWithContentDescription("Expand file").assertIsDisplayed()
    }

    @Test
    fun noCopyActionForUnidentifiedPatchHeaders() {
        compose.setContent {
            AppTheme { PatchView(FilePatch(null, "diff --git a/src/Old.kt b/$path", emptyList())) }
        }

        compose.onNodeWithContentDescription("Copy path").assertDoesNotExist()
    }

    private fun copy(
        label: String,
        expected: String,
    ) {
        val count = clipboard.entries.size
        compose
            .onNodeWithContentDescription(label)
            .assertIsDisplayed()
            .assertTouchHeightIsEqualTo(48.dp)
            .assertTouchWidthIsEqualTo(48.dp)
            .performClick()

        compose.runOnIdle {
            assertEquals(count + 1, clipboard.entries.size)
            val clip = clipboard.entries.last().clipData
            assertEquals(expected, clip.getItemAt(0).text.toString())
            assertTrue(clip.description.extras.getBoolean("android.content.extra.IS_SENSITIVE"))
        }
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("codeScreenshots") != "true") return

        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        try {
            File(compose.activity.cacheDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }
}
