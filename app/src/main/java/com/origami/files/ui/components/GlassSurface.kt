package com.origami.files.ui.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppDurations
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
    useLiveBlur: Boolean = true,
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    val rawMode = AppTheme.settings.liquidGlass
    val mode = if (AppTheme.powerSaveMode && rawMode == LiquidGlassMode.ULTRA) {
        LiquidGlassMode.STANDARD
    } else {
        rawMode
    }
    val isDark = AppTheme.isDark
    val scheme = AppTheme.colorScheme
    val cardColor = currentSurfaceColor(SurfaceLevel.CARD)

    val canBlur = useLiveBlur &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        mode != LiquidGlassMode.NONE &&
        hazeState != null

    if (!canBlur) {
        val bg = if (mode == LiquidGlassMode.NONE) {
            cardColor
        } else {
            cardColor.copy(alpha = if (isDark) 0.88f else 0.92f)
        }
        val rimColor = if (mode == LiquidGlassMode.NONE) {
            scheme.outlineVariant
        } else {
            if (isDark) Color.White.copy(alpha = 0.14f) else scheme.outlineVariant
        }
        Box(
            modifier = modifier
                .origamiShadow(shape, if (useLiveBlur) ShadowLevel.MARK else ShadowLevel.NONE, isDark)
                .clip(shape)
                .background(bg, shape)
                .border(AppSizes.hairline, rimColor, shape),
            contentAlignment = contentAlignment,
            content = content,
        )
        return
    }

    val isUltra = mode == LiquidGlassMode.ULTRA
    val tintColor = remember(preset, isDark, cardColor, scheme.surfaceContainerHigh) {
        when (preset) {
            GlassPreset.REGULAR -> if (isDark) cardColor.copy(alpha = 0.68f) else AppAccents.glass.copy(alpha = 0.62f)
            GlassPreset.PILL -> if (isDark) cardColor.copy(alpha = 0.58f) else AppAccents.glassPill.copy(alpha = 0.66f)
            GlassPreset.BANNER -> if (isDark) scheme.surfaceContainerHigh.copy(alpha = 0.70f) else AppAccents.glassBanner.copy(alpha = 0.72f)
        }
    }
    val blurRadius = when {
        preset == GlassPreset.PILL || preset == GlassPreset.BANNER -> if (isUltra) AppSpace.space20 else AppSpace.space14
        isUltra -> AppSpace.space18
        else -> AppSpace.space12
    }
    val rimBrush = remember(isUltra, isDark) {
        if (isUltra) {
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
    }

    val style = remember(tintColor, blurRadius, isUltra) {
        HazeBlurStyle {
            backgroundColor(Color.Transparent)
            colorEffects(listOf(HazeColorEffect.tint(tintColor)))
            blurRadius(blurRadius)
            noiseFactor(if (isUltra) 0.04f else 0.02f)
        }
    }

    Box(
        modifier = modifier
            .origamiShadow(shape, ShadowLevel.MARK, isDark)
            .clip(shape)
            .hazeBlur(input = HazeInput.Sources(hazeState), style = style)
            .border(width = if (isUltra) AppSpace.space1 else AppSizes.glassRim, brush = rimBrush, shape = shape),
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
    size: Dp = AppSpace.space44,
    tint: Color = AppTheme.colorScheme.onSurface,
    active: Boolean = false,
    useLiveBlur: Boolean = false,
    enabled: Boolean = true,
) {
    val iconTint by animateColorAsState(
        targetValue = if (!enabled) AppTheme.colorScheme.onSurfaceVariant else if (active) AppTheme.colorScheme.primary else tint,
        animationSpec = tween(AppDurations.OVERLAY_ENTER_MS),
        label = "glassBtnTint",
    )
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = AppSprings.cardPress(),
        label = "glassBtnScale",
    )
    GlassSurface(
        shape = AppShapes.Full,
        useLiveBlur = useLiveBlur,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(AppShapes.Full)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(AppSpace.space22),
        )
    }
}
