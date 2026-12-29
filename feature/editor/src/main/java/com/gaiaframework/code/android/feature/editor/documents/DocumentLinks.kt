package com.gaiaframework.code.android.feature.editor.documents

import org.jsoup.nodes.Document
import java.net.URI

internal data class DocumentLink(
    val path: String,
    val section: String?,
)

private val punctuation = Regex("""[^\p{L}\p{N}\p{M}\p{Pc}\s-]""")
private val spaces = Regex("""\s+""")

/** Preserve author IDs and make repeated Markdown headings individually addressable. */
internal fun Document.indexHeadings() {
    val used = select("[id]").mapTo(mutableSetOf()) { it.id() }
    val counters = mutableMapOf<String, Int>()
    for (heading in select("h1,h2,h3,h4,h5,h6")) {
        if (heading.id().isNotEmpty()) continue
        val base =
            heading
                .text()
                .lowercase()
                .replace(punctuation, "")
                .trim()
                .replace(spaces, "-")
                .ifEmpty { "section" }
        var index = counters[base] ?: 0
        var id = if (index == 0) base else "$base-$index"
        while (!used.add(id)) {
            index++
            id = "$base-$index"
        }
        heading.attr("id", id)
        counters[base] = index + 1
    }
}

/** The browser sees only fragment references and opaque, per-document link indexes. */
internal fun Document.rewriteLinks(path: String): Map<String, DocumentLink> {
    val links = mutableMapOf<String, DocumentLink>()
    for (element in select("a[data-local-link]")) {
        val href = element.attr("data-local-link").trim()
        element.removeAttr("data-local-link")
        if (href.isEmpty() || href.length > 2048) continue
        val samePage = href.startsWith('#')
        val target = if (samePage) path else relativeFile(path, href) ?: continue
        val section =
            if ('#' in href) {
                runCatching { URI(href.replace(" ", "%20")).fragment }
                    .getOrNull()
                    ?.takeUnless { it.any(Char::isISOControl) || ":~:" in it }
            } else {
                null
            }
        if (target == path) {
            if (section != null) element.attr("href", URI(null, null, section).toASCIIString())
        } else {
            val key = PREVIEW_ROOT + "document/" + links.size
            links[key] = DocumentLink(target, section)
            element.attr("href", key)
        }
    }
    return links
}
