package com.origami.files.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import androidx.annotation.StringRes
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.i18n.LocaleHelper
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
    val artist: String? = null,
    val album: String? = null,
    val artwork: Bitmap? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1f,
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

enum class VideoAspectMode(
    @StringRes val titleRes: Int,
    @StringRes val shortLabelRes: Int,
    @StringRes val descriptionRes: Int,
) {
    ADAPTIVE(R.string.aspect_adaptive_title, R.string.aspect_adaptive_short, R.string.aspect_adaptive_desc),
    FILL_CROP(R.string.aspect_fill_crop_title, R.string.aspect_fill_crop_short, R.string.aspect_fill_crop_desc),
    RATIO_16_9(R.string.aspect_16_9_title, R.string.aspect_16_9_short, R.string.aspect_16_9_desc),
    RATIO_4_3(R.string.aspect_4_3_title, R.string.aspect_4_3_short, R.string.aspect_4_3_desc),
    STRETCH(R.string.aspect_stretch_title, R.string.aspect_stretch_short, R.string.aspect_stretch_desc),
    ORIGINAL(R.string.aspect_original_title, R.string.aspect_original_short, R.string.aspect_original_desc);

    val title: String get() = AppStrings.get(titleRes)
    val shortLabel: String get() = AppStrings.get(shortLabelRes)
    val description: String get() = AppStrings.get(descriptionRes)
}

/**
 * Pure helper functions for PiP aspect clamping, adaptive sizing, speed boost, and video error gating (unit-tested on JVM).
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
            else -> width to height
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

    /**
     * Computes portrait player container height (dp) following mainstream video platforms (Bilibili / YouTube):
     * - Fixed 16:9 / 4:3 modes use the chosen ratio clamped to max 52% screen height.
     * - ADAPTIVE smoothly fits landscape ratios (1.33..2.15) to avoid wasted letterbox bars, and expands
     *   vertical videos slightly taller (up to 60% height) while keeping episode/track details visible.
     */
    fun computeAdaptivePlayerHeightDp(
        containerWidthDp: Float,
        containerHeightDp: Float,
        videoWidth: Int,
        videoHeight: Int,
        mode: VideoAspectMode,
    ): Float {
        if (containerWidthDp <= 0f || containerHeightDp <= 0f) return 220f
        val default16x9 = minOf(containerWidthDp * 9f / 16f, containerHeightDp * 0.52f)
        return when (mode) {
            VideoAspectMode.RATIO_16_9 -> minOf(containerWidthDp * 9f / 16f, containerHeightDp * 0.52f)
            VideoAspectMode.RATIO_4_3 -> minOf(containerWidthDp * 3f / 4f, containerHeightDp * 0.56f)
            VideoAspectMode.FILL_CROP, VideoAspectMode.STRETCH -> default16x9
            VideoAspectMode.ORIGINAL -> {
                if (videoWidth <= 0 || videoHeight <= 0) default16x9
                else minOf(containerWidthDp * videoHeight.toFloat() / videoWidth.toFloat(), containerHeightDp * 0.56f)
            }
            VideoAspectMode.ADAPTIVE -> {
                if (videoWidth <= 0 || videoHeight <= 0) return default16x9
                val ratio = videoWidth.toFloat() / videoHeight.toFloat()
                if (ratio < 1f) {
                    val targetRatio = ratio.coerceAtLeast(0.68f)
                    val desired = containerWidthDp / targetRatio
                    minOf(desired, containerHeightDp * 0.60f).coerceAtLeast(default16x9)
                } else {
                    val targetRatio = ratio.coerceIn(1.33f, 2.15f)
                    val desired = containerWidthDp / targetRatio
                    val minHeight = containerWidthDp / 2.15f
                    val maxHeight = minOf(containerHeightDp * 0.50f, 360f)
                    desired.coerceIn(minOf(minHeight, maxHeight), maxHeight)
                }
            }
        }
    }

    /**
     * Resolves the temporary speed when long-pressing the video surface.
     * Boosts to [preferredBoost] (default 2×), or steps up to 3× if already at or above [preferredBoost].
     */
    fun resolveLongPressBoostSpeed(
        currentSpeed: Float,
        preferredBoost: Float = 2f,
    ): Float = when {
        currentSpeed < preferredBoost - 0.01f -> preferredBoost
        currentSpeed < 2.99f -> 3f
        else -> currentSpeed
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

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var toggleAction: (() -> Unit)? = null

    @Volatile
    private var playAction: (() -> Unit)? = null

    @Volatile
    private var pauseAction: (() -> Unit)? = null

    @Volatile
    private var prevAction: (() -> Unit)? = null

    @Volatile
    private var nextAction: (() -> Unit)? = null

    @Volatile
    private var seekToAction: ((Long) -> Unit)? = null

    @Volatile
    private var stopAction: (() -> Unit)? = null

    @Volatile
    private var enterPipAction: (() -> Boolean)? = null

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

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
        onPlay: (() -> Unit)? = null,
        onPause: (() -> Unit)? = null,
        onPrev: (() -> Unit)? = null,
        onNext: (() -> Unit)? = null,
        onSeekTo: ((Long) -> Unit)? = null,
        onStop: () -> Unit,
    ) {
        toggleAction = onToggle
        playAction = onPlay
        pauseAction = onPause
        prevAction = onPrev
        nextAction = onNext
        seekToAction = onSeekTo
        stopAction = onStop
    }

    fun clearControls() {
        toggleAction = null
        playAction = null
        pauseAction = null
        prevAction = null
        nextAction = null
        seekToAction = null
        stopAction = null
        activeNotification = null
        _pipSpec.value = PipSpec()
    }

    fun dispatchToggle() { runOnMain { toggleAction?.invoke() } }
    fun dispatchPlay() {
        runOnMain {
            val action = playAction
            if (action != null) action.invoke() else toggleAction?.invoke()
        }
    }
    fun dispatchPause() {
        runOnMain {
            val action = pauseAction
            if (action != null) action.invoke() else toggleAction?.invoke()
        }
    }
    fun dispatchPrev() { runOnMain { prevAction?.invoke() } }
    fun dispatchNext() { runOnMain { nextAction?.invoke() } }
    fun dispatchSeekTo(positionMs: Long) { runOnMain { seekToAction?.invoke(positionMs) } }
    fun dispatchStop() { runOnMain { stopAction?.invoke() } }

    @Volatile internal var awaitingStart = false
    @Volatile internal var foregroundService: PlaybackKeepAliveService? = null

    fun syncBackgroundService(context: Context, state: ActivePlaybackNotification?) {
        val appCtx = context.applicationContext
        runOnMain {
            activeNotification = state
            // The pending command will observe the latest state, including a stop.
            if (awaitingStart) return@runOnMain
            if (state == null) {
                foregroundService = null
                runCatching { appCtx.stopService(Intent(appCtx, PlaybackKeepAliveService::class.java)) }
                return@runOnMain
            }
            foregroundService?.let {
                it.refreshPlayback(state)
                return@runOnMain
            }
            val intent = Intent(appCtx, PlaybackKeepAliveService::class.java).apply {
                action = PlaybackKeepAliveService.ACTION_START_OR_UPDATE
            }
            awaitingStart = true
            try {
                if (appCtx.startForegroundService(intent) == null) awaitingStart = false
            } catch (_: RuntimeException) {
                awaitingStart = false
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

    private var mediaSession: MediaSession? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        initMediaSession()
    }

    private fun initMediaSession() {
        if (mediaSession != null) return
        val session = MediaSession(this, "OrigamiFilesPlayback").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    PlaybackBridge.dispatchPlay()
                }

                override fun onPause() {
                    PlaybackBridge.dispatchPause()
                }

                override fun onSkipToPrevious() {
                    PlaybackBridge.dispatchPrev()
                }

                override fun onSkipToNext() {
                    PlaybackBridge.dispatchNext()
                }

                override fun onSeekTo(pos: Long) {
                    PlaybackBridge.dispatchSeekTo(pos)
                }

                override fun onStop() {
                    PlaybackBridge.dispatchStop()
                    stopForegroundCompat()
                    stopSelf()
                }
            })
            val openIntent = Intent(this@PlaybackKeepAliveService, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val sessionPi = PendingIntent.getActivity(
                this@PlaybackKeepAliveService,
                105,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            setSessionActivity(sessionPi)
            isActive = true
        }
        mediaSession = session
    }

    private fun updateMediaSession(info: ActivePlaybackNotification) {
        val session = mediaSession ?: return
        val metadataBuilder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, info.title)
            .putString(
                MediaMetadata.METADATA_KEY_ARTIST,
                info.artist?.takeIf { it.isNotBlank() } ?: info.subtitle,
            )
            .putString(MediaMetadata.METADATA_KEY_ALBUM, info.album.orEmpty())
        if (info.durationMs > 0L) {
            metadataBuilder.putLong(MediaMetadata.METADATA_KEY_DURATION, info.durationMs)
        }
        if (info.artwork != null) {
            metadataBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, info.artwork)
        }
        session.setMetadata(metadataBuilder.build())

        var actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP
        if (info.hasPrev) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (info.hasNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (info.durationMs > 0L) actions = actions or PlaybackState.ACTION_SEEK_TO

        val speed = if (info.isPlaying) info.playbackSpeed.coerceAtLeast(0.25f) else 0f
        val playbackState = PlaybackState.Builder()
            .setActions(actions)
            .setState(
                if (info.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                info.positionMs.coerceAtLeast(0L),
                speed,
            )
            .build()
        session.setPlaybackState(playbackState)
        session.isActive = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (PlaybackBridge.awaitingStart || intent?.action == ACTION_START_OR_UPDATE) {
            PlaybackBridge.awaitingStart = false
            val placeholder = Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(AppStrings.get(R.string.media_channel_name))
                .setOnlyAlertOnce(true)
                .build()
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIF_ID, placeholder, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                } else {
                    startForeground(NOTIF_ID, placeholder)
                }
                PlaybackBridge.foregroundService = this
            } catch (_: RuntimeException) {
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
        }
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

        refreshPlayback(info)
        return START_NOT_STICKY
    }

    internal fun refreshPlayback(info: ActivePlaybackNotification) {
        updateMediaSession(info)
        runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification(info)) }
    }

    override fun onDestroy() {
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
        }
        mediaSession = null
        stopForegroundCompat()
        super.onDestroy()
    }

    private fun stopForegroundCompat() {
        if (PlaybackBridge.foregroundService === this) PlaybackBridge.foregroundService = null
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(base))
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                AppStrings.get(R.string.media_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = AppStrings.get(R.string.media_channel_desc)
                setShowBadge(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)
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

        val builder = Notification.Builder(this, CHANNEL_ID)

        val stateText = if (info.isPlaying) {
            AppStrings.get(if (info.isVideo) R.string.media_video_bg_playing else R.string.media_playing)
        } else {
            AppStrings.get(R.string.media_paused)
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

        info.artwork?.let { builder.setLargeIcon(it) }

        val compactIndices = mutableListOf<Int>()
        var actionIndex = 0
        if (info.hasPrev) {
            builder.addAction(
                serviceAction(android.R.drawable.ic_media_previous, AppStrings.get(R.string.media_prev), ACTION_PREV, 101),
            )
            compactIndices.add(actionIndex)
            actionIndex++
        }
        builder.addAction(
            serviceAction(
                if (info.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                AppStrings.get(if (info.isPlaying) R.string.media_pause else R.string.media_play),
                ACTION_TOGGLE,
                102,
            ),
        )
        compactIndices.add(actionIndex)
        actionIndex++
        if (info.hasNext) {
            builder.addAction(
                serviceAction(android.R.drawable.ic_media_next, AppStrings.get(R.string.media_next), ACTION_NEXT, 103),
            )
            compactIndices.add(actionIndex)
            actionIndex++
        }
        builder.addAction(
            serviceAction(android.R.drawable.ic_menu_close_clear_cancel, AppStrings.get(R.string.common_close), ACTION_STOP, 104),
        )

        mediaSession?.sessionToken?.let { token ->
            val mediaStyle = Notification.MediaStyle()
                .setMediaSession(token)
            if (compactIndices.isNotEmpty()) {
                mediaStyle.setShowActionsInCompactView(*compactIndices.take(3).toIntArray())
            }
            builder.setStyle(mediaStyle)
        }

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
