package com.origami.files.data

import com.origami.files.R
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
    )

    private class Progress(
        val checkpoint: () -> Unit,
        val total: (Long) -> Unit,
        val bytes: (Long) -> Unit,
    ) {
        val local by lazy { LocalTransfers(checkpoint, total, bytes) }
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
        }
        _tasks.update { listOf(task.copy(status = TransferStatus.QUEUED)) + it }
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
                            totalBytes = maxOf(it.totalBytes, processed),
                            speedBytesPerSec = speed,
                        )
                    }
                }
            },
        )
        try {
            val message = block(tracker)
            ctx.ensureActive()
            finishTask(id, TransferStatus.COMPLETED, processed)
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
            tracker.local.copyOrMove(paths, File(destinationDir), isMove)
            AppStrings.get(R.string.transfer_done_banner, type.label, title)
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
            RemoteTransfers(
                source = source,
                target = target,
                checkpoint = progress.checkpoint,
                onTotal = progress.total,
                onBytes = progress.bytes,
                openDocument = openDocument,
            ).paste(items, destination, move)
            AppStrings.get(R.string.transfer_done_banner, type.label, title)
        }
    }

    fun compress(paths: List<String>, outputZipPath: String) {
        if (paths.isEmpty()) return
        val target = File(outputZipPath)
        val task = TransferTask(
            id = UUID.randomUUID().toString(),
            title = target.name,
            type = TransferType.COMPRESS,
            category = FileCategory.ARCHIVE,
        )
        launchTracked(task, { setOfNotNull(target.parent) }) {
            AppStrings.get(R.string.transfer_compressed_banner, it.local.compress(paths, target).name)
        }
    }

    fun extract(zipPath: String, destinationDir: String) {
        val zip = File(zipPath)
        val task = TransferTask(
            id = UUID.randomUUID().toString(),
            title = zip.name,
            type = TransferType.EXTRACT,
            category = FileCategory.ARCHIVE,
        )
        launchTracked(task, { setOfNotNull(File(destinationDir).parent) }) {
            AppStrings.get(
                R.string.transfer_extracted_banner,
                it.local.extract(zip, File(destinationDir)).name,
            )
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
        val task = TransferTask(
            id = UUID.randomUUID().toString(),
            title = title,
            type = TransferType.DOWNLOAD,
            category = category,
            totalBytes = totalBytes,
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
            if (silentBanner) null else AppStrings.get(R.string.transfer_downloaded_banner, file.name)
        }
    }

    fun downloadRemoteFolder(
        title: String,
        destDir: File,
        runner: suspend (File, (Long) -> Unit, (Long) -> Unit, () -> Boolean) -> Int,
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

    private fun markCancelled(id: String) =
        updateTask(id, activeOnly = true) { it.copy(status = TransferStatus.CANCELLED) }

    fun clearFinished() = _tasks.update { list -> list.filter { it.active } }

    private fun isActiveJob(id: String): Boolean = jobs[id]?.isActive == true

    private fun finishTask(
        id: String,
        status: TransferStatus,
        processed: Long,
        error: String? = null,
    ) = updateTask(id, activeOnly = true) {
        val total = maxOf(it.totalBytes, processed)
        it.copy(
            status = status,
            bytesProcessed = if (status == TransferStatus.COMPLETED) total else processed,
            totalBytes = total,
            errorMessage = error,
        )
    }
}
