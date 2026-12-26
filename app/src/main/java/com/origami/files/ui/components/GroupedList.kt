package com.origami.files.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.kyant.capsule.ContinuousRoundedRectangle
import com.origami.files.ui.theme.AppCorner
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.FileTypeStyle
import com.origami.files.ui.theme.ListIconStyle
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.SurfaceLevelScope
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.toTabular

@Composable
fun ListSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    topPadding: Dp = AppTheme.spacing.listSectionGap,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = spacing.listInsets.leading,
                end = spacing.listInsets.trailing,
                top = topPadding,
                bottom = spacing.listHeaderGap,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
            content = trailing,
        )
    }
}

@Composable
fun InfoSectionHeader(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = spacing.listInsets.leading,
                end = spacing.listInsets.trailing,
                bottom = spacing.infoSectionContentGap,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(AppSpace.space18),
        )
        Text(
            text = title,
            style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * iOS-style inset grouped list section: 26dp continuous corner, card surface, NO shadow (DESIGN.md §4.1 & §12).
 */
@Composable
fun GroupedListSection(
    modifier: Modifier = Modifier,
    horizontalMargin: Dp = AppTheme.spacing.listInsets.margin,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cardColor = currentSurfaceColor(SurfaceLevel.CARD)
    SurfaceLevelScope(SurfaceLevel.CARD) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalMargin)
                .clip(AppShapes.ListGroup)
                .background(cardColor),
            content = content,
        )
    }
}

fun groupedItemShape(index: Int, count: Int): Shape = when {
    count <= 1 -> AppShapes.ListGroup
    index == 0 -> ContinuousRoundedRectangle(
        topStart = AppCorner.LIST_GROUP,
        topEnd = AppCorner.LIST_GROUP,
        bottomEnd = AppCorner.NONE,
        bottomStart = AppCorner.NONE,
    )
    index == count - 1 -> ContinuousRoundedRectangle(
        topStart = AppCorner.NONE,
        topEnd = AppCorner.NONE,
        bottomEnd = AppCorner.LIST_GROUP,
        bottomStart = AppCorner.LIST_GROUP,
    )
    else -> RectangleShape
}

/**
 * Virtualized single-row wrapper for LazyColumn items that renders seamlessly as an iOS inset grouped list.
 */
@Composable
fun LazyGroupedRowContainer(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    horizontalMargin: Dp = AppTheme.spacing.listInsets.margin,
    dividerStartInset: Dp? = null,
    content: @Composable () -> Unit,
) {
    val cardColor = currentSurfaceColor(SurfaceLevel.CARD)
    val shape = groupedItemShape(index, count)
    SurfaceLevelScope(SurfaceLevel.CARD) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalMargin)
                .clip(shape)
                .background(cardColor),
        ) {
            content()
            if (dividerStartInset != null && index < count - 1) {
                ListRowDivider(startInset = dividerStartInset)
            }
        }
    }
}

@Composable
fun ListRowDivider(
    hasLeadingIcon: Boolean = false,
    startInset: Dp = if (hasLeadingIcon) AppTheme.spacing.listRowIconDividerInset else AppTheme.spacing.listInsets.leading,
) {
    HorizontalDivider(
        modifier = Modifier.padding(start = startInset),
        thickness = AppSizes.hairline,
        color = AppTheme.colorScheme.outlineVariant,
    )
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
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val iconStyle = AppTheme.settings.listIconStyle
    val verticalPadding = if (subtitle == null) {
        spacing.listRowSingleVerticalPadding
    } else {
        spacing.listRowTwoLineVerticalPadding
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = spacing.minTouchTarget)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = spacing.listInsets.leading, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            when {
                leadingPlateColor != null && iconStyle == ListIconStyle.SOLID -> {
                    Box(
                        modifier = Modifier
                            .size(spacing.listBadgeSize)
                            .background(leadingPlateColor, AppShapes.badge(spacing.listBadgeSize)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = null,
                            tint = FileTypeStyle.contrastInkFor(leadingPlateColor),
                            modifier = Modifier.size(spacing.listBadgeGlyphSize),
                        )
                    }
                }
                leadingPlateColor != null && iconStyle == ListIconStyle.SOFT -> {
                    val softBg = leadingPlateColor
                        .copy(alpha = if (isDark) 0.24f else 0.16f)
                        .compositeOver(currentSurfaceColor(SurfaceLevel.CARD))
                    Box(
                        modifier = Modifier
                            .size(spacing.listBadgeSize)
                            .background(softBg, AppShapes.badge(spacing.listBadgeSize)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = null,
                            tint = leadingPlateColor,
                            modifier = Modifier.size(spacing.listBadgeGlyphSize),
                        )
                    }
                }
                else -> {
                    Box(
                        modifier = Modifier.size(spacing.listBadgeSize),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(AppSpace.space22),
                        )
                    }
                }
            }
            Spacer(Modifier.width(spacing.listBadgeTitleGap))
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
        ) {
            Text(
                text = title,
                style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(AppSpace.space8))
            Text(
                text = value,
                style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(AppSpace.space8))
            trailing()
        }
        if (showChevron) {
            Spacer(Modifier.width(AppSpace.space4))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(AppSpace.space18),
            )
        }
    }
}
