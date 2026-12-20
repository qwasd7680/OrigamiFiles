package com.origami.files.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

enum class ViewMode {
    MOBILE,
    LAPTOP,
    DESKTOP;

    val isDesktop: Boolean get() = this != MOBILE

    companion object {
        fun forWidth(width: Dp): ViewMode = when {
            width < 600.dp -> MOBILE
            width < 840.dp -> LAPTOP
            else -> DESKTOP
        }
    }
}

@Immutable
data class ListInsets(
    val margin: Dp,
    val leading: Dp,
) {
    val trailing: Dp get() = margin

    companion object {
        val Compact = ListInsets(margin = 16.dp, leading = 16.dp)
        val Regular = ListInsets(margin = 20.dp, leading = 16.dp)
        val Wide = ListInsets(margin = 20.dp, leading = 20.dp)

        fun forWidth(width: Dp): ListInsets = when {
            width > 402.dp -> Wide
            width >= 400.dp -> Regular
            else -> Compact
        }
    }
}

@Immutable
data class AppSpacing(
    val viewMode: ViewMode,
    val screenWidth: Dp,
    val fontScale: Float,
    val listInsets: ListInsets,
) {
    private val adaptiveScale: Float get() = 1f + (fontScale - 1f) * 0.5f

    fun ap(value: Dp): Dp = value * adaptiveScale
    fun mAp(value: Dp): Dp = value * min(adaptiveScale, 1f)

    val cardGap: Dp
        get() = mAp(
            when (viewMode) {
                ViewMode.MOBILE -> 8.dp
                ViewMode.LAPTOP -> 12.dp
                ViewMode.DESKTOP -> 16.dp
            },
        )

    val mobileSideMargin: Dp
        get() = max(16f, (screenWidth.value - 560f) / 2f).dp

    val dashboardColumns: Int
        get() = when {
            viewMode == ViewMode.MOBILE -> 1
            screenWidth < 860.dp -> 2
            else -> 4
        }

    val largeCardPadding: PaddingValues
        get() = if (viewMode == ViewMode.MOBILE) {
            PaddingValues(horizontal = 20.dp, vertical = 18.dp)
        } else {
            PaddingValues(horizontal = 22.dp, vertical = 20.dp)
        }

    val smallCardPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 12.dp)

    val cardHeaderHeight: Dp get() = (if (viewMode == ViewMode.MOBILE) 26.dp else 24.dp) * max(1f, adaptiveScale)
    val cardHeaderGlyphSize: Dp = 18.dp
    val cardHeaderGap: Dp = 8.dp

    val infoSectionSpacing: Dp = 16.dp
    val infoSectionContentGap: Dp = 8.dp
    val appBarContentGap: Dp = 12.dp

    val listSectionGap: Dp = 35.dp
    val listHeaderGap: Dp = 6.dp
    val listRowMinHeight: Dp = 44.dp
    val minTouchTarget: Dp = 48.dp
    val listRowSingleVerticalPadding: Dp = 15.5.dp
    val listRowTwoLineVerticalPadding: Dp = 10.dp
    val listBadgeSize: Dp = 30.dp
    val listBadgeGlyphSize: Dp = 20.dp
    val listBadgeTitleGap: Dp = 12.dp
    val listLeadingTitleGap: Dp = 16.dp
    val fileRowThumbSize: Dp = 40.dp
    val categoryBadgeSize: Dp = 48.dp
    val detailBadgeSize: Dp = 72.dp

    val topBarHeight: Dp = 72.dp
    val sheetToolbarHeight: Dp = 48.dp
    val sheetAppBarHeight: Dp = 68.dp

    val navBarHeight: Dp = 62.dp
    val navBarPadding: Dp = 4.dp
    val navBarEdgeMargin: Dp = 21.dp
    val navBarIconSize: Dp = 26.dp
    val navBarBottomPadding: Dp = 12.dp
    val listBottomClearance: Dp = 32.dp

    val buttonGroupInset: Dp = 8.dp
    val toggleIconPlateSize: Dp = 48.dp
    val proportionBarHeight: Dp = 8.dp
    val proportionBarGap: Dp = 2.dp
    val wavyStrokeWidth: Dp = 4.dp
    val wavyAmplitude: Dp = 3.dp
    val wavyWavelength: Dp = 12.dp
    val wavyGap: Dp = 6.dp
    val wavyStopSize: Dp = 4.dp

    val bannerMinHeight: Dp = 52.dp
    val bannerMaxWidth: Dp = 556.dp
    val bannerGap: Dp = 8.dp

    val popupMinWidth: Dp = 160.dp
    val popupMaxWidth: Dp = 280.dp
    val popupCardInset: Dp = 8.dp
    val popupItemPadding: Dp = 12.dp

    val dialogMinWidth: Dp = 280.dp
    val dialogHorizontalInset: Dp = 40.dp

    val space2: Dp = 2.dp
    val space4: Dp = 4.dp
    val space6: Dp = 6.dp
    val space8: Dp = 8.dp
    val space10: Dp = 10.dp
    val space12: Dp = 12.dp
    val space14: Dp = 14.dp
    val space16: Dp = 16.dp
    val space20: Dp = 20.dp
    val space24: Dp = 24.dp
    val space32: Dp = 32.dp

    val gridMinCellWidth: Dp = 110.dp
    val maxTitleTextScale: Float = 1.34f
    val minFigureScale: Float = 0.75f

    companion object {
        fun forWidth(width: Dp, fontScale: Float = 1f): AppSpacing = AppSpacing(
            viewMode = ViewMode.forWidth(width),
            screenWidth = width,
            fontScale = fontScale,
            listInsets = ListInsets.forWidth(width),
        )
    }
}

val LocalAppSpacing = staticCompositionLocalOf {
    AppSpacing.forWidth(412.dp, 1f)
}
