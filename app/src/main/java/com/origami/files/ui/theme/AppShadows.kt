package com.origami.files.ui.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

enum class ShadowLevel {
    NONE,
    E1,
    E2,
    MARK,
}

/**
 * Multi-layer soft shadows matching DESIGN.md v3 §5.4 CSS specifications (radius = cssBlur / 2).
 */
fun Modifier.origamiShadow(
    shape: Shape,
    level: ShadowLevel,
    isDark: Boolean,
): Modifier = when (level) {
    ShadowLevel.NONE -> this
    ShadowLevel.E1 -> if (isDark) {
        this
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 1.dp,
                    spread = 0.dp,
                    color = Color(0x80000000),
                    offset = DpOffset(0.dp, 1.dp),
                ),
            )
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 14.dp,
                    spread = (-6).dp,
                    color = Color(0x8C000000),
                    offset = DpOffset(0.dp, 10.dp),
                ),
            )
    } else {
        this
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 0.5.dp,
                    spread = 0.dp,
                    color = Color(0x0D000000),
                    offset = DpOffset(0.dp, 0.5.dp),
                ),
            )
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 3.dp,
                    spread = 0.dp,
                    color = Color(0x0A000000),
                    offset = DpOffset(0.dp, 2.dp),
                ),
            )
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 16.dp,
                    spread = (-6).dp,
                    color = Color(0x17000000),
                    offset = DpOffset(0.dp, 12.dp),
                ),
            )
    }
    ShadowLevel.E2 -> if (isDark) {
        this
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 3.dp,
                    spread = 0.dp,
                    color = Color(0x80000000),
                    offset = DpOffset(0.dp, 2.dp),
                ),
            )
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 32.dp,
                    spread = (-12).dp,
                    color = Color(0xB3000000),
                    offset = DpOffset(0.dp, 32.dp),
                ),
            )
    } else {
        this
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 1.5.dp,
                    spread = 0.dp,
                    color = Color(0x0F000000),
                    offset = DpOffset(0.dp, 1.dp),
                ),
            )
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 12.dp,
                    spread = 0.dp,
                    color = Color(0x14000000),
                    offset = DpOffset(0.dp, 10.dp),
                ),
            )
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 32.dp,
                    spread = (-12).dp,
                    color = Color(0x38000000),
                    offset = DpOffset(0.dp, 32.dp),
                ),
            )
    }
    ShadowLevel.MARK -> if (isDark) {
        this
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 1.dp,
                    spread = 0.dp,
                    color = Color(0x36000000),
                    offset = DpOffset(0.dp, 1.dp),
                ),
            )
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 5.dp,
                    spread = 0.dp,
                    color = Color(0x5C000000),
                    offset = DpOffset(0.dp, 4.dp),
                ),
            )
    } else {
        this
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 1.dp,
                    spread = 0.dp,
                    color = Color(0x14000000),
                    offset = DpOffset(0.dp, 1.dp),
                ),
            )
            .dropShadow(
                shape = shape,
                shadow = Shadow(
                    radius = 5.dp,
                    spread = 0.dp,
                    color = Color(0x24000000),
                    offset = DpOffset(0.dp, 4.dp),
                ),
            )
    }
}
