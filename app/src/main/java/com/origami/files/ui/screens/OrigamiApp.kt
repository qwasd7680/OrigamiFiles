package com.origami.files.ui.screens

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.origami.files.R
import com.origami.files.data.*
import com.origami.files.data.StorageRepository.ModuleLaunchResult
import com.origami.files.i18n.AppLanguage
import com.origami.files.media.PlaybackBridge
import com.origami.files.ui.components.*
import com.origami.files.ui.screens.preview.*
import com.origami.files.ui.theme.*
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private enum class SettingsSubPage { NONE, APPEARANCE, LYRIC_TIMING, ABOUT }

@Composable
fun OrigamiApp(
    viewModel: MainViewModel,
    onRequestStoragePermission: () -> Unit,
    currentLanguage: AppLanguage = AppLanguage.SYSTEM,
    onSelectLanguage: (AppLanguage) -> Unit = {},
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val destination by viewModel.currentDestination.collectAsStateWithLifecycle()
    val volumes by viewModel.dashboard.volumes.collectAsStateWithLifecycle()
    val hasAccess by viewModel.hasAllFilesAccess.collectAsStateWithLifecycle()
    val summaries by viewModel.dashboard.categorySummaries.collectAsStateWithLifecycle()
    val recentFiles by viewModel.dashboard.recentFiles.collectAsStateWithLifecycle()
    val isScanning by viewModel.dashboard.isScanning.collectAsStateWithLifecycle()
    val isDeleting by viewModel.isDeleting.collectAsStateWithLifecycle()
    val scanResult by viewModel.dashboard.scanResult.collectAsStateWithLifecycle()
    val editMode by viewModel.homeEditMode.collectAsStateWithLifecycle()
    val browser by viewModel.browser.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.categories.selectedCategory.collectAsStateWithLifecycle()
    val categoryQuery by viewModel.categories.categorySearchQuery.collectAsStateWithLifecycle()
    val categoryFiles by viewModel.categories.categoryFiles.collectAsStateWithLifecycle()
    val categoryLoading by viewModel.categories.categoryLoading.collectAsStateWithLifecycle()
    val clipboard by viewModel.clipboard.collectAsStateWithLifecycle()
    val detailItem by viewModel.details.detailItem.collectAsStateWithLifecycle()
    val detailExif by viewModel.details.detailExif.collectAsStateWithLifecycle()
    val detailMediaMeta by viewModel.details.detailMediaMeta.collectAsStateWithLifecycle()
    val showTransfers by viewModel.showTransferSheet.collectAsStateWithLifecycle()
    val activeInsightKind by viewModel.dashboard.activeInsightKind.collectAsStateWithLifecycle()
    val showAppearance by viewModel.settings.showAppearanceScreen.collectAsStateWithLifecycle()
    val showAbout by viewModel.settings.showAboutScreen.collectAsStateWithLifecycle()
    val showLyricTiming by viewModel.settings.showLyricTimingScreen.collectAsStateWithLifecycle()
    val playbackHistoryCount by viewModel.settings.playbackHistoryCount.collectAsStateWithLifecycle()
    val editingSmb by viewModel.connections.editingSmbSheet.collectAsStateWithLifecycle()
    val activePreview by viewModel.previews.activePreview.collectAsStateWithLifecycle()
    val inPip by PlaybackBridge.isInPipMode.collectAsStateWithLifecycle()
    val playerState by viewModel.playerLibrary.state.collectAsStateWithLifecycle()
    val videoMetadataState by viewModel.videoMetadata.state.collectAsStateWithLifecycle()
    val startupUpdatePrompt by viewModel.startupUpdatePrompt.collectAsStateWithLifecycle()
    val catalog by viewModel.playerLibrary.videoCatalog.collectAsStateWithLifecycle()
    // Observe only track presence (not 10Hz audioState) so root OrigamiApp avoids 10Hz recomposition
    val hasActiveTrack by remember(viewModel.audioPlayer) {
        viewModel.audioPlayer.state.map { it.hasActiveTrack }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)

    val settingsSubPage = when {
        showAppearance -> SettingsSubPage.APPEARANCE
        showLyricTiming -> SettingsSubPage.LYRIC_TIMING
        showAbout -> SettingsSubPage.ABOUT
        else -> SettingsSubPage.NONE
    }
    val playerMode = prefs.playerModeEnabled
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) viewModel.audioPlayer.flushProgressNow() }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    OrigamiTheme(settings = prefs.themeSettings) {
        val spacing = AppTheme.spacing
        val isWide = spacing.viewMode.isDesktop
        val hazeState = rememberHazeState()
        val pageBg = currentSurfaceColor(SurfaceLevel.PAGE)
        val showMiniPlayer = playerMode && !inPip && activePreview == null && !editingSmb.first && hasActiveTrack
        val miniExtra = if (showMiniPlayer) spacing.miniPlayerHeight + spacing.miniPlayerGap else AppSpace.space0
        val contentBottomPadding = PaddingValues(bottom = (if (isWide) AppSpace.space16 else spacing.navBarHeight + spacing.navBarBottomPadding + AppSpace.space20) + miniExtra)
        val rootPath = viewModel.storageRepository.primaryRootPath()
        var pendingPlaylistTrackPath by remember { mutableStateOf<String?>(null) }
        var pendingOpenVideoGroupKey by remember { mutableStateOf<String?>(null) }
        var lastAppliedBrowserLocation by remember { mutableStateOf("") }
        val homeListState = rememberLazyListState()
        val browserListState = rememberLazyListState()
        val browserGridState = rememberLazyGridState()
        val categoriesListState = rememberLazyListState()
        val settingsListState = rememberLazyListState()
        val playerHomeListState = rememberLazyListState()
        val playerVideoListState = rememberLazyListState()
        val playerMusicListState = rememberLazyListState()
        val hasTopOverlay = activePreview != null || editingSmb.first || playerState.folderPicker.isOpen
        val closeCurrentPreview: () -> Unit = {
            if (activePreview is PreviewRequest.Media && !playerMode) viewModel.audioPlayer.stopAndClear()
            viewModel.previews.closePreview()
        }

        BackHandler(hasTopOverlay || showAppearance || showLyricTiming || showAbout || destination != AppDestination.HOME || editMode) {
            when {
                activePreview != null -> closeCurrentPreview()
                editingSmb.first -> viewModel.connections.closeSmbSheet()
                playerState.folderPicker.isOpen -> viewModel.playerLibrary.closeFolderPicker()
                showAppearance -> viewModel.settings.closeAppearanceScreen()
                showLyricTiming -> viewModel.settings.closeLyricTimingScreen()
                showAbout -> viewModel.settings.closeAboutScreen()
                playerMode && (destination == AppDestination.FILES || destination == AppDestination.CATEGORIES) -> viewModel.navigateTo(AppDestination.HOME)
                destination == AppDestination.FILES -> viewModel.navigateUpOrHome()
                destination == AppDestination.CATEGORIES || destination == AppDestination.SETTINGS -> viewModel.navigateTo(AppDestination.HOME)
                destination == AppDestination.HOME && editMode -> viewModel.toggleHomeEditMode()
            }
        }

        CompositionLocalProvider(LocalHazeState provides hazeState) {
            Box(Modifier.fillMaxSize().background(pageBg)) {
                Row(Modifier.fillMaxSize()) {
                    if (isWide && activePreview == null && !inPip) OrigamiNavRail(destination, viewModel::navigateTo, playerMode = playerMode)
                    Box(Modifier.weight(1f).fillMaxSize().background(pageBg).hazeSource(hazeState)) {
                        AnimatedContent(
                            targetState = destination to settingsSubPage,
                            transitionSpec = {
                                if (prefs.themeSettings.tabAnimation == TabAnimation.FADE) {
                                    fadeIn(tween(AppDurations.OVERLAY_EXIT_MS, easing = AppEasing.easeInOut)) togetherWith fadeOut(tween(AppDurations.TAB_EXIT_MS, easing = AppEasing.easeInOut))
                                } else {
                                    val fwd = targetState.first.ordinal > initialState.first.ordinal || (targetState.first == initialState.first && targetState.second != SettingsSubPage.NONE && initialState.second == SettingsSubPage.NONE)
                                    (slideInHorizontally(tween(AppDurations.OVERLAY_ENTER_MS, easing = AppEasing.emphasizedDecelerate)) { if (fwd) it / 12 else -it / 12 } + fadeIn(tween(AppDurations.SHORT_MS))) togetherWith
                                        (slideOutHorizontally(tween(AppDurations.PRESS_MS, easing = AppEasing.standardAccelerate)) { if (fwd) -it / 16 else it / 16 } + fadeOut(tween(AppDurations.FAST_FADE_MS)))
                                }
                            },
                            label = "mainContent",
                        ) { (dest, subPage) ->
                            when {
                                dest == AppDestination.SETTINGS && subPage == SettingsSubPage.APPEARANCE -> AppearanceScreen(prefs.themeSettings, viewModel.settings::updateTheme, viewModel.settings::closeAppearanceScreen, contentBottomPadding)
                                dest == AppDestination.SETTINGS && subPage == SettingsSubPage.LYRIC_TIMING -> LyricTimingScreen(prefs.autoLyricTiming, viewModel.settings::setAutoLyricTiming, viewModel::openExternalUrl, viewModel::showBanner, viewModel.settings::closeLyricTimingScreen, contentBottomPadding)
                                dest == AppDestination.SETTINGS && subPage == SettingsSubPage.ABOUT -> AboutRouteHost(viewModel, contentBottomPadding)
                                dest == AppDestination.HOME && playerMode -> PlayerHomeScreen(
                                    state = playerState, mediaFolders = prefs.mediaLibraryFolders, homeVideoGroups = catalog.groups.take(12),
                                    scrapedVideoMetadata = videoMetadataState.metadataByKey, cardOrder = prefs.playerHomeCardOrder,
                                    hiddenCards = prefs.playerHiddenCards, editMode = editMode, onToggleEditMode = viewModel::toggleHomeEditMode,
                                    onMoveCard = viewModel.settings::movePlayerHomeCard, onToggleCardVisibility = viewModel.settings::togglePlayerHomeCardVisibility,
                                    hasAllFilesAccess = hasAccess, onRequestPermission = onRequestStoragePermission,
                                    onScanAll = viewModel.playerLibrary::scanAllFolders, onScanFolder = viewModel.playerLibrary::scanSingleFolder,
                                    onCancelScan = viewModel.playerLibrary::cancelScan, onOpenFolderPicker = viewModel.playerLibrary::openFolderPicker,
                                    onOpenFolderInPlayer = { f ->
                                        val key = MediaLibraryFolderStore.normalizeKey(f.path)
                                        if (f.matchesVideo()) { viewModel.playerLibrary.selectVideoSource(key); viewModel.navigateTo(AppDestination.FILES) }
                                        else { viewModel.playerLibrary.selectMusicSource(key); viewModel.navigateTo(AppDestination.CATEGORIES) }
                                    },
                                    onRemoveFolder = viewModel.settings::removeMediaLibraryFolder,
                                    onPlayVideo = { v -> viewModel.previews.openFileItem(v, viewModel.playerLibrary.sameDirectorySiblingsFor(v)) },
                                    onOpenVideoGroup = { g -> viewModel.playerLibrary.selectVideoSource(PlayerBrowseState.SOURCE_ALL); pendingOpenVideoGroupKey = g.key; viewModel.navigateTo(AppDestination.FILES) },
                                    onPlayMusic = { t, q -> viewModel.previews.openAudioQueue(t, q, viewModel.playerLibrary.allIndexedSidecars()) },
                                    onShuffleMusic = { playerState.allMusic.shuffled().takeIf(List<FileItem>::isNotEmpty)?.let { s -> viewModel.previews.openAudioQueue(s.first(), s, viewModel.playerLibrary.allIndexedSidecars()) } },
                                    onSeeAllVideos = { viewModel.navigateTo(AppDestination.FILES) },
                                    onSeeAllMusic = { viewModel.navigateTo(AppDestination.CATEGORIES) },
                                    bottomPadding = contentBottomPadding, listState = playerHomeListState,
                                )
                                dest == AppDestination.HOME -> HomeRouteHost(
                                    viewModel, volumes, summaries, recentFiles, scanResult, isScanning, prefs, editMode, hasAccess,
                                    onRequestStoragePermission, contentBottomPadding, homeListState,
                                )
                                dest == AppDestination.FILES && playerMode -> PlayerVideoScreen(
                                    browse = playerState.videoBrowse, scanProgress = playerState.scanProgress, mediaFolders = prefs.mediaLibraryFolders,
                                    catalog = catalog, metadataState = videoMetadataState, scrapeConfig = prefs.videoScrapeConfig,
                                    offlineServerIds = playerState.offlineServerIds, isOverlayActive = hasTopOverlay,
                                    initialOpenGroupKey = pendingOpenVideoGroupKey, onConsumeInitialOpenGroupKey = { pendingOpenVideoGroupKey = null },
                                    onSelectSource = viewModel.playerLibrary::selectVideoSource, onSearchQueryChange = viewModel.playerLibrary::setVideoSearchQuery,
                                    onScanAll = viewModel.playerLibrary::scanAllFolders, onCancelScan = viewModel.playerLibrary::cancelScan,
                                    onScrapeAll = { viewModel.videoMetadata.scrapeAll(forceRefresh = true) }, onCancelScrape = viewModel.videoMetadata::cancelScrape,
                                    onScrapeGroup = viewModel.videoMetadata::scrapeSingleGroup, onOpenManualMatch = viewModel.videoMetadata::openManualMatch,
                                    onOpenScrapeSettings = viewModel.videoMetadata::openSettingsSheet,
                                    onOpenFolderPicker = { viewModel.playerLibrary.openFolderPicker(MediaFolderKind.VIDEO) },
                                    onPlayVideo = { v -> viewModel.previews.openFileItem(v, viewModel.playerLibrary.sameDirectorySiblingsFor(v)) },
                                    bottomPadding = contentBottomPadding, listState = playerVideoListState,
                                )
                                dest == AppDestination.FILES -> BrowserScreen(
                                    browser, rootPath, prefs.rootModeEnabled, prefs.smbConnections, prefs.pinnedFolders,
                                    viewModel.settings::addPinnedFolder, viewModel.settings::togglePinnedFolder, viewModel.settings::removePinnedFolder, viewModel.settings::movePinnedFolder,
                                    prefs.gridViewEnabled, prefs.sortField, prefs.sortAscending, clipboard, { viewModel.navigateUpOrHome() },
                                    { viewModel.openDirectory(it) }, { viewModel.openDirectory(it, asSourceRoot = true) }, viewModel::openZipArchive,
                                    viewModel::openSmbConnection, viewModel.connections::openEditSmbSheet, viewModel.connections::openAddSmbSheet,
                                    viewModel::refreshBrowser, viewModel.settings::toggleGridView, viewModel.settings::setSort,
                                    viewModel.directory::setBrowserSearchActive, viewModel.directory::setBrowserSearchQuery, viewModel.previews::openFileItem,
                                    viewModel.directory::toggleSelection, viewModel.directory::selectAll, viewModel.directory::clearSelection,
                                    viewModel.details::showDetails, viewModel::createFolder, viewModel::createTextFile, viewModel::renameItem,
                                    viewModel::uploadFiles, viewModel.connections::downloadSmbFile, viewModel.connections::downloadSmbItems,
                                    { viewModel.copyToClipboard(it, ClipboardMode.COPY) }, { viewModel.copyToClipboard(it, ClipboardMode.MOVE) },
                                    viewModel::sharePaths, viewModel::compressPaths, viewModel::deletePaths, viewModel::pasteClipboardHere,
                                    viewModel::clearClipboard, viewModel::extractActiveZipHere, contentBottomPadding, browserListState, browserGridState,
                                    lastAppliedBrowserLocation, { lastAppliedBrowserLocation = it }, viewModel.browserScrollMemory::get, viewModel.browserScrollMemory::save,
                                )
                                dest == AppDestination.CATEGORIES && playerMode -> PlayerMusicRouteHost(viewModel, playerState, prefs, hasTopOverlay, contentBottomPadding, playerMusicListState)
                                dest == AppDestination.CATEGORIES -> CategoriesScreen(
                                    selectedCategory, categoryQuery, categoryFiles, categoryLoading, prefs.gridViewEnabled, prefs.sortField, prefs.sortAscending,
                                    viewModel::openCategory, viewModel.categories::setCategorySearchQuery, viewModel.settings::toggleGridView,
                                    viewModel.settings::setSort, viewModel.previews::openFileItem, viewModel.details::showDetails, contentBottomPadding, categoriesListState,
                                )
                                dest == AppDestination.SETTINGS -> SettingsRouteHost(
                                    viewModel, prefs, hasAccess, hasActiveTrack, activePreview != null, playbackHistoryCount, currentLanguage,
                                    onSelectLanguage, onRequestStoragePermission, contentBottomPadding, settingsListState,
                                )
                            }
                        }
                    }
                }

                UpdatePillHost(
                    viewModel = viewModel,
                    showTransferPill = !playerMode && !inPip && !showTransfers && activePreview == null && !editingSmb.first,
                    showUpdatePill = !inPip && !showTransfers && activePreview == null && !editingSmb.first && startupUpdatePrompt == null && !(destination == AppDestination.SETTINGS && settingsSubPage == SettingsSubPage.ABOUT),
                    miniPlayerVisible = showMiniPlayer,
                )

                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    MiniPlayerHost(viewModel, visible = showMiniPlayer, isWide = isWide)
                    AnimatedVisibility(
                        visible = !inPip && !isWide && activePreview == null && !editingSmb.first && !(!playerMode && destination == AppDestination.FILES && browser.inSelectionMode),
                        enter = slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                        exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
                    ) { OrigamiBottomNav(destination, viewModel::navigateTo, playerMode = playerMode) }
                }

                PreviewOverlayHost(viewModel, activePreview, prefs, playerMode, closeCurrentPreview) { pendingPlaylistTrackPath = it }

                if (playerMode) pendingPlaylistTrackPath?.let { trackPath ->
                    AddTrackToPlaylistSheet(playerState.playlists, trackPath, { viewModel.playerLibrary.addTrackToPlaylist(it, trackPath); pendingPlaylistTrackPath = null }, { viewModel.playerLibrary.createPlaylist(it, listOf(trackPath)); pendingPlaylistTrackPath = null }, { pendingPlaylistTrackPath = null })
                }
                videoMetadataState.manualMatchTarget?.let { target ->
                    VideoMetadataSearchSheet(target, target.key in videoMetadataState.metadataByKey, prefs.videoScrapeConfig.hasTmdbKey, videoMetadataState.searchState, viewModel.videoMetadata::updateSearchQuery, viewModel.videoMetadata::updateSearchMediaTypeFilter, { viewModel.videoMetadata.searchCandidates(it) }, viewModel.videoMetadata::applyCandidate, { viewModel.videoMetadata.clearMetadataFor(target.key) }, viewModel.videoMetadata::openSettingsSheet, viewModel.videoMetadata::closeManualMatch)
                }
                if (videoMetadataState.showSettingsSheet) VideoScrapeSettingsSheet(prefs.videoScrapeConfig, videoMetadataState.metadataByKey.size, videoMetadataState.isScraping, viewModel.settings::updateVideoScrapeConfig, viewModel.videoMetadata::testTmdbConfig, { viewModel.videoMetadata.scrapeAll(forceRefresh = true, config = it) }, viewModel.videoMetadata::clearAllCache, viewModel.videoMetadata::closeSettingsSheet)
                if (playerState.folderPicker.isOpen) AddMediaFolderSheet(
                    pickerState = playerState.folderPicker, rootPath = rootPath, savedFolders = prefs.mediaLibraryFolders,
                    folderCounts = playerState.folderCounts, offlineServerIds = playerState.offlineServerIds, remoteServers = prefs.smbConnections,
                    onSwitchMode = viewModel.playerLibrary::switchPickerMode, onSelectServer = viewModel.playerLibrary::selectPickerServer,
                    onAddRemoteServer = { viewModel.playerLibrary.closeFolderPicker(); viewModel.connections.openAddSmbSheet() },
                    onEnterFolder = viewModel.playerLibrary::enterPickerFolder, onNavigateUp = viewModel.playerLibrary::navigateUpPickerFolder,
                    onRetry = viewModel.playerLibrary::loadPickerFolders,
                    onConfirmAdd = { kind -> viewModel.playerLibrary.buildCurrentPickerFolder(kind)?.let { viewModel.settings.addMediaLibraryFolder(it); viewModel.playerLibrary.closeFolderPicker() } },
                    onScanFolder = { viewModel.playerLibrary.scanSingleFolder(it) },
                    onCycleFolderKind = { f -> viewModel.settings.updateMediaLibraryFolderKind(f.path, when (f.kind) { MediaFolderKind.BOTH -> MediaFolderKind.VIDEO; MediaFolderKind.VIDEO -> MediaFolderKind.MUSIC; MediaFolderKind.MUSIC -> MediaFolderKind.BOTH }) },
                    onRemoveFolder = viewModel.settings::removeMediaLibraryFolder, onDismiss = viewModel.playerLibrary::closeFolderPicker,
                )
                detailItem?.let { item ->
                    FileDetailSheet(
                        item, detailExif, detailMediaMeta,
                        onPreview = {
                            if (item.category != FileCategory.IMAGE) viewModel.previews.openTextPreview(item)
                            else if (activePreview !is PreviewRequest.Image) viewModel.previews.openFileItem(item, when (destination) { AppDestination.CATEGORIES -> categoryFiles; AppDestination.FILES -> browser.items; else -> listOf(item) })
                        },
                        onOpen = { if (item.isDirectory) viewModel.previews.openFileItem(item) else viewModel.previews.openExternally(item) },
                        onShare = { viewModel.sharePaths(listOf(item.path)) },
                        onDownloadSmb = if (item.isRemoteSmb) ({ viewModel.connections.downloadSmbFile(item) }) else null,
                        onRename = { viewModel.renameItem(item, it) },
                        onDelete = { activeInsightKind?.let { viewModel.deleteScanned(listOf(item), it) } ?: viewModel.deletePaths(listOf(item.path)) },
                        onExtractZip = { viewModel.extractZipItem(item) },
                        onAnalyzeApk = if (item.isApkPackage) ({ viewModel.previews.openApkAnalysis(item) }) else null,
                        onOpenApkToolkit = if (item.isApkPackage) ({ viewModel.previews.openApkToolkit(item) }) else null,
                        onCopyPath = { viewModel.copyTextToSystemClipboard(viewModel.getApplication<Application>().getString(R.string.detail_path), item.path) },
                        onDismiss = viewModel.details::dismissDetails,
                    )
                }
                if (showTransfers) TransferSheetHost(viewModel)
                activeInsightKind?.let { kind ->
                    val items = if (kind == StorageInsightKind.LARGE_FILES) scanResult?.largeFiles.orEmpty() else scanResult?.cleanableFiles.orEmpty()
                    StorageInsightSheet(kind, items, isScanning, isDeleting, rootPath, viewModel.dashboard::triggerStorageScan, viewModel.previews::openFileItem, viewModel.details::showDetails, viewModel::deleteScanned, viewModel.dashboard::closeStorageInsight)
                }
                AnimatedVisibility(editingSmb.first, enter = slideInVertically(AppSprings.openContainer()) { it / 6 } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)), exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it / 6 } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS))) {
                    Box(Modifier.fillMaxSize().semantics(mergeDescendants = false) { isTraversalGroup = true }.pointerInput(Unit) {}) {
                        var outgoing by remember { mutableStateOf(editingSmb.second) }
                        val initial = if (editingSmb.first) editingSmb.second else outgoing
                        if (editingSmb.first) SideEffect { outgoing = initial }
                        SmbConnectionSheet(initial, viewModel.connections::testSmbConnection, { cfg, openNow -> viewModel.connections.saveSmbConnection(cfg, openNow) }, initial?.let { { id -> viewModel.connections.deleteSmbConnection(id) } }, viewModel.connections::closeSmbSheet)
                    }
                }
                RecoveryAndSftpDialogs(viewModel, prefs.connectionStorageError)
                if (!inPip) startupUpdatePrompt?.let { StartupUpdateDialogHost(viewModel, it) }
                if (!inPip) BannerOverlayHost(viewModel, Modifier.align(Alignment.TopCenter))
            }
        }
    }
}

@Composable
private fun HomeRouteHost(
    viewModel: MainViewModel, volumes: List<StorageVolumeInfo>, summaries: List<CategorySummary>, recentFiles: List<FileItem>,
    scanResult: StorageScanResult?, isScanning: Boolean, prefs: AppPreferences, editMode: Boolean, hasAccess: Boolean,
    onRequestStoragePermission: () -> Unit, bottomPadding: PaddingValues, listState: androidx.compose.foundation.lazy.LazyListState,
) {
    val transferTasks by viewModel.transferTasks.collectAsStateWithLifecycle()
    HomeScreen(
        volumes, summaries, recentFiles, transferTasks, scanResult, isScanning, prefs.showHiddenFiles, prefs.ftpQuickToggle,
        prefs.rootModeEnabled, prefs.smbConnections, prefs.dashboardOrder, prefs.hiddenCards, editMode, viewModel::toggleHomeEditMode,
        viewModel.settings::moveDashboardCard, viewModel.settings::toggleCardVisibility, { viewModel.openCategory(null) },
        viewModel.dashboard::toggleStorageScan, { viewModel.dashboard.openStorageInsight(StorageInsightKind.LARGE_FILES) },
        { viewModel.dashboard.openStorageInsight(StorageInsightKind.CLEANABLE) }, { viewModel.openCategory(it) },
        { viewModel.openDirectory(it.rootPath, fromHome = true) }, { viewModel.openDirectory(it, fromHome = true) },
        { viewModel.previews.openFileItem(it, recentFiles) }, { viewModel.openCategory(null) }, viewModel.settings::setShowHiddenFiles,
        viewModel.settings::setFtpQuickToggle, viewModel::setRootModeEnabled, { viewModel.openSmbConnection(it, "", fromHome = true) },
        viewModel.connections::openEditSmbSheet, viewModel.connections::openAddSmbSheet, viewModel::openTransferSheet,
        hasAccess, onRequestStoragePermission, bottomPadding, listState,
    )
}

@Composable
private fun AboutRouteHost(viewModel: MainViewModel, bottomPadding: PaddingValues) {
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    AboutScreen(updateState, viewModel.settings::closeAboutScreen, { viewModel.checkForUpdates(openAboutIfAvailable = false) }, viewModel::downloadAndInstallUpdate, viewModel::cancelUpdateDownload, viewModel::installPackage, viewModel::openExternalUrl, viewModel::copyTextToSystemClipboard, bottomPadding)
}

@Composable
private fun SettingsRouteHost(
    viewModel: MainViewModel, prefs: AppPreferences, hasAccess: Boolean, hasActiveTrack: Boolean, hasPreview: Boolean,
    playbackHistoryCount: Int, currentLanguage: AppLanguage, onSelectLanguage: (AppLanguage) -> Unit,
    onRequestStoragePermission: () -> Unit, bottomPadding: PaddingValues, listState: androidx.compose.foundation.lazy.LazyListState,
) {
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    SettingsScreen(
        prefs, hasAccess, updateState, playbackHistoryCount, currentLanguage, onSelectLanguage, viewModel.settings::openAppearanceScreen,
        onTogglePlayerMode = { enabled -> if (!enabled && !hasPreview && hasActiveTrack) viewModel.audioPlayer.stopAndClear(); viewModel.settings.setPlayerModeEnabled(enabled) },
        viewModel.settings::setPlayerFilterShortAudio, viewModel.settings::setOnlineLyricsEnabled, viewModel.settings::setStrictRubyRomanization,
        viewModel.settings::openLyricTimingScreen, viewModel.videoMetadata::openSettingsSheet, { viewModel.playerLibrary.openFolderPicker(MediaFolderKind.BOTH) },
        viewModel.settings::setShowHiddenFiles, viewModel.settings::toggleGridView, viewModel.settings::setSmartNumericSort,
        viewModel.settings::setPlaybackHistoryEnabled, viewModel.settings::setPlaybackHistoryRetentionDays, viewModel.settings::clearPlaybackHistory,
        viewModel::setRootModeEnabled, viewModel.connections::openAddSmbSheet, onRequestStoragePermission, viewModel::openTransferSheet,
        viewModel.settings::openAboutScreen, { viewModel.checkForUpdates(openAboutIfAvailable = true) }, viewModel.settings::setAutoCheckUpdates, bottomPadding, listState,
    )
}

@Composable
private fun PlayerMusicRouteHost(
    viewModel: MainViewModel, playerState: PlayerLibraryUiState, prefs: AppPreferences, hasTopOverlay: Boolean,
    bottomPadding: PaddingValues, listState: androidx.compose.foundation.lazy.LazyListState,
) {
    val activeTrackPath by remember(viewModel.audioPlayer) {
        viewModel.audioPlayer.state.map { it.currentTrack?.path }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    PlayerMusicScreen(
        playerState.musicBrowse, playerState.scanProgress, prefs.mediaLibraryFolders, playerState.offlineServerIds, hasTopOverlay,
        playerState.playlists, playerState.allMusic, activeTrackPath, viewModel.playerLibrary::selectMusicSource,
        viewModel.playerLibrary::setMusicSearchQuery, viewModel.playerLibrary::scanAllFolders, viewModel.playerLibrary::cancelScan,
        { viewModel.playerLibrary.openFolderPicker(MediaFolderKind.MUSIC) },
        { t, q -> viewModel.previews.openAudioQueue(t, q, viewModel.playerLibrary.allIndexedSidecars()) },
        { name, initial -> viewModel.playerLibrary.createPlaylist(name, initial) }, viewModel.playerLibrary::renamePlaylist,
        viewModel.playerLibrary::deletePlaylist, viewModel.playerLibrary::addTracksToPlaylist, viewModel.playerLibrary::removeTrackFromPlaylist,
        bottomPadding, listState,
    )
}

@Composable
private fun TransferSheetHost(viewModel: MainViewModel) {
    val tasks by viewModel.transferTasks.collectAsStateWithLifecycle()
    TransferSheet(tasks, viewModel.transferManager::cancelTask, viewModel.transferManager::clearFinished, viewModel::closeTransferSheet)
}

@Composable
private fun StartupUpdateDialogHost(viewModel: MainViewModel, release: AppReleaseInfo) {
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    StartupUpdateDialog(release, updateState, viewModel::downloadAndInstallUpdate, viewModel::cancelUpdateDownload, viewModel::runUpdateDownloadInBackground, viewModel::installPackage, viewModel::openExternalUrl, viewModel::dismissStartupUpdatePrompt)
}

@Composable
private fun MiniPlayerHost(viewModel: MainViewModel, visible: Boolean, isWide: Boolean) {
    val spacing = AppTheme.spacing
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
        exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
    ) {
        val audioState by viewModel.audioPlayer.state.collectAsStateWithLifecycle()
        Box(
            modifier = Modifier.fillMaxWidth().then(if (isWide) Modifier.navigationBarsPadding() else Modifier)
                .padding(start = spacing.navBarEdgeMargin, end = spacing.navBarEdgeMargin, bottom = if (isWide) spacing.navBarBottomPadding else spacing.miniPlayerGap),
            contentAlignment = Alignment.Center,
        ) {
            PlayerMiniPlayerBar(
                audioState = audioState,
                onExpand = { val t = audioState.currentTrack; val l = audioState.library; if (t != null && l != null) viewModel.previews.reopenActiveAudio(t, l) },
                onTogglePlay = viewModel.audioPlayer::togglePlayPause,
                onNext = { viewModel.audioPlayer.advanceTrack(manual = true) },
                onPrevious = viewModel.audioPlayer::previousTrack,
                onStop = viewModel.audioPlayer::stopAndClear,
            )
        }
    }
}

@Composable
private fun BoxScope.BannerOverlayHost(viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val banners by viewModel.banners.collectAsStateWithLifecycle()
    BannerHost(banners = banners, onDismiss = viewModel::dismissBanner, modifier = modifier)
}

@Composable
private fun BoxScope.UpdatePillHost(viewModel: MainViewModel, showTransferPill: Boolean, showUpdatePill: Boolean, miniPlayerVisible: Boolean) {
    val transferTasks by viewModel.transferTasks.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val activeTransfer = transferTasks.firstOrNull { it.status == TransferStatus.RUNNING }
    val downloading = updateState as? AppUpdateState.Downloading
    val spacing = AppTheme.spacing
    val baseBottom = if (spacing.viewMode.isDesktop) AppSpace.space18 else spacing.navBarHeight + spacing.navBarBottomPadding + AppSpace.space12
    when {
        activeTransfer != null && showTransferPill -> LiveProgressPill(
            visible = true, title = "${activeTransfer.type.label} · ${activeTransfer.title}",
            metric = "${activeTransfer.progressPercent}% · ${FileFormatters.formatSpeed(activeTransfer.speedBytesPerSec)}",
            progress = activeTransfer.progress, bottomPadding = baseBottom, overflow = TextOverflow.MiddleEllipsis, onClick = viewModel::openTransferSheet,
        )
        downloading != null && showUpdatePill && activeTransfer == null -> LiveProgressPill(
            visible = true, title = stringResource(R.string.update_notif_downloading_title, downloading.release.tagName),
            metric = "${(downloading.progress * 100f).toInt().coerceIn(0, 100)}%",
            progress = downloading.progress, bottomPadding = baseBottom + if (miniPlayerVisible) 76.dp else 0.dp, overflow = TextOverflow.Ellipsis, onClick = viewModel::openUpdatePage,
        )
    }
}

@Composable
private fun BoxScope.LiveProgressPill(
    visible: Boolean, title: String, metric: String, progress: Float, bottomPadding: Dp, overflow: TextOverflow, onClick: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
        exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = AppSpace.space20, end = AppSpace.space20, bottom = bottomPadding),
    ) {
        GlassSurface(shape = AppShapes.Xl, preset = GlassPreset.PILL, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space16, vertical = AppSpace.space10), verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = AppTheme.colorScheme.onSurface, maxLines = 1, overflow = overflow, modifier = Modifier.weight(1f))
                    Text(metric, style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = AppTheme.colorScheme.primary, maxLines = 1)
                }
                WavyMeter(progress = progress, amplitudeFraction = 0.8f)
            }
        }
    }
}

@Composable
private fun PreviewOverlayHost(
    viewModel: MainViewModel, activePreview: PreviewRequest?, prefs: AppPreferences, playerMode: Boolean,
    closeCurrentPreview: () -> Unit, onAddToPlaylist: (String) -> Unit,
) {
    val fullscreen = activePreview?.takeUnless { it is PreviewRequest.Apk || it is PreviewRequest.RootModule }
    CompositionLocalProvider(LocalHazeState provides null) {
        AnimatedContent(
            targetState = fullscreen,
            transitionSpec = {
                when {
                    targetState is PreviewRequest.Media && initialState == null -> (slideInVertically(AppSprings.openContainer()) { it / 5 } + fadeIn(tween(240, easing = AppEasing.emphasizedDecelerate))) togetherWith fadeOut(tween(150))
                    targetState == null && initialState is PreviewRequest.Media -> fadeIn(tween(180)) togetherWith (slideOutVertically(tween(220, easing = AppEasing.standardAccelerate)) { it / 6 } + fadeOut(tween(190)))
                    else -> (fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) + scaleIn(tween(AppDurations.OVERLAY_ENTER_MS), 0.96f)) togetherWith (fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)) + scaleOut(tween(AppDurations.OVERLAY_EXIT_MS), 0.98f))
                }
            },
            label = "fullscreenPreview",
        ) { preview ->
            if (preview != null) {
                BackHandler(onBack = closeCurrentPreview)
                Box(Modifier.fillMaxSize().semantics(mergeDescendants = false) { isTraversalGroup = true }.pointerInput(Unit) {}) {
                    when (preview) {
                        is PreviewRequest.Image -> ImagePreviewScreen(preview.items, preview.initialIndex, viewModel.previews::closePreview, { viewModel.sharePaths(listOf(it.path)) }, viewModel.connections::downloadSmbFile, viewModel.details::showDetails)
                        is PreviewRequest.Video -> VideoPreviewScreen(preview.item, preview.library, viewModel.remoteFiles, viewModel.playbackHistoryStore, prefs.playbackHistoryEnabled, prefs.playbackHistoryRetentionDays, viewModel.previews::closePreview) { v ->
                            if (v.isRemoteSmb) { viewModel.previews.closePreview(); viewModel.previews.openRemoteViaTempCache(v, forceExternal = true) }
                            else if (!viewModel.storageRepository.openWithExternalApp(v.path)) viewModel.showBanner(viewModel.getApplication<Application>().getString(R.string.banner_no_app_player))
                        }
                        is PreviewRequest.Media -> MediaPreviewScreen(
                            viewModel.audioPlayer, playerMode, prefs.lyricTranslation, viewModel.settings::setLyricTranslation,
                            prefs.strictRubyRomanization, prefs.autoLyricTiming, closeCurrentPreview,
                            onOpenExternal = if (!playerMode) ({ audio ->
                                viewModel.audioPlayer.stopAndClear(); viewModel.previews.closePreview()
                                if (audio.isRemoteSmb) viewModel.previews.openRemoteViaTempCache(audio, forceExternal = true) else viewModel.storageRepository.openWithExternalApp(audio.path)
                            }) else null,
                            onAddToPlaylist = if (playerMode) ({ onAddToPlaylist(it.path) }) else null,
                        )
                        is PreviewRequest.Pdf -> PdfPreviewScreen(preview.item, preview.remoteLoader, viewModel.previews::closePreview) { pdf ->
                            if (!viewModel.storageRepository.openWithExternalApp(pdf.path)) viewModel.showBanner(viewModel.getApplication<Application>().getString(R.string.banner_no_app_pdf))
                        }
                        is PreviewRequest.Office -> OfficePreviewScreen(preview.item, preview.remoteLoader, viewModel.previews::closePreview) { doc ->
                            if (!viewModel.storageRepository.openWithExternalApp(doc.path)) viewModel.showBanner(viewModel.getApplication<Application>().getString(R.string.banner_no_app_doc))
                        }
                        is PreviewRequest.TextCode -> CodeTextPreviewScreen(preview.item, viewModel.remoteFiles, viewModel.rootRepository, preview.forcePreview, { viewModel.onTextSaved(preview.item) }, { viewModel.showBanner(it, BannerTone.ERROR) }, viewModel.previews::closePreview)
                        is PreviewRequest.ApkAnalysis -> ApkAnalyzerScreen(preview.item, { _ -> preview.loader() }, { viewModel.installPackage(it.path) }, { viewModel.previews.openApkToolkit(it) }, { viewModel.previews.openZipDirect(it) }, { l, t -> viewModel.copyTextToSystemClipboard(l, t) }, viewModel.previews::closePreview)
                        is PreviewRequest.ApkToolkit -> ApkToolkitScreen(preview.item, viewModel.apkKeystoreManager, { preview.loader() }, { viewModel.installPackage(it.absolutePath) }, { viewModel.previews.openApkAnalysisForFile(it) }, { f -> viewModel.previews.closePreview(); f.parent?.let { viewModel.openDirectory(it) } }, viewModel::onApkOutputCreated, viewModel.previews::closePreview)
                        else -> {}
                    }
                }
            }
        }
    }
    (activePreview as? PreviewRequest.Apk)?.let { apk ->
        ApkPreviewSheet(apk.item, apk.metadata, { viewModel.installPackage(apk.item.path) }, { viewModel.previews.openApkAnalysis(apk.item) }, { viewModel.previews.openApkToolkit(apk.item) }, { viewModel.previews.openZipDirect(apk.item) }, viewModel.previews::closePreview)
    }
    (activePreview as? PreviewRequest.RootModule)?.let { mod ->
        val managers = remember(mod.item.path) { viewModel.storageRepository.detectInstalledRootManagers() }
        RootModuleSheet(
            mod.item, mod.info, managers,
            onInstallWithManager = { pkg ->
                when (viewModel.storageRepository.openModuleWithManager(mod.item.path, pkg)) {
                    ModuleLaunchResult.LAUNCHED_DIRECT -> Unit
                    ModuleLaunchResult.LAUNCHED_CHOOSER -> if (managers.isEmpty()) viewModel.showBanner(viewModel.getApplication<Application>().getString(R.string.banner_module_chooser_hint), BannerTone.INFO)
                    ModuleLaunchResult.FAILED -> viewModel.showBanner(viewModel.getApplication<Application>().getString(R.string.banner_module_no_manager), BannerTone.WARNING)
                }
            },
            onBrowseZip = { viewModel.previews.openZipDirect(mod.item) }, onExtractZip = { viewModel.extractZipItem(mod.item) }, onDismiss = viewModel.previews::closePreview,
        )
    }
}

@Composable
private fun RecoveryAndSftpDialogs(viewModel: MainViewModel, connectionStorageError: Boolean) {
    var dismissRecovery by remember(connectionStorageError) { mutableStateOf(false) }
    var confirmReset by remember(connectionStorageError) { mutableStateOf(false) }
    if (connectionStorageError && !dismissRecovery) {
        AlertDialog(
            onDismissRequest = { dismissRecovery = true }, shape = AppShapes.Card,
            title = { Text(stringResource(R.string.banner_conn_read_fail)) },
            text = { Text(stringResource(if (confirmReset) R.string.reset_connection_warning else R.string.connection_recovery_hint)) },
            confirmButton = {
                if (confirmReset) TextButton({ confirmReset = false; viewModel.resetConnectionStorage() }) { Text(stringResource(R.string.reset_connections)) }
                else TextButton({ viewModel.preferencesRepository.retryConnections() }) { Text(stringResource(R.string.connection_retry)) }
            },
            dismissButton = { TextButton({ confirmReset = !confirmReset }) { Text(stringResource(if (confirmReset) R.string.common_cancel else R.string.reset_connections)) } },
        )
    }
    val hostConfirmation by viewModel.remoteFiles.hostConfirmation.collectAsStateWithLifecycle()
    hostConfirmation?.let { req ->
        AlertDialog(
            onDismissRequest = { req.answer(false) }, shape = AppShapes.Card,
            title = { Text(stringResource(if (req.previous == null) R.string.sftp_confirm_title_new else R.string.sftp_confirm_title_changed)) },
            text = {
                val prev = req.previous?.let { stringResource(R.string.sftp_prev_fp, it) }
                val curr = stringResource(R.string.sftp_curr_fp, req.fingerprint)
                val body = stringResource(R.string.sftp_confirm_body)
                Text(buildString { appendLine(req.endpoint); prev?.let { appendLine(it) }; appendLine(curr); append(body) })
            },
            confirmButton = { TextButton({ req.answer(true) }) { Text(stringResource(if (req.previous == null) R.string.sftp_trust_new else R.string.sftp_trust_changed)) } },
            dismissButton = { TextButton({ req.answer(false) }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}
