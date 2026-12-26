package com.origami.files

import androidx.compose.ui.graphics.Color
import com.origami.files.ui.theme.ColorStyle
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.FileTypeStyle
import com.origami.files.ui.theme.ListIconStyle
import com.origami.files.ui.theme.buildAppColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileTypeStyleTest {
    @Test
    fun mapsAllPrimaryCategoriesByExtension() {
        assertEquals(FileCategory.FOLDER, FileCategory.fromFileName("Docs", isDirectory = true))
        assertEquals(FileCategory.IMAGE, FileCategory.fromFileName("photo.HEIC", isDirectory = false))
        assertEquals(FileCategory.VIDEO, FileCategory.fromFileName("clip.mkv", isDirectory = false))
        assertEquals(FileCategory.AUDIO, FileCategory.fromFileName("song.flac", isDirectory = false))
        assertEquals(FileCategory.PDF, FileCategory.fromFileName("report.pdf", isDirectory = false))
        assertEquals(FileCategory.DOCUMENT, FileCategory.fromFileName("notes.md", isDirectory = false))
        assertEquals(FileCategory.SPREADSHEET, FileCategory.fromFileName("budget.xlsx", isDirectory = false))
        assertEquals(FileCategory.PRESENTATION, FileCategory.fromFileName("slides.pptx", isDirectory = false))
        assertEquals(FileCategory.ARCHIVE, FileCategory.fromFileName("bundle.zip", isDirectory = false))
        assertEquals(FileCategory.CODE, FileCategory.fromFileName("Main.kt", isDirectory = false))
        assertEquals(FileCategory.APK, FileCategory.fromFileName("app.apk", isDirectory = false))
        assertEquals(FileCategory.APK, FileCategory.fromFileName("app.apk.1", isDirectory = false))
        assertEquals(FileCategory.APK, FileCategory.fromFileName("app.APK.1", isDirectory = false))
        assertEquals(FileCategory.APK, FileCategory.fromExtension("apk.1"))
        assertEquals(FileCategory.APK, FileCategory.fromExtension(".APK.1"))
        assertEquals("apk.1", FileCategory.extensionOf("app.APK.1"))
        assertEquals(FileCategory.EBOOK, FileCategory.fromFileName("book.epub", isDirectory = false))
        assertEquals(FileCategory.FONT, FileCategory.fromFileName("Inter.ttf", isDirectory = false))
        assertEquals(FileCategory.OTHER, FileCategory.fromFileName("mystery.xyz123", isDirectory = false))
    }

    @Test
    fun categoryColorsStayFixedRegardlessOfSeedColor() {
        val redSeedLight = buildAppColorScheme(Color(0xFFF44847), isDark = false, style = ColorStyle.VIVID)
        val blueSeedLight = buildAppColorScheme(Color(0xFF007AFF), isDark = false, style = ColorStyle.VIVID)
        val redSeedDark = buildAppColorScheme(Color(0xFFF44847), isDark = true, style = ColorStyle.VIVID)

        val pdfRed = FileTypeStyle.badgeColorsFor(FileCategory.PDF, redSeedLight, isDark = false, style = ColorStyle.VIVID)
        val pdfBlue = FileTypeStyle.badgeColorsFor(FileCategory.PDF, blueSeedLight, isDark = false, style = ColorStyle.VIVID)
        val pdfDark = FileTypeStyle.badgeColorsFor(FileCategory.PDF, redSeedDark, isDark = true, style = ColorStyle.VIVID)

        assertEquals(Color(0xFFFF3B30), pdfRed.plate)
        assertEquals(pdfRed.plate, pdfBlue.plate)
        assertEquals(Color(0xFFFF453A), pdfDark.plate)
    }

    @Test
    fun allThreeListIconStylesReturnExpectedPlateAndInk() {
        val scheme = buildAppColorScheme(Color(0xFF007AFF), isDark = false, style = ColorStyle.VIVID)
        val solid = FileTypeStyle.badgeColorsFor(
            FileCategory.PDF,
            scheme,
            isDark = false,
            style = ColorStyle.VIVID,
            iconStyle = ListIconStyle.SOLID,
        )
        val soft = FileTypeStyle.badgeColorsFor(
            FileCategory.PDF,
            scheme,
            isDark = false,
            style = ColorStyle.VIVID,
            iconStyle = ListIconStyle.SOFT,
            surfaceColor = Color.White,
        )
        val linear = FileTypeStyle.badgeColorsFor(
            FileCategory.PDF,
            scheme,
            isDark = false,
            style = ColorStyle.VIVID,
            iconStyle = ListIconStyle.LINEAR,
        )

        assertEquals(Color(0xFFFF3B30), solid.plate)
        assertEquals(Color(0xFFFF3B30), soft.ink)
        assertTrue(soft.plate != solid.plate && soft.plate != Color.Transparent)
        assertEquals(Color.Transparent, linear.plate)
        assertEquals(scheme.onSurfaceVariant, linear.ink)
    }

    @Test
    fun monochromeStyleProducesNeutralDistinctBadgePlates() {
        val scheme = buildAppColorScheme(Color(0xFF007AFF), isDark = false, style = ColorStyle.MONOCHROME)
        val img = FileTypeStyle.badgeColorsFor(FileCategory.IMAGE, scheme, isDark = false, style = ColorStyle.MONOCHROME)
        val vid = FileTypeStyle.badgeColorsFor(FileCategory.VIDEO, scheme, isDark = false, style = ColorStyle.MONOCHROME)
        assertTrue(img.plate != vid.plate)
    }
}
