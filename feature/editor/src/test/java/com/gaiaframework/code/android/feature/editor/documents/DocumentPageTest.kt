package com.gaiaframework.code.android.feature.editor.documents

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentPageTest {
    @Test fun onlyEmptyScriptPagesSuggestRunningTheApp() {
        val script = """<script type="module" src="/src/main.tsx"></script>"""
        val app = parseDocument(DocumentType.HTML, "index.html", "<div id='root'></div>$script")
        assertTrue(app.needsScript)
        assertFalse("script" in app.body)
        assertFalse(parseDocument(DocumentType.HTML, "index.html", "<p>Content</p>$script").needsScript)
        assertFalse(parseDocument(DocumentType.HTML, "index.html", "").needsScript)
        assertFalse(parseDocument(DocumentType.MARKDOWN, "notes.md", script).needsScript)
    }

    @Test fun localPathsStayInsideCheckout() {
        assertEquals("guide/start here.md", relativeFile("notes/a.md", "../guide/start%20here.md#section"))
        listOf(
            "//example.com/a",
            "/home/a.md",
            "file:///etc/passwd",
            "../a",
            "..%2Fa",
            "%252e%252e/a",
            "c:\\bin",
            "javascript:alert(1)",
            "content://files/a",
            "data:text/plain,x",
            ".git/config",
            "a/%00b",
        ).forEach { assertNull(it, relativeFile("readme.md", it)) }
    }

    @Test fun onlyRootHtmlResolvesRootStylesThroughTheCheckout() =
        runTest {
            val source =
                """
                <link rel="stylesheet" href="/style.css?build=1">
                <link rel="stylesheet" href="./style.css">
                <link rel="stylesheet" href="/theme/print.css" media="print">
                <link rel="stylesheet" href="//external.test/pixel.css">
                <link rel="stylesheet" href="/%2Fremote/skip.css">
                <link rel="stylesheet" href="/../private.css">
                <link rel="stylesheet" href="/.git/config.css">
                """.trimIndent()
            val reads = mutableListOf<String>()
            val result =
                parseDocument(DocumentType.HTML, "index.html", source).render(DocumentType.HTML, false) {
                    reads.add(it)
                    "p { color: navy }"
                }
            assertEquals(listOf("style.css", "theme/print.css"), reads)
            assertTrue(result.partial)
            assertTrue("p { color: navy }" in result.html)
            val nested = parseDocument(DocumentType.HTML, "docs/index.html", source)
            assertEquals(listOf("docs/style.css"), nested.sheets.map { it.path })
        }

    @Test fun markdownHasHeadingsTablesAndOnlyRepositoryLinks() {
        val source =
            """
            # Build

            [Guide](guides/build.md) [Remote](https://example.org)

            | Task | Status |
            | ---- | ------ |
            | Build | Done |

            - [x] Finished
            """.trimIndent()
        val page = parseDocument(DocumentType.MARKDOWN, "README.md", source)
        assertEquals(listOf(DocumentLink("guides/build.md", null)), page.links.values.toList())
        assertTrue(page.body.contains("""<h1 id="build">Build"""))
        assertTrue(page.body.contains("<table>"))
        assertTrue(page.body.contains("☑"))
        assertTrue(page.body.contains("task-item"))
        assertFalse(page.body.contains("https://example.org"))
    }

    @Test fun sectionNavigationHandlesRepeatedHeadingsAndEncodedLinks() {
        val source =
            """
            # Étape 1!

            [First](#%C3%A9tape-1) [Second](README.md#étape-1-1)

            ## Étape 1!

            [API](apis.html#new%20API) [No](https://example.org/#private)
            """.trimIndent()
        val page = parseDocument(DocumentType.MARKDOWN, "README.md", source)
        assertTrue(page.body, page.body.contains("""id="étape-1""""))
        assertTrue(page.body, page.body.contains("""id="étape-1-1""""))
        assertTrue(page.body, page.body.contains("""href="#%C3%A9tape-1-1""""))
        assertEquals(listOf(DocumentLink("apis.html", "new API")), page.links.values.toList())
        assertFalse(page.body.contains("example.org"))
    }

    @Test fun stylesRespectCascadeOrderWithoutRepeatedReads() =
        runTest {
            val source = listOf("a", "b", "c", "a", "d").joinToString("") { "<link rel=stylesheet href='$it.css'>" }
            val page = parseDocument(DocumentType.HTML, "index.html", source)
            val reads = mutableListOf<String>()
            val result =
                page.render(DocumentType.HTML, true) {
                    reads.add(it)
                    "/* $it */"
                }
            assertEquals(listOf("b.css", "c.css", "a.css", "d.css"), reads)
            assertEquals(1, result.html.split("a.css").size - 1)
            assertFalse(result.partial)
        }

    @Test fun repeatedSheetWithDifferentMediaIsReadOnceAndKeepsItsConditions() =
        runTest {
            val source =
                """
                <link rel="Stylesheet" href="site.css" media="screen">
                <link rel="stylesheet" href="site.css" media="print">
                <link rel="stylesheet" href="offline.css" disabled>
                <style media="(max-width: 480px)">p {margin:0}</style>
                """.trimIndent()
            val page = parseDocument(DocumentType.HTML, "index.html", source)
            val reads = mutableListOf<String>()
            val result =
                page.render(DocumentType.HTML, false) {
                    reads.add(it)
                    """@media (width < 600px) { h1 {color:blue} } /* </STyLE><script> */"""
                }
            assertEquals(listOf("site.css"), reads)
            assertTrue(result.html.contains("@media screen"))
            assertTrue(result.html.contains("@media print"))
            assertTrue(result.html.contains("width < 600px"))
            assertFalse(result.html.contains("</STyLE>"))
            assertTrue(result.html.contains("@media (max-width: 480px)"))
        }

    @Test fun markdownKeepsReaderThemeAndSkipsStylesheetFetches() =
        runTest {
            val source = """<link rel=stylesheet href="site.css"><style>p{display:none}</style><p style="display:none">See me</p>"""
            val page = parseDocument(DocumentType.MARKDOWN, "README.md", source)
            val result = page.render(DocumentType.MARKDOWN, true) { error(it) }
            assertFalse(result.html.contains("display:none"))
            assertTrue(result.html.contains("See me"))
        }

    @Test fun htmlOmitsActiveElementsAndLimitsStylesheets() =
        runTest {
            val links = (1..6).joinToString("") { "<link rel=stylesheet href='$it.css'>" }
            val page =
                parseDocument(
                    DocumentType.HTML,
                    "notes/index.html",
                    """$links<link rel=stylesheet href="https://example.com/app.css">
                <script>alert(1)</script><iframe src="https://example.com"></iframe>
                <article onclick="submit()"><b>Title</b><img src="file:///home"></article>""",
                )
            val reads = mutableListOf<String>()
            val result =
                page.render(DocumentType.HTML, false) {
                    reads.add(it)
                    if (it.endsWith("1.css")) "article {display:grid}" else "Z".repeat(256 * 1024)
                }
            assertEquals((1..4).map { "notes/$it.css" }, reads)
            assertTrue(result.partial)
            assertTrue(result.html.contains("display:grid"))
            assertTrue(result.html.contains("default-src 'none'"))
            assertTrue(result.html.contains("<b>Title</b>"))
            listOf("<script", "<iframe", "onclick", "example.com", "file://", "ZZZZ").forEach {
                assertFalse(it, result.html.contains(it))
            }
        }
}
