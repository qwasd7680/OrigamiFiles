package com.origami.files

import androidx.compose.ui.graphics.Color
import com.origami.files.ui.theme.ColorStyle
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.FileTypeStyle
import com.origami.files.ui.theme.buildAppColorScheme
import com.origami.files.ui.theme.hueDistance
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
    fun errorHueAvoidanceKeepsMinimum35DegreeDistance() {
        val errorHue = 25.0
        val adjusted = FileTypeStyle.avoidErrorHue(hue = 30.0, errorHue = errorHue)
        assertTrue(
            "Expected >= 35° from error hue, got ${hueDistance(adjusted, errorHue)}",
            hueDistance(adjusted, errorHue) >= 35.0,
        )
    }

    @Test
    fun monochromeStyleProducesNeutralDistinctBadgePlates() {
        val scheme = buildAppColorScheme(Color(0xFF007AFF), isDark = false, style = ColorStyle.MONOCHROME)
        val img = FileTypeStyle.badgeColorsFor(FileCategory.IMAGE, scheme, isDark = false, style = ColorStyle.MONOCHROME)
        val vid = FileTypeStyle.badgeColorsFor(FileCategory.VIDEO, scheme, isDark = false, style = ColorStyle.MONOCHROME)
        assertTrue(img.plate != vid.plate)
    }
}
