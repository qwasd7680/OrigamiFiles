package com.origami.files.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.origami.files.MainActivity
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.i18n.LocaleHelper
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class PostDownloadAction {
    LAUNCH_INSTALLER_FOREGROUND,
    NOTIFY_READY_BACKGROUND,
}

sealed interface UpdateDownloadEvent {
    data class Completed(
        val release: AppReleaseInfo,
        val apkPath: String,
        val autoInstall: Boolean,
    ) : UpdateDownloadEvent

    data class Failed(val message: String) : UpdateDownloadEvent
    data object Cancelled : UpdateDownloadEvent
}

/**
 * Pure-Kotlin policy helpers for background update notifications and state transitions (JVM-tested).
 */
object AppUpdateDownloadPolicy {
    private const val MIN_NOTIFY_INTERVAL_MS = 450L
    private const val FAST_PERCENT_INTERVAL_MS = 200L

    fun computeNotificationProgressPercent(progress: Float, totalBytes: Long): Int? {
        if (totalBytes <= 0L) return null
        return (progress.coerceIn(0f, 1f) * 100f).toInt().coerceIn(0, 100)
    }

    fun shouldEmitNotificationUpdate(
        lastEmitMs: Long,
        nowMs: Long,
        lastPercent: Int?,
        nextPercent: Int?,
        force: Boolean = false,
    ): Boolean {
        if (force || lastEmitMs <= 0L) return true
        val elapsed = nowMs - lastEmitMs
        if (elapsed >= MIN_NOTIFY_INTERVAL_MS) return true
        if (lastPercent != null && nextPercent != null && abs(nextPercent - lastPercent) >= 2 && elapsed >= FAST_PERCENT_INTERVAL_MS) {
            return true
        }
        return false
    }

    fun resolvePostDownloadAction(isAppInForeground: Boolean): PostDownloadAction =
        if (isAppInForeground) {
            PostDownloadAction.LAUNCH_INSTALLER_FOREGROUND
        } else {
            PostDownloadAction.NOTIFY_READY_BACKGROUND
        }

    fun resolveStateAfterCancel(
        currentState: AppUpdateState,
        fallbackRelease: AppReleaseInfo?,
    ): AppUpdateState {
        val release = (currentState as? AppUpdateState.Downloading)?.release ?: fallbackRelease
        return if (release != null) {
            AppUpdateState.UpdateAvailable(release)
        } else {
            AppUpdateState.Idle
        }
    }
}

/**
 * Process-scoped coordinator bridging [AppUpdateDownloadService] with ViewModels and Activities
 * so APK update downloads continue reliably in the background and stay synchronized across UI lifecycles.
 */
object AppUpdateDownloadCoordinator {
    const val ACTION_OPEN_UPDATE_PAGE = "com.origami.files.action.OPEN_UPDATE_PAGE"
    const val ACTION_INSTALL_DOWNLOADED_UPDATE = "com.origami.files.action.INSTALL_DOWNLOADED_UPDATE"
    const val EXTRA_APK_PATH = "extra_update_apk_path"

    internal data class PendingDownload(
        val generation: Long,
        val release: AppReleaseInfo,
    )

    private val lock = Any()
    private val fallbackScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<UpdateDownloadEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UpdateDownloadEvent> = _events.asSharedFlow()

    @Volatile
    private var appInForeground: Boolean = false

    @Volatile
    private var generation: Long = 0L

    @Volatile
    private var cancelled: Boolean = false

    @Volatile
    private var pendingDownload: PendingDownload? = null

    @Volatile
    private var activeDownloadRelease: AppReleaseInfo? = null

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var notificationPermissionRequester: (() -> Unit)? = null

    fun setAppForeground(inForeground: Boolean) {
        appInForeground = inForeground
    }

    fun isAppInForeground(): Boolean = appInForeground

    fun bindNotificationPermissionRequester(requester: (() -> Unit)?) {
        notificationPermissionRequester = requester
    }

    fun setCheckState(next: AppUpdateState) {
        synchronized(lock) {
            if (_state.value is AppUpdateState.Downloading) return
            _state.value = next
        }
    }

    fun startDownload(context: Context, release: AppReleaseInfo): Boolean {
        val appCtx = context.applicationContext
        val pending: PendingDownload
        synchronized(lock) {
            if (_state.value is AppUpdateState.Downloading) return false
            val gen = ++generation
            cancelled = false
            activeDownloadRelease = release
            pending = PendingDownload(gen, release)
            pendingDownload = pending
            _state.value = AppUpdateState.Downloading(
                release = release,
                progress = 0f,
                downloadedBytes = 0L,
                totalBytes = release.apkAsset?.sizeBytes ?: 0L,
            )
        }
        clearResultNotification(appCtx)
        notificationPermissionRequester?.invoke()

        val intent = Intent(appCtx, AppUpdateDownloadService::class.java).apply {
            action = AppUpdateDownloadService.ACTION_START_DOWNLOAD
        }
        val started = try {
            appCtx.startForegroundService(intent) != null
        } catch (_: RuntimeException) {
            false
        }
        if (!started) {
            // Fallback when foreground service cannot be started (e.g., OEM restriction)
            val taken = takePendingDownload()
            if (taken != null) {
                val job = fallbackScope.launch {
                    runDownloadInBackground(
                        context = appCtx,
                        download = taken,
                        onNotifyProgress = { _, _, _ -> },
                        onNotifyComplete = { rel, path ->
                            AppUpdateDownloadService.postResultNotification(appCtx, rel, path)
                        },
                        onNotifyFailure = { msg ->
                            AppUpdateDownloadService.postFailureNotification(appCtx, msg)
                        },
                    )
                }
                registerActiveJob(taken.generation, job)
            }
        }
        return true
    }

    fun cancelDownload(context: Context) {
        val appCtx = context.applicationContext
        val jobToCancel: Job?
        val shouldEmitCancel: Boolean
        synchronized(lock) {
            val current = _state.value
            val hadActive = current is AppUpdateState.Downloading || pendingDownload != null || activeJob != null
            cancelled = true
            generation++
            pendingDownload = null
            jobToCancel = activeJob
            activeJob = null
            val next = AppUpdateDownloadPolicy.resolveStateAfterCancel(current, activeDownloadRelease)
            activeDownloadRelease = null
            if (hadActive) {
                _state.value = next
            }
            shouldEmitCancel = hadActive
        }
        jobToCancel?.cancel()
        runCatching { appCtx.stopService(Intent(appCtx, AppUpdateDownloadService::class.java)) }
        runCatching {
            appCtx.getSystemService(NotificationManager::class.java)
                ?.cancel(AppUpdateDownloadService.NOTIF_ID_PROGRESS)
        }
        if (shouldEmitCancel) {
            _events.tryEmit(UpdateDownloadEvent.Cancelled)
        }
    }

    fun clearResultNotification(context: Context) {
        runCatching {
            context.applicationContext
                .getSystemService(NotificationManager::class.java)
                ?.cancel(AppUpdateDownloadService.NOTIF_ID_RESULT)
        }
    }

    internal fun takePendingDownload(): PendingDownload? = synchronized(lock) {
        val next = pendingDownload
        pendingDownload = null
        if (next != null && !cancelled && next.generation == generation) next else null
    }

    internal fun registerActiveJob(gen: Long, job: Job) {
        synchronized(lock) {
            if (gen == generation && !cancelled) {
                activeJob = job
            } else {
                job.cancel()
            }
        }
    }

    internal fun clearActiveJob(gen: Long) {
        synchronized(lock) {
            if (gen == generation) {
                activeJob = null
            }
        }
    }

    internal fun isCancelled(gen: Long): Boolean = cancelled || gen != generation

    internal suspend fun runDownloadInBackground(
        context: Context,
        download: PendingDownload,
        onNotifyProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit,
        onNotifyComplete: (release: AppReleaseInfo, apkPath: String) -> Unit,
        onNotifyFailure: (message: String) -> Unit,
    ) {
        val repo = AppUpdateRepository(context)
        val gen = download.generation
        val release = download.release
        try {
            val result = repo.downloadApk(
                release = release,
                onProgress = { progress, downloaded, total ->
                    val shouldNotify = synchronized(lock) {
                        if (isCancelled(gen)) {
                            false
                        } else {
                            _state.value = AppUpdateState.Downloading(
                                release = release,
                                progress = progress,
                                downloadedBytes = downloaded,
                                totalBytes = total,
                            )
                            true
                        }
                    }
                    if (shouldNotify) onNotifyProgress(progress, downloaded, total)
                },
                isCancelled = { isCancelled(gen) },
            )
            if (isCancelled(gen)) return

            result.onSuccess { file ->
                val apkPath = file.absolutePath
                val postAction = AppUpdateDownloadPolicy.resolvePostDownloadAction(isAppInForeground())
                synchronized(lock) {
                    if (isCancelled(gen)) return
                    activeDownloadRelease = null
                    _state.value = AppUpdateState.ReadyToInstall(release, apkPath)
                }
                if (postAction == PostDownloadAction.NOTIFY_READY_BACKGROUND) {
                    onNotifyComplete(release, apkPath)
                }
                _events.tryEmit(
                    UpdateDownloadEvent.Completed(
                        release = release,
                        apkPath = apkPath,
                        autoInstall = postAction == PostDownloadAction.LAUNCH_INSTALLER_FOREGROUND,
                    ),
                )
            }.onFailure { err ->
                val message = err.message ?: AppStrings.get(R.string.banner_update_dl_fail)
                synchronized(lock) {
                    if (isCancelled(gen)) return
                    activeDownloadRelease = null
                    _state.value = AppUpdateState.Error(message)
                }
                if (!isAppInForeground()) {
                    onNotifyFailure(message)
                }
                _events.tryEmit(UpdateDownloadEvent.Failed(message))
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            clearActiveJob(gen)
        }
    }
}

class AppUpdateDownloadService : Service() {

    companion object {
        const val CHANNEL_PROGRESS = "origami_app_update_progress"
        const val CHANNEL_RESULT = "origami_app_update_result"
        const val NOTIF_ID_PROGRESS = 7681
        const val NOTIF_ID_RESULT = 7682

        const val ACTION_START_DOWNLOAD = "com.origami.files.action.UPDATE_START_DOWNLOAD"
        const val ACTION_CANCEL_DOWNLOAD = "com.origami.files.action.UPDATE_CANCEL_DOWNLOAD"

        internal fun ensureChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_PROGRESS) == null) {
                val progressChannel = NotificationChannel(
                    CHANNEL_PROGRESS,
                    AppStrings.get(R.string.update_channel_progress_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = AppStrings.get(R.string.update_channel_progress_desc)
                    setShowBadge(false)
                    setSound(null, null)
                }
                nm.createNotificationChannel(progressChannel)
            }
            if (nm.getNotificationChannel(CHANNEL_RESULT) == null) {
                val resultChannel = NotificationChannel(
                    CHANNEL_RESULT,
                    AppStrings.get(R.string.update_channel_result_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = AppStrings.get(R.string.update_channel_result_desc)
                    setShowBadge(true)
                }
                nm.createNotificationChannel(resultChannel)
            }
        }

        internal fun postResultNotification(
            context: Context,
            release: AppReleaseInfo,
            apkPath: String,
        ) {
            ensureChannels(context)
            val installIntent = Intent(context, MainActivity::class.java).apply {
                action = AppUpdateDownloadCoordinator.ACTION_INSTALL_DOWNLOADED_UPDATE
                putExtra(AppUpdateDownloadCoordinator.EXTRA_APK_PATH, apkPath)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val installPi = PendingIntent.getActivity(
                context,
                302,
                installIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = Notification.Builder(context, CHANNEL_RESULT)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(AppStrings.get(R.string.update_notif_ready_title, release.tagName))
                .setContentText(AppStrings.get(R.string.update_notif_ready_text))
                .setContentIntent(installPi)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(
                    Notification.Action.Builder(
                        null,
                        AppStrings.get(R.string.about_install_now),
                        installPi,
                    ).build(),
                )
                .build()
            runCatching {
                context.getSystemService(NotificationManager::class.java)
                    ?.notify(NOTIF_ID_RESULT, notification)
            }
        }

        internal fun postFailureNotification(context: Context, message: String) {
            ensureChannels(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                action = AppUpdateDownloadCoordinator.ACTION_OPEN_UPDATE_PAGE
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val openPi = PendingIntent.getActivity(
                context,
                303,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = Notification.Builder(context, CHANNEL_RESULT)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(AppStrings.get(R.string.update_notif_failed_title))
                .setContentText(message)
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build()
            runCatching {
                context.getSystemService(NotificationManager::class.java)
                    ?.notify(NOTIF_ID_RESULT, notification)
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(base))
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL_DOWNLOAD) {
            AppUpdateDownloadCoordinator.cancelDownload(this)
            stopForegroundCompat()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val pending = AppUpdateDownloadCoordinator.takePendingDownload()
        val initialTitle = pending?.let {
            AppStrings.get(R.string.update_notif_downloading_title, it.release.tagName)
        } ?: AppStrings.get(R.string.update_channel_progress_name)

        // Always enter foreground synchronously to honor Android's startForegroundService contract
        val initialNotif = buildProgressNotification(
            title = initialTitle,
            contentText = AppStrings.get(R.string.update_notif_preparing),
            percent = null,
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID_PROGRESS, initialNotif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID_PROGRESS, initialNotif)
            }
        } catch (_: RuntimeException) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        if (pending == null) {
            stopForegroundCompat()
            stopSelf(startId)
            return START_NOT_STICKY
        }

        val release = pending.release
        val job = serviceScope.launch {
            var lastEmitMs = 0L
            var lastPercent: Int? = null
            try {
                AppUpdateDownloadCoordinator.runDownloadInBackground(
                    context = applicationContext,
                    download = pending,
                    onNotifyProgress = { progress, downloaded, total ->
                        val now = System.currentTimeMillis()
                        val nextPercent = AppUpdateDownloadPolicy.computeNotificationProgressPercent(progress, total)
                        if (AppUpdateDownloadPolicy.shouldEmitNotificationUpdate(lastEmitMs, now, lastPercent, nextPercent)) {
                            lastEmitMs = now
                            lastPercent = nextPercent
                            val text = if (total > 0L) {
                                "${FileFormatters.formatBytes(downloaded)} / ${FileFormatters.formatBytes(total)} · ${nextPercent ?: 0}%"
                            } else {
                                FileFormatters.formatBytes(downloaded)
                            }
                            val updated = buildProgressNotification(
                                title = AppStrings.get(R.string.update_notif_downloading_title, release.tagName),
                                contentText = text,
                                percent = nextPercent,
                            )
                            runCatching {
                                getSystemService(NotificationManager::class.java)
                                    ?.notify(NOTIF_ID_PROGRESS, updated)
                            }
                        }
                    },
                    onNotifyComplete = { rel, apkPath ->
                        postResultNotification(applicationContext, rel, apkPath)
                    },
                    onNotifyFailure = { msg ->
                        postFailureNotification(applicationContext, msg)
                    },
                )
            } finally {
                stopForegroundCompat()
                stopSelf(startId)
            }
        }
        AppUpdateDownloadCoordinator.registerActiveJob(pending.generation, job)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        AppUpdateDownloadCoordinator.cancelDownload(this)
        stopForegroundCompat()
        stopSelf(startId)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        stopForegroundCompat()
        super.onDestroy()
    }

    private fun stopForegroundCompat() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
    }

    private fun buildProgressNotification(
        title: String,
        contentText: String,
        percent: Int?,
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            action = AppUpdateDownloadCoordinator.ACTION_OPEN_UPDATE_PAGE
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this,
            300,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancelIntent = Intent(this, AppUpdateDownloadService::class.java).apply {
            action = ACTION_CANCEL_DOWNLOAD
        }
        val cancelPi = PendingIntent.getService(
            this,
            301,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(contentText)
            .setContentIntent(openPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setProgress(100, percent ?: 0, percent == null)
            .addAction(
                Notification.Action.Builder(
                    null,
                    AppStrings.get(R.string.common_cancel),
                    cancelPi,
                ).build(),
            )
            .build()
    }
}
