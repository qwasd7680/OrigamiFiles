package com.origami.files.ui.theme

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class ShadowLayer(
    val offsetY: Dp,
    val cssBlur: Dp,
    val spread: Dp,
    val color: Color,
)

enum class ShadowLevel {
    NONE,
    E1,
    E2,
    MARK,
}

object AppShadows {
    private val e1Light = listOf(
        ShadowLayer(0.5.dp, 1.dp, 0.dp, Color(0x0D000000)),
        ShadowLayer(2.dp, 6.dp, 0.dp, Color(0x0A000000)),
        ShadowLayer(12.dp, 32.dp, (-6).dp, Color(0x17000000)),
    )
    private val e1Dark = listOf(
        ShadowLayer(1.dp, 2.dp, 0.dp, Color(0x80000000)),
        ShadowLayer(10.dp, 28.dp, (-6).dp, Color(0x8C000000)),
    )

    private val e2Light = listOf(
        ShadowLayer(1.dp, 3.dp, 0.dp, Color(0x0F000000)),
        ShadowLayer(10.dp, 24.dp, 0.dp, Color(0x14000000)),
        ShadowLayer(32.dp, 64.dp, (-12).dp, Color(0x38000000)),
    )
    private val e2Dark = listOf(
        ShadowLayer(2.dp, 6.dp, 0.dp, Color(0x80000000)),
        ShadowLayer(32.dp, 64.dp, (-12).dp, Color(0xB3000000)),
    )

    private val markLight = listOf(
        ShadowLayer(1.dp, 2.dp, 0.dp, Color(0x14000000)),
        ShadowLayer(4.dp, 10.dp, 0.dp, Color(0x24000000)),
    )
    private val markDark = listOf(
        ShadowLayer(1.dp, 2.dp, 0.dp, Color(0x36000000)),
        ShadowLayer(4.dp, 10.dp, 0.dp, Color(0x5C000000)),
    )

    fun layers(level: ShadowLevel, isDark: Boolean): List<ShadowLayer> = when (level) {
        ShadowLevel.NONE -> emptyList()
        ShadowLevel.E1 -> if (isDark) e1Dark else e1Light
        ShadowLevel.E2 -> if (isDark) e2Dark else e2Light
        ShadowLevel.MARK -> if (isDark) markDark else markLight
    }
}

fun Modifier.origamiShadow(
    shape: Shape,
    level: ShadowLevel,
    isDark: Boolean,
): Modifier {
    val layers = AppShadows.layers(level, isDark)
    if (layers.isEmpty()) return this
    return drawBehind {
        val outline = shape.createOutline(size, layoutDirection, this)
        val basePath = Path().apply {
            when (outline) {
                is Outline.Rectangle -> addRect(
                    outline.rect.left,
                    outline.rect.top,
                    outline.rect.right,
                    outline.rect.bottom,
                    Path.Direction.CW,
                )
                is Outline.Rounded -> {
                    val composePath = androidx.compose.ui.graphics.Path().apply {
                        addRoundRect(outline.roundRect)
                    }
                    set(composePath.asAndroidPath())
                }
                is Outline.Generic -> set(outline.path.asAndroidPath())
            }
        }
        drawIntoCanvas { canvas ->
            val nativeCanvas = canvas.nativeCanvas
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            for (layer in layers) {
                val spreadPx = layer.spread.toPx()
                val offsetYPx = layer.offsetY.toPx()
                val sigmaPx = (layer.cssBlur.toPx() / 2f).coerceAtLeast(0f)
                paint.color = layer.color.toArgb()
                paint.maskFilter = if (sigmaPx > 0.5f) {
                    BlurMaskFilter(sigmaPx, BlurMaskFilter.Blur.NORMAL)
                } else {
                    null
                }
                nativeCanvas.save()
                val scaleX = if (size.width > 0f) ((size.width + spreadPx * 2f) / size.width).coerceAtLeast(0.5f) else 1f
                val scaleY = if (size.height > 0f) ((size.height + spreadPx * 2f) / size.height).coerceAtLeast(0.5f) else 1f
                val pivot = Offset(size.width / 2f, size.height / 2f)
                nativeCanvas.translate(0f, offsetYPx)
                nativeCanvas.scale(scaleX, scaleY, pivot.x, pivot.y)
                nativeCanvas.drawPath(basePath, paint)
                nativeCanvas.restore()
            }
        }
    }
}
