package com.origami.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.origami.files.BuildConfig
import com.origami.files.data.AppPreferences
import com.origami.files.data.AppUpdateState
import com.origami.files.data.PlaybackHistoryRetention
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    preferences: AppPreferences,
    hasAllFilesAccess: Boolean,
    updateState: AppUpdateState,
    playbackHistoryCount: Int,
    onOpenAppearance: () -> Unit,
    onToggleShowHidden: (Boolean) -> Unit,
    onToggleGridView: () -> Unit,
    onToggleSmartNumericSort: (Boolean) -> Unit,
    onTogglePlaybackHistory: (Boolean) -> Unit,
    onSelectPlaybackHistoryRetention: (Int) -> Unit,
    onClearPlaybackHistory: () -> Unit,
    onToggleRootMode: (Boolean) -> Unit,
    onAddSmb: () -> Unit,
    onRequestStoragePermission: () -> Unit,
    onOpenTransfers: () -> Unit,
    onOpenAbout: () -> Unit,
    onCheckUpdate: () -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    var showRetentionSheet by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    val currentRetention = PlaybackHistoryRetention.fromDays(preferences.playbackHistoryRetentionDays)

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(
            top = AppSpace.space8,
            bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance,
        ),
    ) {
        item {
            Column(
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space12),
            ) {
                Text(
                    text = "设置",
                    style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
            }
        }

        item {
            ListSectionHeader(title = "个性化", topPadding = AppSpace.space8)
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
                    leadingPlateColor = AppAccents.indigo,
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
                    leadingPlateColor = AppAccents.green,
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
                    leadingPlateColor = AppAccents.teal,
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
                    leadingPlateColor = AppAccents.orange,
                    showChevron = true,
                    onClick = onOpenTransfers,
                )
            }
        }

        item {
            ListSectionHeader(title = "播放设置")
            GroupedListSection {
                PrismListRow(
                    title = "播放历史与自动续播",
                    subtitle = "记录本地与远程音视频进度，下次播放自动续播",
                    leadingIcon = Icons.Rounded.History,
                    leadingPlateColor = AppAccents.purple,
                    trailing = {
                        Switch(
                            checked = preferences.playbackHistoryEnabled,
                            onCheckedChange = onTogglePlaybackHistory,
                        )
                    },
                    onClick = { onTogglePlaybackHistory(!preferences.playbackHistoryEnabled) },
                )
                ListRowDivider()
                PrismListRow(
                    title = "历史保存时间",
                    subtitle = if (preferences.playbackHistoryEnabled) {
                        "超出保存时间的记录将自动清理"
                    } else {
                        "已关闭自动记录，重新开启后生效"
                    },
                    value = currentRetention.label,
                    leadingIcon = Icons.Rounded.Schedule,
                    leadingPlateColor = AppAccents.teal,
                    showChevron = true,
                    onClick = { showRetentionSheet = true },
                )
                ListRowDivider()
                PrismListRow(
                    title = "清除播放历史",
                    subtitle = if (playbackHistoryCount > 0) {
                        "已保存 $playbackHistoryCount 条本地续播记录"
                    } else {
                        "暂无播放历史记录"
                    },
                    value = if (playbackHistoryCount > 0) "清除" else null,
                    leadingIcon = Icons.Rounded.DeleteSweep,
                    leadingPlateColor = if (playbackHistoryCount > 0) AppTheme.status.warning else AppAccents.gray,
                    onClick = {
                        if (playbackHistoryCount > 0) showClearHistoryDialog = true
                    },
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
                    leadingPlateColor = if (preferences.rootModeEnabled) AppTheme.status.warning else AppAccents.gray,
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
                    title = "远程服务器（SMB / FTP / SFTP / WebDAV）",
                    subtitle = "已配置 ${preferences.smbConnections.size} 个连接，支持图片免下载滑动预览",
                    value = "添加",
                    leadingIcon = Icons.Rounded.Dns,
                    leadingPlateColor = AppAccents.blue,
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
                    value = "v${BuildConfig.VERSION_NAME}",
                    leadingIcon = Icons.Rounded.Info,
                    leadingPlateColor = AppAccents.gray,
                    showChevron = true,
                    onClick = onOpenAbout,
                )
                ListRowDivider()
                val updateSubtitle = when (updateState) {
                    AppUpdateState.Idle -> "从 GitHub Releases 检查最新版本"
                    AppUpdateState.Checking -> "正在检查更新…"
                    is AppUpdateState.UpToDate -> "已是最新版本（${updateState.latestTag ?: "v${updateState.currentVersion}"}）"
                    is AppUpdateState.NoReleaseYet -> "仓库暂未发布 Release"
                    is AppUpdateState.UpdateAvailable -> "发现新版本 ${updateState.release.tagName}，点击查看更新日志"
                    is AppUpdateState.Downloading -> "正在下载更新包 ${(updateState.progress * 100).toInt()}%"
                    is AppUpdateState.ReadyToInstall -> "更新包已就绪（${updateState.release.tagName}）"
                    is AppUpdateState.Error -> updateState.message
                }
                val updateValue = when (updateState) {
                    AppUpdateState.Idle -> "检查"
                    AppUpdateState.Checking -> "检查中"
                    is AppUpdateState.UpToDate -> "最新"
                    is AppUpdateState.NoReleaseYet -> "无发布"
                    is AppUpdateState.UpdateAvailable -> updateState.release.tagName
                    is AppUpdateState.Downloading -> "${(updateState.progress * 100).toInt()}%"
                    is AppUpdateState.ReadyToInstall -> "安装"
                    is AppUpdateState.Error -> "重试"
                }
                val updateTint = when (updateState) {
                    is AppUpdateState.UpdateAvailable, is AppUpdateState.ReadyToInstall -> AppTheme.status.success
                    is AppUpdateState.Error -> AppTheme.status.warning
                    else -> scheme.primary
                }
                PrismListRow(
                    title = "检查更新",
                    subtitle = updateSubtitle,
                    value = updateValue,
                    leadingIcon = Icons.Rounded.SystemUpdate,
                    leadingPlateColor = updateTint,
                    showChevron = true,
                    onClick = {
                        when (updateState) {
                            is AppUpdateState.UpdateAvailable,
                            is AppUpdateState.Downloading,
                            is AppUpdateState.ReadyToInstall,
                            -> onOpenAbout()
                            else -> onCheckUpdate()
                        }
                    },
                )
            }
            Spacer(Modifier.height(AppSpace.space16))
        }
    }

    if (showRetentionSheet) {
        ModalBottomSheet(
            onDismissRequest = { showRetentionSheet = false },
            containerColor = currentSurfaceColor(SurfaceLevel.CARD),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = AppSpace.space24),
            ) {
                Text(
                    text = "历史保存时间",
                    style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    modifier = Modifier.padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space12),
                )
                GroupedListSection {
                    PlaybackHistoryRetention.entries.forEachIndexed { idx, option ->
                        if (idx > 0) ListRowDivider()
                        val selected = option == currentRetention
                        PrismListRow(
                            title = option.label,
                            subtitle = when (option) {
                                PlaybackHistoryRetention.FOREVER -> "除非手动清除，否则永久保留续播记录"
                                else -> "自动清理超过 ${option.days} 天未播放的记录"
                            },
                            trailing = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "已选中",
                                        tint = scheme.primary,
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                onSelectPlaybackHistoryRetention(option.days)
                                showRetentionSheet = false
                            },
                        )
                    }
                }
            }
        }
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            shape = AppShapes.Alert,
            title = { Text("清除播放历史") },
            text = { Text("确定要清除全部 $playbackHistoryCount 条本地播放进度记录吗？清除后音视频将从头播放。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearHistoryDialog = false
                        onClearPlaybackHistory()
                    },
                ) {
                    Text("清除", color = AppTheme.status.destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text("取消")
                }
            },
        )
    }
}
