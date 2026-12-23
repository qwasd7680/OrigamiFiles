package com.origami.files.ui.screens

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.data.ApkMetadata
import com.origami.files.data.AudioLibrary
import com.origami.files.data.BannerTone
import com.origami.files.data.FileItem
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RootModuleInspector
import com.origami.files.data.RootRepository
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.StorageRepository
import com.origami.files.data.RootModuleInfo
import com.origami.files.data.VideoLibrary
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.office.OfficeFormats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.origami.files.ui.theme.FileCategory
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface PreviewRequest {
    data class Image(val items: List<FileItem>, val initialIndex: Int) : PreviewRequest
    data class Media(val item: FileItem, val library: AudioLibrary) : PreviewRequest
    data class Video(val item: FileItem, val library: VideoLibrary) : PreviewRequest
    data class Pdf(val item: FileItem, val remoteLoader: (suspend () -> Result<FileItem>)? = null) : PreviewRequest
    data class Office(val item: FileItem, val remoteLoader: (suspend () -> Result<FileItem>)? = null) : PreviewRequest
    data class TextCode(val item: FileItem, val forcePreview: Boolean = false) : PreviewRequest
    data class Apk(val item: FileItem, val metadata: ApkMetadata?) : PreviewRequest
    data class ApkAnalysis(
        val item: FileItem,
        val loader: suspend () -> Result<Pair<FileItem, com.origami.files.data.ApkAnalysisReport>>,
    ) : PreviewRequest
    data class ApkToolkit(
        val item: FileItem,
        val loader: suspend () -> Result<Pair<FileItem, File>>,
    ) : PreviewRequest
    data class RootModule(val item: FileItem, val info: RootModuleInfo) : PreviewRequest
}

internal class PreviewController(
    private val scope: CoroutineScope,
    private val storageRepository: StorageRepository,
    private val preferencesRepository: PreferencesRepository,
    private val rootRepository: RootRepository,
    private val remoteFiles: RemoteFiles,
    private val browser: StateFlow<BrowserState>,
    private val showBanner: (String, BannerTone) -> Unit,
    private val closeInsight: () -> Unit,
    private val openDirectory: (String) -> Unit,
    private val openZipArchive: (String, String) -> Unit,
    private val openSmbConnection: (SmbConnectionConfig, String) -> Unit,
    private val showDetails: (FileItem) -> Unit = {},
    private val onStartAudio: (FileItem, AudioLibrary) -> Unit = { _, _ -> },
    private val onStartVideo: () -> Unit = {},
) {
    private val _activePreview = MutableStateFlow<PreviewRequest?>(null)
    val activePreview: StateFlow<PreviewRequest?> = _activePreview.asStateFlow()

    private var generation = 0L
    private var previewJob: Job? = null

    fun invalidatePending() {
        generation++
        previewJob?.cancel()
    }

    /**
     * Force-opens any file in the built-in text viewer/editor (zero TransferManager task).
     */
    fun openTextPreview(item: FileItem) {
        if (item.isDirectory) {
            openFileItem(item)
            return
        }
        invalidatePending()
        if (item.isVirtualZipEntry && item.zipContainerPath != null && item.zipEntryPath != null) {
            previewJob = scope.launch {
                storageRepository.extractZipEntryToTemp(item.zipContainerPath, item.zipEntryPath)
                    .onSuccess { extracted ->
                        val tempItem = item.copy(path = extracted.absolutePath, isVirtualZipEntry = false)
                        closeInsight()
                        _activePreview.value = PreviewRequest.TextCode(tempItem, forcePreview = true)
                    }
                    .onFailure { showBanner(AppStrings.get(R.string.banner_preview_zip_fail, it.message ?: ""), BannerTone.ERROR) }
            }
            return
        }
        closeInsight()
        _activePreview.value = PreviewRequest.TextCode(item, forcePreview = true)
    }

    /**
     * Opens a file using another installed app (zero TransferManager task; remote/root files
     * are staged silently into private preview cache only when needed).
     */
    fun openExternally(item: FileItem) {
        if (item.isDirectory) {
            openFileItem(item)
            return
        }
        invalidatePending()
        when {
            item.isRemoteSmb -> openRemoteViaTempCache(item, forceExternal = true)
            item.isRootProtected -> openRootViaTempCache(item, forceExternal = true)
            item.isVirtualZipEntry && item.zipContainerPath != null && item.zipEntryPath != null -> {
                previewJob = scope.launch {
                    storageRepository.extractZipEntryToTemp(item.zipContainerPath, item.zipEntryPath)
                        .onSuccess { extracted ->
                            if (!storageRepository.openWithExternalApp(extracted.absolutePath)) {
                                showBanner(AppStrings.get(R.string.banner_no_app_open), BannerTone.WARNING)
                            }
                        }
                        .onFailure { showBanner(AppStrings.get(R.string.banner_prepare_ext_fail, it.message ?: ""), BannerTone.ERROR) }
                }
            }
            else -> {
                if (!storageRepository.openWithExternalApp(item.path)) {
                    showBanner(AppStrings.get(R.string.banner_no_app_open), BannerTone.WARNING)
                }
            }
        }
    }

    private fun openRootViaTempCache(item: FileItem, forceExternal: Boolean = false) {
        previewJob = scope.launch {
            val cache = storageRepository.previewCache
            val readyFile = runCatching {
                val file = cache.target("root", item.path, item.name, item.sizeBytes, item.lastModifiedMs)
                cache.load(file, item.sizeBytes) { temp ->
                    showBanner(AppStrings.get(R.string.banner_preparing_open, item.name), BannerTone.INFO)
                    temp.writeBytes(rootRepository.readFileBytes(item.path).getOrThrow())
                }
            }
            ensureActive()
            readyFile.onSuccess { file ->
                if (forceExternal) {
                    if (!storageRepository.openWithExternalApp(file.absolutePath)) {
                        showBanner(AppStrings.get(R.string.banner_no_app_open), BannerTone.WARNING)
                    }
                    return@onSuccess
                }
                val localItem = item.copy(path = file.absolutePath, isRootProtected = false)
                if (localItem.isArchive) {
                    openZipArchive(file.absolutePath, "")
                } else {
                    launchPreviewForRealFile(localItem, listOf(localItem))
                }
            }.onFailure { err ->
                showBanner(AppStrings.get(R.string.banner_read_protected_fail, err.message ?: AppStrings.get(R.string.common_unknown_error)), BannerTone.ERROR)
            }
        }
    }

    /**
     * Stages a remote file silently into private preview cache (never creates a TransferManager
     * task, download pill, or public Download/ copy).
     */
    fun openRemoteViaTempCache(
        item: FileItem,
        cfgOverride: SmbConnectionConfig? = null,
        forceExternal: Boolean = false,
    ) {
        invalidatePending()
        val request = generation
        val cfg = cfgOverride
            ?: browser.value.activeSmbConfig
            ?: item.smbConnectionId?.let { id -> remoteFiles.config(id) }
        val relPath = item.smbRelativePath
        if (cfg == null || relPath == null) {
            showBanner(AppStrings.get(R.string.banner_remote_expired), BannerTone.ERROR)
            return
        }

        val cache = storageRepository.previewCache
        val cacheFile = cache.target(cfg.cacheSource, relPath, item.name, item.sizeBytes, item.lastModifiedMs)

        fun openCachedFile(file: File) {
            if (request != generation) return
            if (forceExternal) {
                if (!storageRepository.openWithExternalApp(file.absolutePath)) {
                    showBanner(AppStrings.get(R.string.banner_no_app_open), BannerTone.WARNING)
                }
                return
            }
            val localItem = item.copy(
                path = file.absolutePath,
                isRemoteSmb = false,
                remoteProtocol = null,
            )
            if (localItem.isArchive) {
                openZipArchive(file.absolutePath, "")
            } else {
                launchPreviewForRealFile(localItem, listOf(localItem))
            }
        }

        previewJob = scope.launch {
            val cached = withContext(Dispatchers.IO) { cache.find(cacheFile, item.sizeBytes) }
            if (cached != null) {
                openCachedFile(cached)
                return@launch
            }
            showBanner(AppStrings.get(R.string.banner_preparing_open, item.name), BannerTone.INFO)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    cache.load(cacheFile, item.sizeBytes) { temp ->
                        remoteFiles[cfg.protocol].downloadToLocal(cfg, relPath, temp).getOrThrow()
                    }
                }
            }
            ensureActive()
            result.onSuccess(::openCachedFile).onFailure { err ->
                showBanner(AppStrings.get(R.string.banner_prepare_fail, err.message ?: AppStrings.get(R.string.common_unknown_error)), BannerTone.ERROR)
            }
        }
    }

    /**
     * Opens remote Office/PDF documents directly inside the built-in viewer using silent
     * private cache loading (no TransferManager task, no download pill, no Download/ file).
     */
    private fun openRemoteDocumentForPreview(
        item: FileItem,
        cfgOverride: SmbConnectionConfig? = null,
    ) {
        val cfg = cfgOverride
            ?: browser.value.activeSmbConfig
            ?: item.smbConnectionId?.let { id -> remoteFiles.config(id) }
        val relPath = item.smbRelativePath
        if (cfg == null || relPath == null) {
            showBanner(AppStrings.get(R.string.banner_remote_expired), BannerTone.ERROR)
            return
        }
        val cache = storageRepository.previewCache
        val cacheFile = cache.target(cfg.cacheSource, relPath, item.name, item.sizeBytes, item.lastModifiedMs)
        val loader: suspend () -> Result<FileItem> = {
            withContext(Dispatchers.IO) {
                runCatching {
                    val file = cache.find(cacheFile, item.sizeBytes) ?: cache.load(cacheFile, item.sizeBytes) { temp ->
                        remoteFiles[cfg.protocol].downloadToLocal(cfg, relPath, temp).getOrThrow()
                    }
                    item.copy(
                        path = file.absolutePath,
                        isRemoteSmb = false,
                        remoteProtocol = null,
                    )
                }
            }
        }
        closeInsight()
        _activePreview.value = if (item.category == FileCategory.PDF) {
            PreviewRequest.Pdf(item, remoteLoader = loader)
        } else {
            PreviewRequest.Office(item, remoteLoader = loader)
        }
    }

    fun openFileItem(item: FileItem, siblings: List<FileItem> = browser.value.items) {
        invalidatePending()
        if (item.isRemoteSmb) {
            val smbCfg = browser.value.activeSmbConfig
                ?: item.smbConnectionId?.let { id -> remoteFiles.config(id) }
            if (item.isDirectory) {
                if (smbCfg != null && item.smbRelativePath != null) {
                    openSmbConnection(smbCfg, item.smbRelativePath)
                }
                return
            }
            when (item.category) {
                FileCategory.IMAGE -> {
                    val images = siblings.filter { it.category == FileCategory.IMAGE && it.isRemoteSmb }
                    val list = images.ifEmpty { listOf(item) }
                    val idx = list.indexOfFirst { it.path == item.path }.coerceAtLeast(0)
                    closeInsight()
                    _activePreview.value = PreviewRequest.Image(list, idx)
                }
                FileCategory.VIDEO -> openVideo(item, siblings)
                FileCategory.AUDIO -> openAudio(item, siblings)
                FileCategory.CODE -> {
                    closeInsight()
                    _activePreview.value = PreviewRequest.TextCode(item)
                }
                FileCategory.PDF -> openRemoteDocumentForPreview(item, smbCfg)
                FileCategory.SPREADSHEET, FileCategory.PRESENTATION -> {
                    if (OfficeFormats.isPreviewable(item.extension)) {
                        openRemoteDocumentForPreview(item, smbCfg)
                    } else {
                        showDetails(item)
                    }
                }
                FileCategory.DOCUMENT -> {
                    if (OfficeFormats.isPreviewable(item.extension)) {
                        openRemoteDocumentForPreview(item, smbCfg)
                    } else if (item.extension == "pages") {
                        showDetails(item)
                    } else {
                        closeInsight()
                        _activePreview.value = PreviewRequest.TextCode(item)
                    }
                }
                else -> {
                    // Never trigger downloads on tap; let the user pick 预览 / 打开 / 下载
                    showDetails(item)
                }
            }
            return
        }

        if (item.isRootProtected) {
            if (item.isDirectory) {
                openDirectory(item.path)
                return
            }
            when (item.category) {
                FileCategory.IMAGE -> {
                    val images = siblings.filter { it.category == FileCategory.IMAGE && it.isRootProtected }
                    val list = images.ifEmpty { listOf(item) }
                    val idx = list.indexOfFirst { it.path == item.path }.coerceAtLeast(0)
                    closeInsight()
                    _activePreview.value = PreviewRequest.Image(list, idx)
                }
                FileCategory.CODE -> {
                    closeInsight()
                    _activePreview.value = PreviewRequest.TextCode(item)
                }
                FileCategory.DOCUMENT -> {
                    if (!OfficeFormats.isPreviewable(item.extension) && item.extension != "pages") {
                        closeInsight()
                        _activePreview.value = PreviewRequest.TextCode(item)
                    } else {
                        showDetails(item)
                    }
                }
                else -> {
                    showDetails(item)
                }
            }
            return
        }

        if (item.isDirectory) {
            if (item.isVirtualZipEntry && item.zipContainerPath != null && item.zipEntryPath != null) {
                openZipArchive(item.zipContainerPath, item.zipEntryPath)
            } else {
                openDirectory(item.path)
            }
            return
        }
        if (item.isArchive && !item.isVirtualZipEntry) {
            if (item.extension.equals("zip", ignoreCase = true)) {
                previewJob = scope.launch {
                    val moduleInfo = withContext(Dispatchers.IO) {
                        RootModuleInspector.inspectZip(File(item.path))
                    }
                    ensureActive()
                    if (moduleInfo != null) {
                        closeInsight()
                        _activePreview.value = PreviewRequest.RootModule(item, moduleInfo)
                    } else {
                        openZipArchive(item.path, "")
                    }
                }
            } else {
                openZipArchive(item.path, "")
            }
            return
        }
        if (item.isVirtualZipEntry && item.zipContainerPath != null && item.zipEntryPath != null) {
            previewJob = scope.launch {
                storageRepository.extractZipEntryToTemp(item.zipContainerPath, item.zipEntryPath)
                    .onSuccess { extracted ->
                        val tempItem = item.copy(path = extracted.absolutePath, isVirtualZipEntry = false)
                        launchPreviewForRealFile(tempItem, listOf(tempItem))
                    }
                    .onFailure { showBanner(AppStrings.get(R.string.banner_preview_zip_fail, it.message ?: ""), BannerTone.ERROR) }
            }
            return
        }
        launchPreviewForRealFile(item, siblings)
    }

    private fun openVideo(item: FileItem, siblings: List<FileItem>) {
        closeInsight()
        val folder = browser.value
        previewJob = scope.launch {
            val library = withContext(Dispatchers.IO) {
                val parent = File(item.path).parent
                val contents = when {
                    item.zipContainerPath != null -> siblings
                    folder.items.any { it.path == item.path } -> folder.items
                    item.isRemoteSmb || parent == null -> siblings
                    else -> {
                        val prefs = preferencesRepository.currentSettings()
                        storageRepository.listDirectory(
                            parent, prefs.showHiddenFiles, prefs.sortField, prefs.sortAscending, prefs.smartNumericSort,
                        ).getOrNull() ?: siblings
                    }
                }
                VideoLibrary.from(item, contents)
            }
            onStartVideo()
            _activePreview.value = PreviewRequest.Video(item, library)
        }
    }

    private fun openAudio(item: FileItem, siblings: List<FileItem>) {
        closeInsight()
        val folder = browser.value
        previewJob = scope.launch {
            val library = withContext(Dispatchers.IO) {
                val parent = File(item.path).parent
                val contents = when {
                    item.zipContainerPath != null -> siblings
                    folder.items.any { it.path == item.path } -> folder.items
                    item.isRemoteSmb || parent == null -> siblings
                    else -> {
                        val prefs = preferencesRepository.currentSettings()
                        storageRepository.listDirectory(
                            parent, prefs.showHiddenFiles, prefs.sortField, prefs.sortAscending, prefs.smartNumericSort,
                        ).getOrNull() ?: siblings
                    }
                }
                AudioLibrary.from(item, contents)
            }
            onStartAudio(item, library)
            _activePreview.value = PreviewRequest.Media(item, library)
        }
    }

    fun openAudioQueue(item: FileItem, queueTracks: List<FileItem>, sidecars: List<FileItem>) {
        invalidatePending()
        closeInsight()
        val library = AudioLibrary.fromQueue(item, queueTracks, sidecars)
        onStartAudio(item, library)
        _activePreview.value = PreviewRequest.Media(item, library)
    }

    fun reopenActiveAudio(item: FileItem, library: AudioLibrary) {
        invalidatePending()
        closeInsight()
        _activePreview.value = PreviewRequest.Media(item, library)
    }

    private fun launchPreviewForRealFile(item: FileItem, siblings: List<FileItem>) {
        when (item.category) {
            FileCategory.IMAGE -> {
                val images = siblings.filter { it.category == FileCategory.IMAGE && !it.isVirtualZipEntry && !it.isRemoteSmb && !it.isRootProtected }
                val list = images.ifEmpty { listOf(item) }
                val idx = list.indexOfFirst { it.path == item.path }.coerceAtLeast(0)
                closeInsight()
                _activePreview.value = PreviewRequest.Image(list, idx)
            }
            FileCategory.VIDEO -> openVideo(item, siblings)
            FileCategory.AUDIO -> openAudio(item, siblings)
            FileCategory.PDF -> {
                closeInsight()
                _activePreview.value = PreviewRequest.Pdf(item)
            }
            FileCategory.SPREADSHEET, FileCategory.PRESENTATION -> {
                if (OfficeFormats.isPreviewable(item.extension)) {
                    closeInsight()
                    _activePreview.value = PreviewRequest.Office(item)
                } else {
                    val opened = storageRepository.openWithExternalApp(item.path)
                    if (!opened) showBanner(AppStrings.get(R.string.banner_no_app_doc), BannerTone.WARNING)
                }
            }
            FileCategory.CODE, FileCategory.DOCUMENT -> {
                if (OfficeFormats.isPreviewable(item.extension)) {
                    closeInsight()
                    _activePreview.value = PreviewRequest.Office(item)
                } else if (item.extension == "pages") {
                    val opened = storageRepository.openWithExternalApp(item.path)
                    if (!opened) showBanner(AppStrings.get(R.string.banner_no_app_doc), BannerTone.WARNING)
                } else {
                    closeInsight()
                    _activePreview.value = PreviewRequest.TextCode(item)
                }
            }
            FileCategory.APK -> {
                previewJob = scope.launch {
                    if (FileCategory.isApk1FileName(item.name)) {
                        showBanner(AppStrings.get(R.string.banner_preparing_open, item.name), BannerTone.INFO)
                    }
                    val prepared = try {
                        storageRepository.prepareApk(item)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        showBanner(AppStrings.get(R.string.banner_prepare_fail, error.message ?: item.name), BannerTone.ERROR)
                        return@launch
                    }
                    val meta = storageRepository.readApkInfo(prepared.path)
                    ensureActive()
                    closeInsight()
                    _activePreview.value = PreviewRequest.Apk(prepared, meta)
                }
            }
            else -> {
                val opened = storageRepository.openWithExternalApp(item.path)
                if (!opened) showBanner(AppStrings.get(R.string.banner_no_app_format), BannerTone.WARNING)
            }
        }
    }

    fun openZipDirect(item: FileItem) {
        closePreview()
        openZipArchive(item.path, "")
    }

    private suspend fun stageApkLocally(
        item: FileItem,
        cfg: SmbConnectionConfig?,
    ): FileItem {
        val localFileItem = when {
            item.isRemoteSmb -> {
                val activeCfg = cfg ?: error(AppStrings.get(R.string.banner_remote_expired))
                val relPath = item.smbRelativePath ?: error(AppStrings.get(R.string.banner_remote_expired))
                val cache = storageRepository.previewCache
                val cacheFile = cache.target(activeCfg.cacheSource, relPath, item.name, item.sizeBytes, item.lastModifiedMs)
                val cached = cache.find(cacheFile, item.sizeBytes) ?: cache.load(cacheFile, item.sizeBytes) { temp ->
                    remoteFiles[activeCfg.protocol].downloadToLocal(activeCfg, relPath, temp).getOrThrow()
                }
                item.copy(path = cached.absolutePath, isRemoteSmb = false, remoteProtocol = null)
            }
            item.isRootProtected -> {
                val cache = storageRepository.previewCache
                val cacheFile = cache.target("root", item.path, item.name, item.sizeBytes, item.lastModifiedMs)
                val cached = cache.load(cacheFile, item.sizeBytes) { temp ->
                    temp.writeBytes(rootRepository.readFileBytes(item.path).getOrThrow())
                }
                item.copy(path = cached.absolutePath, isRootProtected = false)
            }
            item.isVirtualZipEntry && item.zipContainerPath != null && item.zipEntryPath != null -> {
                val extracted = storageRepository.extractZipEntryToTemp(item.zipContainerPath, item.zipEntryPath).getOrThrow()
                item.copy(path = extracted.absolutePath, isVirtualZipEntry = false)
            }
            else -> item
        }
        return storageRepository.prepareApk(localFileItem)
    }

    private fun resolveToolkitOutputDir(originalItem: FileItem): File {
        if (!originalItem.isRemoteSmb && !originalItem.isRootProtected && !originalItem.isVirtualZipEntry) {
            val parent = File(originalItem.path).parentFile
            if (parent != null && parent.isDirectory && parent.canWrite()) {
                return parent
            }
        }
        val dlRoot = android.os.Environment.getExternalStoragePublicDirectory(
            android.os.Environment.DIRECTORY_DOWNLOADS,
        )
        return File(dlRoot, "OrigamiFiles").apply { mkdirs() }
    }

    /**
     * Opens the full-screen APK Analyzer for local, .apk.1, ZIP-extracted, Root, or remote SMB/WebDAV APKs.
     * Remote/Root files are staged silently into private previewCache (zero download transfer task).
     */
    fun openApkAnalysis(item: FileItem) {
        invalidatePending()
        val cfg = if (item.isRemoteSmb) {
            browser.value.activeSmbConfig ?: item.smbConnectionId?.let { id -> remoteFiles.config(id) }
        } else null
        val loader: suspend () -> Result<Pair<FileItem, com.origami.files.data.ApkAnalysisReport>> = {
            withContext(Dispatchers.IO) {
                runCatching {
                    val prepared = stageApkLocally(item, cfg)
                    val report = storageRepository.analyzeApk(prepared.path)
                    prepared to report
                }
            }
        }
        closeInsight()
        _activePreview.value = PreviewRequest.ApkAnalysis(item, loader)
    }

    /**
     * Opens the full-screen APK Toolkit (Signing, Optimization, Resource Shrinking / Obfuscation /
     * De-obfuscation / Deduplication, XML Translation & Batch Replace).
     */
    fun openApkToolkit(item: FileItem) {
        invalidatePending()
        val cfg = if (item.isRemoteSmb) {
            browser.value.activeSmbConfig ?: item.smbConnectionId?.let { id -> remoteFiles.config(id) }
        } else null
        val targetOutputDir = resolveToolkitOutputDir(item)
        val loader: suspend () -> Result<Pair<FileItem, File>> = {
            withContext(Dispatchers.IO) {
                runCatching {
                    val prepared = stageApkLocally(item, cfg)
                    prepared to targetOutputDir
                }
            }
        }
        closeInsight()
        _activePreview.value = PreviewRequest.ApkToolkit(item, loader)
    }

    fun openApkAnalysisForFile(file: File) {
        val fileItem = FileItem(
            path = file.absolutePath,
            name = file.name,
            isDirectory = false,
            sizeBytes = file.length(),
            lastModifiedMs = file.lastModified(),
            category = FileCategory.APK,
        )
        openApkAnalysis(fileItem)
    }

    fun closePreview() {
        invalidatePending()
        _activePreview.value = null
    }
}
