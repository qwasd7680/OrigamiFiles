package com.origami.files.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.origami.files.i18n.AppStrings
import java.util.Locale
import kotlin.math.round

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

    val isBodyOrBelow: Boolean get() = ordinal >= BODY.ordinal

    fun lineHeightFor(isCjk: Boolean): TextUnit =
        if (!isCjk || !isBodyOrBelow) lineHeight else maxOf(lineHeight.value, round(size.value * 1.4f)).sp

    fun style(
        emphasized: Boolean = false,
        fontFamily: FontFamily = FontFamily.Default,
        isCjk: Boolean = isCjkLocale(AppStrings.activeLocale()),
    ): TextStyle = TextStyle(
        fontFamily = fontFamily,
        fontSize = size,
        lineHeight = lineHeightFor(isCjk),
        fontWeight = if (emphasized) emphasizedWeight else weight,
        letterSpacing = 0.sp,
        lineHeightStyle = EvenLineHeightStyle,
    )

    companion object {
        fun isCjkLocale(locale: Locale): Boolean =
            locale.language.lowercase(Locale.US) in setOf("zh", "ja")

        fun resolveFontFamily(family: AppFontFamily): FontFamily = when (family) {
            AppFontFamily.SYSTEM -> FontFamily.Default
            AppFontFamily.SANS_SERIF -> FontFamily.SansSerif
            AppFontFamily.SERIF -> FontFamily.Serif
            AppFontFamily.MONOSPACE -> FontFamily.Monospace
        }

        fun toTypography(
            family: AppFontFamily,
            isCjk: Boolean = isCjkLocale(AppStrings.activeLocale()),
        ): Typography {
            val ff = resolveFontFamily(family)
            return Typography(
                displayLarge = DISPLAY.style(emphasized = true, fontFamily = ff, isCjk = isCjk),
                displayMedium = LARGE_TITLE.style(emphasized = true, fontFamily = ff, isCjk = isCjk),
                displaySmall = DISPLAY.style(emphasized = false, fontFamily = ff, isCjk = isCjk),
                headlineLarge = LARGE_TITLE.style(emphasized = true, fontFamily = ff, isCjk = isCjk),
                headlineMedium = TITLE1.style(emphasized = false, fontFamily = ff, isCjk = isCjk),
                headlineSmall = PAGE_TITLE.style(emphasized = false, fontFamily = ff, isCjk = isCjk),
                titleLarge = TITLE2.style(emphasized = false, fontFamily = ff, isCjk = isCjk),
                titleMedium = HEADLINE.style(emphasized = false, fontFamily = ff, isCjk = isCjk),
                titleSmall = SUBHEADLINE.style(emphasized = true, fontFamily = ff, isCjk = isCjk),
                bodyLarge = BODY.style(emphasized = false, fontFamily = ff, isCjk = isCjk),
                bodyMedium = SUBHEADLINE.style(emphasized = false, fontFamily = ff, isCjk = isCjk),
                bodySmall = FOOTNOTE.style(emphasized = false, fontFamily = ff, isCjk = isCjk),
                labelLarge = CALLOUT.style(emphasized = true, fontFamily = ff, isCjk = isCjk),
                labelMedium = CAPTION1.style(emphasized = false, fontFamily = ff, isCjk = isCjk),
                labelSmall = CAPTION2.style(emphasized = false, fontFamily = ff, isCjk = isCjk),
            )
        }
    }
}

fun TextStyle.toTabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/** Specimen size is independent of the app's interface font setting. */
internal object FontSampleSize {
    val range = 12f..96f
    val initial = AppText.LARGE_TITLE.size.value
    const val lineHeightScale = 1.4f
}

object DashboardText {
    fun cardTitle(
        fontFamily: FontFamily = FontFamily.Default,
        isCjk: Boolean = AppText.isCjkLocale(AppStrings.activeLocale()),
    ): TextStyle = AppText.FOOTNOTE.style(emphasized = true, fontFamily = fontFamily, isCjk = isCjk)

    fun mobileCardTitle(
        fontFamily: FontFamily = FontFamily.Default,
        isCjk: Boolean = AppText.isCjkLocale(AppStrings.activeLocale()),
    ): TextStyle = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = fontFamily, isCjk = isCjk)

    fun figure(
        token: AppText,
        fontFamily: FontFamily = FontFamily.Default,
        isCjk: Boolean = AppText.isCjkLocale(AppStrings.activeLocale()),
    ): TextStyle = token.style(emphasized = true, fontFamily = fontFamily, isCjk = isCjk)
        .toTabular()
        .copy(letterSpacing = (-0.02f * token.size.value).sp)

    fun unit(
        token: AppText = AppText.SUBHEADLINE,
        fontFamily: FontFamily = FontFamily.Default,
        isCjk: Boolean = AppText.isCjkLocale(AppStrings.activeLocale()),
    ): TextStyle = token.style(emphasized = true, fontFamily = fontFamily, isCjk = isCjk)

    fun label(
        fontFamily: FontFamily = FontFamily.Default,
        isCjk: Boolean = AppText.isCjkLocale(AppStrings.activeLocale()),
    ): TextStyle = AppText.CAPTION1.style(emphasized = false, fontFamily = fontFamily, isCjk = isCjk).toTabular()

    fun rowTitle(
        fontFamily: FontFamily = FontFamily.Default,
        isCjk: Boolean = AppText.isCjkLocale(AppStrings.activeLocale()),
    ): TextStyle = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = fontFamily, isCjk = isCjk)
}
