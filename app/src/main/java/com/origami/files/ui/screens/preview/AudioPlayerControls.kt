package com.origami.files.ui.screens.preview

import android.graphics.Bitmap
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.ParsedLyrics
import com.origami.files.media.AudioLoopMode
import com.origami.files.ui.components.FileTypeBadge
import com.origami.files.ui.components.OrigamiSlider
import com.origami.files.ui.theme.AppCorner
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.DashboardText
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.ShadowLevel
import com.origami.files.ui.theme.origamiShadow

@Composable
internal fun AlbumGlassIconButton(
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
internal fun AlbumArtworkCard(
    bitmap: Bitmap?,
    title: String,
    size: Dp,
    scale: Float,
    colors: ImmersivePlayerColors,
    badgeSize: Dp,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    // Scale the halo and the shadow together, but clip only the artwork.
    val haloSize = if (compact) size else size + 10.dp
    val glowAlpha = if (compact) 0.44f else 0.42f
    Box(
        modifier = Modifier
            .sizeIn(maxWidth = haloSize, maxHeight = haloSize)
            .aspectRatio(1f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .drawBehind {
                val radius = this.size.maxDimension * 0.72f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(colors.glowPrimary.copy(alpha = glowAlpha), Color.Transparent),
                        radius = radius,
                    ),
                    radius = radius,
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .origamiShadow(AppShapes.Xl, ShadowLevel.E1, isDark = true)
                .clip(AppShapes.Xl)
                .background(colors.surfaceDock)
                .border(1.dp, colors.surfaceRim, AppShapes.Xl)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                FileTypeBadge(category = FileCategory.AUDIO, size = badgeSize)
            }
        }
    }
}

@Composable
internal fun SpecBadgePill(
    text: String,
    colors: ImmersivePlayerColors,
    compact: Boolean = false,
) {
    Box(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(colors.accent.copy(alpha = 0.16f))
            .border(0.75.dp, colors.accent.copy(alpha = 0.42f), AppShapes.Full)
            .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 3.dp else 4.dp),
    ) {
        Text(
            text = text,
            style = if (compact) {
                AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily)
            } else {
                DashboardText.label(AppTheme.fontFamily)
            },
            color = colors.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun PlayerSeekAndDock(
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
        val fraction = if (scrubbing) {
            scrubFraction
        } else if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        } else {
            0f
        }
        OrigamiSlider(
            value = fraction,
            onValueChange = onScrubChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = durationMs > 0L,
            onValueChangeFinished = onScrubFinish,
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = colors.onPrimary.copy(alpha = 0.20f),
                disabledThumbColor = colors.onSecondary.copy(alpha = 0.4f),
                disabledActiveTrackColor = colors.onSecondary.copy(alpha = 0.25f),
                disabledInactiveTrackColor = colors.onPrimary.copy(alpha = 0.12f),
            ),
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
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
        // Preserve the regular dock width while sharing tighter layouts evenly around play.
        Row(
            modifier = Modifier
                .widthIn(max = if (compact) 248.dp else 324.dp)
                .fillMaxWidth()
                .clip(AppShapes.Full)
                .background(colors.surfaceDock)
                .border(0.8.dp, colors.surfaceRim, AppShapes.Full)
                .padding(
                    horizontal = AppSpace.space4,
                    vertical = if (compact) AppSpace.space6 else AppSpace.space8,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val btnMod = Modifier.weight(1f).height(if (compact) 40.dp else 48.dp)
            val skipSize = if (compact) 25.dp else 28.dp
            IconButton(onClick = onCycleLoop, modifier = btnMod) {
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
            IconButton(onClick = onPrevious, modifier = btnMod) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = stringResource(R.string.media_prev),
                    modifier = Modifier.size(skipSize),
                    tint = colors.onPrimary,
                )
            }
            val playSize = if (compact) 52.dp else 72.dp
            val playInteraction = remember { MutableInteractionSource() }
            val playPressed by playInteraction.collectIsPressedAsState()
            val playCorner by animateDpAsState(
                targetValue = if (playPressed) AppCorner.LG else playSize / 2f,
                animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "playMorphCorner",
            )
            Box(
                modifier = Modifier
                    .size(playSize)
                    .clip(AppShapes.of(playCorner))
                    .background(colors.accent)
                    .clickable(interactionSource = playInteraction, indication = null, onClick = onTogglePlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(if (isPlaying) R.string.media_pause else R.string.media_play),
                    tint = colors.onAccent,
                    modifier = Modifier.size(if (compact) 28.dp else 36.dp),
                )
            }
            IconButton(onClick = onNext, modifier = btnMod) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.media_next),
                    modifier = Modifier.size(skipSize),
                    tint = colors.onPrimary,
                )
            }
            IconButton(onClick = onOpenPlaylist, modifier = btnMod) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = stringResource(R.string.audio_playlist_cd),
                    tint = colors.onSecondary,
                )
            }
        }
        if (!compact) Spacer(Modifier.height(AppSpace.space10))
    }
}

@Composable
internal fun CoverStageContent(
    bitmap: Bitmap?,
    title: String,
    subtitle: String,
    specBadge: String,
    isPlaying: Boolean,
    lyrics: ParsedLyrics,
    activeLyricIndex: Int,
    positionMs: State<Long>,
    colors: ImmersivePlayerColors,
    onToggleLyrics: () -> Unit,
) {
    val coverScale by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.88f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "albumCoverScale",
    )
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = AppSpace.space24),
        contentAlignment = Alignment.Center,
    ) {
        val tight = maxHeight < 480.dp
        val maxCoverByHeight = (maxHeight - if (specBadge.isNotBlank()) 248.dp else 218.dp).coerceAtLeast(144.dp)
        val coverSize = minOf(minOf(maxWidth * 0.78f, 320.dp), maxCoverByHeight).coerceIn(144.dp, 320.dp)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.weight(1f, fill = false)) {
                AlbumArtworkCard(
                    bitmap = bitmap,
                    title = title,
                    size = coverSize,
                    scale = coverScale,
                    colors = colors,
                    badgeSize = (coverSize * 0.36f).coerceIn(56.dp, 96.dp),
                    onClick = onToggleLyrics,
                )
            }
            Spacer(Modifier.height(if (tight) 14.dp else AppSpace.space22))
            Text(
                text = title,
                style = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = colors.onPrimary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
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
                SpecBadgePill(text = specBadge, colors = colors)
            }
            Spacer(Modifier.height(if (tight) 12.dp else AppSpace.space18))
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
