@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.origami.files.ui.screens.preview

import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import com.origami.files.R
import com.origami.files.i18n.AppStrings

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.PlaybackHistoryRetention
import com.origami.files.data.PlaybackHistoryStore
import com.origami.files.data.PlaybackProbeGate
import com.origami.files.data.RemoteFiles
import com.origami.files.data.VideoLibrary
import com.origami.files.media.ActivePlaybackNotification
import com.origami.files.media.PipSpec
import com.origami.files.media.PlaybackBridge
import com.origami.files.media.PlaybackDisplayPolicy
import com.origami.files.media.VideoAspectMode
import com.origami.files.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    data class Flash(val label: String, val isForward: Boolean? = null, val isPlaying: Boolean? = null) : GestureHud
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
        override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
            initializedTimestampMs: Long, initializationDurationMs: Long) {
            videoDecoderName = decoderName
        }

        override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
            initializedTimestampMs: Long, initializationDurationMs: Long) {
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

    override fun onVideoSizeChanged(videoSize: VideoSize) {
        if (videoSize.width > 0 && videoSize.height > 0) {
            videoWidth = videoSize.width
            videoHeight = videoSize.height
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        lastErrorCode = error.errorCode
        Log.e("VideoPreview", "onPlayerError code=${error.errorCodeName}(${error.errorCode})", error)
        val rootCause = generateSequence<Throwable>(error.cause) { it.cause }.lastOrNull()
        val causeLine = listOfNotNull(
            rootCause?.javaClass?.simpleName,
            rootCause?.message?.trim()?.take(160)?.takeIf { it.isNotBlank() },
        ).joinToString(": ").takeIf { it.isNotBlank() }
        val topFrame = (rootCause ?: error.cause ?: error).stackTrace
            .firstOrNull { frame ->
                !frame.className.startsWith("com.google.common.") &&
                    !frame.className.startsWith("java.lang.Thread")
            }
            ?.let { frame ->
                "${frame.className.substringAfterLast('.')}.${frame.methodName}:${frame.lineNumber}"
            }
        this.errorDetail = listOfNotNull(causeLine, topFrame).joinToString("\n").takeIf { it.isNotBlank() }
        this.errorTrace = buildString {
            appendLine("${error.errorCodeName} (${error.errorCode})")
            videoDecoderName?.let { appendLine("videoDecoder=$it") }
            audioDecoderName?.let { appendLine("audioDecoder=$it") }
            append(Log.getStackTraceString(error))
        }
        this.error = when (error.errorCode) {
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FAILED -> AppStrings.get(R.string.video_err_decode)
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> AppStrings.get(R.string.video_err_not_found)
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> AppStrings.get(R.string.video_err_network)
            PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK ->
                AppStrings.get(R.string.video_err_engine)
            else -> AppStrings.get(R.string.video_err_generic, error.errorCodeName.removePrefix("ERROR_CODE_"))
        }
        controls = true
    }

    fun toggle() {
        if (player.playWhenReady && !ended) player.pause()
        else {
            if (ended) player.seekTo(0)
            player.play()
        }
        touch++
    }

    fun choose(menu: VideoMenu) {
        this.menu = menu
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
    var index by remember { mutableIntStateOf(library.videos.indexOfFirst { it.path == initial.path }.coerceAtLeast(0)) }
    val item = library.videos[index]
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
    val next = library.videos.getOrNull(index + 1)
    val hasPrev = index > 0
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
        if (position == index || position !in library.videos.indices) return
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
    fun enterPip() {
        PlaybackBridge.updatePipSpec(
            PipSpec(
                enabled = true,
                autoEnterOnLeave = state.playing && !backgroundPlay && state.error == null,
                aspectWidth = state.videoWidth,
                aspectHeight = state.videoHeight,
                isPlaying = state.playing,
                hasPrev = hasPrev,
                hasNext = next != null,
            ),
        )
        PlaybackBridge.requestEnterPip()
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
                if (!backgroundPlay && !PlaybackBridge.isInPipMode.value) {
                    player.pause()
                }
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
            onPrev = if (hasPrev) ({ switchTo(index - 1) }) else null,
            onNext = if (next != null) ({ switchTo(index + 1) }) else null,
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
    LaunchedEffect(state.playing, state.videoWidth, state.videoHeight, state.error, backgroundPlay, hasPrev, next != null) {
        PlaybackBridge.updatePipSpec(
            PipSpec(
                enabled = true,
                autoEnterOnLeave = state.playing && !backgroundPlay && state.error == null,
                aspectWidth = state.videoWidth,
                aspectHeight = state.videoHeight,
                isPlaying = state.playing,
                hasPrev = hasPrev,
                hasNext = next != null,
            ),
        )
    }
    LaunchedEffect(backgroundPlay, item.name, state.playing, hasPrev, next != null, seekSyncNonce) {
        if (backgroundPlay) {
            PlaybackBridge.syncBackgroundService(
                context,
                ActivePlaybackNotification(
                    title = item.name,
                    subtitle = "${index + 1} / ${library.videos.size}",
                    isPlaying = state.playing,
                    hasPrev = hasPrev,
                    hasNext = next != null,
                    isVideo = true,
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs = player.duration.coerceAtLeast(0L),
                    playbackSpeed = state.speed,
                ),
            )
        } else {
            PlaybackBridge.syncBackgroundService(context, null)
        }
    }
    LaunchedEffect(state.buffering, state.firstFrameRendered, state.error, item.path) {
        val initializing = state.buffering && !state.firstFrameRendered && state.error == null
        PlaybackProbeGate.setInitializing(initializing)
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
        val resumePosMs = if (retry > 0 && lastKnownPosMs >= PlaybackHistoryStore.MIN_SAVE_POSITION_MS) {
            lastKnownPosMs
        } else if (historyEnabled) {
            withContext(Dispatchers.IO) {
                historyStore.loadResumePosition(mediaKey, historyRetentionDays)
            }
        } else {
            null
        }
        val captions = if (state.withoutSidecars) null else library
        val source = mediaSource(context, item, remoteFiles, captions)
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
            if (!state.ended) {
                flushProgress(item, pos, player.duration)
            }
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
            if (autoNext && next != null) switchTo(index + 1)
        }
    }
    LaunchedEffect(state.controls, state.playing, state.menu, state.scrubbing, state.gestureSeekPositionMs, state.touch, state.locked) {
        if (state.controls && state.playing && state.menu == null && !state.scrubbing && state.gestureSeekPositionMs == null) {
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
            activity?.window?.let { win ->
                val lp = win.attributes
                if (lp.screenBrightness >= 0f) {
                    lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    win.attributes = lp
                }
            }
        }
    }
    val external = { player.pause(); onExternal(item) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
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
        FullscreenWindow(activity, theater, fullscreen && !inPip)
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()
        val detailsListState = rememberLazyListState()
        val heightBounds = PlaybackDisplayPolicy.computePortraitPlayerHeightBounds(
            containerWidthDp = maxWidth.value,
            containerHeightDp = maxHeight.value,
            videoWidth = state.videoWidth,
            videoHeight = state.videoHeight,
            mode = state.aspectMode,
        )
        val expandedPx = with(density) { heightBounds.expandedDp.dp.toPx() }.coerceAtLeast(1f)
        val minPlayingPx = with(density) { heightBounds.minPlayingDp.dp.toPx() }.coerceIn(1f, expandedPx)
        val minimizedPx = with(density) { heightBounds.minimizedDp.dp.toPx() }.coerceIn(1f, minPlayingPx)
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

        fun isDetailsAtTop(): Boolean =
            detailsListState.firstVisibleItemIndex == 0 && detailsListState.firstVisibleItemScrollOffset == 0

        fun animatePortraitHeightTo(targetPx: Float, durationMs: Int = 220) {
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
                ) { value, _ ->
                    portraitHeightPx = value
                }
            }
        }

        LaunchedEffect(expandedPx, minPlayingPx, minimizedPx) {
            val wasMinimized = portraitHeightPx <= prevMinimizedPx + 4f && !effectivePlaying
            val wasShrunk = portraitHeightPx <= prevMinPlayingPx + 4f && !isDetailsAtTop()
            prevMinPlayingPx = minPlayingPx
            prevMinimizedPx = minimizedPx
            if (!theater && !inPip && !userDragging) {
                val nextTarget = when {
                    wasMinimized -> minimizedPx
                    wasShrunk -> minPlayingPx
                    else -> expandedPx
                }
                animatePortraitHeightTo(nextTarget, durationMs = 220)
            } else {
                settleJob?.cancel()
                portraitHeightPx = expandedPx
            }
        }
        LaunchedEffect(index, theater, inPip) {
            if (!theater && !inPip) {
                animatePortraitHeightTo(expandedPx, durationMs = 220)
            } else {
                settleJob?.cancel()
                portraitHeightPx = expandedPx
            }
        }
        LaunchedEffect(effectivePlaying) {
            if (effectivePlaying && !theater && !inPip && portraitHeightPx < minPlayingPx - 1f) {
                animatePortraitHeightTo(if (isDetailsAtTop()) expandedPx else minPlayingPx, durationMs = 240)
            }
        }

        val collapseNestedScroll = remember(detailsListState) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    val dy = available.y
                    if (dy == 0f) return Offset.Zero
                    if (source == NestedScrollSource.UserInput) {
                        userDragging = true
                        settleJob?.cancel()
                    }
                    val atTop = isDetailsAtTop()
                    val allowDownward = source == NestedScrollSource.UserInput ||
                        portraitHeightPx > latestMinAllowedPx + 1f
                    val step = PlaybackDisplayPolicy.consumePortraitPreScroll(
                        deltaY = dy,
                        currentHeightPx = portraitHeightPx,
                        minAllowedHeightPx = latestMinAllowedPx,
                        expandedHeightPx = latestExpandedPx,
                        listAtTop = atTop,
                        allowDownwardFlingExpand = allowDownward,
                    )
                    if (step.consumedY != 0f) {
                        settleJob?.cancel()
                        portraitHeightPx = step.nextHeightPx
                        return Offset(0f, step.consumedY)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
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
                    val current = portraitHeightPx
                    val target = PlaybackDisplayPolicy.computePortraitSettleTargetPx(
                        currentHeightPx = current,
                        velocityY = available.y,
                        isPlaying = latestEffectivePlaying,
                        listAtTop = isDetailsAtTop(),
                        expandedHeightPx = latestExpandedPx,
                        minPlayingHeightPx = latestMinPlayingPx,
                        minimizedHeightPx = latestMinimizedPx,
                    )
                    if (abs(target - current) > 1f) {
                        animatePortraitHeightTo(target, durationMs = 220)
                    }
                    return Velocity.Zero
                }
            }
        }

        val clampedPortraitHeightPx = portraitHeightPx.coerceIn(minimizedPx, expandedPx)
        val playerHeight = with(density) { clampedPortraitHeightPx.toDp() }
        val minimizedFraction = if (theater || inPip) 0f else {
            PlaybackDisplayPolicy.computeMinimizedFraction(
                currentHeightPx = clampedPortraitHeightPx,
                minPlayingHeightPx = minPlayingPx,
                minimizedHeightPx = minimizedPx,
            )
        }
        Column(Modifier.fillMaxSize().then(if (theater || inPip) Modifier else Modifier
            .background(currentSurfaceColor(SurfaceLevel.PAGE)).statusBarsPadding())) {
            VideoSurface(
                state, item, theater, inPip, backgroundPlay,
                episodeCount = library.videos.size,
                activity = activity,
                minimizedFraction = minimizedFraction,
                back = { if (theater) leaveTheater() else onClose() },
                external = external,
                onFullscreen = { if (theater) leaveTheater() else fullscreen = true },
                onEnterPip = ::enterPip,
                onToggleBackgroundPlay = { backgroundPlay = !backgroundPlay },
                onNext = if (next == null) null else ({ switchTo(index + 1) }),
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
                    animatePortraitHeightTo(if (isDetailsAtTop()) expandedPx else minPlayingPx, durationMs = 260)
                },
                onExpandFromMinimized = {
                    animatePortraitHeightTo(if (isDetailsAtTop()) expandedPx else minPlayingPx, durationMs = 240)
                },
                onMinimizedDragDelta = { dy ->
                    userDragging = true
                    settleJob?.cancel()
                    portraitHeightPx = (portraitHeightPx + dy).coerceIn(latestMinimizedPx, latestExpandedPx)
                },
                onMinimizedDragEnd = { totalDragY ->
                    userDragging = false
                    val expandTarget = if (isDetailsAtTop()) latestExpandedPx else latestMinPlayingPx
                    val threshold = (expandTarget - latestMinimizedPx) * 0.22f
                    val target = if (totalDragY > threshold) expandTarget else latestMinimizedPx
                    animatePortraitHeightTo(target, durationMs = 220)
                },
                modifier = if (theater || inPip) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(playerHeight),
            )
            if (!theater && !inPip) {
                VideoDetails(
                    state, item, library.videos, index, autoNext, { autoNext = it },
                    backgroundPlay = backgroundPlay,
                    onToggleBackgroundPlay = { backgroundPlay = !backgroundPlay },
                    onEnterPip = ::enterPip,
                    onPick = ::switchTo,
                    listState = detailsListState,
                    modifier = Modifier.weight(1f).fillMaxWidth().nestedScroll(collapseNestedScroll),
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
                videos = library.videos,
                currentIndex = index,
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
        val window = activity.window
        val controller = WindowCompat.getInsetsController(window, window.decorView)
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
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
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
    val playerResizeMode = when (state.aspectMode) {
        VideoAspectMode.FILL_CROP -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        VideoAspectMode.STRETCH,
        VideoAspectMode.RATIO_16_9,
        VideoAspectMode.RATIO_4_3,
        -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        VideoAspectMode.ADAPTIVE,
        VideoAspectMode.ORIGINAL,
        -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    val edgeGuardPx = with(LocalDensity.current) { 28.dp.toPx() }
    val latestMinimizedFraction by rememberUpdatedState(minimizedFraction)
    val showNormalChrome = minimizedFraction < 0.05f
    val displayScale = if (inPip) 1f else state.zoomScale
    val displayOffset = if (inPip) Offset.Zero else state.zoomOffset
    Box(modifier.background(Color.Black).clipToBounds()) {
        val viewModifier = if (inPip) {
            Modifier.fillMaxSize()
        } else when (state.aspectMode) {
            VideoAspectMode.RATIO_16_9 -> Modifier.align(Alignment.Center).aspectRatio(16f / 9f)
            VideoAspectMode.RATIO_4_3 -> Modifier.align(Alignment.Center).aspectRatio(4f / 3f)
            else -> Modifier.fillMaxSize()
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
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        useController = false
                        setEnableComposeSurfaceSyncWorkaround(true)
                    }
                },
                update = { view ->
                    view.player = player
                    view.resizeMode = playerResizeMode
                    view.keepScreenOn = state.playing
                    view.subtitleView?.setApplyEmbeddedFontSizes(state.subtitleSize == 1)
                    view.subtitleView?.setFractionalTextSize(when (state.subtitleSize) {
                        0 -> 0.048f
                        2 -> 0.08f
                        else -> 0.062f
                    })
                    view.subtitleView?.setBottomPaddingFraction(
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
        if (!inPip) Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(state, error) {
                        detectTapGestures(
                            onTap = {
                                if (latestMinimizedFraction > 0.2f) return@detectTapGestures
                                state.controls = !state.controls
                                state.touch++
                            },
                            onDoubleTap = { point ->
                                if (state.locked || error != null || latestMinimizedFraction > 0.2f) return@detectTapGestures
                                when {
                                    point.x < size.width / 3f -> {
                                        player.seekBack()
                                        state.flashHud(GestureHud.Flash(AppStrings.get(R.string.video_seek_back_10), isForward = false))
                                    }
                                    point.x > size.width * 2f / 3f -> {
                                        player.seekForward()
                                        state.flashHud(GestureHud.Flash(AppStrings.get(R.string.video_seek_fwd_10), isForward = true))
                                    }
                                    else -> {
                                        val willPlay = !(player.playWhenReady && !state.ended)
                                        state.toggle()
                                        state.flashHud(
                                            GestureHud.Flash(
                                                AppStrings.get(if (willPlay) R.string.video_hud_resume else R.string.media_paused),
                                                isPlaying = willPlay,
                                            ),
                                        )
                                    }
                                }
                                state.controls = true
                                state.touch++
                            },
                            onLongPress = {
                                if (!state.locked && error == null && latestMinimizedFraction <= 0.2f && state.zoomScale <= 1.03f) {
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
                        val touchSlop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (state.locked || error != null || latestMinimizedFraction > 0.2f) return@awaitEachGesture
                            val startPos = down.position
                            val nearVerticalEdge = startPos.y < edgeGuardPx || startPos.y > size.height - edgeGuardPx
                            val nearHorizontalEdge = startPos.x < edgeGuardPx || startPos.x > size.width - edgeGuardPx
                            var mode = VideoDragMode.NONE
                            var accumDx = 0f
                            var accumDy = 0f
                            var seekStartPosMs = 0L
                            var seekDurationMs = 0L
                            var seekDragDx = 0f
                            var seekTargetMs = 0L
                            var seekCancelled = false
                            var brightness = run {
                                val current = activity?.window?.attributes?.screenBrightness ?: -1f
                                if (current >= 0f) current.coerceIn(0.02f, 1f)
                                else runCatching {
                                    Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
                                }.getOrDefault(0.5f).coerceIn(0.02f, 1f)
                            }
                            var volumeFrac = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume.toFloat()

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) break

                                    if (pressed.size >= 2) {
                                        if (mode == VideoDragMode.SEEK) {
                                            seekCancelled = true
                                            state.gestureSeekPositionMs = null
                                            state.gestureHud = null
                                        }
                                        mode = VideoDragMode.ZOOM_PAN
                                        state.stopLongPressBoost()
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        val nextScale = (state.zoomScale * zoomChange).coerceIn(1f, 4f)
                                        val maxX = (size.width * (nextScale - 1f)) / 2f
                                        val maxY = (size.height * (nextScale - 1f)) / 2f
                                        val nextOffset = if (nextScale <= 1.01f) {
                                            Offset.Zero
                                        } else {
                                            Offset(
                                                x = (state.zoomOffset.x + panChange.x).coerceIn(-maxX, maxX),
                                                y = (state.zoomOffset.y + panChange.y).coerceIn(-maxY, maxY),
                                            )
                                        }
                                        state.zoomScale = nextScale
                                        state.zoomOffset = nextOffset
                                        event.changes.forEach { it.consume() }
                                        continue
                                    }

                                    val change = pressed.first()
                                    val delta = change.position - change.previousPosition
                                    if (mode == VideoDragMode.ZOOM_PAN) {
                                        if (state.zoomScale > 1.02f) {
                                            val maxX = (size.width * (state.zoomScale - 1f)) / 2f
                                            val maxY = (size.height * (state.zoomScale - 1f)) / 2f
                                            state.zoomOffset = Offset(
                                                x = (state.zoomOffset.x + delta.x).coerceIn(-maxX, maxX),
                                                y = (state.zoomOffset.y + delta.y).coerceIn(-maxY, maxY),
                                            )
                                            change.consume()
                                        }
                                        continue
                                    }

                                    if (mode == VideoDragMode.NONE) {
                                        accumDx += delta.x
                                        accumDy += delta.y
                                        val absX = abs(accumDx)
                                        val absY = abs(accumDy)
                                        if (state.zoomScale > 1.04f && (absX > touchSlop || absY > touchSlop)) {
                                            mode = VideoDragMode.ZOOM_PAN
                                            state.stopLongPressBoost()
                                            change.consume()
                                        } else if (
                                            !nearHorizontalEdge &&
                                            startPos.y >= edgeGuardPx &&
                                            absX > touchSlop &&
                                            absX > absY * 1.25f
                                        ) {
                                            val dur = player.duration
                                            if (dur > 0L && player.isCurrentMediaItemSeekable) {
                                                state.stopLongPressBoost()
                                                mode = VideoDragMode.SEEK
                                                seekStartPosMs = player.currentPosition.coerceIn(0L, dur)
                                                seekDurationMs = dur
                                                seekDragDx = 0f
                                                seekTargetMs = seekStartPosMs
                                                state.gestureSeekPositionMs = seekTargetMs
                                                state.gestureHud = GestureHud.Seek(
                                                    positionMs = seekTargetMs,
                                                    durationMs = seekDurationMs,
                                                    deltaMs = 0L,
                                                )
                                                change.consume()
                                            }
                                        } else if (!nearVerticalEdge && absY > touchSlop && absY > absX * 1.25f) {
                                            state.stopLongPressBoost()
                                            mode = if (startPos.x < size.width / 2f) {
                                                VideoDragMode.BRIGHTNESS
                                            } else {
                                                VideoDragMode.VOLUME
                                            }
                                            change.consume()
                                        }
                                        continue
                                    }

                                    val step = -delta.y / (size.height.coerceAtLeast(1) * 0.72f)
                                    when (mode) {
                                        VideoDragMode.BRIGHTNESS -> {
                                            brightness = (brightness + step).coerceIn(0.02f, 1f)
                                            activity?.window?.let { win ->
                                                val lp = win.attributes
                                                lp.screenBrightness = brightness
                                                win.attributes = lp
                                            }
                                            state.gestureHud = GestureHud.Brightness(brightness)
                                            change.consume()
                                        }
                                        VideoDragMode.VOLUME -> {
                                            volumeFrac = (volumeFrac + step).coerceIn(0f, 1f)
                                            audioManager.setStreamVolume(
                                                AudioManager.STREAM_MUSIC,
                                                (volumeFrac * maxVolume).roundToInt(),
                                                0,
                                            )
                                            state.gestureHud = GestureHud.Volume(volumeFrac)
                                            change.consume()
                                        }
                                        VideoDragMode.SEEK -> {
                                            seekDragDx += delta.x
                                            seekTargetMs = PlaybackDisplayPolicy.computeHorizontalSeekTargetMs(
                                                startPositionMs = seekStartPosMs,
                                                durationMs = seekDurationMs,
                                                dragDeltaPx = seekDragDx,
                                                containerWidthPx = size.width.toFloat(),
                                            )
                                            state.gestureSeekPositionMs = seekTargetMs
                                            state.gestureHud = GestureHud.Seek(
                                                positionMs = seekTargetMs,
                                                durationMs = seekDurationMs,
                                                deltaMs = seekTargetMs - seekStartPosMs,
                                            )
                                            change.consume()
                                        }
                                    }
                                }
                                if (mode == VideoDragMode.SEEK && !seekCancelled && seekDurationMs > 0L) {
                                    player.seekTo(seekTargetMs)
                                    state.touch++
                                }
                            } finally {
                                if (mode == VideoDragMode.BRIGHTNESS || mode == VideoDragMode.VOLUME || mode == VideoDragMode.SEEK) {
                                    state.gestureHud = null
                                }
                                if (mode == VideoDragMode.SEEK) {
                                    state.gestureSeekPositionMs = null
                                }
                                if (state.zoomScale in 1f..1.04f) {
                                    state.resetZoom()
                                }
                            }
                        }
                    },
            )
            androidx.compose.animation.AnimatedVisibility(
                visible = state.gestureHud != null && showNormalChrome,
                enter = fadeIn(tween(90)),
                exit = fadeOut(tween(150)),
                modifier = Modifier.align(Alignment.Center),
            ) {
                state.gestureHud?.let { hud -> VideoGestureHudPill(hud) }
            }
            val seekHud = state.gestureHud as? GestureHud.Seek
            if (seekHud != null && seekHud.durationMs > 0L && !state.controls && showNormalChrome && error == null) {
                val frac = (seekHud.positionMs.toFloat() / seekHud.durationMs.toFloat()).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.24f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(frac)
                            .fillMaxHeight()
                            .background(AppTheme.colorScheme.primary),
                    )
                }
            }
            androidx.compose.animation.AnimatedVisibility(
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
                        Icons.Rounded.ZoomOutMap,
                        contentDescription = stringResource(R.string.img_reset_zoom_cd),
                        tint = Color.White,
                        modifier = Modifier.size(AppSpace.space16),
                    )
                    Text(
                        text = stringResource(R.string.video_zoom_reset_fmt, String.format(Locale.US, "%.1f", state.zoomScale)),
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
                        color = Color.White,
                    )
                }
            }
        androidx.compose.animation.AnimatedVisibility(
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
                    Icons.Rounded.FastForward,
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
        androidx.compose.animation.AnimatedVisibility(
            visible = state.resumeBannerMs != null && !state.longPressBoosting && error == null && showNormalChrome,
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
                        text = stringResource(R.string.audio_resumed_at, FileFormatters.formatDuration(resumedAt)),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = Color.White,
                    )
                    TextButton(
                        onClick = { state.onRestartFromStart?.invoke() },
                        contentPadding = PaddingValues(horizontal = AppSpace.space8, vertical = 0.dp),
                        modifier = Modifier.height(28.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.audio_restart_from_start),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = AppTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
        if (state.buffering && error == null && showNormalChrome) LoadingIndicator(Modifier.align(Alignment.Center))
        if (error != null && showNormalChrome) {
            val ctx = LocalContext.current
            val detailsLabel = stringResource(R.string.video_error_details_label)
            val copiedMessage = stringResource(R.string.video_error_copied)
            Column(
                Modifier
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
                    error,
                    style = AppText.FOOTNOTE.style(emphasized = true),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                state.errorDetail?.let { detailText ->
                    Text(
                        detailText,
                        style = AppText.CAPTION2.style(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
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
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.common_retry), color = Color.White) }
                    if (state.errorTrace != null) {
                        TextButton(
                            onClick = {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText(detailsLabel, state.errorTrace))
                                Toast.makeText(ctx, copiedMessage, Toast.LENGTH_SHORT).show()
                            },
                        ) {
                            Text(stringResource(R.string.video_copy_details), color = Color.White.copy(alpha = 0.9f))
                        }
                    }
                    Button(onClick = external) { Text(stringResource(R.string.video_external_play)) }
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(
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
                    .size(40.dp)
                    .background(Color.Black.copy(alpha = 0.52f), AppShapes.Full),
            ) {
                Icon(
                    if (state.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    contentDescription = stringResource(if (state.locked) R.string.video_unlock_cd else R.string.video_lock_cd),
                    tint = if (state.locked) AppTheme.colorScheme.primary else Color.White,
                    modifier = Modifier.size(AppSpace.space20),
                )
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = ((state.controls && !state.locked) || error != null || state.ended) && showNormalChrome,
            enter = fadeIn(tween(AppDurations.SHORT_MS)),
            exit = fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
        ) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                listOf(Color.Black.copy(alpha = 0.58f), Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.80f)),
            )).then(if (theater) Modifier.safeDrawingPadding() else Modifier)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = if (theater) AppSpace.space4 else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back), tint = Color.White) }
                    if (theater) {
                        Text(
                            item.name,
                            Modifier.weight(1f),
                            Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = AppText.CALLOUT.style(true),
                        )
                        TheaterStatusBadge(context)
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    IconButton(onClick = onToggleBackgroundPlay) {
                        Icon(
                            Icons.Rounded.Headphones,
                            stringResource(if (backgroundPlay) R.string.video_bg_off_cd else R.string.video_bg_on_cd),
                            tint = if (backgroundPlay) AppTheme.colorScheme.primary else Color.White,
                        )
                    }
                    IconButton(onClick = onEnterPip) {
                        Icon(Icons.Rounded.PictureInPictureAlt, stringResource(R.string.video_pip_cd), tint = Color.White)
                    }
                    IconButton(onClick = external) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.audio_open_external_cd), tint = Color.White) }
                }
                if (error == null) {
                    if (!state.playing && !state.buffering) {
                        IconButton(
                            onClick = state::toggle,
                            modifier = Modifier.align(Alignment.Center).size(AppSizes.videoButton)
                                .background(Color.Black.copy(alpha = 0.48f), AppShapes.Full),
                        ) {
                            Icon(if (state.ended) Icons.Rounded.Replay else Icons.Rounded.PlayArrow,
                                stringResource(if (state.ended) R.string.video_replay else R.string.video_hud_resume), Modifier.size(AppSpace.space34), tint = Color.White)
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
            val barBg = currentSurfaceColor(SurfaceLevel.CARD)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(barBg.copy(alpha = barBgAlpha))
                    .pointerInput(onMinimizedDragDelta, onMinimizedDragEnd) {
                        var totalDragY = 0f
                        detectVerticalDragGestures(
                            onDragStart = { totalDragY = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                totalDragY += dragAmount
                                onMinimizedDragDelta(dragAmount)
                            },
                            onDragEnd = { onMinimizedDragEnd(totalDragY) },
                            onDragCancel = { onMinimizedDragEnd(totalDragY) },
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
                            Icons.AutoMirrored.Rounded.ArrowBack,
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
                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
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

@Composable
private fun VideoGestureHudPill(hud: GestureHud) {
    if (hud is GestureHud.Seek) {
        val fraction = if (hud.durationMs > 0L) (hud.positionMs.toFloat() / hud.durationMs.toFloat()).coerceIn(0f, 1f) else 0f
        val deltaText = PlaybackDisplayPolicy.formatSeekDelta(hud.deltaMs)
        Column(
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
                text = deltaText,
                style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
                color = if (hud.deltaMs == 0L) Color.White.copy(alpha = 0.72f) else AppTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false,
            )
            Box(
                Modifier
                    .width(140.dp)
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.28f), AppShapes.Full),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(AppTheme.colorScheme.primary, AppShapes.Full),
                )
            }
        }
        return
    }
    Row(
        modifier = Modifier
            .background(Color.Black.copy(alpha = 0.72f), AppShapes.Full)
            .padding(horizontal = AppSpace.space16, vertical = AppSpace.space10),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        when (hud) {
            is GestureHud.Brightness -> {
                Icon(Icons.Rounded.BrightnessHigh, null, tint = Color.White, modifier = Modifier.size(AppSpace.space20))
                Box(
                    Modifier
                        .width(96.dp)
                        .height(4.dp)
                        .background(Color.White.copy(alpha = 0.3f), AppShapes.Full),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(hud.fraction.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(Color.White, AppShapes.Full),
                    )
                }
                Text(
                    "${(hud.fraction * 100).roundToInt()}%",
                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
                    color = Color.White,
                    modifier = Modifier.width(34.dp),
                    textAlign = TextAlign.End,
                )
            }
            is GestureHud.Volume -> {
                val icon = when {
                    hud.fraction <= 0.01f -> Icons.Rounded.VolumeOff
                    hud.fraction < 0.5f -> Icons.Rounded.VolumeDown
                    else -> Icons.Rounded.VolumeUp
                }
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(AppSpace.space20))
                Box(
                    Modifier
                        .width(96.dp)
                        .height(4.dp)
                        .background(Color.White.copy(alpha = 0.3f), AppShapes.Full),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(hud.fraction.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(AppTheme.colorScheme.primary, AppShapes.Full),
                    )
                }
                Text(
                    "${(hud.fraction * 100).roundToInt()}%",
                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
                    color = Color.White,
                    modifier = Modifier.width(34.dp),
                    textAlign = TextAlign.End,
                )
            }
            is GestureHud.Flash -> {
                val icon = when {
                    hud.isForward == true -> Icons.Rounded.FastForward
                    hud.isForward == false -> Icons.Rounded.FastRewind
                    hud.isPlaying == true -> Icons.Rounded.PlayArrow
                    else -> Icons.Rounded.Pause
                }
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(AppSpace.space20))
                Text(
                    hud.label,
                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = Color.White,
                )
            }
            is GestureHud.Seek -> Unit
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
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (intent != null) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) batteryPct = (level * 100) / scale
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
        gestureSeekMs != null && duration > 0L -> (gestureSeekMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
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
    val timeWidth = if (duration >= 3_600_000L) 60.dp else 46.dp
    val timeStyle = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily).toTabular()

    if (theater) {
        Column(modifier.fillMaxWidth().padding(horizontal = AppSpace.space12, vertical = AppSpace.space4)) {
            Text(
                text = "${FileFormatters.formatDuration(displayPosMs)} / ${FileFormatters.formatDuration(duration)}",
                style = timeStyle,
                color = Color.White.copy(alpha = 0.90f),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = AppSpace.space8),
            )
            VideoSeekbar(
                progress = progress,
                enabled = seekEnabled,
                scrubbing = state.scrubbing,
                onSeekTo = { frac ->
                    player.seekTo((duration * frac).toLong())
                    scrubPosition = frac
                    state.touch++
                },
                onScrubStart = { frac ->
                    state.scrubbing = true
                    scrubPosition = frac
                    state.touch++
                },
                onScrubChange = { frac -> scrubPosition = frac },
                onScrubEnd = {
                    player.seekTo((duration * scrubPosition).toLong())
                    state.scrubbing = false
                    state.touch++
                },
                onScrubCancel = { state.scrubbing = false },
                modifier = Modifier.fillMaxWidth().height(28.dp).padding(horizontal = AppSpace.space8),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = state::toggle) {
                    Icon(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        stringResource(if (state.playing) R.string.media_pause else R.string.media_play), tint = Color.White)
                }
                if (onNext != null) IconButton(onClick = onNext) {
                    Icon(Icons.Rounded.SkipNext, stringResource(R.string.video_next_video_cd), tint = Color.White)
                }
                Spacer(Modifier.weight(1f))
                if (episodeCount > 1) {
                    TheaterTextAction(stringResource(R.string.video_menu_episodes)) { state.choose(VideoMenu.EPISODES) }
                }
                TheaterTextAction(stringResource(R.string.video_menu_audio)) { state.choose(VideoMenu.AUDIO) }
                TheaterTextAction(stringResource(R.string.video_menu_captions)) { state.choose(VideoMenu.CAPTIONS) }
                TheaterTextAction(speedLabel(state.speed)) { state.choose(VideoMenu.SPEED) }
                TheaterTextAction(stringResource(state.aspectMode.shortLabelRes)) { state.choose(VideoMenu.ASPECT) }
                IconButton(onClick = onFullscreen) {
                    Icon(Icons.Rounded.FullscreenExit, stringResource(R.string.video_exit_fs_cd), tint = Color.White)
                }
            }
        }
    } else {
        Row(
            modifier.fillMaxWidth().padding(end = AppSpace.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = state::toggle) {
                Icon(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    stringResource(if (state.playing) R.string.media_pause else R.string.media_play), tint = Color.White)
            }
            if (onNext != null) IconButton(onClick = onNext) {
                Icon(Icons.Rounded.SkipNext, stringResource(R.string.video_next_video_cd), tint = Color.White)
            }
            Text(
                text = FileFormatters.formatDuration(displayPosMs),
                style = timeStyle,
                color = Color.White,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.End,
                modifier = Modifier.width(timeWidth),
            )
            VideoSeekbar(
                progress = progress,
                enabled = seekEnabled,
                scrubbing = state.scrubbing,
                onSeekTo = { frac ->
                    player.seekTo((duration * frac).toLong())
                    scrubPosition = frac
                    state.touch++
                },
                onScrubStart = { frac ->
                    state.scrubbing = true
                    scrubPosition = frac
                    state.touch++
                },
                onScrubChange = { frac -> scrubPosition = frac },
                onScrubEnd = {
                    player.seekTo((duration * scrubPosition).toLong())
                    state.scrubbing = false
                    state.touch++
                },
                onScrubCancel = { state.scrubbing = false },
                modifier = Modifier.weight(1f).height(32.dp).padding(horizontal = AppSpace.space10),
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
                Icon(Icons.Rounded.Fullscreen, stringResource(R.string.video_enter_fs_cd), tint = Color.White)
            }
        }
    }
}

@Composable
private fun TheaterTextAction(label: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = AppSpace.space8, vertical = 0.dp),
        modifier = Modifier.height(36.dp),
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
    DisposableEffect(enabled) {
        onDispose { onScrubCancel() }
    }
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
                        onSeekTo(target.coerceIn(0f, 1f))
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    onSeekTo((offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        onScrubStart((offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        onScrubChange((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    },
                    onDragEnd = { onScrubEnd() },
                    onDragCancel = { onScrubCancel() },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val thumbSize = AppSpace.space12
        val trackWidthPx = constraints.maxWidth.toFloat()
        val thumbRadiusPx = with(androidx.compose.ui.platform.LocalDensity.current) { (thumbSize / 2).toPx() }
        val usablePx = (trackWidthPx - thumbRadiusPx * 2f).coerceAtLeast(0f)
        val thumbOffsetX = (usablePx * progress).roundToInt()

        Box(
            Modifier
                .fillMaxWidth()
                .height(AppSizes.playerProgressHeight)
                .background(Color.White.copy(alpha = 0.35f), AppShapes.Full),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(AppTheme.colorScheme.primary, AppShapes.Full),
            )
        }
        Box(
            Modifier
                .offset { IntOffset(thumbOffsetX, 0) }
                .size(thumbSize)
                .graphicsLayer(scaleX = thumbScale, scaleY = thumbScale)
                .background(Color.White, AppShapes.Full),
        )
    }
}
