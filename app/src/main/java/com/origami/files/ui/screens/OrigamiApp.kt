package com.origami.files.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.origami.files.data.ClipboardMode
import com.origami.files.data.FileFormatters
import com.origami.files.data.StorageInsightKind
import com.origami.files.data.TransferStatus
import com.origami.files.ui.components.AppDestination
import com.origami.files.ui.components.BannerHost
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.LocalHazeState
import com.origami.files.ui.components.OrigamiBottomNav
import com.origami.files.ui.components.OrigamiNavRail
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.screens.preview.ApkPreviewSheet
import com.origami.files.ui.screens.preview.CodeTextPreviewScreen
import com.origami.files.ui.screens.preview.ImagePreviewScreen
import com.origami.files.ui.screens.preview.MediaPreviewScreen
import com.origami.files.ui.screens.preview.PdfPreviewScreen
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.TabAnimation
import com.origami.files.ui.theme.currentSurfaceColor
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private enum class SettingsSubPage {
    NONE,
    APPEARANCE,
    ABOUT,
}

@Composable
fun OrigamiApp(
    viewModel: MainViewModel,
    onRequestStoragePermission: () -> Unit,
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val destination by viewModel.currentDestination.collectAsStateWithLifecycle()
    val volumes by viewModel.volumes.collectAsStateWithLifecycle()
    val hasAccess by viewModel.hasAllFilesAccess.collectAsStateWithLifecycle()
    val summaries by viewModel.categorySummaries.collectAsStateWithLifecycle()
    val recentFiles by viewModel.recentFiles.collectAsStateWithLifecycle()
    val transferTasks by viewModel.transferTasks.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val isDeleting by viewModel.isDeleting.collectAsStateWithLifecycle()
    val scanResult by viewModel.scanResult.collectAsStateWithLifecycle()
    val editMode by viewModel.homeEditMode.collectAsStateWithLifecycle()
    val browser by viewModel.browser.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val categoryQuery by viewModel.categorySearchQuery.collectAsStateWithLifecycle()
    val categoryFiles by viewModel.categoryFiles.collectAsStateWithLifecycle()
    val categoryLoading by viewModel.categoryLoading.collectAsStateWithLifecycle()
    val clipboard by viewModel.clipboard.collectAsStateWithLifecycle()
    val detailItem by viewModel.detailItem.collectAsStateWithLifecycle()
    val detailMd5 by viewModel.detailMd5.collectAsStateWithLifecycle()
    val detailMd5Loading by viewModel.detailMd5Loading.collectAsStateWithLifecycle()
    val detailExif by viewModel.detailExif.collectAsStateWithLifecycle()
    val detailMediaMeta by viewModel.detailMediaMeta.collectAsStateWithLifecycle()
    val showTransfers by viewModel.showTransferSheet.collectAsStateWithLifecycle()
    val activeInsightKind by viewModel.activeInsightKind.collectAsStateWithLifecycle()
    val showAppearance by viewModel.showAppearanceScreen.collectAsStateWithLifecycle()
    val showAbout by viewModel.showAboutScreen.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val settingsSubPage = when {
        showAppearance -> SettingsSubPage.APPEARANCE
        showAbout -> SettingsSubPage.ABOUT
        else -> SettingsSubPage.NONE
    }
    val editingSmb by viewModel.editingSmbSheet.collectAsStateWithLifecycle()
    val activePreview by viewModel.activePreview.collectAsStateWithLifecycle()
    val banners by viewModel.banners.collectAsStateWithLifecycle()

    OrigamiTheme(settings = prefs.themeSettings) {
        val spacing = AppTheme.spacing
        val isWide = spacing.viewMode.isDesktop
        val hazeState = rememberHazeState()
        val pageBg = currentSurfaceColor(SurfaceLevel.PAGE)
        val bottomInset = if (isWide) 16.dp else spacing.navBarHeight + spacing.navBarBottomPadding + 20.dp
        val contentBottomPadding = PaddingValues(bottom = bottomInset)
        val rootPath = viewModel.storageRepository.primaryRootPath()

        // Hoist per-tab scroll states so switching tabs preserves scroll position instantly
        val homeListState = rememberLazyListState()
        val browserListState = rememberLazyListState()
        val browserGridState = rememberLazyGridState()
        val categoriesListState = rememberLazyListState()
        val settingsListState = rememberLazyListState()

        BackHandler(
            enabled = activePreview != null || editingSmb.first || showAppearance || showAbout || destination != AppDestination.HOME || editMode,
        ) {
            when {
                activePreview != null -> viewModel.closePreview()
                editingSmb.first -> viewModel.closeSmbSheet()
                showAppearance -> viewModel.closeAppearanceScreen()
                showAbout -> viewModel.closeAboutScreen()
                destination == AppDestination.FILES -> viewModel.navigateUpOrHome()
                destination == AppDestination.CATEGORIES -> viewModel.navigateTo(AppDestination.HOME)
                destination == AppDestination.SETTINGS -> viewModel.navigateTo(AppDestination.HOME)
                destination == AppDestination.HOME && editMode -> viewModel.toggleHomeEditMode()
            }
        }

        CompositionLocalProvider(LocalHazeState provides hazeState) {
            // Opaque page background on the root guarantees window theme NEVER flashes through transitions
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(pageBg),
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    if (isWide && activePreview == null) {
                        OrigamiNavRail(
                            current = destination,
                            onSelect = viewModel::navigateTo,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .background(pageBg)
                            .hazeSource(hazeState),
                    ) {
                        AnimatedContent(
                            targetState = destination to settingsSubPage,
                            transitionSpec = {
                                if (prefs.themeSettings.tabAnimation == TabAnimation.FADE) {
                                    fadeIn(tween(140, easing = AppEasing.easeInOut)) togetherWith
                                        fadeOut(tween(110, easing = AppEasing.easeInOut))
                                } else {
                                    val forward = targetState.first.ordinal > initialState.first.ordinal ||
                                        (targetState.first == initialState.first && targetState.second != SettingsSubPage.NONE && initialState.second == SettingsSubPage.NONE)
                                    (slideInHorizontally(tween(180, easing = AppEasing.emphasizedDecelerate)) { if (forward) it / 12 else -it / 12 } + fadeIn(tween(160))) togetherWith
                                        (slideOutHorizontally(tween(150, easing = AppEasing.standardAccelerate)) { if (forward) -it / 16 else it / 16 } + fadeOut(tween(120)))
                                }
                            },
                            label = "mainContent",
                        ) { (dest, subPage) ->
                            when {
                                dest == AppDestination.SETTINGS && subPage == SettingsSubPage.APPEARANCE -> AppearanceScreen(
                                    settings = prefs.themeSettings,
                                    onUpdateTheme = viewModel::updateTheme,
                                    onBack = viewModel::closeAppearanceScreen,
                                    bottomPadding = contentBottomPadding,
                                )
                                dest == AppDestination.SETTINGS && subPage == SettingsSubPage.ABOUT -> AboutScreen(
                                    updateState = updateState,
                                    onBack = viewModel::closeAboutScreen,
                                    onCheckUpdate = { viewModel.checkForUpdates(openAboutIfAvailable = false) },
                                    onDownloadUpdate = viewModel::downloadAndInstallUpdate,
                                    onCancelDownload = viewModel::cancelUpdateDownload,
                                    onInstallUpdate = viewModel::installDownloadedUpdate,
                                    onOpenUrl = viewModel::openExternalUrl,
                                    onCopyText = viewModel::copyTextToSystemClipboard,
                                    bottomPadding = contentBottomPadding,
                                )
                                dest == AppDestination.HOME -> HomeScreen(
                                    volumes = volumes,
                                    categorySummaries = summaries,
                                    recentFiles = recentFiles,
                                    transferTasks = transferTasks,
                                    scanResult = scanResult,
                                    isScanning = isScanning,
                                    showHiddenFiles = prefs.showHiddenFiles,
                                    ftpEnabled = prefs.ftpQuickToggle,
                                    rootModeEnabled = prefs.rootModeEnabled,
                                    smbConnections = prefs.smbConnections,
                                    cardOrder = prefs.dashboardOrder,
                                    hiddenCards = prefs.hiddenCards,
                                    editMode = editMode,
                                    onToggleEditMode = viewModel::toggleHomeEditMode,
                                    onMoveCard = viewModel::moveDashboardCard,
                                    onToggleCardVisibility = viewModel::toggleCardVisibility,
                                    onSearchClick = { viewModel.openCategory(null) },
                                    onScanClick = viewModel::triggerStorageScan,
                                    onOpenLargeFiles = { viewModel.openStorageInsight(StorageInsightKind.LARGE_FILES) },
                                    onOpenCleanableFiles = { viewModel.openStorageInsight(StorageInsightKind.CLEANABLE) },
                                    onCategoryClick = { viewModel.openCategory(it) },
                                    onVolumeClick = { viewModel.openDirectory(it.rootPath, fromHome = true) },
                                    onOpenPath = { path -> viewModel.openDirectory(path, fromHome = true) },
                                    onRecentClick = { viewModel.openFileItem(it, recentFiles) },
                                    onShowAllRecent = { viewModel.openCategory(null) },
                                    onToggleHidden = viewModel::setShowHiddenFiles,
                                    onToggleFtp = viewModel::setFtpQuickToggle,
                                    onToggleRoot = viewModel::setRootModeEnabled,
                                    onOpenSmb = { cfg -> viewModel.openSmbConnection(cfg, "", fromHome = true) },
                                    onEditSmb = viewModel::openEditSmbSheet,
                                    onAddSmb = viewModel::openAddSmbSheet,
                                    onOpenTransfers = viewModel::openTransferSheet,
                                    hasAllFilesAccess = hasAccess,
                                    onRequestPermission = onRequestStoragePermission,
                                    bottomPadding = contentBottomPadding,
                                    listState = homeListState,
                                )
                                dest == AppDestination.FILES -> BrowserScreen(
                                    state = browser,
                                    rootPath = rootPath,
                                    rootModeEnabled = prefs.rootModeEnabled,
                                    smbConnections = prefs.smbConnections,
                                    gridView = prefs.gridViewEnabled,
                                    sortField = prefs.sortField,
                                    sortAscending = prefs.sortAscending,
                                    clipboard = clipboard,
                                    onNavigateUp = { viewModel.navigateUpOrHome() },
                                    onOpenDirectory = { path -> viewModel.openDirectory(path) },
                                    onSwitchSourceDirectory = { path -> viewModel.openDirectory(path, asSourceRoot = true) },
                                    onOpenZipEntry = viewModel::openZipArchive,
                                    onOpenSmb = viewModel::openSmbConnection,
                                    onEditSmb = viewModel::openEditSmbSheet,
                                    onAddSmb = viewModel::openAddSmbSheet,
                                    onRefresh = viewModel::refreshBrowser,
                                    onToggleGridView = viewModel::toggleGridView,
                                    onSetSort = viewModel::setSort,
                                    onSearchActiveChange = viewModel::setBrowserSearchActive,
                                    onSearchQueryChange = viewModel::setBrowserSearchQuery,
                                    onOpenItem = viewModel::openFileItem,
                                    onToggleSelect = viewModel::toggleSelection,
                                    onSelectAll = viewModel::selectAll,
                                    onClearSelection = viewModel::clearSelection,
                                    onShowDetails = viewModel::showDetails,
                                    onCreateFolder = viewModel::createFolder,
                                    onCreateTextFile = viewModel::createTextFile,
                                    onRenameItem = viewModel::renameItem,
                                    onDownloadSmbItem = viewModel::downloadSmbFile,
                                    onCopySelected = { viewModel.copyToClipboard(it, ClipboardMode.COPY) },
                                    onMoveSelected = { viewModel.copyToClipboard(it, ClipboardMode.MOVE) },
                                    onShareSelected = viewModel::sharePaths,
                                    onCompressSelected = viewModel::compressPaths,
                                    onDeleteSelected = viewModel::deletePaths,
                                    onPasteHere = viewModel::pasteClipboardHere,
                                    onClearClipboard = viewModel::clearClipboard,
                                    onExtractZipHere = viewModel::extractActiveZipHere,
                                    bottomPadding = contentBottomPadding,
                                    listState = browserListState,
                                    gridState = browserGridState,
                                )
                                dest == AppDestination.CATEGORIES -> CategoriesScreen(
                                    selectedCategory = selectedCategory,
                                    searchQuery = categoryQuery,
                                    files = categoryFiles,
                                    isLoading = categoryLoading,
                                    gridView = prefs.gridViewEnabled,
                                    sortField = prefs.sortField,
                                    sortAscending = prefs.sortAscending,
                                    onSelectCategory = viewModel::openCategory,
                                    onSearchQueryChange = viewModel::setCategorySearchQuery,
                                    onToggleGridView = viewModel::toggleGridView,
                                    onSetSort = viewModel::setSort,
                                    onOpenItem = viewModel::openFileItem,
                                    onShowDetails = viewModel::showDetails,
                                    bottomPadding = contentBottomPadding,
                                    listState = categoriesListState,
                                )
                                dest == AppDestination.SETTINGS -> SettingsScreen(
                                    preferences = prefs,
                                    hasAllFilesAccess = hasAccess,
                                    updateState = updateState,
                                    onOpenAppearance = viewModel::openAppearanceScreen,
                                    onToggleShowHidden = viewModel::setShowHiddenFiles,
                                    onToggleGridView = viewModel::toggleGridView,
                                    onToggleSmartNumericSort = viewModel::setSmartNumericSort,
                                    onToggleRootMode = viewModel::setRootModeEnabled,
                                    onAddSmb = viewModel::openAddSmbSheet,
                                    onRequestStoragePermission = onRequestStoragePermission,
                                    onOpenTransfers = viewModel::openTransferSheet,
                                    onOpenAbout = viewModel::openAboutScreen,
                                    onCheckUpdate = { viewModel.checkForUpdates(openAboutIfAvailable = true) },
                                    bottomPadding = contentBottomPadding,
                                    listState = settingsListState,
                                )
                            }
                        }
                    }
                }

                // Global Floating Live Transfer Progress Pill
                val activeTransfer = transferTasks.firstOrNull { it.status == TransferStatus.RUNNING }
                AnimatedVisibility(
                    visible = activeTransfer != null && !showTransfers && activePreview == null && !editingSmb.first,
                    enter = slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(180)),
                    exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(140)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(
                            horizontal = 20.dp,
                            vertical = if (isWide) 18.dp else spacing.navBarHeight + spacing.navBarBottomPadding + 12.dp,
                        ),
                ) {
                    activeTransfer?.let { task ->
                        GlassSurface(
                            shape = AppShapes.Xl,
                            preset = GlassPreset.PILL,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.openTransferSheet() },
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${task.type.label} · ${task.title}",
                                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = AppTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.MiddleEllipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "${task.progressPercent}% · ${FileFormatters.formatSpeed(task.speedBytesPerSec)}",
                                        style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = AppTheme.colorScheme.primary,
                                        maxLines = 1,
                                    )
                                }
                                WavyMeter(
                                    progress = task.progress,
                                    amplitudeFraction = 0.8f,
                                )
                            }
                        }
                    }
                }

                // Bottom Floating/Docked Nav (hidden during multi-select, fullscreen preview, or remote server editor)
                AnimatedVisibility(
                    visible = !isWide && activePreview == null && !editingSmb.first && !(destination == AppDestination.FILES && browser.inSelectionMode),
                    enter = slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(180)),
                    exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(140)),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    OrigamiBottomNav(
                        current = destination,
                        onSelect = viewModel::navigateTo,
                    )
                }

                // Fullscreen Multi-Format Preview Overlays
                val fullscreenPreview = activePreview?.takeUnless { it is PreviewRequest.Apk }
                AnimatedContent(
                    targetState = fullscreenPreview,
                    transitionSpec = {
                        (fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.96f)) togetherWith
                            (fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.98f))
                    },
                    label = "fullscreenPreview",
                ) { preview ->
                    when (preview) {
                        is PreviewRequest.Image -> ImagePreviewScreen(
                            items = preview.items,
                            initialIndex = preview.initialIndex,
                            onClose = viewModel::closePreview,
                            onShare = { viewModel.sharePaths(listOf(it.path)) },
                            onDownloadSmb = viewModel::downloadSmbFile,
                            onShowDetails = viewModel::showDetails,
                        )
                        is PreviewRequest.Media -> MediaPreviewScreen(
                            item = preview.item,
                            smbRepository = viewModel.smbRepository,
                            ftpSftpRepository = viewModel.ftpSftpRepository,
                            onClose = viewModel::closePreview,
                            onOpenExternal = {
                                if (preview.item.isRemoteSmb) {
                                    viewModel.closePreview()
                                    viewModel.openRemoteViaTempCache(preview.item, forceExternal = true)
                                } else {
                                    viewModel.storageRepository.openWithExternalApp(preview.item.path)
                                }
                            },
                        )
                        is PreviewRequest.Pdf -> PdfPreviewScreen(
                            item = preview.item,
                            onClose = viewModel::closePreview,
                        )
                        is PreviewRequest.TextCode -> CodeTextPreviewScreen(
                            item = preview.item,
                            smbRepository = viewModel.smbRepository,
                            ftpSftpRepository = viewModel.ftpSftpRepository,
                            rootRepository = viewModel.rootRepository,
                            onSaved = { viewModel.showBanner(it) },
                            onClose = viewModel::closePreview,
                        )
                        else -> {}
                    }
                }

                // APK Preview Sheet rendered directly as ModalBottomSheet
                (activePreview as? PreviewRequest.Apk)?.let { apkPreview ->
                    ApkPreviewSheet(
                        item = apkPreview.item,
                        metadata = apkPreview.metadata,
                        onInstall = { viewModel.storageRepository.installApk(apkPreview.item.path) },
                        onDismiss = viewModel::closePreview,
                    )
                }

                // File Details Snap Sheet
                detailItem?.let { item ->
                    FileDetailSheet(
                        item = item,
                        isFavorite = item.path in prefs.favorites,
                        md5Hash = detailMd5,
                        md5Loading = detailMd5Loading,
                        exif = detailExif,
                        mediaMeta = detailMediaMeta,
                        onOpen = { viewModel.openFileItem(item) },
                        onShare = { viewModel.sharePaths(listOf(item.path)) },
                        onDownloadSmb = if (item.isRemoteSmb && !item.isDirectory) {
                            { viewModel.downloadSmbFile(item) }
                        } else null,
                        onToggleFavorite = { viewModel.toggleFavorite(item.path) },
                        onRename = { viewModel.renameItem(item, it) },
                        onDelete = { viewModel.deletePaths(listOf(item.path)) },
                        onExtractZip = { viewModel.extractZipItem(item) },
                        onComputeMd5 = viewModel::computeDetailMd5,
                        onCopyPath = { viewModel.copyTextToSystemClipboard("路径", item.path) },
                        onDismiss = viewModel::dismissDetails,
                    )
                }

                // Transfer Tasks Sheet
                if (showTransfers) {
                    TransferSheet(
                        tasks = transferTasks,
                        onCancelTask = viewModel.transferManager::cancelTask,
                        onClearFinished = viewModel.transferManager::clearFinished,
                        onDismiss = viewModel::closeTransferSheet,
                    )
                }

                // Storage Insights Sheet (Large Files / Cleanable & APK)
                activeInsightKind?.let { kind ->
                    val insightItems = when (kind) {
                        StorageInsightKind.LARGE_FILES -> scanResult?.largeFiles.orEmpty()
                        StorageInsightKind.CLEANABLE -> scanResult?.cleanableFiles.orEmpty()
                    }
                    StorageInsightSheet(
                        kind = kind,
                        items = insightItems,
                        isScanning = isScanning,
                        isDeleting = isDeleting,
                        rootPath = rootPath,
                        onRescan = viewModel::triggerStorageScan,
                        onOpenItem = viewModel::openFileItem,
                        onShowDetails = viewModel::showDetails,
                        onDeletePaths = viewModel::deletePaths,
                        onDismiss = viewModel::closeStorageInsight,
                    )
                }

                // Remote Server Add / Edit Full-Screen Page (zero sheet drag-scroll conflict)
                AnimatedVisibility(
                    visible = editingSmb.first,
                    enter = slideInVertically(AppSprings.openContainer()) { it / 6 } + fadeIn(tween(180)),
                    exit = slideOutVertically(tween(180)) { it / 6 } + fadeOut(tween(140)),
                ) {
                    SmbConnectionSheet(
                        initial = editingSmb.second,
                        onTest = viewModel::testSmbConnection,
                        onSave = { cfg, openNow -> viewModel.saveSmbConnection(cfg, openNow) },
                        onDelete = editingSmb.second?.let { { id -> viewModel.deleteSmbConnection(id) } },
                        onDismiss = viewModel::closeSmbSheet,
                    )
                }

                // Top Glass Notification Banners
                BannerHost(
                    banners = banners,
                    onDismiss = viewModel::dismissBanner,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }
}
