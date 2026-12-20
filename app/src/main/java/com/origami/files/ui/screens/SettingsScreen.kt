package com.origami.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.origami.files.data.AppPreferences
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@Composable
fun SettingsScreen(
    preferences: AppPreferences,
    hasAllFilesAccess: Boolean,
    onOpenAppearance: () -> Unit,
    onToggleShowHidden: (Boolean) -> Unit,
    onToggleGridView: () -> Unit,
    onToggleSmartNumericSort: (Boolean) -> Unit,
    onToggleRootMode: (Boolean) -> Unit,
    onAddSmb: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onOpenTransfers: () -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(
            top = 8.dp,
            bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance,
        ),
    ) {
        item {
            Column(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = spacing.listInsets.margin, vertical = 12.dp),
            ) {
                Text(
                    text = "设置",
                    style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
            }
        }

        item {
            ListSectionHeader(title = "个性化", topPadding = 8.dp)
            GroupedListSection {
                PrismListRow(
                    title = "外观与主题",
                    subtitle = "${preferences.themeSettings.themeMode.label} · ${preferences.themeSettings.colorStyle.label} · 玻璃${preferences.themeSettings.liquidGlass.label}",
                    leadingIcon = Icons.Rounded.ColorLens,
                    leadingPlateColor = scheme.primary,
                    showChevron = true,
                    onClick = onOpenAppearance,
                )
            }
        }

        item {
            ListSectionHeader(title = "浏览偏好")
            GroupedListSection {
                PrismListRow(
                    title = "显示隐藏文件",
                    subtitle = "显示以 . 开头的系统文件和目录",
                    leadingIcon = Icons.Rounded.VisibilityOff,
                    leadingPlateColor = Color(0xFF5856D6),
                    trailing = {
                        Switch(
                            checked = preferences.showHiddenFiles,
                            onCheckedChange = onToggleShowHidden,
                        )
                    },
                    onClick = { onToggleShowHidden(!preferences.showHiddenFiles) },
                )
                ListRowDivider()
                PrismListRow(
                    title = "默认网格视图",
                    subtitle = "以缩略图网格展示文件",
                    leadingIcon = Icons.Rounded.GridView,
                    leadingPlateColor = Color(0xFF34C759),
                    trailing = {
                        Switch(
                            checked = preferences.gridViewEnabled,
                            onCheckedChange = { onToggleGridView() },
                        )
                    },
                    onClick = onToggleGridView,
                )
                ListRowDivider()
                PrismListRow(
                    title = "数字文件名按序号排序",
                    subtitle = "自动识别 1.jpg、2.jpg、10.jpg 按数值顺序排列",
                    leadingIcon = Icons.Rounded.FormatListNumbered,
                    leadingPlateColor = Color(0xFF00C7BE),
                    trailing = {
                        Switch(
                            checked = preferences.smartNumericSort,
                            onCheckedChange = onToggleSmartNumericSort,
                        )
                    },
                    onClick = { onToggleSmartNumericSort(!preferences.smartNumericSort) },
                )
                ListRowDivider()
                PrismListRow(
                    title = "传输任务队列",
                    subtitle = "查看复制、移动、压缩与解压进度",
                    leadingIcon = Icons.Rounded.SwapVert,
                    leadingPlateColor = Color(0xFFFF8D28),
                    showChevron = true,
                    onClick = onOpenTransfers,
                )
            }
        }

        item {
            ListSectionHeader(title = "权限与存储")
            GroupedListSection {
                PrismListRow(
                    title = "所有文件访问权限",
                    subtitle = if (hasAllFilesAccess) "已授予，可完整管理设备存储" else "未授予，当前运行于沙盒演示目录",
                    value = if (hasAllFilesAccess) "已开启" else "去开启",
                    leadingIcon = Icons.Rounded.Security,
                    leadingPlateColor = if (hasAllFilesAccess) AppTheme.status.success else AppTheme.status.warning,
                    showChevron = !hasAllFilesAccess,
                    onClick = onRequestStoragePermission,
                )
                ListRowDivider()
                PrismListRow(
                    title = "ROOT 完整访问",
                    subtitle = if (preferences.rootModeEnabled) "已开启，可浏览 / 与 /data 及 Android/data" else "需要已 Root 的设备并授予 su 权限",
                    leadingIcon = Icons.Rounded.AdminPanelSettings,
                    leadingPlateColor = if (preferences.rootModeEnabled) AppTheme.status.warning else Color(0xFF8E8E93),
                    trailing = {
                        Switch(
                            checked = preferences.rootModeEnabled,
                            onCheckedChange = onToggleRootMode,
                        )
                    },
                    onClick = { onToggleRootMode(!preferences.rootModeEnabled) },
                )
                ListRowDivider()
                PrismListRow(
                    title = "远程服务器（SMB / FTP / SFTP）",
                    subtitle = "已配置 ${preferences.smbConnections.size} 个连接，支持图片免下载滑动预览",
                    value = "添加",
                    leadingIcon = Icons.Rounded.Dns,
                    leadingPlateColor = Color(0xFF007AFF),
                    showChevron = true,
                    onClick = onAddSmb,
                )
            }
        }

        item {
            ListSectionHeader(title = "关于")
            GroupedListSection {
                PrismListRow(
                    title = "Origami Files",
                    subtitle = "Material You + M3 Expressive · 多格式文件管理器",
                    value = "v1.0.0",
                    leadingIcon = Icons.Rounded.Info,
                    leadingPlateColor = Color(0xFF8E8E93),
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
