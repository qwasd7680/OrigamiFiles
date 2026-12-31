package com.origami.files.data.install

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.util.Log
import android.widget.Toast
import androidx.annotation.Keep
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.File
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class ObbTransfer(val id: UUID, val request: ObbRequest, val percent: Int, val error: Int? = null)

/** Only scheduled after a successful install. WorkManager owns the job after the preview closes. */
@Keep
internal class ObbWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    companion object {
        const val KEY = "origami.obb"
        const val FOREGROUND_THRESHOLD = 4L * 1024 * 1024
        private const val CHANNEL = "origami_obb"
        private const val NOTIFICATION = 7683
        private val lock = Mutex()
        val transfer = MutableStateFlow<ObbTransfer?>(null)

        fun enqueue(context: Context, request: ObbRequest): androidx.work.Operation {
            val work = OneTimeWorkRequestBuilder<ObbWorker>()
                .setInputData(workDataOf(KEY to request.encode()))
                .build()
            return WorkManager.getInstance(context).enqueueUniqueWork(
                "obb-${request.packageName}", ExistingWorkPolicy.REPLACE, work,
            )
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val request = ObbRequest.decode(inputData.getByteArray(KEY) ?: return@withContext Result.failure())
        lock.withLock {
            val initial = ObbTransfer(id, request, 0)
            transfer.value = initial
            try {
                verifyInstalled(request)
                val total = request.parts.sumOf { it.size }
                val storage = Environment.getExternalStorageDirectory()
                if (total > StatFs(storage.path).availableBytes) throw SplitArchiveException(SplitIssue.SPACE)
                if (total >= FOREGROUND_THRESHOLD) {
                    try {
                        setForeground(notification(request.packageName))
                    } catch (e: IllegalStateException) {
                        // Android may disallow foreground promotion if confirmation ended in the background.
                        Log.w("OrigamiInstall", "Continuing as scheduled work", e)
                    }
                }
                extract(request, storage) { written ->
                    val percent = (written * 100 / total).toInt()
                    if (percent != transfer.value?.percent) transfer.value = initial.copy(percent = percent)
                }
                transfer.value = null
                toast(R.string.installer_obb_success)
                Result.success()
            } catch (e: CancellationException) {
                transfer.value = null
                throw e
            } catch (e: Exception) {
                Log.w("OrigamiInstall", "OBB extraction failed for ${request.packageName}", e)
                val error = when ((e as? SplitArchiveException)?.issue) {
                    SplitIssue.SPACE -> R.string.installer_obb_space
                    SplitIssue.OBB, SplitIssue.INVALID -> R.string.installer_obb_changed
                    else -> R.string.installer_obb_failed
                }
                transfer.value = initial.copy(error = error)
                toast(error)
                Result.failure()
            }
        }
    }

    private fun verifyInstalled(request: ObbRequest) {
        ObbArchive.validate(request.packageName, request.parts)
        @Suppress("DEPRECATION")
        val installed = applicationContext.packageManager.getPackageInfo(
            request.packageName, PackageManager.GET_SIGNING_CERTIFICATES,
        )
        val signer = ObbArchive.signer(installed.signingInfo?.apkContentsSigners.orEmpty().map { it.toByteArray() })
        if (installed.longVersionCode != request.version || signer != request.signer) {
            throw SplitArchiveException(SplitIssue.OBB)
        }
    }

    private suspend fun extract(request: ObbRequest, storage: File, progress: (Long) -> Unit) {
        val archive = File(request.path)
        if (!archive.isFile) throw SplitArchiveException(SplitIssue.OBB)
        val method = InstallMethod.valueOf(request.method)
        val parts = request.parts
        val job = currentCoroutineContext()
        ZipFile(archive).use { zip ->
            val entries = parts.map { part ->
                val entry = zip.getEntry(part.entry)
                if (entry == null || entry.size != part.size || entry.crc != part.crc) {
                    throw SplitArchiveException(SplitIssue.OBB)
                }
                entry
            }
            var written = 0L
            fun copy(index: Int, output: OutputStream) {
                val counting = object : OutputStream() {
                    override fun write(b: Int) = output.write(b)
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        output.write(b, off, len)
                        written += len
                        progress(written)
                    }
                }
                SplitArchive.copyEntry(zip, entries[index], counting) { job.ensureActive() }
            }

            if (method == InstallMethod.SHIZUKU || method == InstallMethod.ROOT) {
                if (method == InstallMethod.ROOT) InstallerAuthorization.authorize(applicationContext, method)
                else check(InstallerAuthorization.status(applicationContext, method) == InstallAccess.GRANTED)
                InstallerAuthorization.withService(applicationContext, method) { service ->
                    ApkInstaller.streamToService(
                        consume = { input ->
                            service.writeObbs(
                                request.packageName,
                                parts.map { it.name }.toTypedArray(),
                                parts.map { it.size }.toLongArray(),
                                parts.map { it.crc }.toLongArray(),
                                input,
                            )
                        },
                        produce = { output -> parts.indices.forEach { copy(it, output) } },
                    )
                }
            } else {
                // Device ownership alone does not grant access to other applications' expansion files.
                ObbWriter.write(storage, request.packageName, parts, ::copy)
            }
        }
    }

    private fun notification(packageName: String): ForegroundInfo {
        val title = AppStrings.get(R.string.installer_obb_working)
        applicationContext.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, title, NotificationManager.IMPORTANCE_LOW),
        )
        val notification = Notification.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(packageName)
            .setProgress(0, 0, true)
            .setOngoing(true)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        return ForegroundInfo(NOTIFICATION, notification, type)
    }

    private suspend fun toast(message: Int) = withContext(Dispatchers.Main) {
        Toast.makeText(applicationContext, AppStrings.get(message), Toast.LENGTH_LONG).show()
    }
}
