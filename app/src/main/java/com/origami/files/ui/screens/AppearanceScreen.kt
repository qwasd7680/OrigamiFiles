package com.origami.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Brightness4
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.InfoSectionHeader
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.MiniScreen
import com.origami.files.ui.components.MiniSplitScreen
import com.origami.files.ui.components.PreviewChoice
import com.origami.files.ui.components.PreviewChoiceGroup
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppFontFamily
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ColorStyle
import com.origami.files.ui.theme.LiquidGlassMode
import com.origami.files.ui.theme.NavBarStyle
import com.origami.files.ui.theme.PresetSeedColors
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.TabAnimation
import com.origami.files.ui.theme.ThemeMode
import com.origami.files.ui.theme.ThemeSettings
import com.origami.files.ui.theme.buildAppColorScheme
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.resolveSeedColor

@Composable
fun AppearanceScreen(
    settings: ThemeSettings,
    onUpdateTheme: ((ThemeSettings) -> ThemeSettings) -> Unit,
    onBack: () -> Unit,
    bottomPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val seedLight = resolveSeedColor(settings, isDark = false)
    val seedDark = resolveSeedColor(settings, isDark = true)
    val lightScheme = remember(seedLight, settings.colorStyle) {
        buildAppColorScheme(seedLight, isDark = false, style = settings.colorStyle)
    }
    val darkScheme = remember(seedDark, settings.colorStyle, settings.pureBlack) {
        buildAppColorScheme(seedDark, isDark = true, style = settings.colorStyle, pureBlack = settings.pureBlack)
    }
    val darkStandard = remember(seedDark, settings.colorStyle) {
        buildAppColorScheme(seedDark, isDark = true, style = settings.colorStyle, pureBlack = false)
    }
    val darkAmoled = remember(seedDark, settings.colorStyle) {
        buildAppColorScheme(seedDark, isDark = true, style = settings.colorStyle, pureBlack = true)
    }

    val isFloating = settings.navBarStyle == NavBarStyle.FLOATING
    val hasGlass = settings.liquidGlass != LiquidGlassMode.NONE

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(
            top = AppSpace.space8,
            bottom = bottomPadding.calculateBottomPadding() + AppSpace.space40,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.infoSectionSpacing),
    ) {
        // Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
            ) {
                GlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    onClick = onBack,
                )
                Text(
                    text = "外观与主题",
                    style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
            }
        }

        // 1. Live Preview Card
        item {
            DashboardCard(
                modifier = Modifier.padding(horizontal = spacing.listInsets.margin),
                padding = PaddingValues(AppSpace.space14),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(AppSizes.appearancePreview)
                        .clip(AppShapes.Lg),
                ) {
                    MiniScreen(
                        colorScheme = scheme,
                        isDark = AppTheme.isDark,
                        floatingBar = isFloating,
                        liquidGlass = hasGlass,
                    )
                }
            }
        }

        // 2. Theme Mode
        item {
            Column {
                InfoSectionHeader(title = "主题模式", icon = Icons.Rounded.Brightness4)
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(ThemeMode.SYSTEM, "自动") {
                            MiniSplitScreen(lightScheme, darkScheme, isFloating, hasGlass)
                        },
                        PreviewChoice(ThemeMode.LIGHT, "浅色") {
                            MiniScreen(lightScheme, isDark = false, isFloating, hasGlass)
                        },
                        PreviewChoice(ThemeMode.DARK, "深色") {
                            MiniScreen(darkScheme, isDark = true, isFloating, hasGlass)
                        },
                    ),
                    selected = settings.themeMode,
                    onSelect = { mode -> onUpdateTheme { it.copy(themeMode = mode) } },
                )
            }
        }

        // 3. Pure Black (OLED)
        item {
            Column {
                InfoSectionHeader(title = "纯黑模式（OLED）", icon = Icons.Rounded.Contrast)
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(false, "标准深色") {
                            MiniScreen(darkStandard, isDark = true, isFloating, hasGlass)
                        },
                        PreviewChoice(true, "纯黑") {
                            MiniScreen(darkAmoled, isDark = true, isFloating, hasGlass)
                        },
                    ),
                    selected = settings.pureBlack,
                    onSelect = { black -> onUpdateTheme { it.copy(pureBlack = black) } },
                )
            }
        }

        // 4. Seed Color + 4 ColorStyles
        item {
            Column {
                InfoSectionHeader(title = "主题色与配色风格", icon = Icons.Rounded.Palette)
                GroupedListSection {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(AppSpace.space16),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space14),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Dynamic system color dot
                            val isDynamic = settings.seedColorArgb == null
                            Box(
                                modifier = Modifier
                                    .size(AppSizes.swatch)
                                    .clip(AppShapes.Full)
                                    .background(scheme.primaryContainer)
                                    .border(
                                        width = if (isDynamic) AppSizes.swatchOutline else AppSpace.space1,
                                        color = if (isDynamic) scheme.primary else scheme.outlineVariant,
                                        shape = AppShapes.Full,
                                    )
                                    .clickable { onUpdateTheme { it.copy(seedColorArgb = null) } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = "壁纸取色",
                                    tint = scheme.onPrimaryContainer,
                                    modifier = Modifier.size(AppSpace.space18),
                                )
                            }
                            PresetSeedColors.forEach { preset ->
                                val argbLong = (preset.toArgb().toLong() and 0xFFFFFFFFL)
                                val selected = settings.seedColorArgb == argbLong
                                Box(
                                    modifier = Modifier
                                        .size(AppSizes.swatch)
                                        .clip(AppShapes.Full)
                                        .background(preset)
                                        .border(
                                            width = if (selected) AppSizes.swatchOutline else AppSpace.space0,
                                            color = if (selected) scheme.onSurface else Color.Transparent,
                                            shape = AppShapes.Full,
                                        )
                                        .clickable {
                                            onUpdateTheme { it.copy(seedColorArgb = argbLong) }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = "已选",
                                            tint = Color.White,
                                            modifier = Modifier.size(AppSpace.space18),
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        ) {
                            ColorStyle.entries.forEach { style ->
                                FilterChip(
                                    selected = settings.colorStyle == style,
                                    onClick = { onUpdateTheme { it.copy(colorStyle = style) } },
                                    label = { Text(style.label) },
                                    shape = AppShapes.Full,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Navigation Bar Style
        item {
            Column {
                InfoSectionHeader(title = "导航栏样式", icon = Icons.Rounded.Layers)
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(NavBarStyle.FLOATING, "悬浮") {
                            MiniScreen(scheme, AppTheme.isDark, floatingBar = true, liquidGlass = hasGlass)
                        },
                        PreviewChoice(NavBarStyle.DOCKED, "停靠") {
                            MiniScreen(scheme, AppTheme.isDark, floatingBar = false, liquidGlass = false)
                        },
                    ),
                    selected = settings.navBarStyle,
                    onSelect = { style -> onUpdateTheme { it.copy(navBarStyle = style) } },
                )
            }
        }

        // 6. Tab Animation
        item {
            Column {
                InfoSectionHeader(title = "标签页动画", icon = Icons.Rounded.Animation)
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(TabAnimation.SLIDE, "滑动") {
                            MiniScreen(scheme, AppTheme.isDark, isFloating, hasGlass, midTabAnimation = TabAnimation.SLIDE)
                        },
                        PreviewChoice(TabAnimation.FADE, "淡入淡出") {
                            MiniScreen(scheme, AppTheme.isDark, isFloating, hasGlass, midTabAnimation = TabAnimation.FADE)
                        },
                    ),
                    selected = settings.tabAnimation,
                    onSelect = { anim -> onUpdateTheme { it.copy(tabAnimation = anim) } },
                )
            }
        }

        // 7. Liquid Glass Mode (3 tiers)
        item {
            Column {
                InfoSectionHeader(title = "液态玻璃", icon = Icons.Rounded.BlurOn)
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(LiquidGlassMode.NONE, "无") {
                            MiniScreen(scheme, AppTheme.isDark, floatingBar = true, liquidGlass = false)
                        },
                        PreviewChoice(LiquidGlassMode.STANDARD, "标准") {
                            MiniScreen(scheme, AppTheme.isDark, floatingBar = true, liquidGlass = true)
                        },
                        PreviewChoice(LiquidGlassMode.ULTRA, "超高") {
                            MiniScreen(scheme, AppTheme.isDark, floatingBar = true, liquidGlass = true)
                        },
                    ),
                    selected = settings.liquidGlass,
                    onSelect = { mode -> onUpdateTheme { it.copy(liquidGlass = mode) } },
                )
            }
        }

        // 8. List Icons
        item {
            Column {
                InfoSectionHeader(title = "列表图标", icon = Icons.Rounded.GridView)
                GroupedListSection {
                    PrismListRow(
                        title = "彩色底板图标",
                        subtitle = "关闭后使用素雅的线性图标",
                        leadingIcon = Icons.Rounded.ColorLens,
                        leadingPlateColor = scheme.primary,
                        trailing = {
                            Switch(
                                checked = settings.filledPrefixIcons,
                                onCheckedChange = { checked -> onUpdateTheme { it.copy(filledPrefixIcons = checked) } },
                            )
                        },
                        onClick = { onUpdateTheme { it.copy(filledPrefixIcons = !it.filledPrefixIcons) } },
                    )
                }
            }
        }

        // 9. Font Family
        item {
            Column {
                InfoSectionHeader(title = "字体", icon = Icons.Rounded.FontDownload)
                GroupedListSection {
                    AppFontFamily.entries.forEachIndexed { idx, font ->
                        val selected = settings.fontFamily == font
                        PrismListRow(
                            title = font.label,
                            value = "Aa",
                            trailing = if (selected) {
                                { Icon(Icons.Rounded.Check, "已选", tint = scheme.primary, modifier = Modifier.size(AppSpace.space18)) }
                            } else null,
                            onClick = { onUpdateTheme { it.copy(fontFamily = font) } },
                        )
                        if (idx < AppFontFamily.entries.lastIndex) ListRowDivider()
                    }
                }
            }
        }

        // 10. Text Scale (0.8 - 1.4)
        item {
            Column {
                InfoSectionHeader(title = "文字大小", icon = Icons.Rounded.FormatSize)
                GroupedListSection {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AppSpace.space16, vertical = AppSpace.space14),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "预览文本 · Origami Files",
                                style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                            )
                            Text(
                                text = "${(settings.textScale * 100).toInt()}%",
                                style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.primary,
                            )
                        }
                        Spacer(Modifier.height(AppSpace.space8))
                        Slider(
                            value = settings.textScale,
                            onValueChange = { scale -> onUpdateTheme { it.copy(textScale = scale) } },
                            valueRange = 0.8f..1.4f,
                            steps = 5,
                        )
                    }
                }
            }
        }
    }
}
