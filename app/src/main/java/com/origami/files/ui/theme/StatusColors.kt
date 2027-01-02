package com.origami.files.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb

@Immutable
data class AppStatusColors(
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val errorFill: Color,
    val onErrorFill: Color,
    val destructive: Color,
    val series2: Color,
) {
    companion object {
        fun from(scheme: ColorScheme, isDark: Boolean, style: ColorStyle): AppStatusColors {
            val vivid = style == ColorStyle.VIVID || style == ColorStyle.TINTED
            val green = Color(0xFF4CAF50).toArgb()
            val amber = Color(0xFFFF9800).toArgb()
            // Status text is used on cards, inset task rows and elevated sheets.
            // Check the least contrasting neutral once, when the palette changes.
            val background = scheme.surfaceContainerHighest
            val ink = if (isDark) Color.White else Color.Black
            val onFill = if (isDark) Color.Black else Color.White
            val success = if (vivid) {
                if (isDark) Color(0xFF30D158) else Color(0xFF34C759)
            } else {
                toneColorOf(argb = green, tone = if (isDark) 80.0 else 40.0)
            }
            val warning = if (vivid) {
                if (isDark) Color(0xFFFF9F0A) else Color(0xFFFF8D28)
            } else {
                toneColorOf(argb = amber, tone = if (isDark) 80.0 else 40.0)
            }
            val destructive = if (isDark) Color(0xFFFF4245) else Color(0xFFFF383C)
            return AppStatusColors(
                success = success.readableOn(background, ink),
                onSuccess = onFill,
                successContainer = toneColorOf(
                    argb = green,
                    tone = if (isDark) 24.0 else 90.0,
                    maxChroma = 16.0,
                ),
                onSuccessContainer = toneColorOf(
                    argb = green,
                    tone = if (isDark) 88.0 else 28.0,
                    maxChroma = 28.0,
                ),
                warning = warning.readableOn(background, ink),
                onWarning = onFill,
                warningContainer = toneColorOf(
                    argb = amber,
                    tone = if (isDark) 26.0 else 90.0,
                    maxChroma = 16.0,
                ),
                onWarningContainer = toneColorOf(
                    argb = amber,
                    tone = if (isDark) 88.0 else 28.0,
                    maxChroma = 28.0,
                ),
                errorFill = if (vivid) destructive.readableOn(onFill, ink) else scheme.error,
                onErrorFill = if (vivid) onFill else scheme.onError,
                destructive = destructive.readableOn(background, ink),
                series2 = scheme.primary
                    .copy(alpha = 0.45f)
                    .compositeOver(SurfaceLevel.CARD.colorOf(scheme, isDark)),
            )
        }
    }
}
