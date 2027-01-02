package com.origami.files.data

import com.origami.files.R
import com.origami.files.data.archive.ArchiveSource
import com.origami.files.data.archive.ExtractionPlan
import com.origami.files.data.archive.ExtractionProgress
import com.origami.files.data.archive.InPlaceEngine
import com.origami.files.data.archive.PausedExtraction
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.theme.FileCategory
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class TransferManager(
    private val scope: CoroutineScope,
    private val onBanner: (String, BannerTone) -> Unit,
    private val onCompleted: (Set<String>) -> Unit,
    private val onPartialChange: (Set<String>) -> Unit = {},
) {
    private val _tasks = MutableStateFlow<List<TransferTask>>(emptyList())
    val tasks: StateFlow<List<TransferTask>> = _tasks.asStateFlow()
    private val localSlot = Semaphore(1)
    private val downloads = Semaphore(2)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val mutatingTypes = setOf(
        TransferType.MOVE,
        TransferType.COPY,
        TransferType.UPLOAD,
        TransferType.DOWNLOAD,
        TransferType.EXTRACT,
    )

    private class Progress(
        val checkpoint: () -> Unit,
        val total: (Long) -> Unit,
        val bytes: (Long) -> Unit,
        val snapshot: (ExtractionProgress) -> Unit,
    ) {
        val local by lazy { LocalTransfers(checkpoint, total, bytes) }
        var savedDownload: SavedDownload? = null
    }

    private fun updateTask(
        id: String,
        activeOnly: Boolean = false,
        transform: (TransferTask) -> TransferTask,
    ) {
        _tasks.update { list ->
            list.map { if (it.id == id && (!activeOnly || it.active)) transform(it) else it }
        }
    }

    private fun launchTracked(
        task: TransferTask,
        affected: () -> Set<String>,
        onSettled: () -> Unit = {},
        block: suspend (Progress) -> String?,
    ) {
        val id = task.id
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val semaphore = if (task.type == TransferType.DOWNLOAD) downloads else localSlot
            semaphore.withPermit {
                currentCoroutineContext().ensureActive()
                updateTask(id, activeOnly = true) { it.copy(status = TransferStatus.RUNNING) }
                withContext(Dispatchers.IO) { execute(task, affected, block) }
            }
        }
        jobs[id] = job
        job.invokeOnCompletion { cause ->
            jobs.remove(id, job)
            if (cause is CancellationException) markCancelled(id)
            onSettled()
        }
        _tasks.update { current ->
            val queued = task.copy(status = TransferStatus.QUEUED)
            listOf(queued) + if (task.archivePath == null) current else current.filterNot {
                it.status == TransferStatus.PAUSED && it.archivePath == task.archivePath
            }
        }
        job.start()
    }

    private suspend fun execute(
        task: TransferTask,
        affected: () -> Set<String>,
        block: suspend (Progress) -> String?,
    ) {
        val id = task.id
        val ctx = currentCoroutineContext()
        var total = task.totalBytes
        var processed = 0L
        var resumedBytes: Long? = null
        var lastEmitMs: Long? = null
        val startMs = System.nanoTime() / 1_000_000L
        val tracker = Progress(
            checkpoint = { ctx.ensureActive() },
            total = { size ->
                total = size
                updateTask(id) { it.copy(totalBytes = size) }
            },
            bytes = { delta ->
                ctx.ensureActive()
                processed += delta
                val now = System.nanoTime() / 1_000_000L
                val isDone = total > 0 && processed >= total
                val throttled = lastEmitMs?.let { now - it >= 100L } != false
                if (isDone || throttled) {
                    lastEmitMs = now
                    val elapsedSec = ((now - startMs) / 1000.0).coerceAtLeast(0.25)
                    val speed = (processed / elapsedSec).toLong()
                    updateTask(id, activeOnly = true) {
                        it.copy(
                            bytesProcessed = processed,
                            totalBytes = if (task.type == TransferType.EXTRACT && total <= 0) 0 else maxOf(it.totalBytes, processed),
                            speedBytesPerSec = speed,
                        )
                    }
                }
            },
            snapshot = { value ->
                val start = resumedBytes ?: value.bytes.also { resumedBytes = it }
                processed = value.bytes
                val elapsed = (System.nanoTime() / 1_000_000L - startMs).coerceAtLeast(250L)
                updateTask(id, activeOnly = true) {
                    it.copy(
                        bytesProcessed = value.bytes,
                        totalBytes = value.total,
                        bytesFreed = value.freed,
                        speedBytesPerSec = (value.bytes - start).coerceAtLeast(0L) * 1000L / elapsed,
                    )
                }
            },
        )
        try {
            val message = block(tracker)
            // A pause can race the final journal commit. Once the engine reports
            // Finished, its output is complete and its source may already be gone.
            if (!task.inPlace) ctx.ensureActive()
            // Publish the local result with COMPLETED, even if the entire transfer
            // happened between two UI frames. Failed and cancelled jobs have no action.
            finishTask(id, TransferStatus.COMPLETED, processed, savedDownload = tracker.savedDownload)
            if (message != null) onBanner(message, BannerTone.SUCCESS)
            onCompleted(affected())
        } catch (cancelled: CancellationException) {
            finishTask(id, TransferStatus.CANCELLED, processed)
            if (task.type in mutatingTypes) onPartialChange(affected())
            throw cancelled
        } catch (err: Exception) {
            ctx.ensureActive()
            finishTask(id, TransferStatus.FAILED, processed, err.message)
            if (task.type in mutatingTypes) onPartialChange(affected())
            val reason = err.message ?: AppStrings.get(R.string.common_unknown_error)
            onBanner(
                AppStrings.get(R.string.transfer_failed_banner, task.type.label, reason),
                BannerTone.ERROR,
            )
        }
    }

    private fun multiTitle(first: String, count: Int) =
        if (count == 1) first else AppStrings.get(R.string.transfer_title_multi, first, count - 1)

    fun copyOrMove(paths: List<String>, destinationDir: String, isMove: Boolean) {
        if (paths.isEmpty()) return
        val destination = File(destinationDir)
        if (isMove && paths.all { File(it).parentFile == destination }) {
            onBanner(AppStrings.get(R.string.file_same_dir), BannerTone.INFO)
            return
        }
        val firstName = File(paths.first()).name
        val title = multiTitle(firstName, paths.size)
        val type = if (isMove) TransferType.MOVE else TransferType.COPY
        val task = TransferTask(
            id = UUID.randomUUID().toString(),
            title = title,
            type = type,
            category = FileCategory.fromFileName(firstName, false),
        )
        val affectedDirs = {
            if (isMove) {
                paths.mapNotNullTo(mutableSetOf(destinationDir)) { File(it).parent }
            } else {
                setOf(destinationDir)
            }
        }
        launchTracked(task, affectedDirs) { tracker ->
            if (File(paths.first()).isDirectory) updateTask(task.id) { it.copy(category = FileCategory.FOLDER) }
            val outputs = tracker.local.copyOrMove(paths, destination, isMove)
            if (outputs.isEmpty()) {
                onBanner(AppStrings.get(R.string.file_same_dir), BannerTone.INFO)
                return@launchTracked null
            }
            val single = outputs.singleOrNull()
            tracker.savedDownload = SavedDownload(
                path = (single ?: destination).absolutePath,
                isDirectory = single?.isDirectory ?: true,
                itemCount = outputs.size,
                operation = type,
                renamedCount = outputs.indices.count { outputs[it].name != File(paths[it]).name },
            )
            null
        }
    }

    internal fun pasteRemote(
        clipboard: ClipboardState,
        source: RemoteEndpoint?,
        target: RemoteEndpoint?,
        destination: String,
        openDocument: ((FileItem) -> InputStream)? = null,
    ) {
        val items = clipboard.items
        val first = items.first()
        val title = multiTitle(first.name, items.size)
        val move = clipboard.mode == ClipboardMode.MOVE
        val type = when {
            move -> TransferType.MOVE
            source == null -> TransferType.UPLOAD
            target == null -> TransferType.DOWNLOAD
            else -> TransferType.COPY
        }
        val affected = buildSet {
            add(target?.uri(destination) ?: destination)
            if (move) {
                items.forEach { item ->
                    if (source == null) {
                        File(item.path).parent?.let(::add)
                    } else {
                        add(source.uri(SmbPathUtils.parentPath(requireNotNull(item.smbRelativePath))))
                    }
                }
            }
        }
        val task = TransferTask(
            id = UUID.randomUUID().toString(),
            title = title,
            type = type,
            category = first.category,
        )
        launchTracked(task, { affected }) { progress ->
            val saved = RemoteTransfers(
                source = source,
                target = target,
                checkpoint = progress.checkpoint,
                onTotal = progress.total,
                onBytes = progress.bytes,
                openDocument = openDocument,
            ).paste(items, destination, move)
            if (type == TransferType.DOWNLOAD) {
                progress.savedDownload = SavedDownload(
                    checkNotNull(saved).absolutePath, items.size > 1 || first.isDirectory, items.size,
                )
                null
            } else AppStrings.get(R.string.transfer_done_banner, type.label, title)
        }
    }

    fun compress(paths: List<String>, outputArchivePath: String, offerShare: Boolean = false) {
        if (paths.isEmpty()) return
        val target = File(outputArchivePath)
        val task = TransferTask(
            id = UUID.randomUUID().toString(),
            title = target.name,
            type = TransferType.COMPRESS,
            category = FileCategory.ARCHIVE,
        )
        launchTracked(task, { setOfNotNull(target.parent) }) {
            val archive = it.local.compress(paths, target)
            it.savedDownload = SavedDownload(
                archive.absolutePath, isDirectory = false, operation = TransferType.COMPRESS, offerShare = offerShare,
            )
            null
        }
    }

    private fun extractionTask(file: File, inPlace: Boolean = false, id: String = UUID.randomUUID().toString()) = TransferTask(
        id = id,
        title = file.name,
        type = TransferType.EXTRACT,
        category = FileCategory.ARCHIVE,
        archivePath = file.absolutePath,
        inPlace = inPlace,
    )

    fun extract(zipPath: String, destinationDir: String) {
        val file = File(zipPath)
        val destination = File(destinationDir)
        launchTracked(extractionTask(file), { setOfNotNull(destination.parent) }) {
            AppStrings.get(R.string.transfer_extracted_banner, it.local.extract(file, destination).name)
        }
    }

    internal fun extract(
        source: ArchiveSource,
        deleteAfter: Boolean = false,
        password: String? = null,
        onRemoved: (List<String>) -> Unit = {},
    ) {
        val file = source.file
        launchTracked(extractionTask(file), { setOfNotNull(file.parent) }) { tracker ->
            val result = tracker.local.extract(source, deleteAfter, password)
            if (!deleteAfter) return@launchTracked AppStrings.get(R.string.transfer_extracted_banner, result.name)
            tracker.checkpoint()
            val removed = if (source.deleteIfUnchanged()) listOf(file.path) else emptyList()
            removalMessage(source, result, removed, onRemoved)
        }
    }

    internal fun extractInPlace(
        engine: InPlaceEngine,
        plan: ExtractionPlan,
        password: String,
        onRemoved: (List<String>) -> Unit,
        onSettled: () -> Unit,
    ) {
        val file = plan.source.file
        launchTracked(extractionTask(file, inPlace = true), { setOfNotNull(file.parent) }, onSettled) { tracker ->
            val removed = engine.extract(plan, password, tracker.snapshot)
            removalMessage(plan.source, plan.output, removed, onRemoved)
        }
    }

    internal fun restoreArchive(
        source: ArchiveSource,
        restore: () -> Unit,
        onSettled: () -> Unit,
    ) {
        val task = TransferTask(
            id = UUID.randomUUID().toString(),
            title = AppStrings.get(R.string.archive_restore) + " · " + source.file.name,
            type = TransferType.EXTRACT,
            category = FileCategory.ARCHIVE,
            archivePath = source.file.path,
        )
        launchTracked(task, { setOfNotNull(source.file.parent) }, onSettled) {
            restore()
            AppStrings.get(R.string.archive_restored)
        }
    }

    private fun removalMessage(
        source: ArchiveSource,
        output: File,
        removed: List<String>,
        onRemoved: (List<String>) -> Unit,
    ): String? {
        if (removed.isNotEmpty()) onRemoved(removed)
        if (removed.size != source.volumes.size) {
            onBanner(AppStrings.get(R.string.archive_delete_failed, output.name), BannerTone.WARNING)
            return null
        }
        return AppStrings.get(R.string.archive_deleted, output.name)
    }

    fun downloadRemote(
        title: String,
        category: FileCategory,
        totalBytes: Long,
        destFile: File,
        silentBanner: Boolean = false,
        onSuccessFile: ((File) -> Unit)? = null,
        cache: PreviewCache? = null,
        batchId: String? = null,
        runner: suspend (File, (Long) -> Unit, () -> Boolean) -> Result<File>,
    ) {
        val task = TransferTask(
            id = UUID.randomUUID().toString(),
            title = title,
            type = TransferType.DOWNLOAD,
            category = category,
            totalBytes = totalBytes,
            downloadBatchId = batchId,
        )
        val affected = { if (silentBanner) emptySet() else setOfNotNull(destFile.parent) }
        launchTracked(task, affected) { tracker ->
            val file = if (cache != null) {
                cache.load(destFile, totalBytes) { temp ->
                    runner(temp, tracker.bytes) { !isActiveJob(task.id) }.getOrThrow()
                }
            } else {
                StagedOutput(destFile).use { stage ->
                    runner(stage.file, tracker.bytes) { !isActiveJob(task.id) }.getOrThrow()
                    currentCoroutineContext().ensureActive()
                    check(totalBytes <= 0 || stage.file.length() == totalBytes) {
                        AppStrings.get(R.string.err_file_size_mismatch)
                    }
                    stage.publish()
                }
            }
            if (onSuccessFile != null) withContext(Dispatchers.Main) { onSuccessFile(file) }
            if (!silentBanner && cache == null) {
                tracker.savedDownload = SavedDownload(file.absolutePath, isDirectory = false)
            }
            null
        }
    }

    fun downloadRemoteFolder(
        title: String,
        destDir: File,
        batchId: String? = null,
        runner: suspend (File, (Long) -> Unit, (Long) -> Unit, () -> Boolean) -> Int,
    ) {
        val task = TransferTask(
            id = UUID.randomUUID().toString(),
            title = title,
            type = TransferType.DOWNLOAD,
            category = FileCategory.FOLDER,
            totalBytes = 0L,
            downloadBatchId = batchId,
        )
        launchTracked(task, { setOfNotNull(destDir.parent) }) { tracker ->
            runner(destDir, tracker.total, tracker.bytes) { !isActiveJob(task.id) }
            check(destDir.isDirectory) { AppStrings.get(R.string.err_cannot_create_dir, destDir.name) }
            tracker.savedDownload = SavedDownload(destDir.absolutePath, isDirectory = true)
            null
        }
    }

    /** Keep the saved paths in transfer history after the floating result times out. */
    internal fun dismissDownloads(ids: Set<String>) {
        _tasks.update { tasks ->
            tasks.map { task ->
                val saved = task.savedDownload
                if (task.id in ids && saved?.pending == true) task.copy(savedDownload = saved.copy(pending = false))
                else task
            }
        }
    }

    // Nearby sessions already have a live socket and a cancellation owner when the peer
    // accepts. Register that job directly instead of queueing it behind local copies.
    internal fun reportNearby(task: TransferTask, owner: Job) {
        if (task.active) jobs[task.id] = owner else jobs.remove(task.id, owner)
        _tasks.update { tasks ->
            if (tasks.none { it.id == task.id }) listOf(task) + tasks
            else tasks.map { if (it.id == task.id && it.active) task else it }
        }
    }

    fun cancelTask(id: String) {
        jobs[id]?.cancel()
        if (_tasks.value.none { it.id == id && it.inPlace && it.status == TransferStatus.RUNNING }) markCancelled(id)
    }

    private fun markCancelled(id: String) =
        updateTask(id, activeOnly = true) { it.copy(status = TransferStatus.CANCELLED) }

    // The journal survives the process. Reconcile the dashboard and transfer sheet
    // with it, preserving genuinely running tasks and removing stale pause rows.
    internal fun showPausedExtractions(runs: List<PausedExtraction>) {
        _tasks.update { current ->
            val active = current.filter { it.active }.mapNotNullTo(hashSetOf()) { it.archivePath }
            val paused = runs.filterNot { it.file.path in active }.associateBy { it.file.path }
            val rows = paused.values.map { run ->
                extractionTask(run.file, inPlace = true, id = run.id).copy(
                    status = TransferStatus.PAUSED,
                    bytesProcessed = run.done,
                    totalBytes = run.total,
                    bytesFreed = run.freed,
                    errorMessage = current.firstOrNull { it.archivePath == run.file.path }?.errorMessage,
                )
            }
            rows + current.filterNot {
                it.status == TransferStatus.PAUSED || (it.inPlace && !it.active && it.archivePath in paused)
            }
        }
    }

    fun clearFinished() = _tasks.update { list -> list.filter { it.active || it.status == TransferStatus.PAUSED } }

    private fun isActiveJob(id: String): Boolean = jobs[id]?.isActive == true

    private fun finishTask(
        id: String,
        status: TransferStatus,
        processed: Long,
        error: String? = null,
        savedDownload: SavedDownload? = null,
    ) = updateTask(id, activeOnly = true) {
        val total = maxOf(it.totalBytes, processed)
        it.copy(
            status = status,
            bytesProcessed = if (status == TransferStatus.COMPLETED) total else processed,
            totalBytes = total,
            errorMessage = error,
            title = when {
                savedDownload == null -> it.title
                savedDownload.itemCount == 1 -> File(savedDownload.path).name
                savedDownload.openParent -> AppStrings.get(
                    R.string.transfer_local_summary, savedDownload.itemCount, savedDownload.renamedCount,
                )
                else -> it.title
            },
            savedDownload = savedDownload,
        )
    }
}
