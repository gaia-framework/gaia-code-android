package com.gaiaframework.code.android.fixtures

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.android.BuildConfig

/** Capture the synthetic Compose window only. Never take a device screenshot on someone's phone. */
internal fun SemanticsNodeInteractionsProvider.captureQaWindow(): Bitmap {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    check(BuildConfig.DEBUG && context.packageName == "com.gaiaframework.code.android.qa.pass24")
    SystemClock.sleep(300)
    val dialogs = onAllNodes(isDialog())
    val window = if (dialogs.fetchSemanticsNodes().isEmpty()) onAllNodes(isRoot()).onLast() else dialogs.onLast()
    return window.captureToImage().asAndroidBitmap()
}
