package com.origami.files.media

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
import android.util.Rational
import com.origami.files.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ActivePlaybackNotification(
    val title: String,
    val subtitle: String,
    val isPlaying: Boolean,
    val hasPrev: Boolean = false,
    val hasNext: Boolean = false,
    val isVideo: Boolean = false,
)

data class PipSpec(
    val enabled: Boolean = false,
    val autoEnterOnLeave: Boolean = false,
    val aspectWidth: Int = 16,
    val aspectHeight: Int = 9,
    val isPlaying: Boolean = false,
    val hasPrev: Boolean = false,
    val hasNext: Boolean = false,
)

/**
 * Pure helper functions for PiP aspect clamping and video error gating (unit-tested on JVM).
 */
object PlaybackDisplayPolicy {
    private const val MIN_PIP_RATIO = 0.42f // Android enforces >= 1/2.39 (~0.4184)
    private const val MAX_PIP_RATIO = 2.38f // Android enforces <= 2.39

    fun clampPipAspectPair(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 16 to 9
        val ratio = width.toFloat() / height.toFloat()
        return when {
            ratio < MIN_PIP_RATIO -> 42 to 100
            ratio > MAX_PIP_RATIO -> 238 to 100
            else -> width.coerceAtMost(1000) to height.coerceAtMost(1000)
        }
    }

    fun clampPipRational(width: Int, height: Int): Rational {
        val (w, h) = clampPipAspectPair(width, height)
        return Rational(w, h)
    }

    /**
     * Prevents false-positive "视频编码不受支持" banners when a Dolby Vision Profile 7 or
     * high-profile HEVC stream reports FORMAT_EXCEEDS_CAPABILITIES on the enhancement layer
     * while Media3 successfully falls back and renders the base video layer.
     */
    fun shouldShowUnsupportedVideoOverlay(
        hasVideoTrackGroups: Boolean,
        anyVideoGroupSupported: Boolean,
        anyVideoGroupSelected: Boolean,
        firstFrameRendered: Boolean,
        videoDecoderName: String?,
        videoWidth: Int,
        videoHeight: Int,
        isBuffering: Boolean,
        explicitError: String?,
    ): Boolean {
        if (explicitError != null) return true
        if (!hasVideoTrackGroups) return false
        val hasVideoOutput = firstFrameRendered ||
            !videoDecoderName.isNullOrBlank() ||
            (videoWidth > 0 && videoHeight > 0)
        if (hasVideoOutput) return false
        if (isBuffering) return false
        return !anyVideoGroupSupported && !anyVideoGroupSelected
    }
}

/**
 * Lightweight in-process bridge connecting active MediaPreviewScreen / VideoPreviewScreen
 * with MainActivity (PiP) and PlaybackKeepAliveService (background media notification).
 */
object PlaybackBridge {
    private val _isInPipMode = MutableStateFlow(false)
    val isInPipMode: StateFlow<Boolean> = _isInPipMode.asStateFlow()

    private val _pipSpec = MutableStateFlow(PipSpec())
    val pipSpec: StateFlow<PipSpec> = _pipSpec.asStateFlow()

    @Volatile
    var activeNotification: ActivePlaybackNotification? = null
        private set

    @Volatile
    private var toggleAction: (() -> Unit)? = null

    @Volatile
    private var prevAction: (() -> Unit)? = null

    @Volatile
    private var nextAction: (() -> Unit)? = null

    @Volatile
    private var stopAction: (() -> Unit)? = null

    @Volatile
    private var enterPipAction: (() -> Boolean)? = null

    fun setInPipMode(inPip: Boolean) {
        _isInPipMode.value = inPip
    }

    fun bindPipRequester(requester: (() -> Boolean)?) {
        enterPipAction = requester
    }

    fun requestEnterPip(): Boolean = enterPipAction?.invoke() ?: false

    fun updatePipSpec(spec: PipSpec) {
        _pipSpec.value = spec
    }

    fun clearPipSpec() {
        _pipSpec.value = PipSpec()
    }

    fun registerControls(
        onToggle: () -> Unit,
        onPrev: (() -> Unit)? = null,
        onNext: (() -> Unit)? = null,
        onStop: () -> Unit,
    ) {
        toggleAction = onToggle
        prevAction = onPrev
        nextAction = onNext
        stopAction = onStop
    }

    fun clearControls() {
        toggleAction = null
        prevAction = null
        nextAction = null
        stopAction = null
        activeNotification = null
        _pipSpec.value = PipSpec()
    }

    fun dispatchToggle() { toggleAction?.invoke() }
    fun dispatchPrev() { prevAction?.invoke() }
    fun dispatchNext() { nextAction?.invoke() }
    fun dispatchStop() { stopAction?.invoke() }

    fun syncBackgroundService(context: Context, state: ActivePlaybackNotification?) {
        activeNotification = state
        val appCtx = context.applicationContext
        if (state == null) {
            runCatching {
                appCtx.stopService(Intent(appCtx, PlaybackKeepAliveService::class.java))
            }
            return
        }
        val intent = Intent(appCtx, PlaybackKeepAliveService::class.java).apply {
            action = PlaybackKeepAliveService.ACTION_START_OR_UPDATE
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appCtx.startForegroundService(intent)
            } else {
                appCtx.startService(intent)
            }
        }
    }
}

class PlaybackKeepAliveService : Service() {

    companion object {
        const val CHANNEL_ID = "origami_media_playback"
        const val NOTIF_ID = 7680
        const val ACTION_START_OR_UPDATE = "com.origami.files.action.PLAYBACK_UPDATE"
        const val ACTION_TOGGLE = "com.origami.files.action.PLAYBACK_TOGGLE"
        const val ACTION_PREV = "com.origami.files.action.PLAYBACK_PREV"
        const val ACTION_NEXT = "com.origami.files.action.PLAYBACK_NEXT"
        const val ACTION_STOP = "com.origami.files.action.PLAYBACK_STOP"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> PlaybackBridge.dispatchToggle()
            ACTION_PREV -> PlaybackBridge.dispatchPrev()
            ACTION_NEXT -> PlaybackBridge.dispatchNext()
            ACTION_STOP -> {
                PlaybackBridge.dispatchStop()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val info = PlaybackBridge.activeNotification
        if (info == null) {
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification(info)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIF_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (_: Throwable) {
            // Gracefully avoid crashing if OS blocks FGS start while backgrounded
            val nm = getSystemService(NotificationManager::class.java)
            runCatching { nm?.notify(NOTIF_ID, notification) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopForegroundCompat()
        super.onDestroy()
    }

    private fun stopForegroundCompat() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "后台媒体播放",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "音频与视频后台播放控制通知"
                    setShowBadge(false)
                    setSound(null, null)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(info: ActivePlaybackNotification): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPi = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val stateText = if (info.isPlaying) {
            if (info.isVideo) "视频后台播放中" else "正在播放"
        } else {
            "已暂停"
        }
        val sub = listOfNotNull(stateText, info.subtitle.takeIf { it.isNotBlank() }).joinToString(" · ")

        builder
            .setSmallIcon(
                if (info.isVideo) android.R.drawable.ic_media_play
                else android.R.drawable.ic_lock_silent_mode_off,
            )
            .setContentTitle(info.title)
            .setContentText(sub)
            .setContentIntent(contentPi)
            .setOngoing(info.isPlaying)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)

        if (info.hasPrev) {
            builder.addAction(
                serviceAction(android.R.drawable.ic_media_previous, "上一首", ACTION_PREV, 101),
            )
        }
        builder.addAction(
            serviceAction(
                if (info.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (info.isPlaying) "暂停" else "播放",
                ACTION_TOGGLE,
                102,
            ),
        )
        if (info.hasNext) {
            builder.addAction(
                serviceAction(android.R.drawable.ic_media_next, "下一首", ACTION_NEXT, 103),
            )
        }
        builder.addAction(
            serviceAction(android.R.drawable.ic_menu_close_clear_cancel, "关闭", ACTION_STOP, 104),
        )

        return builder.build()
    }

    private fun serviceAction(iconRes: Int, title: String, action: String, reqCode: Int): Notification.Action {
        val intent = Intent(this, PlaybackKeepAliveService::class.java).apply { this.action = action }
        val pi = PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, iconRes),
            title,
            pi,
        ).build()
    }
}
