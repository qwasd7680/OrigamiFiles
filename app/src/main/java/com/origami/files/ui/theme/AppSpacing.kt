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

    val largeCardPadding: PaddingValues = PaddingValues(AppSpace.space18)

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
    val listRowIconDividerInset: Dp get() = listInsets.leading + listBadgeSize + listBadgeTitleGap
    val fileRowDividerInset: Dp get() = listInsets.leading + fileRowThumbSize + listLeadingTitleGap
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
    val miniPlayerHeight: Dp = 64.dp
    val miniPlayerGap: Dp = 8.dp
    val miniPlayerCoverSize: Dp = 48.dp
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

    val space2: Dp = AppSpace.space2
    val space4: Dp = AppSpace.space4
    val space6: Dp = AppSpace.space6
    val space8: Dp = AppSpace.space8
    val space10: Dp = AppSpace.space10
    val space12: Dp = AppSpace.space12
    val space14: Dp = AppSpace.space14
    val space16: Dp = AppSpace.space16
    val space20: Dp = AppSpace.space20
    val space24: Dp = AppSpace.space24
    val space32: Dp = AppSpace.space32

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

/** Fixed spacing scale shared by composables, drawing scopes and modifier defaults. */
object AppSpace {
    val space0 = 0.dp
    val space1 = 1.dp
    val space2 = 2.dp
    val space3 = 3.dp
    val space4 = 4.dp
    val space5 = 5.dp
    val space6 = 6.dp
    val space7 = 7.dp
    val space8 = 8.dp
    val space10 = 10.dp
    val space12 = 12.dp
    val space14 = 14.dp
    val space16 = 16.dp
    val space18 = 18.dp
    val space20 = 20.dp
    val space22 = 22.dp
    val space24 = 24.dp
    val space28 = 28.dp
    val space30 = 30.dp
    val space32 = 32.dp
    val space34 = 34.dp
    val space36 = 36.dp
    val space40 = 40.dp
    val space44 = 44.dp
    val space48 = 48.dp
    val space52 = 52.dp
    val space56 = 56.dp
    val space72 = 72.dp
    val space76 = 76.dp
}

object AppSizes {
    val videoPreviewWidth = 124.dp
    val videoPreviewHeight = 72.dp
    val playerMaxHeight = 480.dp
    val playerProgressHeight = 3.dp
    val videoButton = 52.dp
    val videoSheetHeight = 480.dp
    val hairline = 0.5.dp
    val glassRim = 0.67.dp
    val lensRim = 0.75.dp
    val swatchOutline = 2.5.dp
    val swatch = 38.dp
    val connectionButton = 46.dp
    val cleanupButton = 50.dp
    val scanButton = 64.dp
    val transferDividerInset = 68.dp
    val connectionLabel = 82.dp
    val emptyBackdrop = 112.dp
    val appearancePreview = 164.dp
    val dashboardBackdrop = 168.dp
    val albumArtwork = 220.dp
    val emptyInsightHeight = 240.dp
    val navMaxWidth = 440.dp
    val insightMaxHeight = 640.dp
}
