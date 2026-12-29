package com.gaiaframework.code.android.fixtures

import java.io.Closeable
import java.io.File
import java.nio.file.Files

/** Delete this one-use fixture even on failure. Keep a failed read as the primary exception. */
internal inline fun <T> File.useFixture(block: (File) -> T): T {
    val cleanup = Closeable { Files.deleteIfExists(toPath()) }
    return cleanup.use { block(this) }
}
