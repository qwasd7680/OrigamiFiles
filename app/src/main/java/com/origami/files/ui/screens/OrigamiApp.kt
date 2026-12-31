package com.origami.files.ui.screens

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.origami.files.R
import com.origami.files.data.AppPreferences
import com.origami.files.data.AppReleaseInfo
import com.origami.files.data.AppUpdateState
import com.origami.files.data.BannerTone
import com.origami.files.data.ClipboardMode
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.MediaFolderKind
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.MediaLibraryFolderStore
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.StorageInsightKind
import com.origami.files.data.StorageRepository.ModuleLaunchResult
import com.origami.files.data.TransferStatus
import com.origami.files.data.VideoScrapeConfig
import com.origami.files.i18n.AppLanguage
import com.origami.files.media.PlaybackBridge
import com.origami.files.ui.components.AppDestination
import com.origami.files.ui.components.BannerHost
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.LocalHazeState
import com.origami.files.ui.components.OrigamiBottomNav
import com.origami.files.ui.components.OrigamiNavRail
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.screens.preview.ApkAnalyzerScreen
import com.origami.files.ui.screens.preview.ApkPreviewSheet
import com.origami.files.ui.screens.preview.ApkToolkitScreen
import com.origami.files.ui.screens.preview.CodeTextPreviewScreen
import com.origami.files.ui.screens.preview.EpubPreviewScreen
import com.origami.files.ui.screens.preview.ImagePreviewScreen
import com.origami.files.ui.screens.preview.MediaPreviewScreen
import com.origami.files.ui.screens.preview.OfficePreviewScreen
import com.origami.files.ui.screens.preview.PdfPreviewScreen
import com.origami.files.ui.screens.preview.RootModuleSheet
import com.origami.files.ui.screens.preview.VideoPreviewScreen
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.TabAnimation
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.toTabular
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
fun OrigamiApp(
    viewModel: MainViewModel,
    onRequestStoragePermission: () -> Unit,
    currentLanguage: AppLanguage = AppLanguage.SYSTEM,
    onSelectLanguage: (AppLanguage) -> Unit = {},
) {
    // Lightweight shell-level state only. Route and sheet streams are collected inside their hosts.
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val destination by viewModel.currentDestination.collectAsStateWithLifecycle()
    val hasAccess by viewModel.hasAllFilesAccess.collectAsStateWithLifecycle()
    val editMode by viewModel.homeEditMode.collectAsStateWithLifecycle()
    val showTransfers by viewModel.showTransferSheet.collectAsStateWithLifecycle()
    val showAppearance by viewModel.settings.showAppearanceScreen.collectAsStateWithLifecycle()
    val showAbout by viewModel.settings.showAboutScreen.collectAsStateWithLifecycle()
    val showLyricTiming by viewModel.settings.showLyricTimingScreen.collectAsStateWithLifecycle()
    val editingSmb by viewModel.connections.editingSmbSheet.collectAsStateWithLifecycle()
    val activePreview by viewModel.previews.activePreview.collectAsStateWithLifecycle()
    val inPip by PlaybackBridge.isInPipMode.collectAsStateWithLifecycle()
    val startupUpdatePrompt by viewModel.startupUpdatePrompt.collectAsStateWithLifecycle()

    // Derived boolean flows keep root OrigamiApp from recomposing on high-frequency updates.
    val hasActiveTrack by remember(viewModel.audioPlayer) {
        viewModel.audioPlayer.state.map { it.hasActiveTrack }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val browserInSelectionMode by remember(viewModel.browser) {
        viewModel.browser.map { it.inSelectionMode }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val folderPickerOpen by remember(viewModel.playerLibrary) {
        viewModel.playerLibrary.state.map { it.folderPicker.isOpen }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)

    var settingsPage by rememberSaveable(destination) { mutableStateOf(SettingsSubPage.NONE) }
    val settingsSubPage = when {
        showAppearance -> SettingsSubPage.APPEARANCE
        showLyricTiming -> SettingsSubPage.LYRIC_TIMING
        showAbout -> SettingsSubPage.ABOUT
        else -> settingsPage
    }
    val playerMode = prefs.playerModeEnabled
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) viewModel.audioPlayer.flushProgressNow()
        }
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
        val navBaseBottom = if (isWide) {
            AppSpace.space16
        } else {
            spacing.navBarHeight + spacing.navBarBottomPadding + AppSpace.space20
        }
        val contentBottomPadding = PaddingValues(bottom = navBaseBottom + miniExtra)
        val rootPath = viewModel.storageRepository.primaryRootPath()
        var pendingPlaylistTrackPath by remember { mutableStateOf<String?>(null) }
        var pendingOpenVideoGroupKey by remember { mutableStateOf<String?>(null) }
        var lastAppliedBrowserLocation by remember { mutableStateOf("") }
        val homeListState = rememberLazyListState()
        val browserListState = rememberLazyListState()
        val browserGridState = rememberLazyGridState()
        val categoryScrollStates = rememberSaveableStateHolder()
        val settingsListState = rememberLazyListState()
        val browsingSettingsState = rememberLazyListState()
        val playbackSettingsState = rememberLazyListState()
        val playerHomeListState = rememberLazyListState()
        val playerVideoListState = rememberLazyListState()
        val playerMusicListState = rememberLazyListState()
        val hasTopOverlay = activePreview != null || editingSmb.first || folderPickerOpen
        val closeCurrentPreview: () -> Unit = {
            if (activePreview is PreviewRequest.Media && !playerMode) viewModel.audioPlayer.stopAndClear()
            viewModel.previews.closePreview()
        }

        val shouldHandleBack = hasTopOverlay ||
            showAppearance ||
            showLyricTiming ||
            showAbout ||
            destination != AppDestination.HOME ||
            editMode
        BackHandler(enabled = shouldHandleBack) {
            when {
                activePreview != null -> closeCurrentPreview()
                editingSmb.first -> viewModel.connections.closeSmbSheet()
                folderPickerOpen -> viewModel.playerLibrary.closeFolderPicker()
                showAppearance -> viewModel.settings.closeAppearanceScreen()
                showLyricTiming -> viewModel.settings.closeLyricTimingScreen()
                showAbout -> viewModel.settings.closeAboutScreen()
                destination == AppDestination.SETTINGS && settingsPage != SettingsSubPage.NONE -> {
                    settingsPage = SettingsSubPage.NONE
                }
                playerMode && (destination == AppDestination.FILES || destination == AppDestination.CATEGORIES) -> {
                    viewModel.navigateTo(AppDestination.HOME)
                }
                destination == AppDestination.FILES -> viewModel.navigateUpOrHome()
                destination == AppDestination.CATEGORIES || destination == AppDestination.SETTINGS -> {
                    viewModel.navigateTo(AppDestination.HOME)
                }
                destination == AppDestination.HOME && editMode -> viewModel.toggleHomeEditMode()
            }
        }

        CompositionLocalProvider(LocalHazeState provides hazeState) {
            Box(Modifier.fillMaxSize().background(pageBg)) {
                Row(Modifier.fillMaxSize()) {
                    if (isWide && activePreview == null && !inPip) {
                        OrigamiNavRail(
                            current = destination,
                            onSelect = viewModel::navigateTo,
                            playerMode = playerMode,
                        )
                    }
                    Box(Modifier.weight(1f).fillMaxSize().background(pageBg).hazeSource(hazeState)) {
                        AnimatedContent(
                            targetState = destination to settingsSubPage,
                            transitionSpec = {
                                if (prefs.themeSettings.tabAnimation == TabAnimation.FADE) {
                                    val enter = fadeIn(
                                        tween(AppDurations.OVERLAY_EXIT_MS, easing = AppEasing.easeInOut),
                                    )
                                    val exit = fadeOut(
                                        tween(AppDurations.TAB_EXIT_MS, easing = AppEasing.easeInOut),
                                    )
                                    enter togetherWith exit
                                } else {
                                    val fwd = targetState.first.ordinal > initialState.first.ordinal ||
                                        (
                                            targetState.first == initialState.first &&
                                                targetState.second != SettingsSubPage.NONE &&
                                                (initialState.second == SettingsSubPage.NONE ||
                                                    targetState.second == SettingsSubPage.LYRIC_TIMING)
                                            )
                                    val enter = slideInHorizontally(
                                        tween(AppDurations.OVERLAY_ENTER_MS, easing = AppEasing.emphasizedDecelerate),
                                    ) { if (fwd) it / 12 else -it / 12 } + fadeIn(tween(AppDurations.SHORT_MS))
                                    val exit = slideOutHorizontally(
                                        tween(AppDurations.PRESS_MS, easing = AppEasing.standardAccelerate),
                                    ) { if (fwd) -it / 16 else it / 16 } + fadeOut(tween(AppDurations.FAST_FADE_MS))
                                    enter togetherWith exit
                                }
                            },
                            label = "mainContent",
                        ) { (dest, subPage) ->
                            when {
                                dest == AppDestination.SETTINGS && subPage == SettingsSubPage.APPEARANCE -> {
                                    AppearanceScreen(
                                        settings = prefs.themeSettings,
                                        onUpdateTheme = viewModel.settings::updateTheme,
                                        onBack = viewModel.settings::closeAppearanceScreen,
                                        bottomPadding = contentBottomPadding,
                                    )
                                }
                                dest == AppDestination.SETTINGS && subPage == SettingsSubPage.LYRIC_TIMING -> {
                                    LyricTimingScreen(
                                        enabled = prefs.autoLyricTiming,
                                        onToggleEnabled = viewModel.settings::setAutoLyricTiming,
                                        onOpenUrl = viewModel::openExternalUrl,
                                        onShowBanner = viewModel::showBanner,
                                        onBack = viewModel.settings::closeLyricTimingScreen,
                                        bottomPadding = contentBottomPadding,
                                    )
                                }
                                dest == AppDestination.SETTINGS && subPage == SettingsSubPage.ABOUT -> {
                                    AboutRouteHost(viewModel, prefs.autoCheckUpdates, contentBottomPadding)
                                }
                                dest == AppDestination.HOME && playerMode -> PlayerHomeRouteHost(
                                    viewModel = viewModel,
                                    prefs = prefs,
                                    editMode = editMode,
                                    hasAccess = hasAccess,
                                    onRequestStoragePermission = onRequestStoragePermission,
                                    onOpenVideoGroupKey = { key -> pendingOpenVideoGroupKey = key },
                                    bottomPadding = contentBottomPadding,
                                    listState = playerHomeListState,
                                )
                                dest == AppDestination.HOME -> HomeRouteHost(
                                    viewModel = viewModel,
                                    prefs = prefs,
                                    editMode = editMode,
                                    hasAccess = hasAccess,
                                    onRequestStoragePermission = onRequestStoragePermission,
                                    bottomPadding = contentBottomPadding,
                                    listState = homeListState,
                                )
                                dest == AppDestination.FILES && playerMode -> PlayerVideoRouteHost(
                                    viewModel = viewModel,
                                    prefs = prefs,
                                    hasTopOverlay = hasTopOverlay,
                                    initialOpenGroupKey = pendingOpenVideoGroupKey,
                                    onConsumeInitialOpenGroupKey = { pendingOpenVideoGroupKey = null },
                                    bottomPadding = contentBottomPadding,
                                    listState = playerVideoListState,
                                )
                                dest == AppDestination.FILES -> BrowserRouteHost(
                                    viewModel = viewModel,
                                    rootPath = rootPath,
                                    prefs = prefs,
                                    bottomPadding = contentBottomPadding,
                                    listState = browserListState,
                                    gridState = browserGridState,
                                    lastAppliedBrowserLocation = lastAppliedBrowserLocation,
                                    onLocationScrollApplied = { lastAppliedBrowserLocation = it },
                                )
                                dest == AppDestination.CATEGORIES && playerMode -> PlayerMusicRouteHost(
                                    viewModel = viewModel,
                                    prefs = prefs,
                                    hasTopOverlay = hasTopOverlay,
                                    bottomPadding = contentBottomPadding,
                                    listState = playerMusicListState,
                                )
                                dest == AppDestination.CATEGORIES -> CategoriesRouteHost(
                                    viewModel = viewModel,
                                    prefs = prefs,
                                    bottomPadding = contentBottomPadding,
                                    scrollStates = categoryScrollStates,
                                )
                                dest == AppDestination.SETTINGS -> SettingsRouteHost(
                                    viewModel = viewModel,
                                    prefs = prefs,
                                    hasAccess = hasAccess,
                                    hasActiveTrack = hasActiveTrack,
                                    hasPreview = activePreview != null,
                                    currentLanguage = currentLanguage,
                                    onSelectLanguage = onSelectLanguage,
                                    onRequestStoragePermission = onRequestStoragePermission,
                                    bottomPadding = contentBottomPadding,
                                    page = subPage,
                                    onNavigate = { settingsPage = it },
                                    listState = when (subPage) {
                                        SettingsSubPage.BROWSING -> browsingSettingsState
                                        SettingsSubPage.PLAYBACK -> playbackSettingsState
                                        else -> settingsListState
                                    },
                                )
                            }
                        }
                    }
                }

                val isAboutScreen = destination == AppDestination.SETTINGS && settingsSubPage == SettingsSubPage.ABOUT
                val noModalOverlay = !inPip && !showTransfers && activePreview == null && !editingSmb.first
                UpdatePillHost(
                    viewModel = viewModel,
                    showTransferPill = !playerMode && noModalOverlay,
                    showUpdatePill = noModalOverlay && startupUpdatePrompt == null && !isAboutScreen,
                    miniPlayerVisible = showMiniPlayer,
                )

                Column(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MiniPlayerHost(viewModel = viewModel, visible = showMiniPlayer, isWide = isWide)
                    val showBottomNav = !inPip &&
                        !isWide &&
                        activePreview == null &&
                        !editingSmb.first &&
                        !(!playerMode && destination == AppDestination.FILES && browserInSelectionMode)
                    AnimatedVisibility(
                        visible = showBottomNav,
                        enter = slideInVertically(AppSprings.navLensTravel()) { it } +
                            fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                        exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } +
                            fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
                    ) {
                        OrigamiBottomNav(
                            current = destination,
                            onSelect = viewModel::navigateTo,
                            playerMode = playerMode,
                        )
                    }
                }

                PreviewOverlayHost(
                    viewModel = viewModel,
                    activePreview = activePreview,
                    prefs = prefs,
                    playerMode = playerMode,
                    closeCurrentPreview = closeCurrentPreview,
                    onAddToPlaylist = { pendingPlaylistTrackPath = it },
                )

                if (playerMode) {
                    pendingPlaylistTrackPath?.let { trackPath ->
                        PlaylistAddSheetHost(
                            viewModel = viewModel,
                            trackPath = trackPath,
                            onDismiss = { pendingPlaylistTrackPath = null },
                        )
                    }
                }
                VideoMetadataSheetsHost(viewModel = viewModel, scrapeConfig = prefs.videoScrapeConfig)
                if (folderPickerOpen) {
                    FolderPickerSheetHost(
                        viewModel = viewModel,
                        rootPath = rootPath,
                        savedFolders = prefs.mediaLibraryFolders,
                        remoteServers = prefs.smbConnections,
                    )
                }
                DetailSheetHost(
                    viewModel = viewModel,
                    activePreview = activePreview,
                    destination = destination,
                )
                if (showTransfers) TransferSheetHost(viewModel = viewModel)
                StorageInsightSheetHost(viewModel = viewModel, rootPath = rootPath)
                AnimatedVisibility(
                    visible = editingSmb.first,
                    enter = slideInVertically(AppSprings.openContainer()) { it / 6 } +
                        fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                    exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it / 6 } +
                        fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics(mergeDescendants = false) { isTraversalGroup = true }
                            .pointerInput(Unit) {},
                    ) {
                        var outgoing by remember { mutableStateOf(editingSmb.second) }
                        val initial = if (editingSmb.first) editingSmb.second else outgoing
                        if (editingSmb.first) SideEffect { outgoing = initial }
                        SmbConnectionSheet(
                            initial = initial,
                            onTest = viewModel.connections::testSmbConnection,
                            onSave = { cfg, openNow -> viewModel.connections.saveSmbConnection(cfg, openNow) },
                            onDelete = initial?.let { { id -> viewModel.connections.deleteSmbConnection(id) } },
                            onDismiss = viewModel.connections::closeSmbSheet,
                        )
                    }
                }
                RecoveryAndSftpDialogs(
                    viewModel = viewModel,
                    connectionStorageError = prefs.connectionStorageError,
                )
                if (!inPip) {
                    startupUpdatePrompt?.let { release ->
                        StartupUpdateDialogHost(viewModel = viewModel, release = release)
                    }
                }
                if (!inPip) {
                    BannerOverlayHost(
                        viewModel = viewModel,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeRouteHost(
    viewModel: MainViewModel,
    prefs: AppPreferences,
    editMode: Boolean,
    hasAccess: Boolean,
    onRequestStoragePermission: () -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState,
) {
    val volumes by viewModel.dashboard.volumes.collectAsStateWithLifecycle()
    val summaries by viewModel.dashboard.categorySummaries.collectAsStateWithLifecycle()
    val recentFiles by viewModel.dashboard.recentFiles.collectAsStateWithLifecycle()
    val scanResult by viewModel.dashboard.scanResult.collectAsStateWithLifecycle()
    val isScanning by viewModel.dashboard.isScanning.collectAsStateWithLifecycle()
    val transferTasks by viewModel.transferTasks.collectAsStateWithLifecycle()

    HomeScreen(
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
        onMoveCard = viewModel.settings::moveDashboardCard,
        onToggleCardVisibility = viewModel.settings::toggleCardVisibility,
        onSearchClick = { viewModel.openCategory(null) },
        onScanClick = viewModel.dashboard::toggleStorageScan,
        onOpenLargeFiles = { viewModel.dashboard.openStorageInsight(StorageInsightKind.LARGE_FILES) },
        onOpenCleanableFiles = { viewModel.dashboard.openStorageInsight(StorageInsightKind.CLEANABLE) },
        onCategoryClick = { viewModel.openCategory(it) },
        onVolumeClick = { viewModel.openDirectory(it.rootPath, fromHome = true) },
        onOpenPath = { viewModel.openDirectory(it, fromHome = true) },
        onRecentClick = { viewModel.previews.openFileItem(it, recentFiles) },
        onShowAllRecent = { viewModel.openCategory(null) },
        onToggleHidden = viewModel.settings::setShowHiddenFiles,
        onToggleFtp = viewModel.settings::setFtpQuickToggle,
        onToggleRoot = viewModel::setRootModeEnabled,
        onOpenSmb = { viewModel.openSmbConnection(it, "", fromHome = true) },
        onEditSmb = viewModel.connections::openEditSmbSheet,
        onAddSmb = viewModel.connections::openAddSmbSheet,
        onOpenTransfers = viewModel::openTransferSheet,
        hasAllFilesAccess = hasAccess,
        onRequestPermission = onRequestStoragePermission,
        bottomPadding = bottomPadding,
        listState = listState,
    )
}

@Composable
private fun PlayerHomeRouteHost(
    viewModel: MainViewModel,
    prefs: AppPreferences,
    editMode: Boolean,
    hasAccess: Boolean,
    onRequestStoragePermission: () -> Unit,
    onOpenVideoGroupKey: (String) -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState,
) {
    val playerState by viewModel.playerLibrary.state.collectAsStateWithLifecycle()
    val catalog by viewModel.playerLibrary.videoCatalog.collectAsStateWithLifecycle()
    val videoMetadataState by viewModel.videoMetadata.state.collectAsStateWithLifecycle()

    PlayerHomeScreen(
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
            viewModel.previews.openFileItem(video, viewModel.playerLibrary.sameDirectorySiblingsFor(video))
        },
        onOpenVideoGroup = { group ->
            viewModel.playerLibrary.selectVideoSource(PlayerBrowseState.SOURCE_ALL)
            onOpenVideoGroupKey(group.key)
            viewModel.navigateTo(AppDestination.FILES)
        },
        onPlayMusic = { track, queue ->
            viewModel.previews.openAudioQueue(track, queue, viewModel.playerLibrary.allIndexedSidecars())
        },
        onShuffleMusic = {
            playerState.allMusic.shuffled().takeIf(List<FileItem>::isNotEmpty)?.let { shuffled ->
                viewModel.previews.openAudioQueue(
                    item = shuffled.first(),
                    queueTracks = shuffled,
                    sidecars = viewModel.playerLibrary.allIndexedSidecars(),
                )
            }
        },
        onSeeAllVideos = { viewModel.navigateTo(AppDestination.FILES) },
        onSeeAllMusic = { viewModel.navigateTo(AppDestination.CATEGORIES) },
        bottomPadding = bottomPadding,
        listState = listState,
    )
}

@Composable
private fun PlayerVideoRouteHost(
    viewModel: MainViewModel,
    prefs: AppPreferences,
    hasTopOverlay: Boolean,
    initialOpenGroupKey: String?,
    onConsumeInitialOpenGroupKey: () -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState,
) {
    val playerState by viewModel.playerLibrary.state.collectAsStateWithLifecycle()
    val catalog by viewModel.playerLibrary.videoCatalog.collectAsStateWithLifecycle()
    val videoMetadataState by viewModel.videoMetadata.state.collectAsStateWithLifecycle()

    PlayerVideoScreen(
        browse = playerState.videoBrowse,
        scanProgress = playerState.scanProgress,
        mediaFolders = prefs.mediaLibraryFolders,
        catalog = catalog,
        metadataState = videoMetadataState,
        scrapeConfig = prefs.videoScrapeConfig,
        offlineServerIds = playerState.offlineServerIds,
        isOverlayActive = hasTopOverlay,
        initialOpenGroupKey = initialOpenGroupKey,
        onConsumeInitialOpenGroupKey = onConsumeInitialOpenGroupKey,
        onSelectSource = viewModel.playerLibrary::selectVideoSource,
        onSearchQueryChange = viewModel.playerLibrary::setVideoSearchQuery,
        onScanAll = viewModel.playerLibrary::scanAllFolders,
        onCancelScan = viewModel.playerLibrary::cancelScan,
        onScrapeAll = { viewModel.videoMetadata.scrapeAll(forceRefresh = true) },
        onCancelScrape = viewModel.videoMetadata::cancelScrape,
        onSetScrapeExcluded = viewModel.settings::setVideoScrapeExcluded,
        onOpenManualMatch = viewModel.videoMetadata::openManualMatch,
        onOpenScrapeSettings = viewModel.videoMetadata::openSettingsSheet,
        onOpenFolderPicker = { viewModel.playerLibrary.openFolderPicker(MediaFolderKind.VIDEO) },
        onPlayVideo = { video ->
            viewModel.previews.openFileItem(video, viewModel.playerLibrary.sameDirectorySiblingsFor(video))
        },
        bottomPadding = bottomPadding,
        listState = listState,
    )
}

@Composable
private fun BrowserRouteHost(
    viewModel: MainViewModel,
    rootPath: String,
    prefs: AppPreferences,
    bottomPadding: PaddingValues,
    listState: LazyListState,
    gridState: LazyGridState,
    lastAppliedBrowserLocation: String,
    onLocationScrollApplied: (String) -> Unit,
) {
    val browser by viewModel.browser.collectAsStateWithLifecycle()
    val clipboard by viewModel.clipboard.collectAsStateWithLifecycle()

    BrowserScreen(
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
        onOpenDirectory = { viewModel.openDirectory(it) },
        onJumpToPath = viewModel::jumpToPath,
        onSwitchSourceDirectory = { viewModel.openDirectory(it, asSourceRoot = true) },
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
        bottomPadding = bottomPadding,
        listState = listState,
        gridState = gridState,
        lastAppliedLocationKey = lastAppliedBrowserLocation,
        onLocationScrollApplied = onLocationScrollApplied,
        getSavedScrollPosition = viewModel.browserScrollMemory::get,
        onSaveScrollPosition = viewModel.browserScrollMemory::save,
    )
}

@Composable
private fun CategoriesRouteHost(
    viewModel: MainViewModel,
    prefs: AppPreferences,
    bottomPadding: PaddingValues,
    scrollStates: SaveableStateHolder,
) {
    val selectedCategory by viewModel.categories.selectedCategory.collectAsStateWithLifecycle()
    val categoryQuery by viewModel.categories.categorySearchQuery.collectAsStateWithLifecycle()
    val categoryFiles by viewModel.categories.categoryFiles.collectAsStateWithLifecycle()
    val categoryLoading by viewModel.categories.categoryLoading.collectAsStateWithLifecycle()
    val isDeleting by viewModel.isDeleting.collectAsStateWithLifecycle()

    CategoriesScreen(
        selectedCategory = selectedCategory,
        searchQuery = categoryQuery,
        files = categoryFiles,
        isLoading = categoryLoading,
        isDeleting = isDeleting,
        onDeleteSelected = viewModel::deletePaths,
        gridView = prefs.gridViewEnabled,
        sortField = prefs.sortField,
        sortAscending = prefs.sortAscending,
        onSelectCategory = viewModel::openCategory,
        onSearchQueryChange = viewModel.categories::setCategorySearchQuery,
        onRefresh = viewModel.categories::reload,
        onToggleGridView = viewModel.settings::toggleGridView,
        onSetSort = viewModel.settings::setSort,
        onOpenItem = viewModel.previews::openFileItem,
        onShowDetails = viewModel.details::showDetails,
        bottomPadding = bottomPadding,
        scrollStates = scrollStates,
    )
}

@Composable
private fun AboutRouteHost(viewModel: MainViewModel, autoCheckUpdates: Boolean, bottomPadding: PaddingValues) {
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    AboutScreen(
        updateState = updateState,
        onBack = viewModel.settings::closeAboutScreen,
        onCheckUpdate = { viewModel.checkForUpdates(openAboutIfAvailable = false) },
        autoCheckUpdates = autoCheckUpdates,
        onToggleAutoCheckUpdates = viewModel.settings::setAutoCheckUpdates,
        onDownloadUpdate = viewModel::downloadAndInstallUpdate,
        onCancelDownload = viewModel::cancelUpdateDownload,
        onInstallUpdate = viewModel::installPackage,
        onOpenUrl = viewModel::openExternalUrl,
        onCopyText = viewModel::copyTextToSystemClipboard,
        bottomPadding = bottomPadding,
    )
}

@Composable
private fun SettingsRouteHost(
    viewModel: MainViewModel,
    page: SettingsSubPage,
    onNavigate: (SettingsSubPage) -> Unit,
    prefs: AppPreferences,
    hasAccess: Boolean,
    hasActiveTrack: Boolean,
    hasPreview: Boolean,
    currentLanguage: AppLanguage,
    onSelectLanguage: (AppLanguage) -> Unit,
    onRequestStoragePermission: () -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState,
) {
    val playbackHistoryCount by viewModel.settings.playbackHistoryCount.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()

    SettingsScreen(
        preferences = prefs,
        hasAllFilesAccess = hasAccess,
        updateState = updateState,
        playbackHistoryCount = playbackHistoryCount,
        currentLanguage = currentLanguage,
        onSelectLanguage = onSelectLanguage,
        onOpenAppearance = viewModel.settings::openAppearanceScreen,
        onTogglePlayerMode = { enabled ->
            if (!enabled && !hasPreview && hasActiveTrack) viewModel.audioPlayer.stopAndClear()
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
        page = page,
        onNavigate = onNavigate,
        bottomPadding = bottomPadding,
        listState = listState,
    )
}

@Composable
private fun PlayerMusicRouteHost(
    viewModel: MainViewModel,
    prefs: AppPreferences,
    hasTopOverlay: Boolean,
    bottomPadding: PaddingValues,
    listState: LazyListState,
) {
    val playerState by viewModel.playerLibrary.state.collectAsStateWithLifecycle()
    val activeTrackPath by remember(viewModel.audioPlayer) {
        viewModel.audioPlayer.state.map { it.currentTrack?.path }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    PlayerMusicScreen(
        browse = playerState.musicBrowse,
        scanProgress = playerState.scanProgress,
        mediaFolders = prefs.mediaLibraryFolders,
        offlineServerIds = playerState.offlineServerIds,
        isOverlayActive = hasTopOverlay,
        playlists = playerState.playlists,
        allMusicTracks = playerState.allMusic,
        activeTrackPath = activeTrackPath,
        onSelectSource = viewModel.playerLibrary::selectMusicSource,
        onSearchQueryChange = viewModel.playerLibrary::setMusicSearchQuery,
        onScanAll = viewModel.playerLibrary::scanAllFolders,
        onCancelScan = viewModel.playerLibrary::cancelScan,
        onOpenFolderPicker = { viewModel.playerLibrary.openFolderPicker(MediaFolderKind.MUSIC) },
        onPlayMusic = { track, queue ->
            viewModel.previews.openAudioQueue(track, queue, viewModel.playerLibrary.allIndexedSidecars())
        },
        onCreatePlaylist = { name, initial -> viewModel.playerLibrary.createPlaylist(name, initial) },
        onRenamePlaylist = viewModel.playerLibrary::renamePlaylist,
        onDeletePlaylist = viewModel.playerLibrary::deletePlaylist,
        onAddTracksToPlaylist = viewModel.playerLibrary::addTracksToPlaylist,
        onRemoveTrackFromPlaylist = viewModel.playerLibrary::removeTrackFromPlaylist,
        bottomPadding = bottomPadding,
        listState = listState,
    )
}

@Composable
private fun PlaylistAddSheetHost(
    viewModel: MainViewModel,
    trackPath: String,
    onDismiss: () -> Unit,
) {
    val playerState by viewModel.playerLibrary.state.collectAsStateWithLifecycle()
    AddTrackToPlaylistSheet(
        playlists = playerState.playlists,
        trackPath = trackPath,
        onSelectPlaylist = { playlistId ->
            viewModel.playerLibrary.addTrackToPlaylist(playlistId, trackPath)
            onDismiss()
        },
        onCreateAndAdd = { name ->
            viewModel.playerLibrary.createPlaylist(name, listOf(trackPath))
            onDismiss()
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun VideoMetadataSheetsHost(
    viewModel: MainViewModel,
    scrapeConfig: VideoScrapeConfig,
) {
    val videoMetadataState by viewModel.videoMetadata.state.collectAsStateWithLifecycle()
    videoMetadataState.manualMatchTarget?.let { target ->
        VideoMetadataSearchSheet(
            target = target,
            hasExistingMatch = target.key in videoMetadataState.metadataByKey,
            hasTmdbKey = scrapeConfig.hasTmdbKey,
            searchState = videoMetadataState.searchState,
            onQueryChange = viewModel.videoMetadata::updateSearchQuery,
            onFilterChange = viewModel.videoMetadata::updateSearchMediaTypeFilter,
            onSearch = { viewModel.videoMetadata.searchCandidates(it) },
            onSelectCandidate = viewModel.videoMetadata::applyCandidate,
            onClearMatch = { viewModel.videoMetadata.clearMetadataFor(target.key) },
            onOpenScrapeSettings = viewModel.videoMetadata::openSettingsSheet,
            onDismiss = viewModel.videoMetadata::closeManualMatch,
        )
    }
    if (videoMetadataState.showSettingsSheet) {
        VideoScrapeSettingsSheet(
            config = scrapeConfig,
            cachedCount = videoMetadataState.metadataByKey.size,
            isScraping = videoMetadataState.isScraping,
            onSaveConfig = viewModel.settings::updateVideoScrapeConfig,
            onTestTmdb = viewModel.videoMetadata::testTmdbConfig,
            onScrapeAllNow = { viewModel.videoMetadata.scrapeAll(forceRefresh = true, config = it) },
            onClearCache = viewModel.videoMetadata::clearAllCache,
            onDismiss = viewModel.videoMetadata::closeSettingsSheet,
        )
    }
}

@Composable
private fun FolderPickerSheetHost(
    viewModel: MainViewModel,
    rootPath: String,
    savedFolders: List<MediaLibraryFolder>,
    remoteServers: List<SmbConnectionConfig>,
) {
    val playerState by viewModel.playerLibrary.state.collectAsStateWithLifecycle()
    AddMediaFolderSheet(
        pickerState = playerState.folderPicker,
        rootPath = rootPath,
        savedFolders = savedFolders,
        folderCounts = playerState.folderCounts,
        offlineServerIds = playerState.offlineServerIds,
        remoteServers = remoteServers,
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
            viewModel.playerLibrary.buildCurrentPickerFolder(kind)?.let { folder ->
                viewModel.settings.addMediaLibraryFolder(folder)
                viewModel.playerLibrary.closeFolderPicker()
            }
        },
        onScanFolder = { viewModel.playerLibrary.scanSingleFolder(it) },
        onCycleFolderKind = { folder ->
            val nextKind = when (folder.kind) {
                MediaFolderKind.BOTH -> MediaFolderKind.VIDEO
                MediaFolderKind.VIDEO -> MediaFolderKind.MUSIC
                MediaFolderKind.MUSIC -> MediaFolderKind.BOTH
            }
            viewModel.settings.updateMediaLibraryFolderKind(folder.path, nextKind)
        },
        onRemoveFolder = viewModel.settings::removeMediaLibraryFolder,
        onDismiss = viewModel.playerLibrary::closeFolderPicker,
    )
}

@Composable
private fun DetailSheetHost(
    viewModel: MainViewModel,
    activePreview: PreviewRequest?,
    destination: AppDestination,
) {
    val detailItem by viewModel.details.detailItem.collectAsStateWithLifecycle()
    val detailExif by viewModel.details.detailExif.collectAsStateWithLifecycle()
    val detailMediaMeta by viewModel.details.detailMediaMeta.collectAsStateWithLifecycle()
    val activeInsightKind by viewModel.dashboard.activeInsightKind.collectAsStateWithLifecycle()

    detailItem?.let { item ->
        FileDetailSheet(
            item = item,
            exif = detailExif,
            mediaMeta = detailMediaMeta,
            onPreview = {
                if (item.extension == "epub") {
                    viewModel.previews.openFileItem(item)
                } else if (item.category != FileCategory.IMAGE) {
                    viewModel.previews.openTextPreview(item)
                } else if (activePreview !is PreviewRequest.Image) {
                    val siblings = when (destination) {
                        AppDestination.CATEGORIES -> viewModel.categories.categoryFiles.value
                        AppDestination.FILES -> viewModel.browser.value.items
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
            onDownloadSmb = if (item.isRemoteSmb) ({ viewModel.connections.downloadSmbFile(item) }) else null,
            onRename = { viewModel.renameItem(item, it) },
            onDelete = {
                activeInsightKind?.let { kind -> viewModel.deleteScanned(listOf(item), kind) }
                    ?: viewModel.deletePaths(listOf(item.path))
            },
            onExtractZip = { viewModel.extractZipItem(item) },
            onAnalyzeApk = if (item.isApkPackage) ({ viewModel.previews.openApkAnalysis(item) }) else null,
            onOpenApkToolkit = if (item.isApkPackage) ({ viewModel.previews.openApkToolkit(item) }) else null,
            onCopyPath = {
                val label = viewModel.getApplication<Application>().getString(R.string.detail_path)
                viewModel.copyTextToSystemClipboard(label, item.path)
            },
            onDismiss = viewModel.details::dismissDetails,
        )
    }
}

@Composable
private fun StorageInsightSheetHost(viewModel: MainViewModel, rootPath: String) {
    val activeInsightKind by viewModel.dashboard.activeInsightKind.collectAsStateWithLifecycle()
    val scanResult by viewModel.dashboard.scanResult.collectAsStateWithLifecycle()
    val isScanning by viewModel.dashboard.isScanning.collectAsStateWithLifecycle()
    val isDeleting by viewModel.isDeleting.collectAsStateWithLifecycle()

    activeInsightKind?.let { kind ->
        val items = if (kind == StorageInsightKind.LARGE_FILES) {
            scanResult?.largeFiles.orEmpty()
        } else {
            scanResult?.cleanableFiles.orEmpty()
        }
        StorageInsightSheet(
            kind = kind,
            items = items,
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
}

@Composable
private fun TransferSheetHost(viewModel: MainViewModel) {
    val tasks by viewModel.transferTasks.collectAsStateWithLifecycle()
    TransferSheet(
        tasks = tasks,
        onCancelTask = viewModel.transferManager::cancelTask,
        onClearFinished = viewModel.transferManager::clearFinished,
        onDismiss = viewModel::closeTransferSheet,
    )
}

@Composable
private fun StartupUpdateDialogHost(viewModel: MainViewModel, release: AppReleaseInfo) {
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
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

@Composable
private fun MiniPlayerHost(viewModel: MainViewModel, visible: Boolean, isWide: Boolean) {
    val spacing = AppTheme.spacing
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
        exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } +
            fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
    ) {
        val audioState by viewModel.audioPlayer.state.collectAsStateWithLifecycle()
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
                    val library = audioState.library
                    if (track != null && library != null) {
                        viewModel.previews.reopenActiveAudio(track, library)
                    }
                },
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
private fun BoxScope.UpdatePillHost(
    viewModel: MainViewModel,
    showTransferPill: Boolean,
    showUpdatePill: Boolean,
    miniPlayerVisible: Boolean,
) {
    val transferTasks by viewModel.transferTasks.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val activeTransfer = transferTasks.firstOrNull { it.status == TransferStatus.RUNNING }
    val downloading = updateState as? AppUpdateState.Downloading
    val spacing = AppTheme.spacing
    val baseBottom = if (spacing.viewMode.isDesktop) {
        AppSpace.space18
    } else {
        spacing.navBarHeight + spacing.navBarBottomPadding + AppSpace.space12
    }
    val pill = when {
        activeTransfer != null && showTransferPill -> ProgressPillInfo(
            title = "${activeTransfer.type.label} · ${activeTransfer.title}",
            metric = "${activeTransfer.progressPercent}% · ${FileFormatters.formatSpeed(activeTransfer.speedBytesPerSec)}",
            progress = activeTransfer.progress,
            overflow = TextOverflow.MiddleEllipsis,
            onClick = viewModel::openTransferSheet,
        )
        downloading != null && showUpdatePill && activeTransfer == null -> ProgressPillInfo(
            title = stringResource(R.string.update_notif_downloading_title, downloading.release.tagName),
            metric = "${(downloading.progress * 100f).toInt().coerceIn(0, 100)}%",
            progress = downloading.progress,
            overflow = TextOverflow.Ellipsis,
            onClick = viewModel::openUpdatePage,
        )
        else -> null
    }
    val miniInset = if (miniPlayerVisible) spacing.miniPlayerHeight + spacing.miniPlayerGap else AppSpace.space0
    LiveProgressPill(pill, baseBottom + miniInset)
}

internal data class ProgressPillInfo(
    val title: String,
    val metric: String,
    val progress: Float,
    val overflow: TextOverflow,
    val onClick: () -> Unit,
)

@Composable
internal fun BoxScope.LiveProgressPill(
    pill: ProgressPillInfo?,
    bottomPadding: Dp,
) {
    // Keep the last frame during exit. Byte updates must not restart the transition.
    var outgoing by remember { mutableStateOf<ProgressPillInfo?>(null) }
    if (pill != null) SideEffect { outgoing = pill }
    val reducedMotion = AppTheme.reducedMotion
    AnimatedVisibility(
        visible = pill != null,
        enter = if (reducedMotion) EnterTransition.None else {
            slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS))
        },
        exit = if (reducedMotion) ExitTransition.None else {
            slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } +
                fadeOut(tween(AppDurations.OVERLAY_EXIT_MS))
        },
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(start = AppSpace.space20, end = AppSpace.space20, bottom = bottomPadding)
            .widthIn(max = AppTheme.spacing.bannerMaxWidth),
    ) {
        val frame = pill ?: outgoing ?: return@AnimatedVisibility
        GlassSurface(
            shape = AppShapes.Xl,
            preset = GlassPreset.PILL,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = pill != null, onClick = frame.onClick),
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
                        text = frame.title,
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = AppTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = frame.overflow,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = frame.metric,
                        style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
                        color = AppTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }
                WavyMeter(progress = frame.progress, amplitudeFraction = 0.8f)
            }
        }
    }
}

@Composable
private fun PreviewOverlayHost(
    viewModel: MainViewModel,
    activePreview: PreviewRequest?,
    prefs: AppPreferences,
    playerMode: Boolean,
    closeCurrentPreview: () -> Unit,
    onAddToPlaylist: (String) -> Unit,
) {
    val fullscreen = activePreview?.takeUnless { it is PreviewRequest.Apk || it is PreviewRequest.RootModule }
    CompositionLocalProvider(LocalHazeState provides null) {
        AnimatedContent(
            targetState = fullscreen,
            transitionSpec = {
                when {
                    targetState is PreviewRequest.Media && initialState == null -> {
                        val enter = slideInVertically(AppSprings.openContainer()) { it / 5 } +
                            fadeIn(tween(240, easing = AppEasing.emphasizedDecelerate))
                        enter togetherWith fadeOut(tween(150))
                    }
                    targetState == null && initialState is PreviewRequest.Media -> {
                        val exit = slideOutVertically(tween(220, easing = AppEasing.standardAccelerate)) { it / 6 } +
                            fadeOut(tween(190))
                        fadeIn(tween(180)) togetherWith exit
                    }
                    else -> {
                        val enter = fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) +
                            scaleIn(tween(AppDurations.OVERLAY_ENTER_MS), 0.96f)
                        val exit = fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)) +
                            scaleOut(tween(AppDurations.OVERLAY_EXIT_MS), 0.98f)
                        enter togetherWith exit
                    }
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
                                    val msg = viewModel.getApplication<Application>()
                                        .getString(R.string.banner_no_app_player)
                                    viewModel.showBanner(msg)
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
                            } else {
                                null
                            },
                            onAddToPlaylist = if (playerMode) ({ onAddToPlaylist(it.path) }) else null,
                        )
                        is PreviewRequest.Epub -> EpubPreviewScreen(
                            item = preview.item,
                            load = preview.load,
                            onClose = viewModel.previews::closePreview,
                            onOpenBook = viewModel.previews::openBookFromHistory,
                            onOpenExternal = viewModel.previews::openExternally,
                        )
                        is PreviewRequest.Pdf -> PdfPreviewScreen(
                            item = preview.item,
                            remoteLoader = preview.remoteLoader,
                            onClose = viewModel.previews::closePreview,
                            onOpenExternal = { pdf ->
                                if (!viewModel.storageRepository.openWithExternalApp(pdf.path)) {
                                    val msg = viewModel.getApplication<Application>()
                                        .getString(R.string.banner_no_app_pdf)
                                    viewModel.showBanner(msg)
                                }
                            },
                        )
                        is PreviewRequest.Office -> OfficePreviewScreen(
                            item = preview.item,
                            remoteLoader = preview.remoteLoader,
                            onClose = viewModel.previews::closePreview,
                            onOpenExternal = { doc ->
                                if (!viewModel.storageRepository.openWithExternalApp(doc.path)) {
                                    val msg = viewModel.getApplication<Application>()
                                        .getString(R.string.banner_no_app_doc)
                                    viewModel.showBanner(msg)
                                }
                            },
                        )
                        is PreviewRequest.TextCode -> CodeTextPreviewScreen(
                            item = preview.item,
                            remoteFiles = viewModel.remoteFiles,
                            rootRepository = viewModel.rootRepository,
                            forcePreview = preview.forcePreview,
                            onSaved = { viewModel.onTextSaved(preview.item) },
                            onError = { viewModel.showBanner(it, BannerTone.ERROR) },
                            onClose = viewModel.previews::closePreview,
                        )
                        is PreviewRequest.ApkAnalysis -> ApkAnalyzerScreen(
                            item = preview.item,
                            analyzeLocal = { _ -> preview.loader() },
                            onInstall = { viewModel.installPackage(it.path) },
                            onOpenToolkit = { viewModel.previews.openApkToolkit(it) },
                            onBrowseArchive = { viewModel.previews.openZipDirect(it) },
                            onCopyText = { label, text -> viewModel.copyTextToSystemClipboard(label, text) },
                            onClose = viewModel.previews::closePreview,
                        )
                        is PreviewRequest.ApkToolkit -> ApkToolkitScreen(
                            item = preview.item,
                            keystoreManager = viewModel.apkKeystoreManager,
                            prepareLocalApk = { preview.loader() },
                            onInstallOutput = { viewModel.installPackage(it.absolutePath) },
                            onAnalyzeOutput = { viewModel.previews.openApkAnalysisForFile(it) },
                            onLocateOutput = { file ->
                                viewModel.previews.closePreview()
                                file.parent?.let { viewModel.openDirectory(it) }
                            },
                            onOutputCreated = viewModel::onApkOutputCreated,
                            onClose = viewModel.previews::closePreview,
                        )
                        else -> Unit
                    }
                }
            }
        }
    }
    (activePreview as? PreviewRequest.Apk)?.let { apk ->
        ApkPreviewSheet(
            item = apk.item,
            metadata = apk.metadata,
            onInstall = { viewModel.installPackage(apk.item.path) },
            onAnalyze = { viewModel.previews.openApkAnalysis(apk.item) },
            onOpenToolkit = { viewModel.previews.openApkToolkit(apk.item) },
            onBrowseArchive = { viewModel.previews.openZipDirect(apk.item) },
            onDismiss = viewModel.previews::closePreview,
        )
    }
    (activePreview as? PreviewRequest.RootModule)?.let { mod ->
        val managers = remember(mod.item.path) { viewModel.storageRepository.detectInstalledRootManagers() }
        RootModuleSheet(
            item = mod.item,
            info = mod.info,
            managers = managers,
            onInstallWithManager = { pkg ->
                when (viewModel.storageRepository.openModuleWithManager(mod.item.path, pkg)) {
                    ModuleLaunchResult.LAUNCHED_DIRECT -> Unit
                    ModuleLaunchResult.LAUNCHED_CHOOSER -> if (managers.isEmpty()) {
                        val msg = viewModel.getApplication<Application>()
                            .getString(R.string.banner_module_chooser_hint)
                        viewModel.showBanner(msg, BannerTone.INFO)
                    }
                    ModuleLaunchResult.FAILED -> {
                        val msg = viewModel.getApplication<Application>()
                            .getString(R.string.banner_module_no_manager)
                        viewModel.showBanner(msg, BannerTone.WARNING)
                    }
                }
            },
            onBrowseZip = { viewModel.previews.openZipDirect(mod.item) },
            onExtractZip = { viewModel.extractZipItem(mod.item) },
            onDismiss = viewModel.previews::closePreview,
        )
    }
}

@Composable
private fun RecoveryAndSftpDialogs(viewModel: MainViewModel, connectionStorageError: Boolean) {
    var dismissRecovery by remember(connectionStorageError) { mutableStateOf(false) }
    var confirmReset by remember(connectionStorageError) { mutableStateOf(false) }
    if (connectionStorageError && !dismissRecovery) {
        AlertDialog(
            onDismissRequest = { dismissRecovery = true },
            shape = AppShapes.Card,
            title = { Text(stringResource(R.string.banner_conn_read_fail)) },
            text = {
                Text(
                    stringResource(
                        if (confirmReset) R.string.reset_connection_warning
                        else R.string.connection_recovery_hint,
                    ),
                )
            },
            confirmButton = {
                if (confirmReset) {
                    TextButton(
                        onClick = {
                            confirmReset = false
                            viewModel.resetConnectionStorage()
                        },
                    ) {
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
    hostConfirmation?.let { req ->
        AlertDialog(
            onDismissRequest = { req.answer(false) },
            shape = AppShapes.Card,
            title = {
                Text(
                    stringResource(
                        if (req.previous == null) R.string.sftp_confirm_title_new
                        else R.string.sftp_confirm_title_changed,
                    ),
                )
            },
            text = {
                val prev = req.previous?.let { stringResource(R.string.sftp_prev_fp, it) }
                val curr = stringResource(R.string.sftp_curr_fp, req.fingerprint)
                val body = stringResource(R.string.sftp_confirm_body)
                Text(
                    buildString {
                        appendLine(req.endpoint)
                        prev?.let { appendLine(it) }
                        appendLine(curr)
                        append(body)
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = { req.answer(true) }) {
                    Text(
                        stringResource(
                            if (req.previous == null) R.string.sftp_trust_new
                            else R.string.sftp_trust_changed,
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { req.answer(false) }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}
