package com.origami.files.ui.screens.preview

import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.data.font.WebFontDecoder
import com.origami.files.data.office.DocBlock
import com.origami.files.data.office.DocRun
import com.origami.files.data.office.DocxParser
import com.origami.files.data.office.ParsedDocument
import com.origami.files.data.office.WordFontMetrics
import com.origami.files.data.office.WordPaginator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class WordTypefacesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun compatibleFacesAreAvailableOfflineAndControlDifferentLetterWidths() = runBlocking {
        val runs = listOf("Calibri", "Times New Roman", "Arial", "Cambria").flatMap { family ->
            (0..3).map { style ->
                DocRun("Word layout", fontFamily = family, bold = style and 1 != 0, italic = style and 2 != 0)
            }
        }
        val doc = ParsedDocument.Word(listOf(DocBlock.Paragraph(runs)), subtitle = "DOCX")
        val fonts = WordTypefaces.prepare(context, File(context.cacheDir, "no-input"), doc)
        assertTrue(WordFontMetrics.known("calibri"))
        val paint = Paint(Paint.LINEAR_TEXT_FLAG or Paint.ANTI_ALIAS_FLAG).also { it.textSize = 128f }
        for (run in runs) {
            val face = fonts.typeface(run)
            assertNotEquals(run.fontFamily, Typeface.defaultFromStyle(face.style), face)
            assertEquals(run.fontFamily, run.bold, face.isBold)
            assertEquals(run.fontFamily, run.italic, face.isItalic)
            paint.typeface = face
            val text = "WMil 1234567890"
            val measured = fonts.advances(run.copy(text = text)).sum()
            assertEquals(run.fontFamily, measured, paint.measureText(text) / paint.textSize, .15f)
        }
        assertFalse(context.cacheDir.listFiles().orEmpty().any { it.name.startsWith("reader-") })
    }

    @Test fun fallbackTypefaceAndCombiningTextAreMeasuredByTheSamePaint() = runBlocking {
        val run = DocRun("Nai\u0308ve 7", fontFamily = "MissingTestFamily")
        val doc = ParsedDocument.Word(listOf(DocBlock.Paragraph(listOf(run))), subtitle = "word")
        val faces = WordTypefaces.prepare(context, File(context.cacheDir, "no-input"), doc)
        val paint = Paint(Paint.LINEAR_TEXT_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            typeface = faces.typeface(run)
            textSize = 256f
        }
        assertEquals(paint.measureText(run.text) / 256f, faces.advances(run).sum(), .02f)
        assertTrue(WordPaginator(faces).layout(doc).isNotEmpty())
    }

    @Test fun documentLanguageControlsFallbackForms() {
        assertEquals(Locale.SIMPLIFIED_CHINESE, DocRun("字", eastAsianLanguage = "zh-cn").wordLocale())
        assertEquals(Locale.TRADITIONAL_CHINESE, DocRun("字", eastAsianLanguage = "zh-tw").wordLocale())
        assertEquals(Locale.JAPANESE, DocRun("字", eastAsianLanguage = "ja-jp").wordLocale())
    }

    @Test fun embeddedFaceIsLocalToOneDocumentAndDamagedDataFallsBack() = runBlocking {
        val docx = File.createTempFile("face-test-", ".docx", context.cacheDir)
        val source = File.createTempFile("face-test-", ".woff2", context.cacheDir)
        try {
            context.assets.open("word-fonts/tinos-400-normal.woff2").use { input ->
                source.outputStream().use { input.copyTo(it) }
            }
            val font = WebFontDecoder.use(source, context.cacheDir) { it.readBytes() }
            for ((bytes, valid) in listOf(font to true, ByteArray(150) to false)) {
                ZipOutputStream(docx.outputStream()).use { zip ->
                    fun part(path: String, data: ByteArray) {
                        zip.putNextEntry(ZipEntry("word/$path"))
                        zip.write(data)
                        zip.closeEntry()
                    }
                    val ns = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                    val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
                    part("document.xml", """
                        <w:document xmlns:w="$ns"><w:body><w:p><w:r>
                          <w:rPr><w:rFonts w:ascii="Document Example"/></w:rPr><w:t>Example</w:t>
                        </w:r></w:p></w:body></w:document>
                    """.toByteArray())
                    part("fontTable.xml", """
                        <w:fonts xmlns:w="$ns" xmlns:r="$rel"><w:font w:name="Document Example">
                            <w:embedRegular r:id="r1"/>
                        </w:font></w:fonts>
                    """.toByteArray())
                    part("_rels/fontTable.xml.rels", """
                        <Relationships><Relationship Id="r1" Target="fonts/example.ttf" Type="$rel/font"/></Relationships>
                    """.toByteArray())
                    part("fonts/example.ttf", bytes)
                }
                val book = DocxParser.parse(docx)
                val run = (book.blocks.single() as DocBlock.Paragraph).runs.single()
                val faces = WordTypefaces.prepare(context, docx, book)
                assertEquals(valid && Build.VERSION.SDK_INT >= 29, faces.usesDocumentFont(run))
                assertTrue(faces.advances(run).sum() > 0f)
                assertEquals(1, WordPaginator(faces).layout(book).size)
            }
        } finally {
            source.delete()
            docx.delete()
        }
    }
}
