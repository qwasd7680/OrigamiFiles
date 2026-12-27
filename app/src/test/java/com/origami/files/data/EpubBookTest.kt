package com.origami.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubBookTest {
    @get:Rule val files = TemporaryFolder()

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
        ), epub.readChapter(0))
        assertEquals("image", epub.image("OPS/pic.jpg").decodeToString())
        assertEquals(EpubBlock.Text("Last\nEnd", listOf(0..3)), epub.readChapter(1).single())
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
        assertEquals(EpubBlock.Image("OPS/cover.png", ""), epub.readChapter(0).single())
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
        assertTrue(runCatching { epub.readChapter(0) }.isFailure)
    }
}
