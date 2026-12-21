package com.origami.files.ui.screens.preview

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.ParsedLyrics
import com.origami.files.data.RemoteProtocol
import com.origami.files.media.AudioLoopMode
import com.origami.files.media.AudioPlaybackManager
import com.origami.files.ui.components.FileTypeBadge
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.theme.AppShapes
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaPreviewScreen(
    audioManager: AudioPlaybackManager,
    keepAliveOnClose: Boolean,
    onClose: () -> Unit,
    onOpenExternal: ((FileItem) -> Unit)? = null,
) {
    val state by audioManager.state.collectAsStateWithLifecycle()
    val item = state.currentTrack ?: return
    val tracks = state.tracks.ifEmpty { listOf(item) }
    val trackIndex = state.trackIndex.coerceIn(0, tracks.lastIndex)

    var scrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    var showLyricsFull by remember { mutableStateOf(false) }
    var showPlaylistSheet by remember { mutableStateOf(false) }

    val displayPositionMs = if (scrubbing && state.durationMs > 0L) {
        (scrubFraction * state.durationMs).toLong()
    } else {
        state.positionMs
    }

    val lyrics = state.resolvedMeta.lyrics
    val activeLyricIndex = remember(lyrics, displayPositionMs) { lyrics.activeIndexAt(displayPositionMs) }

    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val baseBg = currentSurfaceColor(SurfaceLevel.PAGE)
    val rawAmbient = state.resolvedMeta.ambientColorArgb?.let { Color(it) } ?: scheme.primary
    val animatedAmbient by animateColorAsState(
        targetValue = rawAmbient,
        animationSpec = tween(durationMillis = 520),
        label = "audioAmbientColor",
    )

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
                    icon = if (keepAliveOnClose) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(if (keepAliveOnClose) R.string.player_minimize_cd else R.string.common_back),
                    onClick = onClose,
                    useLiveBlur = false,
                )

                // Center pill: cover / lyrics toggle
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
                            text = if (showLyricsFull) stringResource(R.string.audio_toggle_cover)
                            else if (lyrics.lines.isNotEmpty()) stringResource(R.string.audio_toggle_lyrics)
                            else "${trackIndex + 1} / ${tracks.size}",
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
                            audioManager.pause()
                            onOpenExternal(item)
                        },
                        useLiveBlur = false,
                    )
                } else {
                    Spacer(Modifier.size(40.dp))
                }
            }

            // Middle Interactive Stage: Cover Mode <-> Full-Screen Synced Lyrics Mode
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
                        bitmap = state.resolvedMeta.artworkBitmap,
                        title = state.displayTitle,
                        subtitle = state.displaySubtitle,
                        specBadge = buildList {
                            if (item.isRemoteSmb) add((item.remoteProtocol ?: RemoteProtocol.SMB).label)
                            state.audioFormatSummary?.let { add(it) }
                            state.decoderLabel?.let { add(it) }
                        }.joinToString(" · "),
                        isPlaying = state.isPlaying && !state.isBuffering,
                        lyrics = lyrics,
                        activeLyricIndex = activeLyricIndex,
                        onToggleLyrics = { showLyricsFull = true },
                    )
                } else {
                    LyricsStageContent(
                        bitmap = state.resolvedMeta.artworkBitmap,
                        title = state.displayTitle,
                        subtitle = state.displaySubtitle,
                        lyrics = lyrics,
                        activeLyricIndex = activeLyricIndex,
                        onBackToCover = { showLyricsFull = false },
                        onSeekTo = { targetMs ->
                            audioManager.seekTo(targetMs, ensurePlaying = true)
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
                } else if (state.durationMs > 0L) {
                    (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }

                Slider(
                    value = displayFraction,
                    onValueChange = { fraction ->
                        scrubbing = true
                        scrubFraction = fraction
                    },
                    onValueChangeFinished = {
                        if (state.durationMs > 0L) {
                            val target = (scrubFraction * state.durationMs).toLong().coerceIn(0L, state.durationMs)
                            audioManager.seekTo(target, ensurePlaying = false)
                        }
                        scrubbing = false
                    },
                    enabled = state.durationMs > 0L,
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
                        text = FileFormatters.formatDuration(displayPositionMs),
                        style = DashboardText.label(AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${trackIndex + 1} / ${tracks.size}",
                        style = DashboardText.label(AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                    Text(
                        text = FileFormatters.formatDuration(state.durationMs),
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
                        IconButton(onClick = audioManager::cycleLoopMode) {
                            Icon(
                                imageVector = when (state.loopMode) {
                                    AudioLoopMode.LIST -> Icons.Rounded.Repeat
                                    AudioLoopMode.SINGLE -> Icons.Rounded.RepeatOne
                                    AudioLoopMode.SHUFFLE -> Icons.Rounded.Shuffle
                                },
                                contentDescription = state.loopMode.label,
                                tint = if (state.loopMode == AudioLoopMode.LIST) scheme.onSurfaceVariant else scheme.primary,
                            )
                        }

                        IconButton(onClick = audioManager::previousTrack) {
                            Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.media_prev), modifier = Modifier.size(28.dp))
                        }

                        FilledIconButton(
                            onClick = audioManager::togglePlayPause,
                            modifier = Modifier.size(AppSpace.space56),
                            shape = AppShapes.Full,
                        ) {
                            Icon(
                                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                stringResource(if (state.isPlaying) R.string.media_pause else R.string.media_play),
                                modifier = Modifier.size(AppSpace.space30),
                            )
                        }

                        IconButton(onClick = { audioManager.advanceTrack(manual = true) }) {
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
            visible = state.resumeBannerMs != null && state.errorMessage == null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp),
        ) {
            state.resumeBannerMs?.let { resumedAt ->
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
                                .clickable { audioManager.restartFromBeginning() }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }

        // Buffering overlay for remote streams
        if (state.isBuffering && state.errorMessage == null) {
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
                            text = if (item.isRemoteSmb) stringResource(R.string.audio_buffering_remote, (item.remoteProtocol ?: RemoteProtocol.SMB).label)
                            else stringResource(R.string.common_loading),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                    }
                }
            }
        }

        // Playback error overlay with external player fallback
        state.errorMessage?.let { err ->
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
                audioManager.selectTrack(idx)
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

@OptIn(ExperimentalMaterial3Api::class)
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
                                text = track.displayMediaTitle,
                                style = AppText.SUBHEADLINE.style(emphasized = active, fontFamily = AppTheme.fontFamily),
                                color = if (active) scheme.onPrimaryContainer else scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildList {
                                    track.mediaArtist?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    track.mediaAlbum?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    if (isEmpty()) {
                                        if (track.extension.isNotBlank()) add(track.extension.uppercase())
                                        if (track.sizeBytes > 0L) add(FileFormatters.formatBytes(track.sizeBytes))
                                        track.remoteProtocol?.let { add(it.label) }
                                    }
                                }.joinToString(" · "),
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
