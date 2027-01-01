package com.origami.files.data.office

import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WordPaginatorTest {
    @get:Rule val temp = TemporaryFolder()

    private fun document(body: String, parts: Map<String, String> = emptyMap()): ParsedDocument.Word {
        val file = temp.newFile("test.docx")
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, xml) in parts + ("document.xml" to """
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                    <w:body>$body</w:body>
                </w:document>
            """)) {
                zip.putNextEntry(ZipEntry("word/$name"))
                zip.write(xml.trimIndent().toByteArray())
                zip.closeEntry()
            }
        }
        return DocxParser.parse(file)
    }

    private fun WordSheet.text() = ink.filterIsInstance<PaperInk.Text>().joinToString("") { it.run.text }

    @Test fun threeColumnsKeepTheirMarginsGridAndInheritedFooter() {
        val doc = document(
            """
            <w:p><w:r><w:t>Cover</w:t><w:br w:type="page"/></w:r></w:p>
            <w:p><w:pPr><w:sectPr><w:footerReference w:type="default" r:id="foot"/></w:sectPr></w:pPr></w:p>
            <w:p><w:pPr><w:ind w:firstLine="420"/></w:pPr>
            <w:r><w:t>One</w:t><w:br w:type="column"/><w:t>Two</w:t><w:br w:type="column"/><w:t>Three</w:t></w:r></w:p>
            <w:sectPr><w:pgSz w:w="11906" w:h="16838"/>
            <w:pgMar w:left="1800" w:top="1440" w:right="1800" w:bottom="1440" w:footer="992"/>
            <w:cols w:num="3" w:sep="1" w:equalWidth="0"><w:col w:w="2486" w:space="425"/>
            <w:col w:w="2485" w:space="425"/><w:col w:w="2485"/></w:cols>
            <w:docGrid w:type="lines" w:linePitch="312"/></w:sectPr>
            """,
            mapOf(
                "_rels/document.xml.rels" to """<Relationships><Relationship Id="foot" Target="footer.xml" Type="footer"/></Relationships>""",
                "footer.xml" to """
                    <w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:p><w:pPr><w:jc w:val="center"/></w:pPr><w:r><w:t>Book</w:t></w:r>
                      <w:fldSimple w:instr="PAGE"/></w:p>
                    </w:ftr>
                """,
            ),
        )
        assertEquals(2, doc.sections.size)
        val sheets = WordPaginator().layout(doc)
        assertEquals(2, sheets.size)
        assertEquals("CoverBook1", sheets.first().text())
        assertEquals("OneTwoThreeBook2", sheets.last().text())
        val spans = sheets.last().ink.filterIsInstance<PaperInk.Text>()
        assertEquals(111f, spans[0].x, .1f)
        assertEquals(235.55f, spans[1].x, .1f)
        assertEquals(381.05f, spans[2].x, .1f)
        assertEquals(2, sheets.last().ink.filterIsInstance<PaperInk.Box>().size)
    }

    @Test fun manualAndCachedBreaksMaintainReadingOrderAndDoNotGrowOnRelayout() {
        val doc = document("""
            <w:p><w:r><w:t>First</w:t><w:br w:type="page"/><w:lastRenderedPageBreak/><w:t>Second</w:t></w:r></w:p>
            <w:p><w:r><w:lastRenderedPageBreak/><w:t>Third</w:t></w:r></w:p>
            <w:sectPr><w:pgSz w:w="16838" w:h="11906"/></w:sectPr>
        """)
        val pager = WordPaginator()
        val pages = pager.layout(doc)
        assertEquals(listOf("First", "Second", "Third"), pages.map { it.text() })
        assertTrue(pages.all { it.paper.widthPt > it.paper.heightPt })
        assertEquals(pages, pager.layout(doc))
    }

    @Test fun runningTextAndPageFieldsKeepTheirFontsAndAlignWithTheMargin() {
        val doc = document(
            """
                <w:p><w:r><w:t>Body</w:t></w:r></w:p>
                <w:sectPr><w:footerReference w:type="default" r:id="f"/></w:sectPr>
            """,
            mapOf(
                "_rels/document.xml.rels" to """<Relationships><Relationship Id="f" Target="footer.xml" Type="footer"/></Relationships>""",
                "footer.xml" to """
                    <w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:p><w:pPr><w:jc w:val="right"/></w:pPr>
                        <w:r><w:rPr><w:rFonts w:eastAsia="宋体"/><w:sz w:val="18"/></w:rPr><w:t>第</w:t></w:r>
                        <w:fldSimple w:instr="PAGE"><w:r><w:rPr><w:rFonts w:ascii="Arial"/><w:b/>
                        <w:sz w:val="18"/></w:rPr><w:t>8</w:t></w:r></w:fldSimple>
                      </w:p>
                    </w:ftr>
                """,
            ),
        )
        val sheet = WordPaginator().layout(doc).single()
        val labels = sheet.ink.filterIsInstance<PaperInk.Text>().takeLast(2)
        assertEquals(listOf("第", "1"), labels.map { it.run.text })
        assertEquals(listOf("宋体", "Arial"), labels.map { it.run.fontFamily })
        assertTrue(labels.last().run.bold)
        assertEquals(sheet.paper.widthPt - sheet.paper.marginRightPt, labels.last().x + labels.last().width, .02f)
    }

    @Test fun chineseCountersUseTheirNumberingTemplateAndStartValue() {
        val doc = document(
            """
                <w:p><w:pPr><w:numPr><w:numId w:val="1"/></w:numPr></w:pPr><w:r><w:t>第一个</w:t></w:r></w:p>
                <w:p><w:pPr><w:numPr><w:numId w:val="1"/></w:numPr></w:pPr><w:r><w:t>第二个</w:t></w:r></w:p>
                <w:sectPr/>
            """,
            mapOf("numbering.xml" to """
                <w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:abstractNum w:abstractNumId="0"><w:lvl w:ilvl="0"><w:start w:val="2"/>
                  <w:numFmt w:val="chineseCounting"/><w:lvlText w:val="%1、"/></w:lvl></w:abstractNum>
                  <w:num w:numId="1"><w:abstractNumId w:val="0"/></w:num>
                </w:numbering>
            """),
        )
        assertEquals("二、第一个三、第二个", WordPaginator().layout(doc).single().text().replace(" ", ""))
    }

    @Test fun floatingAndInlineImagesDoNotReplaceTheSurroundingText() {
        val anchor = WordAnchor("column", "paragraph", 0f, 0f, null, null,
            "wrapSquare", false, 5f, 5f, 0f, 0f)
        val run = DocRun("测试文字".repeat(135), fontSizeSp = 9f)
        val section = WordSection(
            paper = DocPageLayout(),
            paragraphs = listOf(
                WordParagraph(listOf(DocBlock.Image("a", widthPt = 100f, heightPt = 150f, anchor = anchor),
                    DocBlock.Paragraph(listOf(run)))),
                WordParagraph(listOf(DocBlock.Image("b", widthPt = 120f, heightPt = 100f),
                    DocBlock.Image("c", widthPt = 130f, heightPt = 112f))),
            ),
            columns = listOf(WordColumn(483.3f)), grid = 15.6f,
        )
        val doc = ParsedDocument.Word(emptyList(), subtitle = "test", sections = listOf(section))
        val sheet = WordPaginator().layout(doc).single()
        assertEquals(run.text, sheet.text())
        val pictures = sheet.ink.filterIsInstance<PaperInk.Picture>()
        assertEquals(3, pictures.size)
        assertTrue(sheet.ink.filterIsInstance<PaperInk.Text>().first().x >= 161f)
        assertEquals(pictures[1].y + pictures[1].height, pictures[2].y + pictures[2].height, .1f)
    }

    @Test fun aFullWidthFloatMovesSubsequentLinesClearOfTheImage() {
        val anchor = WordAnchor("column", "paragraph", 0f, 0f, null, null,
            "wrapTopAndBottom", false, 0f, 0f, 0f, 8f)
        val p = WordParagraph(listOf(
            DocBlock.Image("one", widthPt = 300f, heightPt = 117f, anchor = anchor),
            DocBlock.Paragraph(listOf(DocRun("First"))),
        ))
        val section = WordSection(DocPageLayout(), listOf(p, WordParagraph(listOf(
            DocBlock.Paragraph(listOf(DocRun("Second"))),
        ))), listOf(WordColumn(480f)), grid = 15.6f)
        val doc = ParsedDocument.Word(emptyList(), subtitle = "", sections = listOf(section))
        val spans = WordPaginator().layout(doc).single().ink.filterIsInstance<PaperInk.Text>()
        assertTrue(spans[0].y >= section.paper.marginTopPt + 125f)
        assertEquals(15.6f, spans[1].y - spans[0].y, .1f)
    }

    @Test fun verticallyMergedCellsAndLongRowsKeepTheirTextAcrossPaperPages() {
        fun paragraph(text: String) = DocBlock.Paragraph(listOf(DocRun(text, fontSizeSp = 12f)))
        val longText = "文章正文".repeat(240)
        val table = DocBlock.Table(listOf(
            DocTableRow(listOf(
                DocTableCell(listOf(paragraph("Label")), rowSpan = 2),
                DocTableCell(listOf(paragraph("Top"))),
            )),
            DocTableRow(listOf(
                DocTableCell(emptyList(), isVerticalMergeContinuation = true),
                DocTableCell(listOf(paragraph("Bottom"))),
            )),
            DocTableRow(listOf(DocTableCell(listOf(paragraph(longText)), colSpan = 2))),
        ), columnWidthsPt = listOf(100f, 200f))
        val doc = ParsedDocument.Word(listOf(table), subtitle = "", pageLayout = DocPageLayout(
            widthPt = 350f, heightPt = 280f, marginLeftPt = 25f, marginRightPt = 25f,
            marginTopPt = 24f, marginBottomPt = 24f,
        ))
        val pages = WordPaginator().layout(doc)
        assertTrue(pages.size > 2)
        assertEquals("LabelTopBottom$longText", pages.joinToString("") { it.text() })
        val boxes = pages.first().ink.filterIsInstance<PaperInk.Box>()
        assertEquals(3, boxes.size)
        assertEquals(boxes[0].height, boxes[1].height + boxes[2].height, .01f)
    }
}
