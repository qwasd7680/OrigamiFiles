package com.origami.files.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.TagBadge
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.toTabular

private val ARTIST_SPLIT_REGEX = Regex("\\s*(?:/|;|、|\\s+&\\s+)\\s*")
private val LOSSLESS_EXTENSIONS = setOf("flac", "alac", "wav", "aiff", "aif", "ape", "dsf", "dff", "wv")

@Composable
internal fun MusicViewModeChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (selected) scheme.primaryContainer else Color.Transparent,
        animationSpec = tween(200, easing = AppEasing.standard),
        label = "modeBg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        animationSpec = tween(180, easing = AppEasing.standard),
        label = "modeFg",
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 1f,
        animationSpec = AppSprings.cardPress(),
        label = "modeScale",
    )
    Row(
        modifier = modifier
            .clip(AppShapes.Full)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = AppSpace.space7, horizontal = AppSpace.space12),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier
                .size(14.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
        )
        Spacer(Modifier.width(AppSpace.space4))
        Text(
            text = label,
            style = AppText.CAPTION1.style(emphasized = selected, fontFamily = AppTheme.fontFamily),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun splitArtistNames(raw: String?): List<String> = if (raw.isNullOrBlank()) {
    emptyList()
} else {
    raw.split(ARTIST_SPLIT_REGEX)
        .map(String::trim)
        .filter(String::isNotEmpty)
        .distinctBy(String::lowercase)
}

internal fun extractContributingArtists(tracks: List<FileItem>): List<Pair<String, Int>> {
    val counts = linkedMapOf<String, Int>()
    tracks.forEach { t ->
        splitArtistNames(t.mediaArtist).forEach { name ->
            val key = counts.keys.firstOrNull { it.equals(name, ignoreCase = true) } ?: name
            counts[key] = (counts[key] ?: 0) + 1
        }
    }
    return counts.entries.sortedByDescending { it.value }.map { it.key to it.value }
}

@Composable
internal fun AlbumStatsStrip(
    trackCount: Int,
    totalDurationMs: Long,
    year: Int?,
) {
    val scheme = AppTheme.colorScheme
    DashboardCard(padding = PaddingValues(AppSpace.space12)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val stats = listOf(
                trackCount.toString() to R.string.player_stat_tracks,
                (if (totalDurationMs > 0L) FileFormatters.formatDuration(totalDurationMs) else "--:--") to
                    R.string.player_stat_duration,
                (year?.toString() ?: "--") to R.string.player_stat_year,
            )
            stats.forEachIndexed { idx, (value, labelRes) ->
                if (idx > 0) {
                    Box(
                        modifier = Modifier
                            .width(AppSizes.hairline)
                            .height(28.dp)
                            .background(scheme.outlineVariant.copy(alpha = 0.65f)),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = value,
                        style = AppText.TITLE3.style(
                            emphasized = true,
                            fontFamily = AppTheme.fontFamily,
                        ).toTabular(),
                        color = scheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = stringResource(labelRes),
                        style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun AlbumDetailTrackRow(
    index: Int,
    item: FileItem,
    isActive: Boolean,
    onClick: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
) = TrackRowCore(
    item = item,
    isActive = isActive,
    onClick = onClick,
    rowPadding = Modifier.padding(horizontal = AppSpace.space14, vertical = AppSpace.space12),
    leading = {
        Box(modifier = Modifier.width(28.dp), contentAlignment = Alignment.Center) {
            if (isActive) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = AppTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                Text(
                    text = (item.trackNumber ?: index).toString(),
                    style = AppText.SUBHEADLINE.style(
                        emphasized = true,
                        fontFamily = AppTheme.fontFamily,
                    ).toTabular(),
                    color = AppTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    },
    subtitle = {
        val scheme = AppTheme.colorScheme
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (item.extension.lowercase() in LOSSLESS_EXTENSIONS) {
                TagBadge(
                    text = "SQ",
                    containerColor = scheme.primaryContainer.copy(alpha = 0.72f),
                    contentColor = scheme.primary,
                )
            }
            item.mediaArtist?.takeIf(String::isNotBlank)?.let { artist ->
                Text(
                    text = artist,
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
    },
    onAddToPlaylist = onAddToPlaylist,
    addIcon = Icons.Rounded.Add,
)

@Composable
internal fun MusicTrackRow(
    item: FileItem,
    isActive: Boolean,
    onClick: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
) = TrackRowCore(
    item = item,
    isActive = isActive,
    onClick = onClick,
    rowPadding = Modifier.padding(horizontal = AppSpace.space12, vertical = AppSpace.space10),
    leading = {
        FileThumbnail(
            item = item,
            size = 48.dp,
            shape = AppShapes.badge(48.dp),
        )
    },
    subtitle = {
        Text(
            text = buildMusicTrackSubtitle(item),
            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
            color = AppTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    },
    onAddToPlaylist = onAddToPlaylist,
    onRemoveFromPlaylist = onRemoveFromPlaylist,
)

@Composable
private fun TrackRowCore(
    item: FileItem,
    isActive: Boolean,
    onClick: () -> Unit,
    rowPadding: Modifier,
    leading: @Composable () -> Unit,
    subtitle: @Composable () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    addIcon: ImageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .then(rowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        leading()
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = item.displayMediaTitle,
                style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = if (isActive) scheme.primary else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle()
        }
        item.durationMs?.takeIf { it > 0L }?.let { duration ->
            Text(
                text = FileFormatters.formatDuration(duration),
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily).toTabular(),
                color = if (isActive) scheme.primary else scheme.onSurfaceVariant,
            )
        }
        onAddToPlaylist?.let { addAction ->
            IconButton(
                onClick = addAction,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = addIcon,
                    contentDescription = stringResource(R.string.player_add_to_playlist),
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        onRemoveFromPlaylist?.let { removeAction ->
            IconButton(
                onClick = removeAction,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.player_playlist_remove_track),
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun MusicGroupListCard(
    bucketKey: String,
    title: String,
    subtitle: String,
    coverItem: FileItem?,
    circularCover: Boolean,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onClick: () -> Unit,
    onPlay: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val coverShape = if (circularCover) CircleShape else AppShapes.badge(50.dp)
    with(sharedTransitionScope) {
        DashboardCard(
            padding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space10),
            onClick = onClick,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
            ) {
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .sharedElement(
                            sharedContentState = rememberSharedContentState("cover_$bucketKey"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = { _, _ -> spring(0.84f, 360f) },
                        )
                        .clip(coverShape),
                ) {
                    if (coverItem != null) {
                        FileThumbnail(
                            item = coverItem,
                            size = 50.dp,
                            shape = coverShape,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(scheme.primaryContainer.copy(alpha = 0.72f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                contentDescription = null,
                                tint = scheme.onPrimaryContainer,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.sharedBounds(
                            sharedContentState = rememberSharedContentState("title_$bucketKey"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = { _, _ -> spring(0.86f, 360f) },
                        ),
                    )
                    Text(
                        text = subtitle,
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onPlay,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.media_play),
                        tint = scheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
