package com.origami.files.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.kyant.capsule.ContinuousRoundedRectangle
import com.origami.files.ui.theme.*

@Composable
fun ListSectionHeader(title: String, modifier: Modifier = Modifier, topPadding: Dp = AppTheme.spacing.listSectionGap, trailing: @Composable RowScope.() -> Unit = {}) {
    val spacing = AppTheme.spacing
    Row(modifier.fillMaxWidth().padding(start = spacing.listInsets.leading, end = spacing.listInsets.trailing, top = topPadding, bottom = spacing.listHeaderGap),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, style = AppText.FOOTNOTE.style(true, AppTheme.fontFamily).toTabular(), color = AppTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space8), content = trailing)
    }
}

@Composable
fun InfoSectionHeader(title: String, icon: ImageVector, modifier: Modifier = Modifier) {
    val spacing = AppTheme.spacing; val fg = AppTheme.colorScheme.onSurfaceVariant
    Row(modifier.fillMaxWidth().padding(start = spacing.listInsets.leading, end = spacing.listInsets.trailing, bottom = spacing.infoSectionContentGap),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(AppSpace.space18))
        Text(title, style = AppText.FOOTNOTE.style(true, AppTheme.fontFamily), color = fg, maxLines = 1)
    }
}

@Composable
fun GroupedListSection(modifier: Modifier = Modifier, horizontalMargin: Dp = AppTheme.spacing.listInsets.margin, content: @Composable ColumnScope.() -> Unit) {
    val cardColor = currentSurfaceColor(SurfaceLevel.CARD)
    SurfaceLevelScope(SurfaceLevel.CARD) {
        Column(modifier.fillMaxWidth().padding(horizontal = horizontalMargin).clip(AppShapes.ListGroup).background(cardColor), content = content)
    }
}

fun groupedItemShape(index: Int, count: Int): Shape = when {
    count <= 1 -> AppShapes.ListGroup
    index == 0 -> ContinuousRoundedRectangle(AppCorner.LIST_GROUP, AppCorner.LIST_GROUP, AppCorner.NONE, AppCorner.NONE)
    index == count - 1 -> ContinuousRoundedRectangle(AppCorner.NONE, AppCorner.NONE, AppCorner.LIST_GROUP, AppCorner.LIST_GROUP)
    else -> RectangleShape
}

@Composable
fun LazyGroupedRowContainer(index: Int, count: Int, modifier: Modifier = Modifier, horizontalMargin: Dp = AppTheme.spacing.listInsets.margin, dividerStartInset: Dp? = null, content: @Composable () -> Unit) {
    val cardColor = currentSurfaceColor(SurfaceLevel.CARD)
    SurfaceLevelScope(SurfaceLevel.CARD) {
        Column(modifier.fillMaxWidth().padding(horizontal = horizontalMargin).clip(groupedItemShape(index, count)).background(cardColor)) {
            content()
            if (dividerStartInset != null && index < count - 1) ListRowDivider(startInset = dividerStartInset)
        }
    }
}

@Composable
fun ListRowDivider(hasLeadingIcon: Boolean = false, startInset: Dp = if (hasLeadingIcon) AppTheme.spacing.listRowIconDividerInset else AppTheme.spacing.listInsets.leading) {
    HorizontalDivider(Modifier.padding(start = startInset), AppSizes.hairline, AppTheme.colorScheme.outlineVariant)
}

@Composable
fun PrismListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    leadingIcon: ImageVector? = null,
    leadingPlateColor: Color? = null,
    showChevron: Boolean = false,
    titleColor: Color = AppTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val spacing = AppTheme.spacing; val scheme = AppTheme.colorScheme; val iconStyle = AppTheme.settings.listIconStyle
    val verticalPad = if (subtitle == null) spacing.listRowSingleVerticalPadding else spacing.listRowTwoLineVerticalPadding
    Row(modifier.fillMaxWidth().heightIn(min = spacing.minTouchTarget).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(horizontal = spacing.listInsets.leading, vertical = verticalPad), verticalAlignment = Alignment.CenterVertically) {
        if (leadingIcon != null) {
            val plateColor = leadingPlateColor
            val usePlate = plateColor != null && iconStyle != ListIconStyle.LINEAR
            val plateBg = when {
                plateColor == null || !usePlate -> Color.Transparent
                iconStyle == ListIconStyle.SOLID -> plateColor
                else -> plateColor
                    .copy(alpha = if (AppTheme.isDark) 0.24f else 0.16f)
                    .compositeOver(currentSurfaceColor(SurfaceLevel.CARD))
            }
            val iconTint = when {
                plateColor == null || !usePlate -> scheme.onSurfaceVariant
                iconStyle == ListIconStyle.SOLID -> FileTypeStyle.contrastInkFor(plateColor)
                else -> plateColor
            }
            Box(Modifier.size(spacing.listBadgeSize).then(if (usePlate) Modifier.background(plateBg, AppShapes.badge(spacing.listBadgeSize)) else Modifier), contentAlignment = Alignment.Center) {
                Icon(leadingIcon, null, tint = iconTint, modifier = Modifier.size(if (usePlate) spacing.listBadgeGlyphSize else AppSpace.space22))
            }
            Spacer(Modifier.width(spacing.listBadgeTitleGap))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
            Text(title, style = AppText.BODY.style(fontFamily = AppTheme.fontFamily), color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (!value.isNullOrBlank()) { Spacer(Modifier.width(AppSpace.space8)); Text(value, style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (trailing != null) { Spacer(Modifier.width(AppSpace.space8)); trailing() }
        if (showChevron) { Spacer(Modifier.width(AppSpace.space4)); Icon(Icons.Rounded.ChevronRight, null, tint = scheme.onSurfaceVariant.copy(alpha = 0.65f), modifier = Modifier.size(AppSpace.space18)) }
    }
}
