package com.origami.files.data.office

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OfficeDocumentParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun writeZip(fileName: String, entries: Map<String, ByteArray>): File {
        val file = tempFolder.newFile(fileName)
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return file
    }

    private fun workbook(sheet: String) = writeZip("preview.xlsx", mapOf(
        "xl/workbook.xml" to """<workbook><sheets><sheet name="Test"/></sheets></workbook>""".toByteArray(),
        "xl/worksheets/sheet1.xml" to sheet.toByteArray(),
    ))

    @Test fun truncatedWorksheetKeepsMergeRecordsAfterSheetData() {
        val file = workbook("""
            <worksheet><sheetData>
              <row r="1"><c r="A1"><v>1</v></c></row>
              <row r="2"><c r="B2"><v>2</v></c></row>
              <row r="2001"><c r="A2001"><v>3</v></c></row>
            </sheetData><mergeCells count="1"><mergeCell ref="A1:B1"/></mergeCells></worksheet>
        """.trimIndent())
        val sheet = XlsxParser.parse(file).sheets.single()
        assertTrue(sheet.truncated)
        assertEquals(2, sheet.rows.size)
        assertEquals(listOf(MergedCellRange(0, 0, 0, 1)), sheet.mergedCells)
    }

    @Test fun oversizedWorksheetIsRejectedEvenWhenOnlyTheFirstRowsAreVisible() {
        val file = tempFolder.newFile("large.xlsx")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("xl/workbook.xml"))
            zip.write("""<workbook><sheets><sheet name="Large"/></sheets></workbook>""".toByteArray())
            zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zip.write("""<worksheet><sheetData><row r="2001"/></sheetData>""".toByteArray())
            val padding = ByteArray(8192) { 32 }
            repeat(OfficeXmlUtils.MAX_XML_BYTES / padding.size) { zip.write(padding) }
            zip.write("</worksheet>".toByteArray())
        }
        assertTrue(OfficeDocumentParser.parse(file).exceptionOrNull() is IllegalStateException)
    }

    @Test fun oversizedSharedStringIsRejected() {
        val value = "x".repeat(32_768)
        val file = writeZip("shared.xlsx", mapOf(
            "xl/workbook.xml" to """<workbook><sheets><sheet name="Test"/></sheets></workbook>""".toByteArray(),
            "xl/sharedStrings.xml" to "<sst><si><t>$value</t></si></sst>".toByteArray(),
            "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row><c t="s"><v>0</v></c></row></sheetData></worksheet>""".toByteArray(),
        ))
        assertTrue(OfficeDocumentParser.parse(file).exceptionOrNull() is IllegalStateException)
    }

    @Test fun inlineTextLimitAppliesAcrossRichTextRuns() {
        val run = "x".repeat(16_384)
        val file = workbook("""
            <worksheet><sheetData><row r="1"><c r="A1" t="inlineStr">
              <is><r><t>$run</t></r><r><t>$run</t></r></is>
            </c></row></sheetData></worksheet>
        """.trimIndent())
        assertTrue(OfficeDocumentParser.parse(file).exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun parsesXlsxWithSharedStringsFormulasDatesStylesAndMergedCells() {
        val file = writeZip(
            "report.xlsx",
            mapOf(
                "xl/workbook.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                              xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <sheets>
                        <sheet name="汇总" sheetId="1" r:id="rId1"/>
                      </sheets>
                    </workbook>
                """.trimIndent().toByteArray(),
                "xl/_rels/workbook.xml.rels" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                    </Relationships>
                """.trimIndent().toByteArray(),
                "xl/sharedStrings.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="2" uniqueCount="2">
                      <si><t>项目</t></si>
                      <si><t>金额</t></si>
                    </sst>
                """.trimIndent().toByteArray(),
                "xl/styles.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <fonts count="2">
                        <font><sz val="11"/></font>
                        <font><b/><color rgb="FF112233"/></font>
                      </fonts>
                      <fills count="3">
                        <fill><patternFill patternType="none"/></fill>
                        <fill><patternFill patternType="gray125"/></fill>
                        <fill><patternFill patternType="solid"><fgColor rgb="FFEEEEEE"/></patternFill></fill>
                      </fills>
                      <cellXfs count="3">
                        <xf numFmtId="0" fontId="0" fillId="0"/>
                        <xf numFmtId="0" fontId="1" fillId="2"/>
                        <xf numFmtId="14" fontId="0" fillId="0"/>
                      </cellXfs>
                    </styleSheet>
                """.trimIndent().toByteArray(),
                "xl/worksheets/sheet1.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <sheetData>
                        <row r="1">
                          <c r="A1" t="s" s="1"><v>0</v></c>
                          <c r="B1" t="s" s="1"><v>1</v></c>
                        </row>
                        <row r="2">
                          <c r="A2" t="inlineStr"><is><t>苹果</t></is></c>
                          <c r="B2"><f>10+20</f><v>30</v></c>
                        </row>
                        <row r="3">
                          <c r="A3" s="2"><v>45658</v></c>
                          <c r="C3"><v>99.5</v></c>
                        </row>
                      </sheetData>
                      <mergeCells count="1">
                        <mergeCell ref="A1:B1"/>
                      </mergeCells>
                    </worksheet>
                """.trimIndent().toByteArray(),
            ),
        )

        val result = OfficeDocumentParser.parse(file, "xlsx").getOrThrow()
        assertTrue(result is ParsedDocument.Spreadsheet)
        val sheet = (result as ParsedDocument.Spreadsheet).sheets.single()
        assertEquals("汇总", sheet.name)
        assertEquals(3, sheet.rows.size)
        assertEquals(3, sheet.columnCount)
        assertEquals("项目", sheet.rows[0][0].text)
        assertTrue(sheet.rows[0][0].bold)
        assertEquals(0xFFEEEEEE.toInt(), sheet.rows[0][0].backgroundArgb)
        assertEquals("苹果", sheet.rows[1][0].text)
        assertEquals("30", sheet.rows[1][1].text)
        assertEquals("=10+20", sheet.rows[1][1].formula)
        assertTrue(sheet.rows[1][1].isNumeric)
        assertEquals("2025-01-01", sheet.rows[2][0].text)
        assertFalse(sheet.rows[2][0].isNumeric)
        assertEquals("99.5", sheet.rows[2][2].text)
        assertEquals(1, sheet.mergedCells.size)
    }

    @Test
    fun parsesCsvWithQuotedCommasEscapesAndBom() {
        val file = tempFolder.newFile("data.csv")
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val body = "名称,描述,价格\r\n\"苹果,红富士\",\"包含\"\"引号\"\"\",12.5\r\n香蕉,黄,6\r\n".toByteArray(Charsets.UTF_8)
        file.writeBytes(bom + body)

        val result = OfficeDocumentParser.parse(file, "csv").getOrThrow()
        val sheet = (result as ParsedDocument.Spreadsheet).sheets.single()
        assertEquals(3, sheet.rows.size)
        assertEquals("名称", sheet.rows[0][0].text)
        assertEquals("苹果,红富士", sheet.rows[1][0].text)
        assertEquals("包含\"引号\"", sheet.rows[1][1].text)
        assertTrue(sheet.rows[1][2].isNumeric)
    }

    @Test
    fun parsesDocxWithHeadingRunsListTableAndEmbeddedImage() {
        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val file = writeZip(
            "sample.docx",
            mapOf(
                "word/styles.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:style w:type="paragraph" w:styleId="Heading1">
                        <w:name w:val="heading 1"/>
                      </w:style>
                    </w:styles>
                """.trimIndent().toByteArray(),
                "word/_rels/document.xml.rels" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rIdImg1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image1.png"/>
                    </Relationships>
                """.trimIndent().toByteArray(),
                "word/document.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                                xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                                xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                      <w:body>
                        <w:p>
                          <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                          <w:r><w:t>文档标题</w:t></w:r>
                        </w:p>
                        <w:p>
                          <w:r><w:rPr><w:b/><w:i/><w:color w:val="FF0000"/></w:rPr><w:t>重点内容</w:t></w:r>
                        </w:p>
                        <w:tbl>
                          <w:tr>
                            <w:tc><w:p><w:r><w:t>表头A</w:t></w:r></w:p></w:tc>
                            <w:tc><w:p><w:r><w:t>表头B</w:t></w:r></w:p></w:tc>
                          </w:tr>
                        </w:tbl>
                        <w:p>
                          <w:r>
                            <w:drawing>
                              <a:blip r:embed="rIdImg1"/>
                            </w:drawing>
                          </w:r>
                        </w:p>
                      </w:body>
                    </w:document>
                """.trimIndent().toByteArray(),
                "word/media/image1.png" to fakePng,
            ),
        )

        val doc = OfficeDocumentParser.parse(file, "docx").getOrThrow() as ParsedDocument.Word
        assertEquals(4, doc.blocks.size)
        val heading = doc.blocks[0] as DocBlock.Heading
        assertEquals(1, heading.level)
        assertEquals("文档标题", heading.runs.single().text)

        val para = doc.blocks[1] as DocBlock.Paragraph
        assertTrue(para.runs.single().bold)
        assertTrue(para.runs.single().italic)
        assertEquals(0xFFFF0000.toInt(), para.runs.single().colorArgb)

        val table = doc.blocks[2] as DocBlock.Table
        assertEquals(2, table.rows.first().cells.size)

        val image = doc.blocks[3] as DocBlock.Image
        assertNotNull(doc.imageBytes[image.mediaKey])
    }

    @Test
    fun parsesPptxSlidesAspectRatioTextBoxesAndNotes() {
        val file = writeZip(
            "deck.pptx",
            mapOf(
                "ppt/presentation.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <p:sldSz cx="12192000" cy="6858000"/>
                      <p:sldIdLst>
                        <p:sldId id="256" r:id="rId1"/>
                      </p:sldIdLst>
                    </p:presentation>
                """.trimIndent().toByteArray(),
                "ppt/_rels/presentation.xml.rels" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide1.xml"/>
                    </Relationships>
                """.trimIndent().toByteArray(),
                "ppt/slides/_rels/slide1.xml.rels" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rIdNotes" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide" Target="../notesSlides/notesSlide1.xml"/>
                    </Relationships>
                """.trimIndent().toByteArray(),
                "ppt/slides/slide1.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                           xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                      <p:cSld>
                        <p:spTree>
                          <p:sp>
                            <p:spPr>
                              <a:xfrm><a:off x="609600" y="685800"/><a:ext cx="6096000" cy="1371600"/></a:xfrm>
                              <a:solidFill><a:srgbClr val="112233"/></a:solidFill>
                            </p:spPr>
                            <p:txBody>
                              <a:p><a:r><a:rPr b="1" sz="3200"/><a:t>你好世界</a:t></a:r></a:p>
                            </p:txBody>
                          </p:sp>
                        </p:spTree>
                      </p:cSld>
                    </p:sld>
                """.trimIndent().toByteArray(),
                "ppt/notesSlides/notesSlide1.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                             xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                      <p:cSld><p:spTree><p:sp><p:txBody>
                        <a:p><a:r><a:t>这是演讲者备注</a:t></a:r></a:p>
                      </p:txBody></p:sp></p:spTree></p:cSld>
                    </p:notes>
                """.trimIndent().toByteArray(),
            ),
        )

        val doc = OfficeDocumentParser.parse(file, "pptx").getOrThrow() as ParsedDocument.Presentation
        assertEquals(16f / 9f, doc.aspectRatio, 0.02f)
        assertEquals(1, doc.slides.size)
        val slide = doc.slides.single()
        val box = slide.elements.single() as SlideElement.TextBox
        assertEquals(0xFF112233.toInt(), box.fillArgb)
        assertEquals("你好世界", box.paragraphs.single().runs.single().text)
        assertEquals("这是演讲者备注", slide.notes)
    }

    @Test
    fun parsesRtfWithUnicodeAndSkipsFontTable() {
        val rtf = """{\rtf1\ansi\uc1{\fonttbl{\f0 Arial;}}Hello \u20013?\u25991?\par Second line}"""
        val file = tempFolder.newFile("note.rtf")
        file.writeText(rtf, Charsets.US_ASCII)

        val doc = OfficeDocumentParser.parse(file, "rtf").getOrThrow() as ParsedDocument.Word
        assertEquals(2, doc.blocks.size)
        assertEquals("Hello 中文", (doc.blocks[0] as DocBlock.Paragraph).runs.single().text)
        assertEquals("Second line", (doc.blocks[1] as DocBlock.Paragraph).runs.single().text)
    }

    @Test
    fun parsesOdsRepeatedColumnsAndMalformedFileFailsGracefully() {
        val ods = writeZip(
            "sheet.ods",
            mapOf(
                "content.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                                             xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0"
                                             xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
                      <office:body><office:spreadsheet>
                        <table:table table:name="SheetA">
                          <table:table-row>
                            <table:table-cell table:number-columns-repeated="2"><text:p>X</text:p></table:table-cell>
                          </table:table-row>
                        </table:table>
                      </office:spreadsheet></office:body>
                    </office:document-content>
                """.trimIndent().toByteArray(),
            ),
        )
        val parsed = OfficeDocumentParser.parse(ods, "ods").getOrThrow() as ParsedDocument.Spreadsheet
        assertEquals("SheetA", parsed.sheets.single().name)
        assertEquals(2, parsed.sheets.single().columnCount)
        assertEquals("X", parsed.sheets.single().rows[0][1].text)

        val corrupt = tempFolder.newFile("corrupt.xls")
        corrupt.writeBytes(byteArrayOf(1, 2, 3, 4))
        assertTrue(OfficeDocumentParser.parse(corrupt, "xls").isFailure)
    }

    @Test fun odsKeepsRepeatedEmptyAndCoveredColumns() {
        val ods = writeZip("columns.ods", mapOf("content.xml" to """
            <doc><table><table-row><table-cell><p>A</p></table-cell>
            <table-cell number-columns-repeated="3"/><covered-table-cell/>
            <table-cell><p>F</p></table-cell></table-row></table></doc>""".toByteArray()))
        val doc = OfficeDocumentParser.parse(ods, "ods").getOrThrow() as ParsedDocument.Spreadsheet
        assertEquals(listOf("A", "", "", "", "", "F"), doc.sheets.single().rows.single().map { it.text })
    }

    @Test fun spreadsheetRangesAreBoundedAndTimeCanRollOver() {
        val lookup = SpreadsheetLayout.buildMergeLookup(listOf(
            MergedCellRange(0, 0, 1, 99_999),
            MergedCellRange(-1, 0, 9, 1),
        ))
        assertEquals(OfficeXmlUtils.MAX_SHEET_COLS to 2, lookup.spanAt[0 to 0])
        assertTrue(1 to 1 in lookup.hiddenCells)
        assertEquals("12:00", OfficeXmlUtils.formatExcelNumber("0.5", 20))
        assertEquals("2023-03-16 00:00", OfficeXmlUtils.formatExcelNumber("45000.9999", 22))
    }

    @Test fun rtfUnicodeFallbackIsScopedAndDoesNotEatGroupEnd() {
        val file = tempFolder.newFile("nested.rtf")
        file.writeText("""{\rtf1\ansi\uc1{\uc0\u20013}\u25991?{\u65}B}""")
        val doc = OfficeDocumentParser.parse(file, "rtf").getOrThrow() as ParsedDocument.Word
        assertEquals("中文AB", (doc.blocks.first() as DocBlock.Paragraph).runs.single().text)
    }


    @Test fun oleRejectsMoreAllocationSectorsThanTheFileContains() {
        val file = tempFolder.newFile("incomplete.xls")
        val header = java.nio.ByteBuffer.allocate(1024).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        header.put(byteArrayOf(-48, -49, 17, -32, -95, -79, 26, -31))
        header.putShort(30, 9)
        header.putShort(32, 6)
        header.putInt(44, 2)
        file.writeBytes(header.array())
        val result = OfficeDocumentParser.parse(file, "xls")
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

}
