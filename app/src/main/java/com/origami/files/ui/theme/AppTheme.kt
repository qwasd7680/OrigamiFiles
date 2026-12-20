package com.origami.files.ui.theme

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class OrigamiColors(
    val status: AppStatusColors,
    val isDark: Boolean,
    val colorStyle: ColorStyle,
)

val LocalAppColors = staticCompositionLocalOf {
    val defaultScheme = buildAppColorScheme(DefaultBrandSeedColor, isDark = false, style = ColorStyle.VIVID)
    OrigamiColors(
        status = AppStatusColors.from(defaultScheme, isDark = false, style = ColorStyle.VIVID),
        isDark = false,
        colorStyle = ColorStyle.VIVID,
    )
}

val LocalThemeSettings = staticCompositionLocalOf { ThemeSettings() }
val LocalAppFontFamily = staticCompositionLocalOf<FontFamily> { FontFamily.Default }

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

    val rawScheme = rememberAppColorScheme(settings, isDark)
    val themeAnim = tween<androidx.compose.ui.graphics.Color>(
        durationMillis = AppDurations.MID_MS,
        easing = AppEasing.standard,
    )

    val animatedScheme = rawScheme.copy(
        primary = animateColorAsState(rawScheme.primary, themeAnim, label = "primary").value,
        onPrimary = animateColorAsState(rawScheme.onPrimary, themeAnim, label = "onPrimary").value,
        primaryContainer = animateColorAsState(rawScheme.primaryContainer, themeAnim, label = "primaryContainer").value,
        onPrimaryContainer = animateColorAsState(rawScheme.onPrimaryContainer, themeAnim, label = "onPrimaryContainer").value,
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
    val typography = remember(settings.fontFamily) {
        AppText.toTypography(settings.fontFamily)
    }
    val configuration = LocalConfiguration.current
    val baseDensity = LocalDensity.current
    val clampedScale = (baseDensity.fontScale * settings.textScale).coerceIn(0.8f, 2.0f)
    val spacing = remember(configuration.screenWidthDp, clampedScale) {
        AppSpacing.forWidth(configuration.screenWidthDp.dp, clampedScale)
    }
    val appDensity = remember(baseDensity, settings.textScale) {
        Density(
            density = baseDensity.density,
            fontScale = (baseDensity.fontScale * settings.textScale).coerceIn(0.8f, 2.0f),
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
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
