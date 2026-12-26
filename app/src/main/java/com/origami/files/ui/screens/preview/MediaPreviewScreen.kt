package com.origami.files.ui.screens.preview

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.origami.files.R
import com.origami.files.data.AlbumPalette
import com.origami.files.data.AlbumPaletteExtractor
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.RemoteProtocol
import com.origami.files.media.AudioPlaybackManager
import com.origami.files.ui.components.FileTypeBadge
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppStatusColors
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ColorStyle
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.LocalAppColors
import com.origami.files.ui.theme.OrigamiColors
import com.origami.files.ui.theme.ShadowLevel
import com.origami.files.ui.theme.buildAppColorScheme
import com.origami.files.ui.theme.origamiShadow

@Immutable
internal data class ImmersivePlayerColors(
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
    val spec = MaterialTheme.motionScheme.slowEffectsSpec<Color>()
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
    lyricTranslation: String,
    onLyricTranslationChange: (String) -> Unit,
    strictRubyRomanization: Boolean = true,
    autoLyricTiming: Boolean = false,
    onClose: () -> Unit,
    onOpenExternal: ((FileItem) -> Unit)? = null,
    onAddToPlaylist: ((FileItem) -> Unit)? = null,
) {
    val state by audioManager.state.collectAsStateWithLifecycle()
    val item = state.currentTrack ?: return
    val tracks = state.tracks.ifEmpty { listOf(item) }
    val trackIndex = state.trackIndex.coerceIn(0, tracks.lastIndex)

    var scrubbing by remember(item.path) { mutableStateOf(false) }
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

    val timing = rememberLyricTiming(
        item, state.resolvedMeta.lyrics, state.durationMs,
        enabled = autoLyricTiming,
        remote = audioManager.remoteTiming?.takeIf { it.item == item && state.errorMessage == null },
    )
    val sourceLyrics = timing.lyrics
    val locale = LocalConfiguration.current.locales[0]
    val lyrics = remember(sourceLyrics, lyricTranslation, locale) {
        sourceLyrics.withTranslation(lyricTranslation, locale)
    }
    val smoothPositionMs = rememberSmoothLyricPositionMs(
        basePositionMs = displayPositionMs,
        livePositionProvider = audioManager::livePositionMs,
        timelineKey = item.path to state.timelineEpoch,
        isPlaying = state.isPlaying && !state.isBuffering && !scrubbing,
        enabled = lyrics.hasWordTiming,
        snapWhenPaused = scrubbing,
    )
    val activeLyricIndex by remember(lyrics, smoothPositionMs) {
        derivedStateOf { lyrics.activeIndexAt(smoothPositionMs.value) }
    }

    // Derive full immersive palette from album artwork (or app primary fallback)
    val fallbackSeed = AppTheme.colorScheme.primary.toArgb()
    val pureBlack = AppTheme.settings.pureBlack
    val targetPalette = remember(state.resolvedMeta.albumPalette, fallbackSeed) {
        state.resolvedMeta.albumPalette ?: AlbumPaletteExtractor.fromSeedArgb(fallbackSeed)
    }
    val localBaseScheme = remember(targetPalette.accentArgb, pureBlack) {
        buildAppColorScheme(
            seedColor = Color(targetPalette.accentArgb),
            isDark = true,
            style = ColorStyle.VIVID,
            pureBlack = pureBlack,
        )
    }
    val colorAnimSpec = MaterialTheme.motionScheme.slowEffectsSpec<Color>()
    val localScheme = localBaseScheme.copy(
        primary = animateColorAsState(localBaseScheme.primary, colorAnimSpec, label = "lpPrimary").value,
        onPrimary = animateColorAsState(localBaseScheme.onPrimary, colorAnimSpec, label = "lpOnPrimary").value,
        primaryContainer = animateColorAsState(localBaseScheme.primaryContainer, colorAnimSpec, label = "lpPrimaryC").value,
        onPrimaryContainer = animateColorAsState(localBaseScheme.onPrimaryContainer, colorAnimSpec, label = "lpOnPrimaryC").value,
        secondaryContainer = animateColorAsState(localBaseScheme.secondaryContainer, colorAnimSpec, label = "lpSecondaryC").value,
        onSecondaryContainer = animateColorAsState(localBaseScheme.onSecondaryContainer, colorAnimSpec, label = "lpOnSecondaryC").value,
        surface = animateColorAsState(localBaseScheme.surface, colorAnimSpec, label = "lpSurface").value,
        onSurface = animateColorAsState(localBaseScheme.onSurface, colorAnimSpec, label = "lpOnSurface").value,
        onSurfaceVariant = animateColorAsState(localBaseScheme.onSurfaceVariant, colorAnimSpec, label = "lpOnSurfaceV").value,
    )
    val localAppColors = remember(localScheme) {
        OrigamiColors(
            status = AppStatusColors.from(localScheme, isDark = true, style = ColorStyle.VIVID),
            isDark = true,
            colorStyle = ColorStyle.VIVID,
        )
    }
    val colors = rememberImmersivePlayerColors(targetPalette)
    val reducedMotion = AppTheme.reducedMotion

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

    // Gentle living ambient glow drift while playing (static when paused or reduced motion)
    val orbPhase = if (state.isPlaying && !reducedMotion) {
        val ambientTransition = rememberInfiniteTransition(label = "albumOrbDrift")
        ambientTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 10_000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "orbPhase",
        )
    } else null

    CompositionLocalProvider(LocalAppColors provides localAppColors) {
    MaterialExpressiveTheme(
        colorScheme = localScheme,
        typography = MaterialTheme.typography,
        shapes = AppShapes.material,
        motionScheme = MotionScheme.expressive(),
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics(mergeDescendants = false) { isTraversalGroup = true }
            .pointerInput(Unit) {}
            .background(
                Brush.verticalGradient(
                    colors = if (pureBlack) {
                        listOf(Color.Black, colors.bgBottom, Color.Black)
                    } else {
                        listOf(colors.bgTop, colors.bgMid, colors.bgBottom)
                    },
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
                    val drift = orbPhase?.value ?: 0.35f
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
                            colorStops = if (pureBlack) {
                                arrayOf(
                                    0.0f to Color.Black.copy(alpha = 0.62f),
                                    0.45f to Color.Black.copy(alpha = 0.35f),
                                    1.0f to Color.Black.copy(alpha = 0.94f),
                                )
                            } else {
                                arrayOf(
                                    0.0f to colors.bgTop.copy(alpha = 0.32f),
                                    0.45f to Color.Transparent,
                                    1.0f to colors.bgBottom.copy(alpha = 0.82f),
                                )
                            },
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
                scrubbing = false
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
                                            .origamiShadow(AppShapes.Xl, ShadowLevel.E1, isDark = true)
                                            .clip(AppShapes.Xl)
                                            .background(colors.surfaceDock)
                                            .border(1.dp, colors.surfaceRim, AppShapes.Xl)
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
                                    timingStatusLabel = timing.statusLabel,
                                    bitmap = state.resolvedMeta.artworkBitmap,
                                    title = state.displayTitle,
                                    subtitle = state.displaySubtitle,
                                    lyrics = lyrics,
                                    activeLyricIndex = activeLyricIndex,
                                    positionMs = smoothPositionMs,
                                    colors = colors,
                                    hasOnlineLyricOverride = state.hasOnlineLyricOverride,
                                    translationChoice = lyricTranslation,
                                    onTranslationChange = onLyricTranslationChange,
                                    onBackToCover = { showLyricsFull = false },
                                    onSeekTo = { targetMs ->
                                        audioManager.seekTo(targetMs, ensurePlaying = true)
                                    },
                                    onSearchOnlineLyrics = openLyricsSearch,
                                    onRestoreLocalLyrics = audioManager::clearOnlineLyricOverride,
                                    strictRubyRomanization = strictRubyRomanization,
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
                                timingStatusLabel = timing.statusLabel,
                                bitmap = state.resolvedMeta.artworkBitmap,
                                title = state.displayTitle,
                                subtitle = state.displaySubtitle,
                                lyrics = lyrics,
                                activeLyricIndex = activeLyricIndex,
                                positionMs = smoothPositionMs,
                                colors = colors,
                                hasOnlineLyricOverride = state.hasOnlineLyricOverride,
                                translationChoice = lyricTranslation,
                                onTranslationChange = onLyricTranslationChange,
                                onBackToCover = { showLyricsFull = false },
                                onSeekTo = { targetMs ->
                                    audioManager.seekTo(targetMs, ensurePlaying = true)
                                },
                                onSearchOnlineLyrics = openLyricsSearch,
                                onRestoreLocalLyrics = audioManager::clearOnlineLyricOverride,
                                strictRubyRomanization = strictRubyRomanization,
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
    }
}
