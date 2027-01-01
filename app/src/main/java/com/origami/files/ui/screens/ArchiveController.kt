package com.origami.files.ui.screens

import com.origami.files.R
import com.origami.files.data.BannerTone
import com.origami.files.data.FileItem
import com.origami.files.data.PreviewCache
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.TransferManager
import com.origami.files.data.TransferStatus
import com.origami.files.data.archive.ArchiveSource
import com.origami.files.data.archive.ExtractionPlan
import com.origami.files.data.archive.InPlaceEngine
import com.origami.files.data.archive.PausedExtraction
import com.origami.files.data.archive.requiresPassword
import com.origami.files.data.catchingUnlessCancelled
import com.origami.files.i18n.AppStrings
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ExtractionRequest(
    val sources: List<ArchiveSource>,
    val offerInPlace: Boolean,
    val paused: PausedExtraction? = null,
    val destination: File? = paused?.output ?: sources.singleOrNull()?.nextDestination(),
    val requiresPassword: Boolean = false,
) {
    val allowDeleteAfter = sources.all { it.format != null && !it.split }
}

internal enum class ExtractionMode { KEEP, DELETE_AFTER, IN_PLACE }

internal class ArchiveController(
    private val scope: CoroutineScope,
    private val cache: PreviewCache,
    private val transfers: TransferManager,
    private val engine: InPlaceEngine?,
    private val onBanner: (String, BannerTone) -> Unit,
    private val onStart: (Set<String>) -> Unit,
    private val onRemoved: (List<String>) -> Unit,
) {
    private val mutablePrompt = MutableStateFlow<ExtractionRequest?>(null)
    val prompt = mutablePrompt.asStateFlow()
    private var loading: Job? = null

    init {
        refreshPaused()
    }

    private fun refreshPaused() {
        val engine = engine ?: return
        scope.launch {
            catchingUnlessCancelled { withContext(Dispatchers.IO) { engine.paused() } }
                .onSuccess(transfers::showPausedExtractions)
                .onFailure { warn(it) }
        }
    }

    private fun warn(error: Throwable) {
        onBanner(error.message ?: AppStrings.get(R.string.common_unknown_error), BannerTone.WARNING)
    }

    private fun busy(paths: Set<String>) = transfers.tasks.value.any { it.active && it.archivePath in paths }

    fun interceptOpen(item: FileItem): Boolean {
        if (engine == null || !item.canExtractHere) return false
        if (transfers.tasks.value.any { it.active && it.inPlace && it.archivePath == item.path }) {
            onBanner(AppStrings.get(R.string.archive_busy), BannerTone.INFO)
            return true
        }
        if (transfers.tasks.value.none { it.status == TransferStatus.PAUSED && it.archivePath == item.path }) {
            return false
        }
        request(item.path)
        return true
    }

    fun request(items: List<FileItem>) {
        if (items.isEmpty()) return
        if (items.any { !it.canExtractHere }) {
            onBanner(AppStrings.get(R.string.banner_download_zip_first), BannerTone.WARNING)
            return
        }
        prepare(items.associateBy { it.path })
    }

    fun request(path: String) = prepare(mapOf(path to null))

    private fun prepare(items: Map<String, FileItem?>) {
        if (busy(items.keys)) {
            onBanner(AppStrings.get(R.string.archive_busy), BannerTone.INFO)
            return
        }
        loading?.cancel()
        loading = scope.launch {
            catchingUnlessCancelled {
                withContext(Dispatchers.IO) {
                    // A multi-selection can contain every part of the same archive.
                    // Capture that directory and its volume identities only once.
                    val selected = LinkedHashMap<File, ArchiveSource>()
                    val byVolume = mutableMapOf<File, ArchiveSource>()
                    for ((path, item) in items) {
                        check(!SmbPathUtils.isRemoteUri(path)) { AppStrings.get(R.string.banner_download_zip_first) }
                        val file = File(path)
                        check(!cache.contains(file) && !cache.contains(file.canonicalFile)) {
                            AppStrings.get(R.string.banner_download_zip_first)
                        }
                        val source = byVolume[file.absoluteFile] ?: ArchiveSource.capture(file).also { set ->
                            set.volumes.forEach { byVolume[it.file] = set }
                        }
                        if (item != null) {
                            check(file.name == item.name && file.length() == item.sizeBytes &&
                                (item.lastModifiedMs <= 0 || file.lastModified() / 1000 == item.lastModifiedMs / 1000)
                            ) { AppStrings.get(R.string.err_source_changed, file.name) }
                        }
                        selected[source.file] = source
                    }
                    val unique = selected.values.toList()
                    val interrupted = engine?.paused()?.firstOrNull { it.file.path in items }
                    check(interrupted == null || unique.size == 1) { AppStrings.get(R.string.archive_resume_first) }
                    val single = unique.singleOrNull()
                    ExtractionRequest(
                        sources = unique,
                        offerInPlace = single != null && engine?.supports(single) == true,
                        paused = interrupted,
                        requiresPassword = interrupted == null && single?.requiresPassword { ensureActive() } == true,
                    )
                }
            }.onSuccess { request ->
                if (busy(items.keys + request.sources.map { it.file.path })) {
                    onBanner(AppStrings.get(R.string.archive_busy), BannerTone.INFO)
                } else if (request.sources.size == 1 && request.sources.single().format == null) {
                    // Explicit ZIP view of an APK/IPA. It never offers removal of the package.
                    transfers.extract(request.sources.single())
                } else {
                    mutablePrompt.value = request
                }
            }.onFailure { warn(it) }
        }
    }

    fun dismiss() {
        loading?.cancel()
        mutablePrompt.value = null
    }

    suspend fun plan(request: ExtractionRequest, password: String) = withContext(Dispatchers.IO) {
        check(request.offerInPlace)
        checkNotNull(engine).plan(request.sources.single(), password, request.paused)
    }

    fun start(request: ExtractionRequest, mode: ExtractionMode, plan: ExtractionPlan?, password: String) {
        if (mode != ExtractionMode.IN_PLACE && request.requiresPassword && password.isEmpty()) return
        if (mode == ExtractionMode.IN_PLACE && (!request.offerInPlace || engine == null)) return
        if (!mutablePrompt.compareAndSet(request, null)) return
        val paths = request.sources.mapTo(mutableSetOf()) { it.file.path }
        if (busy(paths)) {
            onBanner(AppStrings.get(R.string.archive_busy), BannerTone.INFO)
            return
        }
        if (request.paused != null && mode != ExtractionMode.IN_PLACE) return
        if (mode == ExtractionMode.DELETE_AFTER && !request.allowDeleteAfter) return
        if (mode == ExtractionMode.IN_PLACE) {
            if (plan == null || !plan.fits || plan.source != request.sources.single()) return
            onStart(paths)
            transfers.extractInPlace(checkNotNull(engine), plan, password, onRemoved, ::refreshPaused)
        } else {
            onStart(if (mode == ExtractionMode.KEEP) emptySet() else paths)
            request.sources.forEach { source ->
                transfers.extract(source, mode == ExtractionMode.DELETE_AFTER, password.ifEmpty { null }, onRemoved)
            }
        }
    }

    fun restore(request: ExtractionRequest, password: String) {
        val engine = engine ?: return
        val run = request.paused ?: return
        if (!mutablePrompt.compareAndSet(request, null)) return
        val source = request.sources.single()
        transfers.restoreArchive(source, { engine.restore(source, run, password) }, ::refreshPaused)
    }
}
