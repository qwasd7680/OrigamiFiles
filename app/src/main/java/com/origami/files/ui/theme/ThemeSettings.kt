package com.origami.files.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

enum class ThemeMode(val label: String) {
    SYSTEM("自动"),
    LIGHT("浅色"),
    DARK("深色"),
}

enum class ColorStyle(val label: String, val description: String) {
    VIVID("鲜明", "种子色为主角"),
    TINTED("沉浸", "背景带主题色相"),
    SOFT("柔和", "温和低饱和"),
    MONOCHROME("单色", "纯粹灰阶明度"),
}

enum class LiquidGlassMode(val label: String) {
    NONE("无"),
    STANDARD("标准"),
    ULTRA("超高"),
}

enum class NavBarStyle(val label: String) {
    FLOATING("悬浮"),
    DOCKED("停靠"),
}

enum class TabAnimation(val label: String) {
    SLIDE("滑动"),
    FADE("淡入淡出"),
}

enum class AppFontFamily(val label: String) {
    SYSTEM("系统默认"),
    SANS_SERIF("无衬线"),
    SERIF("衬线"),
    MONOSPACE("等宽"),
}

enum class DashboardCardId(val title: String, val fillsRow: Boolean) {
    STORAGE_HERO("内部存储", true),
    INSIGHTS("存储分析", true),
    CATEGORIES("分类", true),
    QUICK_TOGGLES("快捷开关", true),
    VOLUMES("存储设备", false),
    TRANSFERS("传输任务", false),
    NETWORK_SMB("网络共享 (SMB)", true),
    RECENT("最近文件", true),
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
    DashboardCardId.TRANSFERS,
    DashboardCardId.NETWORK_SMB,
    DashboardCardId.RECENT,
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
    val filledPrefixIcons: Boolean = true,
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
