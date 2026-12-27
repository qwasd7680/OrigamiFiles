package com.origami.files.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import com.origami.files.R
import com.origami.files.data.AlbumPaletteExtractor
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*

@Composable
fun AppearanceScreen(
    settings: ThemeSettings, onUpdateTheme: ((ThemeSettings) -> ThemeSettings) -> Unit,
    onBack: () -> Unit, bottomPadding: PaddingValues, modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val seedLight = resolveSeedColor(settings, isDark = false)
    val seedDark = resolveSeedColor(settings, isDark = true)
    val lightScheme = remember(seedLight, settings.colorStyle) { buildAppColorScheme(seedLight, false, settings.colorStyle) }
    val darkScheme = remember(seedDark, settings.colorStyle, settings.pureBlack) { buildAppColorScheme(seedDark, true, settings.colorStyle, settings.pureBlack) }
    val darkStandard = remember(seedDark, settings.colorStyle) { buildAppColorScheme(seedDark, true, settings.colorStyle, false) }
    val darkAmoled = remember(seedDark, settings.colorStyle) { buildAppColorScheme(seedDark, true, settings.colorStyle, true) }
    val isFloating = settings.navBarStyle == NavBarStyle.FLOATING
    val hasGlass = settings.liquidGlass != LiquidGlassMode.NONE

    LazyColumn(
        modifier = modifier.fillMaxSize().background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(top = AppSpace.space8, bottom = bottomPadding.calculateBottomPadding() + AppSpace.space40),
        verticalArrangement = Arrangement.spacedBy(spacing.infoSectionSpacing),
    ) {
        item(key = "header") { SubPageTopBar(stringResource(R.string.settings_appearance_title), onBack, sideMargin = spacing.listInsets.margin) }
        item(key = "preview") {
            DashboardCard(Modifier.padding(horizontal = spacing.listInsets.margin)) {
                Box(Modifier.fillMaxWidth().height(AppSizes.appearancePreview).clip(AppShapes.Md)) { MiniScreen(scheme, AppTheme.isDark, isFloating, hasGlass) }
            }
        }
        item(key = "mode") {
            Column {
                InfoSectionHeader(stringResource(R.string.appearance_theme_mode), Icons.Rounded.Brightness4)
                PreviewChoiceGroup(
                    listOf(
                        PreviewChoice(ThemeMode.SYSTEM, stringResource(R.string.theme_mode_system)) { MiniSplitScreen(lightScheme, darkScheme, isFloating, hasGlass) },
                        PreviewChoice(ThemeMode.LIGHT, stringResource(R.string.theme_mode_light)) { MiniScreen(lightScheme, false, isFloating, hasGlass) },
                        PreviewChoice(ThemeMode.DARK, stringResource(R.string.theme_mode_dark)) { MiniScreen(darkScheme, true, isFloating, hasGlass) },
                    ),
                    settings.themeMode, { m -> onUpdateTheme { it.copy(themeMode = m) } },
                )
            }
        }
        item(key = "oled") {
            Column {
                InfoSectionHeader(stringResource(R.string.appearance_oled_title), Icons.Rounded.Contrast)
                PreviewChoiceGroup(
                    listOf(
                        PreviewChoice(false, stringResource(R.string.appearance_dark_standard)) { MiniScreen(darkStandard, true, isFloating, hasGlass) },
                        PreviewChoice(true, stringResource(R.string.appearance_dark_black)) { MiniScreen(darkAmoled, true, isFloating, hasGlass) },
                    ),
                    settings.pureBlack, { b -> onUpdateTheme { it.copy(pureBlack = b) } },
                )
            }
        }
        item(key = "colors") {
            Column {
                InfoSectionHeader(stringResource(R.string.appearance_colors_title), Icons.Rounded.Palette)
                GroupedListSection {
                    Column(Modifier.fillMaxWidth().padding(AppSpace.space16), verticalArrangement = Arrangement.spacedBy(AppSpace.space14)) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AppSpace.space10), verticalAlignment = Alignment.CenterVertically) {
                            val isDyn = settings.seedColorArgb == null
                            Box(Modifier.size(AppSizes.swatch).clip(AppShapes.Full).background(scheme.primaryContainer).border(if (isDyn) AppSizes.swatchOutline else AppSpace.space1, if (isDyn) scheme.primary else scheme.outlineVariant, AppShapes.Full).clickable { onUpdateTheme { it.copy(seedColorArgb = null) } }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.AutoAwesome, stringResource(R.string.appearance_wallpaper_color), tint = scheme.onPrimaryContainer, modifier = Modifier.size(AppSpace.space18))
                            }
                            PresetSeedColors.forEach { preset ->
                                val argb = preset.toArgb().toLong() and 0xFFFFFFFFL
                                val sel = settings.seedColorArgb == argb
                                Box(Modifier.size(AppSizes.swatch).clip(AppShapes.Full).background(preset).border(if (sel) AppSizes.swatchOutline else AppSpace.space0, if (sel) scheme.onSurface else Color.Transparent, AppShapes.Full).clickable { onUpdateTheme { it.copy(seedColorArgb = argb) } }, contentAlignment = Alignment.Center) {
                                    if (sel) {
                                        val checkTint = if (AlbumPaletteExtractor.contrastRatio(0xFFFFFFFF.toInt(), preset.toArgb()) >= AlbumPaletteExtractor.contrastRatio(0xFF111111.toInt(), preset.toArgb())) Color.White else Color(0xFF111111)
                                        Icon(Icons.Rounded.Check, stringResource(R.string.common_selected_short), tint = checkTint, modifier = Modifier.size(AppSpace.space18))
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                            ColorStyle.entries.forEach { style -> PillChip(stringResource(style.labelRes), settings.colorStyle == style, { onUpdateTheme { it.copy(colorStyle = style) } }) }
                        }
                    }
                }
            }
        }
        item(key = "navbar") {
            Column {
                InfoSectionHeader(stringResource(R.string.appearance_navbar_style), Icons.Rounded.Layers)
                PreviewChoiceGroup(listOf(PreviewChoice(NavBarStyle.FLOATING, stringResource(R.string.nav_style_floating)) { MiniScreen(scheme, AppTheme.isDark, true, hasGlass) }, PreviewChoice(NavBarStyle.DOCKED, stringResource(R.string.nav_style_docked)) { MiniScreen(scheme, AppTheme.isDark, false, false) }), settings.navBarStyle, { s -> onUpdateTheme { it.copy(navBarStyle = s) } })
            }
        }
        item(key = "anim") {
            Column {
                InfoSectionHeader(stringResource(R.string.appearance_tab_anim), Icons.Rounded.Animation)
                PreviewChoiceGroup(listOf(PreviewChoice(TabAnimation.SLIDE, stringResource(R.string.tab_anim_slide)) { MiniScreen(scheme, AppTheme.isDark, isFloating, hasGlass, midTabAnimation = TabAnimation.SLIDE) }, PreviewChoice(TabAnimation.FADE, stringResource(R.string.tab_anim_fade)) { MiniScreen(scheme, AppTheme.isDark, isFloating, hasGlass, midTabAnimation = TabAnimation.FADE) }), settings.tabAnimation, { a -> onUpdateTheme { it.copy(tabAnimation = a) } })
            }
        }
        item(key = "glass") {
            Column {
                InfoSectionHeader(stringResource(R.string.appearance_glass_title), Icons.Rounded.BlurOn)
                PreviewChoiceGroup(listOf(PreviewChoice(LiquidGlassMode.NONE, stringResource(R.string.glass_none)) { MiniScreen(scheme, AppTheme.isDark, true, false) }, PreviewChoice(LiquidGlassMode.STANDARD, stringResource(R.string.glass_standard)) { MiniScreen(scheme, AppTheme.isDark, true, true) }, PreviewChoice(LiquidGlassMode.ULTRA, stringResource(R.string.glass_ultra)) { MiniScreen(scheme, AppTheme.isDark, true, true) }), settings.liquidGlass, { m -> onUpdateTheme { it.copy(liquidGlass = m) } })
            }
        }
        item(key = "icons") {
            Column {
                InfoSectionHeader(stringResource(R.string.appearance_list_icons), Icons.Rounded.GridView)
                Column(Modifier.fillMaxWidth().padding(horizontal = spacing.listInsets.margin), verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                    val sampleMeta = "${stringResource(R.string.appearance_icon_sample_name)} · ${stringResource(R.string.appearance_icon_sample_meta)}"
                    ListIconStyle.entries.forEach { style ->
                        val sel = settings.listIconStyle == style
                        Row(Modifier.fillMaxWidth().clip(AppShapes.Lg).background(currentSurfaceColor(SurfaceLevel.CARD)).border(if (sel) AppSpace.space2 else AppSizes.hairline, if (sel) scheme.primary else scheme.outlineVariant, AppShapes.Lg).clickable { onUpdateTheme { it.copy(listIconStyle = style) } }.padding(horizontal = AppSpace.space16, vertical = AppSpace.space12), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                            FileTypeBadge(FileCategory.PDF, AppSpace.space36, styleOverride = style)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
                                Text(stringResource(style.labelRes), style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = if (sel) scheme.primary else scheme.onSurface)
                                Text(sampleMeta, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1)
                            }
                            if (sel) Icon(Icons.Rounded.CheckCircle, stringResource(R.string.common_selected_short), tint = scheme.primary, modifier = Modifier.size(AppSpace.space20))
                        }
                    }
                }
            }
        }
        item(key = "font") {
            Column {
                InfoSectionHeader(stringResource(R.string.appearance_font_title), Icons.Rounded.FontDownload)
                GroupedListSection {
                    AppFontFamily.entries.forEachIndexed { idx, font ->
                        if (idx > 0) ListRowDivider()
                        PrismListRow(stringResource(font.labelRes), value = "Aa", trailing = if (settings.fontFamily == font) ({ Icon(Icons.Rounded.Check, stringResource(R.string.common_selected_short), tint = scheme.primary, modifier = Modifier.size(AppSpace.space18)) }) else null, onClick = { onUpdateTheme { it.copy(fontFamily = font) } })
                    }
                }
            }
        }
        item(key = "scale") {
            Column {
                InfoSectionHeader(stringResource(R.string.appearance_text_size), Icons.Rounded.FormatSize)
                GroupedListSection {
                    Column(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space16, vertical = AppSpace.space14)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.appearance_preview_text), style = AppText.BODY.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
                            Text("${(settings.textScale * 100).toInt()}%", style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.primary)
                        }
                        Spacer(Modifier.height(AppSpace.space8))
                        Slider(settings.textScale, { s -> onUpdateTheme { it.copy(textScale = s) } }, valueRange = 0.8f..1.4f, steps = 5)
                    }
                }
            }
        }
    }
}
