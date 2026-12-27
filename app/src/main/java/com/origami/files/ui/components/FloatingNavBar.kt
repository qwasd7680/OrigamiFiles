package com.origami.files.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.ui.theme.*
import kotlinx.coroutines.*
import kotlin.math.*

enum class AppDestination(@StringRes val labelRes: Int, val selectedIcon: ImageVector, val unselectedIcon: ImageVector) {
    HOME(R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home),
    FILES(R.string.nav_files, Icons.Rounded.Folder, Icons.Outlined.Folder),
    CATEGORIES(R.string.nav_categories, Icons.Rounded.Category, Icons.Outlined.Category),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings);

    @StringRes fun displayLabelRes(playerMode: Boolean): Int = if (!playerMode) labelRes else when (this) {
        HOME -> R.string.nav_home; FILES -> R.string.nav_videos; CATEGORIES -> R.string.nav_music; SETTINGS -> R.string.nav_settings
    }

    fun displayIcon(selected: Boolean, playerMode: Boolean): ImageVector = if (!playerMode) {
        if (selected) selectedIcon else unselectedIcon
    } else when (this) {
        HOME -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
        FILES -> if (selected) Icons.Rounded.Movie else Icons.Outlined.Movie
        CATEGORIES -> if (selected) Icons.Rounded.MusicNote else Icons.Outlined.MusicNote
        SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
    }
}

private fun rubberBand(overshoot: Float, limit: Float = 0.28f): Float =
    if (overshoot == 0f || limit <= 0f) 0f else limit * (1f - 1f / (abs(overshoot) * 0.55f / limit + 1f)) * sign(overshoot)

private fun clampRubberBand(rawPos: Float, lastIndex: Int): Float = when {
    rawPos < 0f -> rubberBand(rawPos)
    rawPos > lastIndex -> lastIndex + rubberBand(rawPos - lastIndex)
    else -> rawPos
}

private fun Modifier.navDragGesture(
    count: Int,
    cellWidthPx: Float,
    posAnim: Animatable<Float, AnimationVector1D>,
    scope: CoroutineScope,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    onPress: (Boolean) -> Unit,
    onDrag: (Boolean) -> Unit,
    onHover: (Int) -> Unit,
    onStretch: (Float) -> Unit,
    getHovered: () -> Int,
    getSelected: () -> Int,
    onSelectIndex: (Int) -> Unit,
): Modifier = pointerInput(count, cellWidthPx) {
    val lastIndex = count - 1
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val startX = down.position.x
        var prevX = startX
        val downIndex = (startX / cellWidthPx).toInt().coerceIn(0, lastIndex)
        var lastRawPos = downIndex.toFloat()
        var dragging = false
        onPress(true); onDrag(false); onHover(downIndex); onStretch(0f)
        val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
        val dragSlop = viewConfiguration.touchSlop * 0.45f
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            tracker.addPosition(change.uptimeMillis, change.position)
            val curX = change.position.x
            if (!dragging && abs(curX - startX) > dragSlop) { dragging = true; onDrag(true) }
            if (dragging) {
                change.consume()
                lastRawPos = (curX - cellWidthPx / 2f) / cellWidthPx
                val bounded = clampRubberBand(lastRawPos, lastIndex)
                scope.launch { posAnim.snapTo(bounded) }
                onStretch(((curX - prevX) / cellWidthPx * 0.65f).coerceIn(-0.14f, 0.14f))
                val targetHover = lastRawPos.roundToInt().coerceIn(0, lastIndex)
                if (targetHover != getHovered()) { onHover(targetHover); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
            }
            prevX = curX
        }
        onPress(false); onDrag(false); onStretch(0f)
        val target = if (!dragging) downIndex else ((lastRawPos + tracker.calculateVelocity().x * 0.09f / cellWidthPx).roundToInt().coerceIn(0, lastIndex))
        onHover(target)
        if (target != getSelected()) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSelectIndex(target) }
        scope.launch { posAnim.animateTo(target.toFloat(), if (dragging) AppSprings.navLensSettle() else AppSprings.navLensTravel()) }
    }
}

@Composable
private fun NavTabItemsRow(activeIndex: Int, playerMode: Boolean, labelSpacer: androidx.compose.ui.unit.Dp, tintLabel: String, scaleLabel: String) {
    val scheme = AppTheme.colorScheme
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        AppDestination.entries.forEachIndexed { index, dest ->
            val selected = index == activeIndex
            val tint by animateColorAsState(if (selected) scheme.primary else scheme.onSurfaceVariant, tween(AppDurations.MID_MS, easing = AppEasing.standard), label = tintLabel)
            val iconScale by animateFloatAsState(if (selected) 1.08f else 1f, AppSprings.cardPress(), label = scaleLabel)
            val destLabel = stringResource(dest.displayLabelRes(playerMode))
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(dest.displayIcon(selected, playerMode), contentDescription = destLabel, tint = tint,
                    modifier = Modifier.size(AppTheme.spacing.navBarIconSize).graphicsLayer { scaleX = iconScale; scaleY = iconScale })
                Spacer(Modifier.height(labelSpacer))
                Text(destLabel, style = AppText.CAPTION2.style(selected, AppTheme.fontFamily).copy(fontSize = CompactText.navLabel, lineHeight = CompactText.navLineHeight),
                    color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun OrigamiBottomNav(current: AppDestination, onSelect: (AppDestination) -> Unit, playerMode: Boolean = false, modifier: Modifier = Modifier) {
    if (AppTheme.settings.navBarStyle == NavBarStyle.FLOATING) FloatingNavDock(current, onSelect, playerMode, modifier)
    else DockedBottomNav(current, onSelect, playerMode, modifier)
}

@Composable
private fun FloatingNavDock(current: AppDestination, onSelect: (AppDestination) -> Unit, playerMode: Boolean = false, modifier: Modifier = Modifier) {
    val spacing = AppTheme.spacing; val scheme = AppTheme.colorScheme; val isDark = AppTheme.isDark
    val density = LocalDensity.current; val haptic = LocalHapticFeedback.current; val scope = rememberCoroutineScope()
    val destinations = AppDestination.entries
    val selectedIndex = destinations.indexOf(current).coerceAtLeast(0)
    val latestSelected by rememberUpdatedState(selectedIndex); val latestOnSelect by rememberUpdatedState(onSelect)
    val lensPos = remember { Animatable(selectedIndex.toFloat()) }
    var isPressed by remember { mutableStateOf(false) }; var isDragging by remember { mutableStateOf(false) }
    var hoveredIndex by remember { mutableIntStateOf(selectedIndex) }; var stretchTarget by remember { mutableFloatStateOf(0f) }
    val liftProgress by animateFloatAsState(when { isDragging -> 1f; isPressed -> 0.55f; else -> 0f }, AppSprings.navLensLift(), label = "navLift")
    val jellyStretch by animateFloatAsState(stretchTarget, AppSprings.navLensJelly(), label = "navJelly")
    LaunchedEffect(selectedIndex) { if (!isDragging) { hoveredIndex = selectedIndex; lensPos.animateTo(selectedIndex.toFloat(), AppSprings.navLensTravel()) } }

    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = spacing.navBarEdgeMargin, vertical = spacing.navBarBottomPadding), contentAlignment = Alignment.Center) {
        GlassSurface(AppShapes.Full, Modifier.widthIn(max = AppSizes.navMaxWidth).fillMaxWidth().height(spacing.navBarHeight), GlassPreset.REGULAR) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(spacing.navBarPadding)) {
                val cellWidth = maxWidth / destinations.size
                val cellWidthPx = with(density) { cellWidth.toPx() }.coerceAtLeast(1f)
                val lensColor = if (isDark) Color.White.copy(alpha = 0.14f + 0.08f * liftProgress) else scheme.primary.copy(alpha = 0.12f + 0.06f * liftProgress)
                val rimColor = Color.White.copy(alpha = (if (isDark) 0.18f else 0.30f) + (if (isDark) 0.30f else 0.40f) * liftProgress)
                Box(Modifier.fillMaxSize().navDragGesture(destinations.size, cellWidthPx, lensPos, scope, haptic,
                    onPress = { isPressed = it }, onDrag = { isDragging = it }, onHover = { hoveredIndex = it }, onStretch = { stretchTarget = it },
                    getHovered = { hoveredIndex }, getSelected = { latestSelected }, onSelectIndex = { latestOnSelect(destinations[it]) })) {
                    Box(Modifier.width(cellWidth).fillMaxHeight().graphicsLayer {
                        val s = abs(jellyStretch); translationX = lensPos.value * cellWidthPx
                        scaleX = (1f + 0.055f * liftProgress) * (1f + s); scaleY = (1f + 0.055f * liftProgress) * (1f - s * 0.45f)
                    }.clip(AppShapes.Full).background(lensColor).then(if (liftProgress > 0.02f) Modifier.border(AppSizes.lensRim, rimColor, AppShapes.Full) else Modifier))
                    NavTabItemsRow(if (isDragging) hoveredIndex else selectedIndex, playerMode, AppSpace.space1, "navTint", "navIconScale")
                }
            }
        }
    }
}

@Composable
private fun DockedBottomNav(current: AppDestination, onSelect: (AppDestination) -> Unit, playerMode: Boolean = false, modifier: Modifier = Modifier) {
    val scheme = AppTheme.colorScheme; val density = LocalDensity.current; val haptic = LocalHapticFeedback.current; val scope = rememberCoroutineScope()
    val destinations = AppDestination.entries
    val selectedIndex = destinations.indexOf(current).coerceAtLeast(0)
    val latestSelected by rememberUpdatedState(selectedIndex); val latestOnSelect by rememberUpdatedState(onSelect)
    val indicatorPos = remember { Animatable(selectedIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }; var hoveredIndex by remember { mutableIntStateOf(selectedIndex) }
    LaunchedEffect(selectedIndex) { if (!isDragging) { hoveredIndex = selectedIndex; indicatorPos.animateTo(selectedIndex.toFloat(), AppSprings.navLensTravel()) } }

    Column(modifier.fillMaxWidth().background(currentSurfaceColor(SurfaceLevel.CARD)).navigationBarsPadding()) {
        HorizontalDivider(thickness = AppSizes.hairline, color = scheme.outlineVariant)
        BoxWithConstraints(Modifier.fillMaxWidth().height(AppTheme.spacing.navBarHeight)) {
            val cellWidth = maxWidth / destinations.size
            val cellWidthPx = with(density) { cellWidth.toPx() }.coerceAtLeast(1f)
            Box(Modifier.fillMaxSize().navDragGesture(destinations.size, cellWidthPx, indicatorPos, scope, haptic,
                onPress = {}, onDrag = { isDragging = it }, onHover = { hoveredIndex = it }, onStretch = {},
                getHovered = { hoveredIndex }, getSelected = { latestSelected }, onSelectIndex = { latestOnSelect(destinations[it]) })) {
                Box(Modifier.width(cellWidth).height(AppSpace.space3).graphicsLayer { translationX = indicatorPos.value * cellWidthPx }
                    .padding(horizontal = cellWidth * 0.28f).clip(AppShapes.Full).background(scheme.primary))
                NavTabItemsRow(if (isDragging) hoveredIndex else selectedIndex, playerMode, AppSpace.space2, "dockTint", "dockIconScale")
            }
        }
    }
}

@Composable
fun OrigamiNavRail(current: AppDestination, onSelect: (AppDestination) -> Unit, playerMode: Boolean = false, modifier: Modifier = Modifier) {
    NavigationRail(modifier = modifier, containerColor = currentSurfaceColor(SurfaceLevel.PAGE)) {
        Spacer(Modifier.height(AppSpace.space16))
        AppDestination.entries.forEach { dest ->
            val selected = dest == current; val label = stringResource(dest.displayLabelRes(playerMode))
            NavigationRailItem(selected = selected, onClick = { onSelect(dest) }, alwaysShowLabel = true,
                icon = { Icon(dest.displayIcon(selected, playerMode), contentDescription = label) },
                label = { Text(label, style = AppText.CAPTION1.style(selected, AppTheme.fontFamily), maxLines = 1) })
        }
    }
}
