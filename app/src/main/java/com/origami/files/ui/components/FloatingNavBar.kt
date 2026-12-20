package com.origami.files.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.NavBarStyle
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

enum class AppDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    HOME("首页", Icons.Rounded.Home, Icons.Outlined.Home),
    FILES("文件", Icons.Rounded.Folder, Icons.Outlined.Folder),
    CATEGORIES("分类", Icons.Rounded.Category, Icons.Outlined.Category),
    SETTINGS("设置", Icons.Rounded.Settings, Icons.Outlined.Settings),
}

@Composable
fun OrigamiBottomNav(
    current: AppDestination,
    onSelect: (AppDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = AppTheme.settings.navBarStyle
    if (style == NavBarStyle.FLOATING) {
        FloatingNavDock(current = current, onSelect = onSelect, modifier = modifier)
    } else {
        DockedBottomNav(current = current, onSelect = onSelect, modifier = modifier)
    }
}

@Composable
private fun FloatingNavDock(
    current: AppDestination,
    onSelect: (AppDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val destinations = AppDestination.entries
    val selectedIndex = destinations.indexOf(current).coerceAtLeast(0)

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
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .height(spacing.navBarHeight),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(spacing.navBarPadding),
            ) {
                val cellWidth = maxWidth / destinations.size
                val lensOffset by animateDpAsState(
                    targetValue = cellWidth * selectedIndex,
                    animationSpec = AppSprings.navLensTravel(),
                    label = "lensOffset",
                )
                val lensColor = if (AppTheme.isDark) {
                    Color.White.copy(alpha = 0.14f)
                } else {
                    scheme.primary.copy(alpha = 0.12f)
                }

                // Sliding lens capsule
                Box(
                    modifier = Modifier
                        .offset(x = lensOffset)
                        .width(cellWidth)
                        .fillMaxHeight()
                        .clip(AppShapes.Full)
                        .background(lensColor),
                )

                Row(modifier = Modifier.fillMaxSize()) {
                    destinations.forEach { dest ->
                        val selected = dest == current
                        val tint by animateColorAsState(
                            targetValue = if (selected) scheme.primary else scheme.onSurfaceVariant,
                            animationSpec = tween(AppDurations.MID_MS, easing = AppEasing.standard),
                            label = "navTint",
                        )
                        val interaction = remember { MutableInteractionSource() }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(AppShapes.Full)
                                .clickable(
                                    interactionSource = interaction,
                                    indication = null,
                                    onClick = { onSelect(dest) },
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                contentDescription = dest.label,
                                tint = tint,
                                modifier = Modifier.size(spacing.navBarIconSize),
                            )
                            Spacer(Modifier.height(1.dp))
                            Text(
                                text = dest.label,
                                style = AppText.CAPTION2.style(
                                    emphasized = selected,
                                    fontFamily = AppTheme.fontFamily,
                                ).copy(fontSize = 10.sp, lineHeight = 12.sp),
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

@Composable
private fun DockedBottomNav(
    current: AppDestination,
    onSelect: (AppDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val bg = currentSurfaceColor(SurfaceLevel.CARD)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(bg)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(AppTheme.spacing.navBarHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppDestination.entries.forEach { dest ->
                val selected = dest == current
                val tint by animateColorAsState(
                    targetValue = if (selected) scheme.primary else scheme.onSurfaceVariant,
                    animationSpec = tween(AppDurations.MID_MS, easing = AppEasing.standard),
                    label = "dockTint",
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable { onSelect(dest) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                        contentDescription = dest.label,
                        tint = tint,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = dest.label,
                        style = AppText.CAPTION2.style(
                            emphasized = selected,
                            fontFamily = AppTheme.fontFamily,
                        ).copy(fontSize = 10.sp, lineHeight = 12.sp),
                        color = tint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
fun OrigamiNavRail(
    current: AppDestination,
    onSelect: (AppDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    NavigationRail(
        modifier = modifier,
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        Spacer(Modifier.height(16.dp))
        AppDestination.entries.forEach { dest ->
            val selected = dest == current
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(dest) },
                icon = {
                    Icon(
                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                        contentDescription = dest.label,
                    )
                },
                label = {
                    Text(
                        text = dest.label,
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
