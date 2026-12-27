package com.origami.files.ui.theme

import android.app.Activity
import android.content.*
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat

@Immutable data class OrigamiColors(val status: AppStatusColors, val isDark: Boolean, val colorStyle: ColorStyle)

val LocalAppColors = compositionLocalOf {
    val defaultScheme = buildAppColorScheme(DefaultBrandSeedColor, isDark = false, style = ColorStyle.VIVID)
    OrigamiColors(AppStatusColors.from(defaultScheme, isDark = false, style = ColorStyle.VIVID), false, ColorStyle.VIVID)
}
val LocalThemeSettings = staticCompositionLocalOf { ThemeSettings() }
val LocalAppFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.Default }
val LocalIsCjk = staticCompositionLocalOf { false }
val LocalPowerSaveMode = staticCompositionLocalOf { false }
val LocalReducedMotion = staticCompositionLocalOf { false }

object AppTheme {
    val colorScheme: ColorScheme @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme
    val colors: OrigamiColors @Composable @ReadOnlyComposable get() = LocalAppColors.current
    val status: AppStatusColors @Composable @ReadOnlyComposable get() = LocalAppColors.current.status
    val spacing: AppSpacing @Composable @ReadOnlyComposable get() = LocalAppSpacing.current
    val settings: ThemeSettings @Composable @ReadOnlyComposable get() = LocalThemeSettings.current
    val fontFamily: FontFamily @Composable @ReadOnlyComposable get() = LocalAppFontFamily.current
    val isDark: Boolean @Composable @ReadOnlyComposable get() = LocalAppColors.current.isDark
    val isCjk: Boolean @Composable @ReadOnlyComposable get() = LocalIsCjk.current
    val powerSaveMode: Boolean @Composable @ReadOnlyComposable get() = LocalPowerSaveMode.current
    val reducedMotion: Boolean @Composable @ReadOnlyComposable get() = LocalReducedMotion.current
    val surfaceLevel: SurfaceLevel @Composable @ReadOnlyComposable get() = LocalSurfaceLevel.current
}

@Composable
private fun animColor(target: Color, spec: AnimationSpec<Color>, label: String): Color =
    animateColorAsState(target, spec, label = label).value

@Composable
fun OrigamiTheme(settings: ThemeSettings, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (settings.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val view = LocalView.current
    val isInEditMode = view.isInEditMode

    var powerSaveMode by remember(context, isInEditMode) {
        mutableStateOf(
            if (isInEditMode) false
            else runCatching { context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true }.getOrDefault(false),
        )
    }
    if (!isInEditMode) {
        DisposableEffect(context) {
            val pm = runCatching { context.getSystemService(PowerManager::class.java) }.getOrNull()
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    powerSaveMode = runCatching { pm?.isPowerSaveMode == true }.getOrDefault(false)
                }
            }
            runCatching { context.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)) }
            onDispose { runCatching { context.unregisterReceiver(receiver) } }
        }
    }

    val animatorDisabled = remember(context, isInEditMode, powerSaveMode) {
        !isInEditMode && runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    val reducedMotion = powerSaveMode || animatorDisabled
    val locale = LocalConfiguration.current.locales[0]
    val isCjk = remember(locale) { AppText.isCjkLocale(locale) }
    val raw = rememberAppColorScheme(settings, isDark)
    val spec = tween<Color>(if (reducedMotion) 0 else AppDurations.MID_MS, easing = AppEasing.standard)
    val animatedScheme = raw.copy(
        primary = animColor(raw.primary, spec, "primary"),
        onPrimary = animColor(raw.onPrimary, spec, "onPrimary"),
        primaryContainer = animColor(raw.primaryContainer, spec, "primaryContainer"),
        onPrimaryContainer = animColor(raw.onPrimaryContainer, spec, "onPrimaryContainer"),
        secondaryContainer = animColor(raw.secondaryContainer, spec, "secondaryContainer"),
        onSecondaryContainer = animColor(raw.onSecondaryContainer, spec, "onSecondaryContainer"),
        surface = animColor(raw.surface, spec, "surface"),
        surfaceBright = animColor(raw.surfaceBright, spec, "surfaceBright"),
        surfaceContainerLowest = animColor(raw.surfaceContainerLowest, spec, "scl0"),
        surfaceContainerLow = animColor(raw.surfaceContainerLow, spec, "scl1"),
        surfaceContainer = animColor(raw.surfaceContainer, spec, "sc"),
        surfaceContainerHigh = animColor(raw.surfaceContainerHigh, spec, "sch"),
        surfaceContainerHighest = animColor(raw.surfaceContainerHighest, spec, "schi"),
        onSurface = animColor(raw.onSurface, spec, "onSurface"),
        onSurfaceVariant = animColor(raw.onSurfaceVariant, spec, "onSurfaceVariant"),
        outlineVariant = animColor(raw.outlineVariant, spec, "outlineVariant"),
    )

    val statusColors = remember(animatedScheme, isDark, settings.colorStyle) { AppStatusColors.from(animatedScheme, isDark, settings.colorStyle) }
    val fontFamily = remember(settings.fontFamily) { AppText.resolveFontFamily(settings.fontFamily) }
    val typography = remember(settings.fontFamily, isCjk) { AppText.toTypography(settings.fontFamily, isCjk = isCjk) }
    val windowWidth = LocalWindowInfo.current.containerDpSize.width
    val baseDensity = LocalDensity.current
    val clampedScale = (baseDensity.fontScale * settings.textScale).coerceIn(0.8f, 2.0f)
    val spacing = remember(windowWidth, clampedScale) { AppSpacing.forWidth(windowWidth, clampedScale) }
    val appDensity = remember(baseDensity, clampedScale) { Density(baseDensity.density, clampedScale) }

    if (!isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    CompositionLocalProvider(
        LocalDensity provides appDensity,
        LocalAppColors provides OrigamiColors(statusColors, isDark, settings.colorStyle),
        LocalAppSpacing provides spacing,
        LocalThemeSettings provides settings,
        LocalAppFontFamily provides fontFamily,
        LocalIsCjk provides isCjk,
        LocalPowerSaveMode provides powerSaveMode,
        LocalReducedMotion provides reducedMotion,
        LocalSurfaceLevel provides SurfaceLevel.PAGE,
    ) {
        MaterialExpressiveTheme(colorScheme = animatedScheme, typography = typography, shapes = AppShapes.material, motionScheme = MotionScheme.expressive(), content = content)
    }
}

@Composable
fun ElevatedSurfaceTheme(content: @Composable () -> Unit) {
    val isDark = AppTheme.isDark
    if (LocalIsElevatedSurface.current || !isDark) { content(); return }
    val baseScheme = AppTheme.colorScheme
    val baseColors = AppTheme.colors
    val elevatedScheme = remember(baseScheme) { baseScheme.elevatedForDark(isDark = true) }
    val elevatedColors = remember(elevatedScheme, baseColors) {
        baseColors.copy(status = AppStatusColors.from(elevatedScheme, isDark = true, style = baseColors.colorStyle))
    }
    CompositionLocalProvider(LocalIsElevatedSurface provides true, LocalAppColors provides elevatedColors, LocalSurfaceLevel provides SurfaceLevel.PAGE) {
        MaterialTheme(colorScheme = elevatedScheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, content = content)
    }
}
