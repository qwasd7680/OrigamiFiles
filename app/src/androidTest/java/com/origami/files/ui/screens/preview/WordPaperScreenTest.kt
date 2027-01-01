package com.origami.files.ui.screens.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.office.DocBlock
import com.origami.files.data.office.DocPageLayout
import com.origami.files.data.office.DocRun
import com.origami.files.data.office.PaperInk
import com.origami.files.data.office.WordSheet
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class WordPaperScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun button(id: Int) = compose.onNodeWithContentDescription(context.getString(id))

    @Test fun opensTheDocxDirectlyAndZoomAndDarkModeKeepTheSamePages() {
        val sample = File.createTempFile("native-paper-", ".docx", context.cacheDir)
        try {
            ZipOutputStream(sample.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("word/document.xml"))
                zip.write("""
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        <w:p><w:r><w:t>Cover</w:t><w:br w:type="page"/></w:r></w:p>
                        <w:p><w:r><w:t>Second</w:t><w:br w:type="column"/><w:t>Another column</w:t></w:r></w:p>
                        <w:sectPr><w:cols w:num="2" w:sep="1"/></w:sectPr>
                      </w:body>
                    </w:document>
                """.trimIndent().toByteArray())
                zip.closeEntry()
            }
            val item = FileItem(sample.path, sample.name, false, sample.length(), sample.lastModified())
            compose.setContent {
                OrigamiTheme(ThemeSettings()) { OfficePreviewScreen(item, onClose = {}) }
            }
            compose.waitUntil(15_000) {
                compose.onAllNodes(hasText("1 / 2")).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Cover").assertIsDisplayed()
            button(R.string.office_prev_page).assertIsNotEnabled()
            button(R.string.office_next_page).performClick()
            compose.onNodeWithText("2 / 2").assertIsDisplayed()
            compose.onNodeWithText("Another column", substring = true).performTouchInput { doubleClick() }
            button(R.string.office_paper_dark).performClick()
            compose.onNodeWithText("Second", substring = true).assertIsDisplayed()
            compose.onNodeWithText("2 / 2").assertIsDisplayed()
            button(R.string.office_paper_light).performClick()
            button(R.string.office_prev_page).performClick()
            compose.onNodeWithText("Cover").assertIsDisplayed()
        } finally {
            sample.delete()
        }
    }

    @Test fun paperPainterDrawsTextColumnsAndPicturesInPageCoordinates() {
        val pic = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.RED) }
        val sheet = WordSheet(
            DocPageLayout(widthPt = 300f, heightPt = 400f),
            listOf(
                PaperInk.Text(12f, 24f, 75f, 18f, DocRun("Sample")),
                PaperInk.Box(149f, 10f, 2f, 350f, Color.BLACK, fill = true),
                PaperInk.Picture(180f, 30f, 64f, 40f, DocBlock.Image("image")),
            ),
        )
        for (scale in 1..2) {
            val bitmap = Bitmap.createBitmap(300 * scale, 400 * scale, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.scale(scale.toFloat(), scale.toFloat())
            WordPainter().draw(canvas, sheet, mapOf("image" to pic), false)
            assertEquals(Color.WHITE, bitmap.getPixel(30 * scale, 270 * scale))
            assertEquals(Color.RED, bitmap.getPixel(210 * scale, 47 * scale))
            assertEquals(Color.BLACK, bitmap.getPixel(150 * scale, 88 * scale))
            assertTrue((22..45).any { y ->
                (12..90).any { x -> bitmap.getPixel(x * scale, y * scale) != Color.WHITE }
            })
            bitmap.recycle()
        }
        pic.recycle()
    }
}
