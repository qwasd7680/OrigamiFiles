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

    fun fit(shortestSide: Dp): Dp {
        val limit = shortestSide / 3f
        return when {
            limit >= CARD -> CARD
            limit >= LIST_GROUP -> LIST_GROUP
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
    val Md: Shape = ContinuousRoundedRectangle(AppCorner.MD)
    val Lg: Shape = ContinuousRoundedRectangle(AppCorner.LG)
    val Xl: Shape = ContinuousRoundedRectangle(AppCorner.XL)
    val ListGroup: Shape = ContinuousRoundedRectangle(AppCorner.LIST_GROUP)
    val Card: Shape = ContinuousRoundedRectangle(AppCorner.CARD)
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

    val material = Shapes(
        extraSmall = ContinuousRoundedRectangle(AppCorner.XS),
        small = ContinuousRoundedRectangle(AppCorner.SM),
        medium = ContinuousRoundedRectangle(AppCorner.MD),
        large = ContinuousRoundedRectangle(AppCorner.XL),
        extraLarge = ContinuousRoundedRectangle(AppCorner.CARD),
    )
}
