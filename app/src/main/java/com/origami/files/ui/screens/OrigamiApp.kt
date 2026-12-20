package com.origami.files.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.origami.files.data.ClipboardMode
import com.origami.files.ui.components.AppDestination
import com.origami.files.ui.components.BannerHost
import com.origami.files.ui.components.LocalHazeState
import com.origami.files.ui.components.OrigamiBottomNav
import com.origami.files.ui.components.OrigamiNavRail
import com.origami.files.ui.screens.preview.ApkPreviewSheet
import com.origami.files.ui.screens.preview.CodeTextPreviewScreen
import com.origami.files.ui.screens.preview.ImagePreviewScreen
import com.origami.files.ui.screens.preview.MediaPreviewScreen
import com.origami.files.ui.screens.preview.PdfPreviewScreen
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.TabAnimation
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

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
    val showAppearance by viewModel.showAppearanceScreen.collectAsStateWithLifecycle()
    val editingSmb by viewModel.editingSmbSheet.collectAsStateWithLifecycle()
    val activePreview by viewModel.activePreview.collectAsStateWithLifecycle()
    val banners by viewModel.banners.collectAsStateWithLifecycle()

    OrigamiTheme(settings = prefs.themeSettings) {
        val spacing = AppTheme.spacing
        val isWide = spacing.viewMode.isDesktop
        val hazeState = rememberHazeState()
        val bottomInset = if (isWide) 16.dp else spacing.navBarHeight + spacing.navBarBottomPadding + 20.dp
        val contentBottomPadding = PaddingValues(bottom = bottomInset)
        val rootPath = viewModel.storageRepository.primaryRootPath()

        BackHandler(
            enabled = activePreview != null || showAppearance || (destination == AppDestination.FILES && (browser.inSelectionMode || browser.inZipMode || browser.inSmbMode || browser.currentPath != (if (prefs.rootModeEnabled) "/" else rootPath))),
        ) {
            when {
                activePreview != null -> viewModel.closePreview()
                showAppearance -> viewModel.closeAppearanceScreen()
                destination == AppDestination.FILES -> {
                    if (!viewModel.navigateUp()) viewModel.navigateTo(AppDestination.HOME)
                }
            }
        }

        CompositionLocalProvider(LocalHazeState provides hazeState) {
            Box(modifier = Modifier.fillMaxSize()) {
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
                            .hazeSource(hazeState),
                    ) {
                        AnimatedContent(
                            targetState = destination to showAppearance,
                            transitionSpec = {
                                if (prefs.themeSettings.tabAnimation == TabAnimation.FADE) {
                                    fadeIn(tween(AppDurations.FADE_TAB_MS, easing = AppEasing.easeInOut)) togetherWith
                                        fadeOut(tween(AppDurations.FADE_TAB_MS, easing = AppEasing.easeInOut))
                                } else {
                                    val forward = targetState.first.ordinal >= initialState.first.ordinal || targetState.second
                                    (slideInHorizontally(tween(AppDurations.COMMON_MS, easing = AppEasing.emphasizedDecelerate)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(AppDurations.MID_MS))) togetherWith
                                        (slideOutHorizontally(tween(AppDurations.COMMON_MS, easing = AppEasing.standardAccelerate)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(AppDurations.MID_MS)))
                                }
                            },
                            label = "mainContent",
                        ) { (dest, appearanceOpen) ->
                            when {
                                dest == AppDestination.SETTINGS && appearanceOpen -> AppearanceScreen(
                                    settings = prefs.themeSettings,
                                    onUpdateTheme = viewModel::updateTheme,
                                    onBack = viewModel::closeAppearanceScreen,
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
                                    onCategoryClick = { viewModel.openCategory(it) },
                                    onVolumeClick = { viewModel.openDirectory(it.rootPath) },
                                    onOpenPath = viewModel::openDirectory,
                                    onRecentClick = { viewModel.openFileItem(it, recentFiles) },
                                    onShowAllRecent = { viewModel.openCategory(null) },
                                    onToggleHidden = viewModel::setShowHiddenFiles,
                                    onToggleFtp = viewModel::setFtpQuickToggle,
                                    onToggleRoot = viewModel::setRootModeEnabled,
                                    onOpenSmb = { cfg -> viewModel.openSmbConnection(cfg, "") },
                                    onEditSmb = viewModel::openEditSmbSheet,
                                    onAddSmb = viewModel::openAddSmbSheet,
                                    onOpenTransfers = viewModel::openTransferSheet,
                                    hasAllFilesAccess = hasAccess,
                                    onRequestPermission = onRequestStoragePermission,
                                    bottomPadding = contentBottomPadding,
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
                                    onNavigateUp = { viewModel.navigateUp() },
                                    onOpenDirectory = viewModel::openDirectory,
                                    onOpenZipEntry = viewModel::openZipArchive,
                                    onOpenSmb = viewModel::openSmbConnection,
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
                                    onCopySelected = { viewModel.copyToClipboard(it, ClipboardMode.COPY) },
                                    onMoveSelected = { viewModel.copyToClipboard(it, ClipboardMode.MOVE) },
                                    onShareSelected = viewModel::sharePaths,
                                    onCompressSelected = viewModel::compressPaths,
                                    onDeleteSelected = viewModel::deletePaths,
                                    onPasteHere = viewModel::pasteClipboardHere,
                                    onClearClipboard = viewModel::clearClipboard,
                                    onExtractZipHere = viewModel::extractActiveZipHere,
                                    bottomPadding = contentBottomPadding,
                                )
                                dest == AppDestination.CATEGORIES -> CategoriesScreen(
                                    selectedCategory = selectedCategory,
                                    searchQuery = categoryQuery,
                                    files = categoryFiles,
                                    isLoading = categoryLoading,
                                    gridView = prefs.gridViewEnabled,
                                    onSelectCategory = viewModel::openCategory,
                                    onSearchQueryChange = viewModel::setCategorySearchQuery,
                                    onToggleGridView = viewModel::toggleGridView,
                                    onOpenItem = viewModel::openFileItem,
                                    onShowDetails = viewModel::showDetails,
                                    bottomPadding = contentBottomPadding,
                                )
                                dest == AppDestination.SETTINGS -> SettingsScreen(
                                    preferences = prefs,
                                    hasAllFilesAccess = hasAccess,
                                    onOpenAppearance = viewModel::openAppearanceScreen,
                                    onToggleShowHidden = viewModel::setShowHiddenFiles,
                                    onToggleGridView = viewModel::toggleGridView,
                                    onToggleRootMode = viewModel::setRootModeEnabled,
                                    onAddSmb = viewModel::openAddSmbSheet,
                                    onRequestStoragePermission = onRequestStoragePermission,
                                    onOpenTransfers = viewModel::openTransferSheet,
                                    bottomPadding = contentBottomPadding,
                                )
                            }
                        }
                    }
                }

                // Bottom Floating/Docked Nav (hidden during multi-select or fullscreen preview)
                if (!isWide && activePreview == null && !(destination == AppDestination.FILES && browser.inSelectionMode)) {
                    OrigamiBottomNav(
                        current = destination,
                        onSelect = viewModel::navigateTo,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }

                // Fullscreen Multi-Format Preview Overlays
                when (val preview = activePreview) {
                    is PreviewRequest.Image -> ImagePreviewScreen(
                        items = preview.items,
                        initialIndex = preview.initialIndex,
                        onClose = viewModel::closePreview,
                        onShare = { viewModel.sharePaths(listOf(it.path)) },
                        onShowDetails = viewModel::showDetails,
                    )
                    is PreviewRequest.Media -> MediaPreviewScreen(
                        item = preview.item,
                        onClose = viewModel::closePreview,
                    )
                    is PreviewRequest.Pdf -> PdfPreviewScreen(
                        item = preview.item,
                        onClose = viewModel::closePreview,
                    )
                    is PreviewRequest.TextCode -> CodeTextPreviewScreen(
                        item = preview.item,
                        smbRepository = viewModel.smbRepository,
                        rootRepository = viewModel.rootRepository,
                        onSaved = { viewModel.showBanner(it) },
                        onClose = viewModel::closePreview,
                    )
                    is PreviewRequest.Apk -> ApkPreviewSheet(
                        item = preview.item,
                        metadata = preview.metadata,
                        onInstall = { viewModel.storageRepository.installApk(preview.item.path) },
                        onDismiss = viewModel::closePreview,
                    )
                    null -> {}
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

                // SMB Add / Edit Sheet
                if (editingSmb.first) {
                    SmbConnectionSheet(
                        initial = editingSmb.second,
                        onTest = viewModel::testSmbConnection,
                        onSave = viewModel::saveSmbConnection,
                        onDelete = editingSmb.second?.let { cfg -> { id -> viewModel.deleteSmbConnection(id) } },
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
