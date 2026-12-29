package com.gaiaframework.code.android.fixtures

import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard

/** Exercise real Compose clipboard requests without touching the user's clipboard. */
internal class TestClipboard : Clipboard {
    val entries = mutableListOf<ClipEntry>()

    override suspend fun getClipEntry() = entries.lastOrNull()

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        entries.add(requireNotNull(clipEntry))
    }
}
