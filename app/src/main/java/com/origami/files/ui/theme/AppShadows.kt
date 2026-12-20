package com.origami.files.ui.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

enum class ShadowLevel {
    NONE,
    E1,
    E2,
    MARK,
}

/**
 * Hardware-accelerated soft shadow matching e1 / e2 / mark without per-frame software BlurMaskFilter allocations.
 */
fun Modifier.origamiShadow(
    shape: Shape,
    level: ShadowLevel,
    isDark: Boolean,
): Modifier {
    val elevation = when (level) {
        ShadowLevel.NONE -> return this
        ShadowLevel.E1 -> if (isDark) 2.dp else 3.dp
        ShadowLevel.E2 -> 12.dp
        ShadowLevel.MARK -> 4.dp
    }
    val ambient = when (level) {
        ShadowLevel.NONE -> Color.Transparent
        ShadowLevel.E1 -> if (isDark) Color(0x66000000) else Color(0x14000000)
        ShadowLevel.E2 -> if (isDark) Color(0x99000000) else Color(0x2E000000)
        ShadowLevel.MARK -> if (isDark) Color(0x52000000) else Color(0x1C000000)
    }
    val spot = when (level) {
        ShadowLevel.NONE -> Color.Transparent
        ShadowLevel.E1 -> if (isDark) Color(0x80000000) else Color(0x1A000000)
        ShadowLevel.E2 -> if (isDark) Color(0xB3000000) else Color(0x38000000)
        ShadowLevel.MARK -> if (isDark) Color(0x66000000) else Color(0x24000000)
    }
    return shadow(
        elevation = elevation,
        shape = shape,
        clip = false,
        ambientColor = ambient,
        spotColor = spot,
    )
}
