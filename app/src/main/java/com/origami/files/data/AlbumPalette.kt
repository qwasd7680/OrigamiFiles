package com.origami.files.data

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.core.graphics.get
import androidx.core.graphics.scale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Harmonious, contrast-verified immersive palette extracted from album artwork.
 * Drives the full-screen audio player canvas, ambient radial orbs, pills, slider,
 * lyrics highlight, play/pause hero button, and playlist bottom sheet.
 */
@Immutable
data class AlbumPalette(
    val bgTopArgb: Int,
    val bgMidArgb: Int,
    val bgBottomArgb: Int,
    val glowPrimaryArgb: Int,
    val glowSecondaryArgb: Int,
    val accentArgb: Int,
    val onAccentArgb: Int,
    val surfacePillArgb: Int,
    val surfaceDockArgb: Int,
    val surfaceRimArgb: Int,
    val onStagePrimaryArgb: Int,
    val onStageSecondaryArgb: Int,
)

/**
 * Pure-Kotlin multi-tone palette extractor (JVM unit-testable without Android Color/Palette deps).
 */
object AlbumPaletteExtractor {

    private data class Hsl(val h: Float, val s: Float, val l: Float)

    private class HueBucket {
        var weightSum = 0.0
        var rSum = 0.0
        var gSum = 0.0
        var bSum = 0.0
        var vibrantScore = -1.0
        var vibrantArgb = 0
    }

    fun fromBitmap(bitmap: Bitmap): AlbumPalette {
        val small = bitmap.scale(24, 24, true)
        return try {
            val pixels = IntArray(small.width * small.height)
            small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
            fromPixels(pixels)
        } finally {
            if (small !== bitmap) small.recycle()
        }
    }

    fun fromPixels(pixels: IntArray): AlbumPalette {
        if (pixels.isEmpty()) return fromSeedArgb(0xFF6750A4.toInt())

        val buckets = Array(12) { HueBucket() }
        var neutralWeight = 0.0
        var neutralRSum = 0.0
        var neutralGSum = 0.0
        var neutralBSum = 0.0

        for (px in pixels) {
            val alpha = (px ushr 24) and 0xFF
            if (alpha < 128) continue
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val hsl = rgbToHsl(r, g, b)

            // Ignore pure-black or blown-out white extremes when picking chromatic buckets
            if (hsl.s < 0.14f || hsl.l < 0.08f || hsl.l > 0.94f) {
                val w = if (hsl.l in 0.12f..0.88f) 1.0 else 0.25
                neutralWeight += w
                neutralRSum += r * w
                neutralGSum += g * w
                neutralBSum += b * w
                continue
            }

            val sector = (((hsl.h % 360f) + 360f) % 360f / 30f).toInt().coerceIn(0, 11)
            val satBoost = 1.0 + hsl.s * 3.5
            val lightFactor = 1.0 - abs(hsl.l - 0.50f) * 1.15
            val weight = (satBoost * lightFactor.coerceAtLeast(0.25))

            val bucket = buckets[sector]
            bucket.weightSum += weight
            bucket.rSum += r * weight
            bucket.gSum += g * weight
            bucket.bSum += b * weight

            val vScore = hsl.s * 2.4 + (1.0 - abs(hsl.l - 0.54f) * 1.6)
            if (vScore > bucket.vibrantScore) {
                bucket.vibrantScore = vScore
                bucket.vibrantArgb = px
            }
        }

        val ranked = buckets.withIndex()
            .filter { it.value.weightSum > 0.0 }
            .sortedByDescending { it.value.weightSum }

        if (ranked.isEmpty()) {
            // Monochrome / grayscale / minimal artwork: craft a sleek cinematic tinted slate palette
            val avgR = if (neutralWeight > 0) (neutralRSum / neutralWeight).toInt().coerceIn(0, 255) else 128
            val avgG = if (neutralWeight > 0) (neutralGSum / neutralWeight).toInt().coerceIn(0, 255) else 128
            val avgB = if (neutralWeight > 0) (neutralBSum / neutralWeight).toInt().coerceIn(0, 255) else 138
            val baseHsl = rgbToHsl(avgR, avgG, avgB)
            return buildPalette(
                dominant = Hsl(baseHsl.h, baseHsl.s.coerceAtMost(0.14f), 0.30f),
                secondary = Hsl((baseHsl.h + 24f) % 360f, baseHsl.s.coerceAtMost(0.18f), 0.26f),
                accent = Hsl(baseHsl.h, baseHsl.s.coerceAtMost(0.18f), 0.84f),
                isMonochrome = true,
            )
        }

        val domBucket = ranked.first().value
        val domRgb = avgRgb(domBucket)
        val domHsl = rgbToHsl(domRgb.first, domRgb.second, domRgb.third)

        // Pick a visually distinct secondary hue (at least ~35° apart) if it has meaningful presence
        val secEntry = ranked.drop(1).firstOrNull { entry ->
            val rgb = avgRgb(entry.value)
            val hsl = rgbToHsl(rgb.first, rgb.second, rgb.third)
            hueDistance(domHsl.h, hsl.h) >= 35f && entry.value.weightSum >= domBucket.weightSum * 0.16
        }
        val secHsl = if (secEntry != null) {
            val rgb = avgRgb(secEntry.value)
            rgbToHsl(rgb.first, rgb.second, rgb.third)
        } else {
            Hsl((domHsl.h + 32f) % 360f, (domHsl.s * 0.92f).coerceIn(0.24f, 0.78f), domHsl.l)
        }

        // Accent: prefer the most vibrant pixel from top 3 chromatic buckets so controls feel alive
        val topVibrantPx = ranked.take(3)
            .maxByOrNull { it.value.vibrantScore }
            ?.value?.vibrantArgb
            ?: packArgb(255, domRgb.first, domRgb.second, domRgb.third)
        val accHsl = rgbToHsl(
            (topVibrantPx ushr 16) and 0xFF,
            (topVibrantPx ushr 8) and 0xFF,
            topVibrantPx and 0xFF,
        )

        return buildPalette(dominant = domHsl, secondary = secHsl, accent = accHsl, isMonochrome = false)
    }

    fun fromSeedArgb(seedArgb: Int): AlbumPalette {
        val r = (seedArgb ushr 16) and 0xFF
        val g = (seedArgb ushr 8) and 0xFF
        val b = seedArgb and 0xFF
        val hsl = rgbToHsl(r, g, b)
        val isMono = hsl.s < 0.12f
        val sec = Hsl((hsl.h + 30f) % 360f, hsl.s, hsl.l)
        return buildPalette(dominant = hsl, secondary = sec, accent = hsl, isMonochrome = isMono)
    }

    private fun buildPalette(
        dominant: Hsl,
        secondary: Hsl,
        accent: Hsl,
        isMonochrome: Boolean,
    ): AlbumPalette {
        val bgTop = if (isMonochrome) {
            hslToArgb(dominant.h, dominant.s.coerceAtMost(0.14f), 0.18f)
        } else {
            hslToArgb(dominant.h, dominant.s.coerceIn(0.28f, 0.62f), 0.19f)
        }
        val bgMid = if (isMonochrome) {
            hslToArgb(secondary.h, secondary.s.coerceAtMost(0.12f), 0.12f)
        } else {
            hslToArgb(blendHue(dominant.h, secondary.h, 0.35f), dominant.s.coerceIn(0.24f, 0.52f), 0.12f)
        }
        val bgBottom = if (isMonochrome) {
            hslToArgb(dominant.h, dominant.s.coerceAtMost(0.10f), 0.08f)
        } else {
            hslToArgb(dominant.h, dominant.s.coerceIn(0.20f, 0.44f), 0.08f)
        }

        val glowPrimary = if (isMonochrome) {
            hslToArgb(dominant.h, dominant.s.coerceAtMost(0.16f), 0.46f)
        } else {
            hslToArgb(dominant.h, dominant.s.coerceIn(0.45f, 0.85f), 0.44f)
        }
        val glowSecondary = if (isMonochrome) {
            hslToArgb(secondary.h, secondary.s.coerceAtMost(0.18f), 0.38f)
        } else {
            hslToArgb(secondary.h, secondary.s.coerceIn(0.42f, 0.82f), 0.40f)
        }

        // Luminous accent guaranteed to pop cleanly against the deep canvas
        val accentArgb = if (isMonochrome) {
            hslToArgb(accent.h, accent.s.coerceAtMost(0.12f), 0.88f)
        } else {
            hslToArgb(accent.h, accent.s.coerceIn(0.55f, 0.88f), 0.72f)
        }
        val darkOnAccent = hslToArgb(dominant.h, dominant.s.coerceAtMost(0.30f), 0.10f)
        val onAccentArgb = if (contrastRatio(0xFFFFFFFF.toInt(), accentArgb) >= contrastRatio(darkOnAccent, accentArgb)) {
            0xFFFFFFFF.toInt()
        } else {
            darkOnAccent
        }

        val surfacePill = hslToArgb(dominant.h, if (isMonochrome) 0.08f else dominant.s.coerceIn(0.18f, 0.38f), 0.28f, alpha = 158)
        val surfaceDock = hslToArgb(dominant.h, if (isMonochrome) 0.08f else dominant.s.coerceIn(0.20f, 0.40f), 0.22f, alpha = 186)
        val surfaceRim = hslToArgb(accent.h, if (isMonochrome) 0.10f else accent.s.coerceIn(0.30f, 0.65f), 0.80f, alpha = 56)

        val onPrimary = hslToArgb(dominant.h, if (isMonochrome) 0.04f else 0.16f, 0.96f)
        val onSecondary = hslToArgb(dominant.h, if (isMonochrome) 0.05f else 0.20f, 0.78f)

        return AlbumPalette(
            bgTopArgb = bgTop,
            bgMidArgb = bgMid,
            bgBottomArgb = bgBottom,
            glowPrimaryArgb = glowPrimary,
            glowSecondaryArgb = glowSecondary,
            accentArgb = accentArgb,
            onAccentArgb = onAccentArgb,
            surfacePillArgb = surfacePill,
            surfaceDockArgb = surfaceDock,
            surfaceRimArgb = surfaceRim,
            onStagePrimaryArgb = onPrimary,
            onStageSecondaryArgb = onSecondary,
        )
    }

    private fun avgRgb(bucket: HueBucket): Triple<Int, Int, Int> {
        val w = bucket.weightSum.coerceAtLeast(1e-6)
        return Triple(
            (bucket.rSum / w).toInt().coerceIn(0, 255),
            (bucket.gSum / w).toInt().coerceIn(0, 255),
            (bucket.bSum / w).toInt().coerceIn(0, 255),
        )
    }

    private fun hueDistance(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }

    private fun blendHue(a: Float, b: Float, t: Float): Float {
        var diff = ((b - a + 540f) % 360f) - 180f
        if (diff < -180f) diff += 360f
        return ((a + diff * t) % 360f + 360f) % 360f
    }

    internal fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        val hi = max(l1, l2)
        val lo = min(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    internal fun relativeLuminance(argb: Int): Double {
        fun lin(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        val r = lin((argb ushr 16) and 0xFF)
        val g = lin((argb ushr 8) and 0xFF)
        val b = lin(argb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun rgbToHsl(r: Int, g: Int, b: Int): Hsl {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val cMax = max(rf, max(gf, bf))
        val cMin = min(rf, min(gf, bf))
        val delta = cMax - cMin
        val l = (cMax + cMin) * 0.5f
        val s = if (delta == 0f) 0f else delta / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)
        val h = when {
            delta == 0f -> 0f
            cMax == rf -> 60f * (((gf - bf) / delta) % 6f)
            cMax == gf -> 60f * (((bf - rf) / delta) + 2f)
            else -> 60f * (((rf - gf) / delta) + 4f)
        }
        return Hsl((h + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    private fun hslToArgb(h: Float, s: Float, l: Float, alpha: Int = 255): Int {
        val c = (1f - abs(2f * l - 1f)) * s
        val hNorm = ((h % 360f) + 360f) % 360f
        val x = c * (1f - abs((hNorm / 60f) % 2f - 1f))
        val m = l - c * 0.5f
        val (rf, gf, bf) = when {
            hNorm < 60f -> Triple(c, x, 0f)
            hNorm < 120f -> Triple(x, c, 0f)
            hNorm < 180f -> Triple(0f, c, x)
            hNorm < 240f -> Triple(0f, x, c)
            hNorm < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return packArgb(
            alpha.coerceIn(0, 255),
            ((rf + m) * 255f).toInt().coerceIn(0, 255),
            ((gf + m) * 255f).toInt().coerceIn(0, 255),
            ((bf + m) * 255f).toInt().coerceIn(0, 255),
        )
    }

    private fun packArgb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
}
