package com.origami.files.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

enum class SurfaceLevel {
    PAGE,
    CARD,
    BLOCK,
    INSET;

    val next: SurfaceLevel
        get() = when (this) {
            PAGE -> CARD
            CARD -> BLOCK
            BLOCK, INSET -> INSET
        }

    fun colorOf(colorScheme: ColorScheme, isDark: Boolean): Color = when (this) {
        PAGE -> if (isDark) colorScheme.surface else colorScheme.surfaceContainer
        CARD -> if (isDark) colorScheme.surfaceContainer else colorScheme.surfaceBright
        BLOCK -> if (isDark) colorScheme.surfaceContainerHigh else colorScheme.surfaceContainer
        INSET -> colorScheme.surfaceContainerHighest
    }

    companion object {
        fun floatingOf(isDark: Boolean): SurfaceLevel = if (isDark) BLOCK else CARD
    }
}

val ColorScheme.chromeSurface: Color
    get() = if (surface.luminance() < 0.25f) surfaceContainerLow else surfaceContainerHighest

val LocalSurfaceLevel = staticCompositionLocalOf { SurfaceLevel.PAGE }
val LocalIsElevatedSurface = staticCompositionLocalOf { false }

@Composable
@ReadOnlyComposable
fun currentSurfaceColor(level: SurfaceLevel = LocalSurfaceLevel.current): Color =
    level.colorOf(AppTheme.colorScheme, AppTheme.isDark)

@Composable
fun SurfaceLevelScope(
    level: SurfaceLevel,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalSurfaceLevel provides level, content = content)
}
