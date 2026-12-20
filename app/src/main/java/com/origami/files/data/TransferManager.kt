package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

class TransferManager(
    private val storageRepository: StorageRepository,
    private val scope: CoroutineScope,
    private val onBanner: (String, BannerTone) -> Unit,
    private val onCompleted: () -> Unit,
) {
    private val _tasks = MutableStateFlow<List<TransferTask>>(emptyList())
    val tasks: StateFlow<List<TransferTask>> = _tasks.asStateFlow()

    private val jobs = ConcurrentHashMap<String, Job>()

    private class ProgressThrottler(private val intervalMs: Long = 100L) {
        private var lastEmitMs = 0L
        fun shouldEmit(processed: Long, total: Long): Boolean {
            val now = System.currentTimeMillis()
            if (processed >= total || now - lastEmitMs >= intervalMs) {
                lastEmitMs = now
                return true
            }
            return false
        }
    }

    private fun launchTracked(id: String, block: suspend () -> Unit) {
        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            block()
        }
        jobs[id] = job
        job.start()
    }

    fun copyOrMove(
        paths: List<String>,
        destinationDir: String,
        isMove: Boolean,
    ) {
        if (paths.isEmpty()) return
        val id = UUID.randomUUID().toString()
        val firstName = File(paths.first()).name
        val title = if (paths.size == 1) firstName else "$firstName 等 ${paths.size} 项"
        val type = if (isMove) TransferType.MOVE else TransferType.COPY
        val total = storageRepository.calculateTotalSize(paths).coerceAtLeast(1L)

        addTask(
            TransferTask(
                id = id,
                title = title,
                type = type,
                category = FileCategory.fromFileName(firstName, File(paths.first()).isDirectory),
                totalBytes = total,
            ),
        )

        launchTracked(id) {
            val startMs = System.currentTimeMillis()
            val throttler = ProgressThrottler()
            var processed = 0L
            runCatching {
                val destParent = File(destinationDir)
                for (srcPath in paths) {
                    if (!isActiveJob(id)) break
                    val src = File(srcPath)
                    if (!src.exists()) continue
                    val target = storageRepository.uniqueTarget(destParent, src.name)
                    if (isMove && src.renameTo(target)) {
                        processed += storageRepository.calculateTotalSize(listOf(target.absolutePath))
                        updateProgress(id, processed, startMs)
                    } else {
                        storageRepository.copyFileRecursive(
                            src = src,
                            dest = target,
                            onBytes = { delta ->
                                processed += delta
                                if (throttler.shouldEmit(processed, total)) {
                                    updateProgress(id, processed, startMs)
                                }
                            },
                            isCancelled = { !isActiveJob(id) },
                        )
                        if (isMove && isActiveJob(id)) {
                            src.deleteRecursively()
                        }
                    }
                }
            }.onSuccess {
                if (isActiveJob(id)) {
                    finishTask(id, TransferStatus.COMPLETED, maxOf(processed, total))
                    onBanner("${type.label}完成：$title", BannerTone.SUCCESS)
                    onCompleted()
                }
            }.onFailure { err ->
                if (isActiveJob(id)) {
                    finishTask(id, TransferStatus.FAILED, processed, err.message)
                    onBanner("${type.label}失败：${err.message ?: "未知错误"}", BannerTone.ERROR)
                }
            }
        }
    }

    fun compress(paths: List<String>, outputZipPath: String) {
        if (paths.isEmpty()) return
        val id = UUID.randomUUID().toString()
        val zipFile = File(outputZipPath)
        val total = storageRepository.calculateTotalSize(paths).coerceAtLeast(1L)

        addTask(
            TransferTask(
                id = id,
                title = zipFile.name,
                type = TransferType.COMPRESS,
                category = FileCategory.ARCHIVE,
                totalBytes = total,
            ),
        )

        launchTracked(id) {
            val startMs = System.currentTimeMillis()
            val throttler = ProgressThrottler()
            var processed = 0L
            runCatching {
                storageRepository.compressPathsToZip(
                    paths = paths,
                    outputZip = zipFile,
                    onBytes = { delta ->
                        processed += delta
                        if (throttler.shouldEmit(processed, total)) {
                            updateProgress(id, processed, startMs)
                        }
                    },
                    isCancelled = { !isActiveJob(id) },
                )
            }.onSuccess {
                if (isActiveJob(id)) {
                    finishTask(id, TransferStatus.COMPLETED, maxOf(processed, total))
                    onBanner("已创建压缩包：${zipFile.name}", BannerTone.SUCCESS)
                    onCompleted()
                }
            }.onFailure { err ->
                if (isActiveJob(id)) {
                    finishTask(id, TransferStatus.FAILED, processed, err.message)
                    onBanner("压缩失败：${err.message ?: "未知错误"}", BannerTone.ERROR)
                }
            }
        }
    }

    fun extract(zipPath: String, destinationDir: String) {
        val id = UUID.randomUUID().toString()
        val zipFile = File(zipPath)
        val uncompressedTotal = runCatching {
            ZipFile(zipFile).use { zf ->
                var sum = 0L
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val s = entries.nextElement().size
                    if (s > 0L) sum += s
                }
                sum
            }
        }.getOrDefault(0L)
        val total = uncompressedTotal.takeIf { it > 0L } ?: zipFile.length().coerceAtLeast(1L)

        addTask(
            TransferTask(
                id = id,
                title = zipFile.name,
                type = TransferType.EXTRACT,
                category = FileCategory.ARCHIVE,
                totalBytes = total,
            ),
        )

        launchTracked(id) {
            val startMs = System.currentTimeMillis()
            val throttler = ProgressThrottler()
            var processed = 0L
            runCatching {
                storageRepository.extractZipArchive(
                    zipFile = zipFile,
                    destDir = File(destinationDir),
                    onBytes = { delta ->
                        processed += delta
                        if (throttler.shouldEmit(processed, total)) {
                            updateProgress(id, processed, startMs)
                        }
                    },
                    isCancelled = { !isActiveJob(id) },
                )
            }.onSuccess {
                if (isActiveJob(id)) {
                    finishTask(id, TransferStatus.COMPLETED, maxOf(processed, total))
                    onBanner("解压完成：${zipFile.name}", BannerTone.SUCCESS)
                    onCompleted()
                }
            }.onFailure { err ->
                if (isActiveJob(id)) {
                    finishTask(id, TransferStatus.FAILED, processed, err.message)
                    onBanner("解压失败：${err.message ?: "未知错误"}", BannerTone.ERROR)
                }
            }
        }
    }

    fun downloadRemote(
        title: String,
        category: FileCategory,
        totalBytes: Long,
        destFile: File,
        silentBanner: Boolean = false,
        onSuccessFile: ((File) -> Unit)? = null,
        runner: suspend (onBytes: (Long) -> Unit, isCancelled: () -> Boolean) -> Result<File>,
    ) {
        val id = UUID.randomUUID().toString()
        val total = totalBytes.coerceAtLeast(1L)

        addTask(
            TransferTask(
                id = id,
                title = title,
                type = TransferType.DOWNLOAD,
                category = category,
                totalBytes = total,
            ),
        )

        launchTracked(id) {
            val startMs = System.currentTimeMillis()
            val throttler = ProgressThrottler()
            var processed = 0L
            val result = runner(
                { delta ->
                    processed += delta
                    if (throttler.shouldEmit(processed, total)) {
                        updateProgress(id, processed, startMs)
                    }
                },
                { !isActiveJob(id) },
            )
            if (!isActiveJob(id)) {
                runCatching { if (destFile.exists()) destFile.delete() }
                return@launchTracked
            }
            result.onSuccess { file ->
                finishTask(id, TransferStatus.COMPLETED, maxOf(processed, file.length()))
                if (!silentBanner) {
                    onBanner("已下载到 Download/Origami Files/${file.name}", BannerTone.SUCCESS)
                }
                onCompleted()
                if (onSuccessFile != null) {
                    kotlinx.coroutines.withContext(Dispatchers.Main) {
                        onSuccessFile(file)
                    }
                }
            }.onFailure { err ->
                runCatching { if (destFile.exists()) destFile.delete() }
                finishTask(id, TransferStatus.FAILED, processed, err.message)
                onBanner("下载失败：${err.message ?: "未知错误"}", BannerTone.ERROR)
            }
        }
    }

    fun cancelTask(id: String) {
        jobs.remove(id)?.cancel()
        _tasks.update { list ->
            list.map { if (it.id == id && it.status == TransferStatus.RUNNING) it.copy(status = TransferStatus.CANCELLED) else it }
        }
    }

    fun clearFinished() {
        _tasks.update { list -> list.filter { it.status == TransferStatus.RUNNING } }
    }

    private fun isActiveJob(id: String): Boolean = jobs[id]?.isActive == true

    private fun addTask(task: TransferTask) {
        _tasks.update { listOf(task) + it }
    }

    private fun updateProgress(id: String, processed: Long, startMs: Long) {
        val elapsedSec = ((System.currentTimeMillis() - startMs) / 1000.0).coerceAtLeast(0.25)
        val speed = (processed / elapsedSec).toLong()
        _tasks.update { list ->
            list.map {
                if (it.id == id) {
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
        jobs.remove(id)
        _tasks.update { list ->
            list.map {
                if (it.id == id) {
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
