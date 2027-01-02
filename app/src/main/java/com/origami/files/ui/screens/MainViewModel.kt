package com.origami.files.ui.screens

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import com.origami.files.BuildConfig
import com.origami.files.OrigamiApplication
import com.origami.files.R
import com.origami.files.data.AppBannerMessage
import com.origami.files.data.AppCacheCleaner
import com.origami.files.data.AppPreferences
import com.origami.files.data.AppReleaseInfo
import com.origami.files.data.AppUpdateDownloadCoordinator
import com.origami.files.data.AppUpdateRepository
import com.origami.files.data.AppUpdateState
import com.origami.files.data.BannerTone
import com.origami.files.data.BrowserBackAction
import com.origami.files.data.BrowserNavigationPolicy
import com.origami.files.data.CacheGroup
import com.origami.files.data.ClipboardMode
import com.origami.files.data.ClipboardState
import com.origami.files.data.FileItem
import com.origami.files.data.MediaLibraryIndexStore
import com.origami.files.data.RemoteHttpImageFetcher
import com.origami.files.data.RemoteMediaThumbFetcher
import com.origami.files.data.RootRepository
import com.origami.files.data.SavedDownload
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.StorageInsightKind
import com.origami.files.data.StorageRepository
import com.origami.files.data.StorageScanPruner
import com.origami.files.data.TransferManager
import com.origami.files.data.TransferTask
import com.origami.files.data.UpdateDownloadEvent
import com.origami.files.data.UserPlaylistStore
import com.origami.files.data.VideoMetadataCacheStore
import com.origami.files.data.VideoMetadataScraper
import com.origami.files.data.archive.ArchiveFormat
import com.origami.files.data.archive.RemoteArchive
import com.origami.files.data.archive.createInPlaceExtractor
import com.origami.files.data.install.ApkInstaller
import com.origami.files.data.install.InstallMethod
import com.origami.files.data.install.SplitPackage
import com.origami.files.data.nearby.AndroidShareTransport
import com.origami.files.data.validLeaf
import com.origami.files.i18n.AppStrings
import com.origami.files.media.AudioPlaybackManager
import com.origami.files.ui.components.AppDestination
import com.origami.files.ui.theme.FileCategory
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val origamiApp = application as OrigamiApplication
    val preferencesRepository = origamiApp.preferencesRepository
    val storageRepository = StorageRepository(application)
    val remoteFiles = origamiApp.remoteFiles
    val rootRepository: RootRepository = origamiApp.rootRepository
    val playbackHistoryStore = origamiApp.playbackHistoryStore
    val appUpdateRepository = AppUpdateRepository(application)
    internal val apkExtraAction = createApkAction()

    private val bannerIdGen = AtomicLong(1L)
    private val _banners = MutableStateFlow<List<AppBannerMessage>>(emptyList())
    val banners: StateFlow<List<AppBannerMessage>> = _banners.asStateFlow()
    val preferences: StateFlow<AppPreferences> = preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppPreferences())
    val transferManager = TransferManager(
        scope = viewModelScope,
        onBanner = { m, t -> showBanner(m, t) },
        onCompleted = ::refreshChangedDirectories,
        onPartialChange = ::refreshChangedDirectories,
    )
    val transferTasks: StateFlow<List<TransferTask>> = transferManager.tasks
    internal val quickShare = QuickShareController(
        scope = viewModelScope,
        transport = AndroidShareTransport(application),
        receiveRoot = { File(storageRepository.primaryRootPath()) },
        report = transferManager::reportNearby,
        onSaved = { files ->
            val folder = files.first().parentFile
            refreshChangedDirectories(setOfNotNull(folder?.path, folder?.parent))
            if (storageRepository.hasAllFilesAccess()) {
                runCatching {
                    android.media.MediaScannerConnection.scanFile(
                        application, files.map { it.absolutePath }.toTypedArray(), null, null,
                    )
                }
            }
        },
    )
    private val _currentDestination = MutableStateFlow(AppDestination.HOME)
    val currentDestination: StateFlow<AppDestination> = _currentDestination.asStateFlow()
    private val _hasAllFilesAccess = MutableStateFlow(storageRepository.hasAllFilesAccess())
    val hasAllFilesAccess: StateFlow<Boolean> = _hasAllFilesAccess.asStateFlow()
    private val _isDeleting = MutableStateFlow(false)
    val isDeleting: StateFlow<Boolean> = _isDeleting.asStateFlow()
    private val _homeEditMode = MutableStateFlow(false)
    val homeEditMode: StateFlow<Boolean> = _homeEditMode.asStateFlow()
    private val _browser = MutableStateFlow(BrowserState())
    val browser: StateFlow<BrowserState> = _browser.asStateFlow()
    internal val browserScrollMemory = BrowserScrollMemory()
    private val _clipboard = MutableStateFlow<ClipboardState?>(null)
    val clipboard: StateFlow<ClipboardState?> = _clipboard.asStateFlow()
    private val _showTransferSheet = MutableStateFlow(false)
    val showTransferSheet: StateFlow<Boolean> = _showTransferSheet.asStateFlow()
    val updateState: StateFlow<AppUpdateState> = AppUpdateDownloadCoordinator.state
    private val _startupUpdatePrompt = MutableStateFlow<AppReleaseInfo?>(null)
    val startupUpdatePrompt: StateFlow<AppReleaseInfo?> = _startupUpdatePrompt.asStateFlow()

    private var updateCheckJob: Job? = null
    private var dashboardDirty = false
    private var transferRefresh: Job? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val notify: (String, BannerTone) -> Unit = { m, t -> showBanner(m, t) }

    internal val directory = BrowserController(
        scope = viewModelScope,
        storageRepository = storageRepository,
        preferencesRepository = preferencesRepository,
        rootRepository = rootRepository,
        remoteFiles = remoteFiles,
        _browser = _browser,
        onRemoteSuccess = { playerLibrary.reportRemoteSuccess(it) },
        onRemoteError = { playerLibrary.reportRemoteError(it) },
    )
    internal val dashboard = StorageController(
        scope = viewModelScope,
        storageRepository = storageRepository,
        showBanner = notify,
        pruneDeletedFromState = ::pruneDeletedFromState,
    )
    internal val categories = CategoryController(
        scope = viewModelScope,
        loadFiles = { storageRepository.loadFilesByCategory(null) },
        currentSettings = preferencesRepository::currentSettings,
        showBanner = notify,
        onCatalogLoaded = dashboard::publishCategorySummaries,
    )
    internal val details = FileDetailsController(
        scope = viewModelScope,
        storageRepository = storageRepository,
    )
    internal val settings = SettingsController(
        scope = viewModelScope,
        preferencesRepository = preferencesRepository,
        preferences = preferences,
        playbackHistoryStore = playbackHistoryStore,
        refreshBrowser = ::refreshBrowser,
        onFolderRemoved = { undo ->
            showBanner(
                AppStrings.get(R.string.player_source_removed), BannerTone.SUCCESS,
                actionLabel = AppStrings.get(R.string.common_undo), onAction = undo,
            )
        },
        onSortChanged = {
            categories.resort()
            refreshBrowser()
        },
        showBanner = notify,
    )
    internal val connections = ConnectionController(
        scope = viewModelScope,
        preferencesRepository = preferencesRepository,
        remoteFiles = remoteFiles,
        browser = browser,
        transferManager = transferManager,
        showBanner = notify,
        openSaved = { openSmbConnection(it, fromHome = _currentDestination.value == AppDestination.HOME) },
        onDeleted = {
            if (browser.value.activeSmbConfig?.id == it) {
                openDirectory(storageRepository.primaryRootPath())
            }
        },
    )
    val audioPlayer: AudioPlaybackManager = AudioPlaybackManager(
        appContext = application,
        scope = viewModelScope,
        remoteFiles = remoteFiles,
        historyStore = playbackHistoryStore,
        preferences = preferences,
        onStopRequestedFromNotification = {
            if (previews.activePreview.value is PreviewRequest.Media) previews.closePreview()
        },
        onRemoteConnectionError = { playerLibrary.reportRemoteError(it) },
    )
    internal val archives = ArchiveController(
        scope = viewModelScope,
        cache = storageRepository.previewCache,
        transfers = transferManager,
        engine = createInPlaceExtractor(application),
        onBanner = notify,
        onStart = { changing ->
            directory.clearSelection()
            browser.value.activeZipPath?.takeIf { it in changing }?.let { path ->
                File(path).parent?.let { openDirectory(it, isNavigatingBack = true) }
            }
        },
        onRemoved = { paths ->
            viewModelScope.launch {
                pruneDeletedFromState(paths)
                // A replacement may already occupy a name the transfer freed. Rescan
                // the paths without issuing a second, path-based delete to MediaStore.
                if (storageRepository.hasAllFilesAccess()) {
                    runCatching {
                        android.media.MediaScannerConnection.scanFile(application, paths.toTypedArray(), null, null)
                    }
                }
            }
        },
    )
    internal val previews: PreviewController = PreviewController(
        scope = viewModelScope,
        storageRepository = storageRepository,
        preferencesRepository = preferencesRepository,
        rootRepository = rootRepository,
        remoteFiles = remoteFiles,
        browser = browser,
        showBanner = notify,
        closeInsight = dashboard::closeStorageInsight,
        openDirectory = { openDirectory(it, preserveEntryOrigin = true) },
        openZipArchive = { path, prefix, source -> openZipArchive(path, prefix, remote = source) },
        interceptArchive = archives::interceptOpen,
        openSmbConnection = { cfg, path -> openSmbConnection(cfg, path, preserveEntryOrigin = true) },
        showDetails = details::showDetails,
        onStartAudio = { item, lib ->
            audioPlayer.play(
                item = item,
                library = lib,
                keepAliveOnClose = preferences.value.playerModeEnabled,
            )
        },
        onStartVideo = { audioPlayer.pause() },
    )
    internal val playerLibrary = PlayerLibraryController(
        scope = viewModelScope,
        storageRepository = storageRepository,
        remoteFiles = remoteFiles,
        playbackHistoryStore = playbackHistoryStore,
        indexStore = MediaLibraryIndexStore(File(application.filesDir, "player_media_index.tsv")),
        playlistStore = UserPlaylistStore(File(application.filesDir, "user_playlists.tsv")),
        preferences = preferences,
        showBanner = notify,
    )
    internal val videoMetadata = VideoMetadataController(
        clearArtwork = { RemoteHttpImageFetcher.clearDiskCache(application) },
        scope = viewModelScope,
        scraper = VideoMetadataScraper(remoteFiles),
        cacheStore = VideoMetadataCacheStore(File(application.filesDir, "video_metadata_cache")),
        playerState = playerLibrary.state,
        catalog = playerLibrary.videoCatalog,
        preferences = preferences,
        showBanner = notify,
    )

    internal val cacheCleanup = CacheCleanupController(
        scope = viewModelScope,
        cleaner = AppCacheCleaner(
            root = application.cacheDir,
            previews = storageRepository.previewCache,
            inUse = { group, file ->
                when (group) {
                    CacheGroup.PREVIEWS -> previews.isOpeningOrShowing || browser.value.usesArchiveFile(file) ||
                        transferTasks.value.any { it.active } || audioPlayer.state.value.let { player ->
                            player.currentTrack?.path == file.path || player.tracks.any { it.path == file.path }
                        }
                    CacheGroup.UPDATES -> when (val state = updateState.value) {
                        is AppUpdateState.Downloading -> true
                        is AppUpdateState.ReadyToInstall -> state.apkPath == file.path
                        else -> false
                    }
                    CacheGroup.TIMINGS -> audioPlayer.state.value.hasActiveTrack
                    else -> false
                }
            },
            resetImages = {
                RemoteMediaThumbFetcher.invalidateDiskIndex()
                RemoteHttpImageFetcher.invalidateDiskIndex()
                SingletonImageLoader.get(application).memoryCache?.clear()
            },
        ),
        showBanner = notify,
    )

    init {
        registerNetworkMonitor(application)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { SplitPackage.removeStale(application) }
            runCatching { storageRepository.previewCache.trim() }
            runCatching {
                val retentionDays = preferencesRepository.currentSettings().playbackHistoryRetentionDays
                playbackHistoryStore.pruneExpired(retentionDays)
            }
        }
        viewModelScope.launch {
            preferences
                .map { it.smbConnections to it.connectionStorageError }
                .distinctUntilChanged()
                .collect { (conns, err) ->
                    if (err) showBanner(AppStrings.get(R.string.banner_conn_read_fail), BannerTone.ERROR)
                    withContext(Dispatchers.IO) { remoteFiles.register(conns) }
                }
        }
        viewModelScope.launch {
            storageRepository.ensureDemoWorkspaceIfSandboxed()
            _browser.update { it.copy(currentPath = storageRepository.primaryRootPath()) }
            refreshAll()
        }
        viewModelScope.launch {
            AppUpdateDownloadCoordinator.events.collect { event ->
                when (event) {
                    is UpdateDownloadEvent.Completed -> if (event.autoInstall) {
                        showBanner(AppStrings.get(R.string.banner_update_ready), BannerTone.SUCCESS)
                        installUpdate(event.apkPath)
                    }
                    is UpdateDownloadEvent.Failed -> showBanner(event.message, BannerTone.ERROR)
                    UpdateDownloadEvent.Cancelled -> {
                        showBanner(AppStrings.get(R.string.banner_update_cancelled), BannerTone.INFO)
                    }
                }
            }
        }
        viewModelScope.launch {
            delay(1_500L)
            val autoCheck = runCatching {
                preferencesRepository.currentSettings().autoCheckUpdates
            }.getOrDefault(true)
            if (autoCheck) checkForUpdates(silent = true)
        }
    }

    private fun registerNetworkMonitor(app: Application) {
        runCatching {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val seenInitial = AtomicBoolean(false)
            val lastHandle = AtomicLong(-1L)
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val handle = network.networkHandle
                    val prev = lastHandle.getAndSet(handle)
                    if (!seenInitial.compareAndSet(false, true) && prev != handle) {
                        playerLibrary.onNetworkChanged()
                    }
                }

                override fun onLost(network: Network) {
                    if (lastHandle.get() == network.networkHandle) lastHandle.set(-1L)
                    remoteFiles.resetAllForNetworkChange()
                    playerLibrary.onNetworkChanged()
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val handle = network.networkHandle
                    val prev = lastHandle.get()
                    if (seenInitial.get() && prev != -1L && prev != handle) {
                        lastHandle.set(handle)
                        playerLibrary.onNetworkChanged()
                    }
                }
            }
            cm.registerDefaultNetworkCallback(cb)
            connectivityManager = cm
            networkCallback = cb
        }
    }

    fun onResumeCheckPermission() {
        quickShare.refreshSupport()
        val granted = storageRepository.hasAllFilesAccess()
        if (granted != _hasAllFilesAccess.value) {
            _hasAllFilesAccess.value = granted
            _browser.update {
                it.copy(
                    currentPath = storageRepository.primaryRootPath(),
                    activeZipPath = null,
                    remoteArchive = null,
                    zipInnerPrefix = "",
                    zipReturnSmbConfig = null,
                    zipReturnSmbPath = "",
                    activeSmbConfig = null,
                    smbPath = "",
                    items = emptyList(),
                    selectedPaths = emptySet(),
                )
            }
            refreshAll()
        }
        playerLibrary.verifyRemoteConnections(
            autoRescanRecovered = true,
            autoScanUnindexedOnline = false,
            announceOffline = true,
            forceResetSessions = false,
        )
    }

    fun navigateTo(dest: AppDestination) {
        previews.invalidatePending()
        if (dest == AppDestination.HOME && dashboardDirty) refreshDashboard()
        val prev = _currentDestination.value
        _currentDestination.value = dest
        if (dest == AppDestination.FILES && prev != AppDestination.FILES) {
            _browser.update {
                it.copy(
                    openedFromHome = false,
                    entryRootPath = null,
                    zipReturnDestination = null,
                    zipReturnSmbConfig = if (it.inZipMode) it.zipReturnSmbConfig else null,
                    zipReturnSmbPath = if (it.inZipMode) it.zipReturnSmbPath else "",
                )
            }
        }
        if (dest != AppDestination.SETTINGS) {
            settings.closeAppearanceScreen()
            settings.closeLyricTimingScreen()
            settings.closeAboutScreen()
        }
        if (dest == AppDestination.CATEGORIES && prev != dest) categories.ensureLoaded()
    }

    fun checkForUpdates(openAboutIfAvailable: Boolean = false, silent: Boolean = false) {
        val cur = updateState.value
        if (cur is AppUpdateState.Checking || cur is AppUpdateState.Downloading) return
        if (silent && (cur is AppUpdateState.UpdateAvailable || cur is AppUpdateState.ReadyToInstall)) return
        updateCheckJob?.cancel()
        updateCheckJob = viewModelScope.launch {
            if (!silent) AppUpdateDownloadCoordinator.setCheckState(AppUpdateState.Checking)
            val result = appUpdateRepository.checkLatestRelease(BuildConfig.VERSION_NAME)
            if (silent) {
                when (result) {
                    is AppUpdateState.UpdateAvailable -> {
                        AppUpdateDownloadCoordinator.setCheckState(result)
                        _startupUpdatePrompt.value = result.release
                    }
                    is AppUpdateState.UpToDate -> AppUpdateDownloadCoordinator.setCheckState(result)
                    else -> Unit
                }
                return@launch
            }
            AppUpdateDownloadCoordinator.setCheckState(result)
            when (result) {
                is AppUpdateState.UpdateAvailable -> {
                    showBanner(
                        message = AppStrings.get(R.string.banner_update_available, result.release.tagName),
                        tone = BannerTone.SUCCESS,
                        actionLabel = AppStrings.get(R.string.common_view),
                        onAction = ::openUpdatePage,
                    )
                    if (openAboutIfAvailable) openUpdatePage()
                }
                is AppUpdateState.UpToDate -> {
                    showBanner(
                        AppStrings.get(R.string.banner_update_uptodate, result.currentVersion),
                        BannerTone.INFO,
                    )
                }
                is AppUpdateState.NoReleaseYet -> {
                    showBanner(AppStrings.get(R.string.banner_update_none), BannerTone.INFO)
                }
                is AppUpdateState.Error -> showBanner(result.message, BannerTone.WARNING)
                else -> Unit
            }
        }
    }

    fun dismissStartupUpdatePrompt() {
        _startupUpdatePrompt.value = null
    }

    fun runUpdateDownloadInBackground() {
        _startupUpdatePrompt.value = null
        showBanner(AppStrings.get(R.string.banner_update_background), BannerTone.INFO)
    }

    fun openUpdatePage() {
        navigateTo(AppDestination.SETTINGS)
        settings.openAboutScreen()
    }

    fun handleNotificationInstallUpdate(apkPath: String) {
        AppUpdateDownloadCoordinator.clearResultNotification(getApplication())
        val updates = File(getApplication<Application>().cacheDir, "updates")
        val file = runCatching { File(apkPath).canonicalFile }.getOrNull()
        if (file != null && file.parentFile == updates.canonicalFile && file.extension.equals("apk", true) && file.isFile) {
            installUpdate(file.path)
        } else {
            openUpdatePage()
            showBanner(AppStrings.get(R.string.banner_installer_fail), BannerTone.WARNING)
        }
    }

    fun downloadAndInstallUpdate(release: AppReleaseInfo) {
        updateCheckJob?.cancel()
        AppUpdateDownloadCoordinator.startDownload(getApplication(), release)
    }

    // Notification intents can reach the exported launcher. They never enter an authorized service.
    fun installUpdate(path: String) {
        AppUpdateDownloadCoordinator.clearResultNotification(getApplication())
        if (!storageRepository.installApk(path)) {
            showBanner(AppStrings.get(R.string.banner_installer_fail), BannerTone.WARNING)
        }
    }

    fun installFromTools(file: File) {
        if (preferences.value.installMethod == InstallMethod.SYSTEM) {
            if (!storageRepository.installApk(file.absolutePath)) {
                showBanner(AppStrings.get(R.string.banner_installer_fail), BannerTone.WARNING)
            }
        } else {
            previews.openFileItem(FileItem(file.absolutePath, file.name, false, file.length(), file.lastModified()))
        }
    }

    internal suspend fun installPreview(apk: PreviewRequest.Apk, method: InstallMethod) {
        val context = getApplication<Application>()
        check(previews.activePreview.value === apk && apk.problemRes == null)
        if (method == InstallMethod.SYSTEM && apk.item.isApkPackage) {
            check(storageRepository.installApk(apk.item.path)) { AppStrings.get(R.string.banner_installer_fail) }
            return
        }
        val meta = apk.metadata
        check(meta != null && (apk.parts.isNotEmpty() || meta.sha256.isNotEmpty())) {
            AppStrings.get(R.string.installer_invalid)
        }
        ApkInstaller.submit(
            context, method, meta.packageName,
            apk.parts.ifEmpty { listOf(File(apk.item.path)) }, meta.sha256, apk.obbs,
        )
    }

    fun onFileCreated(file: File) {
        file.parent?.let { refreshChangedDirectories(setOf(it)) }
    }

    fun cancelUpdateDownload() {
        updateCheckJob?.cancel()
        AppUpdateDownloadCoordinator.cancelDownload(getApplication())
    }

    fun openExternalUrl(url: String) {
        if (!appUpdateRepository.openUrl(url)) {
            showBanner(AppStrings.get(R.string.banner_browser_fail), BannerTone.WARNING)
        }
    }

    fun openTransferSheet() {
        _showTransferSheet.value = true
    }

    fun closeTransferSheet() {
        _showTransferSheet.value = false
    }

    internal fun openDownload(result: SavedDownload, ids: Set<String>) {
        transferManager.dismissDownloads(ids)
        closeTransferSheet()
        if (result.offerShare) {
            sharePaths(listOf(result.path))
        } else {
            previews.openDownload(result.openTarget())
        }
    }

    fun toggleHomeEditMode() {
        _homeEditMode.update { !it }
    }

    fun openSmbConnection(
        config: SmbConnectionConfig,
        remotePath: String = "",
        fromHome: Boolean = false,
        preserveEntryOrigin: Boolean = false,
        isNavigatingBack: Boolean = false,
    ) {
        previews.invalidatePending()
        val norm = SmbPathUtils.normalize(remotePath)
        browserScrollMemory.onNavigate(
            fromKey = _browser.value.locationKey,
            toKey = "remote:${config.id}::$norm",
            isNavigatingBack = isNavigatingBack,
        )
        _browser.update {
            val nextFromHome = fromHome ||
                (preserveEntryOrigin && it.openedFromHome) ||
                (it.openedFromHome && (it.activeSmbConfig?.id == config.id || norm.isEmpty()))
            val nextEntry = when {
                nextFromHome -> ""
                preserveEntryOrigin -> it.entryRootPath
                else -> null
            }
            it.copy(
                activeSmbConfig = config,
                smbPath = norm,
                activeZipPath = null,
                remoteArchive = null,
                zipInnerPrefix = "",
                zipReturnDestination = null,
                zipReturnSmbConfig = null,
                zipReturnSmbPath = "",
                isRootBrowsing = false,
                items = emptyList(),
                selectedPaths = emptySet(),
                searchQuery = "",
                searchActive = false,
                openedFromHome = nextFromHome,
                entryRootPath = nextEntry,
            )
        }
        _currentDestination.value = AppDestination.FILES
        refreshBrowser()
    }

    fun setRootModeEnabled(enabled: Boolean) = viewModelScope.launch {
        if (!enabled) {
            preferencesRepository.setRootModeEnabled(false)
            showBanner(AppStrings.get(R.string.banner_root_off), BannerTone.INFO)
            if (_browser.value.isRootBrowsing) openDirectory(storageRepository.primaryRootPath())
            return@launch
        }
        val granted = rootRepository.checkRootAccess()
        preferencesRepository.setRootModeEnabled(granted)
        if (granted) {
            showBanner(AppStrings.get(R.string.banner_root_granted), BannerTone.SUCCESS)
            refreshBrowser()
        } else {
            showBanner(AppStrings.get(R.string.banner_root_denied), BannerTone.WARNING)
        }
    }

    private suspend fun pruneDeletedFromState(deleted: List<String>) {
        if (deleted.isEmpty()) return
        val norm = withContext(Dispatchers.Default) { StorageScanPruner.normalizeSet(deleted) }
        dashboard.prune(norm)
        categories.prune(norm)
        withContext(Dispatchers.Default) {
            _browser.update { s ->
                s.copy(
                    items = StorageScanPruner.pruneNormalizedItems(s.items, norm),
                    selectedPaths = s.selectedPaths
                        .filterNot { StorageScanPruner.matchesDeleted(it, norm) }
                        .toSet(),
                )
            }
        }
        details.detailItem.value?.let {
            if (StorageScanPruner.matchesDeleted(it.path, norm)) details.dismissDetails()
        }
    }

    private fun refreshChangedDirectories(directories: Set<String>, reloadCategories: Boolean = true) {
        if (directories.isEmpty()) return
        viewModelScope.launch {
            val s = _browser.value
            val current = s.activeSmbConfig?.let {
                SmbPathUtils.displayUri(it.protocol, it.id, s.smbPath)
            } ?: s.currentPath
            if (!s.inZipMode && current in directories) refreshBrowser()
            if (directories.all(SmbPathUtils::isRemoteUri)) return@launch
            dashboardDirty = true
            // A deletion must not cancel a pending refresh for a transfer or rename.
            if (!reloadCategories && transferRefresh?.isActive == true) return@launch
            transferRefresh?.cancel()
            transferRefresh = launch {
                delay(350)
                if (_currentDestination.value == AppDestination.HOME) refreshDashboard()
                if (reloadCategories) refreshCategories()
            }
        }
    }

    private fun refreshDashboard() {
        dashboardDirty = false
        dashboard.refresh()
    }

    private fun refreshAll() {
        refreshDashboard()
        refreshBrowser()
        refreshCategories()
    }

    private fun refreshCategories() {
        if (_currentDestination.value == AppDestination.CATEGORIES) categories.reload() else categories.invalidate()
    }

    suspend fun jumpToPath(input: String): Boolean {
        val origin = _browser.value
        val target = try {
            directory.resolvePath(origin, input)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        } ?: return false
        if (_currentDestination.value != AppDestination.FILES || _browser.value.locationKey != origin.locationKey) {
            return false
        }
        when {
            target.file != null -> previews.openFileItem(target.file, target.siblings)
            origin.activeSmbConfig != null -> openSmbConnection(origin.activeSmbConfig, target.path)
            origin.activeZipPath != null -> openZipArchive(origin.activeZipPath, target.path)
            else -> openDirectory(target.path)
        }
        return true
    }

    fun openDirectory(
        path: String,
        fromHome: Boolean = false,
        preserveEntryOrigin: Boolean = false,
        asSourceRoot: Boolean = false,
        isNavigatingBack: Boolean = false,
    ) {
        previews.invalidatePending()
        val norm = StorageScanPruner.normalizePath(path)
        browserScrollMemory.onNavigate(
            fromKey = _browser.value.locationKey,
            toKey = "local:$norm",
            isNavigatingBack = isNavigatingBack,
        )
        _browser.update {
            val stays = it.openedFromHome &&
                !it.entryRootPath.isNullOrEmpty() &&
                (norm == it.entryRootPath || norm.startsWith("${it.entryRootPath.trimEnd('/')}/"))
            val nextFromHome = fromHome || ((asSourceRoot || preserveEntryOrigin) && it.openedFromHome) || stays
            val nextEntry = when {
                fromHome || asSourceRoot -> norm
                preserveEntryOrigin || stays -> it.entryRootPath
                else -> null
            }
            it.copy(
                currentPath = path,
                activeZipPath = null,
                remoteArchive = null,
                zipInnerPrefix = "",
                zipReturnDestination = null,
                zipReturnSmbConfig = null,
                zipReturnSmbPath = "",
                activeSmbConfig = null,
                smbPath = "",
                items = emptyList(),
                selectedPaths = emptySet(),
                searchQuery = "",
                searchActive = false,
                openedFromHome = nextFromHome,
                entryRootPath = nextEntry,
            )
        }
        _currentDestination.value = AppDestination.FILES
        refreshBrowser()
    }

    fun openZipArchive(
        zipPath: String,
        innerPrefix: String = "",
        isNavigatingBack: Boolean = false,
        remote: RemoteArchive? = null,
    ) {
        if (browser.value.inZipMode) previews.invalidatePending()
        dashboard.closeStorageInsight()
        browserScrollMemory.onNavigate(
            fromKey = _browser.value.locationKey,
            toKey = "zip:$zipPath::${innerPrefix.trim('/')}",
            isNavigatingBack = isNavigatingBack,
        )
        val origin = _currentDestination.value
        _browser.update { it.enterArchive(zipPath, innerPrefix, origin, remote) }
        _currentDestination.value = AppDestination.FILES
        refreshBrowser()
    }

    fun navigateUpOrHome() {
        if (!navigateUp()) navigateTo(AppDestination.HOME)
    }

    fun navigateUp(): Boolean {
        val state = _browser.value
        val action = BrowserNavigationPolicy.resolveBackAction(
            loc = state.toLocation(),
            primaryRoot = storageRepository.primaryRootPath(),
            rootModeEnabled = preferences.value.rootModeEnabled,
        )
        return when (action) {
            BrowserBackAction.ClearSelection -> {
                directory.clearSelection()
                true
            }
            BrowserBackAction.CloseSearch -> {
                directory.setBrowserSearchActive(false)
                true
            }
            is BrowserBackAction.NavigateSmbParent -> state.activeSmbConfig?.let {
                openSmbConnection(
                    config = it,
                    remotePath = action.parentPath,
                    preserveEntryOrigin = true,
                    isNavigatingBack = true,
                )
                true
            } ?: false
            is BrowserBackAction.NavigateZipParent -> state.activeZipPath?.let {
                openZipArchive(
                    zipPath = it,
                    innerPrefix = action.parentPrefix,
                    isNavigatingBack = true,
                )
                true
            } ?: false
            BrowserBackAction.ExitZipToOrigin -> when {
                state.zipReturnDestination != null -> {
                    browserScrollMemory.clear(state.locationKey)
                    _browser.update {
                        it.copy(
                            activeZipPath = null,
                            remoteArchive = null,
                            zipInnerPrefix = "",
                            zipReturnDestination = null,
                            zipReturnSmbConfig = null,
                            zipReturnSmbPath = "",
                        )
                    }
                    navigateTo(state.zipReturnDestination)
                    true
                }
                state.zipReturnSmbConfig != null -> {
                    openSmbConnection(
                        config = state.zipReturnSmbConfig,
                        remotePath = state.zipReturnSmbPath,
                        preserveEntryOrigin = true,
                        isNavigatingBack = true,
                    )
                    true
                }
                else -> {
                    browserScrollMemory.onNavigate(
                        fromKey = state.locationKey,
                        toKey = "local:${StorageScanPruner.normalizePath(state.currentPath)}",
                        isNavigatingBack = true,
                    )
                    _browser.update { it.copy(activeZipPath = null, remoteArchive = null, zipInnerPrefix = "") }
                    refreshBrowser()
                    true
                }
            }
            BrowserBackAction.ExitZipToBrowser -> {
                browserScrollMemory.onNavigate(
                    fromKey = state.locationKey,
                    toKey = "local:${StorageScanPruner.normalizePath(state.currentPath)}",
                    isNavigatingBack = true,
                )
                _browser.update {
                    it.copy(
                        activeZipPath = null,
                        remoteArchive = null,
                        zipInnerPrefix = "",
                        zipReturnDestination = null,
                        zipReturnSmbConfig = null,
                        zipReturnSmbPath = "",
                    )
                }
                refreshBrowser()
                true
            }
            is BrowserBackAction.NavigateLocalParent -> {
                openDirectory(
                    path = action.parentPath,
                    preserveEntryOrigin = true,
                    isNavigatingBack = true,
                )
                true
            }
            BrowserBackAction.ReturnToHome -> false
        }
    }

    fun refreshBrowser() = directory.refresh()

    fun reloadBrowser() {
        if (browser.value.remoteArchive != null) previews.invalidatePending()
        directory.refresh(reloadArchive = true)
    }

    fun openCategory(category: FileCategory?, query: String = "") {
        _currentDestination.value = AppDestination.CATEGORIES
        categories.open(category, query)
    }

    fun toggleDashboardScan() {
        if (!dashboard.isScanning.value) {
            categories.invalidate()
            refreshDashboard()
        }
        dashboard.toggleStorageScan()
    }

    fun uploadFiles(documents: List<Uri>) {
        if (documents.isEmpty()) return
        val state = browser.value
        val config = state.activeSmbConfig ?: return
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            val items = try {
                withContext(Dispatchers.IO) {
                    val cols = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
                    documents.distinct().map { uri ->
                        require(uri.scheme == "content") { AppStrings.get(R.string.err_invalid_filename) }
                        val (name, size) = resolver.query(uri, cols, null, null, null)?.use { c ->
                            if (!c.moveToFirst()) return@use null
                            val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                            val displayName = c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                            val reportedSize = if (sizeIdx < 0 || c.isNull(sizeIdx)) null else c.getLong(sizeIdx)
                            displayName to reportedSize
                        } ?: error(AppStrings.get(R.string.err_target_missing))
                        require(name != null && validLeaf(name)) { AppStrings.get(R.string.err_invalid_filename) }
                        val len = size?.takeIf { it >= 0L }
                            ?: resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
                        check(len != null && len >= 0L) { AppStrings.get(R.string.err_file_unreadable, name) }
                        FileItem(
                            path = uri.toString(),
                            name = name,
                            isDirectory = false,
                            sizeBytes = len,
                            lastModifiedMs = 0L,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showBanner(e.message ?: AppStrings.get(R.string.err_target_missing), BannerTone.ERROR)
                return@launch
            }
            if (remoteFiles.config(config.id) != config) {
                showBanner(AppStrings.get(R.string.err_remote_config_missing), BannerTone.WARNING)
                return@launch
            }
            transferManager.pasteRemote(
                clipboard = ClipboardState(mode = ClipboardMode.COPY, items = items),
                source = null,
                target = remoteFiles.endpoint(config),
                destination = state.smbPath,
            ) {
                resolver.openInputStream(Uri.parse(it.path))
                    ?: error(AppStrings.get(R.string.err_file_unreadable, it.name))
            }
        }
    }

    fun copyToClipboard(paths: List<String>, mode: ClipboardMode) {
        val state = _browser.value
        if (paths.isEmpty() || state.inZipMode) return
        val selected = paths.toSet()
        val items = state.items.filter { it.path in selected }
        if (items.size != selected.size || items.any { it.isVirtualZipEntry || it.isRemoteSmb != state.inSmbMode }) {
            return
        }
        _clipboard.value = ClipboardState(
            fromRoot = state.isRootBrowsing,
            mode = mode,
            items = items,
        )
        directory.clearSelection()
    }

    fun pasteClipboardHere() {
        val cb = _clipboard.value ?: return
        val state = _browser.value
        if (state.isLoading || state.loadedLocationKey != state.locationKey || state.error != null) return
        val unsupported = state.inZipMode ||
            (state.inSmbMode && cb.fromRoot) ||
            (state.isRootBrowsing && cb.isRemote)
        if (unsupported) {
            showBanner(AppStrings.get(R.string.banner_paste_unsupported), BannerTone.WARNING)
            return
        }
        if (cb.alreadyAt(if (state.inSmbMode) state.smbPath else state.currentPath, state.activeSmbConfig?.id)) {
            // Keep the clipboard so the user can still choose a different destination.
            showBanner(AppStrings.get(R.string.file_same_dir), BannerTone.INFO)
            return
        }
        if (state.inSmbMode || cb.isRemote) {
            val source = cb.items.first().smbConnectionId?.let(remoteFiles::config)
            val target = state.activeSmbConfig
            val sourceMissing = cb.isRemote && (source == null || cb.items.any { it.remoteSource != source.cacheSource })
            val targetChanged = target != null && remoteFiles.config(target.id) != target
            if (sourceMissing || targetChanged) {
                showBanner(AppStrings.get(R.string.err_remote_config_missing), BannerTone.WARNING)
                return
            }
            if (_clipboard.compareAndSet(cb, null)) {
                transferManager.pasteRemote(
                    clipboard = cb,
                    source = source?.let(remoteFiles::endpoint),
                    target = target?.let(remoteFiles::endpoint),
                    destination = if (target == null) state.currentPath else state.smbPath,
                )
            }
            return
        }
        if (state.isRootBrowsing || cb.fromRoot) {
            if (!preferences.value.rootModeEnabled) {
                showBanner(AppStrings.get(R.string.banner_paste_unsupported), BannerTone.WARNING)
                return
            }
            viewModelScope.launch {
                rootRepository.copyOrMove(cb.paths, state.currentPath, cb.mode == ClipboardMode.MOVE)
                    .onSuccess {
                        _clipboard.compareAndSet(cb, null)
                        showBanner(AppStrings.get(R.string.banner_root_op_done), BannerTone.SUCCESS)
                        refreshBrowser()
                    }
                    .onFailure {
                        showBanner(AppStrings.get(R.string.banner_root_op_fail, it.message ?: ""), BannerTone.ERROR)
                    }
            }
        } else {
            _clipboard.compareAndSet(cb, null)
            transferManager.copyOrMove(
                paths = cb.paths,
                destinationDir = state.currentPath,
                isMove = cb.mode == ClipboardMode.MOVE,
            )
        }
    }

    fun clearClipboard() {
        _clipboard.value = null
    }

    fun createFolder(name: String) = createEntry(name, isFolder = true)
    fun createTextFile(name: String) = createEntry(name, isFolder = false)

    private fun createEntry(name: String, isFolder: Boolean) {
        if (!validLeaf(name.trim())) {
            showBanner(AppStrings.get(R.string.banner_invalid_name), BannerTone.WARNING)
            return
        }
        val state = _browser.value
        val rootEnabled = preferences.value.rootModeEnabled
        viewModelScope.launch {
            val res = when {
                state.activeSmbConfig != null -> {
                    val repo = remoteFiles[state.activeSmbConfig.protocol]
                    if (isFolder) repo.createFolder(state.activeSmbConfig, state.smbPath, name)
                    else repo.createTextFile(state.activeSmbConfig, state.smbPath, name)
                }
                state.isRootBrowsing -> {
                    if (isFolder) rootRepository.createFolder(state.currentPath, name)
                    else rootRepository.createTextFile(state.currentPath, name)
                }
                else -> {
                    val local = (
                        if (isFolder) storageRepository.createFolder(state.currentPath, name)
                        else storageRepository.createTextFile(state.currentPath, name)
                        ).map { }
                    if (local.isFailure && rootEnabled) {
                        if (isFolder) rootRepository.createFolder(state.currentPath, name)
                        else rootRepository.createTextFile(state.currentPath, name)
                    } else {
                        local
                    }
                }
            }
            res.onSuccess {
                val msgRes = if (isFolder) R.string.banner_folder_created else R.string.banner_file_created
                showBanner(AppStrings.get(msgRes, name), BannerTone.SUCCESS)
                if (state.inSmbMode) refreshBrowser() else refreshChangedDirectories(setOf(state.currentPath))
            }.onFailure {
                showBanner(it.message ?: AppStrings.get(R.string.banner_create_fail), BannerTone.ERROR)
            }
        }
    }

    fun renameItem(item: FileItem, newName: String) {
        if (!validLeaf(newName.trim())) {
            showBanner(AppStrings.get(R.string.banner_invalid_name), BannerTone.WARNING)
            return
        }
        val cfg = remoteFiles.configFor(item, _browser.value.activeSmbConfig)
        val rootEnabled = preferences.value.rootModeEnabled
        viewModelScope.launch {
            val res = when {
                item.isRemoteSmb && cfg != null && item.smbRelativePath != null -> {
                    remoteFiles[cfg.protocol].rename(cfg, item.smbRelativePath, newName, item.isDirectory)
                }
                item.isRemoteSmb -> Result.failure(IllegalStateException(AppStrings.get(R.string.banner_remote_expired)))
                item.isRootProtected -> rootRepository.rename(item.path, newName)
                else -> {
                    storageRepository.rename(item.path, newName).map { }.let {
                        if (it.isFailure && rootEnabled) rootRepository.rename(item.path, newName) else it
                    }
                }
            }
            res.onSuccess {
                if (!item.isRemoteSmb && !item.isVirtualZipEntry) dashboard.rename(item, newName.trim())
                showBanner(AppStrings.get(R.string.banner_renamed, newName), BannerTone.SUCCESS)
                if (item.isRemoteSmb) refreshBrowser()
                else refreshChangedDirectories(setOfNotNull(File(item.path).parent))
            }.onFailure {
                showBanner(it.message ?: AppStrings.get(R.string.banner_rename_fail), BannerTone.ERROR)
            }
        }
    }

    fun deleteScanned(items: List<FileItem>, kind: StorageInsightKind) {
        if (items.isEmpty() || _isDeleting.value) return
        viewModelScope.launch {
            _isDeleting.value = true
            try {
                val out = storageRepository.deleteScanned(items, kind)
                applySnapshotDeletion(out)
                if (out.failedPaths.isNotEmpty()) dashboard.triggerStorageScan()
            } finally {
                _isDeleting.value = false
            }
        }
    }

    private suspend fun applySnapshotDeletion(out: StorageRepository.DeleteOutcome) {
        // Externally removed files are skipped, not counted or reported to MediaStore as our deletions.
        if (out.missingPaths.isNotEmpty()) pruneDeletedFromState(out.missingPaths)
        applyLocalDeletions(out.deletedPaths)
        if (out.failedPaths.isEmpty()) {
            showBanner(AppStrings.get(R.string.banner_deleted_count, out.deletedPaths.size), BannerTone.SUCCESS)
        } else {
            showBanner(
                AppStrings.get(R.string.banner_scan_skipped, out.deletedPaths.size, out.failedPaths.size),
                BannerTone.WARNING,
            )
        }
    }

    private suspend fun applyLocalDeletions(deleted: List<String>) {
        if (deleted.isEmpty()) return
        pruneDeletedFromState(deleted)
        viewModelScope.launch {
            storageRepository.notifyMediaStoreDeleted(deleted)
            // pruneDeletedFromState already updated the visible results and the search snapshot.
            refreshChangedDirectories(
                deleted.mapNotNullTo(mutableSetOf()) { File(it).parent },
                reloadCategories = false,
            )
        }
    }

    fun deletePaths(paths: List<String>) {
        if (paths.isEmpty() || _isDeleting.value) return
        val categoryResults = if (_currentDestination.value == AppDestination.CATEGORIES) {
            categories.categoryFiles.value
        } else null
        val state = _browser.value
        val rootEnabled = preferences.value.rootModeEnabled
        viewModelScope.launch {
            _isDeleting.value = true
            try {
                if (paths.all(SmbPathUtils::isRemoteUri)) {
                    val cfg = state.activeSmbConfig ?: run {
                        showBanner(AppStrings.get(R.string.banner_remote_expired), BannerTone.ERROR)
                        return@launch
                    }
                    val deletedRemote = mutableListOf<String>()
                    try {
                        val byPath = withContext(Dispatchers.Default) { state.items.associateBy { it.path } }
                        for (path in paths) {
                            val item = byPath[path] ?: continue
                            check(item.smbConnectionId == cfg.id) { AppStrings.get(R.string.banner_remote_expired) }
                            val rel = item.smbRelativePath ?: continue
                            remoteFiles[cfg.protocol].delete(cfg, rel, item.isDirectory).getOrThrow()
                            deletedRemote.add(path)
                        }
                        directory.clearSelection()
                        showBanner(AppStrings.get(R.string.banner_deleted_count, deletedRemote.size), BannerTone.SUCCESS)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        showBanner(e.message ?: AppStrings.get(R.string.banner_delete_fail), BannerTone.ERROR)
                    } finally {
                        if (deletedRemote.isNotEmpty()) pruneDeletedFromState(deletedRemote)
                        if (browser.value.activeSmbConfig?.id == cfg.id) refreshBrowser()
                    }
                    return@launch
                }
                if (categoryResults != null) {
                    applySnapshotDeletion(storageRepository.deleteCategoryFiles(paths, categoryResults))
                    return@launch
                }
                val deleted = mutableListOf<String>()
                val failed = mutableListOf<String>()
                if (state.isRootBrowsing && paths.all { it.startsWith(state.currentPath) }) {
                    val (rd, rf) = rootRepository.deletePathsIndividually(paths)
                    deleted += rd
                    failed += rf
                } else {
                    val out = storageRepository.deletePaths(paths)
                    deleted += out.deletedPaths
                    if (out.failedPaths.isNotEmpty()) {
                        if (rootEnabled) {
                            val (rd, rf) = rootRepository.deletePathsIndividually(out.failedPaths)
                            deleted += rd
                            failed += rf
                        } else {
                            failed += out.failedPaths
                        }
                    }
                }
                applyLocalDeletions(deleted)
                when {
                    failed.isEmpty() -> {
                        showBanner(AppStrings.get(R.string.banner_deleted_count, deleted.size), BannerTone.SUCCESS)
                    }
                    deleted.isNotEmpty() -> {
                        showBanner(
                            AppStrings.get(R.string.banner_deleted_partial, deleted.size, failed.size),
                            BannerTone.WARNING,
                        )
                    }
                    !rootEnabled -> {
                        showBanner(AppStrings.get(R.string.banner_delete_no_perm), BannerTone.ERROR)
                    }
                    else -> {
                        showBanner(AppStrings.get(R.string.banner_root_delete_fail), BannerTone.ERROR)
                    }
                }
            } finally {
                _isDeleting.value = false
            }
        }
    }

    fun compressPaths(paths: List<String>, archiveName: String, offerShare: Boolean = false) {
        if (!validLeaf(archiveName.trim())) {
            showBanner(AppStrings.get(R.string.banner_invalid_name), BannerTone.WARNING)
            return
        }
        val name = archiveName.trim()
        val format = ArchiveFormat.fromName(name)?.takeIf { it in ArchiveFormat.writable } ?: ArchiveFormat.ZIP
        val clean = format.outputName(name)
        directory.clearSelection()
        transferManager.compress(paths, File(_browser.value.currentPath, clean).absolutePath, offerShare)
    }

    fun extractActiveZipHere() {
        val state = _browser.value
        if (state.canExtractActiveArchive) state.activeZipPath?.let(archives::request)
    }

    fun extractZipItem(item: FileItem) = archives.request(listOf(item))

    fun onTextSaved(item: FileItem) {
        showBanner(AppStrings.get(R.string.banner_saved_item, item.name), BannerTone.SUCCESS)
        if (item.isRemoteSmb) {
            if (item.smbConnectionId == browser.value.activeSmbConfig?.id) refreshBrowser()
        } else {
            refreshChangedDirectories(setOfNotNull(File(item.path).parent))
        }
    }

    fun copyTextToSystemClipboard(label: String, text: String) {
        val clipboard = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        showBanner(AppStrings.get(R.string.banner_copied_label, label), BannerTone.SUCCESS)
    }

    fun sharePaths(paths: List<String>) {
        if (!storageRepository.shareFiles(paths)) {
            showBanner(AppStrings.get(R.string.file_share_unavailable), BannerTone.WARNING)
        }
    }

    fun resetConnectionStorage() {
        viewModelScope.launch {
            runCatching { preferencesRepository.resetConnections() }
                .onFailure { showBanner(AppStrings.get(R.string.banner_conn_save_fail), BannerTone.ERROR) }
        }
    }

    fun showBanner(
        message: String,
        tone: BannerTone = BannerTone.INFO,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    ) {
        _banners.update {
            listOf(
                AppBannerMessage(
                    id = bannerIdGen.getAndIncrement(),
                    message = message,
                    tone = tone,
                    actionLabel = actionLabel,
                    onAction = onAction,
                ),
            ) + it
        }
    }

    fun dismissBanner(id: Long) {
        _banners.update { list -> list.filterNot { it.id == id } }
    }

    override fun onCleared() {
        quickShare.dismiss()
        updateCheckJob?.cancel()
        networkCallback?.let { runCatching { connectivityManager?.unregisterNetworkCallback(it) } }
        networkCallback = null
        connectivityManager = null
        audioPlayer.release()
        super.onCleared()
    }
}
