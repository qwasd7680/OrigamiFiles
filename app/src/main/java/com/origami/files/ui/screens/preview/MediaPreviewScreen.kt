package com.origami.files.ui.screens.preview

import android.app.Activity
import android.content.*
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.origami.files.R
import com.origami.files.data.*
import com.origami.files.media.AudioPlaybackManager
import com.origami.files.ui.theme.*

@Immutable
internal data class ImmersivePlayerColors(
    val bgTop: Color, val bgMid: Color, val bgBottom: Color, val glowPrimary: Color, val glowSecondary: Color,
    val accent: Color, val onAccent: Color, val surfacePill: Color, val surfaceDock: Color, val surfaceRim: Color,
    val onPrimary: Color, val onSecondary: Color,
)

@Composable
private fun animArgb(argb: Int, spec: AnimationSpec<Color>, label: String): Color =
    animateColorAsState(Color(argb), spec, label = label).value

@Composable
private fun animColor(target: Color, spec: AnimationSpec<Color>, label: String): Color =
    animateColorAsState(target, spec, label = label).value

@Composable
private fun rememberImmersivePlayerColors(p: AlbumPalette): ImmersivePlayerColors {
    val s = MaterialTheme.motionScheme.slowEffectsSpec<Color>()
    return ImmersivePlayerColors(
        animArgb(p.bgTopArgb, s, "pBgTop"), animArgb(p.bgMidArgb, s, "pBgMid"), animArgb(p.bgBottomArgb, s, "pBgBottom"),
        animArgb(p.glowPrimaryArgb, s, "pGlow1"), animArgb(p.glowSecondaryArgb, s, "pGlow2"),
        animArgb(p.accentArgb, s, "pAccent"), animArgb(p.onAccentArgb, s, "pOnAccent"),
        animArgb(p.surfacePillArgb, s, "pPill"), animArgb(p.surfaceDockArgb, s, "pDock"), animArgb(p.surfaceRimArgb, s, "pRim"),
        animArgb(p.onStagePrimaryArgb, s, "pOnPrim"), animArgb(p.onStageSecondaryArgb, s, "pOnSec"),
    )
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) { if (ctx is Activity) return ctx; ctx = ctx.baseContext }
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

    val openLyricsSearch = {
        val q = listOfNotNull(state.displayTitle.takeIf { it.isNotBlank() }, state.displayArtist?.takeIf { it.isNotBlank() }).joinToString(" ")
        audioManager.resetLyricsSearchState(q)
        showLyricsSearchSheet = true
        if (q.isNotBlank()) audioManager.searchOnlineLyrics(q)
    }
    val displayPositionMs = if (scrubbing && state.durationMs > 0L) (scrubFraction * state.durationMs).toLong() else state.positionMs
    val timing = rememberLyricTiming(item, state.resolvedMeta.lyrics, state.durationMs, autoLyricTiming,
        audioManager.remoteTiming?.takeIf { it.item == item && state.errorMessage == null })
    val locale = LocalConfiguration.current.locales[0]
    val lyrics = remember(timing.lyrics, lyricTranslation, locale) { timing.lyrics.withTranslation(lyricTranslation, locale) }
    val smoothPositionMs = rememberSmoothLyricPositionMs(displayPositionMs, state.isPlaying && !state.isBuffering && !scrubbing,
        lyrics.hasWordTiming, audioManager::livePositionMs, item.path to state.timelineEpoch, scrubbing)
    val activeLyricIndex by remember(lyrics, smoothPositionMs) { derivedStateOf { lyrics.activeIndexAt(smoothPositionMs.value) } }

    val fallbackSeed = AppTheme.colorScheme.primary.toArgb()
    val pureBlack = AppTheme.settings.pureBlack
    val targetPalette = remember(state.resolvedMeta.albumPalette, fallbackSeed) { state.resolvedMeta.albumPalette ?: AlbumPaletteExtractor.fromSeedArgb(fallbackSeed) }
    val localBase = remember(targetPalette.accentArgb, pureBlack) { buildAppColorScheme(Color(targetPalette.accentArgb), true, ColorStyle.VIVID, pureBlack) }
    val cSpec = MaterialTheme.motionScheme.slowEffectsSpec<Color>()
    val localScheme = localBase.copy(
        primary = animColor(localBase.primary, cSpec, "lpPrimary"), onPrimary = animColor(localBase.onPrimary, cSpec, "lpOnPrimary"),
        primaryContainer = animColor(localBase.primaryContainer, cSpec, "lpPrimaryC"), onPrimaryContainer = animColor(localBase.onPrimaryContainer, cSpec, "lpOnPrimaryC"),
        secondaryContainer = animColor(localBase.secondaryContainer, cSpec, "lpSecondaryC"), onSecondaryContainer = animColor(localBase.onSecondaryContainer, cSpec, "lpOnSecondaryC"),
        surface = animColor(localBase.surface, cSpec, "lpSurface"), onSurface = animColor(localBase.onSurface, cSpec, "lpOnSurface"),
        onSurfaceVariant = animColor(localBase.onSurfaceVariant, cSpec, "lpOnSurfaceV"),
    )
    val localAppColors = remember(localScheme) { OrigamiColors(AppStatusColors.from(localScheme, true, ColorStyle.VIVID), true, ColorStyle.VIVID) }
    val colors = rememberImmersivePlayerColors(targetPalette)
    val view = LocalView.current
    fun applyDarkBars() {
        view.context.findActivity()?.window?.let { WindowCompat.getInsetsController(it, view) }?.apply {
            isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false
        }
    }
    SideEffect { applyDarkBars() }
    DisposableEffect(view) {
        val controller = view.context.findActivity()?.window?.let { WindowCompat.getInsetsController(it, view) }
        val prevS = controller?.isAppearanceLightStatusBars; val prevN = controller?.isAppearanceLightNavigationBars
        applyDarkBars()
        onDispose { if (controller != null) { if (prevS != null) controller.isAppearanceLightStatusBars = prevS; if (prevN != null) controller.isAppearanceLightNavigationBars = prevN } }
    }

    val orbPhase = if (state.isPlaying && !AppTheme.reducedMotion) rememberInfiniteTransition(label = "albumOrbDrift").animateFloat(
        0f, 1f, infiniteRepeatable(tween(10_000, easing = LinearEasing), RepeatMode.Reverse), label = "orbPhase") else null

    CompositionLocalProvider(LocalAppColors provides localAppColors) {
        MaterialExpressiveTheme(colorScheme = localScheme, typography = MaterialTheme.typography, shapes = AppShapes.material, motionScheme = MotionScheme.expressive()) {
            Box(Modifier.fillMaxSize().semantics(false) { isTraversalGroup = true }.pointerInput(Unit) {}
                .background(Brush.verticalGradient(if (pureBlack) listOf(Color.Black, colors.bgBottom, Color.Black) else listOf(colors.bgTop, colors.bgMid, colors.bgBottom)))) {
                state.resolvedMeta.artworkBitmap?.let { bmp ->
                    Image(remember(bmp) { bmp.asImageBitmap() }, null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().then(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(54.dp) else Modifier)
                            .alpha(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.28f else 0.12f))
                }
                Box(Modifier.fillMaxSize().drawBehind {
                    val d = orbPhase?.value ?: 0.35f
                    drawRect(Brush.radialGradient(listOf(colors.glowPrimary.copy(0.44f), colors.glowPrimary.copy(0.14f), Color.Transparent), Offset(size.width * (0.20f + 0.14f * d), size.height * (0.22f + 0.06f * d)), size.width * 0.95f))
                    drawRect(Brush.radialGradient(listOf(colors.glowSecondary.copy(0.36f), colors.glowSecondary.copy(0.10f), Color.Transparent), Offset(size.width * (0.85f - 0.15f * d), size.height * (0.72f - 0.08f * d)), size.width * 0.90f))
                    drawRect(Brush.verticalGradient(colorStops = if (pureBlack) arrayOf(0f to Color.Black.copy(0.62f), 0.45f to Color.Black.copy(0.35f), 1f to Color.Black.copy(0.94f))
                    else arrayOf(0f to colors.bgTop.copy(0.32f), 0.45f to Color.Transparent, 1f to colors.bgBottom.copy(0.82f))))
                })

                val specBadge = remember(item.isRemoteSmb, item.remoteProtocol, state.audioFormatSummary, state.decoderLabel) {
                    buildList { if (item.isRemoteSmb) add((item.remoteProtocol ?: RemoteProtocol.SMB).label); state.audioFormatSummary?.let(::add); state.decoderLabel?.let(::add) }.joinToString(" · ")
                }
                val seekAndDock: @Composable (Boolean) -> Unit = { compact ->
                    PlayerSeekAndDock(compact, state.positionMs, displayPositionMs, state.durationMs, scrubbing, scrubFraction, trackIndex, tracks.size, state.isPlaying, state.loopMode, colors,
                        onScrubChange = { scrubbing = true; scrubFraction = it },
                        onScrubFinish = { if (state.durationMs > 0L) audioManager.seekTo((scrubFraction * state.durationMs).toLong().coerceIn(0L, state.durationMs), false); scrubbing = false },
                        onCycleLoop = audioManager::cycleLoopMode, onPrevious = audioManager::previousTrack, onTogglePlay = audioManager::togglePlayPause,
                        onNext = { audioManager.advanceTrack(true) }, onOpenPlaylist = { showPlaylistSheet = true })
                }
                val lyricsStage: @Composable (Boolean) -> Unit = { compact ->
                    LyricsStageContent(state.resolvedMeta.artworkBitmap, state.displayTitle, state.displaySubtitle, lyrics, activeLyricIndex, smoothPositionMs, colors,
                        state.hasOnlineLyricOverride, lyricTranslation, onLyricTranslationChange, { showLyricsFull = false },
                        { audioManager.seekTo(it, true) }, openLyricsSearch, audioManager::clearOnlineLyricOverride,
                        strictRubyRomanization, timing.statusLabel, compactHeader = compact, compactMode = compact)
                }

                BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().displayCutoutPadding()) {
                    val isLandscape = maxWidth > maxHeight
                    LaunchedEffect(isLandscape) { scrubbing = false; applyDarkBars() }
                    val btnSize = if (isLandscape) 36.dp else 40.dp
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = if (isLandscape) AppSpace.space24 else AppSpace.space16, vertical = if (isLandscape) AppSpace.space6 else AppSpace.space12)) {
                            AlbumGlassIconButton(if (keepAliveOnClose) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.ArrowBack,
                                stringResource(if (keepAliveOnClose) R.string.player_minimize_cd else R.string.common_back), colors, btnSize, Modifier.align(Alignment.CenterStart), onClose)
                            Row(Modifier.align(Alignment.Center).clip(AppShapes.Full).background(colors.surfacePill).border(0.75.dp, colors.surfaceRim, AppShapes.Full)
                                .clickable { showLyricsFull = !showLyricsFull }.padding(horizontal = 14.dp, vertical = if (isLandscape) 5.dp else 7.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(if (showLyricsFull) Icons.Rounded.Album else Icons.Rounded.Lyrics, null, tint = colors.accent, modifier = Modifier.size(16.dp))
                                Text(if (showLyricsFull) stringResource(R.string.audio_toggle_cover) else if (lyrics.lines.isNotEmpty()) stringResource(R.string.audio_toggle_lyrics) else "${trackIndex + 1} / ${tracks.size}",
                                    style = AppText.CAPTION1.style(true, AppTheme.fontFamily), color = colors.onPrimary)
                            }
                            when {
                                onAddToPlaylist != null -> AlbumGlassIconButton(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(R.string.player_add_to_playlist), colors, btnSize, Modifier.align(Alignment.CenterEnd)) { onAddToPlaylist(item) }
                                onOpenExternal != null -> AlbumGlassIconButton(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.audio_open_external_cd), colors, btnSize, Modifier.align(Alignment.CenterEnd)) { audioManager.pause(); onOpenExternal(item) }
                            }
                        }
                        if (isLandscape) {
                            Row(Modifier.weight(1f).fillMaxWidth().padding(start = AppSpace.space24, end = AppSpace.space24, bottom = AppSpace.space8),
                                Arrangement.spacedBy(AppSpace.space24), Alignment.CenterVertically) {
                                BoxWithConstraints(Modifier.weight(0.45f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                    val coverSize = (maxHeight - 134.dp).coerceIn(104.dp, 224.dp)
                                    val coverScale by animateFloatAsState(if (state.isPlaying && !state.isBuffering) 1f else 0.94f, AppSprings.cardPress(), label = "landscapeCoverScale")
                                    Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
                                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                            AlbumArtworkCard(state.resolvedMeta.artworkBitmap, state.displayTitle, coverSize, coverScale, colors, (coverSize * 0.40f).coerceIn(48.dp, 84.dp)) { showLyricsFull = !showLyricsFull }
                                        }
                                        seekAndDock(true)
                                    }
                                }
                                AnimatedContent(showLyricsFull, Modifier.weight(0.55f).fillMaxHeight(), transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) }, label = "landscapeStageMode") { expanded ->
                                    if (expanded) lyricsStage(true)
                                    else Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.Start) {
                                        Text(state.displayTitle, style = AppText.TITLE2.style(true, AppTheme.fontFamily), color = colors.onPrimary, maxLines = 1, softWrap = false,
                                            modifier = Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE, velocity = 28.dp))
                                        Spacer(Modifier.height(AppSpace.space4))
                                        Text(state.displaySubtitle, style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily), color = colors.onSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (specBadge.isNotBlank()) { Spacer(Modifier.height(AppSpace.space10)); SpecBadgePill(specBadge, colors, compact = true) }
                                        Spacer(Modifier.height(AppSpace.space16))
                                        InlineLyricsPreviewCard(lyrics, activeLyricIndex, smoothPositionMs, colors, alignStart = true) { showLyricsFull = true }
                                    }
                                }
                            }
                        } else {
                            AnimatedContent(showLyricsFull, Modifier.weight(1f).fillMaxWidth(), transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) }, label = "audioStageMode") { expanded ->
                                if (!expanded) CoverStageContent(state.resolvedMeta.artworkBitmap, state.displayTitle, state.displaySubtitle, specBadge, state.isPlaying && !state.isBuffering, lyrics, activeLyricIndex, smoothPositionMs, colors) { showLyricsFull = true }
                                else lyricsStage(false)
                            }
                            seekAndDock(false)
                        }
                    }
                }

                AnimatedVisibility(state.resumeBannerMs != null && state.errorMessage == null, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp), fadeIn(tween(180)), fadeOut(tween(220))) {
                    state.resumeBannerMs?.let { resumedAt ->
                        Row(Modifier.clip(AppShapes.Full).background(colors.surfaceDock).border(0.75.dp, colors.surfaceRim, AppShapes.Full).padding(14.dp, 8.dp),
                            Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                            Text(stringResource(R.string.audio_resumed_at, FileFormatters.formatDuration(resumedAt)), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = colors.onPrimary)
                            Text(stringResource(R.string.audio_restart_from_start), style = AppText.CAPTION1.style(true, AppTheme.fontFamily), color = colors.accent,
                                modifier = Modifier.clip(AppShapes.Full).clickable { audioManager.restartFromBeginning() }.padding(6.dp, 2.dp))
                        }
                    }
                }

                if (state.isBuffering && state.errorMessage == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Row(Modifier.clip(AppShapes.Xl).background(colors.surfaceDock).border(0.75.dp, colors.surfaceRim, AppShapes.Xl).padding(18.dp, 12.dp),
                            Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            LoadingIndicator(Modifier.size(24.dp), color = colors.accent)
                            Text(if (item.isRemoteSmb) stringResource(R.string.audio_buffering_remote, (item.remoteProtocol ?: RemoteProtocol.SMB).label) else stringResource(R.string.common_loading),
                                style = AppText.CAPTION1.style(true, AppTheme.fontFamily), color = colors.onPrimary)
                        }
                    }
                }

                state.errorMessage?.let { err ->
                    Box(Modifier.fillMaxSize().background(colors.bgBottom.copy(0.88f)).padding(horizontal = AppSpace.space32), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                            Icon(Icons.Rounded.MusicOff, null, tint = colors.onSecondary, modifier = Modifier.size(AppSpace.space48))
                            Text(err, style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily), color = colors.onPrimary, textAlign = TextAlign.Center)
                            if (onOpenExternal != null) Button({ onOpenExternal(item) }, shape = AppShapes.Full, colors = ButtonDefaults.buttonColors(colors.accent, colors.onAccent)) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(AppSpace.space18)); Spacer(Modifier.size(AppSpace.space6))
                                Text(stringResource(R.string.audio_open_external_btn))
                            }
                        }
                    }
                }
            }

            if (showPlaylistSheet) AudioPlaylistSheet(tracks, trackIndex, colors, { audioManager.selectTrack(it); showPlaylistSheet = false }) { showPlaylistSheet = false }
            if (showLyricsSearchSheet) OnlineLyricsSearchSheet(lyricsSearchState, state.hasOnlineLyricOverride, colors,
                audioManager::resetLyricsSearchState, audioManager::searchOnlineLyrics,
                { audioManager.applyOnlineLyric(it); showLyricsSearchSheet = false; showLyricsFull = true },
                { audioManager.clearOnlineLyricOverride(); showLyricsSearchSheet = false }) { showLyricsSearchSheet = false }
        }
    }
}
