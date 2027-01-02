package com.origami.files.ui.theme

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.materialkolor.PaletteStyle
import com.materialkolor.material3.dynamicColorScheme
import com.origami.files.data.AlbumPaletteExtractor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

internal data class Lch(val l: Double, val c: Double, val h: Double)

private fun srgbToLinear(c: Double): Double =
    if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

private fun linearToSrgb(c: Double): Double =
    c.coerceIn(0.0, 1.0).let {
        if (it <= 0.0031308) 12.92 * it else 1.055 * it.pow(1.0 / 2.4) - 0.055
    }

private fun fLab(t: Double): Double =
    if (t > 0.008856) t.pow(1.0 / 3.0) else 7.787 * t + 16.0 / 116.0

private fun fLabInv(t: Double): Double =
    (t * t * t).let { if (it > 0.008856) it else (t - 16.0 / 116.0) / 7.787 }

internal fun argbToLch(argb: Int): Lch {
    val r = srgbToLinear(((argb shr 16) and 0xFF) / 255.0)
    val g = srgbToLinear(((argb shr 8) and 0xFF) / 255.0)
    val b = srgbToLinear((argb and 0xFF) / 255.0)
    val fx = fLab((0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / 0.95047)
    val fy = fLab(0.2126729 * r + 0.7151522 * g + 0.0721750 * b)
    val fz = fLab((0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / 1.08883)
    val a = 500.0 * (fx - fy)
    val bb = 200.0 * (fy - fz)
    return Lch(
        l = (116.0 * fy - 16.0).coerceIn(0.0, 100.0),
        c = hypot(a, bb),
        h = ((atan2(bb, a) * 180.0 / PI) + 360.0) % 360.0,
    )
}

internal fun lchToColor(lch: Lch): Color {
    val l = lch.l.coerceIn(0.0, 100.0)
    val c = lch.c.coerceAtLeast(0.0)
    val hRad = lch.h * PI / 180.0
    val fy = (l + 16.0) / 116.0
    val x = fLabInv(fy + c * cos(hRad) / 500.0) * 0.95047
    val y = fLabInv(fy) * 1.00000
    val z = fLabInv(fy - c * sin(hRad) / 200.0) * 1.08883
    return Color(
        red = linearToSrgb(3.2404542 * x - 1.5371385 * y - 0.4985314 * z).toFloat(),
        green = linearToSrgb(-0.9692660 * x + 1.8760108 * y + 0.0415560 * z).toFloat(),
        blue = linearToSrgb(0.0556434 * x - 0.2040259 * y + 1.0572252 * z).toFloat(),
        alpha = 1f,
    )
}

internal fun toneOf(color: Color): Double = argbToLch(color.toArgb()).l

internal fun hueOf(color: Color): Double = argbToLch(color.toArgb()).h

internal fun Color.shiftTone(delta: Double): Color =
    argbToLch(toArgb()).let { lchToColor(it.copy(l = (it.l + delta).coerceIn(0.0, 100.0))) }

internal fun toneColorOf(argb: Int, tone: Double, maxChroma: Double = Double.MAX_VALUE): Color =
    argbToLch(argb).let {
        lchToColor(it.copy(l = tone.coerceIn(0.0, 100.0), c = min(it.c, maxChroma)))
    }

private const val MIN_TEXT_CONTRAST = 4.5

/** Adjust only low-contrast text pairs, once when the palette is built. */
internal fun Color.readableOn(background: Color, toward: Color): Color {
    val bg = background.toArgb()
    fun readable(color: Color) = AlbumPaletteExtractor.contrastRatio(color.toArgb(), bg) >= MIN_TEXT_CONTRAST
    if (readable(this)) return this
    var low = 0f
    var high = 1f
    repeat(8) {
        val mid = (low + high) / 2f
        if (readable(lerp(this, toward, mid))) high = mid else low = mid
    }
    return lerp(this, toward, high)
}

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
    val tintChroma = if (style == ColorStyle.TINTED) min(seedLch.c / 6.0, 10.0) else null
    val paperChroma = if (isDark) 3.0 else 1.5
    val monoZero = style == ColorStyle.MONOCHROME

    fun neutral(color: Color, maxChroma: Double, darkTone: Double? = null): Color {
        val cur = argbToLch(color.toArgb())
        val tc = if (monoZero) 0.0 else tintChroma ?: min(cur.c, maxChroma)
        return lchToColor(
            Lch(
                l = if (isDark && darkTone != null) darkTone else cur.l,
                c = tc,
                h = if (tintChroma != null) seedLch.h else cur.h,
            ),
        )
    }

    val neutralContainer = neutral(base.surfaceContainer, 3.0, darkTone = 15.0)
    val (adjustedPrimary, adjustedOnPrimary) = if (style == ColorStyle.VIVID || style == ColorStyle.TINTED) {
        val targetTone = if (isDark) {
            (seedLch.l + 3.0).coerceIn(50.0, 75.0)
        } else {
            seedLch.l.coerceIn(35.0, 60.0)
        }
        val accent = if (abs(targetTone - seedLch.l) < 0.5) {
            seedColor
        } else {
            lchToColor(seedLch.copy(l = targetTone))
        }
        // Primary is both a fill and the ink of text buttons on neutral surfaces.
        val primary = accent.readableOn(neutralContainer, if (isDark) Color.White else Color.Black)
        val onPrimary = if (isDark) {
            lchToColor(seedLch.copy(l = 10.0)).readableOn(primary, Color.Black)
        } else {
            Color.White
        }
        primary to onPrimary
    } else {
        base.primary to base.onPrimary
    }

    val containerChroma = if (monoZero) 0.0 else 48.0
    val tuned = base.copy(
        primary = adjustedPrimary,
        onPrimary = adjustedOnPrimary,
        primaryContainer = toneColorOf(
            argb = base.primaryContainer.toArgb(),
            tone = if (isDark) 30.0 else 90.0,
            maxChroma = containerChroma,
        ),
        onPrimaryContainer = toneColorOf(
            argb = base.onPrimaryContainer.toArgb(),
            tone = if (isDark) 90.0 else 30.0,
            maxChroma = containerChroma,
        ),
        onSurface = if (isDark) {
            toneColorOf(
                argb = base.onSurface.toArgb(),
                tone = 97.0,
                maxChroma = if (monoZero) 0.0 else 3.0,
            )
        } else {
            base.onSurface
        },
        surface = neutral(base.surface, paperChroma),
        surfaceBright = neutral(base.surfaceBright, paperChroma),
        surfaceContainerLowest = neutral(base.surfaceContainerLowest, 3.0),
        surfaceContainerLow = neutral(base.surfaceContainerLow, 3.0),
        surfaceContainer = neutralContainer,
        surfaceContainerHigh = neutral(base.surfaceContainerHigh, 3.0, darkTone = 21.0),
        surfaceContainerHighest = neutral(base.surfaceContainerHighest, 3.0, darkTone = 27.0),
        outlineVariant = neutral(base.outlineVariant, 4.0),
    )
    return if (pureBlack && isDark) tuned.toPureBlack() else tuned
}

fun ColorScheme.toPureBlack(): ColorScheme {
    val shift = toneOf(surface)
    return copy(
        surface = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = surfaceContainerLow.shiftTone(-shift),
        surfaceContainer = surfaceContainer.shiftTone(-shift),
        surfaceContainerHigh = surfaceContainerHigh.shiftTone(-shift),
        surfaceContainerHighest = surfaceContainerHighest.shiftTone(-shift),
        surfaceBright = surfaceBright.shiftTone(-shift),
    )
}

fun ColorScheme.elevatedForDark(isDark: Boolean): ColorScheme {
    if (!isDark) return this
    val lift = toneOf(surfaceContainer) - toneOf(surface)
    val highestLift = max(toneOf(surfaceContainerHighest) - toneOf(surfaceContainerHigh), 4.0)
    return copy(
        surface = surfaceContainer,
        surfaceBright = surfaceBright.shiftTone(lift),
        surfaceContainerLowest = surfaceContainerLowest.shiftTone(lift),
        surfaceContainerLow = surfaceContainerLow.shiftTone(lift),
        surfaceContainer = surfaceContainerHigh,
        surfaceContainerHigh = surfaceContainerHighest,
        surfaceContainerHighest = surfaceContainerHighest.shiftTone(highestLift),
    )
}

@Composable
fun resolveSeedColor(settings: ThemeSettings, isDark: Boolean): Color {
    settings.seedColorOrNull()?.let { return it }
    val context = LocalContext.current
    return remember(isDark) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)).primary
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
