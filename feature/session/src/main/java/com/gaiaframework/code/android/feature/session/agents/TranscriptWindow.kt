package com.gaiaframework.code.android.feature.session.agents

import com.gaiaframework.code.agents.AgentTranscript

private const val MAX_PAGES = 4

enum class TranscriptRequest { LATEST, EARLIER, NEWER }

/** Only recent pages stay resident. A small cursor stack allows a return to every evicted page. */
internal class TranscriptWindow private constructor(
    private val pages: List<Page>,
    private val newer: List<String?>,
) {
    constructor() : this(emptyList(), emptyList())

    private class Page(
        val cursor: String?,
        val transcript: AgentTranscript,
    )

    val messages =
        pages
            .asReversed()
            .flatMap { it.transcript.messages }
            .associateBy { it.id }
            .values
            .toList()

    val loaded get() = pages.isNotEmpty()
    val hasEarlier get() = pages.lastOrNull()?.transcript?.before != null
    val hasNewer get() = newer.isNotEmpty()
    val following get() = pages.size <= 1 && !hasNewer

    fun cursor(request: TranscriptRequest): String? =
        when (request) {
            TranscriptRequest.LATEST -> null
            TranscriptRequest.EARLIER -> requireNotNull(pages.lastOrNull()?.transcript?.before)
            TranscriptRequest.NEWER -> newer.last()
        }

    fun withPage(
        request: TranscriptRequest,
        transcript: AgentTranscript,
    ): TranscriptWindow {
        val page = Page(cursor(request), transcript)
        return when (request) {
            TranscriptRequest.LATEST -> TranscriptWindow(listOf(page), emptyList())
            TranscriptRequest.EARLIER -> {
                require(transcript.before == null || pages.none { it.cursor == transcript.before } && transcript.before !in newer)
                val evicted = if (pages.size == MAX_PAGES) newer + pages.first().cursor else newer
                TranscriptWindow((pages + page).takeLast(MAX_PAGES), evicted)
            }
            TranscriptRequest.NEWER -> {
                // A moving head can invalidate the seam. Re-anchor there rather than showing a gap.
                val next = if (transcript.before == pages.first().cursor) (listOf(page) + pages).take(MAX_PAGES) else listOf(page)
                TranscriptWindow(next, newer.dropLast(1))
            }
        }
    }
}
