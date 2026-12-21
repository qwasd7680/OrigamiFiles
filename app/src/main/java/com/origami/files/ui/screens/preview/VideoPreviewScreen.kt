@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.origami.files.ui.screens.preview

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.util.Log
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal enum class VideoMenu(val title: String) {
    AUDIO("音轨"), CAPTIONS("字幕"), SPEED("倍速"), ASPECT("画面比例"), INFO("播放信息")
}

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

    override fun onEvents(player: Player, events: Player.Events) {
        playing = player.isPlaying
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
            PlaybackException.ERROR_CODE_DECODING_FAILED -> "当前设备无法解码此视频"
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "文件已移动或不存在"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "无法连接服务器"
            PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK ->
                "播放引擎异常，可点击重试或使用外部播放"
            else -> "无法播放 · ${error.errorCodeName.removePrefix("ERROR_CODE_")}"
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
        if (!latestHistoryEnabled || durMs <= 0L) return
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
        state.ended = false
        state.withoutSidecars = false
        state.resumeBannerMs = null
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
        if (!historyEnabled) return@LaunchedEffect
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
        if (state.ended) {
            historyStore.markCompletedAsync(PlaybackHistoryStore.mediaKeyFor(item))
            if (autoNext && next != null) switchTo(index + 1)
        }
    }
    LaunchedEffect(state.controls, state.playing, state.menu, state.scrubbing, state.touch) {
        if (state.controls && state.playing && state.menu == null && !state.scrubbing) {
            delay(AppDurations.VIDEO_CONTROLS_MS)
            state.controls = false
        }
    }
    val external = { player.pause(); onExternal(item) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val landscape = maxWidth > maxHeight
        var showListInLandscape by remember(landscape) { mutableStateOf(false) }
        val theater = !inPip && (fullscreen || (landscape && !showListInLandscape))
        fun leaveTheater() {
            fullscreen = false
            showListInLandscape = landscape
        }
        BackHandler(enabled = theater) { leaveTheater() }
        FullscreenWindow(activity, theater, fullscreen && !inPip)
        val targetHeightDp = PlaybackDisplayPolicy.computeAdaptivePlayerHeightDp(
            containerWidthDp = maxWidth.value,
            containerHeightDp = maxHeight.value,
            videoWidth = state.videoWidth,
            videoHeight = state.videoHeight,
            mode = state.aspectMode,
        )
        val playerHeight by animateDpAsState(
            targetValue = targetHeightDp.dp,
            animationSpec = tween(220),
            label = "adaptiveVideoHeight",
        )
        Column(Modifier.fillMaxSize().then(if (theater || inPip) Modifier else Modifier
            .background(currentSurfaceColor(SurfaceLevel.PAGE)).statusBarsPadding())) {
            VideoSurface(
                state, item, theater, inPip, backgroundPlay,
                { if (theater) leaveTheater() else onClose() }, external,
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
                modifier = if (theater || inPip) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(playerHeight),
            )
            if (!theater && !inPip) {
                VideoDetails(
                    state, item, library.videos, index, autoNext, { autoNext = it },
                    backgroundPlay = backgroundPlay,
                    onToggleBackgroundPlay = { backgroundPlay = !backgroundPlay },
                    onEnterPip = ::enterPip,
                    onPick = ::switchTo,
                )
            }
        }
    }
    if (!inPip) {
        state.menu?.let { menu ->
            VideoOptions(menu, state, item) { state.menu = null }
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
    back: () -> Unit,
    external: () -> Unit,
    onFullscreen: () -> Unit,
    onEnterPip: () -> Unit,
    onToggleBackgroundPlay: () -> Unit,
    onNext: (() -> Unit)?,
    onRetry: () -> Unit,
    modifier: Modifier,
) {
    val player = state.player
    val haptics = LocalHapticFeedback.current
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
    val error = if (showUnsupported) (state.error ?: "视频编码不受支持，可尝试外部播放器") else null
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
    Box(modifier.background(Color.Black)) {
        val viewModifier = if (inPip) {
            Modifier.fillMaxSize()
        } else when (state.aspectMode) {
            VideoAspectMode.RATIO_16_9 -> Modifier.align(Alignment.Center).aspectRatio(16f / 9f)
            VideoAspectMode.RATIO_4_3 -> Modifier.align(Alignment.Center).aspectRatio(4f / 3f)
            else -> Modifier.fillMaxSize()
        }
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
                view.subtitleView?.setBottomPaddingFraction(if (!inPip && state.controls) 0.24f else 0.08f)
            },
            onRelease = { it.player = null },
            modifier = viewModifier,
        )
        if (!inPip) Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().pointerInput(state) {
            detectTapGestures(
                onTap = { state.controls = !state.controls },
                onDoubleTap = { point ->
                    when {
                        point.x < size.width / 3f -> player.seekBack()
                        point.x > size.width * 2f / 3 -> player.seekForward()
                        else -> state.toggle()
                    }
                    state.controls = true
                    state.touch++
                },
                onLongPress = {
                    if (error == null) {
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
        })
        androidx.compose.animation.AnimatedVisibility(
            visible = state.longPressBoosting,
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
                    text = "${speedLabel(state.activeBoostSpeed)} 倍速快进中",
                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = Color.White,
                )
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = state.resumeBannerMs != null && !state.longPressBoosting && error == null,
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
                        text = "已从 ${FileFormatters.formatDuration(resumedAt)} 续播",
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = Color.White,
                    )
                    TextButton(
                        onClick = { state.onRestartFromStart?.invoke() },
                        contentPadding = PaddingValues(horizontal = AppSpace.space8, vertical = 0.dp),
                        modifier = Modifier.height(28.dp),
                    ) {
                        Text(
                            text = "从头播放",
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = AppTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
        if (state.buffering && error == null) LoadingIndicator(Modifier.align(Alignment.Center))
        if (error != null) {
            val ctx = LocalContext.current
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
                    TextButton(onClick = onRetry) { Text("重试", color = Color.White) }
                    if (state.errorTrace != null) {
                        TextButton(
                            onClick = {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("播放错误详情", state.errorTrace))
                                Toast.makeText(ctx, "已复制错误详情", Toast.LENGTH_SHORT).show()
                            },
                        ) {
                            Text("复制详情", color = Color.White.copy(alpha = 0.9f))
                        }
                    }
                    Button(onClick = external) { Text("外部播放") }
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = state.controls || error != null || state.ended,
            enter = fadeIn(tween(AppDurations.SHORT_MS)),
            exit = fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
        ) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.78f)),
            )).then(if (theater) Modifier.safeDrawingPadding() else Modifier)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White) }
                    if (theater) Text(item.name, Modifier.weight(1f), Color.White, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = AppText.CALLOUT.style(true))
                    else Spacer(Modifier.weight(1f))
                    if (theater) {
                        IconButton(onClick = { state.choose(VideoMenu.AUDIO) }) { Icon(Icons.Rounded.Audiotrack, "音轨", tint = Color.White) }
                        IconButton(onClick = { state.choose(VideoMenu.CAPTIONS) }) { Icon(Icons.Rounded.Subtitles, "字幕", tint = Color.White) }
                        IconButton(onClick = { state.choose(VideoMenu.ASPECT) }) { Icon(Icons.Rounded.AspectRatio, "画面比例", tint = Color.White) }
                        TextButton(onClick = { state.choose(VideoMenu.SPEED) }) { Text(speedLabel(state.speed), color = Color.White) }
                    }
                    IconButton(onClick = onToggleBackgroundPlay) {
                        Icon(
                            Icons.Rounded.Headphones,
                            if (backgroundPlay) "关闭后台播放" else "开启后台播放",
                            tint = if (backgroundPlay) AppTheme.colorScheme.primary else Color.White,
                        )
                    }
                    IconButton(onClick = onEnterPip) {
                        Icon(Icons.Rounded.PictureInPictureAlt, "小窗播放", tint = Color.White)
                    }
                    IconButton(onClick = external) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, "外部播放器打开", tint = Color.White) }
                }
                if (error == null) {
                    if (!state.playing && !state.buffering) {
                        IconButton(
                            onClick = state::toggle,
                            modifier = Modifier.align(Alignment.Center).size(AppSizes.videoButton)
                                .background(Color.Black.copy(alpha = 0.48f), AppShapes.Full),
                        ) {
                            Icon(if (state.ended) Icons.Rounded.Replay else Icons.Rounded.PlayArrow,
                                if (state.ended) "重播" else "继续播放", Modifier.size(AppSpace.space34), tint = Color.White)
                        }
                    }
                    VideoTransport(state, theater, onNext, onFullscreen, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        }
    }
}

@Composable
private fun VideoTransport(
    state: VideoState,
    theater: Boolean,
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
    val progress = if (state.scrubbing) scrubPosition else if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val seekEnabled = duration > 0 && player.isCurrentMediaItemSeekable
    val timeWidth = if (duration >= 3_600_000L) 60.dp else 46.dp
    val timeStyle = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily).toTabular()
    val thumbScale by animateFloatAsState(
        targetValue = if (state.scrubbing) 1.28f else 1f,
        animationSpec = tween(120),
        label = "videoThumbScale",
    )
    Row(
        modifier.fillMaxWidth().padding(end = AppSpace.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = state::toggle) {
            Icon(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (state.playing) "暂停" else "播放", tint = Color.White)
        }
        if (onNext != null) IconButton(onClick = onNext) {
            Icon(Icons.Rounded.SkipNext, "下一个视频", tint = Color.White)
        }
        Text(
            text = FileFormatters.formatDuration(if (state.scrubbing) (progress * duration).toLong() else position),
            style = timeStyle,
            color = Color.White,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.End,
            modifier = Modifier.width(timeWidth),
        )
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .height(32.dp)
                .padding(horizontal = AppSpace.space10)
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                    if (seekEnabled) {
                        setProgress { target ->
                            val clamped = target.coerceIn(0f, 1f)
                            player.seekTo((duration * clamped).toLong())
                            state.touch++
                            true
                        }
                    }
                }
                .pointerInput(seekEnabled, duration) {
                    if (!seekEnabled) return@pointerInput
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        player.seekTo((duration * frac).toLong())
                        scrubPosition = frac
                        state.touch++
                    }
                }
                .pointerInput(seekEnabled, duration) {
                    if (!seekEnabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            state.scrubbing = true
                            scrubPosition = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            state.touch++
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            scrubPosition = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            player.seekTo((duration * scrubPosition).toLong())
                            state.scrubbing = false
                            state.touch++
                        },
                        onDragCancel = {
                            state.scrubbing = false
                        },
                    )
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            val thumbSize = AppSpace.space12
            val trackWidthPx = constraints.maxWidth.toFloat()
            val thumbRadiusPx = with(androidx.compose.ui.platform.LocalDensity.current) { (thumbSize / 2).toPx() }
            val usablePx = (trackWidthPx - thumbRadiusPx * 2f).coerceAtLeast(0f)
            val thumbOffsetX = (usablePx * progress).roundToInt()

            // Inactive track centered strictly on midline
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
            // Thumb dot centered strictly on the same horizontal midline as the track
            Box(
                Modifier
                    .offset { IntOffset(thumbOffsetX, 0) }
                    .size(thumbSize)
                    .graphicsLayer(scaleX = thumbScale, scaleY = thumbScale)
                    .background(Color.White, AppShapes.Full),
            )
        }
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
            Icon(if (theater) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                if (theater) "退出全屏" else "全屏", tint = Color.White)
        }
    }
}
