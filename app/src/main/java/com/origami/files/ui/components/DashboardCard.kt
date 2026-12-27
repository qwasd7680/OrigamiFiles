package com.origami.files.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.origami.files.ui.theme.*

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
    val spacing = AppTheme.spacing; val isDark = AppTheme.isDark; val pureBlackCard = isDark && AppTheme.settings.pureBlack
    val haptic = LocalHapticFeedback.current; val shape = AppShapes.Card; val cardColor = currentSurfaceColor(SurfaceLevel.CARD)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(when { isLifted -> 1.04f; pressed && (onClick != null || onLongClick != null) -> 0.97f; else -> 1f }, AppSprings.cardPress(), label = "cardScale")
    val cardAlpha by animateFloatAsState(if (isDimmed) AppOpacity.OPACITY_55 else 1f, label = "cardAlpha")
    val wiggle = if (editMode && !isLifted && !AppTheme.reducedMotion) rememberInfiniteTransition(label = "wiggle").animateFloat(
        -1f, 1f, infiniteRepeatable(tween(AppDurations.SHORT_MS + (wigglePhase * AppDurations.WIGGLE_VARIATION_MS).toInt(), easing = LinearEasing), RepeatMode.Reverse), label = "swing") else null

    SurfaceLevelScope(SurfaceLevel.CARD) {
        Box(modifier.fillMaxWidth()
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale; rotationZ = (wiggle?.value ?: 0f) * 0.85f; alpha = cardAlpha }
            .then(if (pureBlackCard) Modifier else Modifier.origamiShadow(shape, if (isLifted) ShadowLevel.E2 else ShadowLevel.E1, isDark))
            .background(cardColor, shape)
            .then(if (pureBlackCard) Modifier.border(AppSizes.hairline, AppTheme.colorScheme.outlineVariant, shape) else Modifier)
            .then(if (clipContent) Modifier.clip(shape) else Modifier)
            .then(if ((onClick != null || onLongClick != null) && !editMode) Modifier.clip(shape).combinedClickable(interaction, null,
                onClick = { onClick?.invoke() }, onLongClick = onLongClick?.let { cb -> { haptic.performHapticFeedback(HapticFeedbackType.LongPress); cb() } }) else Modifier)
            .padding(padding ?: spacing.largeCardPadding)) { content() }
    }
}

@Composable
fun DashboardCardHeader(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    showChevron: Boolean = false,
    leading: @Composable RowScope.() -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val spacing = AppTheme.spacing; val scheme = AppTheme.colorScheme
    val titleStyle = if (!spacing.viewMode.isDesktop) DashboardText.mobileCardTitle(AppTheme.fontFamily).copy(color = scheme.onSurface)
    else DashboardText.cardTitle(AppTheme.fontFamily).copy(color = scheme.onSurfaceVariant)
    Row(modifier.fillMaxWidth().heightIn(min = spacing.cardHeaderHeight), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.cardHeaderGap)) {
        if (icon != null) Icon(icon, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(spacing.cardHeaderGlyphSize))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.cardHeaderGap)) {
            Text(title, style = titleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis); leading()
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.space6)) {
            trailing()
            if (showChevron) Icon(Icons.Rounded.ChevronRight, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(AppSpace.space18))
        }
    }
}

@Composable
fun StatusPill(label: String, isWarning: Boolean = false, isNeutral: Boolean = false, isPulsing: Boolean = false, modifier: Modifier = Modifier) {
    val status = AppTheme.status; val scheme = AppTheme.colorScheme; val spec = tween<Color>(AppDurations.FADE_TAB_MS)
    val bg by animateColorAsState(when { isNeutral -> currentSurfaceColor(SurfaceLevel.INSET); isWarning -> status.warningContainer; else -> status.successContainer }, spec, label = "statusBg")
    val fg by animateColorAsState(when { isNeutral -> scheme.onSurfaceVariant; isWarning -> status.onWarningContainer; else -> status.onSuccessContainer }, spec, label = "statusFg")
    val dot by animateColorAsState(when { isNeutral -> scheme.onSurfaceVariant; isWarning -> status.warning; else -> status.success }, spec, label = "statusDot")
    val dotAlpha = if (isPulsing && !AppTheme.reducedMotion) rememberInfiniteTransition(label = "statusPulse").animateFloat(
        0.35f, 1f, infiniteRepeatable(tween(AppDurations.STATUS_PULSE_MS, easing = AppEasing.easeInOut), RepeatMode.Reverse), label = "dotAlpha") else null
    Row(modifier.background(bg, AppShapes.Full).padding(horizontal = AppSpace.space8, vertical = AppSpace.space3), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space5)) {
        Box(Modifier.size(AppSpace.space6).graphicsLayer { alpha = dotAlpha?.value ?: 1f }.background(dot, AppShapes.Full))
        Text(label, style = AppText.CAPTION1.style(true, AppTheme.fontFamily), color = fg, maxLines = 1)
    }
}

@Composable
fun CountPill(count: Int, modifier: Modifier = Modifier) {
    Box(modifier.background(currentSurfaceColor(SurfaceLevel.INSET), AppShapes.Full).padding(horizontal = AppSpace.space8, vertical = AppSpace.space2), contentAlignment = Alignment.Center) {
        AnimatedContent(count, transitionSpec = {
            (slideInVertically(tween(AppDurations.MID_MS, easing = AppEasing.emphasizedDecelerate)) { it / 2 } + fadeIn(tween(AppDurations.SHORT_MS))) togetherWith
                (slideOutVertically(tween(AppDurations.PRESS_MS)) { -it / 2 } + fadeOut(tween(AppDurations.FAST_FADE_MS))) using SizeTransform(clip = false)
        }, label = "countPill") { Text(it.toString(), style = DashboardText.label(AppTheme.fontFamily), color = AppTheme.colorScheme.onSurfaceVariant) }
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
    Row(modifier, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
        AnimatedContent(value, transitionSpec = {
            (slideInVertically(tween(AppDurations.FADE_TAB_MS, easing = AppEasing.emphasizedDecelerate)) { it / 3 } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS))) togetherWith
                (slideOutVertically(tween(AppDurations.SHORT_MS)) { -it / 3 } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS))) using SizeTransform(clip = false)
        }, modifier = Modifier.alignByBaseline(), label = "figureValue") { targetVal ->
            Text(targetVal, style = DashboardText.figure(valueToken, AppTheme.fontFamily), color = valueColor, maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(valueToken.size * AppTheme.spacing.minFigureScale, valueToken.size))
        }
        if (!unit.isNullOrBlank()) Text(unit, style = DashboardText.unit(unitToken, AppTheme.fontFamily), color = unitColor, maxLines = 1, modifier = Modifier.alignByBaseline())
    }
}

@Composable
fun LetterAvatar(text: String, modifier: Modifier = Modifier, size: Dp = AppSpace.space36, color: Color? = null) {
    val bg = color?.copy(alpha = if (AppTheme.isDark) 0.22f else 0.14f) ?: currentSurfaceColor(SurfaceLevel.INSET)
    Box(modifier.size(size).background(bg, AppShapes.badge(size)), contentAlignment = Alignment.Center) {
        Text(text.take(2).uppercase(), style = AppText.CAPTION1.style(true, AppTheme.fontFamily), color = color ?: AppTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
fun SkeletonBox(modifier: Modifier = Modifier, shape: Shape = AppShapes.Md) {
    val pulse = if (AppTheme.reducedMotion) null else rememberInfiniteTransition(label = "skeleton").animateFloat(
        0.45f, 0.95f, infiniteRepeatable(tween(AppDurations.SKELETON_PERIOD_MS / 2, easing = LinearEasing), RepeatMode.Reverse), label = "skeletonAlpha")
    Box(modifier.graphicsLayer { alpha = pulse?.value ?: 0.72f }.background(currentSurfaceColor(SurfaceLevel.INSET), shape))
}
