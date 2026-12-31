package com.origami.files.ui.theme

import android.graphics.Paint
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withSave

enum class ShadowLevel { NONE, E1, E2, MARK }

private fun layer(radiusDp: Float, yDp: Float, argb: Long, spreadDp: Float = 0f) = Shadow(
    radius = radiusDp.dp,
    spread = spreadDp.dp,
    color = Color(argb),
    offset = DpOffset(0.dp, yDp.dp),
)

private val E1Dark = listOf(
    layer(radiusDp = 1f, yDp = 1f, argb = 0x80000000),
    layer(radiusDp = 14f, yDp = 10f, argb = 0x8C000000, spreadDp = -6f),
)
private val E1Light = listOf(
    layer(radiusDp = 0.5f, yDp = 0.5f, argb = 0x0D000000),
    layer(radiusDp = 3f, yDp = 2f, argb = 0x0A000000),
    layer(radiusDp = 16f, yDp = 12f, argb = 0x17000000, spreadDp = -6f),
)
private val E2Dark = listOf(
    layer(radiusDp = 3f, yDp = 2f, argb = 0x80000000),
    layer(radiusDp = 32f, yDp = 32f, argb = 0xB3000000, spreadDp = -12f),
)
private val E2Light = listOf(
    layer(radiusDp = 1.5f, yDp = 1f, argb = 0x0F000000),
    layer(radiusDp = 12f, yDp = 10f, argb = 0x14000000),
    layer(radiusDp = 32f, yDp = 32f, argb = 0x38000000, spreadDp = -12f),
)
private val MarkDark = listOf(
    layer(radiusDp = 1f, yDp = 1f, argb = 0x36000000),
    layer(radiusDp = 5f, yDp = 4f, argb = 0x5C000000),
)
private val MarkLight = listOf(
    layer(radiusDp = 1f, yDp = 1f, argb = 0x14000000),
    layer(radiusDp = 5f, yDp = 4f, argb = 0x24000000),
)

/** Multi-layer soft shadows matching DESIGN.md v3 §5.4 CSS specs (radius = cssBlur / 2). */
fun Modifier.origamiShadow(shape: Shape, level: ShadowLevel, isDark: Boolean): Modifier {
    val layers = when (level) {
        ShadowLevel.NONE -> return this
        ShadowLevel.E1 -> if (isDark) E1Dark else E1Light
        ShadowLevel.E2 -> if (isDark) E2Dark else E2Light
        ShadowLevel.MARK -> if (isDark) MarkDark else MarkLight
    }
    return layers.fold(this) { mod, shadow ->
        if (shadow.spread < 0.dp) mod.diffuseShadow(shape, shadow)
        else mod.dropShadow(shape = shape, shadow = shadow)
    }
}

// Negative spread narrows the casting shape, not the blur's drawing bounds.
// Drawing directly avoids a rectangular cut-off below large cards and posters.
private fun Modifier.diffuseShadow(shape: Shape, shadow: Shadow) = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = Path().apply { addOutline(outline) }.asAndroidPath()
    val inset = (-shadow.spread.toPx()).coerceAtMost(size.minDimension / 2f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        setShadowLayer(shadow.radius.toPx(), 0f, shadow.offset.y.toPx(), shadow.color.toArgb())
    }
    onDrawBehind {
        if (size.isEmpty()) return@onDrawBehind
        drawIntoCanvas {
            it.nativeCanvas.withSave {
                clipOutPath(path)
                translate(inset, inset)
                scale(1f - 2f * inset / size.width, 1f - 2f * inset / size.height)
                drawPath(path, paint)
            }
        }
    }
}
