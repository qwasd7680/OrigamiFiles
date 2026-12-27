package com.origami.files.ui.screens.preview

import android.graphics.Bitmap
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.origami.files.R
import com.origami.files.data.*
import com.origami.files.media.AudioLoopMode
import com.origami.files.ui.components.FileTypeBadge
import com.origami.files.ui.theme.*

@Composable
internal fun AlbumGlassIconButton(
    icon: ImageVector, contentDescription: String, colors: ImmersivePlayerColors,
    size: Dp = 40.dp, modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    Box(modifier.size(size).clip(CircleShape).background(colors.surfacePill).border(0.75.dp, colors.surfaceRim, CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription, tint = colors.onPrimary, modifier = Modifier.size(21.dp))
    }
}

@Composable
internal fun AlbumArtworkCard(bitmap: Bitmap?, title: String, size: Dp, scale: Float, colors: ImmersivePlayerColors, badgeSize: Dp, onClick: () -> Unit) {
    Box(Modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale }
        .drawBehind { drawCircle(Brush.radialGradient(listOf(colors.glowPrimary.copy(0.42f), Color.Transparent), radius = this.size.maxDimension * 0.72f)) }
        .origamiShadow(AppShapes.Xl, ShadowLevel.E1, true)
        .clip(AppShapes.Xl).background(colors.surfaceDock).border(1.dp, colors.surfaceRim, AppShapes.Xl).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(remember(bitmap) { bitmap.asImageBitmap() }, title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else FileTypeBadge(FileCategory.AUDIO, badgeSize)
    }
}

@Composable
internal fun SpecBadgePill(text: String, colors: ImmersivePlayerColors, compact: Boolean = false) {
    Box(Modifier.clip(AppShapes.Full).background(colors.accent.copy(0.16f)).border(0.75.dp, colors.accent.copy(0.42f), AppShapes.Full)
        .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 3.dp else 4.dp)) {
        Text(text, style = if (compact) AppText.CAPTION2.style(true, AppTheme.fontFamily) else DashboardText.label(AppTheme.fontFamily),
            color = colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun PlayerSeekAndDock(
    compact: Boolean, positionMs: Long, displayPositionMs: Long, durationMs: Long, scrubbing: Boolean, scrubFraction: Float,
    trackIndex: Int, trackCount: Int, isPlaying: Boolean, loopMode: AudioLoopMode, colors: ImmersivePlayerColors,
    onScrubChange: (Float) -> Unit, onScrubFinish: () -> Unit, onCycleLoop: () -> Unit,
    onPrevious: () -> Unit, onTogglePlay: () -> Unit, onNext: () -> Unit, onOpenPlaylist: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = if (compact) 0.dp else AppSpace.space24, vertical = if (compact) AppSpace.space4 else AppSpace.space12), horizontalAlignment = Alignment.CenterHorizontally) {
        val fraction = if (scrubbing) scrubFraction else if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
        Slider(fraction, onScrubChange, Modifier.fillMaxWidth(), durationMs > 0L, onValueChangeFinished = onScrubFinish,
            colors = SliderDefaults.colors(colors.accent, colors.accent, inactiveTrackColor = colors.onPrimary.copy(0.20f),
                disabledThumbColor = colors.onSecondary.copy(0.4f), disabledActiveTrackColor = colors.onSecondary.copy(0.25f), disabledInactiveTrackColor = colors.onPrimary.copy(0.12f)))
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(FileFormatters.formatDuration(displayPositionMs), style = DashboardText.label(AppTheme.fontFamily), color = colors.onSecondary)
            Text("${trackIndex + 1} / $trackCount", style = DashboardText.label(AppTheme.fontFamily), color = colors.onSecondary)
            Text(if (durationMs > 0L) FileFormatters.formatDuration(durationMs) else "--:--", style = DashboardText.label(AppTheme.fontFamily), color = colors.onSecondary)
        }
        Spacer(Modifier.height(if (compact) AppSpace.space10 else AppSpace.space16))
        Row(Modifier.clip(AppShapes.Full).background(colors.surfaceDock).border(0.8.dp, colors.surfaceRim, AppShapes.Full)
            .padding(horizontal = if (compact) AppSpace.space10 else AppSpace.space14, vertical = if (compact) AppSpace.space6 else AppSpace.space8),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) AppSpace.space4 else AppSpace.space8)) {
            val btnMod = if (compact) Modifier.size(40.dp) else Modifier
            val skipSize = if (compact) 25.dp else 28.dp
            IconButton(onCycleLoop, btnMod) {
                Icon(when (loopMode) { AudioLoopMode.LIST -> Icons.Rounded.Repeat; AudioLoopMode.SINGLE -> Icons.Rounded.RepeatOne; AudioLoopMode.SHUFFLE -> Icons.Rounded.Shuffle },
                    loopMode.label, tint = if (loopMode == AudioLoopMode.LIST) colors.onSecondary else colors.accent)
            }
            IconButton(onPrevious, btnMod) { Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.media_prev), Modifier.size(skipSize), colors.onPrimary) }
            val playSize = if (compact) 52.dp else 72.dp
            val playInteraction = remember { MutableInteractionSource() }
            val playPressed by playInteraction.collectIsPressedAsState()
            val playCorner by animateDpAsState(if (playPressed) AppCorner.LG else playSize / 2f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "playMorphCorner")
            Box(Modifier.size(playSize).clip(AppShapes.of(playCorner)).background(colors.accent).clickable(playInteraction, null, onClick = onTogglePlay), contentAlignment = Alignment.Center) {
                Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (isPlaying) R.string.media_pause else R.string.media_play),
                    tint = colors.onAccent, modifier = Modifier.size(if (compact) 28.dp else 36.dp))
            }
            IconButton(onNext, btnMod) { Icon(Icons.Rounded.SkipNext, stringResource(R.string.media_next), Modifier.size(skipSize), colors.onPrimary) }
            IconButton(onOpenPlaylist, btnMod) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.audio_playlist_cd), tint = colors.onSecondary) }
        }
        if (!compact) Spacer(Modifier.height(AppSpace.space10))
    }
}

@Composable
internal fun CoverStageContent(
    bitmap: Bitmap?, title: String, subtitle: String, specBadge: String, isPlaying: Boolean,
    lyrics: ParsedLyrics, activeLyricIndex: Int, positionMs: State<Long>, colors: ImmersivePlayerColors, onToggleLyrics: () -> Unit,
) {
    val coverScale by animateFloatAsState(if (isPlaying) 1f else 0.88f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "albumCoverScale")
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = AppSpace.space24), contentAlignment = Alignment.Center) {
        val tight = maxHeight < 480.dp
        val coverSize = minOf(minOf(maxWidth * 0.78f, 320.dp), (maxHeight - if (specBadge.isNotBlank()) 248.dp else 218.dp).coerceAtLeast(144.dp)).coerceIn(144.dp, 320.dp)
        Column(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
            AlbumArtworkCard(bitmap, title, coverSize, coverScale, colors, (coverSize * 0.36f).coerceIn(56.dp, 96.dp), onToggleLyrics)
            Spacer(Modifier.height(if (tight) 14.dp else AppSpace.space22))
            Text(title, style = AppText.TITLE2.style(true, AppTheme.fontFamily), color = colors.onPrimary, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(AppSpace.space6))
            Text(subtitle, style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily), color = colors.onSecondary, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (specBadge.isNotBlank()) { Spacer(Modifier.height(if (tight) 8.dp else 10.dp)); SpecBadgePill(specBadge, colors) }
            Spacer(Modifier.height(if (tight) 12.dp else AppSpace.space18))
            InlineLyricsPreviewCard(lyrics, activeLyricIndex, positionMs, colors, onToggleLyrics = onToggleLyrics)
        }
    }
}
