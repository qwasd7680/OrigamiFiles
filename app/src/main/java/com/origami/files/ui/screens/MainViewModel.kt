package com.origami.files.ui.screens

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.origami.files.BuildConfig
import com.origami.files.OrigamiApplication
import com.origami.files.data.ApkMetadata
import com.origami.files.data.AppBannerMessage
import com.origami.files.data.AppPreferences
import com.origami.files.data.AppReleaseInfo
import com.origami.files.data.AppUpdateRepository
import com.origami.files.data.AppUpdateState
import com.origami.files.data.BannerTone
import com.origami.files.data.BrowserBackAction
import com.origami.files.data.BrowserLocation
import com.origami.files.data.BrowserNavigationPolicy
import com.origami.files.data.CategorySummary
import com.origami.files.data.ClipboardMode
import com.origami.files.data.ClipboardState
import com.origami.files.data.ExifMetadata
import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.FtpSftpRepository
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.RootRepository
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.SmbRepository
import com.origami.files.data.SortField
import com.origami.files.data.StorageInsightKind
import com.origami.files.data.StorageRepository
import com.origami.files.data.StorageScanPruner
import com.origami.files.data.StorageScanResult
import com.origami.files.data.StorageVolumeInfo
import com.origami.files.data.TransferManager
import com.origami.files.data.TransferTask
import com.origami.files.ui.components.AppDestination
import com.origami.files.ui.theme.DashboardCardId
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.ThemeSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong

sealed interface PreviewRequest {
    data class Image(val items: List<FileItem>, val initialIndex: Int) : PreviewRequest
    data class Media(val item: FileItem) : PreviewRequest
    data class Pdf(val item: FileItem) : PreviewRequest
    data class TextCode(val item: FileItem) : PreviewRequest
    data class Apk(val item: FileItem, val metadata: ApkMetadata?) : PreviewRequest
}

data class BrowserState(
    val currentPath: String = "",
    val activeZipPath: String? = null,
    val zipInnerPrefix: String = "",
    val activeSmbConfig: SmbConnectionConfig? = null,
    val smbPath: String = "",
    val isRootBrowsing: Boolean = false,
    val isNumericSortActive: Boolean = false,
    val items: List<FileItem> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val searchQuery: String = "",
    val searchActive: Boolean = false,
    val selectedPaths: Set<String> = emptySet(),
    val openedFromHome: Boolean = false,
    val entryRootPath: String? = null,
    val zipReturnDestination: AppDestination? = null,
    val zipReturnSmbConfig: SmbConnectionConfig? = null,
    val zipReturnSmbPath: String = "",
) {
    val inSelectionMode: Boolean get() = selectedPaths.isNotEmpty()
    val inZipMode: Boolean get() = activeZipPath != null
    val inSmbMode: Boolean get() = activeSmbConfig != null
    val hasZipReturnOrigin: Boolean get() = zipReturnDestination != null || zipReturnSmbConfig != null
    fun toLocation(): BrowserLocation = BrowserLocation(
        currentPath = currentPath,
        inSelectionMode = inSelectionMode,
        searchActive = searchActive,
        inSmbMode = inSmbMode,
        smbPath = smbPath,
        activeZipPath = activeZipPath,
        zipInnerPrefix = zipInnerPrefix,
        hasZipReturnOrigin = hasZipReturnOrigin,
        openedFromHome = openedFromHome,
        entryRootPath = entryRootPath,
    )
    val displayTitle: String
        get() = when {
            activeSmbConfig != null && smbPath.isEmpty() -> activeSmbConfig.displayLabel
            activeSmbConfig != null -> SmbPathUtils.normalize(smbPath).substringAfterLast('/')
            activeZipPath != null && zipInnerPrefix.isEmpty() -> File(activeZipPath).name
            activeZipPath != null -> zipInnerPrefix.trimEnd('/').substringAfterLast('/')
            currentPath == "/" -> "根目录 /"
            currentPath.isNotEmpty() -> File(currentPath).name.ifBlank { "内部存储" }
            else -> "文件"
        }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val origamiApp = application as OrigamiApplication
    val preferencesRepository = PreferencesRepository(application)
    val storageRepository = StorageRepository(application)
    val smbRepository: SmbRepository = origamiApp.smbRepository
    val ftpSftpRepository: FtpSftpRepository = origamiApp.ftpSftpRepository
    val rootRepository: RootRepository = origamiApp.rootRepository
    val appUpdateRepository = AppUpdateRepository(application)

    private val bannerIdGen = AtomicLong(1L)
    private val _banners = MutableStateFlow<List<AppBannerMessage>>(emptyList())
    val banners: StateFlow<List<AppBannerMessage>> = _banners.asStateFlow()

    val preferences: StateFlow<AppPreferences> = preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppPreferences())

    val transferManager = TransferManager(
        storageRepository = storageRepository,
        scope = viewModelScope,
        onBanner = { msg, tone -> showBanner(msg, tone) },
        onCompleted = { refreshAll() },
    )
    val transferTasks: StateFlow<List<TransferTask>> = transferManager.tasks

    private val _currentDestination = MutableStateFlow(AppDestination.HOME)
    val currentDestination: StateFlow<AppDestination> = _currentDestination.asStateFlow()

    private val _volumes = MutableStateFlow<List<StorageVolumeInfo>>(emptyList())
    val volumes: StateFlow<List<StorageVolumeInfo>> = _volumes.asStateFlow()

    private val _hasAllFilesAccess = MutableStateFlow(storageRepository.hasAllFilesAccess())
    val hasAllFilesAccess: StateFlow<Boolean> = _hasAllFilesAccess.asStateFlow()

    private val _categorySummaries = MutableStateFlow<List<CategorySummary>>(emptyList())
    val categorySummaries: StateFlow<List<CategorySummary>> = _categorySummaries.asStateFlow()

    private val _recentFiles = MutableStateFlow<List<FileItem>>(emptyList())
    val recentFiles: StateFlow<List<FileItem>> = _recentFiles.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _isDeleting = MutableStateFlow(false)
    val isDeleting: StateFlow<Boolean> = _isDeleting.asStateFlow()

    private val deletedPathsDuringScan = Collections.synchronizedSet(HashSet<String>())

    private val _scanResult = MutableStateFlow<StorageScanResult?>(null)
    val scanResult: StateFlow<StorageScanResult?> = _scanResult.asStateFlow()

    private val _homeEditMode = MutableStateFlow(false)
    val homeEditMode: StateFlow<Boolean> = _homeEditMode.asStateFlow()

    private val _browser = MutableStateFlow(BrowserState())
    val browser: StateFlow<BrowserState> = _browser.asStateFlow()

    private val _selectedCategory = MutableStateFlow<FileCategory?>(null)
    val selectedCategory: StateFlow<FileCategory?> = _selectedCategory.asStateFlow()

    private val _categorySearchQuery = MutableStateFlow("")
    val categorySearchQuery: StateFlow<String> = _categorySearchQuery.asStateFlow()

    private val _categoryFiles = MutableStateFlow<List<FileItem>>(emptyList())
    val categoryFiles: StateFlow<List<FileItem>> = _categoryFiles.asStateFlow()

    private val _categoryLoading = MutableStateFlow(false)
    val categoryLoading: StateFlow<Boolean> = _categoryLoading.asStateFlow()

    private val _clipboard = MutableStateFlow<ClipboardState?>(null)
    val clipboard: StateFlow<ClipboardState?> = _clipboard.asStateFlow()

    private val _detailItem = MutableStateFlow<FileItem?>(null)
    val detailItem: StateFlow<FileItem?> = _detailItem.asStateFlow()

    private val _detailMd5 = MutableStateFlow<String?>(null)
    val detailMd5: StateFlow<String?> = _detailMd5.asStateFlow()

    private val _detailMd5Loading = MutableStateFlow(false)
    val detailMd5Loading: StateFlow<Boolean> = _detailMd5Loading.asStateFlow()

    private val _detailExif = MutableStateFlow<ExifMetadata?>(null)
    val detailExif: StateFlow<ExifMetadata?> = _detailExif.asStateFlow()

    private val _detailMediaMeta = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val detailMediaMeta: StateFlow<List<Pair<String, String>>> = _detailMediaMeta.asStateFlow()

    private val _showTransferSheet = MutableStateFlow(false)
    val showTransferSheet: StateFlow<Boolean> = _showTransferSheet.asStateFlow()

    private val _activeInsightKind = MutableStateFlow<StorageInsightKind?>(null)
    val activeInsightKind: StateFlow<StorageInsightKind?> = _activeInsightKind.asStateFlow()

    private val _showAppearanceScreen = MutableStateFlow(false)
    val showAppearanceScreen: StateFlow<Boolean> = _showAppearanceScreen.asStateFlow()

    private val _showAboutScreen = MutableStateFlow(false)
    val showAboutScreen: StateFlow<Boolean> = _showAboutScreen.asStateFlow()

    private val _updateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val updateState: StateFlow<AppUpdateState> = _updateState.asStateFlow()

    private var updateJob: kotlinx.coroutines.Job? = null
    @Volatile
    private var updateDownloadCancelled: Boolean = false

    private val _editingSmbSheet = MutableStateFlow<Pair<Boolean, SmbConnectionConfig?>>(false to null)
    val editingSmbSheet: StateFlow<Pair<Boolean, SmbConnectionConfig?>> = _editingSmbSheet.asStateFlow()

    private val _activePreview = MutableStateFlow<PreviewRequest?>(null)
    val activePreview: StateFlow<PreviewRequest?> = _activePreview.asStateFlow()

    private var browserLoadJob: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch {
            preferencesRepository.preferencesFlow.collect { prefs ->
                smbRepository.registerConfigs(prefs.smbConnections)
                ftpSftpRepository.registerConfigs(prefs.smbConnections)
            }
        }
        viewModelScope.launch {
            storageRepository.ensureDemoWorkspaceIfSandboxed()
            val root = storageRepository.primaryRootPath()
            _browser.update { it.copy(currentPath = root) }
            refreshAll()
        }
    }

    fun onResumeCheckPermission() {
        val granted = storageRepository.hasAllFilesAccess()
        if (granted != _hasAllFilesAccess.value) {
            _hasAllFilesAccess.value = granted
            val root = storageRepository.primaryRootPath()
            _browser.update {
                it.copy(currentPath = root, activeZipPath = null, zipInnerPrefix = "", activeSmbConfig = null, smbPath = "")
            }
            refreshAll()
        }
    }

    fun navigateTo(dest: AppDestination) {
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
            _showAppearanceScreen.value = false
            _showAboutScreen.value = false
        }
        if (dest == AppDestination.CATEGORIES && _categoryFiles.value.isEmpty()) {
            loadCategoryFiles()
        }
    }

    fun openAppearanceScreen() {
        _showAboutScreen.value = false
        _showAppearanceScreen.value = true
    }

    fun closeAppearanceScreen() { _showAppearanceScreen.value = false }

    fun openAboutScreen() {
        _showAppearanceScreen.value = false
        _showAboutScreen.value = true
    }

    fun closeAboutScreen() { _showAboutScreen.value = false }

    fun checkForUpdates(openAboutIfAvailable: Boolean = false) {
        val current = _updateState.value
        if (current is AppUpdateState.Checking || current is AppUpdateState.Downloading) return
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            _updateState.value = AppUpdateState.Checking
            val result = appUpdateRepository.checkLatestRelease(BuildConfig.VERSION_NAME)
            _updateState.value = result
            when (result) {
                is AppUpdateState.UpdateAvailable -> {
                    showBanner(
                        message = "发现新版本 ${result.release.tagName}",
                        tone = BannerTone.SUCCESS,
                        actionLabel = "查看",
                        onAction = { openAboutScreen() },
                    )
                    if (openAboutIfAvailable) openAboutScreen()
                }
                is AppUpdateState.UpToDate -> {
                    showBanner("当前已是最新版本 v${result.currentVersion}", BannerTone.INFO)
                }
                is AppUpdateState.NoReleaseYet -> {
                    showBanner("仓库暂未发布 Release 版本", BannerTone.INFO)
                }
                is AppUpdateState.Error -> {
                    showBanner(result.message, BannerTone.WARNING)
                }
                else -> {}
            }
        }
    }

    fun downloadAndInstallUpdate(release: AppReleaseInfo) {
        val current = _updateState.value
        if (current is AppUpdateState.Downloading) return
        updateDownloadCancelled = false
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            val totalHint = release.apkAsset?.sizeBytes ?: 0L
            _updateState.value = AppUpdateState.Downloading(
                release = release,
                progress = 0f,
                downloadedBytes = 0L,
                totalBytes = totalHint,
            )
            val result = appUpdateRepository.downloadApk(
                release = release,
                onProgress = { progress, downloaded, total ->
                    if (!updateDownloadCancelled) {
                        _updateState.value = AppUpdateState.Downloading(
                            release = release,
                            progress = progress,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                        )
                    }
                },
                isCancelled = { updateDownloadCancelled },
            )
            result.onSuccess { file ->
                _updateState.value = AppUpdateState.ReadyToInstall(release, file.absolutePath)
                showBanner("更新包下载完成，正在调起安装器", BannerTone.SUCCESS)
                installDownloadedUpdate(file.absolutePath)
            }.onFailure { err ->
                if (updateDownloadCancelled) {
                    _updateState.value = AppUpdateState.UpdateAvailable(release)
                    showBanner("已取消更新下载", BannerTone.INFO)
                } else {
                    _updateState.value = AppUpdateState.Error(err.message ?: "下载更新包失败")
                    showBanner(err.message ?: "下载更新包失败", BannerTone.ERROR)
                }
            }
        }
    }

    fun installDownloadedUpdate(apkPath: String) {
        if (!storageRepository.installApk(apkPath)) {
            showBanner("无法调起系统安装器，请检查安装未知应用权限", BannerTone.WARNING)
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadCancelled = true
        updateJob?.cancel()
    }

    fun openExternalUrl(url: String) {
        if (!appUpdateRepository.openUrl(url)) {
            showBanner("无法打开浏览器，请复制链接手动访问", BannerTone.WARNING)
        }
    }
    fun openTransferSheet() { _showTransferSheet.value = true }
    fun closeTransferSheet() { _showTransferSheet.value = false }
    fun toggleHomeEditMode() { _homeEditMode.update { !it } }

    fun openStorageInsight(kind: StorageInsightKind) {
        _activeInsightKind.value = kind
        val cached = _scanResult.value
        if (cached == null && !_isScanning.value) {
            triggerStorageScan()
        } else if (cached != null && !_isScanning.value) {
            viewModelScope.launch {
                val missing = withContext(Dispatchers.IO) {
                    (cached.largeFiles + cached.cleanableFiles)
                        .asSequence()
                        .map { it.path }
                        .distinct()
                        .filter { !File(it).exists() }
                        .toList()
                }
                if (missing.isNotEmpty()) {
                    pruneDeletedFromState(missing)
                    _volumes.value = withContext(Dispatchers.IO) { storageRepository.getStorageVolumes() }
                }
            }
        }
    }

    fun closeStorageInsight() { _activeInsightKind.value = null }

    fun openAddSmbSheet() { _editingSmbSheet.value = true to null }
    fun openEditSmbSheet(config: SmbConnectionConfig) { _editingSmbSheet.value = true to config }
    fun closeSmbSheet() { _editingSmbSheet.value = false to null }

    fun saveSmbConnection(config: SmbConnectionConfig, openAfterSave: Boolean = false) {
        viewModelScope.launch {
            val list = preferences.value.smbConnections.toMutableList()
            val idx = list.indexOfFirst { it.id == config.id }
            if (idx >= 0) list[idx] = config else list.add(config)
            preferencesRepository.setSmbConnections(list)
            smbRepository.registerConfigs(list)
            ftpSftpRepository.registerConfigs(list)
            showBanner("已保存 ${config.protocol.label} 连接：${config.displayLabel}", BannerTone.SUCCESS)
            if (openAfterSave) {
                openSmbConnection(config, "", fromHome = (_currentDestination.value == AppDestination.HOME))
            }
        }
    }

    fun downloadSmbFile(item: FileItem) {
        val smbCfg = _browser.value.activeSmbConfig
            ?: item.smbConnectionId?.let { id -> smbRepository.getConfig(id) ?: ftpSftpRepository.getConfig(id) }
            ?: return
        val relPath = item.smbRelativePath ?: return
        if (item.isDirectory) {
            showBanner("暂不支持直接下载整个远程文件夹", BannerTone.WARNING)
            return
        }
        val dlDir = File(
            android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
            "Origami Files",
        ).apply { mkdirs() }
        val target = storageRepository.uniqueTarget(dlDir, item.name)
        transferManager.downloadRemote(
            title = item.name,
            category = item.category,
            totalBytes = item.sizeBytes,
            destFile = target,
        ) { onBytes, isCancelled ->
            if (smbCfg.protocol == RemoteProtocol.SMB) {
                smbRepository.downloadToLocal(smbCfg, relPath, target, onBytes = onBytes, isCancelled = isCancelled)
            } else {
                ftpSftpRepository.downloadToLocal(smbCfg, relPath, target, onBytes = onBytes, isCancelled = isCancelled)
            }
        }
        showBanner("已加入下载队列：${item.name}", BannerTone.INFO)
    }

    fun deleteSmbConnection(id: String) {
        viewModelScope.launch {
            val list = preferences.value.smbConnections.filterNot { it.id == id }
            preferencesRepository.setSmbConnections(list)
            smbRepository.closeConnection(id)
            ftpSftpRepository.closeConnection(id)
            smbRepository.registerConfigs(list)
            ftpSftpRepository.registerConfigs(list)
            if (_browser.value.activeSmbConfig?.id == id) {
                openDirectory(storageRepository.primaryRootPath())
            }
            showBanner("已删除远程连接", BannerTone.INFO)
        }
    }

    suspend fun testSmbConnection(config: SmbConnectionConfig): Result<Int> =
        if (config.protocol == RemoteProtocol.SMB) {
            smbRepository.testConnection(config)
        } else {
            ftpSftpRepository.testConnection(config)
        }

    fun openSmbConnection(
        config: SmbConnectionConfig,
        remotePath: String = "",
        fromHome: Boolean = false,
        preserveEntryOrigin: Boolean = false,
    ) {
        val normalized = SmbPathUtils.normalize(remotePath)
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
                showBanner("已关闭 ROOT 完整访问", BannerTone.INFO)
                if (_browser.value.isRootBrowsing) {
                    openDirectory(storageRepository.primaryRootPath())
                }
                return@launch
            }
            val granted = rootRepository.checkRootAccess()
            if (granted) {
                preferencesRepository.setRootModeEnabled(true)
                showBanner("ROOT 权限已授予，可访问系统根目录 /", BannerTone.SUCCESS)
                refreshBrowser()
            } else {
                preferencesRepository.setRootModeEnabled(false)
                showBanner("未检测到 ROOT 权限或授权被拒绝", BannerTone.WARNING)
            }
        }
    }

    fun moveDashboardCard(id: DashboardCardId, delta: Int) {
        viewModelScope.launch {
            val current = preferences.value.dashboardOrder.toMutableList()
            val idx = current.indexOf(id)
            val target = (idx + delta).coerceIn(0, current.lastIndex)
            if (idx >= 0 && idx != target) {
                current.removeAt(idx)
                current.add(target, id)
                preferencesRepository.setDashboardOrder(current)
            }
        }
    }

    fun toggleCardVisibility(id: DashboardCardId) {
        viewModelScope.launch { preferencesRepository.toggleCardVisibility(id) }
    }

    fun updateTheme(transform: (ThemeSettings) -> ThemeSettings) {
        viewModelScope.launch { preferencesRepository.updateTheme(transform) }
    }

    fun setShowHiddenFiles(show: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setShowHiddenFiles(show)
            refreshBrowser()
        }
    }

    fun setFtpQuickToggle(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setFtpQuickToggle(enabled)
            showBanner(
                if (enabled) "局域网共享已模拟开启（端口 2121）" else "局域网共享已关闭",
                BannerTone.INFO,
            )
        }
    }

    fun toggleGridView() {
        viewModelScope.launch {
            preferencesRepository.setGridViewEnabled(!preferences.value.gridViewEnabled)
        }
    }

    fun setSort(field: SortField, ascending: Boolean) {
        _categoryFiles.update { current ->
            FileSorter.sort(current, field, ascending, preferences.value.smartNumericSort).items
        }
        viewModelScope.launch {
            preferencesRepository.setSort(field, ascending)
            refreshBrowser()
        }
    }

    fun setSmartNumericSort(enabled: Boolean) {
        val prefs = preferences.value
        _categoryFiles.update { current ->
            FileSorter.sort(current, prefs.sortField, prefs.sortAscending, enabled).items
        }
        viewModelScope.launch {
            preferencesRepository.setSmartNumericSort(enabled)
            refreshBrowser()
        }
    }

    private fun pruneDeletedFromState(deleted: List<String>) {
        if (deleted.isEmpty()) return
        val deletedNorm = StorageScanPruner.normalizeSet(deleted)
        _scanResult.update { current -> current?.let { StorageScanPruner.prune(it, deleted) } }
        _recentFiles.update { current -> StorageScanPruner.pruneItems(current, deleted) }
        _categoryFiles.update { current -> StorageScanPruner.pruneItems(current, deleted) }
        _browser.update { state ->
            state.copy(
                items = StorageScanPruner.pruneItems(state.items, deleted),
                selectedPaths = state.selectedPaths.filterNot { StorageScanPruner.matchesDeleted(it, deletedNorm) }.toSet(),
            )
        }
        _detailItem.update { current ->
            if (current != null && StorageScanPruner.matchesDeleted(current.path, deletedNorm)) null else current
        }
    }

    fun refreshAll() {
        _hasAllFilesAccess.value = storageRepository.hasAllFilesAccess()
        viewModelScope.launch {
            launch {
                _volumes.value = withContext(Dispatchers.IO) { storageRepository.getStorageVolumes() }
            }
            launch {
                _categorySummaries.value = storageRepository.loadCategorySummaries()
            }
            launch {
                _recentFiles.value = storageRepository.loadRecentFiles(10)
            }
            refreshBrowser()
            if (_currentDestination.value == AppDestination.CATEGORIES) {
                loadCategoryFiles()
            }
        }
    }

    fun triggerStorageScan() {
        if (_isScanning.value) return
        viewModelScope.launch {
            deletedPathsDuringScan.clear()
            _isScanning.value = true
            val started = System.currentTimeMillis()
            val rawResult = storageRepository.runQuickScan()
            val deletedSnapshot = synchronized(deletedPathsDuringScan) { deletedPathsDuringScan.toList() }
            val result = if (deletedSnapshot.isNotEmpty()) {
                StorageScanPruner.prune(rawResult, deletedSnapshot)
            } else {
                rawResult
            }
            val elapsed = System.currentTimeMillis() - started
            if (elapsed < 900L) delay(900L - elapsed)
            _scanResult.value = result
            _isScanning.value = false
            showBanner(
                "扫描完成：发现 ${result.largeFilesCount} 个大文件，${result.tempFilesCount} 个临时文件",
                BannerTone.SUCCESS,
            )
        }
    }

    fun openDirectory(
        path: String,
        fromHome: Boolean = false,
        preserveEntryOrigin: Boolean = false,
        asSourceRoot: Boolean = false,
    ) {
        val normPath = StorageScanPruner.normalizePath(path)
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

    fun openZipArchive(zipPath: String, innerPrefix: String = "") {
        _activeInsightKind.value = null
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
                clearSelection()
                true
            }
            BrowserBackAction.CloseSearch -> {
                setBrowserSearchActive(false)
                true
            }
            is BrowserBackAction.NavigateSmbParent -> {
                val cfg = state.activeSmbConfig ?: return false
                openSmbConnection(cfg, action.parentPath, preserveEntryOrigin = true)
                true
            }
            is BrowserBackAction.NavigateZipParent -> {
                val zip = state.activeZipPath ?: return false
                openZipArchive(zip, action.parentPrefix)
                true
            }
            BrowserBackAction.ExitZipToOrigin -> {
                val originDest = state.zipReturnDestination
                val originSmbCfg = state.zipReturnSmbConfig
                val originSmbPath = state.zipReturnSmbPath
                when {
                    originDest != null -> {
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
                        openSmbConnection(originSmbCfg, originSmbPath, preserveEntryOrigin = true)
                        true
                    }
                    else -> {
                        _browser.update { it.copy(activeZipPath = null, zipInnerPrefix = "") }
                        refreshBrowser()
                        true
                    }
                }
            }
            BrowserBackAction.ExitZipToBrowser -> {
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
                openDirectory(action.parentPath, preserveEntryOrigin = true)
                true
            }
            BrowserBackAction.ReturnToHome -> false
        }
    }

    private fun shouldUseRoot(path: String, rootEnabled: Boolean): Boolean {
        if (!rootEnabled) return false
        val primaryRoot = storageRepository.primaryRootPath()
        return path == "/" ||
            !path.startsWith(primaryRoot) ||
            path.contains("/Android/data") ||
            path.contains("/Android/obb") ||
            !File(path).canRead()
    }

    fun refreshBrowser() {
        browserLoadJob?.cancel()
        browserLoadJob = viewModelScope.launch {
            val state = _browser.value
            val prefs = preferences.first()
            _browser.update { it.copy(isLoading = true, error = null) }

            val smbCfg = state.activeSmbConfig
            if (smbCfg != null) {
                val listRes = if (smbCfg.protocol == RemoteProtocol.SMB) {
                    smbRepository.listDirectory(
                        config = smbCfg,
                        remotePath = state.smbPath,
                        showHidden = prefs.showHiddenFiles,
                        sortField = prefs.sortField,
                        sortAscending = prefs.sortAscending,
                        smartNumericSort = prefs.smartNumericSort,
                    )
                } else {
                    ftpSftpRepository.listDirectory(
                        config = smbCfg,
                        remotePath = state.smbPath,
                        showHidden = prefs.showHiddenFiles,
                        sortField = prefs.sortField,
                        sortAscending = prefs.sortAscending,
                        smartNumericSort = prefs.smartNumericSort,
                    )
                }
                listRes.onSuccess { items ->
                    val numericActive = prefs.smartNumericSort &&
                        prefs.sortField != SortField.SIZE &&
                        FileSorter.hasNumericNamedGroup(items)
                    _browser.update {
                        it.copy(
                            items = items,
                            isLoading = false,
                            isRootBrowsing = false,
                            isNumericSortActive = numericActive,
                            error = null,
                        )
                    }
                }.onFailure { err ->
                    _browser.update { it.copy(items = emptyList(), isLoading = false, isRootBrowsing = false, isNumericSortActive = false, error = err.message ?: "无法连接 ${smbCfg.protocol.label} 服务器") }
                }
                return@launch
            }

            if (state.activeZipPath != null) {
                storageRepository.listZipArchive(
                    zipPath = state.activeZipPath,
                    innerPrefix = state.zipInnerPrefix,
                    sortField = prefs.sortField,
                    sortAscending = prefs.sortAscending,
                    smartNumericSort = prefs.smartNumericSort,
                ).onSuccess { items ->
                    val numericActive = prefs.smartNumericSort &&
                        prefs.sortField != SortField.SIZE &&
                        FileSorter.hasNumericNamedGroup(items)
                    _browser.update { it.copy(items = items, isLoading = false, isRootBrowsing = false, isNumericSortActive = numericActive, error = null) }
                }.onFailure { err ->
                    _browser.update { it.copy(isLoading = false, error = err.message ?: "无法读取压缩包") }
                }
                return@launch
            }

            val path = state.currentPath.ifBlank { storageRepository.primaryRootPath() }
            if (shouldUseRoot(path, prefs.rootModeEnabled)) {
                rootRepository.listDirectory(
                    path = path,
                    showHidden = prefs.showHiddenFiles,
                    sortField = prefs.sortField,
                    sortAscending = prefs.sortAscending,
                    smartNumericSort = prefs.smartNumericSort,
                ).onSuccess { items ->
                    val numericActive = prefs.smartNumericSort &&
                        prefs.sortField != SortField.SIZE &&
                        FileSorter.hasNumericNamedGroup(items)
                    _browser.update { it.copy(items = items, isLoading = false, isRootBrowsing = true, isNumericSortActive = numericActive, error = null) }
                }.onFailure { err ->
                    _browser.update { it.copy(isLoading = false, isRootBrowsing = true, isNumericSortActive = false, error = err.message ?: "ROOT 读取目录失败") }
                }
                return@launch
            }

            storageRepository.listDirectory(
                path = path,
                showHidden = prefs.showHiddenFiles,
                sortField = prefs.sortField,
                sortAscending = prefs.sortAscending,
                smartNumericSort = prefs.smartNumericSort,
            ).onSuccess { items ->
                if (items.isEmpty() && prefs.rootModeEnabled) {
                    val rootResult = rootRepository.listDirectory(path, prefs.showHiddenFiles, prefs.sortField, prefs.sortAscending, prefs.smartNumericSort)
                    val rootItems = rootResult.getOrNull()
                    if (!rootItems.isNullOrEmpty()) {
                        val numericActive = prefs.smartNumericSort &&
                            prefs.sortField != SortField.SIZE &&
                            FileSorter.hasNumericNamedGroup(rootItems)
                        _browser.update { it.copy(items = rootItems, isLoading = false, isRootBrowsing = true, isNumericSortActive = numericActive, error = null) }
                        return@onSuccess
                    }
                }
                val numericActive = prefs.smartNumericSort &&
                    prefs.sortField != SortField.SIZE &&
                    FileSorter.hasNumericNamedGroup(items)
                _browser.update { it.copy(items = items, isLoading = false, isRootBrowsing = false, isNumericSortActive = numericActive, error = null) }
            }.onFailure { err ->
                _browser.update { it.copy(isLoading = false, isRootBrowsing = false, isNumericSortActive = false, error = err.message ?: "无法读取目录") }
            }
        }
    }

    fun setBrowserSearchActive(active: Boolean) {
        _browser.update { it.copy(searchActive = active, searchQuery = if (active) it.searchQuery else "") }
    }

    fun setBrowserSearchQuery(query: String) {
        _browser.update { it.copy(searchQuery = query) }
    }

    fun openCategory(category: FileCategory?) {
        _selectedCategory.value = category
        _currentDestination.value = AppDestination.CATEGORIES
        loadCategoryFiles()
    }

    fun setCategorySearchQuery(query: String) {
        _categorySearchQuery.value = query
        loadCategoryFiles()
    }

    fun loadCategoryFiles() {
        viewModelScope.launch {
            _categoryLoading.value = true
            val prefs = preferences.first()
            val raw = storageRepository.loadFilesByCategory(
                category = _selectedCategory.value,
                query = _categorySearchQuery.value,
            )
            _categoryFiles.value = FileSorter.sort(
                raw,
                prefs.sortField,
                prefs.sortAscending,
                prefs.smartNumericSort,
            ).items
            _categoryLoading.value = false
        }
    }

    fun toggleSelection(path: String) {
        _browser.update { state ->
            val next = if (path in state.selectedPaths) state.selectedPaths - path else state.selectedPaths + path
            state.copy(selectedPaths = next)
        }
    }

    fun selectAll() {
        _browser.update { state -> state.copy(selectedPaths = state.items.map { it.path }.toSet()) }
    }

    fun clearSelection() {
        _browser.update { it.copy(selectedPaths = emptySet()) }
    }

    fun copyToClipboard(paths: List<String>, mode: ClipboardMode) {
        if (paths.isEmpty()) return
        _clipboard.value = ClipboardState(mode = mode, paths = paths)
        clearSelection()
        showBanner(
            "已准备${if (mode == ClipboardMode.COPY) "复制" else "移动"} ${paths.size} 项，前往目标目录粘贴",
            BannerTone.INFO,
        )
    }

    fun pasteClipboardHere() {
        val cb = _clipboard.value ?: return
        val state = _browser.value
        if (state.inZipMode || state.inSmbMode) {
            showBanner("暂不支持直接粘贴到压缩包或 SMB 共享", BannerTone.WARNING)
            return
        }
        val dest = state.currentPath
        _clipboard.value = null
        if (state.isRootBrowsing) {
            viewModelScope.launch {
                rootRepository.copyOrMove(cb.paths, dest, isMove = cb.mode == ClipboardMode.MOVE)
                    .onSuccess {
                        showBanner("ROOT 操作完成", BannerTone.SUCCESS)
                        refreshBrowser()
                    }
                    .onFailure { showBanner("ROOT 操作失败：${it.message}", BannerTone.ERROR) }
            }
        } else {
            transferManager.copyOrMove(cb.paths, dest, isMove = cb.mode == ClipboardMode.MOVE)
        }
    }

    fun clearClipboard() { _clipboard.value = null }

    fun createFolder(name: String) {
        val state = _browser.value
        val rootEnabled = preferences.value.rootModeEnabled
        viewModelScope.launch {
            val res = when {
                state.activeSmbConfig != null -> {
                    val cfg = state.activeSmbConfig
                    if (cfg.protocol == RemoteProtocol.SMB) {
                        smbRepository.createFolder(cfg, state.smbPath, name)
                    } else {
                        ftpSftpRepository.createFolder(cfg, state.smbPath, name)
                    }
                }
                state.isRootBrowsing -> rootRepository.createFolder(state.currentPath, name)
                else -> {
                    val local = storageRepository.createFolder(state.currentPath, name).map { }
                    if (local.isFailure && rootEnabled) rootRepository.createFolder(state.currentPath, name) else local
                }
            }
            res.onSuccess {
                showBanner("已创建文件夹：$name", BannerTone.SUCCESS)
                refreshBrowser()
            }.onFailure { showBanner(it.message ?: "创建失败", BannerTone.ERROR) }
        }
    }

    fun createTextFile(name: String) {
        val state = _browser.value
        val rootEnabled = preferences.value.rootModeEnabled
        viewModelScope.launch {
            val res = when {
                state.activeSmbConfig != null -> {
                    val cfg = state.activeSmbConfig
                    if (cfg.protocol == RemoteProtocol.SMB) {
                        smbRepository.createTextFile(cfg, state.smbPath, name)
                    } else {
                        ftpSftpRepository.createTextFile(cfg, state.smbPath, name)
                    }
                }
                state.isRootBrowsing -> rootRepository.createTextFile(state.currentPath, name)
                else -> {
                    val local = storageRepository.createTextFile(state.currentPath, name).map { }
                    if (local.isFailure && rootEnabled) rootRepository.createTextFile(state.currentPath, name) else local
                }
            }
            res.onSuccess {
                showBanner("已创建文件：$name", BannerTone.SUCCESS)
                refreshBrowser()
            }.onFailure { showBanner(it.message ?: "创建失败", BannerTone.ERROR) }
        }
    }

    fun renameItem(item: FileItem, newName: String) {
        val smbCfg = _browser.value.activeSmbConfig
            ?: item.smbConnectionId?.let { id -> smbRepository.getConfig(id) ?: ftpSftpRepository.getConfig(id) }
        val rootEnabled = preferences.value.rootModeEnabled
        viewModelScope.launch {
            val res = when {
                item.isRemoteSmb && smbCfg != null && item.smbRelativePath != null -> {
                    if (smbCfg.protocol == RemoteProtocol.SMB) {
                        smbRepository.rename(smbCfg, item.smbRelativePath, newName, item.isDirectory)
                    } else {
                        ftpSftpRepository.rename(smbCfg, item.smbRelativePath, newName, item.isDirectory)
                    }
                }
                item.isRootProtected -> rootRepository.rename(item.path, newName)
                else -> {
                    val local = storageRepository.rename(item.path, newName).map { }
                    if (local.isFailure && rootEnabled) rootRepository.rename(item.path, newName) else local
                }
            }
            res.onSuccess {
                if (!item.isRemoteSmb && !item.isVirtualZipEntry) {
                    _scanResult.update { current -> current?.let { StorageScanPruner.renameInScan(it, item.path, newName) } }
                }
                showBanner("已重命名为 $newName", BannerTone.SUCCESS)
                refreshAll()
            }.onFailure { showBanner(it.message ?: "重命名失败", BannerTone.ERROR) }
        }
    }

    fun deletePaths(paths: List<String>) {
        if (paths.isEmpty()) return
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
                        showBanner("远程连接已失效，请重新打开服务器", BannerTone.ERROR)
                        return@launch
                    }
                    runCatching {
                        val deletedRemote = mutableListOf<String>()
                        for (p in paths) {
                            val item = state.items.firstOrNull { it.path == p } ?: continue
                            val rel = item.smbRelativePath ?: continue
                            val delRes = if (smbCfg.protocol == RemoteProtocol.SMB) {
                                smbRepository.delete(smbCfg, rel, item.isDirectory)
                            } else {
                                ftpSftpRepository.delete(smbCfg, rel, item.isDirectory)
                            }
                            delRes.getOrThrow()
                            deletedRemote.add(p)
                        }
                        deletedRemote
                    }.onSuccess { deletedRemote ->
                        clearSelection()
                        pruneDeletedFromState(deletedRemote)
                        showBanner("已删除 ${deletedRemote.size} 项", BannerTone.SUCCESS)
                        refreshAll()
                    }.onFailure { showBanner(it.message ?: "删除失败", BannerTone.ERROR) }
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

                if (deleted.isNotEmpty()) {
                    if (_isScanning.value) {
                        deletedPathsDuringScan.addAll(deleted)
                    }
                    clearSelection()
                    // Update UI state immediately before slower MediaStore cleanup & full refresh
                    pruneDeletedFromState(deleted)
                    _volumes.value = withContext(Dispatchers.IO) { storageRepository.getStorageVolumes() }
                    viewModelScope.launch {
                        storageRepository.notifyMediaStoreDeleted(deleted)
                        refreshAll()
                    }
                }

                when {
                    stillFailed.isEmpty() -> {
                        showBanner("已删除 ${deleted.size} 项", BannerTone.SUCCESS)
                    }
                    deleted.isNotEmpty() -> {
                        showBanner("已删除 ${deleted.size} 项，${stillFailed.size} 项删除失败（可能受系统保护）", BannerTone.WARNING)
                    }
                    !rootEnabled -> {
                        showBanner("无法删除：权限不足，请授予所有文件权限或开启 ROOT 模式", BannerTone.ERROR)
                    }
                    else -> {
                        showBanner("ROOT 删除失败：目标可能只读或被占用", BannerTone.ERROR)
                    }
                }
            } finally {
                _isDeleting.value = false
            }
        }
    }

    fun compressPaths(paths: List<String>, archiveName: String) {
        val clean = archiveName.trim().let { if (it.endsWith(".zip", ignoreCase = true)) it else "$it.zip" }
        val outputPath = File(_browser.value.currentPath, clean).absolutePath
        clearSelection()
        transferManager.compress(paths, outputPath)
    }

    fun extractActiveZipHere() {
        val zipPath = _browser.value.activeZipPath ?: return
        val zipFile = File(zipPath)
        val destDir = File(zipFile.parentFile, zipFile.nameWithoutExtension)
        transferManager.extract(zipPath, destDir.absolutePath)
    }

    fun extractZipItem(item: FileItem) {
        val zipFile = File(item.path)
        val destDir = File(zipFile.parentFile, zipFile.nameWithoutExtension)
        transferManager.extract(item.path, destDir.absolutePath)
    }

    fun toggleFavorite(path: String) {
        viewModelScope.launch { preferencesRepository.toggleFavorite(path) }
    }

    private fun openRootViaTempCache(item: FileItem) {
        viewModelScope.launch {
            val cacheFile = storageRepository.remotePreviewCacheFile(
                connectionId = "root",
                remotePath = item.path,
                fileName = item.name,
                sizeBytes = item.sizeBytes,
                lastModifiedMs = item.lastModifiedMs,
            )
            val readyFile = if (cacheFile.exists() && (item.sizeBytes <= 0L || cacheFile.length() == item.sizeBytes)) {
                Result.success(cacheFile)
            } else {
                showBanner("正在准备打开：${item.name}", BannerTone.INFO)
                rootRepository.readFileBytes(item.path, maxBytes = 64 * 1024 * 1024).map { bytes ->
                    withContext(Dispatchers.IO) {
                        cacheFile.writeBytes(bytes)
                        cacheFile
                    }
                }
            }
            readyFile.onSuccess { file ->
                val localItem = item.copy(path = file.absolutePath, isRootProtected = false)
                if (localItem.isArchive) {
                    openZipArchive(file.absolutePath)
                } else {
                    launchPreviewForRealFile(localItem, listOf(localItem))
                }
            }.onFailure { err ->
                showBanner("无法读取受保护文件：${err.message ?: "未知错误"}", BannerTone.ERROR)
            }
        }
    }

    fun openRemoteViaTempCache(
        item: FileItem,
        cfgOverride: SmbConnectionConfig? = null,
        forceExternal: Boolean = false,
    ) {
        val cfg = cfgOverride
            ?: _browser.value.activeSmbConfig
            ?: item.smbConnectionId?.let { id -> smbRepository.getConfig(id) ?: ftpSftpRepository.getConfig(id) }
        val relPath = item.smbRelativePath
        if (cfg == null || relPath == null) {
            showBanner("远程连接已失效，请重新打开服务器", BannerTone.ERROR)
            return
        }

        val cacheFile = storageRepository.remotePreviewCacheFile(
            connectionId = cfg.id,
            remotePath = relPath,
            fileName = item.name,
            sizeBytes = item.sizeBytes,
            lastModifiedMs = item.lastModifiedMs,
        )

        fun openCachedFile(file: File) {
            if (forceExternal) {
                if (!storageRepository.openWithExternalApp(file.absolutePath)) {
                    showBanner("未找到可打开此文件的应用", BannerTone.WARNING)
                }
                return
            }
            val localItem = item.copy(
                path = file.absolutePath,
                isRemoteSmb = false,
                remoteProtocol = null,
            )
            if (localItem.isArchive) {
                openZipArchive(file.absolutePath)
            } else {
                launchPreviewForRealFile(localItem, listOf(localItem))
            }
        }

        if (cacheFile.exists() && (item.sizeBytes <= 0L || cacheFile.length() == item.sizeBytes)) {
            openCachedFile(cacheFile)
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            storageRepository.trimRemotePreviewCache()
        }
        showBanner("正在准备打开：${item.name}", BannerTone.INFO)
        transferManager.downloadRemote(
            title = item.name,
            category = item.category,
            totalBytes = item.sizeBytes,
            destFile = cacheFile,
            silentBanner = true,
            onSuccessFile = { file -> openCachedFile(file) },
        ) { onBytes, isCancelled ->
            if (cfg.protocol == RemoteProtocol.SMB) {
                smbRepository.downloadToLocal(cfg, relPath, cacheFile, onBytes = onBytes, isCancelled = isCancelled)
            } else {
                ftpSftpRepository.downloadToLocal(cfg, relPath, cacheFile, onBytes = onBytes, isCancelled = isCancelled)
            }
        }
    }

    fun openFileItem(item: FileItem, siblings: List<FileItem> = _browser.value.items) {
        val binaryDocExts = setOf("doc", "docx", "odt", "rtf", "pages")
        if (item.isRemoteSmb) {
            val smbCfg = _browser.value.activeSmbConfig
                ?: item.smbConnectionId?.let { id -> smbRepository.getConfig(id) ?: ftpSftpRepository.getConfig(id) }
            if (item.isDirectory) {
                if (smbCfg != null && item.smbRelativePath != null) {
                    openSmbConnection(smbCfg, item.smbRelativePath, preserveEntryOrigin = true)
                }
                return
            }
            when (item.category) {
                FileCategory.IMAGE -> {
                    val images = siblings.filter { it.category == FileCategory.IMAGE && it.isRemoteSmb }
                    val list = images.ifEmpty { listOf(item) }
                    val idx = list.indexOfFirst { it.path == item.path }.coerceAtLeast(0)
                    _activeInsightKind.value = null
                    _activePreview.value = PreviewRequest.Image(list, idx)
                }
                FileCategory.VIDEO, FileCategory.AUDIO -> {
                    _activeInsightKind.value = null
                    _activePreview.value = PreviewRequest.Media(item)
                }
                FileCategory.CODE -> {
                    _activeInsightKind.value = null
                    _activePreview.value = PreviewRequest.TextCode(item)
                }
                FileCategory.DOCUMENT -> {
                    if (item.extension in binaryDocExts) {
                        openRemoteViaTempCache(item, smbCfg)
                    } else {
                        _activeInsightKind.value = null
                        _activePreview.value = PreviewRequest.TextCode(item)
                    }
                }
                else -> {
                    openRemoteViaTempCache(item, smbCfg)
                }
            }
            return
        }

        if (item.isRootProtected) {
            if (item.isDirectory) {
                openDirectory(item.path, preserveEntryOrigin = true)
                return
            }
            when (item.category) {
                FileCategory.IMAGE -> {
                    val images = siblings.filter { it.category == FileCategory.IMAGE && it.isRootProtected }
                    val list = images.ifEmpty { listOf(item) }
                    val idx = list.indexOfFirst { it.path == item.path }.coerceAtLeast(0)
                    _activeInsightKind.value = null
                    _activePreview.value = PreviewRequest.Image(list, idx)
                }
                FileCategory.CODE -> {
                    _activeInsightKind.value = null
                    _activePreview.value = PreviewRequest.TextCode(item)
                }
                FileCategory.DOCUMENT -> {
                    if (item.extension !in binaryDocExts) {
                        _activeInsightKind.value = null
                        _activePreview.value = PreviewRequest.TextCode(item)
                    } else {
                        openRootViaTempCache(item)
                    }
                }
                else -> {
                    openRootViaTempCache(item)
                }
            }
            return
        }

        if (item.isDirectory) {
            if (item.isVirtualZipEntry && item.zipContainerPath != null && item.zipEntryPath != null) {
                openZipArchive(item.zipContainerPath, item.zipEntryPath)
            } else {
                openDirectory(item.path, preserveEntryOrigin = true)
            }
            return
        }
        if (item.isArchive && !item.isVirtualZipEntry) {
            openZipArchive(item.path)
            return
        }
        if (item.isVirtualZipEntry && item.zipContainerPath != null && item.zipEntryPath != null) {
            viewModelScope.launch {
                storageRepository.extractZipEntryToTemp(item.zipContainerPath, item.zipEntryPath)
                    .onSuccess { extracted ->
                        val tempItem = item.copy(path = extracted.absolutePath, isVirtualZipEntry = false)
                        launchPreviewForRealFile(tempItem, listOf(tempItem))
                    }
                    .onFailure { showBanner("无法预览压缩包条目：${it.message}", BannerTone.ERROR) }
            }
            return
        }
        launchPreviewForRealFile(item, siblings)
    }

    private fun launchPreviewForRealFile(item: FileItem, siblings: List<FileItem>) {
        when (item.category) {
            FileCategory.IMAGE -> {
                val images = siblings.filter { it.category == FileCategory.IMAGE && !it.isVirtualZipEntry && !it.isRemoteSmb && !it.isRootProtected }
                val list = images.ifEmpty { listOf(item) }
                val idx = list.indexOfFirst { it.path == item.path }.coerceAtLeast(0)
                _activeInsightKind.value = null
                _activePreview.value = PreviewRequest.Image(list, idx)
            }
            FileCategory.VIDEO, FileCategory.AUDIO -> {
                _activeInsightKind.value = null
                _activePreview.value = PreviewRequest.Media(item)
            }
            FileCategory.PDF -> {
                _activeInsightKind.value = null
                _activePreview.value = PreviewRequest.Pdf(item)
            }
            FileCategory.CODE, FileCategory.DOCUMENT -> {
                if (item.extension in setOf("doc", "docx", "odt", "rtf")) {
                    val opened = storageRepository.openWithExternalApp(item.path)
                    if (!opened) showBanner("未找到可打开此文档的应用", BannerTone.WARNING)
                } else {
                    _activeInsightKind.value = null
                    _activePreview.value = PreviewRequest.TextCode(item)
                }
            }
            FileCategory.APK -> {
                viewModelScope.launch {
                    val meta = storageRepository.readApkInfo(item.path)
                    _activeInsightKind.value = null
                    _activePreview.value = PreviewRequest.Apk(item, meta)
                }
            }
            else -> {
                val opened = storageRepository.openWithExternalApp(item.path)
                if (!opened) showBanner("未找到支持此格式的应用", BannerTone.WARNING)
            }
        }
    }

    fun closePreview() { _activePreview.value = null }

    fun showDetails(item: FileItem) {
        _detailItem.value = item
        _detailMd5.value = null
        _detailMd5Loading.value = false
        _detailExif.value = null
        _detailMediaMeta.value = emptyList()
        if (!item.isDirectory && !item.isVirtualZipEntry && !item.isRemoteSmb && !item.isRootProtected) {
            viewModelScope.launch {
                when (item.category) {
                    FileCategory.IMAGE -> _detailExif.value = storageRepository.readExif(item.path)
                    FileCategory.VIDEO, FileCategory.AUDIO -> _detailMediaMeta.value = storageRepository.readMediaMetadata(item.path)
                    else -> {}
                }
            }
        }
    }

    fun dismissDetails() { _detailItem.value = null }

    fun computeDetailMd5() {
        val item = _detailItem.value ?: return
        if (item.isDirectory || item.isVirtualZipEntry || item.isRemoteSmb || item.isRootProtected || _detailMd5Loading.value) return
        viewModelScope.launch {
            _detailMd5Loading.value = true
            storageRepository.computeMd5(item.path)
                .onSuccess { _detailMd5.value = it }
                .onFailure { _detailMd5.value = "计算失败" }
            _detailMd5Loading.value = false
        }
    }

    fun copyTextToSystemClipboard(label: String, text: String) {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        showBanner("已复制：$label", BannerTone.SUCCESS)
    }

    fun sharePaths(paths: List<String>) {
        if (!storageRepository.shareFiles(paths)) {
            showBanner("没有可分享的本地文件", BannerTone.WARNING)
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
}
