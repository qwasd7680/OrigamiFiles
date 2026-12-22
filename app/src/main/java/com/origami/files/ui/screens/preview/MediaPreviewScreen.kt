package com.origami.files.ui.screens.preview

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.origami.files.R
import com.origami.files.data.AlbumPalette
import com.origami.files.data.AlbumPaletteExtractor
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.LyricAlignment
import com.origami.files.data.LyricLine
import com.origami.files.data.OnlineLyricCandidate
import com.origami.files.data.ParsedLyrics
import com.origami.files.data.RemoteProtocol
import com.origami.files.media.AudioLoopMode
import com.origami.files.media.AudioPlaybackManager
import com.origami.files.media.OnlineLyricsSearchState
import com.origami.files.ui.components.FileTypeBadge
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.DashboardText
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.ShadowLevel
import com.origami.files.ui.theme.origamiShadow

@Immutable
private data class ImmersivePlayerColors(
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val glowPrimary: Color,
    val glowSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val surfacePill: Color,
    val surfaceDock: Color,
    val surfaceRim: Color,
    val onPrimary: Color,
    val onSecondary: Color,
)

@Composable
private fun rememberImmersivePlayerColors(palette: AlbumPalette): ImmersivePlayerColors {
    val spec = tween<Color>(durationMillis = 650)
    val bgTop by animateColorAsState(Color(palette.bgTopArgb), spec, label = "pBgTop")
    val bgMid by animateColorAsState(Color(palette.bgMidArgb), spec, label = "pBgMid")
    val bgBottom by animateColorAsState(Color(palette.bgBottomArgb), spec, label = "pBgBottom")
    val glowPrimary by animateColorAsState(Color(palette.glowPrimaryArgb), spec, label = "pGlow1")
    val glowSecondary by animateColorAsState(Color(palette.glowSecondaryArgb), spec, label = "pGlow2")
    val accent by animateColorAsState(Color(palette.accentArgb), spec, label = "pAccent")
    val onAccent by animateColorAsState(Color(palette.onAccentArgb), spec, label = "pOnAccent")
    val surfacePill by animateColorAsState(Color(palette.surfacePillArgb), spec, label = "pPill")
    val surfaceDock by animateColorAsState(Color(palette.surfaceDockArgb), spec, label = "pDock")
    val surfaceRim by animateColorAsState(Color(palette.surfaceRimArgb), spec, label = "pRim")
    val onPrimary by animateColorAsState(Color(palette.onStagePrimaryArgb), spec, label = "pOnPrim")
    val onSecondary by animateColorAsState(Color(palette.onStageSecondaryArgb), spec, label = "pOnSec")
    return ImmersivePlayerColors(
        bgTop = bgTop,
        bgMid = bgMid,
        bgBottom = bgBottom,
        glowPrimary = glowPrimary,
        glowSecondary = glowSecondary,
        accent = accent,
        onAccent = onAccent,
        surfacePill = surfacePill,
        surfaceDock = surfaceDock,
        surfaceRim = surfaceRim,
        onPrimary = onPrimary,
        onSecondary = onSecondary,
    )
}

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaPreviewScreen(
    audioManager: AudioPlaybackManager,
    keepAliveOnClose: Boolean,
    onClose: () -> Unit,
    onOpenExternal: ((FileItem) -> Unit)? = null,
    onAddToPlaylist: ((FileItem) -> Unit)? = null,
) {
    val state by audioManager.state.collectAsStateWithLifecycle()
    val item = state.currentTrack ?: return
    val tracks = state.tracks.ifEmpty { listOf(item) }
    val trackIndex = state.trackIndex.coerceIn(0, tracks.lastIndex)

    var scrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    var showLyricsFull by remember { mutableStateOf(false) }
    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showLyricsSearchSheet by remember { mutableStateOf(false) }
    val lyricsSearchState by audioManager.lyricsSearchState.collectAsStateWithLifecycle()

    val openLyricsSearch: () -> Unit = {
        val defaultQuery = listOfNotNull(
            state.displayTitle.takeIf { it.isNotBlank() },
            state.displayArtist?.takeIf { it.isNotBlank() },
        ).joinToString(" ")
        audioManager.resetLyricsSearchState(defaultQuery)
        showLyricsSearchSheet = true
        if (defaultQuery.isNotBlank()) {
            audioManager.searchOnlineLyrics(defaultQuery)
        }
    }

    val displayPositionMs = if (scrubbing && state.durationMs > 0L) {
        (scrubFraction * state.durationMs).toLong()
    } else {
        state.positionMs
    }

    val lyrics = state.resolvedMeta.lyrics
    val smoothPositionMs = rememberSmoothLyricPositionMs(
        basePositionMs = displayPositionMs,
        isPlaying = state.isPlaying && !state.isBuffering && !scrubbing,
        enabled = lyrics.hasWordTiming,
    )
    val activeLyricIndex = remember(lyrics, smoothPositionMs) { lyrics.activeIndexAt(smoothPositionMs) }

    // Derive full immersive palette from album artwork (or app primary fallback)
    val fallbackSeed = AppTheme.colorScheme.primary.toArgb()
    val targetPalette = remember(state.resolvedMeta.albumPalette, fallbackSeed) {
        state.resolvedMeta.albumPalette ?: AlbumPaletteExtractor.fromSeedArgb(fallbackSeed)
    }
    val colors = rememberImmersivePlayerColors(targetPalette)

    // Keep system status/nav bar icons crisp white over the rich dark album canvas, restore on exit
    // Re-assert via SideEffect so orientation changes (e.g. MIUI/HyperOS) never flip icons back to black.
    val view = LocalView.current
    SideEffect {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (controller != null) {
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }
    }
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevLightStatus = controller?.isAppearanceLightStatusBars
        val prevLightNav = controller?.isAppearanceLightNavigationBars
        if (controller != null) {
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }
        onDispose {
            if (controller != null) {
                if (prevLightStatus != null) controller.isAppearanceLightStatusBars = prevLightStatus
                if (prevLightNav != null) controller.isAppearanceLightNavigationBars = prevLightNav
            }
        }
    }

    // Gentle living ambient glow drift while playing (pure GPU drawBehind, zero layout cost)
    val ambientTransition = rememberInfiniteTransition(label = "albumOrbDrift")
    val orbPhase by ambientTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 10_000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "orbPhase",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics(mergeDescendants = false) { isTraversalGroup = true }
            .pointerInput(Unit) {}
            .background(
                Brush.verticalGradient(
                    colors = listOf(colors.bgTop, colors.bgMid, colors.bgBottom),
                ),
            ),
    ) {
        // Layer 1: Subtle blurred album-art atmospheric veil for organic texture & depth
        state.resolvedMeta.artworkBitmap?.let { bmp ->
            val img = remember(bmp) { bmp.asImageBitmap() }
            Image(
                bitmap = img,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(54.dp) else Modifier)
                    .alpha(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.28f else 0.12f),
            )
        }

        // Layer 2: Dual-tone radial ambient light orbs + subtle depth vignette
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val drift = if (state.isPlaying) orbPhase else 0.35f
                    val primaryCenter = Offset(
                        x = size.width * (0.20f + 0.14f * drift),
                        y = size.height * (0.22f + 0.06f * drift),
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.glowPrimary.copy(alpha = 0.44f),
                                colors.glowPrimary.copy(alpha = 0.14f),
                                Color.Transparent,
                            ),
                            center = primaryCenter,
                            radius = size.width * 0.95f,
                        ),
                    )
                    val secondaryCenter = Offset(
                        x = size.width * (0.85f - 0.15f * drift),
                        y = size.height * (0.72f - 0.08f * drift),
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.glowSecondary.copy(alpha = 0.36f),
                                colors.glowSecondary.copy(alpha = 0.10f),
                                Color.Transparent,
                            ),
                            center = secondaryCenter,
                            radius = size.width * 0.90f,
                        ),
                    )
                    // Gentle bottom scrim to ground controls and ensure crisp readability
                    drawRect(
                        brush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to colors.bgTop.copy(alpha = 0.32f),
                                0.45f to Color.Transparent,
                                1.0f to colors.bgBottom.copy(alpha = 0.82f),
                            ),
                        ),
                    )
                },
        )

        val specBadge = remember(item.isRemoteSmb, item.remoteProtocol, state.audioFormatSummary, state.decoderLabel) {
            buildList {
                if (item.isRemoteSmb) add((item.remoteProtocol ?: RemoteProtocol.SMB).label)
                state.audioFormatSummary?.let { add(it) }
                state.decoderLabel?.let { add(it) }
            }.joinToString(" · ")
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding(),
        ) {
            val isLandscape = maxWidth > maxHeight
            // Ensure light status bar icons after every rotation
            LaunchedEffect(isLandscape) {
                val window = view.context.findActivity()?.window
                val controller = window?.let { WindowCompat.getInsetsController(it, view) }
                if (controller != null) {
                    controller.isAppearanceLightStatusBars = false
                    controller.isAppearanceLightNavigationBars = false
                }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                // Top Bar (Box keeps cover/lyrics toggle pill dead-center regardless of action count)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (isLandscape) AppSpace.space24 else AppSpace.space16,
                            vertical = if (isLandscape) AppSpace.space6 else AppSpace.space12,
                        ),
                ) {
                    AlbumGlassIconButton(
                        icon = if (keepAliveOnClose) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(if (keepAliveOnClose) R.string.player_minimize_cd else R.string.common_back),
                        colors = colors,
                        size = if (isLandscape) 36.dp else 40.dp,
                        onClick = onClose,
                        modifier = Modifier.align(Alignment.CenterStart),
                    )

                    // Center pill: cover / lyrics toggle
                    Row(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clip(AppShapes.Full)
                            .background(colors.surfacePill)
                            .border(0.75.dp, colors.surfaceRim, AppShapes.Full)
                            .clickable { showLyricsFull = !showLyricsFull }
                            .padding(horizontal = 14.dp, vertical = if (isLandscape) 5.dp else 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (showLyricsFull) Icons.Rounded.Album else Icons.Rounded.Lyrics,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (showLyricsFull) stringResource(R.string.audio_toggle_cover)
                            else if (lyrics.lines.isNotEmpty()) stringResource(R.string.audio_toggle_lyrics)
                            else "${trackIndex + 1} / ${tracks.size}",
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = colors.onPrimary,
                        )
                    }

                    when {
                        onAddToPlaylist != null -> {
                            AlbumGlassIconButton(
                                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = stringResource(R.string.player_add_to_playlist),
                                colors = colors,
                                size = if (isLandscape) 36.dp else 40.dp,
                                modifier = Modifier.align(Alignment.CenterEnd),
                                onClick = { onAddToPlaylist(item) },
                            )
                        }
                        onOpenExternal != null -> {
                            AlbumGlassIconButton(
                                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = stringResource(R.string.audio_open_external_cd),
                                colors = colors,
                                size = if (isLandscape) 36.dp else 40.dp,
                                modifier = Modifier.align(Alignment.CenterEnd),
                                onClick = {
                                    audioManager.pause()
                                    onOpenExternal(item)
                                },
                            )
                        }
                    }
                }

                if (isLandscape) {
                    // Apple Music / Spotify style landscape studio layout:
                    // Left pane: album cover + compact seekbar & transport dock
                    // Right pane: full-height track info & lyrics (never crushed by controls!)
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(start = AppSpace.space24, end = AppSpace.space24, bottom = AppSpace.space8),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space24),
                    ) {
                        // Left pane: cover + controls
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(0.45f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center,
                        ) {
                            val coverSize = (maxHeight - 134.dp).coerceIn(104.dp, 224.dp)
                            val coverScale by animateFloatAsState(
                                targetValue = if (state.isPlaying && !state.isBuffering) 1f else 0.94f,
                                animationSpec = AppSprings.cardPress(),
                                label = "landscapeCoverScale",
                            )
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(coverSize)
                                            .graphicsLayer {
                                                scaleX = coverScale
                                                scaleY = coverScale
                                            }
                                            .drawBehind {
                                                drawCircle(
                                                    brush = Brush.radialGradient(
                                                        colors = listOf(
                                                            colors.glowPrimary.copy(alpha = 0.44f),
                                                            Color.Transparent,
                                                        ),
                                                        radius = size.maxDimension * 0.72f,
                                                    ),
                                                )
                                            }
                                            .origamiShadow(AppShapes.CardMobile, ShadowLevel.E2, isDark = true)
                                            .clip(AppShapes.CardMobile)
                                            .background(colors.surfaceDock)
                                            .border(1.dp, colors.surfaceRim, AppShapes.CardMobile)
                                            .clickable { showLyricsFull = !showLyricsFull },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        val bmp = state.resolvedMeta.artworkBitmap
                                        if (bmp != null) {
                                            val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                                            Image(
                                                bitmap = imageBitmap,
                                                contentDescription = state.displayTitle,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            FileTypeBadge(category = FileCategory.AUDIO, size = (coverSize * 0.40f).coerceIn(48.dp, 84.dp))
                                        }
                                    }
                                }

                                PlayerSeekAndDock(
                                    compact = true,
                                    positionMs = state.positionMs,
                                    displayPositionMs = displayPositionMs,
                                    durationMs = state.durationMs,
                                    scrubbing = scrubbing,
                                    scrubFraction = scrubFraction,
                                    trackIndex = trackIndex,
                                    trackCount = tracks.size,
                                    isPlaying = state.isPlaying,
                                    loopMode = state.loopMode,
                                    colors = colors,
                                    onScrubChange = { fraction ->
                                        scrubbing = true
                                        scrubFraction = fraction
                                    },
                                    onScrubFinish = {
                                        if (state.durationMs > 0L) {
                                            val target = (scrubFraction * state.durationMs).toLong().coerceIn(0L, state.durationMs)
                                            audioManager.seekTo(target, ensurePlaying = false)
                                        }
                                        scrubbing = false
                                    },
                                    onCycleLoop = audioManager::cycleLoopMode,
                                    onPrevious = audioManager::previousTrack,
                                    onTogglePlay = audioManager::togglePlayPause,
                                    onNext = { audioManager.advanceTrack(manual = true) },
                                    onOpenPlaylist = { showPlaylistSheet = true },
                                )
                            }
                        }

                        // Right pane: full-height stage (track info + unclipped lyric card <-> full synced lyrics)
                        AnimatedContent(
                            targetState = showLyricsFull,
                            transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
                            modifier = Modifier
                                .weight(0.55f)
                                .fillMaxHeight(),
                            label = "landscapeStageMode",
                        ) { lyricsExpanded ->
                            if (lyricsExpanded) {
                                LyricsStageContent(
                                    bitmap = state.resolvedMeta.artworkBitmap,
                                    title = state.displayTitle,
                                    subtitle = state.displaySubtitle,
                                    lyrics = lyrics,
                                    activeLyricIndex = activeLyricIndex,
                                    positionMs = smoothPositionMs,
                                    colors = colors,
                                    hasOnlineLyricOverride = state.hasOnlineLyricOverride,
                                    onBackToCover = { showLyricsFull = false },
                                    onSeekTo = { targetMs ->
                                        audioManager.seekTo(targetMs, ensurePlaying = true)
                                    },
                                    onSearchOnlineLyrics = openLyricsSearch,
                                    onRestoreLocalLyrics = audioManager::clearOnlineLyricOverride,
                                    compactHeader = true,
                                    compactMode = true,
                                )
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.Start,
                                ) {
                                    Text(
                                        text = state.displayTitle,
                                        style = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = colors.onPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .basicMarquee(
                                                iterations = Int.MAX_VALUE,
                                                velocity = 28.dp,
                                            ),
                                    )
                                    Spacer(Modifier.height(AppSpace.space4))
                                    Text(
                                        text = state.displaySubtitle,
                                        style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                        color = colors.onSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (specBadge.isNotBlank()) {
                                        Spacer(Modifier.height(AppSpace.space10))
                                        Box(
                                            modifier = Modifier
                                                .clip(AppShapes.Full)
                                                .background(colors.accent.copy(alpha = 0.16f))
                                                .border(0.75.dp, colors.accent.copy(alpha = 0.42f), AppShapes.Full)
                                                .padding(horizontal = 10.dp, vertical = 3.dp),
                                        ) {
                                            Text(
                                                text = specBadge,
                                                style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                color = colors.accent,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(AppSpace.space16))
                                    InlineLyricsPreviewCard(
                                        lyrics = lyrics,
                                        activeLyricIndex = activeLyricIndex,
                                        positionMs = smoothPositionMs,
                                        colors = colors,
                                        alignStart = true,
                                        onToggleLyrics = { showLyricsFull = true },
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Portrait layout: Middle Interactive Stage + Bottom Seekbar & Transport Dock
                    AnimatedContent(
                        targetState = showLyricsFull,
                        transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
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
                                specBadge = specBadge,
                                isPlaying = state.isPlaying && !state.isBuffering,
                                lyrics = lyrics,
                                activeLyricIndex = activeLyricIndex,
                                positionMs = smoothPositionMs,
                                colors = colors,
                                onToggleLyrics = { showLyricsFull = true },
                            )
                        } else {
                            LyricsStageContent(
                                bitmap = state.resolvedMeta.artworkBitmap,
                                title = state.displayTitle,
                                subtitle = state.displaySubtitle,
                                lyrics = lyrics,
                                activeLyricIndex = activeLyricIndex,
                                positionMs = smoothPositionMs,
                                colors = colors,
                                hasOnlineLyricOverride = state.hasOnlineLyricOverride,
                                onBackToCover = { showLyricsFull = false },
                                onSeekTo = { targetMs ->
                                    audioManager.seekTo(targetMs, ensurePlaying = true)
                                },
                                onSearchOnlineLyrics = openLyricsSearch,
                                onRestoreLocalLyrics = audioManager::clearOnlineLyricOverride,
                            )
                        }
                    }

                    PlayerSeekAndDock(
                        compact = false,
                        positionMs = state.positionMs,
                        displayPositionMs = displayPositionMs,
                        durationMs = state.durationMs,
                        scrubbing = scrubbing,
                        scrubFraction = scrubFraction,
                        trackIndex = trackIndex,
                        trackCount = tracks.size,
                        isPlaying = state.isPlaying,
                        loopMode = state.loopMode,
                        colors = colors,
                        onScrubChange = { fraction ->
                            scrubbing = true
                            scrubFraction = fraction
                        },
                        onScrubFinish = {
                            if (state.durationMs > 0L) {
                                val target = (scrubFraction * state.durationMs).toLong().coerceIn(0L, state.durationMs)
                                audioManager.seekTo(target, ensurePlaying = false)
                            }
                            scrubbing = false
                        },
                        onCycleLoop = audioManager::cycleLoopMode,
                        onPrevious = audioManager::previousTrack,
                        onTogglePlay = audioManager::togglePlayPause,
                        onNext = { audioManager.advanceTrack(manual = true) },
                        onOpenPlaylist = { showPlaylistSheet = true },
                    )
                }
            }
        }

        // Auto-resume notification pill (album-themed)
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
                Row(
                    modifier = Modifier
                        .clip(AppShapes.Full)
                        .background(colors.surfaceDock)
                        .border(0.75.dp, colors.surfaceRim, AppShapes.Full)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.audio_resumed_at, FileFormatters.formatDuration(resumedAt)),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = colors.onPrimary,
                    )
                    Text(
                        text = stringResource(R.string.audio_restart_from_start),
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = colors.accent,
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .clickable { audioManager.restartFromBeginning() }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }

        // Buffering overlay for remote streams (album-themed)
        if (state.isBuffering && state.errorMessage == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .clip(AppShapes.Xl)
                        .background(colors.surfaceDock)
                        .border(0.75.dp, colors.surfaceRim, AppShapes.Xl)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LoadingIndicator(modifier = Modifier.size(24.dp), color = colors.accent)
                    Text(
                        text = if (item.isRemoteSmb) stringResource(R.string.audio_buffering_remote, (item.remoteProtocol ?: RemoteProtocol.SMB).label)
                        else stringResource(R.string.common_loading),
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = colors.onPrimary,
                    )
                }
            }
        }

        // Playback error overlay with external player fallback
        state.errorMessage?.let { err ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.bgBottom.copy(alpha = 0.88f))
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
                        tint = colors.onSecondary,
                        modifier = Modifier.size(AppSpace.space48),
                    )
                    Text(
                        text = err,
                        style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                        color = colors.onPrimary,
                        textAlign = TextAlign.Center,
                    )
                    if (onOpenExternal != null) {
                        Button(
                            onClick = { onOpenExternal(item) },
                            shape = AppShapes.Full,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accent,
                                contentColor = colors.onAccent,
                            ),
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
            colors = colors,
            onSelect = { idx ->
                audioManager.selectTrack(idx)
                showPlaylistSheet = false
            },
            onDismiss = { showPlaylistSheet = false },
        )
    }

    if (showLyricsSearchSheet) {
        OnlineLyricsSearchSheet(
            state = lyricsSearchState,
            hasOnlineLyricOverride = state.hasOnlineLyricOverride,
            colors = colors,
            onQueryChange = { q -> audioManager.resetLyricsSearchState(q) },
            onSearch = audioManager::searchOnlineLyrics,
            onSelect = { candidate ->
                audioManager.applyOnlineLyric(candidate)
                showLyricsSearchSheet = false
                showLyricsFull = true
            },
            onRestoreLocal = {
                audioManager.clearOnlineLyricOverride()
                showLyricsSearchSheet = false
            },
            onDismiss = { showLyricsSearchSheet = false },
        )
    }
}

@Composable
private fun AlbumGlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    colors: ImmersivePlayerColors,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(colors.surfacePill)
            .border(0.75.dp, colors.surfaceRim, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = colors.onPrimary,
            modifier = Modifier.size(21.dp),
        )
    }
}

@Composable
private fun PlayerSeekAndDock(
    compact: Boolean,
    positionMs: Long,
    displayPositionMs: Long,
    durationMs: Long,
    scrubbing: Boolean,
    scrubFraction: Float,
    trackIndex: Int,
    trackCount: Int,
    isPlaying: Boolean,
    loopMode: AudioLoopMode,
    colors: ImmersivePlayerColors,
    onScrubChange: (Float) -> Unit,
    onScrubFinish: () -> Unit,
    onCycleLoop: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onOpenPlaylist: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (compact) 0.dp else AppSpace.space24,
                vertical = if (compact) AppSpace.space4 else AppSpace.space12,
            ),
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
            onValueChange = onScrubChange,
            onValueChangeFinished = onScrubFinish,
            enabled = durationMs > 0L,
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = colors.onPrimary.copy(alpha = 0.20f),
                disabledThumbColor = colors.onSecondary.copy(alpha = 0.4f),
                disabledActiveTrackColor = colors.onSecondary.copy(alpha = 0.25f),
                disabledInactiveTrackColor = colors.onPrimary.copy(alpha = 0.12f),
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
                color = colors.onSecondary,
            )
            Text(
                text = "${trackIndex + 1} / $trackCount",
                style = DashboardText.label(AppTheme.fontFamily),
                color = colors.onSecondary,
            )
            Text(
                text = if (durationMs > 0L) FileFormatters.formatDuration(durationMs) else "--:--",
                style = DashboardText.label(AppTheme.fontFamily),
                color = colors.onSecondary,
            )
        }

        Spacer(Modifier.height(if (compact) AppSpace.space10 else AppSpace.space16))

        Row(
            modifier = Modifier
                .clip(AppShapes.Full)
                .background(colors.surfaceDock)
                .border(0.8.dp, colors.surfaceRim, AppShapes.Full)
                .padding(
                    horizontal = if (compact) AppSpace.space10 else AppSpace.space14,
                    vertical = if (compact) AppSpace.space6 else AppSpace.space8,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) AppSpace.space4 else AppSpace.space8),
        ) {
            IconButton(onClick = onCycleLoop, modifier = if (compact) Modifier.size(40.dp) else Modifier) {
                Icon(
                    imageVector = when (loopMode) {
                        AudioLoopMode.LIST -> Icons.Rounded.Repeat
                        AudioLoopMode.SINGLE -> Icons.Rounded.RepeatOne
                        AudioLoopMode.SHUFFLE -> Icons.Rounded.Shuffle
                    },
                    contentDescription = loopMode.label,
                    tint = if (loopMode == AudioLoopMode.LIST) colors.onSecondary else colors.accent,
                )
            }

            IconButton(onClick = onPrevious, modifier = if (compact) Modifier.size(40.dp) else Modifier) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = stringResource(R.string.media_prev),
                    tint = colors.onPrimary,
                    modifier = Modifier.size(if (compact) 25.dp else 28.dp),
                )
            }

            Box(
                modifier = Modifier
                    .size(if (compact) 48.dp else 58.dp)
                    .clip(CircleShape)
                    .background(colors.accent)
                    .clickable(onClick = onTogglePlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(if (isPlaying) R.string.media_pause else R.string.media_play),
                    tint = colors.onAccent,
                    modifier = Modifier.size(if (compact) 28.dp else 32.dp),
                )
            }

            IconButton(onClick = onNext, modifier = if (compact) Modifier.size(40.dp) else Modifier) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.media_next),
                    tint = colors.onPrimary,
                    modifier = Modifier.size(if (compact) 25.dp else 28.dp),
                )
            }

            IconButton(onClick = onOpenPlaylist, modifier = if (compact) Modifier.size(40.dp) else Modifier) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = stringResource(R.string.audio_playlist_cd),
                    tint = colors.onSecondary,
                )
            }
        }

        if (!compact) {
            Spacer(Modifier.height(AppSpace.space10))
        }
    }
}

@Composable
private fun InlineLyricsPreviewCard(
    lyrics: ParsedLyrics,
    activeLyricIndex: Int,
    positionMs: Long,
    colors: ImmersivePlayerColors,
    alignStart: Boolean = false,
    onToggleLyrics: () -> Unit,
) {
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
    val textAlign = if (alignStart) TextAlign.Start else TextAlign.Center

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clip(AppShapes.Lg)
            .background(colors.surfacePill)
            .border(0.75.dp, colors.surfaceRim, AppShapes.Lg)
            .clickable(onClick = onToggleLyrics)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = if (alignStart) Alignment.Start else Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        if (previewLine != null) {
            if (!previewLine.romanization.isNullOrBlank()) {
                Text(
                    text = previewLine.romanization,
                    style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                    color = colors.onSecondary.copy(alpha = 0.85f),
                    textAlign = textAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (previewLine.hasWordTiming && lyrics.isSynced && activeLyricIndex in lyrics.lines.indices) {
                KaraokeLyricLineText(
                    line = previewLine,
                    positionMs = positionMs,
                    activeColor = colors.onPrimary,
                    inactiveColor = colors.onPrimary.copy(alpha = 0.36f),
                    glowColor = colors.accent,
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    textAlign = textAlign,
                    maxLines = 1,
                    compactScale = true,
                )
            } else {
                Text(
                    text = previewLine.text,
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = colors.onPrimary,
                    textAlign = textAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!secondaryLine.isNullOrBlank()) {
                Text(
                    text = secondaryLine,
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = colors.accent,
                    textAlign = textAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Text(
                text = stringResource(R.string.audio_no_lyrics_inline),
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = colors.onSecondary,
                textAlign = textAlign,
                maxLines = 1,
            )
        }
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
    positionMs: Long,
    colors: ImmersivePlayerColors,
    onToggleLyrics: () -> Unit,
) {
    val coverScale by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.92f,
        animationSpec = AppSprings.cardPress(),
        label = "albumCoverScale",
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = AppSpace.space24),
        contentAlignment = Alignment.Center,
    ) {
        val tight = maxHeight < 480.dp
        val gapAfterCover = if (tight) 14.dp else AppSpace.space22
        val gapBeforeLyrics = if (tight) 12.dp else AppSpace.space18
        val coverSize = (maxHeight - if (specBadge.isNotBlank()) 238.dp else 208.dp).coerceIn(144.dp, 264.dp)
        val haloSize = coverSize + 10.dp

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // Luminous album halo + elevated artwork card (scales down cleanly on shorter viewports)
            Box(
                modifier = Modifier
                    .size(haloSize)
                    .graphicsLayer {
                        scaleX = coverScale
                        scaleY = coverScale
                    }
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    colors.glowPrimary.copy(alpha = 0.42f),
                                    Color.Transparent,
                                ),
                                radius = size.maxDimension * 0.72f,
                            ),
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(coverSize)
                        .origamiShadow(AppShapes.CardMobile, ShadowLevel.E2, isDark = true)
                        .clip(AppShapes.CardMobile)
                        .background(colors.surfaceDock)
                        .border(1.dp, colors.surfaceRim, AppShapes.CardMobile)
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
                        FileTypeBadge(category = FileCategory.AUDIO, size = (coverSize * 0.36f).coerceIn(56.dp, 96.dp))
                    }
                }
            }

            Spacer(Modifier.height(gapAfterCover))

            // Single-line marquee title prevents wrapping from pushing and clipping the lyrics card below
            Text(
                text = title,
                style = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = colors.onPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .basicMarquee(
                        iterations = Int.MAX_VALUE,
                        velocity = 28.dp,
                    ),
            )
            Spacer(Modifier.height(AppSpace.space6))
            Text(
                text = subtitle,
                style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                color = colors.onSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (specBadge.isNotBlank()) {
                Spacer(Modifier.height(if (tight) 8.dp else 10.dp))
                Box(
                    modifier = Modifier
                        .clip(AppShapes.Full)
                        .background(colors.accent.copy(alpha = 0.16f))
                        .border(0.75.dp, colors.accent.copy(alpha = 0.42f), AppShapes.Full)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = specBadge,
                        style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = colors.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(gapBeforeLyrics))

            InlineLyricsPreviewCard(
                lyrics = lyrics,
                activeLyricIndex = activeLyricIndex,
                positionMs = positionMs,
                colors = colors,
                onToggleLyrics = onToggleLyrics,
            )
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
    positionMs: Long,
    colors: ImmersivePlayerColors,
    hasOnlineLyricOverride: Boolean,
    onBackToCover: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSearchOnlineLyrics: () -> Unit,
    onRestoreLocalLyrics: () -> Unit,
    compactHeader: Boolean = false,
    compactMode: Boolean = false,
) {
    val listState = rememberLazyListState()
    var userScrollingHoldUntil by remember { mutableLongStateOf(0L) }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            userScrollingHoldUntil = System.currentTimeMillis() + 3_000L
        }
    }

    LaunchedEffect(activeLyricIndex, lyrics.lines.size, compactMode) {
        if (lyrics.isSynced && activeLyricIndex in lyrics.lines.indices) {
            if (System.currentTimeMillis() >= userScrollingHoldUntil) {
                val viewportH = listState.layoutInfo.viewportSize.height
                if (viewportH > 0) {
                    val anchorOffset = -(viewportH / 3)
                    listState.animateScrollToItem(activeLyricIndex, scrollOffset = anchorOffset)
                } else {
                    val fallback = (activeLyricIndex - if (compactMode) 1 else 2).coerceAtLeast(0)
                    listState.animateScrollToItem(fallback)
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = if (compactHeader) 0.dp else AppSpace.space20),
    ) {
        if (!compactHeader) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.Lg)
                    .background(colors.surfacePill)
                    .border(0.75.dp, colors.surfaceRim, AppShapes.Lg)
                    .clickable(onClick = onBackToCover)
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(AppShapes.Md)
                        .background(colors.surfaceDock),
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
                        Icon(Icons.Rounded.MusicNote, null, tint = colors.accent)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = colors.onPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(
                            subtitle.takeIf { it.isNotBlank() },
                            lyrics.sourceLabel.takeIf { it.isNotBlank() },
                            if (lyrics.hasWordTiming) stringResource(R.string.audio_lyrics_badge_word) else null,
                        ).joinToString(" · "),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = colors.onSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasOnlineLyricOverride) {
                    IconButton(
                        onClick = onRestoreLocalLyrics,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Restore,
                            contentDescription = stringResource(R.string.audio_lyrics_restore_local),
                            tint = colors.onSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(AppShapes.Full)
                        .background(colors.accent.copy(alpha = 0.16f))
                        .border(0.75.dp, colors.accent.copy(alpha = 0.42f), AppShapes.Full)
                        .clickable(onClick = onSearchOnlineLyrics)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(R.string.audio_switch_lyrics),
                        style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = colors.accent,
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.height(AppSpace.space12))
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                val landscapeSource = listOfNotNull(
                    lyrics.sourceLabel.takeIf { it.isNotBlank() },
                    if (lyrics.hasWordTiming) stringResource(R.string.audio_lyrics_badge_word) else null,
                ).joinToString(" · ")
                if (landscapeSource.isNotBlank()) {
                    Text(
                        text = landscapeSource,
                        style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                        color = colors.onSecondary.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (hasOnlineLyricOverride) {
                    Box(
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .background(colors.surfacePill)
                            .border(0.75.dp, colors.surfaceRim, AppShapes.Full)
                            .clickable(onClick = onRestoreLocalLyrics)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.audio_lyrics_restore_local),
                            style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                            color = colors.onSecondary,
                            maxLines = 1,
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .clip(AppShapes.Full)
                        .background(colors.accent.copy(alpha = 0.16f))
                        .border(0.75.dp, colors.accent.copy(alpha = 0.42f), AppShapes.Full)
                        .clickable(onClick = onSearchOnlineLyrics)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = stringResource(R.string.audio_switch_lyrics),
                        style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = colors.accent,
                        maxLines = 1,
                    )
                }
            }
        }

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
                        tint = colors.onSecondary.copy(alpha = 0.65f),
                        modifier = Modifier.size(44.dp),
                    )
                    Text(
                        text = stringResource(R.string.audio_no_lyrics_title),
                        style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = colors.onPrimary,
                    )
                    Text(
                        text = stringResource(R.string.audio_no_lyrics_desc),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = colors.onSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = onSearchOnlineLyrics,
                        shape = AppShapes.Full,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = colors.onAccent,
                        ),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(stringResource(R.string.audio_search_lyrics))
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(vertical = if (compactMode) 22.dp else 48.dp),
                verticalArrangement = Arrangement.spacedBy(if (compactMode) 12.dp else 18.dp),
            ) {
                itemsIndexed(
                    items = lyrics.lines,
                    key = { idx, line -> "${idx}_${line.timeMs ?: -1L}" },
                ) { idx, line ->
                    val isActive = lyrics.isSynced && idx == activeLyricIndex
                    val isEndAligned = lyrics.isDuet && line.alignment == LyricAlignment.END
                    val lineAlign = if (isEndAligned) TextAlign.End else TextAlign.Start
                    val lineAlpha by animateFloatAsState(
                        targetValue = when {
                            !lyrics.isSynced -> 0.88f
                            isActive -> 1f
                            else -> 0.42f
                        },
                        animationSpec = tween(240),
                        label = "lyricAlpha",
                    )
                    val lineScale by animateFloatAsState(
                        targetValue = if (isActive) 1.04f else 1f,
                        animationSpec = AppSprings.cardPress(),
                        label = "lyricScale",
                    )
                    val lineGlowAlpha by animateFloatAsState(
                        targetValue = if (isActive && line.hasWordTiming) 1f else 0f,
                        animationSpec = tween(360),
                        label = "lyricLineGlow",
                    )
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = if (isEndAligned) Alignment.CenterEnd else Alignment.CenterStart,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth(if (lyrics.isDuet) 0.86f else 1f)
                                .drawBehind {
                                    if (lineGlowAlpha > 0.01f) {
                                        val cx = if (isEndAligned) size.width * 0.72f else size.width * 0.28f
                                        drawRect(
                                            brush = Brush.radialGradient(
                                                colors = listOf(
                                                    colors.accent.copy(alpha = 0.16f * lineGlowAlpha),
                                                    colors.glowPrimary.copy(alpha = 0.08f * lineGlowAlpha),
                                                    Color.Transparent,
                                                ),
                                                center = Offset(cx, size.height * 0.45f),
                                                radius = size.width * 0.75f,
                                            ),
                                        )
                                    }
                                }
                                .clip(AppShapes.Md)
                                .clickable(enabled = line.timeMs != null) {
                                    line.timeMs?.let(onSeekTo)
                                }
                                .padding(horizontal = if (compactMode) 6.dp else 10.dp, vertical = 6.dp)
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(if (isEndAligned) 1f else 0f, 0.5f)
                                    scaleX = lineScale
                                    scaleY = lineScale
                                }
                                .alpha(lineAlpha),
                            horizontalAlignment = if (isEndAligned) Alignment.End else Alignment.Start,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            if (!line.romanization.isNullOrBlank()) {
                                Text(
                                    text = line.romanization,
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = if (isActive) colors.onSecondary.copy(alpha = 0.9f) else colors.onSecondary.copy(alpha = 0.72f),
                                    textAlign = lineAlign,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (isActive && line.hasWordTiming) {
                                KaraokeLyricLineText(
                                    line = line,
                                    positionMs = positionMs,
                                    activeColor = colors.onPrimary,
                                    inactiveColor = colors.onPrimary.copy(alpha = 0.34f),
                                    glowColor = colors.accent,
                                    style = AppText.TITLE2.style(
                                        emphasized = true,
                                        fontFamily = AppTheme.fontFamily,
                                    ),
                                    textAlign = lineAlign,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                Text(
                                    text = line.text,
                                    style = (if (isActive) AppText.TITLE2 else AppText.BODY).style(
                                        emphasized = isActive,
                                        fontFamily = AppTheme.fontFamily,
                                    ),
                                    color = if (isActive) colors.onPrimary else colors.onSecondary,
                                    textAlign = lineAlign,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (!line.translation.isNullOrBlank()) {
                                Text(
                                    text = line.translation,
                                    style = (if (isActive) AppText.SUBHEADLINE else AppText.FOOTNOTE).style(
                                        fontFamily = AppTheme.fontFamily,
                                    ),
                                    color = if (isActive) colors.accent else colors.onSecondary,
                                    textAlign = lineAlign,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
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
    colors: ImmersivePlayerColors,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = AppShapes.SheetTop,
        containerColor = colors.bgMid,
        contentColor = colors.onPrimary,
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
                    color = colors.onPrimary,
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
                                if (active) colors.accent.copy(alpha = 0.22f)
                                else colors.surfacePill.copy(alpha = 0.65f),
                            )
                            .then(
                                if (active) Modifier.border(0.75.dp, colors.accent.copy(alpha = 0.55f), AppShapes.Md)
                                else Modifier,
                            )
                            .clickable { onSelect(idx) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = if (active) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = if (active) colors.accent else colors.onSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.displayMediaTitle,
                                style = AppText.SUBHEADLINE.style(emphasized = active, fontFamily = AppTheme.fontFamily),
                                color = if (active) colors.accent else colors.onPrimary,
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
                                color = colors.onSecondary,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OnlineLyricsSearchSheet(
    state: OnlineLyricsSearchState,
    hasOnlineLyricOverride: Boolean,
    colors: ImmersivePlayerColors,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onSelect: (OnlineLyricCandidate) -> Unit,
    onRestoreLocal: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = AppShapes.SheetTop,
        containerColor = colors.bgMid,
        contentColor = colors.onPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.audio_search_lyrics),
                    style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = colors.onPrimary,
                )
                if (hasOnlineLyricOverride) {
                    TextButton(onClick = onRestoreLocal) {
                        Icon(
                            imageVector = Icons.Rounded.Restore,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(
                            text = stringResource(R.string.audio_lyrics_restore_local),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = colors.accent,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                placeholder = {
                    Text(
                        text = stringResource(R.string.audio_search_lyrics_hint),
                        color = colors.onSecondary.copy(alpha = 0.7f),
                    )
                },
                singleLine = true,
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.onSecondary)
                },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = null, tint = colors.onSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                        IconButton(onClick = { onSearch(state.query) }, enabled = state.query.isNotBlank() && !state.isLoading) {
                            Icon(Icons.Rounded.Lyrics, contentDescription = stringResource(R.string.audio_search_lyrics), tint = colors.accent)
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(state.query) }),
                shape = AppShapes.Lg,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.surfaceRim,
                    focusedTextColor = colors.onPrimary,
                    unfocusedTextColor = colors.onPrimary,
                    cursorColor = colors.accent,
                    focusedContainerColor = colors.surfacePill,
                    unfocusedContainerColor = colors.surfacePill,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
            ) {
                when {
                    state.isLoading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            LoadingIndicator(modifier = Modifier.size(32.dp), color = colors.accent)
                        }
                    }
                    state.searchedOnce && state.candidates.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.audio_lyrics_no_results),
                                style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                color = colors.onSecondary,
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) {
                            itemsIndexed(state.candidates, key = { _, c -> c.id }) { _, candidate ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(AppShapes.Lg)
                                        .background(colors.surfacePill.copy(alpha = 0.8f))
                                        .border(0.75.dp, colors.surfaceRim, AppShapes.Lg)
                                        .clickable { onSelect(candidate) }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = candidate.title.ifBlank { "-" },
                                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                            color = colors.onPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.size(8.dp))
                                        Text(
                                            text = "${candidate.score}",
                                            style = DashboardText.label(AppTheme.fontFamily),
                                            color = colors.accent,
                                        )
                                    }
                                    Text(
                                        text = buildList {
                                            candidate.artist.takeIf { it.isNotBlank() }?.let(::add)
                                            candidate.album.takeIf { it.isNotBlank() }?.let(::add)
                                            candidate.durationSec?.takeIf { it > 0 }?.let { add(FileFormatters.formatDuration(it * 1000L)) }
                                        }.joinToString(" · "),
                                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                        color = colors.onSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        LyricTagBadge(
                                            text = candidate.provider.label,
                                            tint = colors.onPrimary.copy(alpha = 0.86f),
                                            bg = colors.surfaceDock,
                                        )
                                        if (candidate.hasWordTiming) {
                                            LyricTagBadge(
                                                text = stringResource(R.string.audio_lyrics_badge_word),
                                                tint = colors.onAccent,
                                                bg = colors.accent,
                                            )
                                        } else if (candidate.hasSynced) {
                                            LyricTagBadge(
                                                text = stringResource(R.string.audio_lyrics_badge_synced),
                                                tint = colors.accent,
                                                bg = colors.accent.copy(alpha = 0.16f),
                                            )
                                        }
                                        if (candidate.hasTranslation) {
                                            LyricTagBadge(
                                                text = stringResource(R.string.audio_lyrics_badge_trans),
                                                tint = colors.accent,
                                                bg = colors.accent.copy(alpha = 0.16f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricTagBadge(
    text: String,
    tint: Color,
    bg: Color,
) {
    Box(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = tint,
            maxLines = 1,
        )
    }
}

/**
 * Display-refresh-rate interpolator for silky 60/120fps word-by-word karaoke sweep
 * without hammering ExoPlayer or recomposing the full player state at 60Hz.
 */
@Composable
private fun rememberSmoothLyricPositionMs(
    basePositionMs: Long,
    isPlaying: Boolean,
    enabled: Boolean,
): Long {
    if (!enabled || !isPlaying) return basePositionMs
    var smoothMs by remember { mutableLongStateOf(basePositionMs) }
    LaunchedEffect(basePositionMs, isPlaying, enabled) {
        smoothMs = basePositionMs
        val anchorFrame = withFrameNanos { it }
        while (true) {
            val nowFrame = withFrameNanos { it }
            val elapsedMs = ((nowFrame - anchorFrame) / 1_000_000L).coerceIn(0L, 450L)
            smoothMs = basePositionMs + elapsedMs
        }
    }
    return smoothMs
}

/**
 * Renders a word-by-word synced lyric line with Apple Music-style soft horizontal sweep,
 * luminous syllable glow, and zero-jitter GPU scale/float emphasis on the active word.
 */
@Composable
private fun KaraokeLyricLineText(
    line: LyricLine,
    positionMs: Long,
    activeColor: Color,
    inactiveColor: Color,
    glowColor: Color,
    style: TextStyle,
    textAlign: TextAlign = TextAlign.Start,
    maxLines: Int = Int.MAX_VALUE,
    compactScale: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var layoutResult by remember(line.text, style, maxLines) { mutableStateOf<TextLayoutResult?>(null) }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val baseGlowPx = with(density) { 8.dp.toPx() }
    val longGlowPx = with(density) { 13.dp.toPx() }
    val normalLiftPx = with(density) { (if (compactScale) 0.9.dp else 1.6.dp).toPx() }
    val longLiftPx = with(density) { (if (compactScale) 1.4.dp else 2.8.dp).toPx() }
    val resolvedGlowTint = remember(activeColor, glowColor) { lerp(activeColor, glowColor, 0.45f) }

    // Pre-compute character offset ranges and cached single-word TextLayouts once per line
    val wordLayouts = remember(line.words, style) {
        var cursor = 0
        line.words.map { word ->
            val startIdx = cursor
            val endIdx = startIdx + word.text.length
            cursor = endIdx
            val measured = if (word.text.isNotBlank()) {
                runCatching { textMeasurer.measure(word.text, style = style, maxLines = 1, softWrap = false) }.getOrNull()
            } else {
                null
            }
            Triple(startIdx, endIdx, measured)
        }
    }

    data class ActiveWordOverlay(
        val text: String,
        val startIdx: Int,
        val endIdx: Int,
        val progress: Float,
        val emphasis: Float,
        val scale: Float,
        val liftPx: Float,
        val glowAlpha: Float,
        val glowRadiusPx: Float,
        val layout: TextLayoutResult,
    )

    val overlays = mutableListOf<ActiveWordOverlay>()

    val baseAnnotated = buildAnnotatedString {
        val lr = layoutResult
        for (i in line.words.indices) {
            val word = line.words[i]
            val (startIdx, endIdx, measured) = wordLayouts[i]
            append(word.text)
            if (startIdx >= endIdx) continue

            val progress = word.progressAt(positionMs)
            val isSustained = word.durationMs >= 700L
            val maxGlowRadius = if (isSustained) longGlowPx else baseGlowPx
            val maxGlowAlpha = if (isSustained) 0.80f else 0.58f
            val maxExtraScale = when {
                compactScale && isSustained -> 0.06f
                compactScale -> 0.035f
                isSustained -> 0.11f
                else -> 0.06f
            }
            val maxLift = if (isSustained) longLiftPx else normalLiftPx

            // Continuous lift/glow envelope: eases up smoothly while sung (sin(p * π/2)),
            // peaks at p = 1.0, and glides back down over 420ms after finishing.
            val emphasis = when {
                progress <= 0f -> 0f
                progress < 1f -> kotlin.math.sin(progress * (Math.PI * 0.5)).toFloat().coerceIn(0f, 1f)
                else -> {
                    val tailMs = (positionMs - word.endMs).coerceAtLeast(0L)
                    val t = (tailMs / 420f).coerceIn(0f, 1f)
                    (1f - t) * (1f - t)
                }
            }

            // Can we promote this word into a zero-jitter scaled/floating GPU overlay?
            val canOverlay = emphasis > 0.015f &&
                measured != null &&
                lr != null &&
                word.text.isNotBlank() &&
                endIdx <= lr.layoutInput.text.length &&
                runCatching {
                    val fb = lr.getBoundingBox(startIdx)
                    val lb = lr.getBoundingBox(endIdx - 1)
                    fb.top == lb.top && lb.right > fb.left + 1f
                }.getOrDefault(false)

            if (canOverlay) {
                overlays.add(
                    ActiveWordOverlay(
                        text = word.text,
                        startIdx = startIdx,
                        endIdx = endIdx,
                        progress = progress,
                        emphasis = emphasis,
                        scale = 1f + maxExtraScale * emphasis,
                        liftPx = maxLift * emphasis,
                        glowAlpha = maxGlowAlpha * (0.28f + 0.72f * emphasis),
                        glowRadiusPx = maxGlowRadius * (0.55f + 0.45f * emphasis),
                        layout = measured,
                    ),
                )
                // Hide base glyph so only the scaled, glowing overlay renders
                addStyle(SpanStyle(color = Color.Transparent), startIdx, endIdx)
            } else {
                val spanStyle = when {
                    progress >= 1f -> SpanStyle(color = activeColor)
                    progress <= 0f -> SpanStyle(color = inactiveColor)
                    else -> {
                        val glowShadow = if (word.text.isNotBlank()) {
                            Shadow(
                                color = resolvedGlowTint.copy(alpha = maxGlowAlpha * emphasis),
                                offset = Offset.Zero,
                                blurRadius = maxGlowRadius * (0.55f + 0.45f * emphasis),
                            )
                        } else {
                            null
                        }
                        SpanStyle(color = lerp(inactiveColor, activeColor, progress), shadow = glowShadow)
                    }
                }
                addStyle(spanStyle, startIdx, endIdx)
            }
        }
    }

    Text(
        text = baseAnnotated,
        style = style,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = if (maxLines == 1) TextOverflow.Ellipsis else TextOverflow.Clip,
        onTextLayout = { layoutResult = it },
        modifier = modifier.drawWithContent {
            drawContent()
            val lr = layoutResult ?: return@drawWithContent
            for (ov in overlays) {
                if (ov.endIdx > lr.layoutInput.text.length) continue
                val firstBox = lr.getBoundingBox(ov.startIdx)
                val lastBox = lr.getBoundingBox(ov.endIdx - 1)
                val lineIdx = lr.getLineForOffset(ov.startIdx)
                val drawX = firstBox.left
                val drawY = lr.getLineBaseline(lineIdx) - ov.layout.firstBaseline
                val pivotX = (firstBox.left + lastBox.right) * 0.5f
                val pivotY = (firstBox.top + lastBox.bottom) * 0.5f
                val wordW = ov.layout.size.width.toFloat().coerceAtLeast(1f)
                val glowShadow = Shadow(
                    color = resolvedGlowTint.copy(alpha = ov.glowAlpha),
                    offset = Offset.Zero,
                    blurRadius = ov.glowRadiusPx,
                )

                withTransform({
                    translate(top = -ov.liftPx)
                    scale(
                        scaleX = ov.scale,
                        scaleY = ov.scale,
                        pivot = Offset(pivotX, pivotY),
                    )
                }) {
                    if (ov.progress >= 1f) {
                        drawText(
                            textLayoutResult = ov.layout,
                            color = activeColor,
                            topLeft = Offset(drawX, drawY),
                            shadow = glowShadow,
                        )
                    } else {
                        val softEdge = 0.14f
                        val p0 = (ov.progress - softEdge).coerceIn(0f, 1f)
                        val p1 = (ov.progress + softEdge).coerceIn(0f, 1f)
                        val sweep = Brush.horizontalGradient(
                            0f to activeColor,
                            p0 to activeColor,
                            p1 to inactiveColor,
                            1f to inactiveColor,
                            startX = 0f,
                            endX = wordW,
                        )
                        drawText(
                            textLayoutResult = ov.layout,
                            brush = sweep,
                            topLeft = Offset(drawX, drawY),
                            shadow = glowShadow,
                        )
                    }
                }
            }
        },
    )
}
