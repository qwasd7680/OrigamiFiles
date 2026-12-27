package com.origami.files.ui.screens

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.*
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.origami.files.BuildConfig
import com.origami.files.OrigamiApplication
import com.origami.files.R
import com.origami.files.data.*
import com.origami.files.data.apk.ApkKeystoreManager
import com.origami.files.i18n.AppStrings
import com.origami.files.media.AudioPlaybackManager
import com.origami.files.ui.components.AppDestination
import com.origami.files.ui.theme.FileCategory
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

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
    val transferManager = TransferManager(viewModelScope, { m, t -> showBanner(m, t) }, ::refreshChangedDirectories, ::refreshChangedDirectories)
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
    private var dashboardDirty = false
    private var transferRefresh: Job? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val notify: (String, BannerTone) -> Unit = { m, t -> showBanner(m, t) }

    internal val directory = BrowserController(
        viewModelScope, storageRepository, preferencesRepository, rootRepository, remoteFiles, _browser,
        onRemoteSuccess = { playerLibrary.reportRemoteSuccess(it) },
        onRemoteError = { playerLibrary.reportRemoteError(it) },
    )
    internal val dashboard = StorageController(viewModelScope, storageRepository, notify, ::pruneDeletedFromState)
    internal val categories = CategoryController(viewModelScope, storageRepository, preferencesRepository, notify)
    internal val details = FileDetailsController(viewModelScope, storageRepository)
    internal val settings = SettingsController(
        viewModelScope, preferencesRepository, preferences, playbackHistoryStore, ::refreshBrowser,
        onSortChanged = { if (_currentDestination.value == AppDestination.CATEGORIES) categories.reload(); refreshBrowser() },
        showBanner = notify,
    )
    internal val connections = ConnectionController(
        viewModelScope, preferencesRepository, remoteFiles, browser, transferManager, notify,
        openSaved = { openSmbConnection(it, fromHome = _currentDestination.value == AppDestination.HOME) },
        onDeleted = { if (browser.value.activeSmbConfig?.id == it) openDirectory(storageRepository.primaryRootPath()) },
    )
    val audioPlayer: AudioPlaybackManager = AudioPlaybackManager(
        appContext = application, scope = viewModelScope, remoteFiles = remoteFiles,
        historyStore = playbackHistoryStore, preferences = preferences,
        onStopRequestedFromNotification = { if (previews.activePreview.value is PreviewRequest.Media) previews.closePreview() },
        onRemoteConnectionError = { playerLibrary.reportRemoteError(it) },
    )
    internal val previews: PreviewController = PreviewController(
        viewModelScope, storageRepository, preferencesRepository, rootRepository, remoteFiles, browser, notify,
        closeInsight = dashboard::closeStorageInsight,
        openDirectory = { openDirectory(it, preserveEntryOrigin = true) },
        openZipArchive = ::openZipArchive,
        openSmbConnection = { cfg, path -> openSmbConnection(cfg, path, preserveEntryOrigin = true) },
        showDetails = details::showDetails,
        onStartAudio = { item, lib -> audioPlayer.play(item, lib, keepAliveOnClose = preferences.value.playerModeEnabled) },
        onStartVideo = { audioPlayer.pause() },
    )
    internal val playerLibrary = PlayerLibraryController(
        scope = viewModelScope, storageRepository = storageRepository, remoteFiles = remoteFiles,
        playbackHistoryStore = playbackHistoryStore,
        indexStore = MediaLibraryIndexStore(File(application.filesDir, "player_media_index.tsv")),
        playlistStore = UserPlaylistStore(File(application.filesDir, "user_playlists.tsv")),
        preferences = preferences, showBanner = notify,
    )
    internal val videoMetadata = VideoMetadataController(
        clearArtwork = { RemoteHttpImageFetcher.clearDiskCache(application) },
        scope = viewModelScope, scraper = VideoMetadataScraper(remoteFiles),
        cacheStore = VideoMetadataCacheStore(File(application.filesDir, "video_metadata_cache")),
        playerState = playerLibrary.state, catalog = playerLibrary.videoCatalog, preferences = preferences, showBanner = notify,
    )

    init {
        registerNetworkMonitor(application)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { storageRepository.previewCache.trim() }
            runCatching { playbackHistoryStore.pruneExpired(preferencesRepository.currentSettings().playbackHistoryRetentionDays) }
        }
        viewModelScope.launch {
            preferences.map { it.smbConnections to it.connectionStorageError }.distinctUntilChanged().collect { (conns, err) ->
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
                        showBanner(AppStrings.get(R.string.banner_update_ready), BannerTone.SUCCESS); installPackage(event.apkPath)
                    }
                    is UpdateDownloadEvent.Failed -> showBanner(event.message, BannerTone.ERROR)
                    UpdateDownloadEvent.Cancelled -> showBanner(AppStrings.get(R.string.banner_update_cancelled), BannerTone.INFO)
                }
            }
        }
        viewModelScope.launch {
            delay(1_500L)
            if (runCatching { preferencesRepository.currentSettings().autoCheckUpdates }.getOrDefault(true)) checkForUpdates(silent = true)
        }
    }

    private fun registerNetworkMonitor(app: Application) {
        runCatching {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val seenInitial = AtomicBoolean(false)
            val lastHandle = AtomicLong(-1L)
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val h = network.networkHandle; val prev = lastHandle.getAndSet(h)
                    if (!seenInitial.compareAndSet(false, true) && prev != h) playerLibrary.onNetworkChanged()
                }
                override fun onLost(network: Network) {
                    if (lastHandle.get() == network.networkHandle) lastHandle.set(-1L)
                    remoteFiles.resetAllForNetworkChange(); playerLibrary.onNetworkChanged()
                }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val h = network.networkHandle; val prev = lastHandle.get()
                    if (seenInitial.get() && prev != -1L && prev != h) { lastHandle.set(h); playerLibrary.onNetworkChanged() }
                }
            }
            cm.registerDefaultNetworkCallback(cb)
            connectivityManager = cm; networkCallback = cb
        }
    }

    fun onResumeCheckPermission() {
        val granted = storageRepository.hasAllFilesAccess()
        if (granted != _hasAllFilesAccess.value) {
            _hasAllFilesAccess.value = granted
            _browser.update { it.copy(currentPath = storageRepository.primaryRootPath(), activeZipPath = null, zipInnerPrefix = "", activeSmbConfig = null, smbPath = "", items = emptyList(), selectedPaths = emptySet()) }
            refreshAll()
        }
        playerLibrary.verifyRemoteConnections(autoRescanRecovered = true, autoScanUnindexedOnline = false, announceOffline = true, forceResetSessions = false)
    }

    fun navigateTo(dest: AppDestination) {
        previews.invalidatePending()
        if (dest == AppDestination.HOME && dashboardDirty) refreshDashboard()
        val prev = _currentDestination.value
        _currentDestination.value = dest
        if (dest == AppDestination.FILES && prev != AppDestination.FILES) {
            _browser.update { it.copy(openedFromHome = false, entryRootPath = null, zipReturnDestination = null, zipReturnSmbConfig = null, zipReturnSmbPath = "") }
        }
        if (dest != AppDestination.SETTINGS) {
            settings.closeAppearanceScreen()
            settings.closeLyricTimingScreen()
            settings.closeAboutScreen()
        }
        if (dest == AppDestination.CATEGORIES && prev != dest) categories.reload()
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
                    is AppUpdateState.UpdateAvailable -> { AppUpdateDownloadCoordinator.setCheckState(result); _startupUpdatePrompt.value = result.release }
                    is AppUpdateState.UpToDate -> AppUpdateDownloadCoordinator.setCheckState(result)
                    else -> Unit
                }
                return@launch
            }
            AppUpdateDownloadCoordinator.setCheckState(result)
            when (result) {
                is AppUpdateState.UpdateAvailable -> {
                    showBanner(AppStrings.get(R.string.banner_update_available, result.release.tagName), BannerTone.SUCCESS, AppStrings.get(R.string.common_view), ::openUpdatePage)
                    if (openAboutIfAvailable) openUpdatePage()
                }
                is AppUpdateState.UpToDate -> showBanner(AppStrings.get(R.string.banner_update_uptodate, result.currentVersion), BannerTone.INFO)
                is AppUpdateState.NoReleaseYet -> showBanner(AppStrings.get(R.string.banner_update_none), BannerTone.INFO)
                is AppUpdateState.Error -> showBanner(result.message, BannerTone.WARNING)
                else -> {}
            }
        }
    }

    fun dismissStartupUpdatePrompt() { _startupUpdatePrompt.value = null }
    fun runUpdateDownloadInBackground() { _startupUpdatePrompt.value = null; showBanner(AppStrings.get(R.string.banner_update_background), BannerTone.INFO) }
    fun openUpdatePage() { navigateTo(AppDestination.SETTINGS); settings.openAboutScreen() }
    fun handleNotificationInstallUpdate(apkPath: String) {
        AppUpdateDownloadCoordinator.clearResultNotification(getApplication())
        if (File(apkPath).isFile) installPackage(apkPath) else { openUpdatePage(); showBanner(AppStrings.get(R.string.banner_installer_fail), BannerTone.WARNING) }
    }
    fun downloadAndInstallUpdate(release: AppReleaseInfo) { updateCheckJob?.cancel(); AppUpdateDownloadCoordinator.startDownload(getApplication(), release) }
    fun installPackage(path: String) {
        AppUpdateDownloadCoordinator.clearResultNotification(getApplication())
        if (!storageRepository.installApk(path)) showBanner(AppStrings.get(R.string.banner_installer_fail), BannerTone.WARNING)
    }
    fun onApkOutputCreated(file: File) { file.parent?.let { refreshChangedDirectories(setOf(it)) } }
    fun cancelUpdateDownload() { updateCheckJob?.cancel(); AppUpdateDownloadCoordinator.cancelDownload(getApplication()) }
    fun openExternalUrl(url: String) { if (!appUpdateRepository.openUrl(url)) showBanner(AppStrings.get(R.string.banner_browser_fail), BannerTone.WARNING) }
    fun openTransferSheet() { _showTransferSheet.value = true }
    fun closeTransferSheet() { _showTransferSheet.value = false }
    fun toggleHomeEditMode() { _homeEditMode.update { !it } }

    fun openSmbConnection(config: SmbConnectionConfig, remotePath: String = "", fromHome: Boolean = false, preserveEntryOrigin: Boolean = false, isNavigatingBack: Boolean = false) {
        previews.invalidatePending()
        val norm = SmbPathUtils.normalize(remotePath)
        browserScrollMemory.onNavigate(_browser.value.locationKey, "remote:${config.id}::$norm", isNavigatingBack)
        _browser.update {
            val nextFromHome = fromHome || (preserveEntryOrigin && it.openedFromHome) || (it.openedFromHome && (it.activeSmbConfig?.id == config.id || norm.isEmpty()))
            val nextEntry = when { nextFromHome -> ""; preserveEntryOrigin -> it.entryRootPath; else -> null }
            it.copy(activeSmbConfig = config, smbPath = norm, activeZipPath = null, zipInnerPrefix = "", zipReturnDestination = null, zipReturnSmbConfig = null, zipReturnSmbPath = "", isRootBrowsing = false, items = emptyList(), selectedPaths = emptySet(), searchQuery = "", searchActive = false, openedFromHome = nextFromHome, entryRootPath = nextEntry)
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
        if (granted) { showBanner(AppStrings.get(R.string.banner_root_granted), BannerTone.SUCCESS); refreshBrowser() }
        else showBanner(AppStrings.get(R.string.banner_root_denied), BannerTone.WARNING)
    }

    private suspend fun pruneDeletedFromState(deleted: List<String>) {
        if (deleted.isEmpty()) return
        val norm = withContext(Dispatchers.Default) { StorageScanPruner.normalizeSet(deleted) }
        dashboard.prune(norm); categories.prune(norm)
        withContext(Dispatchers.Default) {
            _browser.update { s -> s.copy(items = StorageScanPruner.pruneNormalizedItems(s.items, norm), selectedPaths = s.selectedPaths.filterNot { StorageScanPruner.matchesDeleted(it, norm) }.toSet()) }
        }
        details.detailItem.value?.let { if (StorageScanPruner.matchesDeleted(it.path, norm)) details.dismissDetails() }
    }

    private fun refreshChangedDirectories(directories: Set<String>) {
        if (directories.isEmpty()) return
        viewModelScope.launch {
            val s = _browser.value
            val current = s.activeSmbConfig?.let { SmbPathUtils.displayUri(it.protocol, it.id, s.smbPath) } ?: s.currentPath
            if (!s.inZipMode && current in directories) refreshBrowser()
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

    private fun refreshDashboard() { dashboardDirty = false; dashboard.refresh() }
    private fun refreshAll() { refreshDashboard(); refreshBrowser(); if (_currentDestination.value == AppDestination.CATEGORIES) categories.reload() }

    fun openDirectory(path: String, fromHome: Boolean = false, preserveEntryOrigin: Boolean = false, asSourceRoot: Boolean = false, isNavigatingBack: Boolean = false) {
        previews.invalidatePending()
        val norm = StorageScanPruner.normalizePath(path)
        browserScrollMemory.onNavigate(_browser.value.locationKey, "local:$norm", isNavigatingBack)
        _browser.update {
            val stays = it.openedFromHome && !it.entryRootPath.isNullOrEmpty() && (norm == it.entryRootPath || norm.startsWith("${it.entryRootPath.trimEnd('/')}/"))
            val nextFromHome = fromHome || ((asSourceRoot || preserveEntryOrigin) && it.openedFromHome) || stays
            val nextEntry = when { fromHome || asSourceRoot -> norm; preserveEntryOrigin || stays -> it.entryRootPath; else -> null }
            it.copy(currentPath = path, activeZipPath = null, zipInnerPrefix = "", zipReturnDestination = null, zipReturnSmbConfig = null, zipReturnSmbPath = "", activeSmbConfig = null, smbPath = "", items = emptyList(), selectedPaths = emptySet(), searchQuery = "", searchActive = false, openedFromHome = nextFromHome, entryRootPath = nextEntry)
        }
        _currentDestination.value = AppDestination.FILES
        refreshBrowser()
    }

    fun openZipArchive(zipPath: String, innerPrefix: String = "", isNavigatingBack: Boolean = false) {
        dashboard.closeStorageInsight()
        browserScrollMemory.onNavigate(_browser.value.locationKey, "zip:$zipPath::${innerPrefix.trim('/')}", isNavigatingBack)
        val curDest = _currentDestination.value
        _browser.update {
            val entering = innerPrefix.isEmpty() && it.activeZipPath != zipPath
            val oDest = if (entering) curDest.takeIf { d -> d != AppDestination.FILES } else it.zipReturnDestination
            val oCfg = if (entering) (if (curDest == AppDestination.FILES) it.activeSmbConfig else null) else it.zipReturnSmbConfig
            val oPath = if (entering) (if (oCfg != null) it.smbPath else "") else it.zipReturnSmbPath
            it.copy(activeZipPath = zipPath, zipInnerPrefix = innerPrefix, zipReturnDestination = oDest, zipReturnSmbConfig = oCfg, zipReturnSmbPath = oPath, activeSmbConfig = null, smbPath = "", items = emptyList(), selectedPaths = emptySet(), searchQuery = "", searchActive = false)
        }
        _currentDestination.value = AppDestination.FILES
        refreshBrowser()
    }

    fun navigateUpOrHome() { if (!navigateUp()) navigateTo(AppDestination.HOME) }

    fun navigateUp(): Boolean {
        val state = _browser.value
        return when (val action = BrowserNavigationPolicy.resolveBackAction(state.toLocation(), storageRepository.primaryRootPath(), preferences.value.rootModeEnabled)) {
            BrowserBackAction.ClearSelection -> { directory.clearSelection(); true }
            BrowserBackAction.CloseSearch -> { directory.setBrowserSearchActive(false); true }
            is BrowserBackAction.NavigateSmbParent -> state.activeSmbConfig?.let { openSmbConnection(it, action.parentPath, preserveEntryOrigin = true, isNavigatingBack = true); true } ?: false
            is BrowserBackAction.NavigateZipParent -> state.activeZipPath?.let { openZipArchive(it, action.parentPrefix, isNavigatingBack = true); true } ?: false
            BrowserBackAction.ExitZipToOrigin -> when {
                state.zipReturnDestination != null -> {
                    browserScrollMemory.clear(state.locationKey)
                    _browser.update { it.copy(activeZipPath = null, zipInnerPrefix = "", zipReturnDestination = null, zipReturnSmbConfig = null, zipReturnSmbPath = "") }
                    navigateTo(state.zipReturnDestination); true
                }
                state.zipReturnSmbConfig != null -> { openSmbConnection(state.zipReturnSmbConfig, state.zipReturnSmbPath, preserveEntryOrigin = true, isNavigatingBack = true); true }
                else -> {
                    browserScrollMemory.onNavigate(state.locationKey, "local:${StorageScanPruner.normalizePath(state.currentPath)}", true)
                    _browser.update { it.copy(activeZipPath = null, zipInnerPrefix = "") }; refreshBrowser(); true
                }
            }
            BrowserBackAction.ExitZipToBrowser -> {
                browserScrollMemory.onNavigate(state.locationKey, "local:${StorageScanPruner.normalizePath(state.currentPath)}", true)
                _browser.update { it.copy(activeZipPath = null, zipInnerPrefix = "", zipReturnDestination = null, zipReturnSmbConfig = null, zipReturnSmbPath = "") }
                refreshBrowser(); true
            }
            is BrowserBackAction.NavigateLocalParent -> { openDirectory(action.parentPath, preserveEntryOrigin = true, isNavigatingBack = true); true }
            BrowserBackAction.ReturnToHome -> false
        }
    }

    fun refreshBrowser() = directory.refresh()
    fun openCategory(category: FileCategory?) { _currentDestination.value = AppDestination.CATEGORIES; categories.select(category) }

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
                            val i = c.getColumnIndex(OpenableColumns.SIZE)
                            c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) to (if (i < 0 || c.isNull(i)) null else c.getLong(i))
                        } ?: error(AppStrings.get(R.string.err_target_missing))
                        require(name != null && validLeaf(name)) { AppStrings.get(R.string.err_invalid_filename) }
                        val len = size?.takeIf { it >= 0L } ?: resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
                        check(len != null && len >= 0L) { AppStrings.get(R.string.err_file_unreadable, name) }
                        FileItem(uri.toString(), name, false, len, 0L)
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { showBanner(e.message ?: AppStrings.get(R.string.err_target_missing), BannerTone.ERROR); return@launch }
            if (remoteFiles.config(config.id) != config) { showBanner(AppStrings.get(R.string.err_remote_config_missing), BannerTone.WARNING); return@launch }
            transferManager.pasteRemote(ClipboardState(mode = ClipboardMode.COPY, items = items), null, remoteFiles.endpoint(config), state.smbPath) {
                resolver.openInputStream(Uri.parse(it.path)) ?: error(AppStrings.get(R.string.err_file_unreadable, it.name))
            }
        }
    }

    fun copyToClipboard(paths: List<String>, mode: ClipboardMode) {
        val state = _browser.value
        if (paths.isEmpty() || state.inZipMode) return
        val selected = paths.toSet()
        val items = state.items.filter { it.path in selected }
        if (items.size != selected.size || items.any { it.isVirtualZipEntry || it.isRemoteSmb != state.inSmbMode }) return
        _clipboard.value = ClipboardState(fromRoot = state.isRootBrowsing, mode = mode, items = items)
        directory.clearSelection()
        showBanner(AppStrings.get(if (mode == ClipboardMode.COPY) R.string.banner_clip_copy else R.string.banner_clip_move, paths.size), BannerTone.INFO)
    }

    fun pasteClipboardHere() {
        val cb = _clipboard.value ?: return
        val state = _browser.value
        if (state.isLoading || state.loadedLocationKey != state.locationKey || state.error != null) return
        if (state.inZipMode || (state.inSmbMode && cb.fromRoot) || (state.isRootBrowsing && cb.isRemote)) {
            showBanner(AppStrings.get(R.string.banner_paste_unsupported), BannerTone.WARNING); return
        }
        if (state.inSmbMode || cb.isRemote) {
            val source = cb.items.first().smbConnectionId?.let(remoteFiles::config)
            val target = state.activeSmbConfig
            if ((cb.isRemote && (source == null || cb.items.any { it.remoteSource != source.cacheSource })) || (target != null && remoteFiles.config(target.id) != target)) {
                showBanner(AppStrings.get(R.string.err_remote_config_missing), BannerTone.WARNING); return
            }
            if (_clipboard.compareAndSet(cb, null)) transferManager.pasteRemote(cb, source?.let(remoteFiles::endpoint), target?.let(remoteFiles::endpoint), if (target == null) state.currentPath else state.smbPath)
            return
        }
        if (state.isRootBrowsing || cb.fromRoot) {
            if (!preferences.value.rootModeEnabled) { showBanner(AppStrings.get(R.string.banner_paste_unsupported), BannerTone.WARNING); return }
            viewModelScope.launch {
                rootRepository.copyOrMove(cb.paths, state.currentPath, cb.mode == ClipboardMode.MOVE)
                    .onSuccess { _clipboard.compareAndSet(cb, null); showBanner(AppStrings.get(R.string.banner_root_op_done), BannerTone.SUCCESS); refreshBrowser() }
                    .onFailure { showBanner(AppStrings.get(R.string.banner_root_op_fail, it.message ?: ""), BannerTone.ERROR) }
            }
        } else {
            _clipboard.compareAndSet(cb, null)
            transferManager.copyOrMove(cb.paths, state.currentPath, cb.mode == ClipboardMode.MOVE)
        }
    }

    fun clearClipboard() { _clipboard.value = null }
    fun createFolder(name: String) = createEntry(name, isFolder = true)
    fun createTextFile(name: String) = createEntry(name, isFolder = false)

    private fun createEntry(name: String, isFolder: Boolean) {
        if (!validLeaf(name.trim())) { showBanner(AppStrings.get(R.string.banner_invalid_name), BannerTone.WARNING); return }
        val state = _browser.value
        val rootEnabled = preferences.value.rootModeEnabled
        viewModelScope.launch {
            val res = when {
                state.activeSmbConfig != null -> {
                    val repo = remoteFiles[state.activeSmbConfig.protocol]
                    if (isFolder) repo.createFolder(state.activeSmbConfig, state.smbPath, name)
                    else repo.createTextFile(state.activeSmbConfig, state.smbPath, name)
                }
                state.isRootBrowsing -> if (isFolder) rootRepository.createFolder(state.currentPath, name) else rootRepository.createTextFile(state.currentPath, name)
                else -> {
                    val local = (if (isFolder) storageRepository.createFolder(state.currentPath, name) else storageRepository.createTextFile(state.currentPath, name)).map { }
                    if (local.isFailure && rootEnabled) (if (isFolder) rootRepository.createFolder(state.currentPath, name) else rootRepository.createTextFile(state.currentPath, name)) else local
                }
            }
            res.onSuccess {
                showBanner(AppStrings.get(if (isFolder) R.string.banner_folder_created else R.string.banner_file_created, name), BannerTone.SUCCESS)
                if (state.inSmbMode) refreshBrowser() else refreshChangedDirectories(setOf(state.currentPath))
            }.onFailure { showBanner(it.message ?: AppStrings.get(R.string.banner_create_fail), BannerTone.ERROR) }
        }
    }

    fun renameItem(item: FileItem, newName: String) {
        if (!validLeaf(newName.trim())) { showBanner(AppStrings.get(R.string.banner_invalid_name), BannerTone.WARNING); return }
        val cfg = remoteFiles.configFor(item, _browser.value.activeSmbConfig)
        val rootEnabled = preferences.value.rootModeEnabled
        viewModelScope.launch {
            val res = when {
                item.isRemoteSmb && cfg != null && item.smbRelativePath != null -> remoteFiles[cfg.protocol].rename(cfg, item.smbRelativePath, newName, item.isDirectory)
                item.isRemoteSmb -> Result.failure(IllegalStateException(AppStrings.get(R.string.banner_remote_expired)))
                item.isRootProtected -> rootRepository.rename(item.path, newName)
                else -> storageRepository.rename(item.path, newName).map { }.let { if (it.isFailure && rootEnabled) rootRepository.rename(item.path, newName) else it }
            }
            res.onSuccess {
                if (!item.isRemoteSmb && !item.isVirtualZipEntry) dashboard.rename(item, newName.trim())
                showBanner(AppStrings.get(R.string.banner_renamed, newName), BannerTone.SUCCESS)
                if (item.isRemoteSmb) refreshBrowser() else refreshChangedDirectories(setOfNotNull(File(item.path).parent))
            }.onFailure { showBanner(it.message ?: AppStrings.get(R.string.banner_rename_fail), BannerTone.ERROR) }
        }
    }

    fun deleteScanned(items: List<FileItem>, kind: StorageInsightKind) {
        if (items.isEmpty() || _isDeleting.value) return
        viewModelScope.launch {
            _isDeleting.value = true
            try {
                val out = storageRepository.deleteScanned(items, kind)
                applyLocalDeletions(out.deletedPaths)
                if (out.failedPaths.isEmpty()) showBanner(AppStrings.get(R.string.banner_deleted_count, out.deletedPaths.size), BannerTone.SUCCESS)
                else { showBanner(AppStrings.get(R.string.banner_scan_skipped, out.deletedPaths.size, out.failedPaths.size), BannerTone.WARNING); dashboard.triggerStorageScan() }
            } finally { _isDeleting.value = false }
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
                if (paths.all(SmbPathUtils::isRemoteUri)) {
                    val cfg = state.activeSmbConfig ?: run { showBanner(AppStrings.get(R.string.banner_remote_expired), BannerTone.ERROR); return@launch }
                    val deletedRemote = mutableListOf<String>()
                    try {
                        val byPath = withContext(Dispatchers.Default) { state.items.associateBy { it.path } }
                        for (p in paths) {
                            val item = byPath[p] ?: continue
                            check(item.smbConnectionId == cfg.id) { AppStrings.get(R.string.banner_remote_expired) }
                            val rel = item.smbRelativePath ?: continue
                            remoteFiles[cfg.protocol].delete(cfg, rel, item.isDirectory).getOrThrow()
                            deletedRemote.add(p)
                        }
                        directory.clearSelection()
                        showBanner(AppStrings.get(R.string.banner_deleted_count, deletedRemote.size), BannerTone.SUCCESS)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { showBanner(e.message ?: AppStrings.get(R.string.banner_delete_fail), BannerTone.ERROR) }
                    finally {
                        if (deletedRemote.isNotEmpty()) pruneDeletedFromState(deletedRemote)
                        if (browser.value.activeSmbConfig?.id == cfg.id) refreshBrowser()
                    }
                    return@launch
                }
                val deleted = mutableListOf<String>()
                val failed = mutableListOf<String>()
                if (state.isRootBrowsing && paths.all { it.startsWith(state.currentPath) }) {
                    val (rd, rf) = rootRepository.deletePathsIndividually(paths); deleted += rd; failed += rf
                } else {
                    val out = storageRepository.deletePaths(paths); deleted += out.deletedPaths
                    if (out.failedPaths.isNotEmpty()) {
                        if (rootEnabled) { val (rd, rf) = rootRepository.deletePathsIndividually(out.failedPaths); deleted += rd; failed += rf }
                        else failed += out.failedPaths
                    }
                }
                applyLocalDeletions(deleted)
                when {
                    failed.isEmpty() -> showBanner(AppStrings.get(R.string.banner_deleted_count, deleted.size), BannerTone.SUCCESS)
                    deleted.isNotEmpty() -> showBanner(AppStrings.get(R.string.banner_deleted_partial, deleted.size, failed.size), BannerTone.WARNING)
                    !rootEnabled -> showBanner(AppStrings.get(R.string.banner_delete_no_perm), BannerTone.ERROR)
                    else -> showBanner(AppStrings.get(R.string.banner_root_delete_fail), BannerTone.ERROR)
                }
            } finally { _isDeleting.value = false }
        }
    }

    fun compressPaths(paths: List<String>, archiveName: String) {
        if (!validLeaf(archiveName.trim())) { showBanner(AppStrings.get(R.string.banner_invalid_name), BannerTone.WARNING); return }
        val clean = archiveName.trim().let { if (it.endsWith(".zip", ignoreCase = true)) it else "$it.zip" }
        directory.clearSelection()
        transferManager.compress(paths, File(_browser.value.currentPath, clean).absolutePath)
    }

    fun extractActiveZipHere() { _browser.value.activeZipPath?.let { extractZipPath(it, blocked = false) } }
    fun extractZipItem(item: FileItem) = extractZipPath(item.path, blocked = item.isRemoteSmb || item.isVirtualZipEntry || item.isRootProtected)

    private fun extractZipPath(path: String, blocked: Boolean) {
        val zipFile = File(path)
        if (blocked || storageRepository.previewCache.contains(zipFile)) {
            showBanner(AppStrings.get(R.string.banner_download_zip_first), BannerTone.WARNING); return
        }
        transferManager.extract(path, File(zipFile.parentFile, zipFile.nameWithoutExtension).absolutePath)
    }

    fun onTextSaved(item: FileItem) {
        showBanner(AppStrings.get(R.string.banner_saved_item, item.name), BannerTone.SUCCESS)
        if (item.isRemoteSmb) { if (item.smbConnectionId == browser.value.activeSmbConfig?.id) refreshBrowser() }
        else refreshChangedDirectories(setOfNotNull(File(item.path).parent))
    }

    fun copyTextToSystemClipboard(label: String, text: String) {
        (getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
        showBanner(AppStrings.get(R.string.banner_copied_label, label), BannerTone.SUCCESS)
    }

    fun sharePaths(paths: List<String>) { if (!storageRepository.shareFiles(paths)) showBanner(AppStrings.get(R.string.banner_no_local_share), BannerTone.WARNING) }
    fun resetConnectionStorage() { viewModelScope.launch { runCatching { preferencesRepository.resetConnections() }.onFailure { showBanner(AppStrings.get(R.string.banner_conn_save_fail), BannerTone.ERROR) } } }

    fun showBanner(message: String, tone: BannerTone = BannerTone.INFO, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        _banners.update { listOf(AppBannerMessage(bannerIdGen.getAndIncrement(), message, tone, actionLabel, onAction)) + it }
    }
    fun dismissBanner(id: Long) { _banners.update { list -> list.filterNot { it.id == id } } }

    override fun onCleared() {
        updateCheckJob?.cancel()
        networkCallback?.let { runCatching { connectivityManager?.unregisterNetworkCallback(it) } }
        networkCallback = null; connectivityManager = null
        audioPlayer.release()
        super.onCleared()
    }
}
