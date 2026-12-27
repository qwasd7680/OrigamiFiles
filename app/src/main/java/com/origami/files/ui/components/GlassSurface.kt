package com.origami.files.ui.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import com.origami.files.ui.theme.*
import dev.chrisbanes.haze.*
import dev.chrisbanes.haze.blur.*

val LocalHazeState = staticCompositionLocalOf<HazeState?> { null }

enum class GlassPreset { REGULAR, PILL, BANNER }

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
    val mode = if (AppTheme.powerSaveMode && rawMode == LiquidGlassMode.ULTRA) LiquidGlassMode.STANDARD else rawMode
    val isDark = AppTheme.isDark; val scheme = AppTheme.colorScheme; val cardColor = currentSurfaceColor(SurfaceLevel.CARD)
    val canBlur = useLiveBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && mode != LiquidGlassMode.NONE && hazeState != null

    if (!canBlur) {
        val bg = if (mode == LiquidGlassMode.NONE) cardColor else cardColor.copy(alpha = if (isDark) 0.88f else 0.92f)
        val rim = if (mode == LiquidGlassMode.NONE || !isDark) scheme.outlineVariant else Color.White.copy(alpha = 0.14f)
        Box(modifier.origamiShadow(shape, if (useLiveBlur) ShadowLevel.MARK else ShadowLevel.NONE, isDark)
            .clip(shape).background(bg, shape).border(AppSizes.hairline, rim, shape), contentAlignment = contentAlignment, content = content)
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
        preset != GlassPreset.REGULAR -> if (isUltra) AppSpace.space20 else AppSpace.space14
        isUltra -> AppSpace.space18
        else -> AppSpace.space12
    }
    val rimBrush = remember(isUltra, isDark) {
        if (isUltra) Brush.verticalGradient(listOf(Color.White.copy(if (isDark) 0.42f else 0.78f), Color.White.copy(if (isDark) 0.08f else 0.16f), Color.White.copy(if (isDark) 0.22f else 0.36f)))
        else Brush.verticalGradient(listOf(Color.White.copy(if (isDark) 0.24f else 0.58f), Color.White.copy(if (isDark) 0.06f else 0.12f)))
    }
    val style = remember(tintColor, blurRadius, isUltra) {
        HazeBlurStyle {
            backgroundColor(Color.Transparent)
            colorEffects(listOf(HazeColorEffect.tint(tintColor)))
            blurRadius(blurRadius)
            noiseFactor(if (isUltra) 0.04f else 0.02f)
        }
    }
    Box(modifier.origamiShadow(shape, ShadowLevel.MARK, isDark).clip(shape).hazeBlur(HazeInput.Sources(hazeState), style)
        .border(if (isUltra) AppSpace.space1 else AppSizes.glassRim, rimBrush, shape), contentAlignment = contentAlignment, content = content)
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
        if (!enabled) AppTheme.colorScheme.onSurfaceVariant else if (active) AppTheme.colorScheme.primary else tint,
        tween(AppDurations.OVERLAY_ENTER_MS), label = "glassBtnTint",
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.90f else 1f, AppSprings.cardPress(), label = "glassBtnScale")
    GlassSurface(AppShapes.Full, modifier.minimumInteractiveComponentSize().size(size)
        .graphicsLayer { scaleX = scale; scaleY = scale }.clip(AppShapes.Full)
        .clickable(interaction, null, enabled = enabled, onClick = onClick), useLiveBlur = useLiveBlur) {
        Icon(icon, contentDescription, tint = iconTint, modifier = Modifier.size(AppSpace.space22))
    }
}
