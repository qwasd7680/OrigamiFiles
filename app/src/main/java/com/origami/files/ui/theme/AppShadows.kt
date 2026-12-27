package com.origami.files.ui.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.*

enum class ShadowLevel { NONE, E1, E2, MARK }

private fun layer(radiusDp: Float, yDp: Float, argb: Long, spreadDp: Float = 0f) =
    Shadow(radius = radiusDp.dp, spread = spreadDp.dp, color = Color(argb), offset = DpOffset(0.dp, yDp.dp))

private val E1Dark = listOf(layer(1f, 1f, 0x80000000), layer(14f, 10f, 0x8C000000, -6f))
private val E1Light = listOf(layer(0.5f, 0.5f, 0x0D000000), layer(3f, 2f, 0x0A000000), layer(16f, 12f, 0x17000000, -6f))
private val E2Dark = listOf(layer(3f, 2f, 0x80000000), layer(32f, 32f, 0xB3000000, -12f))
private val E2Light = listOf(layer(1.5f, 1f, 0x0F000000), layer(12f, 10f, 0x14000000), layer(32f, 32f, 0x38000000, -12f))
private val MarkDark = listOf(layer(1f, 1f, 0x36000000), layer(5f, 4f, 0x5C000000))
private val MarkLight = listOf(layer(1f, 1f, 0x14000000), layer(5f, 4f, 0x24000000))

/** Multi-layer soft shadows matching DESIGN.md v3 §5.4 CSS specs (radius = cssBlur / 2). */
fun Modifier.origamiShadow(shape: Shape, level: ShadowLevel, isDark: Boolean): Modifier {
    val layers = when (level) {
        ShadowLevel.NONE -> return this
        ShadowLevel.E1 -> if (isDark) E1Dark else E1Light
        ShadowLevel.E2 -> if (isDark) E2Dark else E2Light
        ShadowLevel.MARK -> if (isDark) MarkDark else MarkLight
    }
    return layers.fold(this) { mod, shadow -> mod.dropShadow(shape = shape, shadow = shadow) }
}
