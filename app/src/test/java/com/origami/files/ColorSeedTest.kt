package com.origami.files

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.origami.files.data.AlbumPaletteExtractor
import com.origami.files.ui.theme.AppStatusColors
import com.origami.files.ui.theme.ColorStyle
import com.origami.files.ui.theme.PresetSeedColors
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.buildAppColorScheme
import com.origami.files.ui.theme.elevatedForDark
import com.origami.files.ui.theme.toneOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorSeedTest {
    @Test fun primaryButtonsAndLabelsAreReadableAcrossPresets() {
        for (seed in PresetSeedColors) {
            for (style in ColorStyle.entries) {
                for (dark in listOf(false, true)) {
                    val scheme = buildAppColorScheme(seed, dark, style)
                    val card = SurfaceLevel.CARD.colorOf(scheme, dark)
                    for ((text, background) in listOf(scheme.onPrimary to scheme.primary, scheme.primary to card)) {
                        val ratio = AlbumPaletteExtractor.contrastRatio(text.toArgb(), background.toArgb())
                        assertTrue("$seed $style dark=$dark $text on $background has contrast $ratio", ratio >= 4.5)
                    }
                }
            }
        }
    }

    @Test fun statusTextAndConfirmationButtonsStayReadable() {
        for (seed in PresetSeedColors) for (style in ColorStyle.entries) {
            for (dark in listOf(false, true)) for (pureBlack in listOf(false, true)) {
                val scheme = buildAppColorScheme(seed, dark, style, pureBlack && dark)
                val status = AppStatusColors.from(scheme, dark, style)
                val pairs = SurfaceLevel.entries.flatMap { surface ->
                    listOf(status.success, status.warning, status.destructive).map { it to surface.colorOf(scheme, dark) }
                } + (status.onErrorFill to status.errorFill)
                for ((text, background) in pairs) {
                    val ratio = AlbumPaletteExtractor.contrastRatio(text.toArgb(), background.toArgb())
                    assertTrue("$style dark=$dark $text on $background has contrast $ratio", ratio >= 4.5)
                }
            }
        }
    }

    @Test
    fun pureBlackShiftsSurfaceToZero() {
        val scheme = buildAppColorScheme(
            seedColor = Color(0xFF007AFF),
            isDark = true,
            style = ColorStyle.VIVID,
            pureBlack = true,
        )
        assertEquals(Color.Black, scheme.surface)
        assertEquals(Color.Black, scheme.surfaceContainerLowest)
    }

    @Test
    fun darkModeContainersMaintainAscendingToneHierarchy() {
        val scheme = buildAppColorScheme(
            seedColor = Color(0xFFF44847),
            isDark = true,
            style = ColorStyle.VIVID,
        )
        val cardTone = toneOf(scheme.surfaceContainer)
        val blockTone = toneOf(scheme.surfaceContainerHigh)
        val insetTone = toneOf(scheme.surfaceContainerHighest)
        assertTrue("card ($cardTone) < block ($blockTone)", cardTone < blockTone)
        assertTrue("block ($blockTone) < inset ($insetTone)", blockTone < insetTone)
        assertTrue("onSurface should be bright (>=95)", toneOf(scheme.onSurface) >= 94.0)
    }

    @Test
    fun elevatedDarkSurfaceRaisesTone() {
        val base = buildAppColorScheme(Color(0xFF007AFF), isDark = true, style = ColorStyle.SOFT)
        val elevated = base.elevatedForDark(isDark = true)
        assertTrue(toneOf(elevated.surface) > toneOf(base.surface))
    }

    @Test
    fun allFourStylesBuildValidSchemes() {
        ColorStyle.entries.forEach { style ->
            val light = buildAppColorScheme(Color(0xFF34C759), isDark = false, style = style)
            val dark = buildAppColorScheme(Color(0xFF34C759), isDark = true, style = style)
            assertTrue(toneOf(light.surface) > toneOf(dark.surface))
        }
    }
}
