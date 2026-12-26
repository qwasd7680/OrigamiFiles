package com.origami.files.ui.theme

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.materialkolor.PaletteStyle
import com.materialkolor.material3.dynamicColorScheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// Perceptual color math (CIE L*a*b* / LCh approximation used for tone clamping,
// chroma caps, hue rotation, and pure-black shifting without pulling in internal HCT classes).
internal data class Lab(val l: Double, val a: Double, val b: Double)
internal data class Lch(val l: Double, val c: Double, val h: Double)

private fun srgbToLinear(c: Double): Double =
    if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

private fun linearToSrgb(c: Double): Double {
    val clamped = c.coerceIn(0.0, 1.0)
    return if (clamped <= 0.0031308) 12.92 * clamped else 1.055 * clamped.pow(1.0 / 2.4) - 0.055
}

private fun fLab(t: Double): Double =
    if (t > 0.008856) t.pow(1.0 / 3.0) else 7.787 * t + 16.0 / 116.0

private fun fLabInv(t: Double): Double {
    val t3 = t * t * t
    return if (t3 > 0.008856) t3 else (t - 16.0 / 116.0) / 7.787
}

internal fun argbToLch(argb: Int): Lch {
    val r = srgbToLinear(((argb shr 16) and 0xFF) / 255.0)
    val g = srgbToLinear(((argb shr 8) and 0xFF) / 255.0)
    val b = srgbToLinear((argb and 0xFF) / 255.0)
    val x = (0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / 0.95047
    val y = (0.2126729 * r + 0.7151522 * g + 0.0721750 * b) / 1.00000
    val z = (0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / 1.08883
    val fx = fLab(x)
    val fy = fLab(y)
    val fz = fLab(z)
    val l = (116.0 * fy - 16.0).coerceIn(0.0, 100.0)
    val a = 500.0 * (fx - fy)
    val bb = 200.0 * (fy - fz)
    val c = hypot(a, bb)
    val h = ((atan2(bb, a) * 180.0 / PI) + 360.0) % 360.0
    return Lch(l, c, h)
}

internal fun lchToColor(lch: Lch): Color {
    val l = lch.l.coerceIn(0.0, 100.0)
    val c = lch.c.coerceAtLeast(0.0)
    val hRad = lch.h * PI / 180.0
    val a = c * cos(hRad)
    val b = c * sin(hRad)
    val fy = (l + 16.0) / 116.0
    val fx = fy + a / 500.0
    val fz = fy - b / 200.0
    val x = fLabInv(fx) * 0.95047
    val y = fLabInv(fy) * 1.00000
    val z = fLabInv(fz) * 1.08883
    val rl = 3.2404542 * x - 1.5371385 * y - 0.4985314 * z
    val gl = -0.9692660 * x + 1.8760108 * y + 0.0415560 * z
    val bl = 0.0556434 * x - 0.2040259 * y + 1.0572252 * z
    return Color(
        red = linearToSrgb(rl).toFloat(),
        green = linearToSrgb(gl).toFloat(),
        blue = linearToSrgb(bl).toFloat(),
        alpha = 1f,
    )
}

internal fun toneOf(color: Color): Double = argbToLch(color.toArgb()).l
internal fun hueOf(color: Color): Double = argbToLch(color.toArgb()).h
internal fun chromaOf(color: Color): Double = argbToLch(color.toArgb()).c

internal fun Color.shiftTone(delta: Double): Color {
    val lch = argbToLch(toArgb())
    return lchToColor(lch.copy(l = (lch.l + delta).coerceIn(0.0, 100.0)))
}

internal fun Color.withToneAndMaxChroma(
    tone: Double,
    maxChroma: Double,
    overrideChroma: Double? = null,
    overrideHue: Double? = null,
): Color {
    val lch = argbToLch(toArgb())
    return lchToColor(
        Lch(
            l = tone.coerceIn(0.0, 100.0),
            c = overrideChroma ?: min(lch.c, maxChroma),
            h = overrideHue ?: lch.h,
        ),
    )
}

internal fun toneColorOf(
    argb: Int,
    tone: Double,
    maxChroma: Double = Double.MAX_VALUE,
): Color {
    val lch = argbToLch(argb)
    return lchToColor(
        lch.copy(
            l = tone.coerceIn(0.0, 100.0),
            c = min(lch.c, maxChroma),
        ),
    )
}

internal fun hueDistance(a: Double, b: Double): Double {
    val diff = ((a - b + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
    return abs(diff)
}

private const val PAPER_CHROMA_LIGHT = 1.5
private const val SURFACE_CHROMA = 3.0
private const val OUTLINE_VARIANT_CHROMA = 4.0
private const val TINT_DIVISOR = 6.0
private const val MAX_TINT_CHROMA = 10.0
private const val PRIMARY_CONTAINER_CHROMA = 48.0
private const val DARK_ON_SURFACE_TONE = 97.0
private const val DARK_CARD_TONE = 15.0
private const val DARK_BLOCK_TONE = 21.0
private const val DARK_INSET_TONE = 27.0
private const val MIN_ACCENT_TONE = 35.0
private const val MAX_ACCENT_TONE = 60.0
private const val DARK_ACCENT_LIFT = 3.0
private const val MIN_DARK_ACCENT_TONE = 50.0
private const val MAX_DARK_ACCENT_TONE = 75.0

fun buildAppColorScheme(
    seedColor: Color,
    isDark: Boolean,
    style: ColorStyle,
    pureBlack: Boolean = false,
): ColorScheme {
    val paletteStyle = when (style) {
        ColorStyle.VIVID, ColorStyle.TINTED -> PaletteStyle.Content
        ColorStyle.SOFT -> PaletteStyle.TonalSpot
        ColorStyle.MONOCHROME -> PaletteStyle.Monochrome
    }
    val base = dynamicColorScheme(
        seedColor = seedColor,
        isDark = isDark,
        isAmoled = false,
        style = paletteStyle,
    )
    val seedLch = argbToLch(seedColor.toArgb())
    val tintChroma = if (style == ColorStyle.TINTED) {
        min(seedLch.c / TINT_DIVISOR, MAX_TINT_CHROMA)
    } else {
        null
    }
    val paperChroma = if (isDark) SURFACE_CHROMA else PAPER_CHROMA_LIGHT

    fun neutral(color: Color, maxChroma: Double, darkTone: Double? = null): Color {
        val current = argbToLch(color.toArgb())
        val targetTone = if (isDark && darkTone != null) darkTone else current.l
        val targetChroma = if (style == ColorStyle.MONOCHROME) {
            0.0
        } else {
            tintChroma ?: min(current.c, maxChroma)
        }
        return lchToColor(
            Lch(
                l = targetTone,
                c = targetChroma,
                h = if (tintChroma != null) seedLch.h else current.h,
            ),
        )
    }

    val adjustedPrimary: Color
    val adjustedOnPrimary: Color
    if (style == ColorStyle.VIVID || style == ColorStyle.TINTED) {
        val targetTone = if (isDark) {
            (seedLch.l + DARK_ACCENT_LIFT).coerceIn(MIN_DARK_ACCENT_TONE, MAX_DARK_ACCENT_TONE)
        } else {
            seedLch.l.coerceIn(MIN_ACCENT_TONE, MAX_ACCENT_TONE)
        }
        adjustedPrimary = if (abs(targetTone - seedLch.l) < 0.5) {
            seedColor
        } else {
            lchToColor(seedLch.copy(l = targetTone))
        }
        adjustedOnPrimary = run {
            val argb = adjustedPrimary.toArgb()
            val whiteContrast = com.origami.files.data.AlbumPaletteExtractor.contrastRatio(0xFFFFFFFF.toInt(), argb)
            val dark = lchToColor(seedLch.copy(l = 10.0))
            val darkContrast = com.origami.files.data.AlbumPaletteExtractor.contrastRatio(dark.toArgb(), argb)
            if (whiteContrast >= darkContrast) Color.White else dark
        }
    } else {
        adjustedPrimary = base.primary
        adjustedOnPrimary = base.onPrimary
    }

    val primaryContainer = toneColorOf(
        argb = base.primaryContainer.toArgb(),
        tone = if (isDark) 30.0 else 90.0,
        maxChroma = if (style == ColorStyle.MONOCHROME) 0.0 else PRIMARY_CONTAINER_CHROMA,
    )
    val onPrimaryContainer = toneColorOf(
        argb = base.onPrimaryContainer.toArgb(),
        tone = if (isDark) 90.0 else 30.0,
        maxChroma = if (style == ColorStyle.MONOCHROME) 0.0 else PRIMARY_CONTAINER_CHROMA,
    )

    val tuned = base.copy(
        primary = adjustedPrimary,
        onPrimary = adjustedOnPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        onSurface = if (isDark) {
            base.onSurface.withToneAndMaxChroma(
                tone = DARK_ON_SURFACE_TONE,
                maxChroma = if (style == ColorStyle.MONOCHROME) 0.0 else SURFACE_CHROMA,
            )
        } else {
            base.onSurface
        },
        surface = neutral(base.surface, paperChroma),
        surfaceBright = neutral(base.surfaceBright, paperChroma),
        surfaceContainerLowest = neutral(base.surfaceContainerLowest, SURFACE_CHROMA),
        surfaceContainerLow = neutral(base.surfaceContainerLow, SURFACE_CHROMA),
        surfaceContainer = neutral(base.surfaceContainer, SURFACE_CHROMA, DARK_CARD_TONE),
        surfaceContainerHigh = neutral(base.surfaceContainerHigh, SURFACE_CHROMA, DARK_BLOCK_TONE),
        surfaceContainerHighest = neutral(base.surfaceContainerHighest, SURFACE_CHROMA, DARK_INSET_TONE),
        outlineVariant = neutral(base.outlineVariant, OUTLINE_VARIANT_CHROMA),
    )

    return if (pureBlack && isDark) tuned.toPureBlack() else tuned
}

fun ColorScheme.toPureBlack(): ColorScheme {
    val shift = toneOf(surface)
    fun lower(c: Color): Color = c.shiftTone(-shift)
    return copy(
        surface = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = lower(surfaceContainerLow),
        surfaceContainer = lower(surfaceContainer),
        surfaceContainerHigh = lower(surfaceContainerHigh),
        surfaceContainerHighest = lower(surfaceContainerHighest),
        surfaceBright = lower(surfaceBright),
    )
}

fun ColorScheme.elevatedForDark(isDark: Boolean): ColorScheme {
    if (!isDark) return this
    val lift = toneOf(surfaceContainer) - toneOf(surface)
    val highestLift = toneOf(surfaceContainerHighest) - toneOf(surfaceContainerHigh)
    return copy(
        surface = surfaceContainer,
        surfaceBright = surfaceBright.shiftTone(lift),
        surfaceContainerLowest = surfaceContainerLowest.shiftTone(lift),
        surfaceContainerLow = surfaceContainerLow.shiftTone(lift),
        surfaceContainer = surfaceContainerHigh,
        surfaceContainerHigh = surfaceContainerHighest,
        surfaceContainerHighest = surfaceContainerHighest.shiftTone(max(highestLift, 4.0)),
    )
}

@Composable
fun resolveSeedColor(settings: ThemeSettings, isDark: Boolean): Color {
    val explicit = settings.seedColorOrNull()
    if (explicit != null) return explicit
    val context = LocalContext.current
    return remember(isDark) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val sys = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            sys.primary
        } else {
            DefaultBrandSeedColor
        }
    }
}

@Composable
fun rememberAppColorScheme(settings: ThemeSettings, isDark: Boolean): ColorScheme {
    val seed = resolveSeedColor(settings, isDark)
    return remember(seed, isDark, settings.colorStyle, settings.pureBlack) {
        buildAppColorScheme(
            seedColor = seed,
            isDark = isDark,
            style = settings.colorStyle,
            pureBlack = settings.pureBlack,
        )
    }
}
