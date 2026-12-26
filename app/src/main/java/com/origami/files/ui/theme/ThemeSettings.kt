package com.origami.files.ui.theme

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.origami.files.R
import com.origami.files.i18n.AppStrings

enum class ThemeMode(@StringRes val labelRes: Int) {
    SYSTEM(R.string.theme_mode_system),
    LIGHT(R.string.theme_mode_light),
    DARK(R.string.theme_mode_dark);

    val label: String get() = AppStrings.get(labelRes)
}

enum class ColorStyle(@StringRes val labelRes: Int, @StringRes val descriptionRes: Int) {
    VIVID(R.string.color_style_vivid, R.string.color_style_vivid_desc),
    TINTED(R.string.color_style_tinted, R.string.color_style_tinted_desc),
    SOFT(R.string.color_style_soft, R.string.color_style_soft_desc),
    MONOCHROME(R.string.color_style_mono, R.string.color_style_mono_desc);

    val label: String get() = AppStrings.get(labelRes)
    val description: String get() = AppStrings.get(descriptionRes)
}

enum class LiquidGlassMode(@StringRes val labelRes: Int) {
    NONE(R.string.glass_none),
    STANDARD(R.string.glass_standard),
    ULTRA(R.string.glass_ultra);

    val label: String get() = AppStrings.get(labelRes)
}

enum class NavBarStyle(@StringRes val labelRes: Int) {
    FLOATING(R.string.nav_style_floating),
    DOCKED(R.string.nav_style_docked);

    val label: String get() = AppStrings.get(labelRes)
}

enum class ListIconStyle(@StringRes val labelRes: Int) {
    SOLID(R.string.list_icon_solid),
    SOFT(R.string.list_icon_soft),
    LINEAR(R.string.list_icon_linear);

    val label: String get() = AppStrings.get(labelRes)
}

enum class TabAnimation(@StringRes val labelRes: Int) {
    SLIDE(R.string.tab_anim_slide),
    FADE(R.string.tab_anim_fade);

    val label: String get() = AppStrings.get(labelRes)
}

enum class AppFontFamily(@StringRes val labelRes: Int) {
    SYSTEM(R.string.font_system),
    SANS_SERIF(R.string.font_sans),
    SERIF(R.string.font_serif),
    MONOSPACE(R.string.font_mono);

    val label: String get() = AppStrings.get(labelRes)
}

enum class DashboardCardId(@StringRes val titleRes: Int, val fillsRow: Boolean) {
    STORAGE_HERO(R.string.card_storage_hero, true),
    INSIGHTS(R.string.card_insights, true),
    CATEGORIES(R.string.card_categories, true),
    QUICK_TOGGLES(R.string.card_quick_toggles, true),
    VOLUMES(R.string.card_volumes, false),
    TRANSFERS(R.string.card_transfers, true),
    NETWORK_SMB(R.string.card_network_smb, true),
    RECENT(R.string.card_recent, true);

    val title: String get() = AppStrings.get(titleRes)
}

val DefaultBrandSeedColor = Color(0xFFF44847)

val PresetSeedColors: List<Color> = listOf(
    Color(0xFFF44847), // 品牌红
    Color(0xFF007AFF), // 蓝
    Color(0xFFCB30E0), // 紫
    Color(0xFFFF2D55), // 粉
    Color(0xFFFF8D28), // 橙
    Color(0xFFFFCC00), // 黄
    Color(0xFF34C759), // 绿
    Color(0xFF8E8E93), // 灰
)

val DefaultDashboardCardOrder: List<DashboardCardId> = listOf(
    DashboardCardId.STORAGE_HERO,
    DashboardCardId.INSIGHTS,
    DashboardCardId.CATEGORIES,
    DashboardCardId.QUICK_TOGGLES,
    DashboardCardId.VOLUMES,
    DashboardCardId.NETWORK_SMB,
    DashboardCardId.RECENT,
)

enum class PlayerHomeCardId(@StringRes val titleRes: Int) {
    RECENT_VIDEOS(R.string.player_recent_videos),
    MUSIC_PICKS(R.string.player_music_picks),
    MEDIA_FOLDERS(R.string.player_media_folders);
}

val DefaultPlayerHomeCardOrder: List<PlayerHomeCardId> = listOf(
    PlayerHomeCardId.RECENT_VIDEOS,
    PlayerHomeCardId.MUSIC_PICKS,
    PlayerHomeCardId.MEDIA_FOLDERS,
)

@Immutable
data class ThemeSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val pureBlack: Boolean = false,
    /** null means follow Android 12+ wallpaper dynamic color when available. */
    val seedColorArgb: Long? = null,
    val colorStyle: ColorStyle = ColorStyle.VIVID,
    val navBarStyle: NavBarStyle = NavBarStyle.FLOATING,
    val tabAnimation: TabAnimation = TabAnimation.SLIDE,
    val liquidGlass: LiquidGlassMode = LiquidGlassMode.STANDARD,
    val listIconStyle: ListIconStyle = ListIconStyle.SOLID,
    val fontFamily: AppFontFamily = AppFontFamily.SYSTEM,
    val textScale: Float = 1.0f,
) {
    val resolvedSeedColor: Color
        get() = seedColorOrNull() ?: DefaultBrandSeedColor

    fun seedColorOrNull(): Color? = seedColorArgb?.let {
        Color((it.toInt() or 0xFF000000.toInt()))
    }
}

object AppOpacity {
    const val OPACITY_80 = 0.80f
    const val OPACITY_60 = 0.60f
    const val OPACITY_55 = 0.55f
    const val OPACITY_50 = 0.50f
    const val DISABLED = 0.38f
    const val OPACITY_30 = 0.30f
    const val OPACITY_15 = 0.15f
    const val OPACITY_12 = 0.12f
    const val OPACITY_10 = 0.10f
    const val SELECTED_MARK = 0.08f
    const val HOVER = 0.04f
}
