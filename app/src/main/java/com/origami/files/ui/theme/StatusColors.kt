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
        private val VividSuccessLight = Color(0xFF34C759)
        private val VividSuccessDark = Color(0xFF30D158)
        private val VividWarningLight = Color(0xFFFF8D28)
        private val VividWarningDark = Color(0xFFFF9F0A)
        private val VividErrorLight = Color(0xFFFF383C)
        private val VividErrorDark = Color(0xFFFF4245)

        fun from(
            scheme: ColorScheme,
            isDark: Boolean,
            style: ColorStyle,
        ): AppStatusColors {
            val isVivid = style == ColorStyle.VIVID || style == ColorStyle.TINTED
            val card = SurfaceLevel.CARD.colorOf(scheme, isDark)
            val success = when {
                isVivid && isDark -> VividSuccessDark
                isVivid -> VividSuccessLight
                else -> toneColorOf(Color(0xFF4CAF50).toArgb(), if (isDark) 80.0 else 40.0)
            }
            val warning = when {
                isVivid && isDark -> VividWarningDark
                isVivid -> VividWarningLight
                else -> toneColorOf(Color(0xFFFF9800).toArgb(), if (isDark) 80.0 else 40.0)
            }
            val successContainer = toneColorOf(
                Color(0xFF4CAF50).toArgb(),
                tone = if (isDark) 24.0 else 90.0,
                maxChroma = 16.0,
            )
            val onSuccessContainer = toneColorOf(
                Color(0xFF4CAF50).toArgb(),
                tone = if (isDark) 88.0 else 28.0,
                maxChroma = 28.0,
            )
            val warningContainer = toneColorOf(
                Color(0xFFFF9800).toArgb(),
                tone = if (isDark) 26.0 else 90.0,
                maxChroma = 16.0,
            )
            val onWarningContainer = toneColorOf(
                Color(0xFFFF9800).toArgb(),
                tone = if (isDark) 88.0 else 28.0,
                maxChroma = 28.0,
            )
            val destructive = if (isDark) VividErrorDark else VividErrorLight
            val errorFill = if (isVivid) destructive else scheme.error
            val onErrorFill = if (isVivid) Color.White else scheme.onError

            return AppStatusColors(
                success = success,
                onSuccess = if (isDark && !isVivid) Color(0xFF0A2E12) else Color.White,
                successContainer = successContainer,
                onSuccessContainer = onSuccessContainer,
                warning = warning,
                onWarning = if (isDark) Color(0xFF2E1A00) else Color.White,
                warningContainer = warningContainer,
                onWarningContainer = onWarningContainer,
                errorFill = errorFill,
                onErrorFill = onErrorFill,
                destructive = destructive,
                series2 = scheme.primary.copy(alpha = 0.45f).compositeOver(card),
            )
        }
    }
}
