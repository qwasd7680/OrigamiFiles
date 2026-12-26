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
import com.origami.files.BuildConfig
import com.origami.files.OrigamiApplication
import com.origami.files.R
import com.origami.files.data.AppBannerMessage
import com.origami.files.data.AppPreferences
import com.origami.files.data.AppReleaseInfo
import com.origami.files.data.AppUpdateDownloadCoordinator
import com.origami.files.data.AppUpdateRepository
import com.origami.files.data.AppUpdateState
import com.origami.files.data.UpdateDownloadEvent
import com.origami.files.data.BannerTone
import com.origami.files.data.BrowserBackAction
import com.origami.files.data.BrowserNavigationPolicy
import com.origami.files.data.ClipboardMode
import com.origami.files.data.ClipboardState
import com.origami.files.data.FileItem
import com.origami.files.data.MediaLibraryIndexStore
import com.origami.files.data.RemoteHttpImageFetcher
import com.origami.files.data.RootRepository
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.StorageInsightKind
import com.origami.files.data.StorageRepository
import com.origami.files.data.StorageScanPruner
import com.origami.files.data.TransferManager
import com.origami.files.data.TransferTask
import com.origami.files.data.UserPlaylistStore
import com.origami.files.data.VideoMetadataCacheStore
import com.origami.files.data.VideoMetadataScraper
import com.origami.files.data.apk.ApkKeystoreManager
import com.origami.files.data.validLeaf
import com.origami.files.i18n.AppStrings
import com.origami.files.media.AudioPlaybackManager
import com.origami.files.ui.components.AppDestination
import com.origami.files.ui.theme.FileCategory
import java.io.File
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
    val apkKeystoreManager = ApkKeystoreManager(application.filesDir)

    private val bannerIdGen = AtomicLong(1L)
    private val _banners = MutableStateFlow<List<AppBannerMessage>>(emptyList())
    val banners: StateFlow<List<AppBannerMessage>> = _banners.asStateFlow()

    val preferences: StateFlow<AppPreferences> = preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppPreferences())

    val transferManager = TransferManager(
        scope = viewModelScope,
        onBanner = { msg, tone -> showBanner(msg, tone) },
        onCompleted = ::refreshChangedDirectories,
        onPartialChange = ::refreshChangedDirectories,
    )
    val transferTasks: StateFlow<List<TransferTask>> = transferManager.tasks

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

    private val notify: (String, BannerTone) -> Unit = { message, tone -> showBanner(message, tone) }
    internal val directory = BrowserController(
        viewModelScope, storageRepository, preferencesRepository, rootRepository, remoteFiles, _browser,
        onRemoteSuccess = { connId -> playerLibrary.reportRemoteSuccess(connId) },
        onRemoteError = { connId -> playerLibrary.reportRemoteError(connId) },
    )
    internal val dashboard = StorageController(viewModelScope, storageRepository, notify, ::pruneDeletedFromState)
    internal val categories = CategoryController(viewModelScope, storageRepository, preferencesRepository, notify)
    internal val details = FileDetailsController(viewModelScope, storageRepository)
    internal val settings = SettingsController(
        viewModelScope, preferencesRepository, preferences, playbackHistoryStore, ::refreshBrowser,
        onSortChanged = {
            if (_currentDestination.value == AppDestination.CATEGORIES) categories.reload()
            refreshBrowser()
        },
        showBanner = notify,
    )
    internal val connections = ConnectionController(
        viewModelScope, preferencesRepository, remoteFiles, browser, transferManager, notify,
        openSaved = { openSmbConnection(it, fromHome = _currentDestination.value == AppDestination.HOME) },
        onDeleted = { if (browser.value.activeSmbConfig?.id == it) openDirectory(storageRepository.primaryRootPath()) },
    )
    val audioPlayer: AudioPlaybackManager = AudioPlaybackManager(
        appContext = application,
        scope = viewModelScope,
        remoteFiles = remoteFiles,
        historyStore = playbackHistoryStore,
        preferences = preferences,
        onStopRequestedFromNotification = {
            if (previews.activePreview.value is PreviewRequest.Media) {
                previews.closePreview()
            }
        },
        onRemoteConnectionError = { connId ->
            playerLibrary.reportRemoteError(connId)
        },
    )

    internal val previews: PreviewController = PreviewController(
        viewModelScope, storageRepository, preferencesRepository, rootRepository, remoteFiles, browser, notify,
        closeInsight = dashboard::closeStorageInsight,
        openDirectory = { openDirectory(it, preserveEntryOrigin = true) },
        openZipArchive = ::openZipArchive,
        openSmbConnection = { cfg, path -> openSmbConnection(cfg, path, preserveEntryOrigin = true) },
        showDetails = details::showDetails,
        onStartAudio = { item, library ->
            audioPlayer.play(item, library, keepAliveOnClose = preferences.value.playerModeEnabled)
        },
        onStartVideo = {
            audioPlayer.pause()
        },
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

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    init {
        registerNetworkMonitor(application)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { storageRepository.previewCache.trim() }
            runCatching {
                val retention = preferencesRepository.currentSettings().playbackHistoryRetentionDays
                playbackHistoryStore.pruneExpired(retention)
            }
        }
        viewModelScope.launch {
            preferences.map { it.smbConnections to it.connectionStorageError }
                .distinctUntilChanged()
                .collect { (connections, error) ->
                    if (error) showBanner(AppStrings.get(R.string.banner_conn_read_fail), BannerTone.ERROR)
                    withContext(Dispatchers.IO) { remoteFiles.register(connections) }
                }
        }
        viewModelScope.launch {
            storageRepository.ensureDemoWorkspaceIfSandboxed()
            val root = storageRepository.primaryRootPath()
            _browser.update { it.copy(currentPath = root) }
            refreshAll()
        }
        viewModelScope.launch {
            AppUpdateDownloadCoordinator.events.collect { event ->
                when (event) {
                    is UpdateDownloadEvent.Completed -> {
                        if (event.autoInstall) {
                            showBanner(AppStrings.get(R.string.banner_update_ready), BannerTone.SUCCESS)
                            installPackage(event.apkPath)
                        }
                    }
                    is UpdateDownloadEvent.Failed -> {
                        showBanner(event.message, BannerTone.ERROR)
                    }
                    UpdateDownloadEvent.Cancelled -> {
                        showBanner(AppStrings.get(R.string.banner_update_cancelled), BannerTone.INFO)
                    }
                }
            }
        }
        viewModelScope.launch {
            delay(1_500L)
            val autoCheck = runCatching { preferencesRepository.currentSettings().autoCheckUpdates }.getOrDefault(true)
            if (autoCheck) {
                checkForUpdates(silent = true)
            }
        }
    }

    private fun registerNetworkMonitor(app: Application) {
        runCatching {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val seenInitial = java.util.concurrent.atomic.AtomicBoolean(false)
            val lastNetHandle = java.util.concurrent.atomic.AtomicLong(-1L)
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val handle = network.networkHandle
                    val prev = lastNetHandle.getAndSet(handle)
                    if (!seenInitial.compareAndSet(false, true) && prev != handle) {
                        playerLibrary.onNetworkChanged()
                    }
                }

                override fun onLost(network: Network) {
                    if (lastNetHandle.get() == network.networkHandle) {
                        lastNetHandle.set(-1L)
                    }
                    remoteFiles.resetAllForNetworkChange()
                    playerLibrary.onNetworkChanged()
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val handle = network.networkHandle
                    val prev = lastNetHandle.get()
                    if (seenInitial.get() && prev != -1L && prev != handle) {
                        lastNetHandle.set(handle)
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
        val granted = storageRepository.hasAllFilesAccess()
        if (granted != _hasAllFilesAccess.value) {
            _hasAllFilesAccess.value = granted
            val root = storageRepository.primaryRootPath()
            _browser.update {
                it.copy(currentPath = root, activeZipPath = null, zipInnerPrefix = "", activeSmbConfig = null, smbPath = "", items = emptyList(), selectedPaths = emptySet())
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
                    zipReturnSmbConfig = null,
                    zipReturnSmbPath = "",
                )
            }
        }
        if (dest != AppDestination.SETTINGS) {
            settings.closeAppearanceScreen()
            settings.closeLyricTimingScreen()
            settings.closeAboutScreen()
        }
        if (dest == AppDestination.CATEGORIES && prev != dest) {
            categories.reload()
        }
    }

    fun checkForUpdates(openAboutIfAvailable: Boolean = false, silent: Boolean = false) {
        val current = updateState.value
        if (current is AppUpdateState.Checking || current is AppUpdateState.Downloading) return
        if (silent && (current is AppUpdateState.UpdateAvailable || current is AppUpdateState.ReadyToInstall)) return
        updateCheckJob?.cancel()
        updateCheckJob = viewModelScope.launch {
            if (!silent) {
                AppUpdateDownloadCoordinator.setCheckState(AppUpdateState.Checking)
            }
            val result = try {
                appUpdateRepository.checkLatestRelease(BuildConfig.VERSION_NAME)
            } catch (e: CancellationException) {
                throw e
            }
            if (silent) {
                when (result) {
                    is AppUpdateState.UpdateAvailable -> {
                        AppUpdateDownloadCoordinator.setCheckState(result)
                        _startupUpdatePrompt.value = result.release
                    }
                    is AppUpdateState.UpToDate -> {
                        AppUpdateDownloadCoordinator.setCheckState(result)
                    }
                    else -> Unit // Stay completely silent on startup network errors or no-release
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
                    if (openAboutIfAvailable) {
                        openUpdatePage()
                    }
                }
                is AppUpdateState.UpToDate -> {
                    showBanner(AppStrings.get(R.string.banner_update_uptodate, result.currentVersion), BannerTone.INFO)
                }
                is AppUpdateState.NoReleaseYet -> {
                    showBanner(AppStrings.get(R.string.banner_update_none), BannerTone.INFO)
                }
                is AppUpdateState.Error -> {
                    showBanner(result.message, BannerTone.WARNING)
                }
                else -> {}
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
        if (File(apkPath).isFile) {
            installPackage(apkPath)
        } else {
            openUpdatePage()
            showBanner(AppStrings.get(R.string.banner_installer_fail), BannerTone.WARNING)
        }
    }

    fun downloadAndInstallUpdate(release: AppReleaseInfo) {
        updateCheckJob?.cancel()
        AppUpdateDownloadCoordinator.startDownload(getApplication(), release)
    }

    fun installPackage(path: String) {
        AppUpdateDownloadCoordinator.clearResultNotification(getApplication())
        if (!storageRepository.installApk(path)) {
            showBanner(AppStrings.get(R.string.banner_installer_fail), BannerTone.WARNING)
        }
    }

    fun onApkOutputCreated(file: File) {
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
    fun openTransferSheet() { _showTransferSheet.value = true }
    fun closeTransferSheet() { _showTransferSheet.value = false }
    fun toggleHomeEditMode() { _homeEditMode.update { !it } }

    fun openSmbConnection(
        config: SmbConnectionConfig,
        remotePath: String = "",
        fromHome: Boolean = false,
        preserveEntryOrigin: Boolean = false,
        isNavigatingBack: Boolean = false,
    ) {
        previews.invalidatePending()
        val normalized = SmbPathUtils.normalize(remotePath)
        val fromKey = _browser.value.locationKey
        val toKey = "remote:${config.id}::$normalized"
        browserScrollMemory.onNavigate(fromKey, toKey, isNavigatingBack = isNavigatingBack)
        _browser.update {
            val keepsHomeOrigin = it.openedFromHome && (it.activeSmbConfig?.id == config.id || normalized.isEmpty())
            val nextFromHome = when {
                fromHome -> true
                preserveEntryOrigin -> it.openedFromHome
                keepsHomeOrigin -> true
                else -> false
            }
            val nextEntryRoot = when {
                nextFromHome -> ""
                preserveEntryOrigin -> it.entryRootPath
                else -> null
            }
            it.copy(
                activeSmbConfig = config,
                smbPath = normalized,
                activeZipPath = null,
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
                entryRootPath = nextEntryRoot,
            )
        }
        _currentDestination.value = AppDestination.FILES
        refreshBrowser()
    }

    fun setRootModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (!enabled) {
                preferencesRepository.setRootModeEnabled(false)
                showBanner(AppStrings.get(R.string.banner_root_off), BannerTone.INFO)
                if (_browser.value.isRootBrowsing) {
                    openDirectory(storageRepository.primaryRootPath())
                }
                return@launch
            }
            val granted = rootRepository.checkRootAccess()
            if (granted) {
                preferencesRepository.setRootModeEnabled(true)
                showBanner(AppStrings.get(R.string.banner_root_granted), BannerTone.SUCCESS)
                refreshBrowser()
            } else {
                preferencesRepository.setRootModeEnabled(false)
                showBanner(AppStrings.get(R.string.banner_root_denied), BannerTone.WARNING)
            }
        }
    }

    private suspend fun pruneDeletedFromState(deleted: List<String>) {
        if (deleted.isEmpty()) return
        val deletedNorm = withContext(Dispatchers.Default) { StorageScanPruner.normalizeSet(deleted) }
        dashboard.prune(deletedNorm)
        categories.prune(deletedNorm)
        withContext(Dispatchers.Default) {
            _browser.update { state ->
                state.copy(
                    items = StorageScanPruner.pruneNormalizedItems(state.items, deletedNorm),
                    selectedPaths = state.selectedPaths.filterNot { StorageScanPruner.matchesDeleted(it, deletedNorm) }.toSet(),
                )
            }
        }
        details.detailItem.value?.let {
            if (StorageScanPruner.matchesDeleted(it.path, deletedNorm)) details.dismissDetails()
        }
    }

    private var dashboardDirty = false
    private var transferRefresh: Job? = null

    private fun refreshChangedDirectories(directories: Set<String>) {
        if (directories.isEmpty()) return
        viewModelScope.launch {
            val state = _browser.value
            val current = state.activeSmbConfig?.let { SmbPathUtils.displayUri(it.protocol, it.id, state.smbPath) }
                ?: state.currentPath
            if (!state.inZipMode && current in directories) refreshBrowser()
            if (directories.all(SmbPathUtils::isRemoteUri)) return@launch
            dashboardDirty = true
            transferRefresh?.cancel()
            transferRefresh = launch {
                delay(350)
                if (_currentDestination.value == AppDestination.HOME) refreshDashboard()
                if (_currentDestination.value == AppDestination.CATEGORIES) categories.reload()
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
        if (_currentDestination.value == AppDestination.CATEGORIES) categories.reload()
    }

    fun openDirectory(
        path: String,
        fromHome: Boolean = false,
        preserveEntryOrigin: Boolean = false,
        asSourceRoot: Boolean = false,
        isNavigatingBack: Boolean = false,
    ) {
        previews.invalidatePending()
        val normPath = StorageScanPruner.normalizePath(path)
        val fromKey = _browser.value.locationKey
        val toKey = "local:$normPath"
        browserScrollMemory.onNavigate(fromKey, toKey, isNavigatingBack = isNavigatingBack)
        _browser.update {
            val staysUnderEntry = it.openedFromHome &&
                it.entryRootPath != null &&
                it.entryRootPath.isNotEmpty() &&
                (normPath == it.entryRootPath || normPath.startsWith("${it.entryRootPath.trimEnd('/')}/"))
            val nextFromHome = when {
                fromHome -> true
                asSourceRoot -> it.openedFromHome
                preserveEntryOrigin -> it.openedFromHome
                staysUnderEntry -> true
                else -> false
            }
            val nextEntryRoot = when {
                fromHome -> normPath
                asSourceRoot -> normPath
                preserveEntryOrigin -> it.entryRootPath
                staysUnderEntry -> it.entryRootPath
                else -> null
            }
            it.copy(
                currentPath = path,
                activeZipPath = null,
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
                entryRootPath = nextEntryRoot,
            )
        }
        _currentDestination.value = AppDestination.FILES
        refreshBrowser()
    }

    fun openZipArchive(zipPath: String, innerPrefix: String = "", isNavigatingBack: Boolean = false) {
        dashboard.closeStorageInsight()
        val fromKey = _browser.value.locationKey
        val toKey = "zip:$zipPath::${innerPrefix.trim('/')}"
        browserScrollMemory.onNavigate(fromKey, toKey, isNavigatingBack = isNavigatingBack)
        val currentDest = _currentDestination.value
        _browser.update {
            val enteringNewZip = innerPrefix.isEmpty() && it.activeZipPath != zipPath
            val originDest = if (enteringNewZip) currentDest.takeIf { d -> d != AppDestination.FILES } else it.zipReturnDestination
            val originSmbCfg = if (enteringNewZip) {
                if (currentDest == AppDestination.FILES) it.activeSmbConfig else null
            } else {
                it.zipReturnSmbConfig
            }
            val originSmbPath = if (enteringNewZip) {
                if (originSmbCfg != null) it.smbPath else ""
            } else {
                it.zipReturnSmbPath
            }
            it.copy(
                activeZipPath = zipPath,
                zipInnerPrefix = innerPrefix,
                zipReturnDestination = originDest,
                zipReturnSmbConfig = originSmbCfg,
                zipReturnSmbPath = originSmbPath,
                activeSmbConfig = null,
                smbPath = "",
                items = emptyList(),
                selectedPaths = emptySet(),
                searchQuery = "",
                searchActive = false,
            )
        }
        _currentDestination.value = AppDestination.FILES
        refreshBrowser()
    }

    fun navigateUpOrHome() {
        if (!navigateUp()) {
            navigateTo(AppDestination.HOME)
        }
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
            is BrowserBackAction.NavigateSmbParent -> {
                val cfg = state.activeSmbConfig ?: return false
                openSmbConnection(cfg, action.parentPath, preserveEntryOrigin = true, isNavigatingBack = true)
                true
            }
            is BrowserBackAction.NavigateZipParent -> {
                val zip = state.activeZipPath ?: return false
                openZipArchive(zip, action.parentPrefix, isNavigatingBack = true)
                true
            }
            BrowserBackAction.ExitZipToOrigin -> {
                val originDest = state.zipReturnDestination
                val originSmbCfg = state.zipReturnSmbConfig
                val originSmbPath = state.zipReturnSmbPath
                when {
                    originDest != null -> {
                        browserScrollMemory.clear(state.locationKey)
                        _browser.update {
                            it.copy(
                                activeZipPath = null,
                                zipInnerPrefix = "",
                                zipReturnDestination = null,
                                zipReturnSmbConfig = null,
                                zipReturnSmbPath = "",
                            )
                        }
                        navigateTo(originDest)
                        true
                    }
                    originSmbCfg != null -> {
                        openSmbConnection(originSmbCfg, originSmbPath, preserveEntryOrigin = true, isNavigatingBack = true)
                        true
                    }
                    else -> {
                        val toKey = "local:${StorageScanPruner.normalizePath(state.currentPath)}"
                        browserScrollMemory.onNavigate(state.locationKey, toKey, isNavigatingBack = true)
                        _browser.update { it.copy(activeZipPath = null, zipInnerPrefix = "") }
                        refreshBrowser()
                        true
                    }
                }
            }
            BrowserBackAction.ExitZipToBrowser -> {
                val toKey = "local:${StorageScanPruner.normalizePath(state.currentPath)}"
                browserScrollMemory.onNavigate(state.locationKey, toKey, isNavigatingBack = true)
                _browser.update {
                    it.copy(
                        activeZipPath = null,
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
                openDirectory(action.parentPath, preserveEntryOrigin = true, isNavigatingBack = true)
                true
            }
            BrowserBackAction.ReturnToHome -> false
        }
    }

    fun refreshBrowser() = directory.refresh()

    fun openCategory(category: FileCategory?) {
        _currentDestination.value = AppDestination.CATEGORIES
        categories.select(category)
    }

    fun uploadFiles(documents: List<Uri>) {
        if (documents.isEmpty()) return
        val state = browser.value
        val config = state.activeSmbConfig ?: return
        val resolver = getApplication<Application>().contentResolver
        viewModelScope.launch {
            val items = try {
                withContext(Dispatchers.IO) {
                    val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
                    documents.distinct().map { uri ->
                        require(uri.scheme == "content") { AppStrings.get(R.string.err_invalid_filename) }
                        val (name, size) = resolver.query(uri, columns, null, null, null)?.use { cursor ->
                            if (!cursor.moveToFirst()) return@use null
                            val name = cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                            val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                            name to if (index < 0 || cursor.isNull(index)) null else cursor.getLong(index)
                        } ?: error(AppStrings.get(R.string.err_target_missing))
                        require(name != null && validLeaf(name)) { AppStrings.get(R.string.err_invalid_filename) }
                        val length = size?.takeIf { it >= 0L }
                            ?: resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
                        check(length != null && length >= 0L) { AppStrings.get(R.string.err_file_unreadable, name) }
                        FileItem(uri.toString(), name, false, length, 0L)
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
                ClipboardState(mode = ClipboardMode.COPY, items = items), null, remoteFiles.endpoint(config), state.smbPath,
            ) { item ->
                resolver.openInputStream(Uri.parse(item.path))
                    ?: error(AppStrings.get(R.string.err_file_unreadable, item.name))
            }
        }
    }

    fun copyToClipboard(paths: List<String>, mode: ClipboardMode) {
        val state = _browser.value
        if (paths.isEmpty() || state.inZipMode) return
        val selected = paths.toSet()
        val items = state.items.filter { it.path in selected }
        if (items.size != selected.size || items.any { it.isVirtualZipEntry || it.isRemoteSmb != state.inSmbMode }) return
        _clipboard.value = ClipboardState(mode = mode, items = items, fromRoot = state.isRootBrowsing)
        directory.clearSelection()
        showBanner(
            AppStrings.get(if (mode == ClipboardMode.COPY) R.string.banner_clip_copy else R.string.banner_clip_move, paths.size),
            BannerTone.INFO,
        )
    }

    fun pasteClipboardHere() {
        val cb = _clipboard.value ?: return
        val state = _browser.value
        if (state.isLoading || state.loadedLocationKey != state.locationKey || state.error != null) return
        if (state.inZipMode || (state.inSmbMode && cb.fromRoot) || (state.isRootBrowsing && cb.isRemote)) {
            showBanner(AppStrings.get(R.string.banner_paste_unsupported), BannerTone.WARNING)
            return
        }
        if (state.inSmbMode || cb.isRemote) {
            val source = cb.items.first().smbConnectionId?.let(remoteFiles::config)
            val target = state.activeSmbConfig
            if ((cb.isRemote && (source == null || cb.items.any { it.remoteSource != source.cacheSource })) ||
                (target != null && remoteFiles.config(target.id) != target)
            ) {
                showBanner(AppStrings.get(R.string.err_remote_config_missing), BannerTone.WARNING)
                return
            }
            if (_clipboard.compareAndSet(cb, null)) {
                transferManager.pasteRemote(
                    cb, source?.let(remoteFiles::endpoint), target?.let(remoteFiles::endpoint),
                    if (target == null) state.currentPath else state.smbPath,
                )
            }
            return
        }
        val dest = state.currentPath
        if (state.isRootBrowsing || cb.fromRoot) {
            if (!preferences.value.rootModeEnabled) {
                showBanner(AppStrings.get(R.string.banner_paste_unsupported), BannerTone.WARNING)
                return
            }
            viewModelScope.launch {
                rootRepository.copyOrMove(cb.paths, dest, isMove = cb.mode == ClipboardMode.MOVE)
                    .onSuccess {
                        _clipboard.compareAndSet(cb, null)
                        showBanner(AppStrings.get(R.string.banner_root_op_done), BannerTone.SUCCESS)
                        refreshBrowser()
                    }
                    .onFailure { showBanner(AppStrings.get(R.string.banner_root_op_fail, it.message ?: ""), BannerTone.ERROR) }
            }
        } else {
            _clipboard.compareAndSet(cb, null)
            transferManager.copyOrMove(cb.paths, dest, isMove = cb.mode == ClipboardMode.MOVE)
        }
    }

    fun clearClipboard() { _clipboard.value = null }

    fun createFolder(name: String) {
        if (!validLeaf(name.trim())) {
            showBanner(AppStrings.get(R.string.banner_invalid_name), BannerTone.WARNING)
            return
        }
        val state = _browser.value
        val rootEnabled = preferences.value.rootModeEnabled
        viewModelScope.launch {
            val res = when {
                state.activeSmbConfig != null -> {
                    val cfg = state.activeSmbConfig
                    remoteFiles[cfg.protocol].createFolder(cfg, state.smbPath, name)
                }
                state.isRootBrowsing -> rootRepository.createFolder(state.currentPath, name)
                else -> {
                    val local = storageRepository.createFolder(state.currentPath, name).map { }
                    if (local.isFailure && rootEnabled) rootRepository.createFolder(state.currentPath, name) else local
                }
            }
            res.onSuccess {
                showBanner(AppStrings.get(R.string.banner_folder_created, name), BannerTone.SUCCESS)
                if (state.inSmbMode) refreshBrowser() else refreshChangedDirectories(setOf(state.currentPath))
            }.onFailure { showBanner(it.message ?: AppStrings.get(R.string.banner_create_fail), BannerTone.ERROR) }
        }
    }

    fun createTextFile(name: String) {
        if (!validLeaf(name.trim())) {
            showBanner(AppStrings.get(R.string.banner_invalid_name), BannerTone.WARNING)
            return
        }
        val state = _browser.value
        val rootEnabled = preferences.value.rootModeEnabled
        viewModelScope.launch {
            val res = when {
                state.activeSmbConfig != null -> {
                    val cfg = state.activeSmbConfig
                    remoteFiles[cfg.protocol].createTextFile(cfg, state.smbPath, name)
                }
                state.isRootBrowsing -> rootRepository.createTextFile(state.currentPath, name)
                else -> {
                    val local = storageRepository.createTextFile(state.currentPath, name).map { }
                    if (local.isFailure && rootEnabled) rootRepository.createTextFile(state.currentPath, name) else local
                }
            }
            res.onSuccess {
                showBanner(AppStrings.get(R.string.banner_file_created, name), BannerTone.SUCCESS)
                if (state.inSmbMode) refreshBrowser() else refreshChangedDirectories(setOf(state.currentPath))
            }.onFailure { showBanner(it.message ?: AppStrings.get(R.string.banner_create_fail), BannerTone.ERROR) }
        }
    }

    fun renameItem(item: FileItem, newName: String) {
        if (!validLeaf(newName.trim())) {
            showBanner(AppStrings.get(R.string.banner_invalid_name), BannerTone.WARNING)
            return
        }
        val smbCfg = remoteFiles.configFor(item, _browser.value.activeSmbConfig)
        val rootEnabled = preferences.value.rootModeEnabled
        viewModelScope.launch {
            val res = when {
                item.isRemoteSmb && smbCfg != null && item.smbRelativePath != null -> {
                    remoteFiles[smbCfg.protocol].rename(smbCfg, item.smbRelativePath, newName, item.isDirectory)
                }
                item.isRemoteSmb -> Result.failure(IllegalStateException(AppStrings.get(R.string.banner_remote_expired)))
                item.isRootProtected -> rootRepository.rename(item.path, newName)
                else -> {
                    val local = storageRepository.rename(item.path, newName).map { }
                    if (local.isFailure && rootEnabled) rootRepository.rename(item.path, newName) else local
                }
            }
            res.onSuccess {
                if (!item.isRemoteSmb && !item.isVirtualZipEntry) {
                    dashboard.rename(item, newName.trim())
                }
                showBanner(AppStrings.get(R.string.banner_renamed, newName), BannerTone.SUCCESS)
                if (item.isRemoteSmb) refreshBrowser()
                else refreshChangedDirectories(setOfNotNull(File(item.path).parent))
            }.onFailure { showBanner(it.message ?: AppStrings.get(R.string.banner_rename_fail), BannerTone.ERROR) }
        }
    }

    fun deleteScanned(items: List<FileItem>, kind: StorageInsightKind) {
        if (items.isEmpty() || _isDeleting.value) return
        viewModelScope.launch {
            _isDeleting.value = true
            try {
                val outcome = storageRepository.deleteScanned(items, kind)
                applyLocalDeletions(outcome.deletedPaths)
                if (outcome.failedPaths.isEmpty()) {
                    showBanner(AppStrings.get(R.string.banner_deleted_count, outcome.deletedPaths.size), BannerTone.SUCCESS)
                } else {
                    showBanner(
                        AppStrings.get(R.string.banner_scan_skipped, outcome.deletedPaths.size, outcome.failedPaths.size),
                        BannerTone.WARNING,
                    )
                    dashboard.triggerStorageScan()
                }
            } finally {
                _isDeleting.value = false
            }
        }
    }

    private suspend fun applyLocalDeletions(deleted: List<String>) {
        if (deleted.isEmpty()) return
        directory.clearSelection()
        pruneDeletedFromState(deleted)
        viewModelScope.launch {
            storageRepository.notifyMediaStoreDeleted(deleted)
            refreshChangedDirectories(deleted.mapNotNullTo(mutableSetOf()) { File(it).parent })
        }
    }

    fun deletePaths(paths: List<String>) {
        if (paths.isEmpty() || _isDeleting.value) return
        val state = _browser.value
        val rootEnabled = preferences.value.rootModeEnabled
        viewModelScope.launch {
            _isDeleting.value = true
            try {
                // Only route to remote repo when paths are actually SMB/FTP/SFTP URIs
                val isRemoteBatch = paths.all(SmbPathUtils::isRemoteUri)
                if (isRemoteBatch) {
                    val smbCfg = state.activeSmbConfig
                    if (smbCfg == null) {
                        showBanner(AppStrings.get(R.string.banner_remote_expired), BannerTone.ERROR)
                        return@launch
                    }
                    val deletedRemote = mutableListOf<String>()
                    try {
                        val byPath = withContext(Dispatchers.Default) { state.items.associateBy { it.path } }
                        for (p in paths) {
                            val item = byPath[p] ?: continue
                            check(item.smbConnectionId == smbCfg.id) { AppStrings.get(R.string.banner_remote_expired) }
                            val rel = item.smbRelativePath ?: continue
                            remoteFiles[smbCfg.protocol].delete(smbCfg, rel, item.isDirectory).getOrThrow()
                            deletedRemote.add(p)
                        }
                        directory.clearSelection()
                        showBanner(AppStrings.get(R.string.banner_deleted_count, deletedRemote.size), BannerTone.SUCCESS)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        showBanner(e.message ?: AppStrings.get(R.string.banner_delete_fail), BannerTone.ERROR)
                    } finally {
                        if (deletedRemote.isNotEmpty()) pruneDeletedFromState(deletedRemote)
                        if (browser.value.activeSmbConfig?.id == smbCfg.id) refreshBrowser()
                    }
                    return@launch
                }

                val deleted = mutableListOf<String>()
                val stillFailed = mutableListOf<String>()

                if (state.isRootBrowsing && paths.all { it.startsWith(state.currentPath) }) {
                    val (rootDeleted, rootFailed) = rootRepository.deletePathsIndividually(paths)
                    deleted.addAll(rootDeleted)
                    stillFailed.addAll(rootFailed)
                } else {
                    val localOutcome = storageRepository.deletePaths(paths)
                    deleted.addAll(localOutcome.deletedPaths)
                    if (localOutcome.failedPaths.isNotEmpty()) {
                        if (rootEnabled) {
                            val (rootDeleted, rootFailed) = rootRepository.deletePathsIndividually(localOutcome.failedPaths)
                            deleted.addAll(rootDeleted)
                            stillFailed.addAll(rootFailed)
                        } else {
                            stillFailed.addAll(localOutcome.failedPaths)
                        }
                    }
                }

                applyLocalDeletions(deleted)

                when {
                    stillFailed.isEmpty() -> {
                        showBanner(AppStrings.get(R.string.banner_deleted_count, deleted.size), BannerTone.SUCCESS)
                    }
                    deleted.isNotEmpty() -> {
                        showBanner(AppStrings.get(R.string.banner_deleted_partial, deleted.size, stillFailed.size), BannerTone.WARNING)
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

    fun compressPaths(paths: List<String>, archiveName: String) {
        if (!validLeaf(archiveName.trim())) {
            showBanner(AppStrings.get(R.string.banner_invalid_name), BannerTone.WARNING)
            return
        }
        val clean = archiveName.trim().let { if (it.endsWith(".zip", ignoreCase = true)) it else "$it.zip" }
        val outputPath = File(_browser.value.currentPath, clean).absolutePath
        directory.clearSelection()
        transferManager.compress(paths, outputPath)
    }

    fun extractActiveZipHere() {
        val zipPath = _browser.value.activeZipPath ?: return
        val zipFile = File(zipPath)
        if (storageRepository.previewCache.contains(zipFile)) {
            showBanner(AppStrings.get(R.string.banner_download_zip_first), BannerTone.WARNING)
            return
        }
        val destDir = File(zipFile.parentFile, zipFile.nameWithoutExtension)
        transferManager.extract(zipPath, destDir.absolutePath)
    }

    fun extractZipItem(item: FileItem) {
        if (item.isRemoteSmb || item.isVirtualZipEntry || item.isRootProtected || storageRepository.previewCache.contains(File(item.path))) {
            showBanner(AppStrings.get(R.string.banner_download_zip_first), BannerTone.WARNING)
            return
        }
        val zipFile = File(item.path)
        val destDir = File(zipFile.parentFile, zipFile.nameWithoutExtension)
        transferManager.extract(item.path, destDir.absolutePath)
    }

    fun onTextSaved(item: FileItem) {
        showBanner(AppStrings.get(R.string.banner_saved_item, item.name), BannerTone.SUCCESS)
        if (item.isRemoteSmb) {
            if (item.smbConnectionId == browser.value.activeSmbConfig?.id) refreshBrowser()
        } else {
            refreshChangedDirectories(setOfNotNull(File(item.path).parent))
        }
    }

    fun copyTextToSystemClipboard(label: String, text: String) {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        showBanner(AppStrings.get(R.string.banner_copied_label, label), BannerTone.SUCCESS)
    }

    fun sharePaths(paths: List<String>) {
        if (!storageRepository.shareFiles(paths)) {
            showBanner(AppStrings.get(R.string.banner_no_local_share), BannerTone.WARNING)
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
        val banner = AppBannerMessage(
            id = bannerIdGen.getAndIncrement(),
            message = message,
            tone = tone,
            actionLabel = actionLabel,
            onAction = onAction,
        )
        _banners.update { listOf(banner) + it }
    }

    fun dismissBanner(id: Long) {
        _banners.update { list -> list.filterNot { it.id == id } }
    }

    override fun onCleared() {
        updateCheckJob?.cancel()
        networkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        connectivityManager = null
        audioPlayer.release()
        super.onCleared()
    }
}
