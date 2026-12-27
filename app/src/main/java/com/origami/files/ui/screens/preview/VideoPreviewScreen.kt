@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.origami.files.ui.screens.preview

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.provider.Settings
import android.util.Log
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.PlaybackHistoryRetention
import com.origami.files.data.PlaybackHistoryStore
import com.origami.files.data.PlaybackProbeGate
import com.origami.files.data.RemoteFiles
import com.origami.files.data.VideoLibrary
import com.origami.files.i18n.AppStrings
import com.origami.files.media.ActivePlaybackNotification
import com.origami.files.media.PipSpec
import com.origami.files.media.PlaybackBridge
import com.origami.files.media.PlaybackDisplayPolicy
import com.origami.files.media.VideoAspectMode
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.toTabular
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class VideoMenu(@StringRes val titleRes: Int) {
    AUDIO(R.string.video_menu_audio),
    CAPTIONS(R.string.video_menu_captions),
    SPEED(R.string.video_menu_speed),
    ASPECT(R.string.video_menu_aspect),
    EPISODES(R.string.video_menu_episodes),
    INFO(R.string.video_menu_info);

    val title: String get() = AppStrings.get(titleRes)
}

internal sealed interface GestureHud {
    data class Brightness(val fraction: Float) : GestureHud
    data class Volume(val fraction: Float) : GestureHud
    data class Seek(val positionMs: Long, val durationMs: Long, val deltaMs: Long) : GestureHud
    data class Flash(
        val label: String,
        val isForward: Boolean? = null,
        val isPlaying: Boolean? = null,
    ) : GestureHud
}

private enum class VideoDragMode { NONE, BRIGHTNESS, VOLUME, SEEK, ZOOM_PAN }

@Stable
internal class VideoState(val player: ExoPlayer) : Player.Listener {
    var videoDecoderName by mutableStateOf<String?>(null)
    var audioDecoderName by mutableStateOf<String?>(null)
    var firstFrameRendered by mutableStateOf(false)
    var videoWidth by mutableIntStateOf(0)
    var videoHeight by mutableIntStateOf(0)
    val analytics = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(
            e: AnalyticsListener.EventTime,
            decoderName: String,
            t: Long,
            d: Long,
        ) {
            videoDecoderName = decoderName
        }

        override fun onAudioDecoderInitialized(
            e: AnalyticsListener.EventTime,
            decoderName: String,
            t: Long,
            d: Long,
        ) {
            audioDecoderName = decoderName
        }
    }
    var playing by mutableStateOf(false)
    var playWhenReady by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    var ended by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var errorDetail by mutableStateOf<String?>(null)
    var errorTrace by mutableStateOf<String?>(null)
    var lastErrorCode by mutableIntStateOf(0)
    var tracks by mutableStateOf(Tracks.EMPTY)
    var speed by mutableFloatStateOf(1f)
    var aspectMode by mutableStateOf(VideoAspectMode.ADAPTIVE)
    var longPressSpeed by mutableFloatStateOf(2f)
    var longPressBoosting by mutableStateOf(false)
    var activeBoostSpeed by mutableFloatStateOf(2f)
    var savedSpeedBeforeBoost by mutableFloatStateOf(1f)
    var subtitleSize by mutableIntStateOf(1)
    var mutedCaptions by mutableStateOf(false)
    var controls by mutableStateOf(true)
    var menu by mutableStateOf<VideoMenu?>(null)
    var scrubbing by mutableStateOf(false)
    var touch by mutableIntStateOf(0)
    var withoutSidecars by mutableStateOf(false)
    var resumeBannerMs by mutableStateOf<Long?>(null)
    var onRestartFromStart by mutableStateOf<(() -> Unit)?>(null)
    var locked by mutableStateOf(false)
    var zoomScale by mutableFloatStateOf(1f)
    var zoomOffset by mutableStateOf(Offset.Zero)
    var gestureHud by mutableStateOf<GestureHud?>(null)
    var gestureHudNonce by mutableIntStateOf(0)
    var gestureSeekPositionMs by mutableStateOf<Long?>(null)

    fun resetZoom() {
        zoomScale = 1f
        zoomOffset = Offset.Zero
    }

    fun flashHud(hud: GestureHud) {
        gestureHud = hud
        gestureHudNonce++
    }

    fun choose(menu: VideoMenu) {
        this.menu = menu
        touch++
    }

    fun toggle() {
        if (player.playWhenReady && !ended) {
            player.pause()
        } else {
            if (ended) player.seekTo(0)
            player.play()
        }
        touch++
    }

    fun startLongPressBoost() {
        if (longPressBoosting || ended || error != null) return
        val current = player.playbackParameters.speed
        val boost = PlaybackDisplayPolicy.resolveLongPressBoostSpeed(current, longPressSpeed)
        savedSpeedBeforeBoost = current
        activeBoostSpeed = boost
        longPressBoosting = true
        player.setPlaybackSpeed(boost)
        if (!player.playWhenReady) player.play()
    }

    fun stopLongPressBoost() {
        if (!longPressBoosting) return
        longPressBoosting = false
        player.setPlaybackSpeed(savedSpeedBeforeBoost)
    }

    override fun onEvents(player: Player, events: Player.Events) {
        playing = player.isPlaying
        playWhenReady = player.playWhenReady
        buffering = player.playbackState == Player.STATE_BUFFERING
        ended = player.playbackState == Player.STATE_ENDED
        tracks = player.currentTracks
        speed = player.playbackParameters.speed
        if (!player.playWhenReady || ended) controls = true
    }

    override fun onRenderedFirstFrame() {
        firstFrameRendered = true
    }

    override fun onVideoSizeChanged(size: VideoSize) {
        if (size.width > 0 && size.height > 0) {
            videoWidth = size.width
            videoHeight = size.height
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        lastErrorCode = error.errorCode
        Log.e("VideoPreview", "onPlayerError code=${error.errorCodeName}(${error.errorCode})", error)
        val root = generateSequence<Throwable>(error.cause) { it.cause }.lastOrNull()
        val causeLine = listOfNotNull(
            root?.javaClass?.simpleName,
            root?.message?.trim()?.take(160)?.takeIf { it.isNotBlank() },
        ).joinToString(": ").takeIf { it.isNotBlank() }
        val topFrame = (root ?: error.cause ?: error).stackTrace
            .firstOrNull {
                !it.className.startsWith("com.google.common.") && !it.className.startsWith("java.lang.Thread")
            }
            ?.let { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        errorDetail = listOfNotNull(causeLine, topFrame).joinToString("\n").takeIf { it.isNotBlank() }
        errorTrace = buildString {
            appendLine("${error.errorCodeName} (${error.errorCode})")
            videoDecoderName?.let { appendLine("videoDecoder=$it") }
            audioDecoderName?.let { appendLine("audioDecoder=$it") }
            append(Log.getStackTraceString(error))
        }
        this.error = when (error.errorCode) {
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            -> AppStrings.get(R.string.video_err_decode)
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> AppStrings.get(R.string.video_err_not_found)
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> AppStrings.get(R.string.video_err_network)
            PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK -> AppStrings.get(R.string.video_err_engine)
            else -> AppStrings.get(R.string.video_err_generic, error.errorCodeName.removePrefix("ERROR_CODE_"))
        }
        controls = true
    }
}

@Composable
internal fun VideoPreviewScreen(
    initial: FileItem,
    library: VideoLibrary,
    remoteFiles: RemoteFiles,
    historyStore: PlaybackHistoryStore,
    historyEnabled: Boolean = true,
    historyRetentionDays: Int = PlaybackHistoryRetention.DAYS_30.days,
    onClose: () -> Unit,
    onExternal: (FileItem) -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val owner = LocalLifecycleOwner.current
    val state = remember { VideoState(newMediaPlayer(context)) }
    val player = state.player
    // Guard against empty library.videos to prevent IndexOutOfBoundsException.
    val videos = remember(library.videos, initial) { library.videos.ifEmpty { listOf(initial) } }
    var index by remember(initial.path) {
        mutableIntStateOf(videos.indexOfFirst { it.path == initial.path }.coerceAtLeast(0))
    }
    val safeIndex = index.coerceIn(0, videos.lastIndex)
    val item = videos[safeIndex]
    val latestItem by rememberUpdatedState(item)
    val latestHistoryEnabled by rememberUpdatedState(historyEnabled)
    val latestRetentionDays by rememberUpdatedState(historyRetentionDays)
    var loadedPath by remember { mutableStateOf<String?>(null) }
    var lastKnownPosMs by remember { mutableLongStateOf(0L) }
    var autoNext by remember { mutableStateOf(false) }
    var backgroundPlay by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var seekSyncNonce by remember { mutableIntStateOf(0) }
    val inPip by PlaybackBridge.isInPipMode.collectAsStateWithLifecycle()
    val next = videos.getOrNull(safeIndex + 1)
    val hasPrev = safeIndex > 0

    fun buildPipSpec() = PipSpec(
        enabled = true,
        autoEnterOnLeave = state.playing && !backgroundPlay && state.error == null,
        aspectWidth = state.videoWidth,
        aspectHeight = state.videoHeight,
        isPlaying = state.playing,
        hasPrev = hasPrev,
        hasNext = next != null,
    )

    fun flushProgress(targetItem: FileItem, posMs: Long, durMs: Long) {
        if (targetItem.path != loadedPath || !latestHistoryEnabled || durMs <= 0L) return
        historyStore.recordProgressAsync(
            mediaKey = PlaybackHistoryStore.mediaKeyFor(targetItem),
            title = targetItem.name,
            positionMs = posMs.coerceAtLeast(0L),
            durationMs = durMs,
            isVideo = true,
            retentionDays = latestRetentionDays,
        )
    }

    fun switchTo(position: Int) {
        if (position == safeIndex || position !in videos.indices) return
        flushProgress(item, player.currentPosition, player.duration)
        loadedPath = null
        player.stop()
        player.clearMediaItems()
        state.ended = false
        state.withoutSidecars = false
        state.resumeBannerMs = null
        state.resetZoom()
        lastKnownPosMs = 0L
        index = position
    }

    DisposableEffect(state) {
        player.addListener(state)
        player.addAnalyticsListener(state.analytics)
        onDispose {
            PlaybackProbeGate.setInitializing(false)
            flushProgress(latestItem, player.currentPosition, player.duration)
            state.stopLongPressBoost()
            PlaybackBridge.syncBackgroundService(context, null)
            PlaybackBridge.clearControls()
            player.removeAnalyticsListener(state.analytics)
            player.removeListener(state)
            player.release()
        }
    }
    DisposableEffect(owner, state, backgroundPlay) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                flushProgress(latestItem, player.currentPosition, player.duration)
                if (!backgroundPlay && !PlaybackBridge.isInPipMode.value) player.pause()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    SideEffect {
        state.onRestartFromStart = {
            player.seekTo(0L)
            lastKnownPosMs = 0L
            state.resumeBannerMs = null
            seekSyncNonce++
            historyStore.markCompletedAsync(PlaybackHistoryStore.mediaKeyFor(item))
        }
        PlaybackBridge.registerControls(
            onToggle = state::toggle,
            onPlay = { player.play() },
            onPause = { player.pause() },
            onPrev = if (hasPrev) ({ switchTo(safeIndex - 1) }) else null,
            onNext = if (next != null) ({ switchTo(safeIndex + 1) }) else null,
            onSeekTo = { pos ->
                player.seekTo(pos.coerceAtLeast(0L))
                seekSyncNonce++
            },
            onStop = {
                flushProgress(latestItem, player.currentPosition, player.duration)
                backgroundPlay = false
                PlaybackBridge.syncBackgroundService(context, null)
                player.pause()
                onClose()
            },
        )
    }
    LaunchedEffect(
        state.playing,
        state.videoWidth,
        state.videoHeight,
        state.error,
        backgroundPlay,
        hasPrev,
        next != null,
    ) {
        PlaybackBridge.updatePipSpec(buildPipSpec())
    }
    LaunchedEffect(backgroundPlay, item.name, state.playing, hasPrev, next != null, seekSyncNonce) {
        val notification = if (backgroundPlay) {
            ActivePlaybackNotification(
                title = item.name,
                subtitle = "${safeIndex + 1} / ${videos.size}",
                isPlaying = state.playing,
                hasPrev = hasPrev,
                hasNext = next != null,
                isVideo = true,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.coerceAtLeast(0L),
                playbackSpeed = state.speed,
            )
        } else {
            null
        }
        PlaybackBridge.syncBackgroundService(context, notification)
    }
    LaunchedEffect(state.buffering, state.firstFrameRendered, state.error, item.path) {
        PlaybackProbeGate.setInitializing(state.buffering && !state.firstFrameRendered && state.error == null)
    }
    LaunchedEffect(item.path, retry) {
        state.stopLongPressBoost()
        state.tracks = Tracks.EMPTY
        state.videoDecoderName = null
        state.audioDecoderName = null
        state.firstFrameRendered = false
        state.videoWidth = 0
        state.videoHeight = 0
        state.buffering = true
        state.error = null
        state.errorDetail = null
        state.errorTrace = null
        state.lastErrorCode = 0
        state.ended = false
        state.controls = true
        state.scrubbing = false
        state.gestureSeekPositionMs = null
        state.resumeBannerMs = null
        state.touch++
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, state.mutedCaptions)
            .setPreferredTextLanguages("zh", "zh-Hans", "zh-Hant")
            .build()
        val mediaKey = PlaybackHistoryStore.mediaKeyFor(item)
        val resumePosMs = when {
            retry > 0 && lastKnownPosMs >= PlaybackHistoryStore.MIN_SAVE_POSITION_MS -> lastKnownPosMs
            historyEnabled -> withContext(Dispatchers.IO) {
                historyStore.loadResumePosition(mediaKey, historyRetentionDays)
            }
            else -> null
        }
        val source = mediaSource(context, item, remoteFiles, if (state.withoutSidecars) null else library)
        if (resumePosMs != null && resumePosMs >= PlaybackHistoryStore.MIN_SAVE_POSITION_MS) {
            player.setMediaSource(source, resumePosMs)
            lastKnownPosMs = resumePosMs
            if (retry == 0) state.resumeBannerMs = resumePosMs
        } else {
            player.setMediaSource(source)
            lastKnownPosMs = 0L
        }
        loadedPath = item.path
        player.prepare()
        player.play()
        seekSyncNonce++
    }
    LaunchedEffect(state.resumeBannerMs) {
        if (state.resumeBannerMs != null) {
            delay(4_500L)
            state.resumeBannerMs = null
        }
    }
    LaunchedEffect(item.path, state.playing, historyEnabled, historyRetentionDays) {
        if (loadedPath != item.path || !historyEnabled) return@LaunchedEffect
        if (!state.playing) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            lastKnownPosMs = pos
            if (!state.ended) flushProgress(item, pos, player.duration)
            return@LaunchedEffect
        }
        while (true) {
            delay(5_000L)
            val pos = player.currentPosition.coerceAtLeast(0L)
            lastKnownPosMs = pos
            flushProgress(item, pos, player.duration)
        }
    }
    LaunchedEffect(state.ended, autoNext) {
        if (state.ended && loadedPath == item.path) {
            historyStore.markCompletedAsync(PlaybackHistoryStore.mediaKeyFor(item))
            if (autoNext && next != null) switchTo(safeIndex + 1)
        }
    }
    LaunchedEffect(
        state.controls,
        state.playing,
        state.menu,
        state.scrubbing,
        state.gestureSeekPositionMs,
        state.touch,
        state.locked,
    ) {
        if (state.controls &&
            state.playing &&
            state.menu == null &&
            !state.scrubbing &&
            state.gestureSeekPositionMs == null
        ) {
            delay(if (state.locked) 2_200L else AppDurations.VIDEO_CONTROLS_MS)
            state.controls = false
        }
    }
    LaunchedEffect(inPip, fullscreen) {
        state.gestureHud = null
        state.gestureSeekPositionMs = null
        state.scrubbing = false
        state.stopLongPressBoost()
    }
    LaunchedEffect(state.gestureHudNonce) {
        if (state.gestureHud is GestureHud.Flash) {
            delay(900L)
            state.gestureHud = null
        }
    }
    DisposableEffect(activity) {
        onDispose {
            activity?.window?.let { w ->
                if (w.attributes.screenBrightness >= 0f) {
                    w.attributes = w.attributes.apply {
                        screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                }
            }
        }
    }

    val external = {
        player.pause()
        onExternal(item)
    }
    val enterPip: () -> Unit = {
        PlaybackBridge.updatePipSpec(buildPipSpec())
        PlaybackBridge.requestEnterPip()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        val landscape = maxWidth > maxHeight
        var showListInLandscape by remember(landscape) { mutableStateOf(false) }
        val theater = !inPip && (fullscreen || (landscape && !showListInLandscape))

        fun leaveTheater() {
            state.locked = false
            fullscreen = false
            showListInLandscape = landscape
        }

        BackHandler(enabled = theater) {
            if (state.locked) {
                state.controls = true
                state.touch++
            } else {
                leaveTheater()
            }
        }
        FullscreenWindow(activity, enabled = theater, rotate = fullscreen && !inPip)

        val density = LocalDensity.current
        val scope = rememberCoroutineScope()
        val detailsListState = rememberLazyListState()
        val bounds = PlaybackDisplayPolicy.computePortraitPlayerHeightBounds(
            containerWidthDp = maxWidth.value,
            containerHeightDp = maxHeight.value,
            videoWidth = state.videoWidth,
            videoHeight = state.videoHeight,
            mode = state.aspectMode,
        )
        val expandedPx = with(density) { bounds.expandedDp.dp.toPx() }.coerceAtLeast(1f)
        val minPlayingPx = with(density) { bounds.minPlayingDp.dp.toPx() }.coerceIn(1f, expandedPx)
        val minimizedPx = with(density) { bounds.minimizedDp.dp.toPx() }.coerceIn(1f, minPlayingPx)
        val effectivePlaying = (state.playing || state.playWhenReady) && !state.ended && state.error == null
        val minAllowedPx = if (effectivePlaying) minPlayingPx else minimizedPx
        var portraitHeightPx by remember { mutableFloatStateOf(expandedPx) }
        var prevMinPlayingPx by remember { mutableFloatStateOf(minPlayingPx) }
        var prevMinimizedPx by remember { mutableFloatStateOf(minimizedPx) }
        var settleJob by remember { mutableStateOf<Job?>(null) }
        var userDragging by remember { mutableStateOf(false) }
        val latestExpandedPx by rememberUpdatedState(expandedPx)
        val latestMinPlayingPx by rememberUpdatedState(minPlayingPx)
        val latestMinimizedPx by rememberUpdatedState(minimizedPx)
        val latestMinAllowedPx by rememberUpdatedState(minAllowedPx)
        val latestEffectivePlaying by rememberUpdatedState(effectivePlaying)

        fun isDetailsAtTop() =
            detailsListState.firstVisibleItemIndex == 0 && detailsListState.firstVisibleItemScrollOffset == 0

        fun animateHeightTo(targetPx: Float, durationMs: Int = 220) {
            val clamped = targetPx.coerceIn(latestMinimizedPx, latestExpandedPx)
            settleJob?.cancel()
            if (abs(portraitHeightPx - clamped) <= 0.5f) {
                portraitHeightPx = clamped
                return
            }
            settleJob = scope.launch {
                animate(
                    initialValue = portraitHeightPx,
                    targetValue = clamped,
                    animationSpec = tween(durationMs, easing = FastOutSlowInEasing),
                ) { v, _ -> portraitHeightPx = v }
            }
        }

        LaunchedEffect(expandedPx, minPlayingPx, minimizedPx) {
            val wasMin = portraitHeightPx <= prevMinimizedPx + 4f && !effectivePlaying
            val wasShrunk = portraitHeightPx <= prevMinPlayingPx + 4f && !isDetailsAtTop()
            prevMinPlayingPx = minPlayingPx
            prevMinimizedPx = minimizedPx
            if (!theater && !inPip && !userDragging) {
                animateHeightTo(
                    when {
                        wasMin -> minimizedPx
                        wasShrunk -> minPlayingPx
                        else -> expandedPx
                    },
                )
            } else {
                settleJob?.cancel()
                portraitHeightPx = expandedPx
            }
        }
        LaunchedEffect(index, theater, inPip) {
            if (!theater && !inPip) {
                animateHeightTo(expandedPx)
            } else {
                settleJob?.cancel()
                portraitHeightPx = expandedPx
            }
        }
        LaunchedEffect(effectivePlaying) {
            if (effectivePlaying && !theater && !inPip && portraitHeightPx < minPlayingPx - 1f) {
                animateHeightTo(if (isDetailsAtTop()) expandedPx else minPlayingPx, durationMs = 240)
            }
        }

        val collapseScroll = remember(detailsListState) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y == 0f) return Offset.Zero
                    if (source == NestedScrollSource.UserInput) {
                        userDragging = true
                        settleJob?.cancel()
                    }
                    val step = PlaybackDisplayPolicy.consumePortraitPreScroll(
                        deltaY = available.y,
                        currentHeightPx = portraitHeightPx,
                        minAllowedHeightPx = latestMinAllowedPx,
                        expandedHeightPx = latestExpandedPx,
                        listAtTop = isDetailsAtTop(),
                        allowDownwardFlingExpand = source == NestedScrollSource.UserInput ||
                            portraitHeightPx > latestMinAllowedPx + 1f,
                    )
                    if (step.consumedY != 0f) {
                        settleJob?.cancel()
                        portraitHeightPx = step.nextHeightPx
                        return Offset(0f, step.consumedY)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                    val step = PlaybackDisplayPolicy.consumePortraitPostScroll(
                        availableY = available.y,
                        currentHeightPx = portraitHeightPx,
                        expandedHeightPx = latestExpandedPx,
                    )
                    if (step.consumedY != 0f) {
                        settleJob?.cancel()
                        portraitHeightPx = step.nextHeightPx
                        return Offset(0f, step.consumedY)
                    }
                    return Offset.Zero
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    userDragging = false
                    val target = PlaybackDisplayPolicy.computePortraitSettleTargetPx(
                        currentHeightPx = portraitHeightPx,
                        velocityY = available.y,
                        isPlaying = latestEffectivePlaying,
                        listAtTop = isDetailsAtTop(),
                        expandedHeightPx = latestExpandedPx,
                        minPlayingHeightPx = latestMinPlayingPx,
                        minimizedHeightPx = latestMinimizedPx,
                    )
                    if (abs(target - portraitHeightPx) > 1f) animateHeightTo(target)
                    return Velocity.Zero
                }
            }
        }

        val clampedHeightPx = portraitHeightPx.coerceIn(minimizedPx, expandedPx)
        val minimizedFraction = if (theater || inPip) {
            0f
        } else {
            PlaybackDisplayPolicy.computeMinimizedFraction(clampedHeightPx, minPlayingPx, minimizedPx)
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (theater || inPip) {
                        Modifier
                    } else {
                        Modifier
                            .background(currentSurfaceColor(SurfaceLevel.PAGE))
                            .statusBarsPadding()
                    },
                ),
        ) {
            VideoSurface(
                state = state,
                item = item,
                theater = theater,
                inPip = inPip,
                backgroundPlay = backgroundPlay,
                episodeCount = videos.size,
                activity = activity,
                minimizedFraction = minimizedFraction,
                back = { if (theater) leaveTheater() else onClose() },
                external = external,
                onFullscreen = { if (theater) leaveTheater() else fullscreen = true },
                onEnterPip = enterPip,
                onToggleBackgroundPlay = { backgroundPlay = !backgroundPlay },
                onNext = next?.let { { switchTo(safeIndex + 1) } },
                onRetry = {
                    if (state.lastErrorCode == PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK) {
                        state.withoutSidecars = true
                        state.mutedCaptions = true
                    } else {
                        state.withoutSidecars = library.subtitlesFor(item).isNotEmpty()
                    }
                    retry++
                },
                onResumeFromMinimized = {
                    if (state.ended) player.seekTo(0L)
                    player.play()
                    state.touch++
                    animateHeightTo(if (isDetailsAtTop()) expandedPx else minPlayingPx, durationMs = 260)
                },
                onExpandFromMinimized = {
                    animateHeightTo(if (isDetailsAtTop()) expandedPx else minPlayingPx, durationMs = 240)
                },
                onMinimizedDragDelta = { dy ->
                    userDragging = true
                    settleJob?.cancel()
                    portraitHeightPx = (portraitHeightPx + dy).coerceIn(latestMinimizedPx, latestExpandedPx)
                },
                onMinimizedDragEnd = { drag ->
                    userDragging = false
                    val expandTarget = if (isDetailsAtTop()) latestExpandedPx else latestMinPlayingPx
                    animateHeightTo(
                        if (drag > (expandTarget - latestMinimizedPx) * 0.22f) expandTarget else latestMinimizedPx,
                    )
                },
                modifier = if (theater || inPip) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .height(with(density) { clampedHeightPx.toDp() })
                },
            )
            if (!theater && !inPip) {
                VideoDetails(
                    state = state,
                    video = item,
                    videos = videos,
                    index = safeIndex,
                    autoNext = autoNext,
                    onAutoNext = { autoNext = it },
                    backgroundPlay = backgroundPlay,
                    onToggleBackgroundPlay = { backgroundPlay = !backgroundPlay },
                    onEnterPip = enterPip,
                    onPick = ::switchTo,
                    listState = detailsListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .nestedScroll(collapseScroll),
                )
            }
        }
    }
    if (!inPip) {
        state.menu?.let { menu ->
            VideoOptions(
                menu = menu,
                state = state,
                video = item,
                videos = videos,
                currentIndex = safeIndex,
                onPickEpisode = ::switchTo,
            ) { state.menu = null }
        }
    }
}

@Composable
private fun FullscreenWindow(activity: Activity?, enabled: Boolean, rotate: Boolean) {
    DisposableEffect(activity, enabled, rotate) {
        if (!enabled || activity == null) return@DisposableEffect onDispose {}
        val original = activity.requestedOrientation
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        val behavior = controller.systemBarsBehavior
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        if (rotate) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            if (rotate) activity.requestedOrientation = original
            controller.systemBarsBehavior = behavior
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
private fun VideoSurface(
    state: VideoState,
    item: FileItem,
    theater: Boolean,
    inPip: Boolean,
    backgroundPlay: Boolean,
    episodeCount: Int,
    activity: Activity?,
    minimizedFraction: Float,
    back: () -> Unit,
    external: () -> Unit,
    onFullscreen: () -> Unit,
    onEnterPip: () -> Unit,
    onToggleBackgroundPlay: () -> Unit,
    onNext: (() -> Unit)?,
    onRetry: () -> Unit,
    onResumeFromMinimized: () -> Unit,
    onExpandFromMinimized: () -> Unit,
    onMinimizedDragDelta: (Float) -> Unit,
    onMinimizedDragEnd: (Float) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val player = state.player
    val haptics = LocalHapticFeedback.current
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember(audioManager) {
        audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }
    val videoGroups = state.tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
    val showUnsupported = PlaybackDisplayPolicy.shouldShowUnsupportedVideoOverlay(
        hasVideoTrackGroups = videoGroups.isNotEmpty(),
        anyVideoGroupSupported = videoGroups.any { it.isSupported },
        anyVideoGroupSelected = videoGroups.any { it.isSelected },
        firstFrameRendered = state.firstFrameRendered,
        videoDecoderName = state.videoDecoderName,
        videoWidth = state.videoWidth,
        videoHeight = state.videoHeight,
        isBuffering = state.buffering,
        explicitError = state.error,
    )
    val error = if (showUnsupported) (state.error ?: stringResource(R.string.video_err_codec)) else null
    val resizeMode = when (state.aspectMode) {
        VideoAspectMode.FILL_CROP -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        VideoAspectMode.STRETCH, VideoAspectMode.RATIO_16_9, VideoAspectMode.RATIO_4_3 ->
            AspectRatioFrameLayout.RESIZE_MODE_FILL
        VideoAspectMode.ADAPTIVE, VideoAspectMode.ORIGINAL -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    val edgeGuardPx = with(LocalDensity.current) { 28.dp.toPx() }
    val latestMinFrac by rememberUpdatedState(minimizedFraction)
    val showNormalChrome = minimizedFraction < 0.05f
    val displayScale = if (inPip) 1f else state.zoomScale
    val displayOffset = if (inPip) Offset.Zero else state.zoomOffset

    Box(modifier.background(Color.Black).clipToBounds()) {
        val viewModifier = if (inPip) {
            Modifier.fillMaxSize()
        } else {
            when (state.aspectMode) {
                VideoAspectMode.RATIO_16_9 -> Modifier
                    .align(Alignment.Center)
                    .aspectRatio(16f / 9f)
                VideoAspectMode.RATIO_4_3 -> Modifier
                    .align(Alignment.Center)
                    .aspectRatio(4f / 3f)
                else -> Modifier.fillMaxSize()
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = displayScale,
                    scaleY = displayScale,
                    translationX = displayOffset.x,
                    translationY = displayOffset.y,
                ),
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        useController = false
                        setEnableComposeSurfaceSyncWorkaround(true)
                    }
                },
                update = { v ->
                    v.player = player
                    v.resizeMode = resizeMode
                    v.keepScreenOn = state.playing
                    v.subtitleView?.setApplyEmbeddedFontSizes(state.subtitleSize == 1)
                    v.subtitleView?.setFractionalTextSize(
                        when (state.subtitleSize) {
                            0 -> 0.048f
                            2 -> 0.08f
                            else -> 0.062f
                        },
                    )
                    v.subtitleView?.setBottomPaddingFraction(
                        if (!inPip && state.controls && !state.locked) {
                            if (theater) 0.20f else 0.24f
                        } else {
                            0.08f
                        },
                    )
                },
                onRelease = { it.player = null },
                modifier = viewModifier,
            )
        }
        if (!inPip) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(state, error) {
                            detectTapGestures(
                                onTap = {
                                    if (latestMinFrac <= 0.2f) {
                                        state.controls = !state.controls
                                        state.touch++
                                    }
                                },
                                onDoubleTap = { pt ->
                                    if (state.locked || error != null || latestMinFrac > 0.2f) {
                                        return@detectTapGestures
                                    }
                                    when {
                                        pt.x < size.width / 3f -> {
                                            player.seekBack()
                                            state.flashHud(
                                                GestureHud.Flash(
                                                    label = AppStrings.get(R.string.video_seek_back_10),
                                                    isForward = false,
                                                ),
                                            )
                                        }
                                        pt.x > size.width * 2f / 3f -> {
                                            player.seekForward()
                                            state.flashHud(
                                                GestureHud.Flash(
                                                    label = AppStrings.get(R.string.video_seek_fwd_10),
                                                    isForward = true,
                                                ),
                                            )
                                        }
                                        else -> {
                                            val willPlay = !(player.playWhenReady && !state.ended)
                                            state.toggle()
                                            state.flashHud(
                                                GestureHud.Flash(
                                                    label = AppStrings.get(
                                                        if (willPlay) R.string.video_hud_resume else R.string.media_paused,
                                                    ),
                                                    isPlaying = willPlay,
                                                ),
                                            )
                                        }
                                    }
                                    state.controls = true
                                    state.touch++
                                },
                                onLongPress = {
                                    if (!state.locked &&
                                        error == null &&
                                        latestMinFrac <= 0.2f &&
                                        state.zoomScale <= 1.03f
                                    ) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        state.startLongPressBoost()
                                    }
                                },
                                onPress = {
                                    try {
                                        tryAwaitRelease()
                                    } finally {
                                        state.stopLongPressBoost()
                                    }
                                },
                            )
                        }
                        .pointerInput(state, error, activity, maxVolume) {
                            val slop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (state.locked || error != null || latestMinFrac > 0.2f) {
                                    return@awaitEachGesture
                                }
                                val startPos = down.position
                                val nearVEdge = startPos.y < edgeGuardPx || startPos.y > size.height - edgeGuardPx
                                val nearHEdge = startPos.x < edgeGuardPx || startPos.x > size.width - edgeGuardPx
                                var mode = VideoDragMode.NONE
                                var dx = 0f
                                var dy = 0f
                                var seekStart = 0L
                                var seekDur = 0L
                                var seekDx = 0f
                                var seekTarget = 0L
                                var seekCancelled = false
                                var brightness = (
                                    activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f }
                                        ?: runCatching {
                                            Settings.System.getInt(
                                                context.contentResolver,
                                                Settings.System.SCREEN_BRIGHTNESS,
                                            ) / 255f
                                        }.getOrDefault(0.5f)
                                    ).coerceIn(0.02f, 1f)
                                var volFrac = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() /
                                    maxVolume
                                try {
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val pressed = ev.changes.filter { it.pressed }
                                        if (pressed.isEmpty()) break
                                        if (pressed.size >= 2) {
                                            if (mode == VideoDragMode.SEEK) {
                                                seekCancelled = true
                                                state.gestureSeekPositionMs = null
                                                state.gestureHud = null
                                            }
                                            mode = VideoDragMode.ZOOM_PAN
                                            state.stopLongPressBoost()
                                            val nextScale = (state.zoomScale * ev.calculateZoom()).coerceIn(1f, 4f)
                                            val maxX = size.width * (nextScale - 1f) / 2f
                                            val maxY = size.height * (nextScale - 1f) / 2f
                                            val pan = ev.calculatePan()
                                            state.zoomScale = nextScale
                                            state.zoomOffset = if (nextScale <= 1.01f) {
                                                Offset.Zero
                                            } else {
                                                Offset(
                                                    x = (state.zoomOffset.x + pan.x).coerceIn(-maxX, maxX),
                                                    y = (state.zoomOffset.y + pan.y).coerceIn(-maxY, maxY),
                                                )
                                            }
                                            ev.changes.forEach { it.consume() }
                                            continue
                                        }
                                        val ch = pressed.first()
                                        val d = ch.position - ch.previousPosition
                                        if (mode == VideoDragMode.ZOOM_PAN) {
                                            if (state.zoomScale > 1.02f) {
                                                val maxX = size.width * (state.zoomScale - 1f) / 2f
                                                val maxY = size.height * (state.zoomScale - 1f) / 2f
                                                state.zoomOffset = Offset(
                                                    x = (state.zoomOffset.x + d.x).coerceIn(-maxX, maxX),
                                                    y = (state.zoomOffset.y + d.y).coerceIn(-maxY, maxY),
                                                )
                                                ch.consume()
                                            }
                                            continue
                                        }
                                        if (mode == VideoDragMode.NONE) {
                                            dx += d.x
                                            dy += d.y
                                            val ax = abs(dx)
                                            val ay = abs(dy)
                                            when {
                                                state.zoomScale > 1.04f && (ax > slop || ay > slop) -> {
                                                    mode = VideoDragMode.ZOOM_PAN
                                                    state.stopLongPressBoost()
                                                    ch.consume()
                                                }
                                                !nearHEdge && startPos.y >= edgeGuardPx && ax > slop && ax > ay * 1.25f -> {
                                                    val dur = player.duration
                                                    if (dur > 0L && player.isCurrentMediaItemSeekable) {
                                                        state.stopLongPressBoost()
                                                        mode = VideoDragMode.SEEK
                                                        seekStart = player.currentPosition.coerceIn(0L, dur)
                                                        seekDur = dur
                                                        seekDx = 0f
                                                        seekTarget = seekStart
                                                        state.gestureSeekPositionMs = seekTarget
                                                        state.gestureHud = GestureHud.Seek(
                                                            positionMs = seekTarget,
                                                            durationMs = seekDur,
                                                            deltaMs = 0L,
                                                        )
                                                        ch.consume()
                                                    }
                                                }
                                                !nearVEdge && ay > slop && ay > ax * 1.25f -> {
                                                    state.stopLongPressBoost()
                                                    mode = if (startPos.x < size.width / 2f) {
                                                        VideoDragMode.BRIGHTNESS
                                                    } else {
                                                        VideoDragMode.VOLUME
                                                    }
                                                    ch.consume()
                                                }
                                            }
                                            continue
                                        }
                                        val step = -d.y / (size.height.coerceAtLeast(1) * 0.72f)
                                        when (mode) {
                                            VideoDragMode.BRIGHTNESS -> {
                                                brightness = (brightness + step).coerceIn(0.02f, 1f)
                                                activity?.window?.let { w ->
                                                    w.attributes = w.attributes.apply { screenBrightness = brightness }
                                                }
                                                state.gestureHud = GestureHud.Brightness(brightness)
                                                ch.consume()
                                            }
                                            VideoDragMode.VOLUME -> {
                                                volFrac = (volFrac + step).coerceIn(0f, 1f)
                                                audioManager.setStreamVolume(
                                                    AudioManager.STREAM_MUSIC,
                                                    (volFrac * maxVolume).roundToInt(),
                                                    0,
                                                )
                                                state.gestureHud = GestureHud.Volume(volFrac)
                                                ch.consume()
                                            }
                                            VideoDragMode.SEEK -> {
                                                seekDx += d.x
                                                seekTarget = PlaybackDisplayPolicy.computeHorizontalSeekTargetMs(
                                                    startPositionMs = seekStart,
                                                    durationMs = seekDur,
                                                    dragDeltaPx = seekDx,
                                                    containerWidthPx = size.width.toFloat(),
                                                )
                                                state.gestureSeekPositionMs = seekTarget
                                                state.gestureHud = GestureHud.Seek(
                                                    positionMs = seekTarget,
                                                    durationMs = seekDur,
                                                    deltaMs = seekTarget - seekStart,
                                                )
                                                ch.consume()
                                            }
                                            VideoDragMode.NONE, VideoDragMode.ZOOM_PAN -> Unit
                                        }
                                    }
                                    if (mode == VideoDragMode.SEEK && !seekCancelled && seekDur > 0L) {
                                        player.seekTo(seekTarget)
                                        state.touch++
                                    }
                                } finally {
                                    if (mode == VideoDragMode.BRIGHTNESS ||
                                        mode == VideoDragMode.VOLUME ||
                                        mode == VideoDragMode.SEEK
                                    ) {
                                        state.gestureHud = null
                                    }
                                    if (mode == VideoDragMode.SEEK) state.gestureSeekPositionMs = null
                                    if (state.zoomScale in 1f..1.04f) state.resetZoom()
                                }
                            }
                        },
                )
                AnimatedVisibility(
                    visible = state.gestureHud != null && showNormalChrome,
                    enter = fadeIn(tween(90)),
                    exit = fadeOut(tween(150)),
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    state.gestureHud?.let { VideoGestureHudPill(it) }
                }
                (state.gestureHud as? GestureHud.Seek)
                    ?.takeIf { it.durationMs > 0L && !state.controls && showNormalChrome && error == null }
                    ?.let { seekHud ->
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(Color.White.copy(alpha = 0.24f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth((seekHud.positionMs.toFloat() / seekHud.durationMs).coerceIn(0f, 1f))
                                    .fillMaxHeight()
                                    .background(AppTheme.colorScheme.primary),
                            )
                        }
                    }
                AnimatedVisibility(
                    visible = state.zoomScale > 1.04f && !state.locked && error == null && showNormalChrome,
                    enter = fadeIn(tween(120)),
                    exit = fadeOut(tween(160)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .then(if (theater) Modifier.safeDrawingPadding() else Modifier)
                        .padding(bottom = if (state.controls) (if (theater) 92.dp else 48.dp) else AppSpace.space14),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .background(Color.Black.copy(alpha = 0.72f))
                            .clickable {
                                state.resetZoom()
                                state.touch++
                            }
                            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space6),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ZoomOutMap,
                            contentDescription = stringResource(R.string.img_reset_zoom_cd),
                            tint = Color.White,
                            modifier = Modifier.size(AppSpace.space16),
                        )
                        Text(
                            text = stringResource(
                                R.string.video_zoom_reset_fmt,
                                String.format(Locale.US, "%.1f", state.zoomScale),
                            ),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily)
                                .toTabular(),
                            color = Color.White,
                        )
                    }
                }
                AnimatedVisibility(
                    visible = state.longPressBoosting && showNormalChrome,
                    enter = fadeIn(tween(120)),
                    exit = fadeOut(tween(160)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .then(if (theater) Modifier.safeDrawingPadding() else Modifier)
                        .padding(top = AppSpace.space16),
                ) {
                    Row(
                        modifier = Modifier
                            .background(Color.Black.copy(alpha = 0.70f), AppShapes.Full)
                            .padding(horizontal = AppSpace.space14, vertical = AppSpace.space6),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FastForward,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(AppSpace.space18),
                        )
                        Text(
                            text = stringResource(R.string.video_boost_fmt, speedLabel(state.activeBoostSpeed)),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = Color.White,
                        )
                    }
                }
                AnimatedVisibility(
                    visible = state.resumeBannerMs != null &&
                        !state.longPressBoosting &&
                        error == null &&
                        showNormalChrome,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(220)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .then(if (theater) Modifier.safeDrawingPadding() else Modifier)
                        .padding(start = AppSpace.space12, bottom = if (state.controls) 56.dp else AppSpace.space12),
                ) {
                    state.resumeBannerMs?.let { resumedAt ->
                        Row(
                            modifier = Modifier
                                .background(Color.Black.copy(alpha = 0.72f), AppShapes.Full)
                                .padding(start = AppSpace.space12, end = AppSpace.space6, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.audio_resumed_at,
                                    FileFormatters.formatDuration(resumedAt),
                                ),
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = Color.White,
                            )
                            TextButton(
                                onClick = { state.onRestartFromStart?.invoke() },
                                contentPadding = PaddingValues(horizontal = AppSpace.space8),
                                modifier = Modifier.height(28.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.audio_restart_from_start),
                                    style = AppText.CAPTION1.style(
                                        emphasized = true,
                                        fontFamily = AppTheme.fontFamily,
                                    ),
                                    color = AppTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
                if (state.buffering && error == null && showNormalChrome) {
                    LoadingIndicator(Modifier.align(Alignment.Center))
                }
                if (error != null && showNormalChrome) {
                    val detailsLabel = stringResource(R.string.video_error_details_label)
                    val copiedMsg = stringResource(R.string.video_error_copied)
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(
                                start = AppSpace.space16,
                                end = AppSpace.space16,
                                top = if (theater) 0.dp else AppSpace.space32,
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
                    ) {
                        Text(
                            text = error,
                            style = AppText.FOOTNOTE.style(emphasized = true),
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        state.errorDetail?.let {
                            Text(
                                text = it,
                                style = AppText.CAPTION2.style(fontFamily = FontFamily.Monospace),
                                color = Color.White.copy(alpha = 0.82f),
                                textAlign = TextAlign.Center,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = onRetry) {
                                Text(stringResource(R.string.common_retry), color = Color.White)
                            }
                            if (state.errorTrace != null) {
                                TextButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as
                                            android.content.ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText(detailsLabel, state.errorTrace))
                                        Toast.makeText(context, copiedMsg, Toast.LENGTH_SHORT).show()
                                    },
                                ) {
                                    Text(
                                        text = stringResource(R.string.video_copy_details),
                                        color = Color.White.copy(alpha = 0.9f),
                                    )
                                }
                            }
                            Button(onClick = external) {
                                Text(stringResource(R.string.video_external_play))
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visible = theater && state.controls && error == null,
                    enter = fadeIn(tween(AppDurations.SHORT_MS)),
                    exit = fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .safeDrawingPadding()
                        .padding(end = AppSpace.space16),
                ) {
                    IconButton(
                        onClick = {
                            state.locked = !state.locked
                            state.controls = true
                            state.touch++
                        },
                        modifier = Modifier
                            .size(AppSpace.space40)
                            .background(Color.Black.copy(alpha = 0.52f), AppShapes.Full),
                    ) {
                        Icon(
                            imageVector = if (state.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = stringResource(
                                if (state.locked) R.string.video_unlock_cd else R.string.video_lock_cd,
                            ),
                            tint = if (state.locked) AppTheme.colorScheme.primary else Color.White,
                            modifier = Modifier.size(AppSpace.space20),
                        )
                    }
                }
                AnimatedVisibility(
                    visible = ((state.controls && !state.locked) || error != null || state.ended) && showNormalChrome,
                    enter = fadeIn(tween(AppDurations.SHORT_MS)),
                    exit = fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Black.copy(alpha = 0.58f),
                                        Color.Transparent,
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.80f),
                                    ),
                                ),
                            )
                            .then(if (theater) Modifier.safeDrawingPadding() else Modifier),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = if (theater) AppSpace.space4 else 0.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = back) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.common_back),
                                    tint = Color.White,
                                )
                            }
                            if (theater) {
                                Text(
                                    text = item.name,
                                    modifier = Modifier.weight(1f),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = AppText.CALLOUT.style(emphasized = true),
                                )
                                TheaterStatusBadge(context)
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            IconButton(onClick = onToggleBackgroundPlay) {
                                Icon(
                                    imageVector = Icons.Rounded.Headphones,
                                    contentDescription = stringResource(
                                        if (backgroundPlay) R.string.video_bg_off_cd else R.string.video_bg_on_cd,
                                    ),
                                    tint = if (backgroundPlay) AppTheme.colorScheme.primary else Color.White,
                                )
                            }
                            IconButton(onClick = onEnterPip) {
                                Icon(
                                    imageVector = Icons.Rounded.PictureInPictureAlt,
                                    contentDescription = stringResource(R.string.video_pip_cd),
                                    tint = Color.White,
                                )
                            }
                            IconButton(onClick = external) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = stringResource(R.string.audio_open_external_cd),
                                    tint = Color.White,
                                )
                            }
                        }
                        if (error == null) {
                            if (!state.playing && !state.buffering) {
                                IconButton(
                                    onClick = state::toggle,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(AppSizes.videoButton)
                                        .background(Color.Black.copy(alpha = 0.48f), AppShapes.Full),
                                ) {
                                    Icon(
                                        imageVector = if (state.ended) Icons.Rounded.Replay else Icons.Rounded.PlayArrow,
                                        contentDescription = stringResource(
                                            if (state.ended) R.string.video_replay else R.string.video_hud_resume,
                                        ),
                                        modifier = Modifier.size(AppSpace.space34),
                                        tint = Color.White,
                                    )
                                }
                            }
                            VideoTransport(
                                state = state,
                                theater = theater,
                                episodeCount = episodeCount,
                                onNext = onNext,
                                onFullscreen = onFullscreen,
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        }
                    }
                }
                if (!theater && !inPip && minimizedFraction > 0.01f) {
                    val barBgAlpha = ((minimizedFraction - 0.12f) / 0.88f).coerceIn(0f, 1f)
                    val barContentAlpha = ((minimizedFraction - 0.30f) / 0.70f).coerceIn(0f, 1f)
                    val scheme = AppTheme.colorScheme
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(currentSurfaceColor(SurfaceLevel.CARD).copy(alpha = barBgAlpha))
                            .pointerInput(onMinimizedDragDelta, onMinimizedDragEnd) {
                                var dragY = 0f
                                detectVerticalDragGestures(
                                    onDragStart = { dragY = 0f },
                                    onVerticalDrag = { c, d ->
                                        c.consume()
                                        dragY += d
                                        onMinimizedDragDelta(d)
                                    },
                                    onDragEnd = { onMinimizedDragEnd(dragY) },
                                    onDragCancel = { onMinimizedDragEnd(dragY) },
                                )
                            }
                            .clickable(
                                enabled = barContentAlpha > 0.5f,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onExpandFromMinimized,
                            ),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = AppSpace.space4)
                                .graphicsLayer { alpha = barContentAlpha },
                        ) {
                            IconButton(
                                onClick = back,
                                modifier = Modifier.align(Alignment.CenterStart),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.common_back),
                                    tint = scheme.onSurface,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .clip(AppShapes.Full)
                                    .background(scheme.primaryContainer.copy(alpha = 0.78f))
                                    .clickable(enabled = barContentAlpha > 0.5f, onClick = onResumeFromMinimized)
                                    .padding(horizontal = AppSpace.space16, vertical = AppSpace.space8),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                            ) {
                                Icon(
                                    imageVector = if (state.ended) Icons.Rounded.Replay else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = scheme.onPrimaryContainer,
                                    modifier = Modifier.size(AppSpace.space20),
                                )
                                Text(
                                    text = stringResource(
                                        if (state.ended) R.string.video_replay else R.string.video_resume_playing,
                                    ),
                                    style = AppText.SUBHEADLINE.style(
                                        emphasized = true,
                                        fontFamily = AppTheme.fontFamily,
                                    ),
                                    color = scheme.onPrimaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        HorizontalDivider(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .graphicsLayer { alpha = barContentAlpha * 0.45f },
                            color = scheme.outlineVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HudMeterBar(fraction: Float, fillColor: Color, width: Dp, height: Dp = 4.dp) {
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .background(Color.White.copy(alpha = 0.30f), AppShapes.Full),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .background(fillColor, AppShapes.Full),
        )
    }
}

@Composable
private fun VideoGestureHudPill(hud: GestureHud) {
    val timeStyle = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular()
    when (hud) {
        is GestureHud.Seek -> Column(
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.78f), AppShapes.Lg)
                .padding(horizontal = AppSpace.space18, vertical = AppSpace.space10),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
            ) {
                Icon(
                    imageVector = if (hud.deltaMs >= 0L) Icons.Rounded.FastForward else Icons.Rounded.FastRewind,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(AppSpace.space18),
                )
                Text(
                    text = FileFormatters.formatDuration(hud.positionMs),
                    style = AppText.CALLOUT.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = "/ ${FileFormatters.formatDuration(hud.durationMs)}",
                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily).toTabular(),
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Text(
                text = PlaybackDisplayPolicy.formatSeekDelta(hud.deltaMs),
                style = timeStyle,
                color = if (hud.deltaMs == 0L) Color.White.copy(alpha = 0.72f) else AppTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false,
            )
            HudMeterBar(
                fraction = if (hud.durationMs > 0L) hud.positionMs.toFloat() / hud.durationMs else 0f,
                fillColor = AppTheme.colorScheme.primary,
                width = 140.dp,
                height = 3.dp,
            )
        }
        is GestureHud.Brightness, is GestureHud.Volume -> {
            val fraction = if (hud is GestureHud.Brightness) hud.fraction else (hud as GestureHud.Volume).fraction
            val icon = if (hud is GestureHud.Brightness) {
                Icons.Rounded.BrightnessHigh
            } else {
                when {
                    fraction <= 0.01f -> Icons.AutoMirrored.Rounded.VolumeOff
                    fraction < 0.5f -> Icons.AutoMirrored.Rounded.VolumeDown
                    else -> Icons.AutoMirrored.Rounded.VolumeUp
                }
            }
            Row(
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.72f), AppShapes.Full)
                    .padding(horizontal = AppSpace.space16, vertical = AppSpace.space10),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
            ) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(AppSpace.space20))
                HudMeterBar(
                    fraction = fraction,
                    fillColor = if (hud is GestureHud.Brightness) Color.White else AppTheme.colorScheme.primary,
                    width = 96.dp,
                )
                Text(
                    text = "${(fraction * 100).roundToInt()}%",
                    style = timeStyle,
                    color = Color.White,
                    modifier = Modifier.width(34.dp),
                    textAlign = TextAlign.End,
                )
            }
        }
        is GestureHud.Flash -> Row(
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.72f), AppShapes.Full)
                .padding(horizontal = AppSpace.space16, vertical = AppSpace.space10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
        ) {
            val icon = when {
                hud.isForward == true -> Icons.Rounded.FastForward
                hud.isForward == false -> Icons.Rounded.FastRewind
                hud.isPlaying == true -> Icons.Rounded.PlayArrow
                else -> Icons.Rounded.Pause
            }
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(AppSpace.space20))
            Text(
                text = hud.label,
                style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = Color.White,
            )
        }
    }
}

@Composable
private fun TheaterStatusBadge(context: Context) {
    var clock by remember { mutableStateOf("") }
    var batteryPct by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            clock = fmt.format(Date())
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let { i ->
                val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (l >= 0 && s > 0) batteryPct = (l * 100) / s
            }
            delay(30_000L)
        }
    }
    Row(
        modifier = Modifier.padding(horizontal = AppSpace.space6),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
    ) {
        if (clock.isNotEmpty()) {
            Text(
                text = clock,
                style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily).toTabular(),
                color = Color.White.copy(alpha = 0.85f),
            )
        }
        if (batteryPct >= 0) {
            Text(
                text = "$batteryPct%",
                style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily).toTabular(),
                color = Color.White.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun VideoTransport(
    state: VideoState,
    theater: Boolean,
    episodeCount: Int,
    onNext: (() -> Unit)?,
    onFullscreen: () -> Unit,
    modifier: Modifier,
) {
    val player = state.player
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var scrubPosition by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.coerceAtLeast(0)
            delay(250)
        }
    }
    val gestureSeekMs = state.gestureSeekPositionMs
    val progress = when {
        gestureSeekMs != null && duration > 0L -> (gestureSeekMs.toFloat() / duration).coerceIn(0f, 1f)
        state.scrubbing -> scrubPosition
        duration > 0L -> (position.toFloat() / duration).coerceIn(0f, 1f)
        else -> 0f
    }
    val displayPosMs = when {
        gestureSeekMs != null -> gestureSeekMs
        state.scrubbing -> (scrubPosition * duration).toLong()
        else -> position
    }
    val seekEnabled = duration > 0 && player.isCurrentMediaItemSeekable
    val timeStyle = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily).toTabular()
    val timeWidth = if (duration >= 3_600_000L) 60.dp else 46.dp
    val seekbar: @Composable (Modifier) -> Unit = { m ->
        VideoSeekbar(
            progress = progress,
            enabled = seekEnabled,
            scrubbing = state.scrubbing,
            onSeekTo = { f ->
                player.seekTo((duration * f).toLong())
                scrubPosition = f
                state.touch++
            },
            onScrubStart = { f ->
                state.scrubbing = true
                scrubPosition = f
                state.touch++
            },
            onScrubChange = { scrubPosition = it },
            onScrubEnd = {
                player.seekTo((duration * scrubPosition).toLong())
                state.scrubbing = false
                state.touch++
            },
            onScrubCancel = { state.scrubbing = false },
            modifier = m,
        )
    }
    val playPauseNext: @Composable RowScope.() -> Unit = {
        IconButton(onClick = state::toggle) {
            Icon(
                imageVector = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(if (state.playing) R.string.media_pause else R.string.media_play),
                tint = Color.White,
            )
        }
        if (onNext != null) {
            IconButton(onClick = onNext) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.video_next_video_cd),
                    tint = Color.White,
                )
            }
        }
    }

    if (theater) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpace.space12, vertical = AppSpace.space4),
        ) {
            Text(
                text = "${FileFormatters.formatDuration(displayPosMs)} / ${FileFormatters.formatDuration(duration)}",
                style = timeStyle,
                color = Color.White.copy(alpha = 0.90f),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = AppSpace.space8),
            )
            seekbar(
                Modifier
                    .fillMaxWidth()
                    .height(AppSpace.space28)
                    .padding(horizontal = AppSpace.space8),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                playPauseNext()
                Spacer(Modifier.weight(1f))
                if (episodeCount > 1) {
                    TheaterTextAction(stringResource(R.string.video_menu_episodes)) {
                        state.choose(VideoMenu.EPISODES)
                    }
                }
                TheaterTextAction(stringResource(R.string.video_menu_audio)) { state.choose(VideoMenu.AUDIO) }
                TheaterTextAction(stringResource(R.string.video_menu_captions)) { state.choose(VideoMenu.CAPTIONS) }
                TheaterTextAction(speedLabel(state.speed)) { state.choose(VideoMenu.SPEED) }
                TheaterTextAction(stringResource(state.aspectMode.shortLabelRes)) { state.choose(VideoMenu.ASPECT) }
                IconButton(onClick = onFullscreen) {
                    Icon(
                        imageVector = Icons.Rounded.FullscreenExit,
                        contentDescription = stringResource(R.string.video_exit_fs_cd),
                        tint = Color.White,
                    )
                }
            }
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(end = AppSpace.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            playPauseNext()
            Text(
                text = FileFormatters.formatDuration(displayPosMs),
                style = timeStyle,
                color = Color.White,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.End,
                modifier = Modifier.width(timeWidth),
            )
            seekbar(
                Modifier
                    .weight(1f)
                    .height(AppSpace.space32)
                    .padding(horizontal = AppSpace.space10),
            )
            Text(
                text = FileFormatters.formatDuration(duration),
                style = timeStyle,
                color = Color.White,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Start,
                modifier = Modifier.width(timeWidth),
            )
            IconButton(onClick = onFullscreen) {
                Icon(
                    imageVector = Icons.Rounded.Fullscreen,
                    contentDescription = stringResource(R.string.video_enter_fs_cd),
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun TheaterTextAction(label: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = AppSpace.space8),
        modifier = Modifier.height(AppSpace.space36),
    ) {
        Text(
            text = label,
            style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = Color.White.copy(alpha = 0.94f),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun VideoSeekbar(
    progress: Float,
    enabled: Boolean,
    scrubbing: Boolean,
    onSeekTo: (Float) -> Unit,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    onScrubCancel: () -> Unit,
    modifier: Modifier,
) {
    // Keep pointerInput callbacks fresh across episode switches so duration never goes stale.
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val latestOnScrubStart by rememberUpdatedState(onScrubStart)
    val latestOnScrubChange by rememberUpdatedState(onScrubChange)
    val latestOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val latestOnScrubCancel by rememberUpdatedState(onScrubCancel)
    DisposableEffect(enabled) { onDispose { latestOnScrubCancel() } }
    val thumbScale by animateFloatAsState(
        targetValue = if (scrubbing) 1.28f else 1f,
        animationSpec = tween(120),
        label = "videoThumbScale",
    )
    BoxWithConstraints(
        modifier = modifier
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                if (enabled) {
                    setProgress { target ->
                        latestOnSeekTo(target.coerceIn(0f, 1f))
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    latestOnSeekTo((offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        latestOnScrubStart((offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    },
                    onHorizontalDrag = { ch, _ ->
                        ch.consume()
                        latestOnScrubChange((ch.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    },
                    onDragEnd = { latestOnScrubEnd() },
                    onDragCancel = { latestOnScrubCancel() },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val thumbSize = AppSpace.space12
        val thumbRadiusPx = with(LocalDensity.current) { (thumbSize / 2).toPx() }
        val thumbOffsetX = ((constraints.maxWidth.toFloat() - thumbRadiusPx * 2f).coerceAtLeast(0f) * progress)
            .roundToInt()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(AppSizes.playerProgressHeight)
                .background(Color.White.copy(alpha = 0.35f), AppShapes.Full),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(AppTheme.colorScheme.primary, AppShapes.Full),
            )
        }
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbOffsetX, 0) }
                .size(thumbSize)
                .graphicsLayer(scaleX = thumbScale, scaleY = thumbScale)
                .background(Color.White, AppShapes.Full),
        )
    }
}
