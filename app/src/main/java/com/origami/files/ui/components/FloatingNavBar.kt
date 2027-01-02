package com.origami.files.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.origami.files.R
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.CompactText
import com.origami.files.ui.theme.NavBarStyle
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.CoroutineScope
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
    } else {
        when (this) {
            HOME -> R.string.nav_home
            FILES -> R.string.nav_videos
            CATEGORIES -> R.string.nav_music
            SETTINGS -> R.string.nav_settings
        }
    }

    fun displayIcon(selected: Boolean, playerMode: Boolean): ImageVector = if (!playerMode) {
        if (selected) selectedIcon else unselectedIcon
    } else {
        when (this) {
            HOME -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
            FILES -> if (selected) Icons.Rounded.Movie else Icons.Outlined.Movie
            CATEGORIES -> if (selected) Icons.Rounded.MusicNote else Icons.Outlined.MusicNote
            SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
        }
    }
}

private fun rubberBand(overshoot: Float, limit: Float = 0.28f): Float =
    if (overshoot == 0f || limit <= 0f) {
        0f
    } else {
        limit * (1f - 1f / (abs(overshoot) * 0.55f / limit + 1f)) * sign(overshoot)
    }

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
    haptic: HapticFeedback,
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
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val startX = down.position.x
        var prevX = startX
        val downIndex = (startX / cellWidthPx).toInt().coerceIn(0, lastIndex)
        var lastRawPos = downIndex.toFloat()
        var dragging = false
        onPress(true)
        onDrag(false)
        onHover(downIndex)
        onStretch(0f)
        val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
        // Each tab owns taps, keyboard activation and accessibility. Intercept
        // a drag before the tab gets it so releasing outside cannot click it.
        val slop = viewConfiguration.touchSlop
        var cancelled = false
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val dx = abs(change.position.x - startX)
                val dy = abs(change.position.y - down.position.y)
                if (change.isConsumed || event.changes.size > 1 || (dy > slop && dy > dx)) {
                    change.consume()
                    cancelled = true
                    break
                }
                if (!dragging && dx > slop) {
                    dragging = true
                    onDrag(true)
                }
                if (dragging) change.consume()
                if (!change.pressed) break
                tracker.addPosition(change.uptimeMillis, change.position)
                val curX = change.position.x
                if (dragging) {
                    lastRawPos = (curX - cellWidthPx / 2f) / cellWidthPx
                    val bounded = clampRubberBand(lastRawPos, lastIndex)
                    scope.launch { posAnim.snapTo(bounded) }
                    onStretch(((curX - prevX) / cellWidthPx * 0.65f).coerceIn(-0.14f, 0.14f))
                    val targetHover = lastRawPos.roundToInt().coerceIn(0, lastIndex)
                    if (targetHover != getHovered()) {
                        onHover(targetHover)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
                prevX = curX
            }
        } finally {
            onPress(false)
            onDrag(false)
            onStretch(0f)
        }
        if (!dragging) return@awaitEachGesture
        val target = if (cancelled) getSelected() else {
            (lastRawPos + tracker.calculateVelocity().x * 0.09f / cellWidthPx)
                .roundToInt()
                .coerceIn(0, lastIndex)
        }
        onHover(target)
        if (target != getSelected()) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onSelectIndex(target)
        }
        scope.launch {
            posAnim.animateTo(
                targetValue = target.toFloat(),
                animationSpec = AppSprings.navLensSettle(),
            )
        }
    }
}

@Composable
private fun NavTabItemsRow(
    activeIndex: Int,
    current: AppDestination,
    onSelect: (AppDestination) -> Unit,
    playerMode: Boolean,
    labelSpacer: Dp,
    tintLabel: String,
    scaleLabel: String,
) {
    val scheme = AppTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    Row(Modifier.fillMaxSize().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
        AppDestination.entries.forEachIndexed { index, dest ->
            val selected = index == activeIndex
            val tint by animateColorAsState(
                targetValue = if (selected) scheme.primary else scheme.onSurfaceVariant,
                animationSpec = tween(AppDurations.MID_MS, easing = AppEasing.standard),
                label = tintLabel,
            )
            val iconScale by animateFloatAsState(
                targetValue = if (selected) 1.08f else 1f,
                animationSpec = AppSprings.cardPress(),
                label = scaleLabel,
            )
            val destLabel = stringResource(dest.displayLabelRes(playerMode))
            var focused by remember { mutableStateOf(false) }
            val activate = {
                if (dest != current) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelect(dest)
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(AppShapes.Full)
                    .then(if (focused) Modifier.border(AppSpace.space2, scheme.primary, AppShapes.Full) else Modifier)
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent {
                        if (it.key != Key.Spacebar) return@onPreviewKeyEvent false
                        if (it.type == KeyEventType.KeyUp) activate()
                        true
                    }
                    .selectable(selected = current == dest, role = Role.Tab, onClick = activate),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = dest.displayIcon(selected, playerMode),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier
                        .size(AppTheme.spacing.navBarIconSize)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                )
                Spacer(Modifier.height(labelSpacer))
                Text(
                    text = destLabel,
                    style = AppText.CAPTION2
                        .style(emphasized = selected, fontFamily = AppTheme.fontFamily)
                        .copy(
                            fontSize = CompactText.navLabel,
                            lineHeight = CompactText.navLineHeight,
                        ),
                    color = tint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun OrigamiBottomNav(
    current: AppDestination,
    onSelect: (AppDestination) -> Unit,
    playerMode: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (AppTheme.settings.navBarStyle == NavBarStyle.FLOATING) {
        FloatingNavDock(
            current = current,
            onSelect = onSelect,
            playerMode = playerMode,
            modifier = modifier,
        )
    } else {
        DockedBottomNav(
            current = current,
            onSelect = onSelect,
            playerMode = playerMode,
            modifier = modifier,
        )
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
    val selectedIndex = destinations.indexOf(current).coerceAtLeast(0)
    val latestSelected by rememberUpdatedState(selectedIndex)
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

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = spacing.navBarEdgeMargin, vertical = spacing.navBarBottomPadding),
        contentAlignment = Alignment.Center,
    ) {
        GlassSurface(
            shape = AppShapes.Full,
            modifier = Modifier
                .widthIn(max = AppSizes.navMaxWidth)
                .fillMaxWidth()
                .height(spacing.navBarHeight),
            preset = GlassPreset.REGULAR,
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(spacing.navBarPadding),
            ) {
                val cellWidth = maxWidth / destinations.size
                val cellWidthPx = with(density) { cellWidth.toPx() }.coerceAtLeast(1f)
                val lensColor = if (isDark) {
                    Color.White.copy(alpha = 0.14f + 0.08f * liftProgress)
                } else {
                    scheme.primary.copy(alpha = 0.12f + 0.06f * liftProgress)
                }
                val rimColor = Color.White.copy(
                    alpha = (if (isDark) 0.18f else 0.30f) + (if (isDark) 0.30f else 0.40f) * liftProgress,
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .navDragGesture(
                            count = destinations.size,
                            cellWidthPx = cellWidthPx,
                            posAnim = lensPos,
                            scope = scope,
                            haptic = haptic,
                            onPress = { isPressed = it },
                            onDrag = { isDragging = it },
                            onHover = { hoveredIndex = it },
                            onStretch = { stretchTarget = it },
                            getHovered = { hoveredIndex },
                            getSelected = { latestSelected },
                            onSelectIndex = { latestOnSelect(destinations[it]) },
                        ),
                ) {
                    Box(
                        modifier = Modifier
                            .width(cellWidth)
                            .fillMaxHeight()
                            .graphicsLayer {
                                val s = abs(jellyStretch)
                                translationX = lensPos.value * cellWidthPx
                                scaleX = (1f + 0.055f * liftProgress) * (1f + s)
                                scaleY = (1f + 0.055f * liftProgress) * (1f - s * 0.45f)
                            }
                            .clip(AppShapes.Full)
                            .background(lensColor)
                            .then(
                                if (liftProgress > 0.02f) {
                                    Modifier.border(AppSizes.lensRim, rimColor, AppShapes.Full)
                                } else {
                                    Modifier
                                },
                            ),
                    )
                    NavTabItemsRow(
                        activeIndex = if (isDragging) hoveredIndex else selectedIndex,
                        current = current,
                        onSelect = onSelect,
                        playerMode = playerMode,
                        labelSpacer = AppSpace.space1,
                        tintLabel = "navTint",
                        scaleLabel = "navIconScale",
                    )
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
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val destinations = AppDestination.entries
    val selectedIndex = destinations.indexOf(current).coerceAtLeast(0)
    val latestSelected by rememberUpdatedState(selectedIndex)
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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(currentSurfaceColor(SurfaceLevel.CARD))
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
                    .navDragGesture(
                        count = destinations.size,
                        cellWidthPx = cellWidthPx,
                        posAnim = indicatorPos,
                        scope = scope,
                        haptic = haptic,
                        onPress = {},
                        onDrag = { isDragging = it },
                        onHover = { hoveredIndex = it },
                        onStretch = {},
                        getHovered = { hoveredIndex },
                        getSelected = { latestSelected },
                        onSelectIndex = { latestOnSelect(destinations[it]) },
                    ),
            ) {
                Box(
                    modifier = Modifier
                        .width(cellWidth)
                        .height(AppSpace.space3)
                        .graphicsLayer { translationX = indicatorPos.value * cellWidthPx }
                        .padding(horizontal = cellWidth * 0.28f)
                        .clip(AppShapes.Full)
                        .background(scheme.primary),
                )
                NavTabItemsRow(
                    activeIndex = if (isDragging) hoveredIndex else selectedIndex,
                    current = current,
                    onSelect = onSelect,
                    playerMode = playerMode,
                    labelSpacer = AppSpace.space2,
                    tintLabel = "dockTint",
                    scaleLabel = "dockIconScale",
                )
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
        BoxWithConstraints {
            val iconsOnly = maxHeight < AppSizes.pickerCompactHeight && AppTheme.spacing.fontScale > 1.4f
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
            ) {
                if (!iconsOnly) Spacer(Modifier.height(AppSpace.space12))
                AppDestination.entries.forEach { dest ->
                    val selected = dest == current
                    val label = stringResource(dest.displayLabelRes(playerMode))
                    NavigationRailItem(
                        selected = selected,
                        onClick = { onSelect(dest) },
                        alwaysShowLabel = true,
                        icon = { Icon(dest.displayIcon(selected, playerMode), contentDescription = if (iconsOnly) label else null) },
                        label = if (iconsOnly) null else ({
                            Text(
                                text = label,
                                style = AppText.CAPTION1.style(emphasized = selected, fontFamily = AppTheme.fontFamily),
                                maxLines = 1,
                            )
                        }),
                    )
                }
            }
        }
    }
}
