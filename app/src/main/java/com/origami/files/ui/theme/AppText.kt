package com.origami.files.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

private val EvenLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

enum class AppText(
    val size: TextUnit,
    val lineHeight: TextUnit,
    val weight: FontWeight = FontWeight.Normal,
    val emphasizedWeight: FontWeight = FontWeight.SemiBold,
) {
    DISPLAY(40.sp, 44.sp, FontWeight.Normal, FontWeight.Bold),
    LARGE_TITLE(34.sp, 41.sp, FontWeight.Normal, FontWeight.Bold),
    TITLE1(28.sp, 34.sp, FontWeight.Normal, FontWeight.Bold),
    PAGE_TITLE(24.sp, 30.sp, FontWeight.SemiBold, FontWeight.Bold),
    TITLE2(22.sp, 28.sp, FontWeight.Normal, FontWeight.Bold),
    TITLE3(20.sp, 25.sp, FontWeight.Normal, FontWeight.SemiBold),
    HEADLINE(17.sp, 22.sp, FontWeight.SemiBold, FontWeight.SemiBold),
    BODY(17.sp, 22.sp, FontWeight.Normal, FontWeight.SemiBold),
    CALLOUT(16.sp, 21.sp, FontWeight.Normal, FontWeight.SemiBold),
    SUBHEADLINE(15.sp, 20.sp, FontWeight.Normal, FontWeight.SemiBold),
    FOOTNOTE(13.sp, 18.sp, FontWeight.Normal, FontWeight.SemiBold),
    CAPTION1(12.sp, 16.sp, FontWeight.Normal, FontWeight.SemiBold),
    CAPTION2(11.sp, 13.sp, FontWeight.Normal, FontWeight.SemiBold);

    fun style(
        emphasized: Boolean = false,
        fontFamily: FontFamily = FontFamily.Default,
    ): TextStyle = TextStyle(
        fontFamily = fontFamily,
        fontSize = size,
        lineHeight = lineHeight,
        fontWeight = if (emphasized) emphasizedWeight else weight,
        letterSpacing = 0.sp,
        lineHeightStyle = EvenLineHeightStyle,
    )

    companion object {
        fun resolveFontFamily(family: AppFontFamily): FontFamily = when (family) {
            AppFontFamily.SYSTEM -> FontFamily.Default
            AppFontFamily.SANS_SERIF -> FontFamily.SansSerif
            AppFontFamily.SERIF -> FontFamily.Serif
            AppFontFamily.MONOSPACE -> FontFamily.Monospace
        }

        fun toTypography(family: AppFontFamily): Typography {
            val ff = resolveFontFamily(family)
            return Typography(
                displayLarge = DISPLAY.style(emphasized = true, fontFamily = ff),
                displayMedium = LARGE_TITLE.style(emphasized = true, fontFamily = ff),
                displaySmall = DISPLAY.style(fontFamily = ff),
                headlineLarge = LARGE_TITLE.style(emphasized = true, fontFamily = ff),
                headlineMedium = TITLE1.style(fontFamily = ff),
                headlineSmall = PAGE_TITLE.style(fontFamily = ff),
                titleLarge = TITLE2.style(fontFamily = ff),
                titleMedium = HEADLINE.style(fontFamily = ff),
                titleSmall = SUBHEADLINE.style(emphasized = true, fontFamily = ff),
                bodyLarge = BODY.style(fontFamily = ff),
                bodyMedium = SUBHEADLINE.style(fontFamily = ff),
                bodySmall = FOOTNOTE.style(fontFamily = ff),
                labelLarge = CALLOUT.style(emphasized = true, fontFamily = ff),
                labelMedium = CAPTION1.style(fontFamily = ff),
                labelSmall = CAPTION2.style(fontFamily = ff),
            )
        }
    }
}

fun TextStyle.toTabular(): TextStyle = copy(fontFeatureSettings = "tnum")

object DashboardText {
    fun cardTitle(fontFamily: FontFamily = FontFamily.Default): TextStyle =
        AppText.FOOTNOTE.style(emphasized = true, fontFamily = fontFamily)

    fun mobileCardTitle(fontFamily: FontFamily = FontFamily.Default): TextStyle =
        AppText.SUBHEADLINE.style(emphasized = true, fontFamily = fontFamily)

    fun figure(
        token: AppText,
        fontFamily: FontFamily = FontFamily.Default,
    ): TextStyle = token.style(emphasized = true, fontFamily = fontFamily)
        .toTabular()
        .copy(letterSpacing = (-0.02f * token.size.value).sp)

    fun unit(
        token: AppText = AppText.SUBHEADLINE,
        fontFamily: FontFamily = FontFamily.Default,
    ): TextStyle = token.style(emphasized = true, fontFamily = fontFamily)

    fun label(fontFamily: FontFamily = FontFamily.Default): TextStyle =
        AppText.CAPTION1.style(fontFamily = fontFamily).toTabular()

    fun rowTitle(fontFamily: FontFamily = FontFamily.Default): TextStyle =
        AppText.SUBHEADLINE.style(emphasized = true, fontFamily = fontFamily)
}
