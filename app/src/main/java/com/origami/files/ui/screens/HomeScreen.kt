package com.origami.files.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.ToggleOn
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.data.CategorySummary
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.StorageScanResult
import com.origami.files.data.StorageVolumeInfo
import com.origami.files.data.TransferStatus
import com.origami.files.data.TransferTask
import com.origami.files.ui.components.CountPill
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.DashboardCardHeader
import com.origami.files.ui.components.FigureText
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.FileTypeBadge
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.HeroBackdropLobedShape
import com.origami.files.ui.components.LetterAvatar
import com.origami.files.ui.components.MorphActionButton
import com.origami.files.ui.components.MorphToggleTile
import com.origami.files.ui.components.ProportionBar
import com.origami.files.ui.components.ProportionSegment
import com.origami.files.ui.components.StatusPill
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.DashboardCardId
import com.origami.files.ui.theme.DashboardText
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.FileTypeStyle
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@Composable
fun HomeScreen(
    volumes: List<StorageVolumeInfo>,
    categorySummaries: List<CategorySummary>,
    recentFiles: List<FileItem>,
    transferTasks: List<TransferTask>,
    scanResult: StorageScanResult?,
    isScanning: Boolean,
    showHiddenFiles: Boolean,
    ftpEnabled: Boolean,
    rootModeEnabled: Boolean,
    smbConnections: List<SmbConnectionConfig>,
    cardOrder: List<DashboardCardId>,
    hiddenCards: Set<DashboardCardId>,
    editMode: Boolean,
    onToggleEditMode: () -> Unit,
    onMoveCard: (DashboardCardId, Int) -> Unit,
    onToggleCardVisibility: (DashboardCardId) -> Unit,
    onSearchClick: () -> Unit,
    onScanClick: () -> Unit,
    onOpenLargeFiles: () -> Unit,
    onOpenCleanableFiles: () -> Unit,
    onCategoryClick: (FileCategory) -> Unit,
    onVolumeClick: (StorageVolumeInfo) -> Unit,
    onOpenPath: (String) -> Unit,
    onRecentClick: (FileItem) -> Unit,
    onShowAllRecent: () -> Unit,
    onToggleHidden: (Boolean) -> Unit,
    onToggleFtp: (Boolean) -> Unit,
    onToggleRoot: (Boolean) -> Unit,
    onOpenSmb: (SmbConnectionConfig) -> Unit,
    onEditSmb: (SmbConnectionConfig) -> Unit,
    onAddSmb: () -> Unit,
    onOpenTransfers: () -> Unit,
    hasAllFilesAccess: Boolean,
    onRequestPermission: () -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val visibleCards = cardOrder.filterNot { it == DashboardCardId.TRANSFERS || (!editMode && it in hiddenCards) }
    val primaryVolume = volumes.firstOrNull()

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(
            start = if (spacing.viewMode.isDesktop) AppSpace.space20 else spacing.mobileSideMargin,
            end = if (spacing.viewMode.isDesktop) AppSpace.space20 else spacing.mobileSideMargin,
            top = AppSpace.space8,
            bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.cardGap),
    ) {
        // Large collapsing-style Header
        item(key = "header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = AppSpace.space8, bottom = AppSpace.space12),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Origami Files",
                        style = AppText.LARGE_TITLE.style(
                            emphasized = true,
                            fontFamily = AppTheme.fontFamily,
                        ),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AnimatedVisibility(
                        visible = editMode || primaryVolume != null,
                        enter = expandVertically(AppSprings.sortableMove()) + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                        exit = shrinkVertically(tween(AppDurations.SHORT_MS)) + fadeOut(tween(AppDurations.FAST_FADE_MS)),
                    ) {
                        Text(
                            text = if (editMode) {
                                "编辑仪表盘 · 调整顺序或显示状态"
                            } else {
                                "内部存储剩余 ${FileFormatters.formatBytes(primaryVolume?.freeBytes ?: 0L)}"
                            },
                            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                            color = if (editMode) scheme.primary else scheme.onSurfaceVariant,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    GlassCircleButton(
                        icon = Icons.Rounded.Search,
                        contentDescription = "搜索",
                        onClick = onSearchClick,
                    )
                    GlassCircleButton(
                        icon = if (editMode) Icons.Rounded.Done else Icons.Rounded.Edit,
                        contentDescription = if (editMode) "完成" else "编辑卡片",
                        active = editMode,
                        onClick = onToggleEditMode,
                    )
                }
            }
        }

        // Non-blocking storage permission banner
        if (!hasAllFilesAccess) {
            item(key = "perm_banner") {
                DashboardCard(
                    padding = PaddingValues(horizontal = AppSpace.space18, vertical = AppSpace.space14),
                    onClick = onRequestPermission,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                    ) {
                        StatusPill(label = "沙盒模式", isWarning = true)
                        Text(
                            text = "点击授予所有文件访问权限",
                            style = AppText.SUBHEADLINE.style(
                                emphasized = true,
                                fontFamily = AppTheme.fontFamily,
                            ),
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Dynamic Transfers card at the very top of Home only when tasks exist
        if (transferTasks.isNotEmpty()) {
            item(key = "active_transfers_top") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem(
                            fadeInSpec = tween(AppDurations.FADE_TAB_MS),
                            placementSpec = AppSprings.sortableMove(),
                            fadeOutSpec = tween(AppDurations.OVERLAY_ENTER_MS),
                        ),
                ) {
                    TransfersSummaryCard(
                        tasks = transferTasks,
                        editMode = false,
                        isDimmed = false,
                        wigglePhase = 0f,
                        onClick = onOpenTransfers,
                    )
                }
            }
        }

        // Build rows honoring 2-column pairing on wider screens
        val rows: List<List<DashboardCardId>> = if (!spacing.viewMode.isDesktop) {
            visibleCards.map { listOf(it) }
        } else {
            buildList {
                var unpaired: MutableList<DashboardCardId>? = null
                for (id in visibleCards) {
                    if (id.fillsRow) {
                        add(listOf(id))
                    } else if (unpaired != null) {
                        unpaired.add(id)
                        unpaired = null
                    } else {
                        unpaired = mutableListOf(id)
                        add(unpaired)
                    }
                }
            }
        }

        rows.forEachIndexed { rowIndex, rowIds ->
            item(key = "row_${rowIds.joinToString("_")}") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem(placementSpec = AppSprings.sortableMove()),
                    horizontalArrangement = Arrangement.spacedBy(spacing.cardGap),
                ) {
                    rowIds.forEachIndexed { colIndex, cardId ->
                        val isHidden = cardId in hiddenCards
                        Box(modifier = Modifier.weight(1f)) {
                            RenderDashboardCard(
                                cardId = cardId,
                                primaryVolume = primaryVolume,
                                volumes = volumes,
                                categorySummaries = categorySummaries,
                                recentFiles = recentFiles,
                                transferTasks = transferTasks,
                                scanResult = scanResult,
                                isScanning = isScanning,
                                showHiddenFiles = showHiddenFiles,
                                ftpEnabled = ftpEnabled,
                                rootModeEnabled = rootModeEnabled,
                                smbConnections = smbConnections,
                                editMode = editMode,
                                isDimmed = editMode && isHidden,
                                wigglePhase = (rowIndex * 2 + colIndex).toFloat(),
                                onScanClick = onScanClick,
                                onOpenLargeFiles = onOpenLargeFiles,
                                onOpenCleanableFiles = onOpenCleanableFiles,
                                onCategoryClick = onCategoryClick,
                                onVolumeClick = onVolumeClick,
                                onOpenPath = onOpenPath,
                                onRecentClick = onRecentClick,
                                onShowAllRecent = onShowAllRecent,
                                onToggleHidden = onToggleHidden,
                                onToggleFtp = onToggleFtp,
                                onToggleRoot = onToggleRoot,
                                onOpenSmb = onOpenSmb,
                                onEditSmb = onEditSmb,
                                onAddSmb = onAddSmb,
                                onOpenTransfers = onOpenTransfers,
                            )
                            androidx.compose.animation.AnimatedVisibility(
                                visible = editMode,
                                enter = scaleIn(AppSprings.dialog()) + fadeIn(tween(AppDurations.SHORT_MS)),
                                exit = scaleOut(tween(AppDurations.OVERLAY_EXIT_MS)) + fadeOut(tween(AppDurations.FAST_FADE_MS)),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(AppSpace.space10),
                            ) {
                                Row(
                                    modifier = Modifier.background(
                                        currentSurfaceColor(SurfaceLevel.BLOCK),
                                        AppShapes.Full,
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(
                                        onClick = { onMoveCard(cardId, -1) },
                                        modifier = Modifier.size(AppSpace.space34),
                                    ) {
                                        Icon(Icons.Rounded.ArrowUpward, "上移", modifier = Modifier.size(AppSpace.space16))
                                    }
                                    IconButton(
                                        onClick = { onMoveCard(cardId, 1) },
                                        modifier = Modifier.size(AppSpace.space34),
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, "下移", modifier = Modifier.size(AppSpace.space16))
                                    }
                                    IconButton(
                                        onClick = { onToggleCardVisibility(cardId) },
                                        modifier = Modifier.size(AppSpace.space34),
                                    ) {
                                        Icon(
                                            if (isHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                            if (isHidden) "显示" else "隐藏",
                                            tint = if (isHidden) scheme.onSurfaceVariant else scheme.primary,
                                            modifier = Modifier.size(AppSpace.space16),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (spacing.viewMode.isDesktop && rowIds.size == 1 && !rowIds.first().fillsRow) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderDashboardCard(
    cardId: DashboardCardId,
    primaryVolume: StorageVolumeInfo?,
    volumes: List<StorageVolumeInfo>,
    categorySummaries: List<CategorySummary>,
    recentFiles: List<FileItem>,
    transferTasks: List<TransferTask>,
    scanResult: StorageScanResult?,
    isScanning: Boolean,
    showHiddenFiles: Boolean,
    ftpEnabled: Boolean,
    rootModeEnabled: Boolean,
    smbConnections: List<SmbConnectionConfig>,
    editMode: Boolean,
    isDimmed: Boolean,
    wigglePhase: Float,
    onScanClick: () -> Unit,
    onOpenLargeFiles: () -> Unit,
    onOpenCleanableFiles: () -> Unit,
    onCategoryClick: (FileCategory) -> Unit,
    onVolumeClick: (StorageVolumeInfo) -> Unit,
    onOpenPath: (String) -> Unit,
    onRecentClick: (FileItem) -> Unit,
    onShowAllRecent: () -> Unit,
    onToggleHidden: (Boolean) -> Unit,
    onToggleFtp: (Boolean) -> Unit,
    onToggleRoot: (Boolean) -> Unit,
    onOpenSmb: (SmbConnectionConfig) -> Unit,
    onEditSmb: (SmbConnectionConfig) -> Unit,
    onAddSmb: () -> Unit,
    onOpenTransfers: () -> Unit,
) {
    when (cardId) {
        DashboardCardId.STORAGE_HERO -> StorageHeroCard(
            volume = primaryVolume,
            categorySummaries = categorySummaries,
            isScanning = isScanning,
            editMode = editMode,
            isDimmed = isDimmed,
            wigglePhase = wigglePhase,
            onScanClick = onScanClick,
            onClick = { primaryVolume?.let(onVolumeClick) },
        )
        DashboardCardId.INSIGHTS -> StorageInsightsCard(
            scanResult = scanResult,
            isScanning = isScanning,
            editMode = editMode,
            isDimmed = isDimmed,
            wigglePhase = wigglePhase,
            onScanClick = onScanClick,
            onOpenLargeFiles = onOpenLargeFiles,
            onOpenCleanableFiles = onOpenCleanableFiles,
        )
        DashboardCardId.CATEGORIES -> CategoriesGridCard(
            summaries = categorySummaries,
            editMode = editMode,
            isDimmed = isDimmed,
            wigglePhase = wigglePhase,
            onCategoryClick = onCategoryClick,
        )
        DashboardCardId.QUICK_TOGGLES -> QuickTogglesCard(
            showHiddenFiles = showHiddenFiles,
            ftpEnabled = ftpEnabled,
            rootModeEnabled = rootModeEnabled,
            editMode = editMode,
            isDimmed = isDimmed,
            wigglePhase = wigglePhase,
            onToggleHidden = onToggleHidden,
            onToggleFtp = onToggleFtp,
            onToggleRoot = onToggleRoot,
        )
        DashboardCardId.VOLUMES -> StorageVolumesCard(
            volumes = volumes,
            rootModeEnabled = rootModeEnabled,
            editMode = editMode,
            isDimmed = isDimmed,
            wigglePhase = wigglePhase,
            onVolumeClick = onVolumeClick,
            onOpenPath = onOpenPath,
        )
        DashboardCardId.TRANSFERS -> TransfersSummaryCard(
            tasks = transferTasks,
            editMode = editMode,
            isDimmed = isDimmed,
            wigglePhase = wigglePhase,
            onClick = onOpenTransfers,
        )
        DashboardCardId.NETWORK_SMB -> NetworkSmbCard(
            connections = smbConnections,
            editMode = editMode,
            isDimmed = isDimmed,
            wigglePhase = wigglePhase,
            onOpenConnection = onOpenSmb,
            onEditConnection = onEditSmb,
            onAddConnection = onAddSmb,
        )
        DashboardCardId.RECENT -> RecentFilesCard(
            files = recentFiles,
            editMode = editMode,
            isDimmed = isDimmed,
            wigglePhase = wigglePhase,
            onFileClick = onRecentClick,
            onShowAll = onShowAllRecent,
        )
    }
}

@Composable
private fun StorageHeroCard(
    volume: StorageVolumeInfo?,
    categorySummaries: List<CategorySummary>,
    isScanning: Boolean,
    editMode: Boolean,
    isDimmed: Boolean,
    wigglePhase: Float,
    onScanClick: () -> Unit,
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val usedSplit = FileFormatters.splitBytes(volume?.usedBytes ?: 0L)
    val totalStr = FileFormatters.formatBytes(volume?.totalBytes ?: 0L)
    val freeStr = FileFormatters.formatBytes(volume?.freeBytes ?: 0L)
    val isLow = volume?.isLowSpace == true

    DashboardCard(
        editMode = editMode,
        isDimmed = isDimmed,
        wigglePhase = wigglePhase,
        clipContent = true,
        onClick = onClick,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // 12-lobed M3 Expressive backdrop glow behind action button
            HeroBackdropLobedShape(
                isActive = isScanning,
                modifier = Modifier
                    .size(AppSizes.dashboardBackdrop)
                    .align(Alignment.CenterEnd)
                    .offset(x = AppSpace.space34, y = AppSpace.space4),
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
            ) {
                DashboardCardHeader(
                    title = volume?.label ?: "内部存储",
                    icon = Icons.Rounded.Storage,
                    leading = {
                        StatusPill(
                            label = when {
                                isScanning -> "扫描中"
                                isLow -> "空间不足"
                                else -> "健康"
                            },
                            isWarning = isLow,
                        )
                    },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
                    ) {
                        FigureText(
                            value = usedSplit.number,
                            unit = "${usedSplit.unit} 已用",
                            valueToken = AppText.DISPLAY,
                            valueColor = if (isLow) AppTheme.status.warning else scheme.onSurface,
                        )
                        Text(
                            text = "共 $totalStr · 剩余 $freeStr",
                            style = DashboardText.label(AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    MorphActionButton(
                        isActive = isScanning,
                        icon = Icons.Rounded.Radar,
                        activeIcon = Icons.Rounded.Stop,
                        contentDescription = if (isScanning) "正在扫描" else "开始扫描",
                        onClick = onScanClick,
                        size = AppSizes.scanButton,
                    )
                }

                // Multi-segment storage proportion bar + compact legend
                val categoryEntries = listOf(
                    FileCategory.IMAGE,
                    FileCategory.VIDEO,
                    FileCategory.AUDIO,
                    FileCategory.DOCUMENT,
                    FileCategory.APK,
                    FileCategory.ARCHIVE,
                ).map { cat ->
                    val bytes = categorySummaries.firstOrNull { it.category == cat }?.totalBytes ?: 0L
                    val color = FileTypeStyle.badgeColorsFor(cat, scheme, AppTheme.isDark, AppTheme.colors.colorStyle).plate
                    cat to ProportionSegment(value = bytes, color = color)
                }
                ProportionBar(segments = categoryEntries.map { it.second })
                val topLegend = categoryEntries.filter { it.second.value > 0L }.sortedByDescending { it.second.value }.take(4)
                if (topLegend.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        topLegend.forEach { (cat, seg) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(AppSpace.space6)
                                        .background(seg.color, AppShapes.Full),
                                )
                                Text(
                                    text = cat.displayName,
                                    style = DashboardText.label(AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageInsightsCard(
    scanResult: StorageScanResult?,
    isScanning: Boolean,
    editMode: Boolean,
    isDimmed: Boolean,
    wigglePhase: Float,
    onScanClick: () -> Unit,
    onOpenLargeFiles: () -> Unit,
    onOpenCleanableFiles: () -> Unit,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val blockShape = AppShapes.block(spacing.viewMode)
    val blockColor = currentSurfaceColor(SurfaceLevel.BLOCK)

    DashboardCard(
        editMode = editMode,
        isDimmed = isDimmed,
        wigglePhase = wigglePhase,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
            DashboardCardHeader(
                title = "存储分析",
                icon = Icons.Rounded.Insights,
                trailing = {
                    Box(
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .background(scheme.primaryContainer.copy(alpha = 0.7f))
                            .clickable(enabled = !isScanning, onClick = onScanClick)
                            .padding(horizontal = AppSpace.space10, vertical = AppSpace.space4),
                    ) {
                        Text(
                            text = if (isScanning) "扫描中…" else if (scanResult == null) "扫描" else "重新扫描",
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onPrimaryContainer,
                        )
                    }
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.space8),
            ) {
                val largeSplit = FileFormatters.splitBytes(scanResult?.largeFilesBytes ?: 0L)
                val cleanSplit = FileFormatters.splitBytes(scanResult?.reclaimableBytes ?: 0L)
                InsightSubBlock(
                    title = "大文件 (>50MB)",
                    number = if (scanResult == null) "—" else largeSplit.number,
                    unit = if (scanResult == null) "" else largeSplit.unit,
                    footer = if (scanResult == null) "点击查看并扫描" else "${scanResult.largeFilesCount} 个文件",
                    shape = blockShape,
                    bgColor = blockColor,
                    onClick = onOpenLargeFiles,
                    modifier = Modifier.weight(1f),
                )
                InsightSubBlock(
                    title = "可清理 / APK",
                    number = if (scanResult == null) "—" else cleanSplit.number,
                    unit = if (scanResult == null) "" else cleanSplit.unit,
                    footer = if (scanResult == null) "点击查看并扫描" else "${scanResult.tempFilesCount + scanResult.apkCount} 项",
                    shape = blockShape,
                    bgColor = blockColor,
                    onClick = onOpenCleanableFiles,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun InsightSubBlock(
    title: String,
    number: String,
    unit: String,
    footer: String,
    shape: androidx.compose.ui.graphics.Shape,
    bgColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = AppSprings.cardPress(),
        label = "insightPressScale",
    )
    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bgColor, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(AppTheme.spacing.smallCardPadding),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(AppSpace.space16),
            )
        }
        FigureText(
            value = number,
            unit = unit.takeIf { it.isNotEmpty() },
            valueToken = AppText.TITLE1,
            unitToken = AppText.FOOTNOTE,
        )
        Text(
            text = footer,
            style = DashboardText.label(AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun CategoriesGridCard(
    summaries: List<CategorySummary>,
    editMode: Boolean,
    isDimmed: Boolean,
    wigglePhase: Float,
    onCategoryClick: (FileCategory) -> Unit,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val displayList = summaries.take(8).ifEmpty {
        FileCategory.browseCategories.take(8).map { CategorySummary(it, 0, 0L) }
    }

    DashboardCard(
        editMode = editMode,
        isDimmed = isDimmed,
        wigglePhase = wigglePhase,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space14)) {
            DashboardCardHeader(
                title = "分类",
                icon = Icons.Rounded.Category,
            )
            displayList.chunked(4).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    rowItems.forEach { summary ->
                        val interactionSource = remember { MutableInteractionSource() }
                        val pressed by interactionSource.collectIsPressedAsState()
                        val tileScale by animateFloatAsState(
                            targetValue = if (pressed) 0.93f else 1f,
                            animationSpec = AppSprings.cardPress(),
                            label = "catTileScale",
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .graphicsLayer {
                                    scaleX = tileScale
                                    scaleY = tileScale
                                }
                                .clip(AppShapes.Md)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                    onClick = { onCategoryClick(summary.category) },
                                )
                                .padding(vertical = AppSpace.space4),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                        ) {
                            FileTypeBadge(
                                category = summary.category,
                                size = spacing.categoryBadgeSize,
                            )
                            Text(
                                text = summary.category.displayName,
                                style = AppText.FOOTNOTE.style(
                                    emphasized = true,
                                    fontFamily = AppTheme.fontFamily,
                                ),
                                color = scheme.onSurface,
                                maxLines = 1,
                            )
                            Text(
                                text = "${summary.count} 项",
                                style = DashboardText.label(AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTogglesCard(
    showHiddenFiles: Boolean,
    ftpEnabled: Boolean,
    rootModeEnabled: Boolean,
    editMode: Boolean,
    isDimmed: Boolean,
    wigglePhase: Float,
    onToggleHidden: (Boolean) -> Unit,
    onToggleFtp: (Boolean) -> Unit,
    onToggleRoot: (Boolean) -> Unit,
) {
    DashboardCard(
        editMode = editMode,
        isDimmed = isDimmed,
        wigglePhase = wigglePhase,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
            DashboardCardHeader(
                title = "快捷开关",
                icon = Icons.Rounded.ToggleOn,
            )
            MorphToggleTile(
                title = "ROOT 完整访问",
                subtitle = if (rootModeEnabled) "已授权 · 可浏览 / 与 /data" else "关闭 · 需要已 Root 设备",
                icon = Icons.Rounded.AdminPanelSettings,
                checked = rootModeEnabled,
                onCheckedChange = onToggleRoot,
            )
            MorphToggleTile(
                title = "显示隐藏文件",
                subtitle = if (showHiddenFiles) "已显示 . 开头的文件" else "已隐藏系统与点文件",
                icon = if (showHiddenFiles) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                checked = showHiddenFiles,
                onCheckedChange = onToggleHidden,
            )
            MorphToggleTile(
                title = "局域网共享",
                subtitle = if (ftpEnabled) "FTP · 等待连接" else "未开启",
                icon = Icons.Rounded.Wifi,
                checked = ftpEnabled,
                onCheckedChange = onToggleFtp,
            )
        }
    }
}

@Composable
private fun StorageVolumesCard(
    volumes: List<StorageVolumeInfo>,
    rootModeEnabled: Boolean,
    editMode: Boolean,
    isDimmed: Boolean,
    wigglePhase: Float,
    onVolumeClick: (StorageVolumeInfo) -> Unit,
    onOpenPath: (String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    DashboardCard(
        editMode = editMode,
        isDimmed = isDimmed,
        wigglePhase = wigglePhase,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space14)) {
            DashboardCardHeader(
                title = "存储设备",
                icon = Icons.Rounded.Storage,
                showChevron = true,
            )
            if (volumes.isEmpty()) {
                Text(
                    text = "未检测到存储卷",
                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
            } else {
                volumes.forEach { vol ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppShapes.Md)
                            .clickable { onVolumeClick(vol) }
                            .padding(vertical = AppSpace.space4),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                            ) {
                                LetterAvatar(text = if (vol.isPrimary) "IN" else "SD", size = AppSpace.space30)
                                Text(
                                    text = vol.label,
                                    style = DashboardText.rowTitle(AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                )
                            }
                            Text(
                                text = "${vol.usedPercent}% 已用",
                                style = DashboardText.label(AppTheme.fontFamily),
                                color = if (vol.isLowSpace) AppTheme.status.warning else scheme.primary,
                            )
                        }
                        WavyMeter(
                            progress = vol.usedFraction,
                            color = if (vol.isLowSpace) AppTheme.status.warning else scheme.primary,
                        )
                        Text(
                            text = "${FileFormatters.formatBytes(vol.usedBytes)} / ${FileFormatters.formatBytes(vol.totalBytes)}",
                            style = DashboardText.label(AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (rootModeEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    listOf("/" to "根目录 /", "/data/data" to "/data/data", "/sdcard/Android/data" to "Android/data").forEach { (p, label) ->
                        Box(
                            modifier = Modifier
                                .clip(AppShapes.Full)
                                .background(AppTheme.status.warningContainer)
                                .clickable { onOpenPath(p) }
                                .padding(horizontal = AppSpace.space10, vertical = AppSpace.space6),
                        ) {
                            Text(
                                text = label,
                                style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = AppTheme.status.onWarningContainer,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NetworkSmbCard(
    connections: List<SmbConnectionConfig>,
    editMode: Boolean,
    isDimmed: Boolean,
    wigglePhase: Float,
    onOpenConnection: (SmbConnectionConfig) -> Unit,
    onEditConnection: (SmbConnectionConfig) -> Unit,
    onAddConnection: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val blockColor = currentSurfaceColor(SurfaceLevel.BLOCK)

    DashboardCard(
        editMode = editMode,
        isDimmed = isDimmed,
        wigglePhase = wigglePhase,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
            DashboardCardHeader(
                title = "远程服务器",
                icon = Icons.Rounded.Dns,
                leading = { if (connections.isNotEmpty()) CountPill(connections.size) },
                trailing = {
                    Row(
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .background(scheme.primaryContainer)
                            .clickable(onClick = onAddConnection)
                            .padding(horizontal = AppSpace.space10, vertical = AppSpace.space4),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(AppSpace.space14))
                        Text(
                            text = "添加",
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onPrimaryContainer,
                        )
                    }
                },
            )
            if (connections.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.Md)
                        .background(blockColor)
                        .clickable(onClick = onAddConnection)
                        .padding(horizontal = AppSpace.space12, vertical = AppSpace.space14),
                ) {
                    Text(
                        text = "添加 SMB / FTP / SFTP / WebDAV 服务器，图片免下载直连滑动预览",
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
            } else {
                connections.forEach { cfg ->
                    val badgeColor = when (cfg.protocol) {
                        RemoteProtocol.SMB -> AppAccents.blue
                        RemoteProtocol.FTP -> AppAccents.green
                        RemoteProtocol.SFTP -> AppAccents.purple
                        RemoteProtocol.WEBDAV -> AppAccents.teal
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppShapes.Md)
                            .background(blockColor)
                            .clickable { onOpenConnection(cfg) }
                            .padding(start = AppSpace.space12, end = AppSpace.space6, top = AppSpace.space8, bottom = AppSpace.space8),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                    ) {
                        LetterAvatar(
                            text = cfg.protocol.shortBadge,
                            size = AppSpace.space34,
                            color = badgeColor,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cfg.displayLabel,
                                style = DashboardText.rowTitle(AppTheme.fontFamily),
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = cfg.endpointSubtitle,
                                style = DashboardText.label(AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = { onEditConnection(cfg) },
                            modifier = Modifier.size(AppSpace.space36),
                        ) {
                            Icon(Icons.Rounded.Edit, "编辑", tint = scheme.onSurfaceVariant, modifier = Modifier.size(AppSpace.space18))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransfersSummaryCard(
    tasks: List<TransferTask>,
    editMode: Boolean,
    isDimmed: Boolean,
    wigglePhase: Float,
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val insetColor = currentSurfaceColor(SurfaceLevel.INSET)
    val shown = tasks.asSequence().filter { it.status == TransferStatus.RUNNING }
        .plus(tasks.asSequence().filter { it.status != TransferStatus.RUNNING }).take(2).toList()

    DashboardCard(
        editMode = editMode,
        isDimmed = isDimmed,
        wigglePhase = wigglePhase,
        onClick = onClick,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
            DashboardCardHeader(
                title = "传输任务",
                icon = Icons.Rounded.SwapVert,
                leading = {
                    val running = tasks.count { it.active }
                    CountPill(if (running > 0) running else tasks.size)
                },
                showChevron = true,
            )
            if (shown.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(insetColor, AppShapes.Md)
                        .padding(horizontal = AppSpace.space12, vertical = AppSpace.space12),
                ) {
                    Text(
                        text = "当前无进行中的复制、移动或解压任务",
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
            } else {
                shown.forEach { task ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(insetColor, AppShapes.Md)
                            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space10),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = task.title,
                                style = DashboardText.rowTitle(AppTheme.fontFamily),
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = when (task.status) {
                                    TransferStatus.QUEUED -> "等待传输"
                                    TransferStatus.RUNNING ->
                                        "${task.progressPercent}% · ${FileFormatters.formatSpeed(task.speedBytesPerSec)}"
                                    TransferStatus.COMPLETED -> "${task.type.label}完成"
                                    TransferStatus.FAILED -> "${task.type.label}失败"
                                    TransferStatus.CANCELLED -> "已取消"
                                },
                                style = DashboardText.label(AppTheme.fontFamily),
                                color = when (task.status) {
                                    TransferStatus.COMPLETED -> AppTheme.status.success
                                    TransferStatus.FAILED -> AppTheme.status.destructive
                                    else -> scheme.onSurfaceVariant
                                },
                            )
                        }
                        if (task.status == TransferStatus.RUNNING) {
                            Text(
                                text = "${FileFormatters.formatBytes(task.bytesProcessed)} / ${FileFormatters.formatBytes(task.totalBytes)}",
                                style = DashboardText.label(AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        WavyMeter(
                            progress = task.progress,
                            amplitudeFraction = if (task.status == TransferStatus.RUNNING) 1f else 0f,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentFilesCard(
    files: List<FileItem>,
    editMode: Boolean,
    isDimmed: Boolean,
    wigglePhase: Float,
    onFileClick: (FileItem) -> Unit,
    onShowAll: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val blockColor = currentSurfaceColor(SurfaceLevel.BLOCK)

    DashboardCard(
        editMode = editMode,
        isDimmed = isDimmed,
        wigglePhase = wigglePhase,
        onClick = onShowAll,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
            DashboardCardHeader(
                title = "最近文件",
                icon = Icons.Rounded.History,
                leading = { CountPill(files.size) },
                showChevron = true,
            )
            if (files.isEmpty()) {
                Text(
                    text = "暂无最近访问的文件",
                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
            } else {
                files.take(4).forEach { file ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppShapes.Md)
                            .background(blockColor)
                            .clickable { onFileClick(file) }
                            .padding(horizontal = AppSpace.space10, vertical = AppSpace.space8),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                    ) {
                        FileThumbnail(
                            item = file,
                            size = AppSpace.space36,
                            shape = AppShapes.Sm,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = file.name,
                                style = DashboardText.rowTitle(AppTheme.fontFamily),
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.MiddleEllipsis,
                            )
                            Text(
                                text = "${FileFormatters.formatBytes(file.sizeBytes)} · ${FileFormatters.formatRelativeDate(file.lastModifiedMs)}",
                                style = DashboardText.label(AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}
