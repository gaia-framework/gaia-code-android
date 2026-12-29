package com.gaiaframework.code.android.fixtures

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class FixtureFilesTest {
    private val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

    @Test fun removesOneUseFilesAfterSuccessAndFailure() {
        val file = File.createTempFile("fixture-", ".tmp", cache)
        file.writeText("synthetic")
        assertEquals("synthetic", file.useFixture { it.readText() })
        assertFalse(file.exists())

        file.writeText("invalid")
        assertThrows(IllegalStateException::class.java) { file.useFixture { error("Invalid fixture") } }
        assertFalse(file.exists())
    }

    @Test fun cleanupReportsFailureWithoutMaskingTheOriginalError() {
        val directory = Files.createTempDirectory(cache.toPath(), "fixture-").toFile()
        val child = File.createTempFile("child-", ".tmp", directory)
        try {
            // Non-empty directories cannot be removed by a single-file delete.
            assertThrows(IOException::class.java) { directory.useFixture {} }
            val failure = IllegalStateException("Invalid fixture")
            val thrown = assertThrows(IllegalStateException::class.java) { directory.useFixture { throw failure } }
            assertSame(failure, thrown)
            assertTrue(thrown.suppressed.single() is IOException)
        } finally {
            Files.deleteIfExists(child.toPath())
            Files.deleteIfExists(directory.toPath())
        }
    }
}
