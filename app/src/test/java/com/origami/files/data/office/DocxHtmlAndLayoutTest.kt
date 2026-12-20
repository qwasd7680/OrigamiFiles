package com.origami.files.data.office

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocxHtmlAndLayoutTest {

    @Test
    fun rendersContinuousPagesHeadersFootersTablesRowSpanAndEscapesHtml() {
        val doc = ParsedDocument.Word(
            blocks = listOf(
                DocBlock.Heading(level = 1, runs = listOf(DocRun("季度报告 <Q1> & \"汇总\""))),
                DocBlock.Paragraph(
                    runs = listOf(
                        DocRun("重点：", bold = true, colorArgb = 0xFFCC0000.toInt()),
                        DocRun("<script>alert(1)</script>"),
                    ),
                    firstLineIndentPt = 22f,
                    alignment = DocAlign.JUSTIFY,
                ),
                DocBlock.Table(
                    rows = listOf(
                        DocTableRow(
                            cells = listOf(
                                DocTableCell(
                                    blocks = listOf(DocBlock.Paragraph(listOf(DocRun("部门")))),
                                    rowSpan = 2,
                                ),
                                DocTableCell(
                                    blocks = listOf(DocBlock.Paragraph(listOf(DocRun("指标")))),
                                    colSpan = 2,
                                ),
                            ),
                            isHeader = true,
                        ),
                        DocTableRow(
                            cells = listOf(
                                DocTableCell(blocks = emptyList(), isVerticalMergeContinuation = true),
                                DocTableCell(blocks = listOf(DocBlock.Paragraph(listOf(DocRun("营收"))))),
                                DocTableCell(blocks = listOf(DocBlock.Paragraph(listOf(DocRun("利润"))))),
                            ),
                        ),
                    ),
                    columnWidthsPt = listOf(120f, 160f, 160f),
                ),
                DocBlock.Image(mediaKey = "word/media/pic.png", widthPt = 200f, altText = "图表"),
                DocBlock.PageBreak,
                DocBlock.Paragraph(runs = listOf(DocRun("第二页内容"))),
            ),
            imageBytes = mapOf("word/media/pic.png" to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)),
            subtitle = "DOCX · 2 页",
            pageLayout = DocPageLayout(widthPt = 595.3f, heightPt = 841.9f),
            headerBlocks = listOf(DocBlock.Paragraph(listOf(DocRun("机密页眉")))),
            footerBlocks = listOf(DocBlock.Paragraph(listOf(DocRun("页脚信息")))),
        )

        val html = DocxHtmlRenderer.render(doc, darkMode = false, fontScale = 1.0f)
        assertTrue(html.contains("<section class=\"page\">"))
        assertTrue(html.contains("机密页眉"))
        assertTrue(html.contains("页脚信息"))
        assertTrue(html.contains("&lt;Q1&gt; &amp; &quot;汇总&quot;"))
        assertFalse(html.contains("<script>alert(1)</script>"))
        assertTrue(html.contains("rowspan=\"2\""))
        assertTrue(html.contains("colspan=\"2\""))
        assertTrue(html.contains("data:image/png;base64,"))
        assertTrue(html.contains("1 / 2"))
        assertTrue(html.contains("2 / 2"))
        assertTrue(html.contains("text-indent:22pt;"))
    }

    @Test
    fun spreadsheetLayoutClampsZoomAndBuildsMergedLookup() {
        assertEquals(SpreadsheetLayout.MIN_ZOOM, SpreadsheetLayout.clampZoom(0.1f), 0.001f)
        assertEquals(SpreadsheetLayout.MAX_ZOOM, SpreadsheetLayout.clampZoom(9.0f), 0.001f)
        assertEquals(1.4f, SpreadsheetLayout.clampZoom(1.4f), 0.001f)

        val lookup = SpreadsheetLayout.buildMergeLookup(
            listOf(
                MergedCellRange(startRow = 0, startCol = 0, endRow = 0, endCol = 2),
                MergedCellRange(startRow = 2, startCol = 1, endRow = 3, endCol = 1),
            ),
        )
        assertEquals(3 to 1, lookup.spanAt[0 to 0])
        assertTrue((0 to 1) in lookup.hiddenCells)
        assertTrue((0 to 2) in lookup.hiddenCells)
        assertFalse((0 to 3) in lookup.hiddenCells)
        assertEquals(1 to 2, lookup.spanAt[2 to 1])
    }
}
