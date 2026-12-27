package com.origami.files.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*

private val ARTIST_SPLIT_REGEX = Regex("\\s*(?:/|;|、|\\s+&\\s+)\\s*")
private val LOSSLESS_EXTENSIONS = setOf("flac", "alac", "wav", "aiff", "aif", "ape", "dsf", "dff", "wv")

@Composable
internal fun MusicViewModeChip(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = AppTheme.colorScheme
    val bg by animateColorAsState(if (selected) scheme.primaryContainer else Color.Transparent, tween(200, easing = AppEasing.standard), label = "modeBg")
    val fg by animateColorAsState(if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant, tween(180, easing = AppEasing.standard), label = "modeFg")
    val scale by animateFloatAsState(if (selected) 1.08f else 1f, AppSprings.cardPress(), label = "modeScale")
    Row(
        modifier.clip(AppShapes.Full).background(bg).clickable(onClick = onClick).padding(vertical = AppSpace.space7, horizontal = AppSpace.space12),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(14.dp).graphicsLayer { scaleX = scale; scaleY = scale })
        Spacer(Modifier.width(AppSpace.space4))
        Text(label, style = AppText.CAPTION1.style(emphasized = selected, fontFamily = AppTheme.fontFamily), color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal fun splitArtistNames(raw: String?): List<String> =
    if (raw.isNullOrBlank()) emptyList() else raw.split(ARTIST_SPLIT_REGEX).map(String::trim).filter(String::isNotEmpty).distinctBy(String::lowercase)

internal fun extractContributingArtists(tracks: List<FileItem>): List<Pair<String, Int>> {
    val counts = linkedMapOf<String, Int>()
    tracks.forEach { t -> splitArtistNames(t.mediaArtist).forEach { n -> val k = counts.keys.firstOrNull { it.equals(n, true) } ?: n; counts[k] = (counts[k] ?: 0) + 1 } }
    return counts.entries.sortedByDescending { it.value }.map { it.key to it.value }
}

@Composable
internal fun AlbumStatsStrip(trackCount: Int, totalDurationMs: Long, year: Int?) {
    val scheme = AppTheme.colorScheme
    DashboardCard(padding = PaddingValues(AppSpace.space12)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            listOf(
                trackCount.toString() to R.string.player_stat_tracks,
                (if (totalDurationMs > 0L) FileFormatters.formatDuration(totalDurationMs) else "--:--") to R.string.player_stat_duration,
                (year?.toString() ?: "--") to R.string.player_stat_year,
            ).forEachIndexed { idx, (value, labelRes) ->
                if (idx > 0) Box(Modifier.width(AppSizes.hairline).height(28.dp).background(scheme.outlineVariant.copy(alpha = 0.65f)))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(value, style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(), color = scheme.onSurface, maxLines = 1)
                    Text(stringResource(labelRes), style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun AlbumDetailTrackRow(index: Int, item: FileItem, isActive: Boolean, onClick: () -> Unit, onAddToPlaylist: (() -> Unit)? = null) =
    TrackRowCore(
        item, isActive, onClick, Modifier.padding(horizontal = AppSpace.space14, vertical = AppSpace.space12),
        leading = {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                if (isActive) Icon(Icons.Rounded.GraphicEq, null, tint = AppTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                else Text((item.trackNumber ?: index).toString(), style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(), color = AppTheme.colorScheme.onSurfaceVariant)
            }
        },
        subtitle = {
            val scheme = AppTheme.colorScheme
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (item.extension.lowercase() in LOSSLESS_EXTENSIONS) TagBadge("SQ", containerColor = scheme.primaryContainer.copy(alpha = 0.72f), contentColor = scheme.primary)
                item.mediaArtist?.takeIf(String::isNotBlank)?.let { Text(it, style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false)) }
            }
        },
        onAddToPlaylist = onAddToPlaylist,
        addIcon = Icons.Rounded.Add,
    )

@Composable
internal fun MusicTrackRow(item: FileItem, isActive: Boolean, onClick: () -> Unit, onAddToPlaylist: (() -> Unit)? = null, onRemoveFromPlaylist: (() -> Unit)? = null) =
    TrackRowCore(
        item, isActive, onClick, Modifier.padding(horizontal = AppSpace.space12, vertical = AppSpace.space10),
        leading = { FileThumbnail(item, 48.dp, AppShapes.badge(48.dp)) },
        subtitle = { Text(buildMusicTrackSubtitle(item), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = AppTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        onAddToPlaylist = onAddToPlaylist,
        onRemoveFromPlaylist = onRemoveFromPlaylist,
    )

@Composable
private fun TrackRowCore(
    item: FileItem, isActive: Boolean, onClick: () -> Unit, rowPadding: Modifier,
    leading: @Composable () -> Unit, subtitle: @Composable () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null, onRemoveFromPlaylist: (() -> Unit)? = null,
    addIcon: ImageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
) {
    val scheme = AppTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).then(rowPadding), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
        leading()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.displayMediaTitle, style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = if (isActive) scheme.primary else scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle()
        }
        item.durationMs?.takeIf { it > 0L }?.let { Text(FileFormatters.formatDuration(it), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily).toTabular(), color = if (isActive) scheme.primary else scheme.onSurfaceVariant) }
        onAddToPlaylist?.let { IconButton(it, Modifier.size(32.dp)) { Icon(addIcon, stringResource(R.string.player_add_to_playlist), tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp)) } }
        onRemoveFromPlaylist?.let { IconButton(it, Modifier.size(32.dp)) { Icon(Icons.Rounded.Close, stringResource(R.string.player_playlist_remove_track), tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) } }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun MusicGroupListCard(
    bucketKey: String, title: String, subtitle: String, coverItem: FileItem?, circularCover: Boolean,
    sharedTransitionScope: SharedTransitionScope, animatedVisibilityScope: AnimatedVisibilityScope,
    onClick: () -> Unit, onPlay: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val coverShape = if (circularCover) CircleShape else AppShapes.badge(50.dp)
    with(sharedTransitionScope) {
        DashboardCard(padding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space10), onClick = onClick) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                Box(Modifier.size(50.dp).sharedElement(rememberSharedContentState("cover_$bucketKey"), animatedVisibilityScope, boundsTransform = { _, _ -> spring(0.84f, 360f) }).clip(coverShape)) {
                    if (coverItem != null) FileThumbnail(coverItem, 50.dp, coverShape)
                    else Box(Modifier.fillMaxSize().background(scheme.primaryContainer.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(26.dp)) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.sharedBounds(rememberSharedContentState("title_$bucketKey"), animatedVisibilityScope, boundsTransform = { _, _ -> spring(0.86f, 360f) }))
                    Text(subtitle, style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onPlay, Modifier.size(36.dp)) { Icon(Icons.Rounded.PlayArrow, stringResource(R.string.media_play), tint = scheme.primary, modifier = Modifier.size(22.dp)) }
                Icon(Icons.Rounded.ChevronRight, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
    }
}
