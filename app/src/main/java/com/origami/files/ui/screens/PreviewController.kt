package com.origami.files.ui.screens

import com.origami.files.R
import com.origami.files.data.ApkAnalysisReport
import com.origami.files.data.ApkMetadata
import com.origami.files.data.AudioLibrary
import com.origami.files.data.BannerTone
import com.origami.files.data.FileItem
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RootModuleInfo
import com.origami.files.data.RootModuleInspector
import com.origami.files.data.RootRepository
import com.origami.files.data.SavedDownload
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.SortField
import com.origami.files.data.StorageRepository
import com.origami.files.data.VideoLibrary
import com.origami.files.data.archive.RemoteArchive
import com.origami.files.data.catchingUnlessCancelled
import com.origami.files.data.install.SplitArchiveException
import com.origami.files.data.install.ObbRequest
import com.origami.files.data.install.SplitIssue
import com.origami.files.data.office.OfficeFormats
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.theme.FileCategory
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ApkExtraAction(
    @androidx.annotation.StringRes val label: Int,
    val open: (FileItem) -> Unit,
)

sealed interface PreviewRequest {
    data class Image(val items: List<FileItem>, val initialIndex: Int) : PreviewRequest
    data class Media(val item: FileItem, val library: AudioLibrary) : PreviewRequest
    data class Video(val item: FileItem, val library: VideoLibrary) : PreviewRequest
    data class Pdf(val item: FileItem, val remoteLoader: (suspend () -> Result<FileItem>)? = null) : PreviewRequest
    data class Epub(val item: FileItem, val load: suspend () -> FileItem) : PreviewRequest
    data class Font(val item: FileItem, val load: suspend () -> FileItem) : PreviewRequest
    data class Office(val item: FileItem, val remoteLoader: (suspend () -> Result<FileItem>)? = null) : PreviewRequest
    data class TextCode(val item: FileItem, val forcePreview: Boolean = false) : PreviewRequest
    data class Ipa(val item: FileItem) : PreviewRequest
    data class Apk(
        val item: FileItem,
        val metadata: ApkMetadata?,
        val parts: List<File> = emptyList(),
        val splitNames: List<String> = emptyList(),
        val obbs: ObbRequest? = null,
        val problemRes: Int? = null,
    ) : PreviewRequest
    data class ApkAnalysis(
        val item: FileItem,
        val loader: suspend () -> Result<Pair<FileItem, ApkAnalysisReport>>,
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
    private val openZipArchive: (String, String, RemoteArchive?) -> Unit,
    private val openSmbConnection: (SmbConnectionConfig, String) -> Unit,
    private val showDetails: (FileItem) -> Unit = {},
    private val onStartAudio: (FileItem, AudioLibrary) -> Unit = { _, _ -> },
    private val onStartVideo: () -> Unit = {},
    private val interceptArchive: (FileItem) -> Boolean = { false },
) {
    private val _activePreview = MutableStateFlow<PreviewRequest?>(null)
    val activePreview: StateFlow<PreviewRequest?> = _activePreview.asStateFlow()
    private var generation = 0L
    @Volatile private var previewJob: Job? = null
    val isOpeningOrShowing: Boolean get() = previewJob?.isActive == true || activePreview.value != null

    fun invalidatePending() {
        generation++
        previewJob?.cancel()
    }

    fun closePreview() {
        invalidatePending()
        _activePreview.value = null
    }

    fun openZipDirect(item: FileItem) {
        closePreview()
        openZipArchive(item.path, "", null)
    }

    /** Re-read the published local path. The server may already be disconnected. */
    fun openDownload(download: SavedDownload) {
        invalidatePending()
        previewJob = scope.launch {
            val item = catchingUnlessCancelled {
                withContext(Dispatchers.IO) {
                    val file = File(download.path)
                    val attrs = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                    check(if (download.isDirectory) attrs.isDirectory else attrs.isRegularFile)
                    FileItem(
                        path = file.absolutePath,
                        name = file.name,
                        isDirectory = attrs.isDirectory,
                        sizeBytes = if (attrs.isDirectory) 0L else attrs.size(),
                        lastModifiedMs = attrs.lastModifiedTime().toMillis(),
                        mimeType = if (attrs.isDirectory) null else storageRepository.guessMimeType(file.name),
                    )
                }
            }.getOrElse {
                showBanner(AppStrings.get(R.string.err_target_missing), BannerTone.WARNING)
                return@launch
            }
            previewJob = null
            _activePreview.value = null
            openFileItem(item, listOf(item))
        }
    }

    private suspend fun previewEntry(container: String, entry: String): Result<File> {
        val source = browser.value.remoteArchive?.takeIf { it.item.path == container }
        return storageRepository.extractZipEntryToTemp(container, entry, source)
    }

    private fun setPreview(request: PreviewRequest) {
        closeInsight()
        _activePreview.value = request
    }

    private fun openExternalOrWarn(path: String, msgRes: Int = R.string.banner_no_app_open) {
        if (!storageRepository.openWithExternalApp(path)) {
            showBanner(AppStrings.get(msgRes), BannerTone.WARNING)
        }
    }

    private fun openStagedFile(item: FileItem, file: File, forceExternal: Boolean, fromRemote: Boolean) {
        if (forceExternal) {
            openExternalOrWarn(file.absolutePath)
            return
        }
        val local = item.copy(
            path = file.absolutePath,
            isRemoteSmb = if (fromRemote) false else item.isRemoteSmb,
            remoteProtocol = if (fromRemote) null else item.remoteProtocol,
            isRootProtected = if (!fromRemote) false else item.isRootProtected,
        )
        if (local.isArchive) openZipArchive(file.absolutePath, "", null)
        else launchPreviewForRealFile(local, listOf(local))
    }

    fun openTextPreview(item: FileItem) {
        if (item.isDirectory) {
            openFileItem(item)
            return
        }
        invalidatePending()
        if (item.isVirtualZipEntry && item.zipContainerPath != null && item.zipEntryPath != null) {
            previewJob = scope.launch {
                previewEntry(item.zipContainerPath, item.zipEntryPath)
                    .onSuccess {
                        setPreview(
                            PreviewRequest.TextCode(
                                item = item.copy(path = it.absolutePath, isVirtualZipEntry = false, sizeBytes = it.length()),
                                forcePreview = true,
                            ),
                        )
                    }
                    .onFailure {
                        showBanner(
                            AppStrings.get(R.string.banner_preview_zip_fail, it.message ?: ""),
                            BannerTone.ERROR,
                        )
                    }
            }
            return
        }
        setPreview(PreviewRequest.TextCode(item, forcePreview = true))
    }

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
                    previewEntry(item.zipContainerPath, item.zipEntryPath)
                        .onSuccess { openExternalOrWarn(it.absolutePath) }
                        .onFailure {
                            showBanner(
                                AppStrings.get(R.string.banner_prepare_ext_fail, it.message ?: ""),
                                BannerTone.ERROR,
                            )
                        }
                }
            }
            else -> openExternalOrWarn(item.path)
        }
    }

    private fun openRootViaTempCache(item: FileItem, forceExternal: Boolean = false) {
        val request = generation
        previewJob = scope.launch {
            val cache = storageRepository.previewCache
            val ready = runCatching {
                val file = cache.target(
                    source = "root",
                    path = item.path,
                    name = item.name,
                    size = item.sizeBytes,
                    modified = item.lastModifiedMs,
                )
                cache.load(file, item.sizeBytes) { temp ->
                    showBanner(AppStrings.get(R.string.banner_preparing_open, item.name), BannerTone.INFO)
                    if (item.category == FileCategory.APK) rootRepository.stagePackage(item.path, temp)
                    else temp.writeBytes(rootRepository.readFileBytes(item.path).getOrThrow())
                }
            }
            ensureActive()
            if (request != generation) return@launch
            ready
                .onSuccess { openStagedFile(item, it, forceExternal, fromRemote = false) }
                .onFailure {
                    showBanner(
                        AppStrings.get(
                            R.string.banner_read_protected_fail,
                            it.message ?: AppStrings.get(R.string.common_unknown_error),
                        ),
                        BannerTone.ERROR,
                    )
                }
        }
    }

    fun openRemoteViaTempCache(
        item: FileItem,
        cfgOverride: SmbConnectionConfig? = null,
        forceExternal: Boolean = false,
    ) {
        invalidatePending()
        val request = generation
        val cfg = remoteFiles.configFor(item, cfgOverride ?: browser.value.activeSmbConfig)
        val relPath = item.smbRelativePath
        if (cfg == null || relPath == null) {
            showBanner(AppStrings.get(R.string.banner_remote_expired), BannerTone.ERROR)
            return
        }
        val cache = storageRepository.previewCache
        val cacheFile = cache.target(
            source = cfg.cacheSource,
            path = relPath,
            name = item.name,
            size = item.sizeBytes,
            modified = item.lastModifiedMs,
        )
        previewJob = scope.launch {
            val cached = withContext(Dispatchers.IO) { cache.find(cacheFile, item.sizeBytes) }
            if (cached != null) {
                if (request == generation) openStagedFile(item, cached, forceExternal, fromRemote = true)
                return@launch
            }
            showBanner(AppStrings.get(R.string.banner_preparing_open, item.name), BannerTone.INFO)
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    cache.load(cacheFile, item.sizeBytes) {
                        remoteFiles[cfg.protocol].downloadToLocal(cfg, relPath, it).getOrThrow()
                    }
                }
            }
            ensureActive()
            if (request != generation) return@launch
            res
                .onSuccess { openStagedFile(item, it, forceExternal, fromRemote = true) }
                .onFailure {
                    showBanner(
                        AppStrings.get(
                            R.string.banner_prepare_fail,
                            it.message ?: AppStrings.get(R.string.common_unknown_error),
                        ),
                        BannerTone.ERROR,
                    )
                }
        }
    }

    private fun openRemoteDocumentForPreview(item: FileItem, cfgOverride: SmbConnectionConfig? = null) {
        val cfg = remoteFiles.configFor(item, cfgOverride ?: browser.value.activeSmbConfig)
        val relPath = item.smbRelativePath
        if (cfg == null || relPath == null) {
            showBanner(AppStrings.get(R.string.banner_remote_expired), BannerTone.ERROR)
            return
        }
        val cache = storageRepository.previewCache
        val cacheFile = cache.target(
            source = cfg.cacheSource,
            path = relPath,
            name = item.name,
            size = item.sizeBytes,
            modified = item.lastModifiedMs,
        )
        val loader: suspend () -> Result<FileItem> = {
            withContext(Dispatchers.IO) {
                runCatching {
                    val file = cache.find(cacheFile, item.sizeBytes) ?: cache.load(cacheFile, item.sizeBytes) {
                        remoteFiles[cfg.protocol].downloadToLocal(cfg, relPath, it).getOrThrow()
                    }
                    item.copy(path = file.absolutePath, isRemoteSmb = false, remoteProtocol = null)
                }
            }
        }
        setPreview(
            if (item.category == FileCategory.PDF) PreviewRequest.Pdf(item, loader)
            else PreviewRequest.Office(item, loader),
        )
    }

    private fun openImages(item: FileItem, siblings: List<FileItem>, filter: (FileItem) -> Boolean) {
        val list = siblings.filter { it.category == FileCategory.IMAGE && filter(it) }.ifEmpty { listOf(item) }
        val index = list.indexOfFirst { it.path == item.path }.coerceAtLeast(0)
        setPreview(PreviewRequest.Image(list, index))
    }

    fun openBookFromHistory(item: FileItem) {
        invalidatePending()
        openEpub(item, fromHistory = true)
    }

    private fun openEpub(item: FileItem, fromHistory: Boolean) {
        val cfg = if (item.isRemoteSmb) remoteFiles.configFor(item, browser.value.activeSmbConfig) else null
        setPreview(PreviewRequest.Epub(item) {
            withContext(Dispatchers.IO) {
                if (!fromHistory || !item.isRemoteSmb) return@withContext stageFileLocally(item, cfg)

                // History identifies the book, but its stored length and timestamp can be obsolete.
                val active = cfg ?: error(AppStrings.get(R.string.banner_remote_expired))
                val path = requireNotNull(item.smbRelativePath)
                val current = remoteFiles[active.protocol].listDirectory(
                    config = active,
                    remotePath = SmbPathUtils.parentPath(path),
                    showHidden = true,
                    sortField = SortField.NAME,
                    sortAscending = true,
                    smartNumericSort = false,
                ).getOrThrow().firstOrNull { !it.isDirectory && it.smbRelativePath == path }
                    ?: error(AppStrings.get(R.string.err_target_missing))
                stageFileLocally(current, active, refresh = current.lastModifiedMs <= 0 || current.sizeBytes <= 0)
            }
        })
    }

    fun openFileItem(item: FileItem, siblings: List<FileItem> = browser.value.items) {
        invalidatePending()
        if (item.isPreviewableFont) {
            val cfg = if (item.isRemoteSmb) remoteFiles.configFor(item, browser.value.activeSmbConfig) else null
            setPreview(PreviewRequest.Font(item) {
                withContext(Dispatchers.IO) {
                    stageFileLocally(item, cfg, refresh = item.lastModifiedMs <= 0 || item.sizeBytes <= 0)
                }
            })
            return
        }
        if (item.extension == "epub") {
            openEpub(item, fromHistory = false)
            return
        }
        if (item.isRemoteSmb) {
            val cfg = remoteFiles.configFor(item, browser.value.activeSmbConfig)
            if (item.isDirectory) {
                if (cfg != null && item.smbRelativePath != null) {
                    openSmbConnection(cfg, item.smbRelativePath)
                }
                return
            }
            if (item.isArchive) {
                if (cfg == null || item.smbRelativePath == null || cfg.cacheSource != item.remoteSource) {
                    showBanner(AppStrings.get(R.string.banner_remote_expired), BannerTone.ERROR)
                    return
                }
                val connectionId = cfg.id
                val location = browser.value
                val directory = location.items.takeIf {
                    location.activeSmbConfig?.cacheSource == item.remoteSource &&
                        SmbPathUtils.normalize(location.smbPath) == SmbPathUtils.parentPath(item.smbRelativePath)
                }
                val source = RemoteArchive(item, directory) {
                    remoteFiles.config(connectionId)?.let(remoteFiles::endpoint)
                }
                openZipArchive(item.path, "", source)
                return
            }
            when (item.category) {
                FileCategory.IMAGE -> openImages(item, siblings) { it.isRemoteSmb }
                FileCategory.VIDEO -> openMedia(item, siblings, isVideo = true)
                FileCategory.AUDIO -> openMedia(item, siblings, isVideo = false)
                FileCategory.CODE -> setPreview(PreviewRequest.TextCode(item))
                FileCategory.PDF -> openRemoteDocumentForPreview(item, cfg)
                FileCategory.APK -> openRemoteViaTempCache(item, cfg)
                FileCategory.SPREADSHEET, FileCategory.PRESENTATION -> {
                    if (OfficeFormats.isPreviewable(item.extension)) openRemoteDocumentForPreview(item, cfg)
                    else showDetails(item)
                }
                FileCategory.DOCUMENT -> when {
                    OfficeFormats.isPreviewable(item.extension) -> openRemoteDocumentForPreview(item, cfg)
                    item.extension == "pages" -> showDetails(item)
                    else -> setPreview(PreviewRequest.TextCode(item))
                }
                else -> showDetails(item)
            }
            return
        }
        if (item.isRootProtected) {
            if (item.isDirectory) {
                openDirectory(item.path)
                return
            }
            when (item.category) {
                FileCategory.IMAGE -> openImages(item, siblings) { it.isRootProtected }
                FileCategory.APK -> openRootViaTempCache(item)
                FileCategory.CODE -> setPreview(PreviewRequest.TextCode(item))
                FileCategory.DOCUMENT -> {
                    if (!OfficeFormats.isPreviewable(item.extension) && item.extension != "pages") {
                        setPreview(PreviewRequest.TextCode(item))
                    } else {
                        showDetails(item)
                    }
                }
                else -> showDetails(item)
            }
            return
        }
        if (item.isDirectory) {
            if (item.isVirtualZipEntry && item.zipContainerPath != null && item.zipEntryPath != null) {
                openZipArchive(item.zipContainerPath, item.zipEntryPath, browser.value.remoteArchive)
            } else {
                openDirectory(item.path)
            }
            return
        }
        if (item.isArchive && !item.isVirtualZipEntry) {
            if (interceptArchive(item)) return
            if (!item.extension.equals("zip", ignoreCase = true)) {
                openZipArchive(item.path, "", null)
                return
            }
            previewJob = scope.launch {
                val info = withContext(Dispatchers.IO) { RootModuleInspector.inspectZip(File(item.path)) }
                ensureActive()
                if (info != null) setPreview(PreviewRequest.RootModule(item, info))
                else openZipArchive(item.path, "", null)
            }
            return
        }
        if (item.isVirtualZipEntry && item.zipContainerPath != null && item.zipEntryPath != null) {
            previewJob = scope.launch {
                previewEntry(item.zipContainerPath, item.zipEntryPath)
                    .onSuccess {
                        val tmp = item.copy(path = it.absolutePath, isVirtualZipEntry = false, sizeBytes = it.length())
                        launchPreviewForRealFile(tmp, listOf(tmp))
                    }
                    .onFailure {
                        showBanner(
                            AppStrings.get(R.string.banner_preview_zip_fail, it.message ?: ""),
                            BannerTone.ERROR,
                        )
                    }
            }
            return
        }
        launchPreviewForRealFile(item, siblings)
    }

    private fun openMedia(item: FileItem, siblings: List<FileItem>, isVideo: Boolean) {
        closeInsight()
        val folder = browser.value
        previewJob = scope.launch {
            val contents = withContext(Dispatchers.IO) {
                val parent = File(item.path).parent
                when {
                    item.zipContainerPath != null -> siblings
                    folder.items.any { it.path == item.path } -> folder.items
                    item.isRemoteSmb || parent == null -> siblings
                    else -> {
                        val p = preferencesRepository.currentSettings()
                        storageRepository.listDirectory(
                            path = parent,
                            showHidden = p.showHiddenFiles,
                            sortField = p.sortField,
                            sortAscending = p.sortAscending,
                            smartNumericSort = p.smartNumericSort,
                        ).getOrNull() ?: siblings
                    }
                }
            }
            if (isVideo) {
                val lib = VideoLibrary.from(item, contents)
                onStartVideo()
                _activePreview.value = PreviewRequest.Video(item, lib)
            } else {
                val lib = AudioLibrary.from(item, contents)
                onStartAudio(item, lib)
                _activePreview.value = PreviewRequest.Media(item, lib)
            }
        }
    }

    fun openAudioQueue(item: FileItem, queueTracks: List<FileItem>, sidecars: List<FileItem>) {
        invalidatePending()
        val lib = AudioLibrary.fromQueue(item, queueTracks, sidecars)
        onStartAudio(item, lib)
        setPreview(PreviewRequest.Media(item, lib))
    }

    fun reopenActiveAudio(item: FileItem, library: AudioLibrary) {
        invalidatePending()
        setPreview(PreviewRequest.Media(item, library))
    }

    private fun launchPreviewForRealFile(item: FileItem, siblings: List<FileItem>) = when (item.category) {
        FileCategory.IMAGE -> openImages(item, siblings) {
            !it.isVirtualZipEntry && !it.isRemoteSmb && !it.isRootProtected
        }
        FileCategory.VIDEO -> openMedia(item, siblings, isVideo = true)
        FileCategory.AUDIO -> openMedia(item, siblings, isVideo = false)
        FileCategory.PDF -> setPreview(PreviewRequest.Pdf(item))
        FileCategory.SPREADSHEET, FileCategory.PRESENTATION -> {
            if (OfficeFormats.isPreviewable(item.extension)) setPreview(PreviewRequest.Office(item))
            else openExternalOrWarn(item.path, R.string.banner_no_app_doc)
        }
        FileCategory.CODE, FileCategory.DOCUMENT -> when {
            OfficeFormats.isPreviewable(item.extension) -> setPreview(PreviewRequest.Office(item))
            item.extension == "pages" -> openExternalOrWarn(item.path, R.string.banner_no_app_doc)
            else -> setPreview(PreviewRequest.TextCode(item))
        }
        FileCategory.APK -> {
            previewJob = scope.launch {
                if (item.isIpaPackage) {
                    setPreview(PreviewRequest.Ipa(item))
                    return@launch
                }
                if (item.extension == "aab") {
                    setPreview(PreviewRequest.Apk(item, null, problemRes = R.string.installer_aab))
                    return@launch
                }
                if (item.isSplitApkArchive) {
                    previewSplitPackage(item)
                    return@launch
                }
                if (FileCategory.isApk1FileName(item.name)) {
                    showBanner(AppStrings.get(R.string.banner_preparing_open, item.name), BannerTone.INFO)
                }
                val prepared = try {
                    storageRepository.prepareApk(item)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    showBanner(
                        AppStrings.get(R.string.banner_prepare_fail, e.message ?: item.name),
                        BannerTone.ERROR,
                    )
                    return@launch
                }
                val meta = storageRepository.readApkInfo(prepared.path)
                ensureActive()
                setPreview(PreviewRequest.Apk(prepared, meta))
            }
        }
        else -> openExternalOrWarn(item.path, R.string.banner_no_app_format)
    }

    private suspend fun previewSplitPackage(item: FileItem) {
        showBanner(AppStrings.get(R.string.banner_preparing_open, item.name), BannerTone.INFO)
        try {
            storageRepository.withSplitPackage(item) { set, metadata ->
                withContext(Dispatchers.Main.immediate) {
                    setPreview(PreviewRequest.Apk(item, metadata, set.files, set.splitNames, set.obbs))
                    // closePreview / invalidatePending releases the staged files in useArchive's finally.
                    awaitCancellation()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val problem = when ((e as? SplitArchiveException)?.issue) {
                SplitIssue.INCOMPATIBLE -> R.string.installer_incompatible
                SplitIssue.UNSUPPORTED -> R.string.installer_unsupported
                SplitIssue.TOO_LARGE -> R.string.installer_too_large
                SplitIssue.SPACE -> R.string.installer_space
                SplitIssue.OBB -> R.string.installer_obb_invalid
                else -> R.string.installer_invalid
            }
            setPreview(PreviewRequest.Apk(item, null, problemRes = problem))
        }
    }

    private suspend fun stageFileLocally(
        item: FileItem,
        cfg: SmbConnectionConfig?,
        refresh: Boolean = false,
    ): FileItem {
        val cache = storageRepository.previewCache
        return when {
            item.isRemoteSmb -> {
                val active = cfg ?: error(AppStrings.get(R.string.banner_remote_expired))
                val rel = item.smbRelativePath ?: error(AppStrings.get(R.string.banner_remote_expired))
                val target = cache.target(
                    source = active.cacheSource,
                    path = rel,
                    name = item.name,
                    size = item.sizeBytes,
                    modified = item.lastModifiedMs,
                )
                val cached = if (refresh) null else cache.find(target, item.sizeBytes)
                val file = cached ?: cache.load(target, item.sizeBytes, refresh = refresh) {
                    remoteFiles[active.protocol].downloadToLocal(active, rel, it).getOrThrow()
                }
                item.copy(path = file.absolutePath, isRemoteSmb = false, remoteProtocol = null)
            }
            item.isRootProtected -> {
                val target = cache.target(
                    source = "root",
                    path = item.path,
                    name = item.name,
                    size = item.sizeBytes,
                    modified = item.lastModifiedMs,
                )
                val file = cache.load(target, item.sizeBytes) {
                    if (item.category == FileCategory.APK) rootRepository.stagePackage(item.path, it)
                    else it.writeBytes(rootRepository.readFileBytes(item.path).getOrThrow())
                }
                item.copy(path = file.absolutePath, isRootProtected = false)
            }
            item.isVirtualZipEntry && item.zipContainerPath != null && item.zipEntryPath != null -> {
                val extracted = previewEntry(item.zipContainerPath, item.zipEntryPath).getOrThrow()
                item.copy(path = extracted.absolutePath, isVirtualZipEntry = false, sizeBytes = extracted.length())
            }
            else -> item
        }
    }

    fun openApkAnalysis(item: FileItem) = openPreparedApk(item) { load ->
        PreviewRequest.ApkAnalysis(item) {
            runCatching {
                val prepared = load()
                prepared to storageRepository.analyzeApk(prepared.path)
            }
        }
    }

    fun openPreparedApk(item: FileItem, create: (suspend () -> FileItem) -> PreviewRequest) {
        invalidatePending()
        val cfg = if (item.isRemoteSmb) remoteFiles.configFor(item, browser.value.activeSmbConfig) else null
        setPreview(
            create {
                withContext(Dispatchers.IO) {
                    storageRepository.prepareApk(stageFileLocally(item, cfg))
                }
            },
        )
    }
}
