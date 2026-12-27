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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Brightness4
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import com.origami.files.R
import com.origami.files.data.AlbumPaletteExtractor
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.FileTypeBadge
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.InfoSectionHeader
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.MiniScreen
import com.origami.files.ui.components.MiniSplitScreen
import com.origami.files.ui.components.OrigamiSlider
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.PreviewChoice
import com.origami.files.ui.components.PreviewChoiceGroup
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.SubPageTopBar
import com.origami.files.ui.theme.AppFontFamily
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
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
        item(key = "header") {
            SubPageTopBar(
                title = stringResource(R.string.settings_appearance_title),
                onBack = onBack,
                sideMargin = spacing.listInsets.margin,
            )
        }
        item(key = "preview") {
            DashboardCard(modifier = Modifier.padding(horizontal = spacing.listInsets.margin)) {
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
        item(key = "mode") {
            Column {
                InfoSectionHeader(
                    title = stringResource(R.string.appearance_theme_mode),
                    icon = Icons.Rounded.Brightness4,
                )
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(ThemeMode.SYSTEM, stringResource(R.string.theme_mode_system)) {
                            MiniSplitScreen(
                                lightScheme = lightScheme,
                                darkScheme = darkScheme,
                                floatingBar = isFloating,
                                liquidGlass = hasGlass,
                            )
                        },
                        PreviewChoice(ThemeMode.LIGHT, stringResource(R.string.theme_mode_light)) {
                            MiniScreen(
                                colorScheme = lightScheme,
                                isDark = false,
                                floatingBar = isFloating,
                                liquidGlass = hasGlass,
                            )
                        },
                        PreviewChoice(ThemeMode.DARK, stringResource(R.string.theme_mode_dark)) {
                            MiniScreen(
                                colorScheme = darkScheme,
                                isDark = true,
                                floatingBar = isFloating,
                                liquidGlass = hasGlass,
                            )
                        },
                    ),
                    selected = settings.themeMode,
                    onSelect = { m -> onUpdateTheme { it.copy(themeMode = m) } },
                )
            }
        }
        item(key = "oled") {
            Column {
                InfoSectionHeader(
                    title = stringResource(R.string.appearance_oled_title),
                    icon = Icons.Rounded.Contrast,
                )
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(false, stringResource(R.string.appearance_dark_standard)) {
                            MiniScreen(
                                colorScheme = darkStandard,
                                isDark = true,
                                floatingBar = isFloating,
                                liquidGlass = hasGlass,
                            )
                        },
                        PreviewChoice(true, stringResource(R.string.appearance_dark_black)) {
                            MiniScreen(
                                colorScheme = darkAmoled,
                                isDark = true,
                                floatingBar = isFloating,
                                liquidGlass = hasGlass,
                            )
                        },
                    ),
                    selected = settings.pureBlack,
                    onSelect = { b -> onUpdateTheme { it.copy(pureBlack = b) } },
                )
            }
        }
        item(key = "colors") {
            Column {
                InfoSectionHeader(
                    title = stringResource(R.string.appearance_colors_title),
                    icon = Icons.Rounded.Palette,
                )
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
                            val isDyn = settings.seedColorArgb == null
                            Box(
                                modifier = Modifier
                                    .size(AppSizes.swatch)
                                    .clip(AppShapes.Full)
                                    .background(scheme.primaryContainer)
                                    .border(
                                        width = if (isDyn) AppSizes.swatchOutline else AppSpace.space1,
                                        color = if (isDyn) scheme.primary else scheme.outlineVariant,
                                        shape = AppShapes.Full,
                                    )
                                    .clickable { onUpdateTheme { it.copy(seedColorArgb = null) } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = stringResource(R.string.appearance_wallpaper_color),
                                    tint = scheme.onPrimaryContainer,
                                    modifier = Modifier.size(AppSpace.space18),
                                )
                            }
                            PresetSeedColors.forEach { preset ->
                                val argb = preset.toArgb().toLong() and 0xFFFFFFFFL
                                val sel = settings.seedColorArgb == argb
                                Box(
                                    modifier = Modifier
                                        .size(AppSizes.swatch)
                                        .clip(AppShapes.Full)
                                        .background(preset)
                                        .border(
                                            width = if (sel) AppSizes.swatchOutline else AppSpace.space0,
                                            color = if (sel) scheme.onSurface else Color.Transparent,
                                            shape = AppShapes.Full,
                                        )
                                        .clickable { onUpdateTheme { it.copy(seedColorArgb = argb) } },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (sel) {
                                        val whiteContrast = AlbumPaletteExtractor.contrastRatio(
                                            0xFFFFFFFF.toInt(),
                                            preset.toArgb(),
                                        )
                                        val darkContrast = AlbumPaletteExtractor.contrastRatio(
                                            0xFF111111.toInt(),
                                            preset.toArgb(),
                                        )
                                        val checkTint = if (whiteContrast >= darkContrast) {
                                            Color.White
                                        } else {
                                            Color(0xFF111111)
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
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
                                PillChip(
                                    label = stringResource(style.labelRes),
                                    selected = settings.colorStyle == style,
                                    onClick = { onUpdateTheme { it.copy(colorStyle = style) } },
                                )
                            }
                        }
                    }
                }
            }
        }
        item(key = "navbar") {
            Column {
                InfoSectionHeader(
                    title = stringResource(R.string.appearance_navbar_style),
                    icon = Icons.Rounded.Layers,
                )
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(NavBarStyle.FLOATING, stringResource(R.string.nav_style_floating)) {
                            MiniScreen(
                                colorScheme = scheme,
                                isDark = AppTheme.isDark,
                                floatingBar = true,
                                liquidGlass = hasGlass,
                            )
                        },
                        PreviewChoice(NavBarStyle.DOCKED, stringResource(R.string.nav_style_docked)) {
                            MiniScreen(
                                colorScheme = scheme,
                                isDark = AppTheme.isDark,
                                floatingBar = false,
                                liquidGlass = false,
                            )
                        },
                    ),
                    selected = settings.navBarStyle,
                    onSelect = { s -> onUpdateTheme { it.copy(navBarStyle = s) } },
                )
            }
        }
        item(key = "anim") {
            Column {
                InfoSectionHeader(
                    title = stringResource(R.string.appearance_tab_anim),
                    icon = Icons.Rounded.Animation,
                )
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(TabAnimation.SLIDE, stringResource(R.string.tab_anim_slide)) {
                            MiniScreen(
                                colorScheme = scheme,
                                isDark = AppTheme.isDark,
                                floatingBar = isFloating,
                                liquidGlass = hasGlass,
                                midTabAnimation = TabAnimation.SLIDE,
                            )
                        },
                        PreviewChoice(TabAnimation.FADE, stringResource(R.string.tab_anim_fade)) {
                            MiniScreen(
                                colorScheme = scheme,
                                isDark = AppTheme.isDark,
                                floatingBar = isFloating,
                                liquidGlass = hasGlass,
                                midTabAnimation = TabAnimation.FADE,
                            )
                        },
                    ),
                    selected = settings.tabAnimation,
                    onSelect = { a -> onUpdateTheme { it.copy(tabAnimation = a) } },
                )
            }
        }
        item(key = "glass") {
            Column {
                InfoSectionHeader(
                    title = stringResource(R.string.appearance_glass_title),
                    icon = Icons.Rounded.BlurOn,
                )
                PreviewChoiceGroup(
                    choices = listOf(
                        PreviewChoice(LiquidGlassMode.NONE, stringResource(R.string.glass_none)) {
                            MiniScreen(
                                colorScheme = scheme,
                                isDark = AppTheme.isDark,
                                floatingBar = true,
                                liquidGlass = false,
                            )
                        },
                        PreviewChoice(LiquidGlassMode.STANDARD, stringResource(R.string.glass_standard)) {
                            MiniScreen(
                                colorScheme = scheme,
                                isDark = AppTheme.isDark,
                                floatingBar = true,
                                liquidGlass = true,
                            )
                        },
                        PreviewChoice(LiquidGlassMode.ULTRA, stringResource(R.string.glass_ultra)) {
                            MiniScreen(
                                colorScheme = scheme,
                                isDark = AppTheme.isDark,
                                floatingBar = true,
                                liquidGlass = true,
                            )
                        },
                    ),
                    selected = settings.liquidGlass,
                    onSelect = { m -> onUpdateTheme { it.copy(liquidGlass = m) } },
                )
            }
        }
        item(key = "icons") {
            Column {
                InfoSectionHeader(
                    title = stringResource(R.string.appearance_list_icons),
                    icon = Icons.Rounded.GridView,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
                ) {
                    val sampleMeta = "${stringResource(R.string.appearance_icon_sample_name)} · " +
                        stringResource(R.string.appearance_icon_sample_meta)
                    ListIconStyle.entries.forEach { style ->
                        val sel = settings.listIconStyle == style
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(AppShapes.Lg)
                                .background(currentSurfaceColor(SurfaceLevel.CARD))
                                .border(
                                    width = if (sel) AppSpace.space2 else AppSizes.hairline,
                                    color = if (sel) scheme.primary else scheme.outlineVariant,
                                    shape = AppShapes.Lg,
                                )
                                .clickable { onUpdateTheme { it.copy(listIconStyle = style) } }
                                .padding(horizontal = AppSpace.space16, vertical = AppSpace.space12),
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
                                    color = if (sel) scheme.primary else scheme.onSurface,
                                )
                                Text(
                                    text = sampleMeta,
                                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            if (sel) {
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
        item(key = "font") {
            Column {
                InfoSectionHeader(
                    title = stringResource(R.string.appearance_font_title),
                    icon = Icons.Rounded.FontDownload,
                )
                GroupedListSection {
                    AppFontFamily.entries.forEachIndexed { idx, font ->
                        if (idx > 0) ListRowDivider()
                        PrismListRow(
                            title = stringResource(font.labelRes),
                            value = "Aa",
                            trailing = if (settings.fontFamily == font) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = stringResource(R.string.common_selected_short),
                                        tint = scheme.primary,
                                        modifier = Modifier.size(AppSpace.space18),
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = { onUpdateTheme { it.copy(fontFamily = font) } },
                        )
                    }
                }
            }
        }
        item(key = "scale") {
            Column {
                InfoSectionHeader(
                    title = stringResource(R.string.appearance_text_size),
                    icon = Icons.Rounded.FormatSize,
                )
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
                                style = AppText.CAPTION1.style(
                                    emphasized = true,
                                    fontFamily = AppTheme.fontFamily,
                                ),
                                color = scheme.primary,
                            )
                        }
                        Spacer(Modifier.height(AppSpace.space8))
                        OrigamiSlider(
                            value = settings.textScale,
                            onValueChange = { s -> onUpdateTheme { it.copy(textScale = s) } },
                            valueRange = 0.8f..1.4f,
                            steps = 5,
                        )
                    }
                }
            }
        }
    }
}
