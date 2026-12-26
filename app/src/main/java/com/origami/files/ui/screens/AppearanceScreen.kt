package com.origami.files.ui.screens

import androidx.compose.ui.res.stringResource
import com.origami.files.R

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
import androidx.compose.material.icons.rounded.CheckCircle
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.FileTypeBadge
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
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.LiquidGlassMode
import com.origami.files.ui.theme.ListIconStyle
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
                    contentDescription = stringResource(R.string.common_back),
                    onClick = onBack,
                )
                Text(
                    text = stringResource(R.string.settings_appearance_title),
                    style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
            }
        }

        // 1. Live Preview Card
        item {
            DashboardCard(
                modifier = Modifier.padding(horizontal = spacing.listInsets.margin),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(AppSizes.appearancePreview)
                        .clip(AppShapes.Md),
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
                InfoSectionHeader(title = stringResource(R.string.appearance_theme_mode), icon = Icons.Rounded.Brightness4)
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(ThemeMode.SYSTEM, stringResource(R.string.theme_mode_system)) {
                            MiniSplitScreen(lightScheme, darkScheme, isFloating, hasGlass)
                        },
                        PreviewChoice(ThemeMode.LIGHT, stringResource(R.string.theme_mode_light)) {
                            MiniScreen(lightScheme, isDark = false, isFloating, hasGlass)
                        },
                        PreviewChoice(ThemeMode.DARK, stringResource(R.string.theme_mode_dark)) {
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
                InfoSectionHeader(title = stringResource(R.string.appearance_oled_title), icon = Icons.Rounded.Contrast)
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(false, stringResource(R.string.appearance_dark_standard)) {
                            MiniScreen(darkStandard, isDark = true, isFloating, hasGlass)
                        },
                        PreviewChoice(true, stringResource(R.string.appearance_dark_black)) {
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
                InfoSectionHeader(title = stringResource(R.string.appearance_colors_title), icon = Icons.Rounded.Palette)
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
                                    contentDescription = stringResource(R.string.appearance_wallpaper_color),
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
                                        val checkTint = if (
                                            com.origami.files.data.AlbumPaletteExtractor.contrastRatio(0xFFFFFFFF.toInt(), preset.toArgb()) >=
                                            com.origami.files.data.AlbumPaletteExtractor.contrastRatio(0xFF111111.toInt(), preset.toArgb())
                                        ) Color.White else Color(0xFF111111)
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = stringResource(R.string.common_selected_short),
                                            tint = checkTint,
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
                                    label = { Text(stringResource(style.labelRes)) },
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
                InfoSectionHeader(title = stringResource(R.string.appearance_navbar_style), icon = Icons.Rounded.Layers)
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(NavBarStyle.FLOATING, stringResource(R.string.nav_style_floating)) {
                            MiniScreen(scheme, AppTheme.isDark, floatingBar = true, liquidGlass = hasGlass)
                        },
                        PreviewChoice(NavBarStyle.DOCKED, stringResource(R.string.nav_style_docked)) {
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
                InfoSectionHeader(title = stringResource(R.string.appearance_tab_anim), icon = Icons.Rounded.Animation)
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(TabAnimation.SLIDE, stringResource(R.string.tab_anim_slide)) {
                            MiniScreen(scheme, AppTheme.isDark, isFloating, hasGlass, midTabAnimation = TabAnimation.SLIDE)
                        },
                        PreviewChoice(TabAnimation.FADE, stringResource(R.string.tab_anim_fade)) {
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
                InfoSectionHeader(title = stringResource(R.string.appearance_glass_title), icon = Icons.Rounded.BlurOn)
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(LiquidGlassMode.NONE, stringResource(R.string.glass_none)) {
                            MiniScreen(scheme, AppTheme.isDark, floatingBar = true, liquidGlass = false)
                        },
                        PreviewChoice(LiquidGlassMode.STANDARD, stringResource(R.string.glass_standard)) {
                            MiniScreen(scheme, AppTheme.isDark, floatingBar = true, liquidGlass = true)
                        },
                        PreviewChoice(LiquidGlassMode.ULTRA, stringResource(R.string.glass_ultra)) {
                            MiniScreen(scheme, AppTheme.isDark, floatingBar = true, liquidGlass = true)
                        },
                    ),
                    selected = settings.liquidGlass,
                    onSelect = { mode -> onUpdateTheme { it.copy(liquidGlass = mode) } },
                )
            }
        }

        // 8. List Icons (Solid / Soft / Linear with live sample file row per option)
        item {
            Column {
                InfoSectionHeader(title = stringResource(R.string.appearance_list_icons), icon = Icons.Rounded.GridView)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
                ) {
                    val cardColor = currentSurfaceColor(SurfaceLevel.CARD)
                    ListIconStyle.entries.forEach { style ->
                        val isSelected = settings.listIconStyle == style
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(AppShapes.Lg)
                                .background(cardColor)
                                .border(
                                    width = if (isSelected) AppSpace.space2 else AppSizes.hairline,
                                    color = if (isSelected) scheme.primary else scheme.outlineVariant,
                                    shape = AppShapes.Lg,
                                )
                                .clickable { onUpdateTheme { it.copy(listIconStyle = style) } }
                                .padding(horizontal = AppSpace.space16, vertical = AppSpace.space12),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                            ) {
                                FileTypeBadge(
                                    category = FileCategory.PDF,
                                    size = AppSpace.space36,
                                    styleOverride = style,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
                                ) {
                                    Text(
                                        text = stringResource(style.labelRes),
                                        style = AppText.SUBHEADLINE.style(
                                            emphasized = true,
                                            fontFamily = AppTheme.fontFamily,
                                        ),
                                        color = if (isSelected) scheme.primary else scheme.onSurface,
                                    )
                                    Text(
                                        text = "${stringResource(R.string.appearance_icon_sample_name)} · ${stringResource(R.string.appearance_icon_sample_meta)}",
                                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = stringResource(R.string.common_selected_short),
                                        tint = scheme.primary,
                                        modifier = Modifier.size(AppSpace.space20),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 9. Font Family
        item {
            Column {
                InfoSectionHeader(title = stringResource(R.string.appearance_font_title), icon = Icons.Rounded.FontDownload)
                GroupedListSection {
                    AppFontFamily.entries.forEachIndexed { idx, font ->
                        val selected = settings.fontFamily == font
                        PrismListRow(
                            title = stringResource(font.labelRes),
                            value = "Aa",
                            trailing = if (selected) {
                                { Icon(Icons.Rounded.Check, stringResource(R.string.common_selected_short), tint = scheme.primary, modifier = Modifier.size(AppSpace.space18)) }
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
                InfoSectionHeader(title = stringResource(R.string.appearance_text_size), icon = Icons.Rounded.FormatSize)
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
                                text = stringResource(R.string.appearance_preview_text),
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
