package com.origami.files.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.LiquidGlassMode
import com.origami.files.ui.theme.ShadowLevel
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.origamiShadow
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur

val LocalHazeState = staticCompositionLocalOf<HazeState?> { null }

enum class GlassPreset {
    REGULAR,
    PILL,
    BANNER,
}

@Composable
fun GlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    preset: GlassPreset = GlassPreset.REGULAR,
    hazeState: HazeState? = LocalHazeState.current,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    val mode = AppTheme.settings.liquidGlass
    val isDark = AppTheme.isDark
    val scheme = AppTheme.colorScheme
    val cardColor = currentSurfaceColor(SurfaceLevel.CARD)

    val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        mode != LiquidGlassMode.NONE &&
        hazeState != null

    if (!canBlur) {
        Box(
            modifier = modifier
                .origamiShadow(shape, ShadowLevel.MARK, isDark)
                .clip(shape)
                .background(cardColor, shape)
                .border(0.5.dp, scheme.outlineVariant, shape),
            contentAlignment = contentAlignment,
            content = content,
        )
        return
    }

    val isUltra = mode == LiquidGlassMode.ULTRA
    val tintColor = when (preset) {
        GlassPreset.REGULAR -> if (isDark) cardColor.copy(alpha = 0.62f) else Color(0xFFFDFDFD).copy(alpha = 0.56f)
        GlassPreset.PILL -> if (isDark) cardColor.copy(alpha = 0.52f) else Color(0xFFF4F4F4).copy(alpha = 0.60f)
        GlassPreset.BANNER -> if (isDark) scheme.surfaceContainerHigh.copy(alpha = 0.64f) else Color(0xFFF9F9F9).copy(alpha = 0.68f)
    }
    val blurRadius = when {
        preset == GlassPreset.PILL || preset == GlassPreset.BANNER -> if (isUltra) 22.dp else 16.dp
        isUltra -> 20.dp
        else -> 14.dp
    }
    val rimBrush = if (isUltra) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.42f else 0.78f),
                Color.White.copy(alpha = if (isDark) 0.08f else 0.16f),
                Color.White.copy(alpha = if (isDark) 0.22f else 0.36f),
            ),
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.24f else 0.58f),
                Color.White.copy(alpha = if (isDark) 0.06f else 0.12f),
            ),
        )
    }

    val style = HazeBlurStyle {
        backgroundColor(Color.Transparent)
        colorEffects(listOf(HazeColorEffect.tint(tintColor)))
        blurRadius(blurRadius)
        noiseFactor(if (isUltra) 0.04f else 0.02f)
    }

    Box(
        modifier = modifier
            .origamiShadow(shape, ShadowLevel.MARK, isDark)
            .clip(shape)
            .hazeBlur(input = HazeInput.Sources(hazeState), style = style)
            .border(width = if (isUltra) 1.dp else 0.67.dp, brush = rimBrush, shape = shape),
        contentAlignment = contentAlignment,
        content = content,
    )
}

@Composable
fun GlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    tint: Color = AppTheme.colorScheme.onSurface,
    active: Boolean = false,
) {
    val iconTint = if (active) AppTheme.colorScheme.primary else tint
    GlassSurface(
        shape = AppShapes.Full,
        modifier = modifier
            .size(size)
            .clickable(onClick = onClick),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(22.dp),
        )
    }
}
