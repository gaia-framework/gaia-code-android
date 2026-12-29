package com.gaiaframework.code.android.feature.editor.documents

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.TextNode
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist
import java.net.URI

internal enum class DocumentType {
    MARKDOWN,
    HTML,
}

internal fun documentType(path: String) =
    when (path.substringAfterLast('.', "").lowercase()) {
        "md", "mdown", "markdown", "mkd", "mdx" -> DocumentType.MARKDOWN
        "html", "htm" -> DocumentType.HTML
        else -> null
    }

internal const val PREVIEW_ROOT = "https://gaia-preview.invalid/"
private const val STYLE_LIMIT = 256 * 1024

/** Resolve a single decoded relative path. Absolute paths and escapes above the checkout have no destination. */
internal fun relativeFile(
    path: String,
    href: String,
): String? {
    if (href.isBlank() || href.length > 2048) return null
    val url = runCatching { URI(href.trim().replace(" ", "%20")) }.getOrNull() ?: return null
    if (url.isAbsolute || url.rawAuthority != null || href.trimStart().startsWith('/')) return null
    val decoded = url.path ?: return null
    if (decoded.isBlank() || decoded.startsWith('/') || decoded.endsWith('/')) return null
    if (decoded.any { it.isISOControl() || it in "\\:%" }) return null
    val parts = path.split('/').dropLast(1).toMutableList()
    for (part in decoded.split('/')) {
        when {
            part == "." -> Unit
            part == ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
            part.isBlank() || part.equals(".git", ignoreCase = true) -> return null
            else -> parts += part
        }
    }
    return parts.joinToString("/").takeIf { it.isNotBlank() }
}

internal data class Sheet(
    val inline: String? = null,
    val path: String? = null,
    val media: String = "",
)

internal data class DocumentPage(
    val body: String,
    val links: Map<String, DocumentLink>,
    val sheets: List<Sheet>,
    val skippedStyles: Boolean,
    val needsScript: Boolean,
)

private val markdownExtensions =
    listOf(TablesExtension.create(), StrikethroughExtension.create(), TaskListItemsExtension.create())
private val parser = Parser.builder().extensions(markdownExtensions).build()
private val renderer = HtmlRenderer.builder().extensions(markdownExtensions).build()

private val safeElements =
    Safelist
        .relaxed()
        .addTags(
            "main",
            "header",
            "footer",
            "nav",
            "section",
            "article",
            "aside",
            "details",
            "summary",
            "figure",
            "figcaption",
            "mark",
            "kbd",
            "samp",
            "del",
            "s",
            "time",
            "small",
            "abbr",
            "address",
            "cite",
            "q",
            "button",
            "label",
        ).addAttributes(":all", "style", "class", "id", "title", "dir", "lang", "role", "aria-label", "open")
        .removeTags("img")
        .removeAttributes("a", "href")
        .addAttributes("a", "data-local-link")

internal fun parseDocument(
    type: DocumentType,
    path: String,
    text: String,
): DocumentPage {
    val markdown = type == DocumentType.MARKDOWN
    val html = if (markdown) renderer.render(parser.parse(text)) else text
    val document = Jsoup.parse(html)
    val hasScript = !markdown && document.selectFirst("script") != null
    val styles = if (markdown) DocumentStyles() else document.collectStyles(path)
    document.select("script,style,iframe,frame,object,embed,noscript,template,base,link,meta,svg,math").remove()
    document.select("img").forEach { it.after(TextNode(it.attr("alt"))).remove() }
    document.select("input[type=checkbox]").forEach {
        if (markdown) it.closest("li")?.addClass("task-item")
        it.after(TextNode(if (it.hasAttr("checked")) "☑ " else "☐ ")).remove()
    }
    if (markdown) document.select("[style]").removeAttr("style")
    for (anchor in document.select("a")) {
        anchor.attr("data-local-link", anchor.attr("href"))
    }
    val clean = Cleaner(safeElements).clean(document)
    if (markdown) clean.indexHeadings()
    val links = clean.rewriteLinks(path)
    clean.outputSettings().prettyPrint(false)
    return DocumentPage(clean.body().outerHtml(), links, styles.sheets, styles.skipped, hasScript && !clean.body().hasText())
}

private data class DocumentStyles(
    val sheets: List<Sheet> = emptyList(),
    val skipped: Boolean = false,
)

private fun Document.collectStyles(path: String): DocumentStyles {
    val sheets = mutableListOf<Sheet>()
    var skipped = false
    val linked = mutableSetOf<String>()
    for (style in select("style,link[rel]")) {
        if (style.hasAttr("disabled")) continue
        if (style.normalName() == "link" && !style.attr("rel").trim().equals("stylesheet", ignoreCase = true)) continue
        val media = style.attr("media").trim()
        if (style.normalName() == "style") {
            sheets += Sheet(inline = style.data(), media = media)
        } else {
            // Only a checkout-root document has an unambiguous web root. Resolve through the
            // same path policy and approved file reader as a normal relative stylesheet.
            val href = style.attr("href").trim()
            val css = stylesheetPath(path, href)
            if (css != null && linked.acceptStylesheet(css)) {
                sheets += Sheet(path = css, media = media)
            } else {
                skipped = true
            }
        }
    }
    // The last occurrence determines cascade order. Keep distinct media queries.
    return DocumentStyles(sheets.asReversed().distinct().asReversed(), skipped)
}

private fun stylesheetPath(
    path: String,
    href: String,
) = relativeFile(path, if ('/' !in path) href.removePrefix("/") else href)

private fun MutableSet<String>.acceptStylesheet(path: String): Boolean {
    if (!path.endsWith(".css", ignoreCase = true) || (size >= 4 && path !in this)) return false
    add(path)
    return true
}

internal data class RenderedPage(
    val html: String,
    val links: Map<String, DocumentLink>,
    val partial: Boolean,
    val needsScript: Boolean,
)

internal suspend fun DocumentPage.render(
    type: DocumentType,
    dark: Boolean,
    readStyle: suspend (String) -> String?,
): RenderedPage {
    val local = mutableMapOf<String, String?>()
    for (sheet in sheets) {
        val path = sheet.path ?: continue
        if (path !in local) local[path] = readStyle(path)
    }
    return withContext(Dispatchers.Default) { assemble(type, dark, local) }
}

// CSS range queries use '<'. Only escape the sequences that can change HTML parser state.
private val styleMarkup = Regex("<(?=/style|!--)", RegexOption.IGNORE_CASE)

private fun String.forStyleElement() = replace(styleMarkup) { "\\3c " }

private fun DocumentPage.assemble(
    type: DocumentType,
    dark: Boolean,
    local: Map<String, String?>,
): RenderedPage {
    var budget = STYLE_LIMIT
    var omitted = skippedStyles
    val styles = StringBuilder()
    for (sheet in sheets) {
        val css: String? = sheet.inline ?: sheet.path?.let(local::get)
        if (css == null) {
            omitted = true
            continue
        }
        val bytes = css.toByteArray().size
        if (bytes > budget) {
            omitted = true
            continue
        }
        budget -= bytes
        if (sheet.media.isNotEmpty()) {
            styles.append("@media ").append(sheet.media.forStyleElement()).append(" {\n")
        }
        styles.append(css.forStyleElement()).append('\n')
        if (sheet.media.isNotEmpty()) styles.append("}\n")
    }
    val scheme = if (dark) "dark" else "light"
    val theme = if (type == DocumentType.MARKDOWN) MARKDOWN_STYLES else ""
    val page =
        """
        <!doctype html><html><head>
        <meta charset="utf-8"><title>GAIA document</title>
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-src 'none'">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <style>
        :root { color-scheme: $scheme }
        body { color:CanvasText; background:Canvas; font:16px/1.6 system-ui,sans-serif; overflow-wrap:anywhere; }
        $theme
        $styles
        :target { scroll-margin-top:12px }
        </style></head>$body</html>
        """.trimIndent()
    return RenderedPage(page, links, omitted, needsScript)
}

private const val MARKDOWN_STYLES = """
body { max-width:50rem; padding:18px 16px 40px; margin:auto; color:CanvasText; }
body>:first-child { margin-top:0 }
h1,h2,h3,h4 { line-height:1.25; margin:1.3em 0 .55em; letter-spacing:-.018em }
h1 { font-size:1.72rem } h2 { font-size:1.38rem; padding-bottom:.22em; border-bottom:1px solid #85879848 }
h3 { font-size:1.14rem } ul,ol { padding-inline-start:1.45em } li { margin:.28em 0 }
li.task-item { list-style:none; margin-inline-start:-1.35em }
code,kbd { font:.91em/1.55 monospace; background:#81839821; padding:.12em .3em; border-radius:.28em }
pre { background:#81839817; border:1px solid #81839836; padding:.8em; border-radius:.75em; overflow:auto }
pre code { background:none; padding:0; overflow-wrap:normal }
a[href] { color:LinkText; text-decoration:underline; text-underline-offset:3px }
blockquote { border-inline-start:.2em solid #998dde; padding:.05em 1em; margin:1em 0; background:#998dde12 }
table { display:block; max-width:100%; overflow-x:auto; border-collapse:collapse; margin:1em 0 }
th,td { overflow-wrap:normal; word-break:normal }
:target { text-decoration:underline; text-decoration-color:#998dde; text-underline-offset:.18em }
summary { cursor:pointer; padding-block:.4em }
th,td { text-align:start; border:1px solid #85879860; padding:.4em .65em }
th { background:#81839820 } tr:nth-child(even){background:#8183980e}
hr { border:0; border-top:1px solid #85879848; margin:1.5em 0 }
"""
