package com.origami.files.ui.theme

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat

@Immutable
data class OrigamiColors(
    val status: AppStatusColors,
    val isDark: Boolean,
    val colorStyle: ColorStyle,
)

val LocalAppColors = compositionLocalOf {
    val defaultScheme = buildAppColorScheme(DefaultBrandSeedColor, isDark = false, style = ColorStyle.VIVID)
    OrigamiColors(
        status = AppStatusColors.from(defaultScheme, isDark = false, style = ColorStyle.VIVID),
        isDark = false,
        colorStyle = ColorStyle.VIVID,
    )
}

val LocalThemeSettings = staticCompositionLocalOf { ThemeSettings() }
val LocalAppFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.Default }
val LocalIsCjk = staticCompositionLocalOf { false }
val LocalPowerSaveMode = staticCompositionLocalOf { false }
val LocalReducedMotion = staticCompositionLocalOf { false }

object AppTheme {
    val colorScheme: ColorScheme
        @Composable
        @ReadOnlyComposable
        get() = MaterialTheme.colorScheme

    val colors: OrigamiColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAppColors.current

    val status: AppStatusColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAppColors.current.status

    val spacing: AppSpacing
        @Composable
        @ReadOnlyComposable
        get() = LocalAppSpacing.current

    val settings: ThemeSettings
        @Composable
        @ReadOnlyComposable
        get() = LocalThemeSettings.current

    val fontFamily: FontFamily
        @Composable
        @ReadOnlyComposable
        get() = LocalAppFontFamily.current

    val isDark: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalAppColors.current.isDark

    val isCjk: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalIsCjk.current

    val powerSaveMode: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalPowerSaveMode.current

    val reducedMotion: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalReducedMotion.current

    val surfaceLevel: SurfaceLevel
        @Composable
        @ReadOnlyComposable
        get() = LocalSurfaceLevel.current
}

@Composable
fun OrigamiTheme(
    settings: ThemeSettings,
    content: @Composable () -> Unit,
) {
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
        val initial = if (isInEditMode) {
            false
        } else {
            runCatching {
                context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
            }.getOrDefault(false)
        }
        mutableStateOf(initial)
    }

    if (!isInEditMode) {
        DisposableEffect(context) {
            val powerManager = runCatching {
                context.getSystemService(PowerManager::class.java)
            }.getOrNull()
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    powerSaveMode = runCatching { powerManager?.isPowerSaveMode == true }.getOrDefault(false)
                }
            }
            val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            runCatching { context.registerReceiver(receiver, filter) }
            onDispose {
                runCatching { context.unregisterReceiver(receiver) }
            }
        }
    }

    val animatorDisabled = remember(context, isInEditMode, powerSaveMode) {
        if (isInEditMode) {
            false
        } else {
            runCatching {
                Settings.Global.getFloat(
                    context.contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f,
                ) == 0f
            }.getOrDefault(false)
        }
    }
    val reducedMotion = powerSaveMode || animatorDisabled

    val locale = LocalConfiguration.current.locales[0]
    val isCjk = remember(locale) { AppText.isCjkLocale(locale) }

    val rawScheme = rememberAppColorScheme(settings, isDark)
    val themeAnim = tween<androidx.compose.ui.graphics.Color>(
        durationMillis = if (reducedMotion) 0 else AppDurations.MID_MS,
        easing = AppEasing.standard,
    )

    val animatedScheme = rawScheme.copy(
        primary = animateColorAsState(rawScheme.primary, themeAnim, label = "primary").value,
        onPrimary = animateColorAsState(rawScheme.onPrimary, themeAnim, label = "onPrimary").value,
        primaryContainer = animateColorAsState(rawScheme.primaryContainer, themeAnim, label = "primaryContainer").value,
        onPrimaryContainer = animateColorAsState(rawScheme.onPrimaryContainer, themeAnim, label = "onPrimaryContainer").value,
        secondaryContainer = animateColorAsState(rawScheme.secondaryContainer, themeAnim, label = "secondaryContainer").value,
        onSecondaryContainer = animateColorAsState(rawScheme.onSecondaryContainer, themeAnim, label = "onSecondaryContainer").value,
        surface = animateColorAsState(rawScheme.surface, themeAnim, label = "surface").value,
        surfaceBright = animateColorAsState(rawScheme.surfaceBright, themeAnim, label = "surfaceBright").value,
        surfaceContainerLowest = animateColorAsState(rawScheme.surfaceContainerLowest, themeAnim, label = "scl0").value,
        surfaceContainerLow = animateColorAsState(rawScheme.surfaceContainerLow, themeAnim, label = "scl1").value,
        surfaceContainer = animateColorAsState(rawScheme.surfaceContainer, themeAnim, label = "sc").value,
        surfaceContainerHigh = animateColorAsState(rawScheme.surfaceContainerHigh, themeAnim, label = "sch").value,
        surfaceContainerHighest = animateColorAsState(rawScheme.surfaceContainerHighest, themeAnim, label = "schi").value,
        onSurface = animateColorAsState(rawScheme.onSurface, themeAnim, label = "onSurface").value,
        onSurfaceVariant = animateColorAsState(rawScheme.onSurfaceVariant, themeAnim, label = "onSurfaceVariant").value,
        outlineVariant = animateColorAsState(rawScheme.outlineVariant, themeAnim, label = "outlineVariant").value,
    )

    val statusColors = remember(animatedScheme, isDark, settings.colorStyle) {
        AppStatusColors.from(animatedScheme, isDark, settings.colorStyle)
    }
    val fontFamily = remember(settings.fontFamily) {
        AppText.resolveFontFamily(settings.fontFamily)
    }
    val typography = remember(settings.fontFamily, isCjk) {
        AppText.toTypography(settings.fontFamily, isCjk = isCjk)
    }
    val windowWidth = LocalWindowInfo.current.containerDpSize.width
    val baseDensity = LocalDensity.current
    val clampedScale = (baseDensity.fontScale * settings.textScale).coerceIn(0.8f, 2.0f)
    val spacing = remember(windowWidth, clampedScale) {
        AppSpacing.forWidth(windowWidth, clampedScale)
    }
    val appDensity = remember(baseDensity, settings.textScale) {
        Density(
            density = baseDensity.density,
            fontScale = (baseDensity.fontScale * settings.textScale).coerceIn(0.8f, 2.0f),
        )
    }

    if (!isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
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
        MaterialExpressiveTheme(
            colorScheme = animatedScheme,
            typography = typography,
            shapes = AppShapes.material,
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    }
}

@Composable
fun ElevatedSurfaceTheme(
    content: @Composable () -> Unit,
) {
    val alreadyElevated = LocalIsElevatedSurface.current
    val isDark = AppTheme.isDark
    if (alreadyElevated || !isDark) {
        content()
        return
    }
    val baseScheme = AppTheme.colorScheme
    val baseColors = AppTheme.colors
    val elevatedScheme = remember(baseScheme) {
        baseScheme.elevatedForDark(isDark = true)
    }
    val elevatedColors = remember(elevatedScheme, baseColors) {
        baseColors.copy(
            status = AppStatusColors.from(elevatedScheme, isDark = true, style = baseColors.colorStyle),
        )
    }
    CompositionLocalProvider(
        LocalIsElevatedSurface provides true,
        LocalAppColors provides elevatedColors,
        LocalSurfaceLevel provides SurfaceLevel.PAGE,
    ) {
        MaterialTheme(
            colorScheme = elevatedScheme,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes,
            content = content,
        )
    }
}
