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
    val MD = 16.dp
    val LG = 20.dp
    val XL = 24.dp
    val LIST_GROUP = 26.dp
    val CARD = 34.dp
    val SHEET = 38.dp
    val FULL = 1000.dp

    private val ladder = listOf(CARD, LIST_GROUP, XL, LG, MD, SM, XS)

    fun fit(shortestSide: Dp): Dp = ladder.firstOrNull { shortestSide / 3f >= it } ?: NONE

    fun badgeCornerFor(size: Dp): Dp = size * 0.27f
}

object AppShapes {
    val Xs: Shape = ContinuousRoundedRectangle(AppCorner.XS)
    val Sm: Shape = ContinuousRoundedRectangle(AppCorner.SM)
    val Md: Shape = ContinuousRoundedRectangle(AppCorner.MD)
    val Lg: Shape = ContinuousRoundedRectangle(AppCorner.LG)
    val Xl: Shape = ContinuousRoundedRectangle(AppCorner.XL)
    val ListGroup: Shape = ContinuousRoundedRectangle(AppCorner.LIST_GROUP)
    val Card: Shape = ContinuousRoundedRectangle(AppCorner.CARD)
    val SheetTop: Shape = ContinuousRoundedRectangle(
        AppCorner.SHEET,
        AppCorner.SHEET,
        AppCorner.NONE,
        AppCorner.NONE,
    )
    val Full: Shape = ContinuousCapsule

    fun of(radius: Dp): Shape = ContinuousRoundedRectangle(radius)

    fun badge(size: Dp): Shape = ContinuousRoundedRectangle(AppCorner.badgeCornerFor(size))

    val material = Shapes(
        extraSmall = ContinuousRoundedRectangle(AppCorner.XS),
        small = ContinuousRoundedRectangle(AppCorner.SM),
        medium = ContinuousRoundedRectangle(AppCorner.MD),
        large = ContinuousRoundedRectangle(AppCorner.XL),
        extraLarge = ContinuousRoundedRectangle(AppCorner.CARD),
    )
}
