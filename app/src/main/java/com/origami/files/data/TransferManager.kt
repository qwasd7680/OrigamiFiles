package com.origami.files.data

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.theme.FileCategory
import java.io.File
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class TransferManager(
    private val scope: CoroutineScope,
    private val onBanner: (String, BannerTone) -> Unit,
    private val onCompleted: (Set<String>) -> Unit,
    private val onPartialChange: (Set<String>) -> Unit = {},
) {
    private val _tasks = MutableStateFlow<List<TransferTask>>(emptyList())
    val tasks: StateFlow<List<TransferTask>> = _tasks.asStateFlow()

    // Serialize local mutations. Network downloads have independent, bounded capacity.
    private val localSlot = Semaphore(1)
    private val downloads = Semaphore(2)
    private val jobs = ConcurrentHashMap<String, Job>()

    private class ProgressThrottler(private val intervalMs: Long = 100L) {
        private var lastEmitMs: Long? = null
        fun shouldEmit(processed: Long, total: Long): Boolean {
            val now = (System.nanoTime() / 1_000_000L)
            if ((total > 0 && processed >= total) || lastEmitMs?.let { now - it >= intervalMs } != false) {
                lastEmitMs = now
                return true
            }
            return false
        }
    }

    private class Progress(
        val checkpoint: () -> Unit,
        val total: (Long) -> Unit,
        val bytes: (Long) -> Unit,
    ) {
        val local by lazy { LocalTransfers(checkpoint, total, bytes) }
    }

    private fun launchTracked(task: TransferTask, affected: () -> Set<String>, block: suspend (Progress) -> String?) {
        val id = task.id
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val slots = if (task.type == TransferType.DOWNLOAD) downloads else localSlot
            slots.withPermit {
                currentCoroutineContext().ensureActive()
                _tasks.update { list ->
                    list.map { if (it.id == id && it.active) it.copy(status = TransferStatus.RUNNING) else it }
                }
                withContext(Dispatchers.IO) { execute(task, affected, block) }
            }
        }
        jobs[id] = job
        job.invokeOnCompletion { cause ->
            jobs.remove(id, job)
            if (cause is CancellationException) markCancelled(id)
        }
        addTask(task.copy(status = TransferStatus.QUEUED))
        job.start()
    }

    private suspend fun execute(
        task: TransferTask,
        affected: () -> Set<String>,
        block: suspend (Progress) -> String?,
    ) {
        val id = task.id
        val context = currentCoroutineContext()
        val throttler = ProgressThrottler()
        var total = task.totalBytes
        var processed = 0L
        val startMs = System.nanoTime() / 1_000_000L
        val progress: (Long) -> Unit = { delta ->
            context.ensureActive()
            processed += delta
            if (throttler.shouldEmit(processed, total)) updateProgress(id, processed, startMs)
        }
        val tracker = Progress({ context.ensureActive() }, { size ->
            total = size
            _tasks.update { list -> list.map { if (it.id == id) it.copy(totalBytes = size) else it } }
        }, progress)
        try {
            val message = block(tracker)
            context.ensureActive()
            finishTask(id, TransferStatus.COMPLETED, processed)
            if (message != null) onBanner(message, BannerTone.SUCCESS)
            onCompleted(affected())
        } catch (cancelled: CancellationException) {
            finishTask(id, TransferStatus.CANCELLED, processed)
            if (task.type in setOf(TransferType.MOVE, TransferType.COPY, TransferType.UPLOAD, TransferType.DOWNLOAD)) onPartialChange(affected())
            throw cancelled
        } catch (err: Exception) {
            context.ensureActive()
            finishTask(id, TransferStatus.FAILED, processed, err.message)
            if (task.type in setOf(TransferType.MOVE, TransferType.COPY, TransferType.UPLOAD, TransferType.DOWNLOAD)) onPartialChange(affected())
            onBanner(AppStrings.get(R.string.transfer_failed_banner, task.type.label, err.message ?: AppStrings.get(R.string.common_unknown_error)), BannerTone.ERROR)
        }
    }

    fun copyOrMove(paths: List<String>, destinationDir: String, isMove: Boolean) {
        if (paths.isEmpty()) return
        val firstName = File(paths.first()).name
        val title = if (paths.size == 1) firstName else AppStrings.get(R.string.transfer_title_multi, firstName, paths.size - 1)
        val type = if (isMove) TransferType.MOVE else TransferType.COPY
        val task = TransferTask(UUID.randomUUID().toString(), title, type, FileCategory.fromFileName(firstName, false))
        launchTracked(task, {
            if (isMove) paths.mapNotNullTo(mutableSetOf(destinationDir)) { File(it).parent } else setOf(destinationDir)
        }) { tracker ->
            val directory = File(paths.first()).isDirectory
            if (directory) _tasks.update { list -> list.map { if (it.id == task.id) it.copy(category = FileCategory.FOLDER) else it } }
            tracker.local.copyOrMove(paths, File(destinationDir), isMove)
            AppStrings.get(R.string.transfer_done_banner, type.label, title)
        }
    }

    internal fun pasteRemote(
        clipboard: ClipboardState,
        source: RemoteEndpoint?,
        target: RemoteEndpoint?,
        destination: String,
        openDocument: ((FileItem) -> java.io.InputStream)? = null,
    ) {
        val items = clipboard.items
        val first = items.first()
        val title = if (items.size == 1) first.name else AppStrings.get(R.string.transfer_title_multi, first.name, items.size - 1)
        val move = clipboard.mode == ClipboardMode.MOVE
        val type = when {
            move -> TransferType.MOVE
            source == null -> TransferType.UPLOAD
            target == null -> TransferType.DOWNLOAD
            else -> TransferType.COPY
        }
        val task = TransferTask(UUID.randomUUID().toString(), title, type, first.category)
        val affected = buildSet {
            add(target?.uri(destination) ?: destination)
            if (move) for (item in items) {
                if (source == null) File(item.path).parent?.let(::add)
                else add(source.uri(SmbPathUtils.parentPath(requireNotNull(item.smbRelativePath))))
            }
        }
        launchTracked(task, { affected }) { progress ->
            RemoteTransfers(source, target, progress.checkpoint, progress.total, progress.bytes, openDocument)
                .paste(items, destination, move)
            AppStrings.get(R.string.transfer_done_banner, type.label, title)
        }
    }

    fun compress(paths: List<String>, outputZipPath: String) {
        if (paths.isEmpty()) return
        val target = File(outputZipPath)
        val task = TransferTask(UUID.randomUUID().toString(), target.name, TransferType.COMPRESS, FileCategory.ARCHIVE)
        launchTracked(task, { setOfNotNull(target.parent) }) { tracker ->
            AppStrings.get(R.string.transfer_compressed_banner, tracker.local.compress(paths, target).name)
        }
    }

    fun extract(zipPath: String, destinationDir: String) {
        val zip = File(zipPath)
        val task = TransferTask(UUID.randomUUID().toString(), zip.name, TransferType.EXTRACT, FileCategory.ARCHIVE)
        launchTracked(task, { setOfNotNull(File(destinationDir).parent) }) { tracker ->
            AppStrings.get(R.string.transfer_extracted_banner, tracker.local.extract(zip, File(destinationDir)).name)
        }
    }

    fun downloadRemote(
        title: String,
        category: FileCategory,
        totalBytes: Long,
        destFile: File,
        silentBanner: Boolean = false,
        onSuccessFile: ((File) -> Unit)? = null,
        cache: PreviewCache? = null,
        runner: suspend (File, (Long) -> Unit, () -> Boolean) -> Result<File>,
    ) {
        val task = TransferTask(UUID.randomUUID().toString(), title, TransferType.DOWNLOAD, category, totalBytes = totalBytes)
        launchTracked(task, { if (silentBanner) emptySet() else setOfNotNull(destFile.parent) }) { tracker ->
            val file = if (cache != null) {
                cache.load(destFile, totalBytes) { temp ->
                    runner(temp, tracker.bytes) { !isActiveJob(task.id) }.getOrThrow()
                }
            } else StagedOutput(destFile).use { stage ->
                runner(stage.file, tracker.bytes) { !isActiveJob(task.id) }.getOrThrow()
                currentCoroutineContext().ensureActive()
                check(totalBytes <= 0 || stage.file.length() == totalBytes) { AppStrings.get(R.string.err_file_size_mismatch) }
                stage.publish()
            }
            if (onSuccessFile != null) withContext(Dispatchers.Main) { onSuccessFile(file) }
            if (silentBanner) null else AppStrings.get(R.string.transfer_downloaded_banner, file.name)
        }
    }

    fun downloadRemoteFolder(
        title: String,
        destDir: File,
        runner: suspend (
            destDir: File,
            onTotalBytes: (Long) -> Unit,
            onBytes: (Long) -> Unit,
            isCancelled: () -> Boolean,
        ) -> Int,
    ) {
        val task = TransferTask(
            id = UUID.randomUUID().toString(),
            title = title,
            type = TransferType.DOWNLOAD,
            category = FileCategory.FOLDER,
            totalBytes = 0L,
        )
        launchTracked(task, { setOfNotNull(destDir.parent) }) { tracker ->
            val count = runner(destDir, tracker.total, tracker.bytes) { !isActiveJob(task.id) }
            if (count == 0) {
                AppStrings.get(R.string.transfer_downloaded_empty_folder, destDir.name)
            } else {
                AppStrings.get(R.string.transfer_downloaded_folder, title, count, destDir.name)
            }
        }
    }

    fun cancelTask(id: String) {
        jobs[id]?.cancel()
        markCancelled(id)
    }

    private fun markCancelled(id: String) {
        _tasks.update { list ->
            list.map { if (it.id == id && it.active) it.copy(status = TransferStatus.CANCELLED) else it }
        }
    }

    fun clearFinished() {
        _tasks.update { list -> list.filter { it.active } }
    }

    private fun isActiveJob(id: String): Boolean = jobs[id]?.isActive == true

    private fun addTask(task: TransferTask) {
        _tasks.update { listOf(task) + it }
    }

    private fun updateProgress(id: String, processed: Long, startMs: Long) {
        val elapsedSec = (((System.nanoTime() / 1_000_000L) - startMs) / 1000.0).coerceAtLeast(0.25)
        val speed = (processed / elapsedSec).toLong()
        _tasks.update { list ->
            list.map {
                if (it.id == id && it.active) {
                    it.copy(
                        bytesProcessed = processed,
                        totalBytes = maxOf(it.totalBytes, processed),
                        speedBytesPerSec = speed,
                    )
                } else it
            }
        }
    }

    private fun finishTask(id: String, status: TransferStatus, processed: Long, error: String? = null) {
        _tasks.update { list ->
            list.map {
                if (it.id == id && it.active) {
                    val finalTotal = maxOf(it.totalBytes, processed)
                    it.copy(
                        status = status,
                        bytesProcessed = if (status == TransferStatus.COMPLETED) finalTotal else processed,
                        totalBytes = finalTotal,
                        errorMessage = error,
                    )
                } else it
            }
        }
    }
}
