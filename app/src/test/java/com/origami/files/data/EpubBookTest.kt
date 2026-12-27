package com.origami.files.data

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubBookTest {
    @get:Rule val files = TemporaryFolder()

    private fun EpubBook.plainBlocks(index: Int) =
        (readChapter(index, useStyles = false) as EpubContent.Plain).blocks

    private fun book(vararg entries: Pair<String, String>): EpubBook {
        val file = files.newFile("test.epub")
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((path, value) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(value.toByteArray())
                zip.closeEntry()
            }
        }
        return EpubBook.open(file)
    }

    private val container = "META-INF/container.xml" to
        """<container><rootfiles><rootfile full-path="OPS/book.opf"/></rootfiles></container>"""

    @Test fun usesSpineOrderAndDecodesLocalPathsWithoutLoadingExternalContent() {
        val epub = book(
            container,
            "OPS/book.opf" to """
                <package><metadata><dc:title>测试 &amp; Test</dc:title></metadata>
                <manifest>
                  <item id="last" href="last.xhtml"/>
                  <item id="extra" href="extra.xhtml"/>
                  <item id="first" href="text/a+b%20c.xhtml#start"/>
                  <item id="toc" href="nav.xhtml" properties="nav"/>
                </manifest>
                <spine><itemref idref="first"/><itemref idref="extra" linear="no"/><itemref idref="last"/></spine>
                </package>
            """,
            "OPS/nav.xhtml" to """<nav><a href="./text/a+b%20c.xhtml#start">第一章</a></nav>""",
            "OPS/text/a+b c.xhtml" to """
                <html><head><title>Hidden</title></head><body>
                  <p>One <em>two</em> &amp; three</p><script>ignored</script><p>中文<br/>下一行</p>
                  <img src="../pic.jpg" alt="Pic"/><img src="https://example.org/file" alt="offline"/>
                </body></html>
            """,
            "OPS/pic.jpg" to "image",
            "OPS/extra.xhtml" to "extra",
            "OPS/last.xhtml" to "<h1>Last</h1><p>End</p>",
        )
        assertEquals("测试 & Test", epub.title)
        assertEquals(listOf("OPS/text/a+b c.xhtml", "OPS/last.xhtml"), epub.chapters.map { it.path })
        assertEquals("第一章", epub.chapters.first().label)
        assertEquals(listOf(
            EpubBlock.Text("One two & three\n中文\n下一行"),
            EpubBlock.Image("OPS/pic.jpg", "Pic"),
            EpubBlock.Text("offline"),
        ), epub.plainBlocks(0))
        assertEquals("image", epub.image("OPS/pic.jpg").decodeToString())
        assertEquals(EpubBlock.Text("Last\nEnd", listOf(0..3)), epub.plainBlocks(1).single())
        assertTrue(epub.readChapter(1, useStyles = true) is EpubContent.Plain)
    }

    @Test fun readsPrefixedEpub2PackageNcxAndSvgCover() {
        val epub = book(
            container,
            "OPS/book.opf" to """
                <opf:package><opf:manifest>
                <opf:item id="cover" href="cover.xhtml"/>
                <opf:item id="toc" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                </opf:manifest><opf:spine><opf:itemref idref="cover"/></opf:spine></opf:package>
            """,
            "OPS/toc.ncx" to """<navPoint><navLabel><text>Cover</text></navLabel><content src="cover.xhtml"/></navPoint>""",
            "OPS/cover.xhtml" to """<svg><image xlink:href="cover.png"/></svg>""",
            "OPS/cover.png" to "cover",
        )
        assertEquals("Cover", epub.chapters.single().label)
        assertEquals(EpubBlock.Image("OPS/cover.png", ""), epub.plainBlocks(0).single())
    }

    @Test fun rejectsMissingOrUnusableSpineAndRootEscapes() {
        assertThrows(IllegalArgumentException::class.java) {
            book(container, "OPS/book.opf" to """
                <package><manifest><item id="bad" href="../../book.xhtml"/></manifest>
                <spine><itemref idref="bad"/></spine></package>
            """, "book.xhtml" to "not valid")
        }
    }

    @Test fun refusesOversizedChaptersBeforeParsing() {
        val epub = book(container, "OPS/book.opf" to """
            <package><manifest><item id="big" href="big.xhtml"/></manifest>
            <spine><itemref idref="big"/></spine></package>
        """, "OPS/big.xhtml" to "x".repeat(4 * 1024 * 1024 + 1))
        assertTrue(runCatching { epub.plainBlocks(0) }.isFailure)
    }

    @Test fun styledChapterRetainsPublisherSelectorsButDropsActiveContent() {
        val epub = book(
            container,
            "OPS/book.opf" to """
                <package><manifest><item id="a" href="Text/one.xhtml"/></manifest>
                <spine><itemref idref="a"/></spine></package>
            """,
            "OPS/Text/one.xhtml" to """
                <html xml:lang="ja"><head><base href="https://example.org/"/>
                <meta http-equiv="refresh" content="0;url=https://example.org/"/>
                <link rel="preload" href="bad.js"/><link rel="stylesheet" href="../style.css"/>
                <style>.chapter > p { text-indent: 2em }</style></head>
                <body class="chapter" onload="alert(0)"><p id="a" style="color:red">本文<ruby>字<rt>じ</rt></ruby></p>
                <script>bad()</script><iframe srcdoc="bad"></iframe><a href="javascript:bad()">Link</a>
                <img src="img.png" onerror="bad()"/></body></html>
            """,
        )
        val chapter = epub.readChapter(0, useStyles = true) as EpubContent.Styled
        val html = Jsoup.parse(chapter.html)
        assertEquals("OPS/Text/one.xhtml", chapter.path)
        assertEquals("ja", html.selectFirst("html")?.attr("lang"))
        assertEquals("../style.css", html.select("link").single().attr("href"))
        assertTrue(html.select("style").last()!!.data().contains(".chapter > p"))
        assertEquals("color:red", html.selectFirst("body.chapter > p#a")?.attr("style"))
        assertEquals("じ", html.selectFirst("ruby rt")?.text())
        assertTrue(html.select("script, iframe, base, meta[http-equiv], a[href], [onerror], [onload]").isEmpty())
        assertFalse(chapter.html.contains("bad()"))
    }

    @Test fun onlyServesLocalImagesFontsAndStylesWithinSizeLimits() {
        val epub = book(
            container,
            "OPS/book.opf" to """
                <package><manifest><item id="a" href="a.xhtml"/>
                  <item id="css" media-type="text/css" href="style+%20one"/>
                </manifest><spine><itemref idref="a"/></spine></package>
            """,
            "OPS/a.xhtml" to "<p>hello</p>",
            "OPS/style+ one" to "p { color: red; }",
            "OPS/fonts/f.woff2" to "font",
            "OPS/pic.svg" to "<svg/>",
            "OPS/script.js" to "bad()",
            "OPS/large.css" to "x".repeat(2 * 1024 * 1024 + 1),
        )
        assertEquals("text/css", epub.resource("OPS/style+ one")?.mime)
        assertEquals("font/woff2", epub.resource("OPS/fonts/f.woff2")?.mime)
        assertEquals("image/svg+xml", epub.resource("OPS/pic.svg")?.mime)
        for (path in listOf("OPS/script.js", "OPS/a.xhtml", "OPS/large.css", "../OPS/pic.svg", "OPS/none.css")) {
            assertNull(path, epub.resource(path))
        }
    }
}
