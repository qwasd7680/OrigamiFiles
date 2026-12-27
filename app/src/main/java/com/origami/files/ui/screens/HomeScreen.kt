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
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storage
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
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
import com.origami.files.ui.components.EditModeCardOverlay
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
import com.origami.files.ui.components.TagBadge
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.DashboardCardId
import com.origami.files.ui.theme.DashboardText
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.FileTypeStyle
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.toTabular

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
    val haptic = LocalHapticFeedback.current
    val sideMargin = if (spacing.viewMode.isDesktop) AppSpace.space20 else spacing.mobileSideMargin
    val visibleCards = cardOrder.filterNot {
        it == DashboardCardId.TRANSFERS || (!editMode && it in hiddenCards)
    }
    val primaryVolume = volumes.firstOrNull()
    val rows: List<List<DashboardCardId>> = if (!spacing.viewMode.isDesktop) {
        visibleCards.map(::listOf)
    } else {
        buildList {
            var unpaired: MutableList<DashboardCardId>? = null
            for (id in visibleCards) {
                when {
                    id.fillsRow -> add(listOf(id))
                    unpaired != null -> {
                        unpaired.add(id)
                        unpaired = null
                    }
                    else -> {
                        val pair = mutableListOf(id)
                        unpaired = pair
                        add(pair)
                    }
                }
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
        state = listState,
        contentPadding = PaddingValues(
            start = sideMargin,
            end = sideMargin,
            top = AppSpace.space8,
            bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.cardGap),
    ) {
        item(key = "header") {
            val headerSubtitle = when {
                editMode -> stringResource(R.string.home_edit_subtitle)
                volumes.size > 1 && smbConnections.isNotEmpty() -> {
                    stringResource(R.string.home_subtitle_devices_and_remotes, volumes.size, smbConnections.size)
                }
                volumes.size > 1 -> stringResource(R.string.home_subtitle_devices, volumes.size)
                smbConnections.isNotEmpty() -> stringResource(R.string.home_subtitle_remotes, smbConnections.size)
                else -> null
            }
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
                        style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AnimatedVisibility(
                        visible = headerSubtitle != null,
                        enter = expandVertically(AppSprings.sortableMove()) +
                            fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                        exit = shrinkVertically(tween(AppDurations.SHORT_MS)) +
                            fadeOut(tween(AppDurations.FAST_FADE_MS)),
                    ) {
                        Text(
                            text = headerSubtitle.orEmpty(),
                            style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily).toTabular(),
                            color = if (editMode) scheme.primary else scheme.onSurfaceVariant,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    GlassCircleButton(
                        icon = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.common_search),
                        onClick = onSearchClick,
                    )
                    GlassCircleButton(
                        icon = if (editMode) Icons.Rounded.Done else Icons.Rounded.Edit,
                        contentDescription = stringResource(
                            if (editMode) R.string.common_done else R.string.home_edit_cards,
                        ),
                        onClick = onToggleEditMode,
                        active = editMode,
                    )
                }
            }
        }
        if (!hasAllFilesAccess) {
            item(key = "perm_banner") {
                DashboardCard(onClick = onRequestPermission) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                    ) {
                        StatusPill(label = stringResource(R.string.home_sandbox_mode), isWarning = true)
                        Text(
                            text = stringResource(R.string.home_grant_access_hint),
                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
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
                        val phase = (rowIndex * 2 + colIndex).toFloat()
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (!editMode) {
                                        Modifier.combinedClickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = {},
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onToggleEditMode()
                                            },
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            val dimmed = editMode && isHidden
                            when (cardId) {
                                DashboardCardId.STORAGE_HERO -> StorageHeroCard(
                                    volume = primaryVolume,
                                    categorySummaries = categorySummaries,
                                    isScanning = isScanning,
                                    editMode = editMode,
                                    isDimmed = dimmed,
                                    wigglePhase = phase,
                                    onScanClick = onScanClick,
                                    onClick = { primaryVolume?.let(onVolumeClick) },
                                )
                                DashboardCardId.INSIGHTS -> StorageInsightsCard(
                                    scanResult = scanResult,
                                    isScanning = isScanning,
                                    editMode = editMode,
                                    isDimmed = dimmed,
                                    wigglePhase = phase,
                                    onScanClick = onScanClick,
                                    onOpenLargeFiles = onOpenLargeFiles,
                                    onOpenCleanableFiles = onOpenCleanableFiles,
                                )
                                DashboardCardId.CATEGORIES -> CategoriesGridCard(
                                    summaries = categorySummaries,
                                    editMode = editMode,
                                    isDimmed = dimmed,
                                    wigglePhase = phase,
                                    onCategoryClick = onCategoryClick,
                                )
                                DashboardCardId.QUICK_TOGGLES -> QuickTogglesCard(
                                    showHiddenFiles = showHiddenFiles,
                                    ftpEnabled = ftpEnabled,
                                    rootModeEnabled = rootModeEnabled,
                                    editMode = editMode,
                                    isDimmed = dimmed,
                                    wigglePhase = phase,
                                    onToggleHidden = onToggleHidden,
                                    onToggleFtp = onToggleFtp,
                                    onToggleRoot = onToggleRoot,
                                )
                                DashboardCardId.VOLUMES -> StorageVolumesCard(
                                    volumes = volumes,
                                    rootModeEnabled = rootModeEnabled,
                                    editMode = editMode,
                                    isDimmed = dimmed,
                                    wigglePhase = phase,
                                    onVolumeClick = onVolumeClick,
                                    onOpenPath = onOpenPath,
                                )
                                DashboardCardId.TRANSFERS -> TransfersSummaryCard(
                                    tasks = transferTasks,
                                    editMode = editMode,
                                    isDimmed = dimmed,
                                    wigglePhase = phase,
                                    onClick = onOpenTransfers,
                                )
                                DashboardCardId.NETWORK_SMB -> NetworkSmbCard(
                                    connections = smbConnections,
                                    editMode = editMode,
                                    isDimmed = dimmed,
                                    wigglePhase = phase,
                                    onOpenConnection = onOpenSmb,
                                    onEditConnection = onEditSmb,
                                    onAddConnection = onAddSmb,
                                )
                                DashboardCardId.RECENT -> RecentFilesCard(
                                    files = recentFiles,
                                    editMode = editMode,
                                    isDimmed = dimmed,
                                    wigglePhase = phase,
                                    onFileClick = onRecentClick,
                                    onShowAll = onShowAllRecent,
                                )
                            }
                            androidx.compose.animation.AnimatedVisibility(
                                visible = editMode,
                                enter = scaleIn(AppSprings.dialog()) + fadeIn(tween(AppDurations.SHORT_MS)),
                                exit = scaleOut(tween(AppDurations.OVERLAY_EXIT_MS)) +
                                    fadeOut(tween(AppDurations.FAST_FADE_MS)),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(AppSpace.space10),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                                ) {
                                    EditModeCardOverlay(
                                        onMoveUp = { onMoveCard(cardId, -1) },
                                        onMoveDown = { onMoveCard(cardId, 1) },
                                        onRemove = null,
                                    )
                                    IconButton(
                                        onClick = { onToggleCardVisibility(cardId) },
                                        modifier = Modifier
                                            .size(AppSpace.space34)
                                            .background(currentSurfaceColor(SurfaceLevel.BLOCK), AppShapes.Full),
                                    ) {
                                        Icon(
                                            imageVector = if (isHidden) {
                                                Icons.Rounded.VisibilityOff
                                            } else {
                                                Icons.Rounded.Visibility
                                            },
                                            contentDescription = stringResource(
                                                if (isHidden) R.string.common_show else R.string.common_hide,
                                            ),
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
    val isLow = volume?.isLowSpace == true
    val nonZero = categorySummaries
        .filter { it.totalBytes > 0L && it.category != FileCategory.FOLDER && it.category != FileCategory.OTHER }
        .sortedByDescending { it.totalBytes }
    val otherBytes = categorySummaries.firstOrNull { it.category == FileCategory.OTHER }?.totalBytes ?: 0L
    val totalCatBytes = nonZero.sumOf { it.totalBytes } + otherBytes
    val major = if (totalCatBytes > 0L) {
        nonZero.filter { it.totalBytes * 100L >= totalCatBytes }.take(4)
    } else {
        emptyList()
    }
    val majorSet = major.mapTo(mutableSetOf()) { it.category }
    val mergedOther = otherBytes + nonZero.filterNot { it.category in majorSet }.sumOf { it.totalBytes }
    val barEntries = buildList {
        major.forEach { summary ->
            val plateColor = FileTypeStyle.badgeColorsFor(
                category = summary.category,
                colorScheme = scheme,
                isDark = AppTheme.isDark,
                style = AppTheme.colors.colorStyle,
            ).plate
            add(summary.category to ProportionSegment(value = summary.totalBytes, color = plateColor))
        }
        if (mergedOther > 0L) {
            val otherColor = FileTypeStyle.badgeColorsFor(
                category = FileCategory.OTHER,
                colorScheme = scheme,
                isDark = AppTheme.isDark,
                style = AppTheme.colors.colorStyle,
            ).plate
            add(FileCategory.OTHER to ProportionSegment(value = mergedOther, color = otherColor))
        }
    }

    DashboardCard(
        editMode = editMode,
        isDimmed = isDimmed,
        wigglePhase = wigglePhase,
        clipContent = true,
        onClick = onClick,
    ) {
        Box(Modifier.fillMaxWidth()) {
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
                    title = volume?.label ?: stringResource(R.string.common_internal_storage),
                    icon = Icons.Rounded.Storage,
                    leading = {
                        StatusPill(
                            label = stringResource(
                                when {
                                    isScanning -> R.string.home_status_scanning
                                    isLow -> R.string.home_status_low
                                    else -> R.string.home_status_healthy
                                },
                            ),
                            isWarning = isLow,
                            isPulsing = isScanning,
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
                            unit = stringResource(R.string.home_unit_used, usedSplit.unit),
                            valueToken = AppText.DISPLAY,
                            valueColor = if (isLow) AppTheme.status.warning else scheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                R.string.home_total_free,
                                FileFormatters.formatBytes(volume?.totalBytes ?: 0L),
                                FileFormatters.formatBytes(volume?.freeBytes ?: 0L),
                            ),
                            style = DashboardText.label(AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    MorphActionButton(
                        isActive = isScanning,
                        icon = Icons.Rounded.Radar,
                        activeIcon = Icons.Rounded.Stop,
                        contentDescription = stringResource(
                            if (isScanning) R.string.home_scan_scanning_cd else R.string.home_scan_start_cd,
                        ),
                        onClick = onScanClick,
                        size = AppSizes.scanButton,
                    )
                }
                ProportionBar(segments = barEntries.map { it.second })
                if (barEntries.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        barEntries.forEach { (cat, seg) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                            ) {
                                Box(Modifier.size(AppSpace.space6).background(seg.color, AppShapes.Full))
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
    val scheme = AppTheme.colorScheme
    val largeSplit = FileFormatters.splitBytes(scanResult?.largeFilesBytes ?: 0L)
    val cleanSplit = FileFormatters.splitBytes(scanResult?.reclaimableBytes ?: 0L)
    DashboardCard(editMode = editMode, isDimmed = isDimmed, wigglePhase = wigglePhase) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
            DashboardCardHeader(
                title = stringResource(R.string.card_insights),
                icon = Icons.Rounded.Insights,
                trailing = {
                    Box(
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .background(scheme.secondaryContainer)
                            .clickable(enabled = !isScanning, onClick = onScanClick)
                            .padding(horizontal = AppSpace.space10, vertical = AppSpace.space4),
                    ) {
                        Text(
                            text = stringResource(
                                when {
                                    isScanning -> R.string.home_scan_btn_scanning
                                    scanResult == null -> R.string.home_scan_btn_scan
                                    else -> R.string.home_scan_btn_rescan
                                },
                            ),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSecondaryContainer,
                        )
                    }
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppTheme.spacing.space8),
            ) {
                InsightSubBlock(
                    title = stringResource(R.string.home_insight_large_title),
                    number = if (scanResult == null) "—" else largeSplit.number,
                    unit = if (scanResult == null) "" else largeSplit.unit,
                    footer = if (scanResult == null) {
                        stringResource(R.string.home_not_scanned_large)
                    } else {
                        stringResource(R.string.home_files_count_large, scanResult.largeFilesCount)
                    },
                    onClick = onOpenLargeFiles,
                    modifier = Modifier.weight(1f),
                )
                InsightSubBlock(
                    title = stringResource(R.string.home_cleanable_apk),
                    number = if (scanResult == null) "—" else cleanSplit.number,
                    unit = if (scanResult == null) "" else cleanSplit.unit,
                    footer = if (scanResult == null) {
                        stringResource(R.string.home_not_scanned)
                    } else {
                        stringResource(R.string.common_items_count, scanResult.tempFilesCount + scanResult.apkCount)
                    },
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
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = AppSprings.cardPress(),
        label = "insightScale",
    )
    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(AppShapes.Md)
            .background(currentSurfaceColor(SurfaceLevel.BLOCK), AppShapes.Md)
            .clickable(interactionSource = src, indication = null, onClick = onClick)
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
            unit = unit.takeIf(String::isNotEmpty),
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
    val scheme = AppTheme.colorScheme
    val list = summaries.take(8).ifEmpty {
        FileCategory.browseCategories.take(8).map {
            CategorySummary(category = it, count = 0, totalBytes = 0L)
        }
    }
    DashboardCard(editMode = editMode, isDimmed = isDimmed, wigglePhase = wigglePhase) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space14)) {
            DashboardCardHeader(
                title = stringResource(R.string.nav_categories),
                icon = Icons.Rounded.Category,
            )
            list.chunked(4).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    rowItems.forEach { summary ->
                        val src = remember { MutableInteractionSource() }
                        val pressed by src.collectIsPressedAsState()
                        val sc by animateFloatAsState(
                            targetValue = if (pressed) 0.93f else 1f,
                            animationSpec = AppSprings.cardPress(),
                            label = "catScale",
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .graphicsLayer {
                                    scaleX = sc
                                    scaleY = sc
                                }
                                .clip(AppShapes.Md)
                                .clickable(interactionSource = src, indication = null) {
                                    onCategoryClick(summary.category)
                                }
                                .padding(vertical = AppSpace.space4),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                        ) {
                            FileTypeBadge(
                                category = summary.category,
                                size = AppTheme.spacing.categoryBadgeSize,
                            )
                            Text(
                                text = summary.category.displayName,
                                style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                                maxLines = 1,
                            )
                            Text(
                                text = stringResource(R.string.common_items_count, summary.count),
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
    DashboardCard(editMode = editMode, isDimmed = isDimmed, wigglePhase = wigglePhase) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
            DashboardCardHeader(
                title = stringResource(R.string.card_quick_toggles),
                icon = Icons.Rounded.ToggleOn,
            )
            MorphToggleTile(
                title = stringResource(R.string.home_toggle_root_title),
                subtitle = stringResource(
                    if (rootModeEnabled) R.string.home_toggle_root_on else R.string.home_toggle_root_off,
                ),
                icon = Icons.Rounded.AdminPanelSettings,
                checked = rootModeEnabled,
                onCheckedChange = onToggleRoot,
            )
            MorphToggleTile(
                title = stringResource(R.string.home_toggle_hidden_title),
                subtitle = stringResource(
                    if (showHiddenFiles) R.string.home_toggle_hidden_on else R.string.home_toggle_hidden_off,
                ),
                icon = if (showHiddenFiles) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                checked = showHiddenFiles,
                onCheckedChange = onToggleHidden,
            )
            MorphToggleTile(
                title = stringResource(R.string.home_toggle_lan_title),
                subtitle = stringResource(
                    if (ftpEnabled) R.string.home_toggle_lan_on else R.string.home_toggle_lan_off,
                ),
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
    DashboardCard(editMode = editMode, isDimmed = isDimmed, wigglePhase = wigglePhase) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space14)) {
            DashboardCardHeader(
                title = stringResource(R.string.card_volumes),
                icon = Icons.Rounded.Storage,
                showChevron = true,
            )
            if (volumes.isEmpty()) {
                Text(
                    text = stringResource(R.string.home_no_volumes),
                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
            } else {
                volumes.forEach { vol ->
                    val accentColor = if (vol.isLowSpace) AppTheme.status.warning else scheme.primary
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
                                text = stringResource(R.string.home_percent_used, vol.usedPercent),
                                style = DashboardText.label(AppTheme.fontFamily),
                                color = accentColor,
                            )
                        }
                        WavyMeter(progress = vol.usedFraction, color = accentColor)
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
                    val shortcuts = listOf(
                        "/" to stringResource(R.string.common_root_dir),
                        "/data/data" to "/data/data",
                        "/sdcard/Android/data" to "Android/data",
                    )
                    shortcuts.forEach { (path, label) ->
                        TagBadge(
                            text = label,
                            modifier = Modifier.clickable { onOpenPath(path) },
                            containerColor = AppTheme.status.warningContainer,
                            contentColor = AppTheme.status.onWarningContainer,
                        )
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
    DashboardCard(editMode = editMode, isDimmed = isDimmed, wigglePhase = wigglePhase) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
            DashboardCardHeader(
                title = stringResource(R.string.home_remote_servers),
                icon = Icons.Rounded.Dns,
                leading = { if (connections.isNotEmpty()) CountPill(connections.size) },
                trailing = {
                    Row(
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .background(scheme.secondaryContainer)
                            .clickable(onClick = onAddConnection)
                            .padding(horizontal = AppSpace.space10, vertical = AppSpace.space4),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = scheme.onSecondaryContainer,
                            modifier = Modifier.size(AppSpace.space14),
                        )
                        Text(
                            text = stringResource(R.string.common_add),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSecondaryContainer,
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
                        text = stringResource(R.string.home_remote_empty),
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
                            .padding(
                                start = AppSpace.space12,
                                end = AppSpace.space6,
                                top = AppSpace.space8,
                                bottom = AppSpace.space8,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                    ) {
                        LetterAvatar(
                            text = cfg.protocol.shortBadge,
                            size = AppSpace.space34,
                            color = badgeColor,
                        )
                        Column(Modifier.weight(1f)) {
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
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = stringResource(R.string.common_edit),
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(AppSpace.space18),
                            )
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
    val running = tasks.filter { it.status == TransferStatus.RUNNING }
    val others = tasks.filter { it.status != TransferStatus.RUNNING }
    val shown = (running + others).take(2)
    DashboardCard(editMode = editMode, isDimmed = isDimmed, wigglePhase = wigglePhase, onClick = onClick) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
            DashboardCardHeader(
                title = stringResource(R.string.card_transfers),
                icon = Icons.Rounded.SwapVert,
                leading = { CountPill(tasks.count { it.active }.takeIf { it > 0 } ?: tasks.size) },
                showChevron = true,
            )
            if (shown.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(insetColor, AppShapes.Md)
                        .padding(AppSpace.space12),
                ) {
                    Text(
                        text = stringResource(R.string.home_no_active_transfers),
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
                                    TransferStatus.QUEUED -> stringResource(R.string.home_transfer_queued)
                                    TransferStatus.RUNNING -> {
                                        "${task.progressPercent}% · ${FileFormatters.formatSpeed(task.speedBytesPerSec)}"
                                    }
                                    TransferStatus.COMPLETED -> {
                                        stringResource(R.string.home_transfer_completed, task.type.label)
                                    }
                                    TransferStatus.FAILED -> {
                                        stringResource(R.string.home_transfer_failed, task.type.label)
                                    }
                                    TransferStatus.CANCELLED -> stringResource(R.string.home_transfer_cancelled)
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
                            val processed = FileFormatters.formatBytes(task.bytesProcessed)
                            val total = FileFormatters.formatBytes(task.totalBytes)
                            Text(
                                text = "$processed / $total",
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
    DashboardCard(editMode = editMode, isDimmed = isDimmed, wigglePhase = wigglePhase, onClick = onShowAll) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
            DashboardCardHeader(
                title = stringResource(R.string.card_recent),
                icon = Icons.Rounded.History,
                leading = { CountPill(files.size) },
                showChevron = true,
            )
            if (files.isEmpty()) {
                Text(
                    text = stringResource(R.string.home_no_recent),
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
                            shape = AppShapes.badge(AppSpace.space36),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = file.name,
                                style = DashboardText.rowTitle(AppTheme.fontFamily),
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.MiddleEllipsis,
                            )
                            val sizeText = FileFormatters.formatBytes(file.sizeBytes)
                            val dateText = FileFormatters.formatRelativeDate(file.lastModifiedMs)
                            Text(
                                text = "$sizeText · $dateText",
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
