package com.origami.files.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.CompactText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.NavBarStyle
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

enum class AppDestination(
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    HOME(R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home),
    FILES(R.string.nav_files, Icons.Rounded.Folder, Icons.Outlined.Folder),
    CATEGORIES(R.string.nav_categories, Icons.Rounded.Category, Icons.Outlined.Category),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings);

    @StringRes
    fun displayLabelRes(playerMode: Boolean): Int = if (!playerMode) {
        labelRes
    } else when (this) {
        HOME -> R.string.nav_home
        FILES -> R.string.nav_videos
        CATEGORIES -> R.string.nav_music
        SETTINGS -> R.string.nav_settings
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

private fun rubberBand(overshoot: Float, limit: Float = 0.28f): Float {
    if (overshoot == 0f || limit <= 0f) return 0f
    val pull = 1f - 1f / (abs(overshoot) * 0.55f / limit + 1f)
    return limit * pull * sign(overshoot)
}

private fun applyBoundsWithRubberBand(rawPos: Float, lastIndex: Int): Float {
    val maxPos = lastIndex.toFloat()
    return when {
        rawPos < 0f -> rubberBand(rawPos)
        rawPos > maxPos -> maxPos + rubberBand(rawPos - maxPos)
        else -> rawPos
    }
}

@Composable
fun OrigamiBottomNav(
    current: AppDestination,
    onSelect: (AppDestination) -> Unit,
    playerMode: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val style = AppTheme.settings.navBarStyle
    if (style == NavBarStyle.FLOATING) {
        FloatingNavDock(current = current, onSelect = onSelect, playerMode = playerMode, modifier = modifier)
    } else {
        DockedBottomNav(current = current, onSelect = onSelect, playerMode = playerMode, modifier = modifier)
    }
}

@Composable
private fun FloatingNavDock(
    current: AppDestination,
    onSelect: (AppDestination) -> Unit,
    playerMode: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val destinations = AppDestination.entries
    val lastIndex = destinations.lastIndex
    val selectedIndex = destinations.indexOf(current).coerceAtLeast(0)
    val latestSelectedIndex by rememberUpdatedState(selectedIndex)
    val latestOnSelect by rememberUpdatedState(onSelect)

    val lensPos = remember { Animatable(selectedIndex.toFloat()) }
    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var hoveredIndex by remember { mutableIntStateOf(selectedIndex) }
    var stretchTarget by remember { mutableFloatStateOf(0f) }

    val liftProgress by animateFloatAsState(
        targetValue = when {
            isDragging -> 1f
            isPressed -> 0.55f
            else -> 0f
        },
        animationSpec = AppSprings.navLensLift(),
        label = "navLift",
    )
    val jellyStretch by animateFloatAsState(
        targetValue = stretchTarget,
        animationSpec = AppSprings.navLensJelly(),
        label = "navJelly",
    )

    LaunchedEffect(selectedIndex) {
        if (!isDragging) {
            hoveredIndex = selectedIndex
            lensPos.animateTo(selectedIndex.toFloat(), AppSprings.navLensTravel())
        }
    }

    val activeVisualIndex = if (isDragging) hoveredIndex else selectedIndex

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = spacing.navBarEdgeMargin, vertical = spacing.navBarBottomPadding),
        contentAlignment = Alignment.Center,
    ) {
        GlassSurface(
            shape = AppShapes.Full,
            preset = GlassPreset.REGULAR,
            modifier = Modifier
                .widthIn(max = AppSizes.navMaxWidth)
                .fillMaxWidth()
                .height(spacing.navBarHeight),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(spacing.navBarPadding),
            ) {
                val cellWidth = maxWidth / destinations.size
                val cellWidthPx = with(density) { cellWidth.toPx() }.coerceAtLeast(1f)

                val lensBaseAlpha = if (isDark) 0.14f else 0.12f
                val lensColor = if (isDark) {
                    Color.White.copy(alpha = lensBaseAlpha + 0.08f * liftProgress)
                } else {
                    scheme.primary.copy(alpha = lensBaseAlpha + 0.06f * liftProgress)
                }
                val lensRimColor = if (isDark) {
                    Color.White.copy(alpha = 0.18f + 0.30f * liftProgress)
                } else {
                    Color.White.copy(alpha = 0.30f + 0.40f * liftProgress)
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(destinations.size, cellWidthPx) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val startX = down.position.x
                                var prevX = startX
                                val downIndex = (startX / cellWidthPx).toInt().coerceIn(0, lastIndex)
                                var lastRawPos = downIndex.toFloat()

                                isPressed = true
                                isDragging = false
                                hoveredIndex = downIndex
                                stretchTarget = 0f

                                val velocityTracker = VelocityTracker()
                                velocityTracker.addPosition(down.uptimeMillis, down.position)

                                val dragSlop = viewConfiguration.touchSlop * 0.45f
                                val pointerId = down.id

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                    if (!change.pressed) break

                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    val curX = change.position.x
                                    if (!isDragging && abs(curX - startX) > dragSlop) {
                                        isDragging = true
                                    }

                                    if (isDragging) {
                                        change.consume()
                                        val rawPos = (curX - cellWidthPx / 2f) / cellWidthPx
                                        lastRawPos = rawPos
                                        val boundedPos = applyBoundsWithRubberBand(rawPos, lastIndex)
                                        scope.launch { lensPos.snapTo(boundedPos) }

                                        val deltaRatio = (curX - prevX) / cellWidthPx
                                        stretchTarget = (deltaRatio * 0.65f).coerceIn(-0.14f, 0.14f)

                                        val targetHover = rawPos.roundToInt().coerceIn(0, lastIndex)
                                        if (targetHover != hoveredIndex) {
                                            hoveredIndex = targetHover
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                    prevX = curX
                                }

                                val wasDragging = isDragging
                                isPressed = false
                                isDragging = false
                                stretchTarget = 0f

                                val targetIndex = if (!wasDragging) {
                                    downIndex
                                } else {
                                    val vx = velocityTracker.calculateVelocity().x
                                    (lastRawPos + (vx * 0.09f) / cellWidthPx)
                                        .roundToInt()
                                        .coerceIn(0, lastIndex)
                                }

                                hoveredIndex = targetIndex
                                if (targetIndex != latestSelectedIndex) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnSelect(destinations[targetIndex])
                                }
                                scope.launch {
                                    lensPos.animateTo(
                                        targetValue = targetIndex.toFloat(),
                                        animationSpec = if (wasDragging) AppSprings.navLensSettle() else AppSprings.navLensTravel(),
                                    )
                                }
                            }
                        },
                ) {
                    // Sliding liquid-glass lens capsule (GPU-only translation & scale)
                    Box(
                        modifier = Modifier
                            .width(cellWidth)
                            .fillMaxHeight()
                            .graphicsLayer {
                                val absStretch = abs(jellyStretch)
                                translationX = lensPos.value * cellWidthPx
                                scaleX = (1f + 0.055f * liftProgress) * (1f + absStretch)
                                scaleY = (1f + 0.055f * liftProgress) * (1f - absStretch * 0.45f)
                            }
                            .clip(AppShapes.Full)
                            .background(lensColor)
                            .then(
                                if (liftProgress > 0.02f) {
                                    Modifier.border(AppSizes.lensRim, lensRimColor, AppShapes.Full)
                                } else {
                                    Modifier
                                },
                            ),
                    )

                    Row(modifier = Modifier.fillMaxSize()) {
                        destinations.forEachIndexed { index, dest ->
                            val selected = index == activeVisualIndex
                            val tint by animateColorAsState(
                                targetValue = if (selected) scheme.primary else scheme.onSurfaceVariant,
                                animationSpec = tween(AppDurations.MID_MS, easing = AppEasing.standard),
                                label = "navTint",
                            )
                            val iconScale by animateFloatAsState(
                                targetValue = if (selected) 1.08f else 1f,
                                animationSpec = AppSprings.cardPress(),
                                label = "navIconScale",
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                val destLabel = stringResource(dest.displayLabelRes(playerMode))
                                Icon(
                                    imageVector = dest.displayIcon(selected, playerMode),
                                    contentDescription = destLabel,
                                    tint = tint,
                                    modifier = Modifier
                                        .size(spacing.navBarIconSize)
                                        .graphicsLayer {
                                            scaleX = iconScale
                                            scaleY = iconScale
                                        },
                                )
                                Spacer(Modifier.height(AppSpace.space1))
                                Text(
                                    text = destLabel,
                                    style = AppText.CAPTION2.style(
                                        emphasized = selected,
                                        fontFamily = AppTheme.fontFamily,
                                    ).copy(fontSize = CompactText.navLabel, lineHeight = CompactText.navLineHeight),
                                    color = tint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockedBottomNav(
    current: AppDestination,
    onSelect: (AppDestination) -> Unit,
    playerMode: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val bg = currentSurfaceColor(SurfaceLevel.CARD)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val destinations = AppDestination.entries
    val lastIndex = destinations.lastIndex
    val selectedIndex = destinations.indexOf(current).coerceAtLeast(0)
    val latestSelectedIndex by rememberUpdatedState(selectedIndex)
    val latestOnSelect by rememberUpdatedState(onSelect)

    val indicatorPos = remember { Animatable(selectedIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var hoveredIndex by remember { mutableIntStateOf(selectedIndex) }

    LaunchedEffect(selectedIndex) {
        if (!isDragging) {
            hoveredIndex = selectedIndex
            indicatorPos.animateTo(selectedIndex.toFloat(), AppSprings.navLensTravel())
        }
    }

    val activeVisualIndex = if (isDragging) hoveredIndex else selectedIndex

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(bg)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(thickness = AppSizes.hairline, color = scheme.outlineVariant)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(AppTheme.spacing.navBarHeight),
        ) {
            val cellWidth = maxWidth / destinations.size
            val cellWidthPx = with(density) { cellWidth.toPx() }.coerceAtLeast(1f)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(destinations.size, cellWidthPx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startX = down.position.x
                            val downIndex = (startX / cellWidthPx).toInt().coerceIn(0, lastIndex)
                            var lastRawPos = downIndex.toFloat()

                            isDragging = false
                            hoveredIndex = downIndex

                            val velocityTracker = VelocityTracker()
                            velocityTracker.addPosition(down.uptimeMillis, down.position)
                            val dragSlop = viewConfiguration.touchSlop * 0.45f
                            val pointerId = down.id

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!change.pressed) break

                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                val curX = change.position.x
                                if (!isDragging && abs(curX - startX) > dragSlop) {
                                    isDragging = true
                                }
                                if (isDragging) {
                                    change.consume()
                                    val rawPos = (curX - cellWidthPx / 2f) / cellWidthPx
                                    lastRawPos = rawPos
                                    val boundedPos = applyBoundsWithRubberBand(rawPos, lastIndex)
                                    scope.launch { indicatorPos.snapTo(boundedPos) }

                                    val targetHover = rawPos.roundToInt().coerceIn(0, lastIndex)
                                    if (targetHover != hoveredIndex) {
                                        hoveredIndex = targetHover
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }

                            val wasDragging = isDragging
                            isDragging = false

                            val targetIndex = if (!wasDragging) {
                                downIndex
                            } else {
                                val vx = velocityTracker.calculateVelocity().x
                                (lastRawPos + (vx * 0.09f) / cellWidthPx)
                                    .roundToInt()
                                    .coerceIn(0, lastIndex)
                            }

                            hoveredIndex = targetIndex
                            if (targetIndex != latestSelectedIndex) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                latestOnSelect(destinations[targetIndex])
                            }
                            scope.launch {
                                indicatorPos.animateTo(
                                    targetValue = targetIndex.toFloat(),
                                    animationSpec = if (wasDragging) AppSprings.navLensSettle() else AppSprings.navLensTravel(),
                                )
                            }
                        }
                    },
            ) {
                // Sliding top indicator pill
                Box(
                    modifier = Modifier
                        .width(cellWidth)
                        .height(AppSpace.space3)
                        .graphicsLayer { translationX = indicatorPos.value * cellWidthPx }
                        .padding(horizontal = cellWidth * 0.28f)
                        .clip(AppShapes.Full)
                        .background(scheme.primary),
                )

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    destinations.forEachIndexed { index, dest ->
                        val selected = index == activeVisualIndex
                        val tint by animateColorAsState(
                            targetValue = if (selected) scheme.primary else scheme.onSurfaceVariant,
                            animationSpec = tween(AppDurations.MID_MS, easing = AppEasing.standard),
                            label = "dockTint",
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.08f else 1f,
                            animationSpec = AppSprings.cardPress(),
                            label = "dockIconScale",
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            val destLabel = stringResource(dest.displayLabelRes(playerMode))
                            Icon(
                                imageVector = dest.displayIcon(selected, playerMode),
                                contentDescription = destLabel,
                                tint = tint,
                                modifier = Modifier
                                    .size(AppTheme.spacing.navBarIconSize)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    },
                            )
                            Spacer(Modifier.height(AppSpace.space2))
                            Text(
                                text = destLabel,
                                style = AppText.CAPTION2.style(
                                    emphasized = selected,
                                    fontFamily = AppTheme.fontFamily,
                                ).copy(fontSize = CompactText.navLabel, lineHeight = CompactText.navLineHeight),
                                color = tint,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OrigamiNavRail(
    current: AppDestination,
    onSelect: (AppDestination) -> Unit,
    playerMode: Boolean = false,
    modifier: Modifier = Modifier,
) {
    NavigationRail(
        modifier = modifier,
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        Spacer(Modifier.height(AppSpace.space16))
        AppDestination.entries.forEach { dest ->
            val selected = dest == current
            val destLabel = stringResource(dest.displayLabelRes(playerMode))
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(dest) },
                icon = {
                    Icon(
                        imageVector = dest.displayIcon(selected, playerMode),
                        contentDescription = destLabel,
                    )
                },
                label = {
                    Text(
                        text = destLabel,
                        style = AppText.CAPTION1.style(
                            emphasized = selected,
                            fontFamily = AppTheme.fontFamily,
                        ),
                        maxLines = 1,
                    )
                },
                alwaysShowLabel = true,
            )
        }
    }
}
