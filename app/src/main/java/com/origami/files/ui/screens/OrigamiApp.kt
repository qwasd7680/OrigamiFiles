package com.origami.files.ui.screens

import androidx.compose.ui.res.stringResource
import com.origami.files.R
import com.origami.files.i18n.AppLanguage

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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.origami.files.data.ClipboardMode
import com.origami.files.data.FileFormatters
import com.origami.files.data.MediaFolderKind
import com.origami.files.data.MediaLibraryFolderStore
import com.origami.files.data.StorageInsightKind
import com.origami.files.data.TransferStatus
import com.origami.files.media.PlaybackBridge
import com.origami.files.ui.components.AppDestination
import com.origami.files.ui.components.BannerHost
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.LocalHazeState
import com.origami.files.ui.components.OrigamiBottomNav
import com.origami.files.ui.components.OrigamiNavRail
import com.origami.files.ui.components.WavyMeter
import com.origami.files.data.StorageRepository.ModuleLaunchResult
import com.origami.files.ui.screens.preview.ApkAnalyzerScreen
import com.origami.files.ui.screens.preview.ApkPreviewSheet
import com.origami.files.ui.screens.preview.ApkToolkitScreen
import com.origami.files.ui.screens.preview.CodeTextPreviewScreen
import com.origami.files.ui.screens.preview.ImagePreviewScreen
import com.origami.files.ui.screens.preview.MediaPreviewScreen
import com.origami.files.ui.screens.preview.OfficePreviewScreen
import com.origami.files.ui.screens.preview.RootModuleSheet
import com.origami.files.ui.screens.preview.VideoPreviewScreen
import com.origami.files.ui.screens.preview.PdfPreviewScreen
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.TabAnimation
import com.origami.files.ui.theme.currentSurfaceColor
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

private enum class SettingsSubPage {
    NONE,
    APPEARANCE,
    LYRIC_TIMING,
    ABOUT,
}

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
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val playbackHistoryCount by viewModel.settings.playbackHistoryCount.collectAsStateWithLifecycle()
    val settingsSubPage = when {
        showAppearance -> SettingsSubPage.APPEARANCE
        showLyricTiming -> SettingsSubPage.LYRIC_TIMING
        showAbout -> SettingsSubPage.ABOUT
        else -> SettingsSubPage.NONE
    }
    val editingSmb by viewModel.connections.editingSmbSheet.collectAsStateWithLifecycle()
    val activePreview by viewModel.previews.activePreview.collectAsStateWithLifecycle()
    val banners by viewModel.banners.collectAsStateWithLifecycle()
    val inPip by PlaybackBridge.isInPipMode.collectAsStateWithLifecycle()
    val playerState by viewModel.playerLibrary.state.collectAsStateWithLifecycle()
    val videoMetadataState by viewModel.videoMetadata.state.collectAsStateWithLifecycle()
    val audioState by viewModel.audioPlayer.state.collectAsStateWithLifecycle()
    val startupUpdatePrompt by viewModel.startupUpdatePrompt.collectAsStateWithLifecycle()
    val playerMode = prefs.playerModeEnabled
    val lifecycleOwner = LocalLifecycleOwner.current

    // Persist active audio progress whenever app enters background (audio keeps playing)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.audioPlayer.flushProgressNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    OrigamiTheme(settings = prefs.themeSettings) {
        val spacing = AppTheme.spacing
        val isWide = spacing.viewMode.isDesktop
        val hazeState = rememberHazeState()
        val pageBg = currentSurfaceColor(SurfaceLevel.PAGE)
        val showMiniPlayer = playerMode && !inPip && activePreview == null && !editingSmb.first && audioState.hasActiveTrack
        val miniPlayerExtra = if (showMiniPlayer) spacing.miniPlayerHeight + spacing.miniPlayerGap else AppSpace.space0
        val bottomInset = (if (isWide) AppSpace.space16 else spacing.navBarHeight + spacing.navBarBottomPadding + AppSpace.space20) + miniPlayerExtra
        val contentBottomPadding = PaddingValues(bottom = bottomInset)
        val rootPath = viewModel.storageRepository.primaryRootPath()
        var pendingPlaylistTrackPath by remember { mutableStateOf<String?>(null) }
        var pendingOpenVideoGroupKey by remember { mutableStateOf<String?>(null) }
        val catalog by viewModel.playerLibrary.videoCatalog.collectAsStateWithLifecycle()

        val closeCurrentPreview: () -> Unit = {
            if (activePreview is PreviewRequest.Media && !playerMode) {
                viewModel.audioPlayer.stopAndClear()
            }
            viewModel.previews.closePreview()
        }

        // Hoist per-tab scroll states so switching tabs preserves scroll position instantly
        val homeListState = rememberLazyListState()
        val browserListState = rememberLazyListState()
        val browserGridState = rememberLazyGridState()
        var lastAppliedBrowserLocation by remember { mutableStateOf("") }
        val categoriesListState = rememberLazyListState()
        val settingsListState = rememberLazyListState()
        val playerHomeListState = rememberLazyListState()
        val playerVideoListState = rememberLazyListState()
        val playerMusicListState = rememberLazyListState()
        val hasTopLevelOverlay = activePreview != null || editingSmb.first || playerState.folderPicker.isOpen

        BackHandler(
            enabled = activePreview != null || editingSmb.first || playerState.folderPicker.isOpen || showAppearance || showLyricTiming || showAbout || destination != AppDestination.HOME || editMode,
        ) {
            when {
                activePreview != null -> closeCurrentPreview()
                editingSmb.first -> viewModel.connections.closeSmbSheet()
                playerState.folderPicker.isOpen -> viewModel.playerLibrary.closeFolderPicker()
                showAppearance -> viewModel.settings.closeAppearanceScreen()
                showLyricTiming -> viewModel.settings.closeLyricTimingScreen()
                showAbout -> viewModel.settings.closeAboutScreen()
                playerMode && (destination == AppDestination.FILES || destination == AppDestination.CATEGORIES) -> {
                    viewModel.navigateTo(AppDestination.HOME)
                }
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
                    if (isWide && activePreview == null && !inPip) {
                        OrigamiNavRail(
                            current = destination,
                            onSelect = viewModel::navigateTo,
                            playerMode = playerMode,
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
                                    fadeIn(tween(AppDurations.OVERLAY_EXIT_MS, easing = AppEasing.easeInOut)) togetherWith
                                        fadeOut(tween(AppDurations.TAB_EXIT_MS, easing = AppEasing.easeInOut))
                                } else {
                                    val forward = targetState.first.ordinal > initialState.first.ordinal ||
                                        (targetState.first == initialState.first && targetState.second != SettingsSubPage.NONE && initialState.second == SettingsSubPage.NONE)
                                    (slideInHorizontally(tween(AppDurations.OVERLAY_ENTER_MS, easing = AppEasing.emphasizedDecelerate)) { if (forward) it / 12 else -it / 12 } + fadeIn(tween(AppDurations.SHORT_MS))) togetherWith
                                        (slideOutHorizontally(tween(AppDurations.PRESS_MS, easing = AppEasing.standardAccelerate)) { if (forward) -it / 16 else it / 16 } + fadeOut(tween(AppDurations.FAST_FADE_MS)))
                                }
                            },
                            label = "mainContent",
                        ) { (dest, subPage) ->
                            when {
                                dest == AppDestination.SETTINGS && subPage == SettingsSubPage.APPEARANCE -> AppearanceScreen(
                                    settings = prefs.themeSettings,
                                    onUpdateTheme = viewModel.settings::updateTheme,
                                    onBack = viewModel.settings::closeAppearanceScreen,
                                    bottomPadding = contentBottomPadding,
                                )
                                dest == AppDestination.SETTINGS && subPage == SettingsSubPage.LYRIC_TIMING -> LyricTimingScreen(
                                    enabled = prefs.autoLyricTiming,
                                    onToggleEnabled = viewModel.settings::setAutoLyricTiming,
                                    onOpenUrl = viewModel::openExternalUrl,
                                    onShowBanner = viewModel::showBanner,
                                    onBack = viewModel.settings::closeLyricTimingScreen,
                                    bottomPadding = contentBottomPadding,
                                )
                                dest == AppDestination.SETTINGS && subPage == SettingsSubPage.ABOUT -> AboutScreen(
                                    updateState = updateState,
                                    onBack = viewModel.settings::closeAboutScreen,
                                    onCheckUpdate = { viewModel.checkForUpdates(openAboutIfAvailable = false) },
                                    onDownloadUpdate = viewModel::downloadAndInstallUpdate,
                                    onCancelDownload = viewModel::cancelUpdateDownload,
                                    onInstallUpdate = viewModel::installPackage,
                                    onOpenUrl = viewModel::openExternalUrl,
                                    onCopyText = viewModel::copyTextToSystemClipboard,
                                    bottomPadding = contentBottomPadding,
                                )
                                dest == AppDestination.HOME && playerMode -> PlayerHomeScreen(
                                    state = playerState,
                                    mediaFolders = prefs.mediaLibraryFolders,
                                    homeVideoGroups = catalog.groups.take(12),
                                    scrapedVideoMetadata = videoMetadataState.metadataByKey,
                                    cardOrder = prefs.playerHomeCardOrder,
                                    hiddenCards = prefs.playerHiddenCards,
                                    editMode = editMode,
                                    onToggleEditMode = viewModel::toggleHomeEditMode,
                                    onMoveCard = viewModel.settings::movePlayerHomeCard,
                                    onToggleCardVisibility = viewModel.settings::togglePlayerHomeCardVisibility,
                                    hasAllFilesAccess = hasAccess,
                                    onRequestPermission = onRequestStoragePermission,
                                    onScanAll = viewModel.playerLibrary::scanAllFolders,
                                    onScanFolder = viewModel.playerLibrary::scanSingleFolder,
                                    onCancelScan = viewModel.playerLibrary::cancelScan,
                                    onOpenFolderPicker = viewModel.playerLibrary::openFolderPicker,
                                    onOpenFolderInPlayer = { folder ->
                                        val key = MediaLibraryFolderStore.normalizeKey(folder.path)
                                        if (folder.matchesVideo()) {
                                            viewModel.playerLibrary.selectVideoSource(key)
                                            viewModel.navigateTo(AppDestination.FILES)
                                        } else {
                                            viewModel.playerLibrary.selectMusicSource(key)
                                            viewModel.navigateTo(AppDestination.CATEGORIES)
                                        }
                                    },
                                    onRemoveFolder = viewModel.settings::removeMediaLibraryFolder,
                                    onPlayVideo = { video ->
                                        viewModel.previews.openFileItem(
                                            video,
                                            viewModel.playerLibrary.sameDirectorySiblingsFor(video),
                                        )
                                    },
                                    onOpenVideoGroup = { group ->
                                        viewModel.playerLibrary.selectVideoSource(PlayerBrowseState.SOURCE_ALL)
                                        pendingOpenVideoGroupKey = group.key
                                        viewModel.navigateTo(AppDestination.FILES)
                                    },
                                    onPlayMusic = { track, queue ->
                                        viewModel.previews.openAudioQueue(
                                            track,
                                            queue,
                                            viewModel.playerLibrary.allIndexedSidecars(),
                                        )
                                    },
                                    onShuffleMusic = {
                                        val shuffled = playerState.allMusic.shuffled()
                                        if (shuffled.isNotEmpty()) {
                                            viewModel.previews.openAudioQueue(
                                                shuffled.first(),
                                                shuffled,
                                                viewModel.playerLibrary.allIndexedSidecars(),
                                            )
                                        }
                                    },
                                    onSeeAllVideos = { viewModel.navigateTo(AppDestination.FILES) },
                                    onSeeAllMusic = { viewModel.navigateTo(AppDestination.CATEGORIES) },
                                    bottomPadding = contentBottomPadding,
                                    listState = playerHomeListState,
                                )
                                dest == AppDestination.HOME -> HomeScreen(
                                    volumes = volumes,
                                    categorySummaries = summaries,
                                    recentFiles = recentFiles,
                                    transferTasks = viewModel.transferTasks.collectAsStateWithLifecycle().value,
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
                                    onMoveCard = viewModel.settings::moveDashboardCard,
                                    onToggleCardVisibility = viewModel.settings::toggleCardVisibility,
                                    onSearchClick = { viewModel.openCategory(null) },
                                    onScanClick = viewModel.dashboard::toggleStorageScan,
                                    onOpenLargeFiles = { viewModel.dashboard.openStorageInsight(StorageInsightKind.LARGE_FILES) },
                                    onOpenCleanableFiles = { viewModel.dashboard.openStorageInsight(StorageInsightKind.CLEANABLE) },
                                    onCategoryClick = { viewModel.openCategory(it) },
                                    onVolumeClick = { viewModel.openDirectory(it.rootPath, fromHome = true) },
                                    onOpenPath = { path -> viewModel.openDirectory(path, fromHome = true) },
                                    onRecentClick = { viewModel.previews.openFileItem(it, recentFiles) },
                                    onShowAllRecent = { viewModel.openCategory(null) },
                                    onToggleHidden = viewModel.settings::setShowHiddenFiles,
                                    onToggleFtp = viewModel.settings::setFtpQuickToggle,
                                    onToggleRoot = viewModel::setRootModeEnabled,
                                    onOpenSmb = { cfg -> viewModel.openSmbConnection(cfg, "", fromHome = true) },
                                    onEditSmb = viewModel.connections::openEditSmbSheet,
                                    onAddSmb = viewModel.connections::openAddSmbSheet,
                                    onOpenTransfers = viewModel::openTransferSheet,
                                    hasAllFilesAccess = hasAccess,
                                    onRequestPermission = onRequestStoragePermission,
                                    bottomPadding = contentBottomPadding,
                                    listState = homeListState,
                                )
                                dest == AppDestination.FILES && playerMode -> PlayerVideoScreen(
                                    browse = playerState.videoBrowse,
                                    scanProgress = playerState.scanProgress,
                                    mediaFolders = prefs.mediaLibraryFolders,
                                    catalog = catalog,
                                    metadataState = videoMetadataState,
                                    scrapeConfig = prefs.videoScrapeConfig,
                                    offlineServerIds = playerState.offlineServerIds,
                                    isOverlayActive = hasTopLevelOverlay,
                                    initialOpenGroupKey = pendingOpenVideoGroupKey,
                                    onConsumeInitialOpenGroupKey = { pendingOpenVideoGroupKey = null },
                                    onSelectSource = viewModel.playerLibrary::selectVideoSource,
                                    onSearchQueryChange = viewModel.playerLibrary::setVideoSearchQuery,
                                    onScanAll = viewModel.playerLibrary::scanAllFolders,
                                    onCancelScan = viewModel.playerLibrary::cancelScan,
                                    onScrapeAll = { viewModel.videoMetadata.scrapeAll(forceRefresh = true) },
                                    onCancelScrape = viewModel.videoMetadata::cancelScrape,
                                    onScrapeGroup = viewModel.videoMetadata::scrapeSingleGroup,
                                    onOpenManualMatch = viewModel.videoMetadata::openManualMatch,
                                    onOpenScrapeSettings = viewModel.videoMetadata::openSettingsSheet,
                                    onOpenFolderPicker = { viewModel.playerLibrary.openFolderPicker(MediaFolderKind.VIDEO) },
                                    onPlayVideo = { video ->
                                        viewModel.previews.openFileItem(
                                            video,
                                            viewModel.playerLibrary.sameDirectorySiblingsFor(video),
                                        )
                                    },
                                    bottomPadding = contentBottomPadding,
                                    listState = playerVideoListState,
                                )
                                dest == AppDestination.FILES -> BrowserScreen(
                                    state = browser,
                                    rootPath = rootPath,
                                    rootModeEnabled = prefs.rootModeEnabled,
                                    smbConnections = prefs.smbConnections,
                                    pinnedFolders = prefs.pinnedFolders,
                                    onAddPinnedFolder = viewModel.settings::addPinnedFolder,
                                    onTogglePinnedFolder = viewModel.settings::togglePinnedFolder,
                                    onRemovePinnedFolder = viewModel.settings::removePinnedFolder,
                                    onMovePinnedFolder = viewModel.settings::movePinnedFolder,
                                    gridView = prefs.gridViewEnabled,
                                    sortField = prefs.sortField,
                                    sortAscending = prefs.sortAscending,
                                    clipboard = clipboard,
                                    onNavigateUp = { viewModel.navigateUpOrHome() },
                                    onOpenDirectory = { path -> viewModel.openDirectory(path) },
                                    onSwitchSourceDirectory = { path -> viewModel.openDirectory(path, asSourceRoot = true) },
                                    onOpenZipEntry = viewModel::openZipArchive,
                                    onOpenSmb = viewModel::openSmbConnection,
                                    onEditSmb = viewModel.connections::openEditSmbSheet,
                                    onAddSmb = viewModel.connections::openAddSmbSheet,
                                    onRefresh = viewModel::refreshBrowser,
                                    onToggleGridView = viewModel.settings::toggleGridView,
                                    onSetSort = viewModel.settings::setSort,
                                    onSearchActiveChange = viewModel.directory::setBrowserSearchActive,
                                    onSearchQueryChange = viewModel.directory::setBrowserSearchQuery,
                                    onOpenItem = viewModel.previews::openFileItem,
                                    onToggleSelect = viewModel.directory::toggleSelection,
                                    onSelectAll = viewModel.directory::selectAll,
                                    onClearSelection = viewModel.directory::clearSelection,
                                    onShowDetails = viewModel.details::showDetails,
                                    onCreateFolder = viewModel::createFolder,
                                    onCreateTextFile = viewModel::createTextFile,
                                    onRenameItem = viewModel::renameItem,
                                    onUploadFiles = viewModel::uploadFiles,
                                    onDownloadSmbItem = viewModel.connections::downloadSmbFile,
                                    onDownloadSelectedSmb = viewModel.connections::downloadSmbItems,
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
                                    lastAppliedLocationKey = lastAppliedBrowserLocation,
                                    onLocationScrollApplied = { lastAppliedBrowserLocation = it },
                                    getSavedScrollPosition = viewModel.browserScrollMemory::get,
                                    onSaveScrollPosition = viewModel.browserScrollMemory::save,
                                )
                                dest == AppDestination.CATEGORIES && playerMode -> PlayerMusicScreen(
                                    browse = playerState.musicBrowse,
                                    scanProgress = playerState.scanProgress,
                                    mediaFolders = prefs.mediaLibraryFolders,
                                    offlineServerIds = playerState.offlineServerIds,
                                    isOverlayActive = hasTopLevelOverlay,
                                    playlists = playerState.playlists,
                                    allMusicTracks = playerState.allMusic,
                                    activeTrackPath = audioState.currentTrack?.path,
                                    onSelectSource = viewModel.playerLibrary::selectMusicSource,
                                    onSearchQueryChange = viewModel.playerLibrary::setMusicSearchQuery,
                                    onScanAll = viewModel.playerLibrary::scanAllFolders,
                                    onCancelScan = viewModel.playerLibrary::cancelScan,
                                    onOpenFolderPicker = { viewModel.playerLibrary.openFolderPicker(MediaFolderKind.MUSIC) },
                                    onPlayMusic = { track, queue ->
                                        viewModel.previews.openAudioQueue(
                                            track,
                                            queue,
                                            viewModel.playerLibrary.allIndexedSidecars(),
                                        )
                                    },
                                    onCreatePlaylist = { name, initial ->
                                        viewModel.playerLibrary.createPlaylist(name, initial)
                                    },
                                    onRenamePlaylist = viewModel.playerLibrary::renamePlaylist,
                                    onDeletePlaylist = viewModel.playerLibrary::deletePlaylist,
                                    onAddTracksToPlaylist = viewModel.playerLibrary::addTracksToPlaylist,
                                    onRemoveTrackFromPlaylist = viewModel.playerLibrary::removeTrackFromPlaylist,
                                    bottomPadding = contentBottomPadding,
                                    listState = playerMusicListState,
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
                                    onSearchQueryChange = viewModel.categories::setCategorySearchQuery,
                                    onToggleGridView = viewModel.settings::toggleGridView,
                                    onSetSort = viewModel.settings::setSort,
                                    onOpenItem = viewModel.previews::openFileItem,
                                    onShowDetails = viewModel.details::showDetails,
                                    bottomPadding = contentBottomPadding,
                                    listState = categoriesListState,
                                )
                                dest == AppDestination.SETTINGS -> SettingsScreen(
                                    preferences = prefs,
                                    hasAllFilesAccess = hasAccess,
                                    updateState = updateState,
                                    playbackHistoryCount = playbackHistoryCount,
                                    currentLanguage = currentLanguage,
                                    onSelectLanguage = onSelectLanguage,
                                    onOpenAppearance = viewModel.settings::openAppearanceScreen,
                                    onTogglePlayerMode = { enabled ->
                                        if (!enabled && activePreview == null && audioState.hasActiveTrack) {
                                            viewModel.audioPlayer.stopAndClear()
                                        }
                                        viewModel.settings.setPlayerModeEnabled(enabled)
                                    },
                                    onToggleFilterShortAudio = viewModel.settings::setPlayerFilterShortAudio,
                                    onToggleOnlineLyrics = viewModel.settings::setOnlineLyricsEnabled,
                                    onToggleStrictRubyRomanization = viewModel.settings::setStrictRubyRomanization,
                                    onOpenLyricTiming = viewModel.settings::openLyricTimingScreen,
                                    onOpenVideoScrapeSettings = viewModel.videoMetadata::openSettingsSheet,
                                    onManageMediaFolders = { viewModel.playerLibrary.openFolderPicker(MediaFolderKind.BOTH) },
                                    onToggleShowHidden = viewModel.settings::setShowHiddenFiles,
                                    onToggleGridView = viewModel.settings::toggleGridView,
                                    onToggleSmartNumericSort = viewModel.settings::setSmartNumericSort,
                                    onTogglePlaybackHistory = viewModel.settings::setPlaybackHistoryEnabled,
                                    onSelectPlaybackHistoryRetention = viewModel.settings::setPlaybackHistoryRetentionDays,
                                    onClearPlaybackHistory = viewModel.settings::clearPlaybackHistory,
                                    onToggleRootMode = viewModel::setRootModeEnabled,
                                    onAddSmb = viewModel.connections::openAddSmbSheet,
                                    onRequestStoragePermission = onRequestStoragePermission,
                                    onOpenTransfers = viewModel::openTransferSheet,
                                    onOpenAbout = viewModel.settings::openAboutScreen,
                                    onCheckUpdate = { viewModel.checkForUpdates(openAboutIfAvailable = true) },
                                    onToggleAutoCheckUpdates = viewModel.settings::setAutoCheckUpdates,
                                    bottomPadding = contentBottomPadding,
                                    listState = settingsListState,
                                )
                            }
                        }
                    }
                }

                LiveTransferPill(viewModel, visible = !playerMode && !inPip && !showTransfers && activePreview == null && !editingSmb.first)
                LiveUpdatePill(
                    viewModel = viewModel,
                    updateState = updateState,
                    miniPlayerVisible = showMiniPlayer,
                    visible = !inPip &&
                        !showTransfers &&
                        activePreview == null &&
                        !editingSmb.first &&
                        startupUpdatePrompt == null &&
                        !(destination == AppDestination.SETTINGS && settingsSubPage == SettingsSubPage.ABOUT),
                )

                // Bottom Floating Mini Player + Floating/Docked Nav
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AnimatedVisibility(
                        visible = showMiniPlayer,
                        enter = slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                        exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (isWide) Modifier.navigationBarsPadding() else Modifier)
                                .padding(
                                    start = spacing.navBarEdgeMargin,
                                    end = spacing.navBarEdgeMargin,
                                    bottom = if (isWide) spacing.navBarBottomPadding else spacing.miniPlayerGap,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            PlayerMiniPlayerBar(
                                audioState = audioState,
                                onExpand = {
                                    val track = audioState.currentTrack
                                    val lib = audioState.library
                                    if (track != null && lib != null) {
                                        viewModel.previews.reopenActiveAudio(track, lib)
                                    }
                                },
                                onTogglePlay = viewModel.audioPlayer::togglePlayPause,
                                onNext = { viewModel.audioPlayer.advanceTrack(manual = true) },
                                onPrevious = viewModel.audioPlayer::previousTrack,
                                onStop = viewModel.audioPlayer::stopAndClear,
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = !inPip && !isWide && activePreview == null && !editingSmb.first && !(!playerMode && destination == AppDestination.FILES && browser.inSelectionMode),
                        enter = slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                        exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
                    ) {
                        OrigamiBottomNav(
                            current = destination,
                            onSelect = viewModel::navigateTo,
                            playerMode = playerMode,
                        )
                    }
                }

                // Fullscreen Multi-Format Preview Overlays
                // Clear LocalHazeState so fullscreen previews never sample the underlying tab's file list through glass pills
                val fullscreenPreview = activePreview?.takeUnless { it is PreviewRequest.Apk || it is PreviewRequest.RootModule }
                CompositionLocalProvider(LocalHazeState provides null) {
                AnimatedContent(
                    targetState = fullscreenPreview,
                    transitionSpec = {
                        val isAudioEnter = targetState is PreviewRequest.Media && initialState == null
                        val isAudioExit = targetState == null && initialState is PreviewRequest.Media
                        when {
                            isAudioEnter ->
                                (slideInVertically(AppSprings.openContainer()) { it / 5 } +
                                    fadeIn(tween(240, easing = AppEasing.emphasizedDecelerate))) togetherWith
                                    fadeOut(tween(150))
                            isAudioExit ->
                                fadeIn(tween(180)) togetherWith
                                    (slideOutVertically(tween(220, easing = AppEasing.standardAccelerate)) { it / 6 } +
                                        fadeOut(tween(190)))
                            else ->
                                (fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) + scaleIn(tween(AppDurations.OVERLAY_ENTER_MS), initialScale = 0.96f)) togetherWith
                                    (fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)) + scaleOut(tween(AppDurations.OVERLAY_EXIT_MS), targetScale = 0.98f))
                        }
                    },
                    label = "fullscreenPreview",
                ) { preview ->
                    if (preview != null) {
                        BackHandler(onBack = closeCurrentPreview)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .semantics(mergeDescendants = false) { isTraversalGroup = true }
                                .pointerInput(Unit) {},
                        ) {
                            when (preview) {
                                is PreviewRequest.Image -> ImagePreviewScreen(
                                    items = preview.items,
                                    initialIndex = preview.initialIndex,
                                    onClose = viewModel.previews::closePreview,
                                    onShare = { viewModel.sharePaths(listOf(it.path)) },
                                    onDownloadSmb = viewModel.connections::downloadSmbFile,
                                    onShowDetails = viewModel.details::showDetails,
                                )
                                is PreviewRequest.Video -> VideoPreviewScreen(
                                    initial = preview.item,
                                    library = preview.library,
                                    remoteFiles = viewModel.remoteFiles,
                                    historyStore = viewModel.playbackHistoryStore,
                                    historyEnabled = prefs.playbackHistoryEnabled,
                                    historyRetentionDays = prefs.playbackHistoryRetentionDays,
                                    onClose = viewModel.previews::closePreview,
                                    onExternal = { video ->
                                        if (video.isRemoteSmb) {
                                            viewModel.previews.closePreview()
                                            viewModel.previews.openRemoteViaTempCache(video, forceExternal = true)
                                        } else if (!viewModel.storageRepository.openWithExternalApp(video.path)) {
                                            viewModel.showBanner(viewModel.getApplication<android.app.Application>().getString(R.string.banner_no_app_player))
                                        }
                                    },
                                )
                                is PreviewRequest.Media -> MediaPreviewScreen(
                                    audioManager = viewModel.audioPlayer,
                                    keepAliveOnClose = playerMode,
                                    lyricTranslation = prefs.lyricTranslation,
                                    onLyricTranslationChange = viewModel.settings::setLyricTranslation,
                                    strictRubyRomanization = prefs.strictRubyRomanization,
                                    autoLyricTiming = prefs.autoLyricTiming,
                                    onClose = closeCurrentPreview,
                                    onOpenExternal = if (!playerMode) {
                                        { audio ->
                                            viewModel.audioPlayer.stopAndClear()
                                            viewModel.previews.closePreview()
                                            if (audio.isRemoteSmb) {
                                                viewModel.previews.openRemoteViaTempCache(audio, forceExternal = true)
                                            } else {
                                                viewModel.storageRepository.openWithExternalApp(audio.path)
                                            }
                                        }
                                    } else null,
                                    onAddToPlaylist = if (playerMode) {
                                        { audio -> pendingPlaylistTrackPath = audio.path }
                                    } else null,
                                )
                                is PreviewRequest.Pdf -> PdfPreviewScreen(
                                    item = preview.item,
                                    remoteLoader = preview.remoteLoader,
                                    onClose = viewModel.previews::closePreview,
                                    onOpenExternal = { pdf ->
                                        if (!viewModel.storageRepository.openWithExternalApp(pdf.path)) {
                                            viewModel.showBanner(viewModel.getApplication<android.app.Application>().getString(R.string.banner_no_app_pdf))
                                        }
                                    },
                                )
                                is PreviewRequest.Office -> OfficePreviewScreen(
                                    item = preview.item,
                                    remoteLoader = preview.remoteLoader,
                                    onClose = viewModel.previews::closePreview,
                                    onOpenExternal = { doc ->
                                        if (!viewModel.storageRepository.openWithExternalApp(doc.path)) {
                                            viewModel.showBanner(viewModel.getApplication<android.app.Application>().getString(R.string.banner_no_app_doc))
                                        }
                                    },
                                )
                                is PreviewRequest.TextCode -> CodeTextPreviewScreen(
                                    item = preview.item,
                                    remoteFiles = viewModel.remoteFiles,
                                    rootRepository = viewModel.rootRepository,
                                    forcePreview = preview.forcePreview,
                                    onSaved = { viewModel.onTextSaved(preview.item) },
                                    onError = { viewModel.showBanner(it, com.origami.files.data.BannerTone.ERROR) },
                                    onClose = viewModel.previews::closePreview,
                                )
                                is PreviewRequest.ApkAnalysis -> ApkAnalyzerScreen(
                                    item = preview.item,
                                    analyzeLocal = { preview.loader() },
                                    onInstall = { prepared -> viewModel.installPackage(prepared.path) },
                                    onOpenToolkit = { prepared -> viewModel.previews.openApkToolkit(prepared) },
                                    onBrowseArchive = { prepared -> viewModel.previews.openZipDirect(prepared) },
                                    onCopyText = { label, text -> viewModel.copyTextToSystemClipboard(label, text) },
                                    onClose = viewModel.previews::closePreview,
                                )
                                is PreviewRequest.ApkToolkit -> ApkToolkitScreen(
                                    item = preview.item,
                                    keystoreManager = viewModel.apkKeystoreManager,
                                    prepareLocalApk = { preview.loader() },
                                    onInstallOutput = { outFile -> viewModel.installPackage(outFile.absolutePath) },
                                    onAnalyzeOutput = { outFile -> viewModel.previews.openApkAnalysisForFile(outFile) },
                                    onLocateOutput = { outFile ->
                                        viewModel.previews.closePreview()
                                        outFile.parent?.let { parentDir -> viewModel.openDirectory(parentDir) }
                                    },
                                    onOutputCreated = viewModel::onApkOutputCreated,
                                    onClose = viewModel.previews::closePreview,
                                )
                                else -> {}
                            }
                        }
                    }
                }
                }

                // APK Preview Sheet rendered directly as ModalBottomSheet
                (activePreview as? PreviewRequest.Apk)?.let { apkPreview ->
                    ApkPreviewSheet(
                        item = apkPreview.item,
                        metadata = apkPreview.metadata,
                        onInstall = { viewModel.installPackage(apkPreview.item.path) },
                        onAnalyze = { viewModel.previews.openApkAnalysis(apkPreview.item) },
                        onOpenToolkit = { viewModel.previews.openApkToolkit(apkPreview.item) },
                        onBrowseArchive = { viewModel.previews.openZipDirect(apkPreview.item) },
                        onDismiss = viewModel.previews::closePreview,
                    )
                }

                // Root Module Preview Sheet (KernelSU / SukiSU / APatch / Magisk)
                (activePreview as? PreviewRequest.RootModule)?.let { modPreview ->
                    val managers = remember(modPreview.item.path) {
                        viewModel.storageRepository.detectInstalledRootManagers()
                    }
                    RootModuleSheet(
                        item = modPreview.item,
                        info = modPreview.info,
                        managers = managers,
                        onInstallWithManager = { pkg ->
                            when (viewModel.storageRepository.openModuleWithManager(modPreview.item.path, pkg)) {
                                ModuleLaunchResult.LAUNCHED_DIRECT -> Unit
                                ModuleLaunchResult.LAUNCHED_CHOOSER ->
                                    if (managers.isEmpty()) {
                                        viewModel.showBanner(viewModel.getApplication<android.app.Application>().getString(R.string.banner_module_chooser_hint), com.origami.files.data.BannerTone.INFO)
                                    }
                                ModuleLaunchResult.FAILED ->
                                    viewModel.showBanner(viewModel.getApplication<android.app.Application>().getString(R.string.banner_module_no_manager), com.origami.files.data.BannerTone.WARNING)
                            }
                        },
                        onBrowseZip = { viewModel.previews.openZipDirect(modPreview.item) },
                        onExtractZip = { viewModel.extractZipItem(modPreview.item) },
                        onDismiss = viewModel.previews::closePreview,
                    )
                }

                // Add currently playing track to a user playlist (Origami Player mode)
                if (playerMode) {
                    pendingPlaylistTrackPath?.let { trackPath ->
                        AddTrackToPlaylistSheet(
                            playlists = playerState.playlists,
                            trackPath = trackPath,
                            onSelectPlaylist = { playlistId ->
                                viewModel.playerLibrary.addTrackToPlaylist(playlistId, trackPath)
                                pendingPlaylistTrackPath = null
                            },
                            onCreateAndAdd = { name ->
                                viewModel.playerLibrary.createPlaylist(name, listOf(trackPath))
                                pendingPlaylistTrackPath = null
                            },
                            onDismiss = { pendingPlaylistTrackPath = null },
                        )
                    }
                }

                // Manual Video Metadata Search & Match Sheet
                videoMetadataState.manualMatchTarget?.let { target ->
                    VideoMetadataSearchSheet(
                        target = target,
                        hasExistingMatch = target.key in videoMetadataState.metadataByKey,
                        hasTmdbKey = prefs.videoScrapeConfig.hasTmdbKey,
                        searchState = videoMetadataState.searchState,
                        onQueryChange = viewModel.videoMetadata::updateSearchQuery,
                        onFilterChange = viewModel.videoMetadata::updateSearchMediaTypeFilter,
                        onSearch = { q -> viewModel.videoMetadata.searchCandidates(q) },
                        onSelectCandidate = viewModel.videoMetadata::applyCandidate,
                        onClearMatch = { viewModel.videoMetadata.clearMetadataFor(target.key) },
                        onOpenScrapeSettings = viewModel.videoMetadata::openSettingsSheet,
                        onDismiss = viewModel.videoMetadata::closeManualMatch,
                    )
                }

                // Video Scraping Settings Sheet (TMDB Key / Proxy / Bangumi / TVMaze / NFO / Cache)
                if (videoMetadataState.showSettingsSheet) {
                    VideoScrapeSettingsSheet(
                        config = prefs.videoScrapeConfig,
                        cachedCount = videoMetadataState.metadataByKey.size,
                        isScraping = videoMetadataState.isScraping,
                        onSaveConfig = viewModel.settings::updateVideoScrapeConfig,
                        onTestTmdb = viewModel.videoMetadata::testTmdbConfig,
                        onScrapeAllNow = { draft -> viewModel.videoMetadata.scrapeAll(forceRefresh = true, config = draft) },
                        onClearCache = viewModel.videoMetadata::clearAllCache,
                        onDismiss = viewModel.videoMetadata::closeSettingsSheet,
                    )
                }

                // Media Library Folder Picker Sheet (Origami Player mode)
                if (playerState.folderPicker.isOpen) {
                    AddMediaFolderSheet(
                        rootPath = rootPath,
                        pickerState = playerState.folderPicker,
                        savedFolders = prefs.mediaLibraryFolders,
                        folderCounts = playerState.folderCounts,
                        offlineServerIds = playerState.offlineServerIds,
                        remoteServers = prefs.smbConnections,
                        onSwitchMode = viewModel.playerLibrary::switchPickerMode,
                        onSelectServer = viewModel.playerLibrary::selectPickerServer,
                        onAddRemoteServer = {
                            viewModel.playerLibrary.closeFolderPicker()
                            viewModel.connections.openAddSmbSheet()
                        },
                        onEnterFolder = viewModel.playerLibrary::enterPickerFolder,
                        onNavigateUp = viewModel.playerLibrary::navigateUpPickerFolder,
                        onRetry = viewModel.playerLibrary::loadPickerFolders,
                        onConfirmAdd = { kind ->
                            val built = viewModel.playerLibrary.buildCurrentPickerFolder(kind)
                            if (built != null) {
                                viewModel.settings.addMediaLibraryFolder(built)
                                viewModel.playerLibrary.closeFolderPicker()
                            }
                        },
                        onScanFolder = { folder ->
                            viewModel.playerLibrary.scanSingleFolder(folder)
                        },
                        onCycleFolderKind = { folder ->
                            val next = when (folder.kind) {
                                MediaFolderKind.BOTH -> MediaFolderKind.VIDEO
                                MediaFolderKind.VIDEO -> MediaFolderKind.MUSIC
                                MediaFolderKind.MUSIC -> MediaFolderKind.BOTH
                            }
                            viewModel.settings.updateMediaLibraryFolderKind(folder.path, next)
                        },
                        onRemoveFolder = viewModel.settings::removeMediaLibraryFolder,
                        onDismiss = viewModel.playerLibrary::closeFolderPicker,
                    )
                }

                // File Details Snap Sheet
                detailItem?.let { item ->
                    FileDetailSheet(
                        item = item,
                        exif = detailExif,
                        mediaMeta = detailMediaMeta,
                        onPreview = {
                            if (item.category != FileCategory.IMAGE) {
                                viewModel.previews.openTextPreview(item)
                            } else if (activePreview !is PreviewRequest.Image) {
                                val siblings = when (destination) {
                                    AppDestination.CATEGORIES -> categoryFiles
                                    AppDestination.FILES -> browser.items
                                    else -> listOf(item)
                                }
                                viewModel.previews.openFileItem(item, siblings)
                            }
                        },
                        onOpen = {
                            if (item.isDirectory) viewModel.previews.openFileItem(item)
                            else viewModel.previews.openExternally(item)
                        },
                        onShare = { viewModel.sharePaths(listOf(item.path)) },
                        onDownloadSmb = if (item.isRemoteSmb) {
                            { viewModel.connections.downloadSmbFile(item) }
                        } else null,
                        onRename = { viewModel.renameItem(item, it) },
                        onDelete = {
                            val kind = activeInsightKind
                            if (kind != null) viewModel.deleteScanned(listOf(item), kind)
                            else viewModel.deletePaths(listOf(item.path))
                        },
                        onExtractZip = { viewModel.extractZipItem(item) },
                        onAnalyzeApk = if (item.isApkPackage) {
                            { viewModel.previews.openApkAnalysis(item) }
                        } else null,
                        onOpenApkToolkit = if (item.isApkPackage) {
                            { viewModel.previews.openApkToolkit(item) }
                        } else null,
                        onCopyPath = { viewModel.copyTextToSystemClipboard(viewModel.getApplication<android.app.Application>().getString(R.string.detail_path), item.path) },
                        onDismiss = viewModel.details::dismissDetails,
                    )
                }

                // Transfer Tasks Sheet
                if (showTransfers) {
                    TransferSheet(
                        tasks = viewModel.transferTasks.collectAsStateWithLifecycle().value,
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
                        onRescan = viewModel.dashboard::triggerStorageScan,
                        onOpenItem = viewModel.previews::openFileItem,
                        onShowDetails = viewModel.details::showDetails,
                        onDeleteScanned = viewModel::deleteScanned,
                        onDismiss = viewModel.dashboard::closeStorageInsight,
                    )
                }

                // Remote Server Add / Edit Full-Screen Page (zero sheet drag-scroll conflict)
                AnimatedVisibility(
                    visible = editingSmb.first,
                    enter = slideInVertically(AppSprings.openContainer()) { it / 6 } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                    exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it / 6 } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics(mergeDescendants = false) { isTraversalGroup = true }
                            .pointerInput(Unit) {},
                    ) {
                        // Preserve the outgoing form only while it is animating away.
                        var outgoing by remember { mutableStateOf(editingSmb.second) }
                        val initial = if (editingSmb.first) editingSmb.second else outgoing
                        if (editingSmb.first) androidx.compose.runtime.SideEffect { outgoing = initial }
                        SmbConnectionSheet(
                            initial = initial,
                            onTest = viewModel.connections::testSmbConnection,
                            onSave = { cfg, openNow -> viewModel.connections.saveSmbConnection(cfg, openNow) },
                            onDelete = initial?.let { { id -> viewModel.connections.deleteSmbConnection(id) } },
                            onDismiss = viewModel.connections::closeSmbSheet,
                        )
                    }
                }

                var dismissRecovery by remember(prefs.connectionStorageError) { mutableStateOf(false) }
                var confirmReset by remember(prefs.connectionStorageError) { mutableStateOf(false) }
                if (prefs.connectionStorageError && !dismissRecovery) {
                    AlertDialog(
                        onDismissRequest = { dismissRecovery = true },
                        shape = AppShapes.Card,
                        title = { Text(stringResource(R.string.banner_conn_read_fail)) },
                        text = { Text(stringResource(if (confirmReset) R.string.reset_connection_warning else R.string.connection_recovery_hint)) },
                        confirmButton = {
                            if (confirmReset) {
                                TextButton(onClick = { confirmReset = false; viewModel.resetConnectionStorage() }) {
                                    Text(stringResource(R.string.reset_connections))
                                }
                            } else {
                                TextButton(onClick = { viewModel.preferencesRepository.retryConnections() }) {
                                    Text(stringResource(R.string.connection_retry))
                                }
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmReset = !confirmReset }) {
                                Text(stringResource(if (confirmReset) R.string.common_cancel else R.string.reset_connections))
                            }
                        },
                    )
                }

                val hostConfirmation by viewModel.remoteFiles.hostConfirmation.collectAsStateWithLifecycle()
                hostConfirmation?.let { request ->
                    AlertDialog(
                        onDismissRequest = { request.answer(false) },
                        shape = AppShapes.Card,
                        title = { Text(stringResource(if (request.previous == null) R.string.sftp_confirm_title_new else R.string.sftp_confirm_title_changed)) },
                        text = {
                            val prevText = request.previous?.let { stringResource(R.string.sftp_prev_fp, it) }
                            val currText = stringResource(R.string.sftp_curr_fp, request.fingerprint)
                            val bodyText = stringResource(R.string.sftp_confirm_body)
                            Text(buildString {
                                appendLine(request.endpoint)
                                prevText?.let { appendLine(it) }
                                appendLine(currText)
                                append(bodyText)
                            })
                        },
                        confirmButton = {
                            TextButton(onClick = { request.answer(true) }) {
                                Text(stringResource(if (request.previous == null) R.string.sftp_trust_new else R.string.sftp_trust_changed))
                            }
                        },
                        dismissButton = { TextButton(onClick = { request.answer(false) }) { Text(stringResource(R.string.common_cancel)) } },
                    )
                }

                // Automatic Startup Update Dialog
                if (!inPip) {
                    startupUpdatePrompt?.let { release ->
                        StartupUpdateDialog(
                            release = release,
                            updateState = updateState,
                            onDownloadUpdate = viewModel::downloadAndInstallUpdate,
                            onCancelDownload = viewModel::cancelUpdateDownload,
                            onRunInBackground = viewModel::runUpdateDownloadInBackground,
                            onInstallUpdate = viewModel::installPackage,
                            onOpenUrl = viewModel::openExternalUrl,
                            onDismiss = viewModel::dismissStartupUpdatePrompt,
                        )
                    }
                }

                // Top Glass Notification Banners (hidden inside PiP window)
                if (!inPip) {
                    BannerHost(
                        banners = banners,
                        onDismiss = viewModel::dismissBanner,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.LiveTransferPill(viewModel: MainViewModel, visible: Boolean) {
    val spacing = AppTheme.spacing
    val isWide = spacing.viewMode.isDesktop
    val transferTasks by viewModel.transferTasks.collectAsStateWithLifecycle()
    // Global Floating Live Transfer Progress Pill
    val activeTransfer = transferTasks.firstOrNull { it.status == TransferStatus.RUNNING }
    AnimatedVisibility(
        visible = activeTransfer != null && visible,
        enter = slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
        exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(
                horizontal = AppSpace.space20,
                vertical = if (isWide) AppSpace.space18 else spacing.navBarHeight + spacing.navBarBottomPadding + AppSpace.space12,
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
                        .padding(horizontal = AppSpace.space16, vertical = AppSpace.space10),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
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
}

@Composable
private fun BoxScope.LiveUpdatePill(
    viewModel: MainViewModel,
    updateState: com.origami.files.data.AppUpdateState,
    miniPlayerVisible: Boolean,
    visible: Boolean,
) {
    val spacing = AppTheme.spacing
    val isWide = spacing.viewMode.isDesktop
    val transferTasks by viewModel.transferTasks.collectAsStateWithLifecycle()
    val hasActiveTransfer = transferTasks.any { it.status == TransferStatus.RUNNING }
    val downloading = updateState as? com.origami.files.data.AppUpdateState.Downloading
    val bottomPadding = (if (isWide) AppSpace.space18 else spacing.navBarHeight + spacing.navBarBottomPadding + AppSpace.space12) +
        if (miniPlayerVisible) 76.dp else 0.dp
    AnimatedVisibility(
        visible = downloading != null && visible && !hasActiveTransfer,
        enter = slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
        exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(
                start = AppSpace.space20,
                end = AppSpace.space20,
                bottom = bottomPadding,
            ),
    ) {
        downloading?.let { dl ->
            val pct = (dl.progress * 100f).toInt().coerceIn(0, 100)
            GlassSurface(
                shape = AppShapes.Xl,
                preset = GlassPreset.PILL,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.openUpdatePage() },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space16, vertical = AppSpace.space10),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.update_notif_downloading_title, dl.release.tagName),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = AppTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "$pct%",
                            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = AppTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                    WavyMeter(
                        progress = dl.progress,
                        amplitudeFraction = 0.8f,
                    )
                }
            }
        }
    }
}
