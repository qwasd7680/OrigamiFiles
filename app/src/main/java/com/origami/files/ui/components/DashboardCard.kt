package com.origami.files.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppOpacity
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.DashboardText
import com.origami.files.ui.theme.ShadowLevel
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.SurfaceLevelScope
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.origamiShadow

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DashboardCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    editMode: Boolean = false,
    isDimmed: Boolean = false,
    isLifted: Boolean = false,
    wigglePhase: Float = 0f,
    clipContent: Boolean = false,
    content: @Composable () -> Unit,
) {
    val spacing = AppTheme.spacing
    val isDark = AppTheme.isDark
    val pureBlackCard = isDark && AppTheme.settings.pureBlack
    val haptic = LocalHapticFeedback.current
    val shape = AppShapes.Card
    val cardColor = currentSurfaceColor(SurfaceLevel.CARD)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = when {
            isLifted -> 1.04f
            pressed && (onClick != null || onLongClick != null) -> 0.97f
            else -> 1f
        },
        animationSpec = AppSprings.cardPress(),
        label = "cardScale",
    )
    val cardAlpha by animateFloatAsState(
        targetValue = if (isDimmed) AppOpacity.OPACITY_55 else 1f,
        label = "cardAlpha",
    )
    val wiggle = if (editMode && !isLifted && !AppTheme.reducedMotion) {
        rememberInfiniteTransition(label = "wiggle").animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = AppDurations.SHORT_MS +
                        (wigglePhase * AppDurations.WIGGLE_VARIATION_MS).toInt(),
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "swing",
        )
    } else {
        null
    }

    SurfaceLevelScope(SurfaceLevel.CARD) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                    rotationZ = (wiggle?.value ?: 0f) * 0.85f
                }
                .then(
                    if (pureBlackCard) {
                        Modifier
                    } else {
                        Modifier.origamiShadow(
                            shape = shape,
                            level = if (isLifted) ShadowLevel.E2 else ShadowLevel.E1,
                            isDark = isDark,
                        )
                    },
                )
                .then(if (editMode) Modifier.clearAndSetSemantics {} else Modifier)
                .alpha(cardAlpha)
                .background(cardColor, shape)
                .then(
                    if (pureBlackCard) {
                        Modifier.border(AppSizes.hairline, AppTheme.colorScheme.outlineVariant, shape)
                    } else {
                        Modifier
                    },
                )
                .then(if (clipContent) Modifier.clip(shape) else Modifier)
                .then(
                    if ((onClick != null || onLongClick != null) && !editMode) {
                        Modifier
                            .clip(shape)
                            .combinedClickable(
                                interactionSource = interaction,
                                indication = null,
                                onClick = { onClick?.invoke() },
                                onLongClick = onLongClick?.let { cb ->
                                    {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        cb()
                                    }
                                },
                            )
                    } else {
                        Modifier
                    },
                )
                .padding(padding ?: spacing.largeCardPadding),
        ) {
            content()
        }
    }
}

@Composable
fun DashboardCardHeader(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    showChevron: Boolean = false,
    editing: Boolean = false,
    leading: @Composable RowScope.() -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val titleStyle = if (!spacing.viewMode.isDesktop) {
        DashboardText.mobileCardTitle(AppTheme.fontFamily).copy(color = scheme.onSurface)
    } else {
        DashboardText.cardTitle(AppTheme.fontFamily).copy(color = scheme.onSurfaceVariant)
    }
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = spacing.cardHeaderHeight)
            .then(if (editing) Modifier.padding(end = spacing.minTouchTarget * 3) else Modifier),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.cardHeaderGap),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(spacing.cardHeaderGlyphSize),
                )
            }
            Text(
                text = title,
                style = titleStyle,
                maxLines = if (editing) 3 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!editing) leading()
        }
        if (!editing) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.space6),
            ) {
                trailing()
                if (showChevron) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(AppSpace.space18),
                    )
                }
            }
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    isWarning: Boolean = false,
    isNeutral: Boolean = false,
    isPulsing: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val status = AppTheme.status
    val scheme = AppTheme.colorScheme
    val spec = tween<Color>(AppDurations.FADE_TAB_MS)
    val bg by animateColorAsState(
        targetValue = when {
            isNeutral -> currentSurfaceColor(SurfaceLevel.INSET)
            isWarning -> status.warningContainer
            else -> status.successContainer
        },
        animationSpec = spec,
        label = "statusBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            isNeutral -> scheme.onSurfaceVariant
            isWarning -> status.onWarningContainer
            else -> status.onSuccessContainer
        },
        animationSpec = spec,
        label = "statusFg",
    )
    val dot by animateColorAsState(
        targetValue = when {
            isNeutral -> scheme.onSurfaceVariant
            isWarning -> status.warning
            else -> status.success
        },
        animationSpec = spec,
        label = "statusDot",
    )
    val dotAlpha = if (isPulsing && !AppTheme.reducedMotion) {
        rememberInfiniteTransition(label = "statusPulse").animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(AppDurations.STATUS_PULSE_MS, easing = AppEasing.easeInOut),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "dotAlpha",
        )
    } else {
        null
    }
    Row(
        modifier = modifier
            .background(bg, AppShapes.Full)
            .padding(horizontal = AppSpace.space8, vertical = AppSpace.space3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space5),
    ) {
        Box(
            modifier = Modifier
                .size(AppSpace.space6)
                .graphicsLayer { alpha = dotAlpha?.value ?: 1f }
                .background(dot, AppShapes.Full),
        )
        Text(
            text = label,
            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
fun CountPill(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(currentSurfaceColor(SurfaceLevel.INSET), AppShapes.Full)
            .padding(horizontal = AppSpace.space8, vertical = AppSpace.space2),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = count,
            transitionSpec = {
                (slideInVertically(tween(AppDurations.MID_MS, easing = AppEasing.emphasizedDecelerate)) { it / 2 } +
                    fadeIn(tween(AppDurations.SHORT_MS))) togetherWith
                    (slideOutVertically(tween(AppDurations.PRESS_MS)) { -it / 2 } +
                        fadeOut(tween(AppDurations.FAST_FADE_MS))) using SizeTransform(clip = false)
            },
            label = "countPill",
        ) {
            Text(
                text = it.toString(),
                style = DashboardText.label(AppTheme.fontFamily),
                color = AppTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun FigureText(
    value: String,
    unit: String? = null,
    modifier: Modifier = Modifier,
    valueToken: AppText = AppText.DISPLAY,
    unitToken: AppText = AppText.SUBHEADLINE,
    valueColor: Color = AppTheme.colorScheme.onSurface,
    unitColor: Color = AppTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
    ) {
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                (slideInVertically(tween(AppDurations.FADE_TAB_MS, easing = AppEasing.emphasizedDecelerate)) { it / 3 } +
                    fadeIn(tween(AppDurations.OVERLAY_ENTER_MS))) togetherWith
                    (slideOutVertically(tween(AppDurations.SHORT_MS)) { -it / 3 } +
                        fadeOut(tween(AppDurations.OVERLAY_EXIT_MS))) using SizeTransform(clip = false)
            },
            modifier = Modifier.alignByBaseline(),
            label = "figureValue",
        ) { targetVal ->
            Text(
                text = targetVal,
                style = DashboardText.figure(token = valueToken, fontFamily = AppTheme.fontFamily),
                color = valueColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = valueToken.size * AppTheme.spacing.minFigureScale,
                    maxFontSize = valueToken.size,
                ),
            )
        }
        if (!unit.isNullOrBlank()) {
            Text(
                text = unit,
                style = DashboardText.unit(token = unitToken, fontFamily = AppTheme.fontFamily),
                color = unitColor,
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
}

@Composable
fun LetterAvatar(
    text: String,
    modifier: Modifier = Modifier,
    size: Dp = AppSpace.space36,
    color: Color? = null,
) {
    val bg = color?.copy(alpha = if (AppTheme.isDark) 0.22f else 0.14f)
        ?: currentSurfaceColor(SurfaceLevel.INSET)
    Box(
        modifier = modifier
            .size(size)
            .background(bg, AppShapes.badge(size)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text.take(2).uppercase(),
            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = color ?: AppTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
fun SkeletonBox(modifier: Modifier = Modifier, shape: Shape = AppShapes.Md) {
    val pulse = if (AppTheme.reducedMotion) {
        null
    } else {
        rememberInfiniteTransition(label = "skeleton").animateFloat(
            initialValue = 0.45f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(AppDurations.SKELETON_PERIOD_MS / 2, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "skeletonAlpha",
        )
    }
    Box(
        modifier = modifier
            .graphicsLayer { alpha = pulse?.value ?: 0.72f }
            .background(currentSurfaceColor(SurfaceLevel.INSET), shape),
    )
}
