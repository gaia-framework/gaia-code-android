package com.gaiaframework.code.android.feature.tasks.agents

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPreviewTest {
    @Test
    fun compressedTaskUpdatesDoNotRepeatTheFullTranscript() {
        val reply = "Created file: times.md\n\nContent written: Noon\nNo other files changed."

        assertTrue(matchesAgentPreview(reply, "Created file: times.md · Content written: Noon No other files changed."))
        assertTrue(matchesAgentPreview(reply, "Created file: times.md · Content writ…"))
        assertTrue(matchesAgentPreview(reply, "Created file: times.md..."))
    }

    @Test
    fun distinctSummariesAndPartialMatchesArePreserved() {
        assertFalse(matchesAgentPreview("No tests failed", "tests failed"))
        assertFalse(matchesAgentPreview("2 · 3", "2 3"))
        assertFalse(matchesAgentPreview("Changed files", "…"))
    }
}
