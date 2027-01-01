package com.origami.files.data.office

import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WordTypographyTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ns = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"

    private fun parse(body: String, styles: String = "", settings: String = "", theme: String = ""): ParsedDocument.Word {
        val doc = tmp.newFile()
        ZipOutputStream(doc.outputStream()).use { zip ->
            fun part(name: String, content: String) {
                zip.putNextEntry(ZipEntry("word/$name"))
                zip.write(content.trimIndent().toByteArray())
                zip.closeEntry()
            }
            part("document.xml", """<w:document xmlns:w="$ns"><w:body>$body</w:body></w:document>""")
            part("styles.xml", """<w:styles xmlns:w="$ns">$styles</w:styles>""")
            part("settings.xml", """<w:settings xmlns:w="$ns">$settings</w:settings>""")
            if (theme.isNotEmpty()) {
                part("_rels/document.xml.rels",
                    """<Relationships><Relationship Id="t" Target="theme/print.xml" Type="chart/theme"/></Relationships>""")
                part("theme/print.xml", """<a:theme xmlns:a="urn:drawing"><a:fontScheme>$theme</a:fontScheme></a:theme>""")
            }
        }
        return DocxParser.parse(doc)
    }

    private fun paragraph(vararg runs: DocRun) = WordParagraph(listOf(DocBlock.Paragraph(runs.toList())))
    private fun layout(
        p: WordParagraph, grid: Float = 0f, compress: Boolean = false, metrics: WordMetrics = WordFontMetrics,
    ): WordLineLayout = WordLineLayout(
        p, WordSection(DocPageLayout(), listOf(p), listOf(WordColumn(450f)), grid = grid, compressPunctuation = compress), metrics,
    )
    private fun WordLineLayout.first(width: Float) = line(0, 0f, 0f, width)
    private fun PaperLine.text() = ink.filterIsInstance<PaperInk.Text>().joinToString("") { it.run.text }

    @Test fun paragraphAndCharacterStylesShareDefaultsButOverrideFontSlotsIndependently() {
        val document = parse(
            body = """
                <w:p><w:pPr><w:pStyle w:val="Body"/><w:ind w:right="200"/></w:pPr>
                  <w:r><w:rPr><w:rStyle w:val="Strong"/><w:b w:val="false"/><w:w w:val="85"/>
                    <w:spacing w:val="10"/><w:position w:val="4"/></w:rPr><w:t>Print中é</w:t></w:r>
                </w:p>
                <w:p><w:r><w:t>A字</w:t></w:r></w:p>
            """,
            styles = """
                <w:docDefaults>
                  <w:rPrDefault><w:rPr><w:rFonts w:asciiTheme="minorHAnsi" w:eastAsiaTheme="minorEastAsia"
                    w:hAnsi="Cambria"/><w:sz w:val="22"/></w:rPr></w:rPrDefault>
                  <w:pPrDefault><w:pPr><w:spacing w:after="120"/></w:pPr></w:pPrDefault>
                </w:docDefaults>
                <w:style w:type="paragraph" w:styleId="base" w:default="1">
                  <w:pPr><w:ind w:left="360"/><w:tabs><w:tab w:val="left" w:pos="720"/></w:tabs></w:pPr>
                </w:style>
                <w:style w:type="paragraph" w:styleId="Body"><w:basedOn w:val="base"/>
                  <w:rPr><w:rFonts w:ascii="Arial"/><w:sz w:val="28"/></w:rPr>
                  <w:pPr><w:ind w:firstLine="300"/><w:tabs><w:tab w:val="clear" w:pos="720"/>
                    <w:tab w:val="right" w:pos="2160"/></w:tabs></w:pPr>
                </w:style>
                <w:style w:type="character" w:styleId="Emphasis"><w:rPr><w:i/></w:rPr></w:style>
                <w:style w:type="character" w:styleId="Strong"><w:basedOn w:val="Emphasis"/>
                  <w:rPr><w:rFonts w:eastAsia="楷体"/><w:b/></w:rPr>
                </w:style>
            """,
            settings = """<w:themeFontLang w:eastAsia="zh-TW"/><w:defaultTabStop w:val="600"/>""",
            theme = """
                <a:minorFont><a:latin typeface="Calibri"/><a:ea typeface=""/>
                  <a:font script="Hans" typeface="宋体"/><a:font script="Hant" typeface="新細明體"/>
                </a:minorFont>
            """,
        )
        val first = document.sections.single().paragraphs.first()
        assertEquals(listOf(18f, 15f, 10f, 6f, 30f), listOf(first.left, first.first, first.right, first.after, first.defaultTab))
        assertEquals(listOf(WordTab(108f, "right")), first.tabs)
        val runs = (document.blocks.first() as DocBlock.Paragraph).runs
        assertEquals(listOf("Print", "中", "é"), runs.map { it.text })
        assertEquals(listOf("Arial", "楷体", "Cambria"), runs.map { it.fontFamily })
        assertTrue(runs.all { it.italic && !it.bold && it.fontSizeSp == 14f && it.spacingPt == .5f })
        assertTrue(runs.all { it.widthScale == .85f && it.baselineShiftPt == 2f })
        val normal = (document.blocks.last() as DocBlock.Paragraph).runs
        assertEquals(listOf("Calibri", "新細明體"), normal.map { it.fontFamily })
        assertTrue(normal.all { it.fontSizeSp == 11f })
    }

    @Test fun measuredWidthsAndPairPositioningRespectFontSizeAndStyle() {
        val font = DocRun("AVATAR To", fontFamily = "Times New Roman", fontSizeSp = 12f)
        fun width(run: DocRun) = WordFontMetrics.advances(run).sum()
        assertTrue(WordFontMetrics.known("timesnewroman"))
        assertTrue(width(font.copy(text = "WWW")) > 2 * width(font.copy(text = "iii")))
        assertNotEquals(width(font), width(font.copy(bold = true)))
        assertEquals(width(font), width(font.copy(kernFromPt = 14f)), .001f)
        assertEquals(width(font), width(font.copy(kernFromPt = 0f)), .001f)
        assertTrue(width(font.copy(kernFromPt = 12f)) < width(font) - .1f)
        assertEquals(1f, WordFontMetrics.advance('测'.code, font.copy(fontFamily = "宋体")), .001f)
        assertNotEquals(wordFontId("微软雅黑"), wordFontId("Microsoft YaHei Light"))
    }

    @Test fun automaticLeadingUsesTheGridAsAMinimumAndExactSpacingStaysExact() {
        val p = paragraph(DocRun("Hello", fontSizeSp = 11f, fontFamily = "Calibri")).copy(line = 278f / 240f)
        assertEquals(18.07f, layout(p, grid = 15.6f).first(400f).height, .01f)
        assertEquals(13f, layout(p.copy(line = 13f, lineRule = "exact"), grid = 15.6f).first(400f).height, .001f)
        val larger = paragraph(DocRun("大字", fontSizeSp = 18f, fontFamily = "宋体")).copy(line = 1.15f)
        assertEquals(31.2f, layout(larger, grid = 15.6f).first(400f).height, .01f)
    }

    @Test fun aSavedPageBoundaryAtTheStartOfAParagraphDoesNotInsertABlankPage() {
        val doc = parse("""
            <w:p><w:pPr><w:spacing w:line="5500" w:lineRule="exact" w:after="200"/></w:pPr>
                <w:r><w:t>First</w:t></w:r></w:p>
            <w:p><w:r><w:lastRenderedPageBreak/><w:t>Second</w:t></w:r></w:p>
            <w:sectPr><w:pgSz w:w="6000" w:h="6000"/><w:pgMar w:top="240" w:bottom="240"/></w:sectPr>
        """)
        val second = doc.sections.single().paragraphs[1]
        assertTrue(second.pageBefore)
        assertFalse(DocBlock.PageBreak in second.parts)
        assertEquals(2, WordPaginator().layout(doc).size)
        val manual = parse("""
            <w:p><w:r><w:t>A</w:t><w:br w:type="page"/><w:br w:type="page"/><w:t>B</w:t></w:r></w:p>
        """)
        assertEquals(3, WordPaginator().layout(manual).size)
    }

    @Test fun compatibilityModeControlsRaggedLinesAndCjkPunctuation() {
        fun first(mode: Int, align: String): String {
            val d = parse(
                """<w:p><w:pPr><w:jc w:val="$align"/></w:pPr>
                    <w:r><w:rPr><w:rFonts w:eastAsia="宋体"/><w:sz w:val="24"/></w:rPr>
                    <w:t>一二，三四五</w:t></w:r></w:p>""",
                settings = """<w:characterSpacingControl w:val="compressPunctuation"/>
                    <w:compat><w:compatSetting w:name="compatibilityMode" w:val="$mode"/></w:compat>""",
            )
            val section = d.sections.single()
            return WordLineLayout(section.paragraphs.single(), section, WordFontMetrics).first(54f).text()
        }
        assertEquals("一二，三四", first(14, "left"))
        assertEquals("一二，三", first(15, "left"))
        assertEquals("一二，三四", first(15, "both"))
        val p = paragraph(DocRun("一二？三四五", fontFamily = "宋体", fontSizeSp = 12f))
        assertEquals("一二？三", layout(p, compress = true).first(54f).text())
    }

    @Test fun tabsAreAnchoredToTheColumnEvenAfterAnIndent() {
        val run = DocRun("A\tBC\t12.3", fontSizeSp = 10f)
        val p = paragraph(run).copy(
            left = 8f, first = 7f, tabs = listOf(WordTab(90f, "right"), WordTab(150f, "decimal")),
        )
        val ink = layout(p, metrics = WordMetrics { _, _ -> .5f }).line(0, 30f, 0f, 300f).ink.filterIsInstance<PaperInk.Text>()
        assertEquals(listOf("A", "BC", "12.3"), ink.map { it.run.text })
        assertEquals(45f, ink[0].x, .001f)
        assertEquals(120f, ink[1].x + ink[1].width, .001f)
        assertEquals(180f, ink[2].x + 10f, .001f)
    }

    @Test fun westernWordsStayTogetherUnlessCharacterWrappingIsRequested() {
        val metrics = WordMetrics { _, _ -> .5f }
        fun line(text: String, words: Boolean = true, width: Float = 40f) =
            layout(paragraph(DocRun(text, fontSizeSp = 10f)).copy(wrapWords = words), metrics = metrics).first(width).text()
        assertEquals("red", line("red bright"))
        assertEquals("red brig", line("red bright", words = false))
        assertEquals("red", line("red A\u00a0lot"))
        assertEquals("red", line("red no\u2011go"))
        assertEquals("red", line("red 9.875"))
        assertEquals("re-", line("re\u00admark", width = 15f))
        assertEquals("remark", line("re\u00admark"))
        assertEquals("ab", line("ab\u200bcd", width = 10f))
    }

    @Test fun aTrailingSpaceAndBreakStayOnTheLastFullLine() {
        val p = WordParagraph(listOf(
            DocBlock.Paragraph(listOf(DocRun("Full ", fontSizeSp = 10f))),
            DocBlock.PageBreak,
            DocBlock.Paragraph(listOf(DocRun("Next", fontSizeSp = 10f))),
        ))
        val text = layout(p, metrics = WordMetrics { _, _ -> .5f })
        val line = text.first(20f)
        assertEquals("Full", line.text())
        assertEquals(DocBlock.PageBreak, line.forceBreak)
        assertEquals("Next", text.line(line.end, 0f, 0f, 20f).text())
    }

    @Test fun combiningMarksAndExtendedEmojiCannotBeSplitByAWordBoundary() {
        for (cluster in listOf("a\u0301", "🧑🏾‍🚀", "🇯🇵", "𝄞", "中\uFE00")) {
            val p = paragraph(DocRun(cluster + "x", fontSizeSp = 12f)).copy(wrapWords = false)
            val text = layout(p)
            assertEquals(cluster, text.first(1f).text())
            assertEquals(2, text.length)
        }
    }

    @Test fun mixedScriptGapsUseTheWesternAverageUnlessWidthsAreBalanced() {
        fun measured(balance: Boolean, numbers: Boolean = true): List<PaperInk.Text> {
            val p = paragraph(DocRun("汉A字2行", fontSizeSp = 12f, fontFamily = "Times New Roman"))
                .copy(autoSpaceNumbers = numbers)
            val s = WordSection(DocPageLayout(), listOf(p), listOf(WordColumn(200f)), balanceCharacterWidths = balance)
            return WordLineLayout(p, s, WordFontMetrics).first(200f).ink.filterIsInstance<PaperInk.Text>()
        }
        val mixed = measured(false)
        assertEquals(3f, mixed[1].x - mixed[0].width, .01f)
        assertEquals(2.4f, mixed[2].x - mixed[1].x - mixed[1].width, .02f)
        val even = measured(true)
        assertEquals(3f, even[2].x - even[1].x - even[1].width, .01f)
        assertEquals("字2行", measured(true, numbers = false).last().run.text)
    }

    @Test fun aCharacterGridCanAddTrackingOrCenterTextWithoutStretchingGlyphs() {
        fun positions(mode: String, size: Int, snap: Boolean = true): List<PaperInk.Text> {
            val book = parse(
                body = """
                    <w:p><w:r><w:rPr><w:rFonts w:eastAsia="宋体"/><w:sz w:val="${2 * size}"/>
                    <w:snapToGrid w:val="$snap"/></w:rPr><w:t>山川湖海</w:t></w:r></w:p>
                    <w:sectPr><w:docGrid w:type="$mode" w:linePitch="480" w:charSpace="4096"/></w:sectPr>
                """,
                styles = """<w:style w:styleId="Normal" w:type="paragraph"><w:rPr><w:sz w:val="22"/></w:rPr></w:style>""",
            )
            val section = book.sections.single()
            return WordLineLayout(section.paragraphs.single(), section, WordFontMetrics).first(100f)
                .ink.filterIsInstance<PaperInk.Text>()
        }
        assertEquals(40f, positions("linesAndChars", 9).single().width, .01f)
        assertEquals(36f, positions("linesAndChars", 9, snap = false).single().width, .01f)
        assertEquals(36f, positions("lines", 9).single().width, .01f)
        val small = positions("snapToChars", 9)
        val large = positions("snapToChars", 14)
        assertEquals(listOf(1.5f, 13.5f, 25.5f, 37.5f), small.map { it.x })
        assertEquals(listOf(5f, 29f, 53f, 77f), large.map { it.x })
        assertTrue(large.all { it.width == 14f })
        assertEquals(36f, positions("snapToChars", 9, snap = false).single().width, .01f)
    }

    @Test fun anEllipsisKeepsThePrecedingCharacterAndOnlyTheLastClosingMarkCanHang() {
        fun line(text: String, width: Float) =
            layout(paragraph(DocRun(text, fontFamily = "宋体", fontSizeSp = 10f)), compress = true).first(width).text()
        assertEquals("甲乙", line("甲乙丙……丁", 40f))
        assertEquals("甲乙丙……", line("甲乙丙……丁", 50f))
        assertEquals("甲乙", line("甲乙丙”，丁", 30f))
        assertEquals("甲乙丙”，", line("甲乙丙”，丁", 35f))
        assertEquals("甲乙丙—", line("甲乙丙——丁", 40f))
    }

    @Test fun punctuationPairsRespectTheKerningThresholdAndDocumentOptOut() {
        val run = DocRun("答：“好”", fontSizeSp = 12f, fontFamily = "宋体", kernFromPt = 1f)
        fun extent(text: DocRun, enabled: Boolean = true): Float {
            val p = paragraph(text)
            val s = WordSection(DocPageLayout(), listOf(p), listOf(WordColumn(200f)), kernPunctuation = enabled)
            val last = WordLineLayout(p, s, WordFontMetrics).first(200f).ink.filterIsInstance<PaperInk.Text>().last()
            return last.x + last.width
        }
        assertEquals(54f, extent(run), .01f)
        assertEquals(60f, extent(run.copy(kernFromPt = 14f)), .01f)
        assertEquals(60f, extent(run, enabled = false), .01f)
    }

    @Test fun justificationChangesWhiteSpaceAndDoesNotRescaleTheWordBeforeATab() {
        val metrics = WordMetrics { _, _ -> .5f }
        val p = paragraph(DocRun("Part A\tred fox village", fontSizeSp = 10f)).copy(
            alignment = DocAlign.JUSTIFY, tabs = listOf(WordTab(50f, "left")),
        )
        val ink = layout(p, metrics = metrics).first(100f).ink.filterIsInstance<PaperInk.Text>()
        assertEquals(listOf("Part A", "red", " ", "fox"), ink.map { it.run.text })
        assertEquals(30f, ink.first().width, .001f)
        assertEquals(50f, ink[1].x, .001f)
        assertEquals(20f, ink[2].width, .001f)
        assertEquals(15f, ink.last().width, .001f)
        assertEquals(100f, ink.last().x + ink.last().width, .001f)
    }

    @Test fun onlyPunctuationSideBearingsContractOnACompressedLine() {
        val p = paragraph(DocRun("甲，乙丙丁", fontSizeSp = 12f, fontFamily = "宋体"))
        val ink = layout(p, compress = true).first(42f).ink.filterIsInstance<PaperInk.Text>()
        assertEquals(listOf("甲", "，", "乙丙"), ink.map { it.run.text })
        assertEquals(12f, ink[0].width, .001f)
        assertEquals(6f, ink[1].trimEnd, .001f)
        assertEquals(18f, ink[2].x, .001f)
        assertEquals(24f, ink[2].width, .001f)
    }

    @Test fun scalingTrackingAndScriptsAffectLineWidthAndBaseline() {
        val p = paragraph(
            DocRun("Aa", fontSizeSp = 10f, spacingPt = 1f, widthScale = .8f),
            DocRun("2", fontSizeSp = 10f, isSuperscript = true),
            DocRun("3", fontSizeSp = 10f, isSubscript = true),
            DocRun("b", fontSizeSp = 10f, baselineShiftPt = 2f),
        )
        val ink = layout(p, metrics = WordMetrics { _, _ -> .5f }).first(100f).ink.filterIsInstance<PaperInk.Text>()
        assertEquals(10f, ink[0].width, .001f)
        assertEquals(3.35f, ink[1].width, .001f)
        assertTrue(ink[1].y + ink[1].size < ink[0].y + ink[0].size)
        assertTrue(ink[2].y + ink[2].size > ink[0].y + ink[0].size)
        assertEquals(ink[0].y - 2f, ink.last().y, .001f)
    }

    @Test fun singleAndDoubleByteBalancingOnlyDoublesManualFullWidthTracking() {
        val run = DocRun("山A水", fontSizeSp = 12f, fontFamily = "宋体", spacingPt = .5f)
        val p = paragraph(run).copy(autoSpaceLetters = false)
        val section = WordSection(DocPageLayout(), listOf(p), listOf(WordColumn(200f)),
            balanceCharacterWidths = true, characterSpacingPt = 1f)
        val line = WordLineLayout(p, section, WordFontMetrics).first(200f)
        val spans = line.ink.filterIsInstance<PaperInk.Text>()
        assertEquals(listOf(14f, 7.5f, 14f), spans.map { it.width })
        assertEquals(listOf(2f, 1.5f, 2f), spans.map { it.run.spacingPt })
    }

    @Test fun balancedSpacesCanCrossRunBoundariesWithoutWideningWesternWords() {
        val p = paragraph(
            DocRun("文", fontSizeSp = 12f, fontFamily = "楷体"),
            DocRun("  A B", fontSizeSp = 12f, fontFamily = "Times New Roman"),
        )
        val s = WordSection(DocPageLayout(), listOf(p), listOf(WordColumn(200f)), balanceCharacterWidths = true)
        val ink = WordLineLayout(p, s, WordFontMetrics).first(200f).ink.filterIsInstance<PaperInk.Text>()
        assertEquals(24f, ink.last().x, .01f)
        assertEquals("A B", ink.last().run.text)
        assertEquals(WordFontMetrics.advances(ink.last().run).sum() * 12f, ink.last().width, .01f)
    }
}
