package com.origami.files.ui.theme

import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousCapsule
import com.kyant.capsule.ContinuousRoundedRectangle

object AppCorner {
    val NONE = 0.dp
    val XS = 4.dp
    val SM = 8.dp
    val TABLE_HEADER = 12.dp
    val BADGE = 14.dp
    val MD = 16.dp
    val TAB = 16.dp
    val LG = 20.dp
    val BLOCK_DESKTOP = 20.dp
    val BLOCK_MOBILE = 22.dp
    val XL = 24.dp
    val LIST_GROUP = 26.dp
    val XXL = 28.dp
    val CARD_DESKTOP = 32.dp
    val CARD_MOBILE = 34.dp
    val ALERT = 34.dp
    val SHEET = 38.dp
    val FULL = 1000.dp

    fun fit(shortestSide: Dp): Dp {
        val limit = shortestSide / 3f
        return when {
            limit >= XXL -> XXL
            limit >= XL -> XL
            limit >= LG -> LG
            limit >= MD -> MD
            limit >= SM -> SM
            limit >= XS -> XS
            else -> NONE
        }
    }

    fun badgeCornerFor(size: Dp): Dp = size * 0.27f
}

object AppShapes {
    val Xs: Shape = ContinuousRoundedRectangle(AppCorner.XS)
    val Sm: Shape = ContinuousRoundedRectangle(AppCorner.SM)
    val TableHeader: Shape = ContinuousRoundedRectangle(AppCorner.TABLE_HEADER)
    val Badge: Shape = ContinuousRoundedRectangle(AppCorner.BADGE)
    val Md: Shape = ContinuousRoundedRectangle(AppCorner.MD)
    val Tab: Shape = ContinuousRoundedRectangle(AppCorner.TAB)
    val Lg: Shape = ContinuousRoundedRectangle(AppCorner.LG)
    val BlockMobile: Shape = ContinuousRoundedRectangle(AppCorner.BLOCK_MOBILE)
    val BlockDesktop: Shape = ContinuousRoundedRectangle(AppCorner.BLOCK_DESKTOP)
    val Xl: Shape = ContinuousRoundedRectangle(AppCorner.XL)
    val ListGroup: Shape = ContinuousRoundedRectangle(AppCorner.LIST_GROUP)
    val Xxl: Shape = ContinuousRoundedRectangle(AppCorner.XXL)
    val CardMobile: Shape = ContinuousRoundedRectangle(AppCorner.CARD_MOBILE)
    val CardDesktop: Shape = ContinuousRoundedRectangle(AppCorner.CARD_DESKTOP)
    val Alert: Shape = ContinuousRoundedRectangle(AppCorner.ALERT)
    val SheetTop: Shape = ContinuousRoundedRectangle(
        topStart = AppCorner.SHEET,
        topEnd = AppCorner.SHEET,
        bottomEnd = AppCorner.NONE,
        bottomStart = AppCorner.NONE,
    )
    val SheetFloating: Shape = ContinuousRoundedRectangle(AppCorner.SHEET)
    val Full: Shape = ContinuousCapsule

    fun of(radius: Dp): Shape = ContinuousRoundedRectangle(radius)
    fun badge(size: Dp): Shape = ContinuousRoundedRectangle(AppCorner.badgeCornerFor(size))

    fun card(viewMode: ViewMode): Shape =
        if (viewMode == ViewMode.MOBILE) CardMobile else CardDesktop

    fun block(viewMode: ViewMode): Shape =
        if (viewMode == ViewMode.MOBILE) BlockMobile else BlockDesktop

    val material = Shapes(
        extraSmall = ContinuousRoundedRectangle(AppCorner.XS),
        small = ContinuousRoundedRectangle(AppCorner.SM),
        medium = ContinuousRoundedRectangle(AppCorner.MD),
        large = ContinuousRoundedRectangle(AppCorner.XL),
        extraLarge = ContinuousRoundedRectangle(AppCorner.XXL),
    )
}
