@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.origami.files.ui.screens.preview

import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import com.origami.files.R
import com.origami.files.i18n.AppStrings

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.origami.files.media.ActivePlaybackNotification
import com.origami.files.media.PlaybackBridge
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.origami.files.data.AudioLibrary
import com.origami.files.data.AudioMetadataLoader
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.ParsedLyrics
import com.origami.files.data.PlaybackHistoryRetention
import com.origami.files.data.PlaybackHistoryStore
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.ResolvedAudioMetadata
import com.origami.files.ui.components.FileTypeBadge
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.DashboardText
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.ShadowLevel
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.origamiShadow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.random.Random

private enum class AudioLoopMode(@StringRes val labelRes: Int) {
    LIST(R.string.repeat_list),
    SINGLE(R.string.repeat_single),
    SHUFFLE(R.string.repeat_shuffle);

    val label: String get() = AppStrings.get(labelRes)
}

@Composable
fun MediaPreviewScreen(
    initial: FileItem,
    library: AudioLibrary,
    remoteFiles: RemoteFiles,
    historyStore: PlaybackHistoryStore,
    historyEnabled: Boolean = true,
    historyRetentionDays: Int = PlaybackHistoryRetention.DAYS_30.days,
    onClose: () -> Unit,
    onOpenExternal: ((FileItem) -> Unit)? = null,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val tracks = remember(library) { library.tracks.ifEmpty { listOf(initial) } }
    var trackIndex by remember(initial.path) {
        mutableIntStateOf(tracks.indexOfFirst { it.path == initial.path }.coerceAtLeast(0))
    }
    val item = tracks[trackIndex.coerceIn(0, tracks.lastIndex)]
    val latestItem by rememberUpdatedState(item)
    val latestHistoryEnabled by rememberUpdatedState(historyEnabled)
    val latestRetentionDays by rememberUpdatedState(historyRetentionDays)

    // Audio player prefers bundled FFmpeg extension decoders (ALAC, FLAC, Opus, Vorbis, AC-3, E-AC-3, TrueHD, DTS)
    val player = remember { newMediaPlayer(context, preferExtensionDecoders = true) }

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(item.isRemoteSmb) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    var seekSyncNonce by remember { mutableIntStateOf(0) }
    var resumeBannerMs by remember(item.path) { mutableStateOf<Long?>(null) }

    var loopMode by remember { mutableStateOf(AudioLoopMode.LIST) }
    var showLyricsFull by remember { mutableStateOf(false) }
    var showPlaylistSheet by remember { mutableStateOf(false) }

    var audioFormatSummary by remember { mutableStateOf<String?>(null) }
    var decoderLabel by remember { mutableStateOf<String?>(null) }
    var playerMetaTitle by remember { mutableStateOf<String?>(null) }
    var playerMetaArtist by remember { mutableStateOf<String?>(null) }
    var playerMetaAlbum by remember { mutableStateOf<String?>(null) }
    var playerArtworkBytes by remember { mutableStateOf<ByteArray?>(null) }

    var resolvedMeta by remember(item.path) {
        mutableStateOf(
            ResolvedAudioMetadata(
                title = item.name.substringBeforeLast('.'),
                artist = null,
                album = null,
                artworkBitmap = null,
                ambientColorArgb = null,
                artworkSourceLabel = null,
                lyrics = ParsedLyrics(emptyList(), isSynced = false),
            ),
        )
    }

    fun flushProgress(targetItem: FileItem, posMs: Long, durMs: Long) {
        if (!latestHistoryEnabled || durMs <= 0L) return
        historyStore.recordProgressAsync(
            mediaKey = PlaybackHistoryStore.mediaKeyFor(targetItem),
            title = targetItem.name,
            positionMs = posMs.coerceAtLeast(0L),
            durationMs = durMs,
            isVideo = false,
            retentionDays = latestRetentionDays,
        )
    }

    fun selectTrack(nextIndex: Int) {
        if (tracks.isEmpty()) return
        val wrapped = ((nextIndex % tracks.size) + tracks.size) % tracks.size
        if (wrapped != trackIndex) {
            flushProgress(item, player.currentPosition, player.duration)
        }
        trackIndex = wrapped
    }

    fun advanceTrack(manual: Boolean) {
        if (!manual) {
            historyStore.markCompletedAsync(PlaybackHistoryStore.mediaKeyFor(item))
        }
        if (tracks.size <= 1) {
            if (!manual && loopMode == AudioLoopMode.SINGLE) {
                player.seekTo(0L)
                player.play()
                seekSyncNonce++
            }
            return
        }
        when (loopMode) {
            AudioLoopMode.SINGLE -> {
                if (manual) selectTrack(trackIndex + 1) else {
                    player.seekTo(0L)
                    player.play()
                    seekSyncNonce++
                }
            }
            AudioLoopMode.SHUFFLE -> {
                var next = Random.nextInt(tracks.size)
                if (next == trackIndex) next = (trackIndex + 1) % tracks.size
                selectTrack(next)
            }
            AudioLoopMode.LIST -> selectTrack(trackIndex + 1)
        }
    }

    fun previousTrack() {
        if (player.currentPosition > 3_500L || tracks.size <= 1) {
            player.seekTo(0L)
            positionMs = 0L
            seekSyncNonce++
        } else {
            selectTrack(trackIndex - 1)
        }
    }

    // Audio playback defaults to native background audio playback (no PiP window)
    LaunchedEffect(Unit) {
        PlaybackBridge.clearPipSpec()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) {
                    flushProgress(latestItem, player.currentPosition, player.duration)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorMessage = null
                } else if (playbackState == Player.STATE_ENDED) {
                    advanceTrack(manual = false)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val activeAudio = tracks.groups
                    .asSequence()
                    .filter { it.type == C.TRACK_TYPE_AUDIO }
                    .flatMap { g -> (0 until g.length).asSequence().filter { g.isTrackSelected(it) }.map { g.getTrackFormat(it) } }
                    .firstOrNull()
                if (activeAudio != null) {
                    audioFormatSummary = buildList {
                        codecLabel(activeAudio.sampleMimeType, activeAudio.codecs)
                            .takeIf { it.isNotBlank() }?.let { add(it) }
                        if (activeAudio.sampleRate > 0) {
                            val khz = activeAudio.sampleRate / 1000f
                            val khzText = if (khz % 1f == 0f) "${khz.toInt()} kHz" else String.format("%.1f kHz", khz)
                            add(khzText)
                        }
                        when (activeAudio.channelCount) {
                            1 -> add(AppStrings.get(R.string.audio_ch_mono))
                            2 -> add(AppStrings.get(R.string.audio_ch_stereo))
                            in 3..Int.MAX_VALUE -> add(AppStrings.get(R.string.audio_ch_n, activeAudio.channelCount))
                        }
                    }.joinToString(" · ").takeIf { it.isNotBlank() }
                }
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() }?.let { playerMetaTitle = it }
                mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() }?.let { playerMetaArtist = it }
                mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }?.let { playerMetaAlbum = it }
                mediaMetadata.artworkData?.takeIf { it.isNotEmpty() }?.let { playerArtworkBytes = it }
            }

            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.e("MediaPreview", "onPlayerError code=${error.errorCodeName}(${error.errorCode})", error)
                isBuffering = false
                errorMessage = AppStrings.get(R.string.audio_unsupported_err, error.errorCodeName.removePrefix("ERROR_CODE_"))
            }
        }
        val analytics = object : AnalyticsListener {
            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                decoderLabel = if (decoderName.contains("ffmpeg", ignoreCase = true)) "FFmpeg" else AppStrings.get(R.string.audio_decoder_system)
            }
        }
        player.addListener(listener)
        player.addAnalyticsListener(analytics)
        onDispose {
            flushProgress(latestItem, player.currentPosition, player.duration)
            PlaybackBridge.syncBackgroundService(context, null)
            PlaybackBridge.clearControls()
            player.removeAnalyticsListener(analytics)
            player.removeListener(listener)
            player.release()
        }
    }

    // Flush playback history when app goes to background (do NOT pause audio)
    DisposableEffect(owner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                flushProgress(latestItem, player.currentPosition, player.duration)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    SideEffect {
        PlaybackBridge.registerControls(
            onToggle = { if (player.isPlaying) player.pause() else player.play() },
            onPlay = { player.play() },
            onPause = { player.pause() },
            onPrev = if (tracks.size > 1) ::previousTrack else null,
            onNext = if (tracks.size > 1) ({ advanceTrack(manual = true) }) else null,
            onSeekTo = { target ->
                val clamped = if (durationMs > 0L) target.coerceIn(0L, durationMs) else target.coerceAtLeast(0L)
                player.seekTo(clamped)
                positionMs = clamped
                seekSyncNonce++
            },
            onStop = {
                flushProgress(latestItem, player.currentPosition, player.duration)
                PlaybackBridge.syncBackgroundService(context, null)
                player.pause()
                onClose()
            },
        )
    }

    // Load media source (and auto-resume from saved history if enabled) whenever active track changes
    LaunchedEffect(item.path) {
        errorMessage = null
        isBuffering = item.isRemoteSmb
        positionMs = 0L
        durationMs = 0L
        resumeBannerMs = null
        audioFormatSummary = null
        decoderLabel = null
        playerMetaTitle = null
        playerMetaArtist = null
        playerMetaAlbum = null
        playerArtworkBytes = null

        val mediaKey = PlaybackHistoryStore.mediaKeyFor(item)
        val savedPosMs = if (historyEnabled) {
            withContext(Dispatchers.IO) {
                historyStore.loadResumePosition(mediaKey, historyRetentionDays)
            }
        } else {
            null
        }
        val source = mediaSource(context, item, remoteFiles)
        if (savedPosMs != null && savedPosMs >= PlaybackHistoryStore.MIN_SAVE_POSITION_MS) {
            player.setMediaSource(source, savedPosMs)
            positionMs = savedPosMs
            resumeBannerMs = savedPosMs
        } else {
            player.setMediaSource(source)
        }
        player.prepare()
        player.play()
        seekSyncNonce++
    }

    // Auto-dismiss resume prompt banner
    LaunchedEffect(resumeBannerMs) {
        if (resumeBannerMs != null) {
            delay(4_500L)
            resumeBannerMs = null
        }
    }

    // Periodically persist playback progress while playing
    LaunchedEffect(item.path, isPlaying, historyEnabled, historyRetentionDays) {
        if (!historyEnabled || !isPlaying) return@LaunchedEffect
        while (true) {
            delay(5_000L)
            flushProgress(item, player.currentPosition, player.duration)
        }
    }

    // Load embedded tags + same-folder lyrics & album cover asynchronously
    LaunchedEffect(item.path) {
        resolvedMeta = AudioMetadataLoader.loadForTrack(item, library, remoteFiles)
    }

    // Supplement cover art from Media3 stream metadata if pure tag reader didn't find embedded/folder cover
    LaunchedEffect(playerArtworkBytes, resolvedMeta.artworkBitmap) {
        val raw = playerArtworkBytes
        if (raw != null && resolvedMeta.artworkBitmap == null) {
            val decoded = withContext(Dispatchers.IO) {
                val bmp = AudioMetadataLoader.decodeSampledBitmap(raw, maxDim = 720)
                bmp to bmp?.let(AudioMetadataLoader::extractAmbientColor)
            }
            if (decoded.first != null) {
                resolvedMeta = resolvedMeta.copy(
                    artworkBitmap = decoded.first,
                    ambientColorArgb = decoded.second,
                    artworkSourceLabel = AppStrings.get(R.string.audio_source_embedded_cover),
                )
            }
        }
    }

    // Position ticker (150ms for smooth synced lyrics highlighting)
    LaunchedEffect(player) {
        while (true) {
            if (!scrubbing) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
            }
            durationMs = player.duration.coerceAtLeast(0L)
            delay(150L)
        }
    }

    val displayTitle = resolvedMeta.title.takeIf { it.isNotBlank() && it != item.name.substringBeforeLast('.') }
        ?: playerMetaTitle
        ?: resolvedMeta.title
    val displayArtist = resolvedMeta.artist ?: playerMetaArtist
    val displayAlbum = resolvedMeta.album ?: playerMetaAlbum
    val displaySubtitle = listOfNotNull(displayArtist, displayAlbum).joinToString(" · ").ifBlank {
        buildString {
            if (item.isRemoteSmb) {
                append(AppStrings.get(R.string.audio_remote_stream_prefix, (item.remoteProtocol ?: RemoteProtocol.SMB).label))
            }
            append(FileFormatters.formatBytes(item.sizeBytes))
        }
    }

    val lyrics = resolvedMeta.lyrics
    val activeLyricIndex = remember(lyrics, positionMs) { lyrics.activeIndexAt(positionMs) }

    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val baseBg = currentSurfaceColor(SurfaceLevel.PAGE)
    val rawAmbient = resolvedMeta.ambientColorArgb?.let { Color(it) } ?: scheme.primary
    val animatedAmbient by animateColorAsState(
        targetValue = rawAmbient,
        animationSpec = tween(durationMillis = 520),
        label = "audioAmbientColor",
    )

    // Keep background MediaSession foreground service synced while audio player is open.
    // Intentionally NOT keyed on positionMs (150ms ticker); Android MediaSession interpolates smoothly.
    val hasDuration = durationMs > 0L
    LaunchedEffect(
        displayTitle,
        displayArtist,
        displayAlbum,
        displaySubtitle,
        resolvedMeta.artworkBitmap,
        isPlaying,
        hasDuration,
        tracks.size,
        seekSyncNonce,
    ) {
        PlaybackBridge.clearPipSpec()
        PlaybackBridge.syncBackgroundService(
            context,
            ActivePlaybackNotification(
                title = displayTitle,
                subtitle = displaySubtitle,
                isPlaying = isPlaying,
                hasPrev = tracks.size > 1,
                hasNext = tracks.size > 1,
                isVideo = false,
                artist = displayArtist,
                album = displayAlbum,
                artwork = resolvedMeta.artworkBitmap,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.coerceAtLeast(0L),
                playbackSpeed = player.playbackParameters.speed,
            ),
        )
    }

    val backdropBrush = remember(animatedAmbient, baseBg, isDark) {
        Brush.verticalGradient(
            colors = listOf(
                animatedAmbient.copy(alpha = if (isDark) 0.34f else 0.18f),
                animatedAmbient.copy(alpha = if (isDark) 0.14f else 0.07f),
                baseBg,
            ),
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics(mergeDescendants = false) { isTraversalGroup = true }
            .pointerInput(Unit) {}
            .background(baseBg)
            .background(backdropBrush),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space16, vertical = AppSpace.space12),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                GlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    onClick = onClose,
                    useLiveBlur = false,
                )

                // Center pill: track count / source
                Box(
                    modifier = Modifier
                        .clip(AppShapes.Full)
                        .background(currentSurfaceColor(SurfaceLevel.INSET).copy(alpha = 0.72f))
                        .clickable { showLyricsFull = !showLyricsFull }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (showLyricsFull) Icons.Rounded.Album else Icons.Rounded.Lyrics,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (showLyricsFull) stringResource(R.string.audio_toggle_cover) else if (lyrics.lines.isNotEmpty()) stringResource(R.string.audio_toggle_lyrics) else "${trackIndex + 1} / ${tracks.size}",
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                    }
                }

                if (onOpenExternal != null) {
                    GlassCircleButton(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = stringResource(R.string.audio_open_external_cd),
                        onClick = {
                            player.pause()
                            onOpenExternal(item)
                        },
                        useLiveBlur = false,
                    )
                } else {
                    Spacer(Modifier.size(40.dp))
                }
            }

            // Middle Interactive Stage: Cover Mode <-> Full-Screen Synced Lyrics Mode (MG Aide inspired)
            AnimatedContent(
                targetState = showLyricsFull,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                label = "audioStageMode",
            ) { lyricsExpanded ->
                if (!lyricsExpanded) {
                    CoverStageContent(
                        bitmap = resolvedMeta.artworkBitmap,
                        title = displayTitle,
                        subtitle = displaySubtitle,
                        specBadge = buildList {
                            if (item.isRemoteSmb) add((item.remoteProtocol ?: RemoteProtocol.SMB).label)
                            audioFormatSummary?.let { add(it) }
                            decoderLabel?.let { add(it) }
                        }.joinToString(" · "),
                        isPlaying = isPlaying && !isBuffering,
                        lyrics = lyrics,
                        activeLyricIndex = activeLyricIndex,
                        onToggleLyrics = { showLyricsFull = true },
                    )
                } else {
                    LyricsStageContent(
                        bitmap = resolvedMeta.artworkBitmap,
                        title = displayTitle,
                        subtitle = displaySubtitle,
                        lyrics = lyrics,
                        activeLyricIndex = activeLyricIndex,
                        onBackToCover = { showLyricsFull = false },
                        onSeekTo = { targetMs ->
                            player.seekTo(targetMs)
                            positionMs = targetMs
                            seekSyncNonce++
                            if (!player.isPlaying) player.play()
                        },
                    )
                }
            }

            // Bottom Seekbar + Liquid-Glass Transport Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space24, vertical = AppSpace.space12),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val displayFraction = if (scrubbing) {
                    scrubFraction
                } else if (durationMs > 0L) {
                    (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }

                Slider(
                    value = displayFraction,
                    onValueChange = { fraction ->
                        scrubbing = true
                        scrubFraction = fraction
                        if (durationMs > 0L) {
                            positionMs = (fraction * durationMs).toLong()
                        }
                    },
                    onValueChangeFinished = {
                        if (durationMs > 0L) {
                            val target = (scrubFraction * durationMs).toLong().coerceIn(0L, durationMs)
                            player.seekTo(target)
                            positionMs = target
                            seekSyncNonce++
                        }
                        scrubbing = false
                    },
                    enabled = durationMs > 0L,
                    colors = SliderDefaults.colors(
                        thumbColor = scheme.primary,
                        activeTrackColor = scheme.primary,
                        inactiveTrackColor = scheme.onSurface.copy(alpha = 0.16f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = FileFormatters.formatDuration(positionMs),
                        style = DashboardText.label(AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${trackIndex + 1} / ${tracks.size}",
                        style = DashboardText.label(AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                    Text(
                        text = FileFormatters.formatDuration(durationMs),
                        style = DashboardText.label(AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.height(AppSpace.space14))

                GlassSurface(shape = AppShapes.Full, preset = GlassPreset.PILL, useLiveBlur = false) {
                    Row(
                        modifier = Modifier.padding(horizontal = AppSpace.space12, vertical = AppSpace.space8),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        IconButton(
                            onClick = {
                                loopMode = when (loopMode) {
                                    AudioLoopMode.LIST -> AudioLoopMode.SINGLE
                                    AudioLoopMode.SINGLE -> AudioLoopMode.SHUFFLE
                                    AudioLoopMode.SHUFFLE -> AudioLoopMode.LIST
                                }
                            },
                        ) {
                            Icon(
                                imageVector = when (loopMode) {
                                    AudioLoopMode.LIST -> Icons.Rounded.Repeat
                                    AudioLoopMode.SINGLE -> Icons.Rounded.RepeatOne
                                    AudioLoopMode.SHUFFLE -> Icons.Rounded.Shuffle
                                },
                                contentDescription = loopMode.label,
                                tint = if (loopMode == AudioLoopMode.LIST) scheme.onSurfaceVariant else scheme.primary,
                            )
                        }

                        IconButton(onClick = ::previousTrack) {
                            Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.media_prev), modifier = Modifier.size(28.dp))
                        }

                        FilledIconButton(
                            onClick = { if (player.isPlaying) player.pause() else player.play() },
                            modifier = Modifier.size(AppSpace.space56),
                            shape = AppShapes.Full,
                        ) {
                            Icon(
                                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                stringResource(if (isPlaying) R.string.media_pause else R.string.media_play),
                                modifier = Modifier.size(AppSpace.space30),
                            )
                        }

                        IconButton(onClick = { advanceTrack(manual = true) }) {
                            Icon(Icons.Rounded.SkipNext, stringResource(R.string.media_next), modifier = Modifier.size(28.dp))
                        }

                        IconButton(onClick = { showPlaylistSheet = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = stringResource(R.string.audio_playlist_cd),
                                tint = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(AppSpace.space8))
            }
        }

        // Auto-resume notification pill
        AnimatedVisibility(
            visible = resumeBannerMs != null && errorMessage == null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp),
        ) {
            resumeBannerMs?.let { resumedAt ->
                GlassSurface(shape = AppShapes.Full, preset = GlassPreset.PILL, useLiveBlur = false) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.audio_resumed_at, FileFormatters.formatDuration(resumedAt)),
                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.audio_restart_from_start),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.primary,
                            modifier = Modifier
                                .clip(AppShapes.Full)
                                .clickable {
                                    player.seekTo(0L)
                                    positionMs = 0L
                                    resumeBannerMs = null
                                    seekSyncNonce++
                                    historyStore.markCompletedAsync(PlaybackHistoryStore.mediaKeyFor(item))
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }

        // Buffering overlay for remote streams
        if (isBuffering && errorMessage == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                GlassSurface(shape = AppShapes.Xl, preset = GlassPreset.PILL, useLiveBlur = false) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LoadingIndicator(modifier = Modifier.size(24.dp))
                        Text(
                            text = if (item.isRemoteSmb) stringResource(R.string.audio_buffering_remote, (item.remoteProtocol ?: RemoteProtocol.SMB).label) else stringResource(R.string.common_loading),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                    }
                }
            }
        }

        // Playback error overlay with external player fallback
        errorMessage?.let { err ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.84f))
                    .padding(horizontal = AppSpace.space32),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicOff,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.78f),
                        modifier = Modifier.size(AppSpace.space48),
                    )
                    Text(
                        text = err,
                        style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                        color = Color.White.copy(alpha = 0.92f),
                        textAlign = TextAlign.Center,
                    )
                    if (onOpenExternal != null) {
                        Button(
                            onClick = { onOpenExternal(item) },
                            shape = AppShapes.Full,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(AppSpace.space18))
                            Spacer(Modifier.size(AppSpace.space6))
                            Text(stringResource(R.string.audio_open_external_btn))
                        }
                    }
                }
            }
        }
    }

    if (showPlaylistSheet) {
        AudioPlaylistSheet(
            tracks = tracks,
            activeIndex = trackIndex,
            onSelect = { idx ->
                selectTrack(idx)
                showPlaylistSheet = false
            },
            onDismiss = { showPlaylistSheet = false },
        )
    }
}

@Composable
private fun CoverStageContent(
    bitmap: Bitmap?,
    title: String,
    subtitle: String,
    specBadge: String,
    isPlaying: Boolean,
    lyrics: ParsedLyrics,
    activeLyricIndex: Int,
    onToggleLyrics: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val coverScale by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.93f,
        animationSpec = AppSprings.cardPress(),
        label = "albumCoverScale",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = AppSpace.space24),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // Album Art Card (tap to switch to synced lyrics view)
        Box(
            modifier = Modifier
                .size(256.dp)
                .graphicsLayer {
                    scaleX = coverScale
                    scaleY = coverScale
                }
                .origamiShadow(AppShapes.CardMobile, ShadowLevel.E2, isDark)
                .clip(AppShapes.CardMobile)
                .background(currentSurfaceColor(SurfaceLevel.CARD))
                .clickable(onClick = onToggleLyrics),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
                Image(
                    bitmap = imageBitmap,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                FileTypeBadge(category = FileCategory.AUDIO, size = 96.dp)
            }
        }

        Spacer(Modifier.height(AppSpace.space24))

        Text(
            text = title,
            style = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(AppSpace.space6))
        Text(
            text = subtitle,
            style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (specBadge.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .clip(AppShapes.Full)
                    .background(scheme.primaryContainer.copy(alpha = 0.72f))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Text(
                    text = specBadge,
                    style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(AppSpace.space20))

        // Compact 2-line synced lyric preview strip (MG Aide inspired, tap to expand)
        val previewLine = when {
            lyrics.lines.isEmpty() -> null
            lyrics.isSynced && activeLyricIndex in lyrics.lines.indices -> lyrics.lines[activeLyricIndex]
            else -> lyrics.lines.firstOrNull()
        }
        val secondaryLine = when {
            previewLine?.translation != null -> previewLine.translation
            lyrics.isSynced && activeLyricIndex + 1 in lyrics.lines.indices -> lyrics.lines[activeLyricIndex + 1].text
            !lyrics.isSynced && lyrics.lines.size > 1 -> lyrics.lines[1].text
            else -> null
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AppShapes.Lg)
                .background(currentSurfaceColor(SurfaceLevel.INSET).copy(alpha = 0.55f))
                .clickable(onClick = onToggleLyrics)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (previewLine != null) {
                Text(
                    text = previewLine.text,
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!secondaryLine.isNullOrBlank()) {
                    Text(
                        text = secondaryLine,
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.audio_no_lyrics_inline),
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun LyricsStageContent(
    bitmap: Bitmap?,
    title: String,
    subtitle: String,
    lyrics: ParsedLyrics,
    activeLyricIndex: Int,
    onBackToCover: () -> Unit,
    onSeekTo: (Long) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val listState = rememberLazyListState()
    var userScrollingHoldUntil by remember { mutableLongStateOf(0L) }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            userScrollingHoldUntil = System.currentTimeMillis() + 3_000L
        }
    }

    LaunchedEffect(activeLyricIndex, lyrics.lines.size) {
        if (lyrics.isSynced && activeLyricIndex in lyrics.lines.indices) {
            if (System.currentTimeMillis() >= userScrollingHoldUntil) {
                val targetIndex = (activeLyricIndex - 2).coerceAtLeast(0)
                listState.animateScrollToItem(targetIndex)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = AppSpace.space20),
    ) {
        // Mini header with cover + title + source label (tap cover to return to Cover View)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AppShapes.Lg)
                .background(currentSurfaceColor(SurfaceLevel.INSET).copy(alpha = 0.55f))
                .clickable(onClick = onBackToCover)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(AppShapes.Md)
                    .background(currentSurfaceColor(SurfaceLevel.CARD)),
                contentAlignment = Alignment.Center,
            ) {
                if (bitmap != null) {
                    val img = remember(bitmap) { bitmap.asImageBitmap() }
                    Image(
                        bitmap = img,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Rounded.MusicNote, null, tint = scheme.primary)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOfNotNull(
                        subtitle.takeIf { it.isNotBlank() },
                        lyrics.sourceLabel.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(AppSpace.space12))

        if (lyrics.lines.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clickable(onClick = onBackToCover),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.size(44.dp),
                    )
                    Text(
                        text = stringResource(R.string.audio_no_lyrics_title),
                        style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.audio_no_lyrics_desc),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant.copy(alpha = 0.78f),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 48.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                itemsIndexed(
                    items = lyrics.lines,
                    key = { idx, line -> "${idx}_${line.timeMs ?: -1L}" },
                ) { idx, line ->
                    val isActive = lyrics.isSynced && idx == activeLyricIndex
                    val lineAlpha by animateFloatAsState(
                        targetValue = when {
                            !lyrics.isSynced -> 0.88f
                            isActive -> 1f
                            else -> 0.44f
                        },
                        animationSpec = tween(220),
                        label = "lyricAlpha",
                    )
                    val lineScale by animateFloatAsState(
                        targetValue = if (isActive) 1.04f else 1f,
                        animationSpec = AppSprings.cardPress(),
                        label = "lyricScale",
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppShapes.Md)
                            .clickable(enabled = line.timeMs != null) {
                                line.timeMs?.let(onSeekTo)
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .graphicsLayer {
                                scaleX = lineScale
                                scaleY = lineScale
                            }
                            .alpha(lineAlpha),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = line.text,
                            style = (if (isActive) AppText.TITLE2 else AppText.BODY).style(
                                emphasized = isActive,
                                fontFamily = AppTheme.fontFamily,
                            ),
                            color = if (isActive) scheme.onSurface else scheme.onSurfaceVariant,
                        )
                        if (!line.translation.isNullOrBlank()) {
                            Text(
                                text = line.translation,
                                style = (if (isActive) AppText.SUBHEADLINE else AppText.FOOTNOTE).style(
                                    fontFamily = AppTheme.fontFamily,
                                ),
                                color = if (isActive) scheme.primary else scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioPlaylistSheet(
    tracks: List<FileItem>,
    activeIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = AppShapes.SheetTop,
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.audio_folder_tracks, tracks.size),
                    style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(tracks, key = { _, t -> t.path }) { idx, track ->
                    val active = idx == activeIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppShapes.Md)
                            .background(
                                if (active) scheme.primaryContainer.copy(alpha = 0.72f)
                                else currentSurfaceColor(SurfaceLevel.CARD),
                            )
                            .clickable { onSelect(idx) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = if (active) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = if (active) scheme.primary else scheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.name.substringBeforeLast('.'),
                                style = AppText.SUBHEADLINE.style(emphasized = active, fontFamily = AppTheme.fontFamily),
                                color = if (active) scheme.onPrimaryContainer else scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${track.extension.uppercase()} · ${FileFormatters.formatBytes(track.sizeBytes)}",
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
