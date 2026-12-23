package com.origami.files.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.AlbumPalette
import com.origami.files.data.AlbumPaletteExtractor
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.UserPlaylist
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ShadowLevel
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.origamiShadow

// ═══════════════════════════════════════════════════════════════════════════════
//  3. Origami Player — Music Library Screen (Tracks / Albums / Artists / Folders)
// ═══════════════════════════════════════════════════════════════════════════════

private enum class MusicViewMode {
    TRACKS,
    ALBUMS,
    ARTISTS,
    FOLDERS,
    PLAYLISTS,
}

internal data class MusicGroupBucket(
    val key: String,
    val title: String,
    val subtitle: String,
    val coverItem: FileItem?,
    val tracks: List<FileItem>,
    val isUnknown: Boolean = false,
    val playlistId: String? = null,
)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PlayerMusicScreen(
    browse: PlayerBrowseState,
    scanProgress: PlayerScanProgress,
    mediaFolders: List<MediaLibraryFolder>,
    offlineServerIds: Set<String> = emptySet(),
    isOverlayActive: Boolean = false,
    playlists: List<UserPlaylist>,
    allMusicTracks: List<FileItem>,
    activeTrackPath: String?,
    onSelectSource: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onScanAll: () -> Unit,
    onCancelScan: () -> Unit,
    onOpenFolderPicker: () -> Unit,
    onPlayMusic: (FileItem, List<FileItem>) -> Unit,
    onCreatePlaylist: (String, List<String>) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onAddTracksToPlaylist: (String, List<String>) -> Unit,
    onRemoveTrackFromPlaylist: (String, String) -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val sideMargin = if (spacing.viewMode.isDesktop) AppSpace.space20 else spacing.mobileSideMargin
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var viewMode by rememberSaveable { mutableStateOf(MusicViewMode.TRACKS) }
    var selectedGroupKey by rememberSaveable { mutableStateOf<String?>(null) }

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var renamingPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }
    var deletingPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }
    var addToPlaylistTrackPath by remember { mutableStateOf<String?>(null) }
    var pickingTracksForPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }

    val unknownAlbumLabel = stringResource(R.string.player_unknown_album)
    val unknownArtistLabel = stringResource(R.string.player_unknown_artist)

    BackHandler(enabled = !isOverlayActive && selectedGroupKey != null) {
        selectedGroupKey = null
    }

    val musicFolders = remember(mediaFolders) { mediaFolders.filter { it.matchesMusic() } }
    val hasLocalMusicFolder = remember(musicFolders) { musicFolders.any { !it.isRemote } }
    val tracks = remember(browse.visibleItems, browse.searchQuery) {
        val q = browse.searchQuery.trim()
        if (q.isEmpty()) browse.visibleItems
        else browse.visibleItems.filter { item ->
            item.displayMediaTitle.contains(q, ignoreCase = true) ||
                item.name.contains(q, ignoreCase = true) ||
                item.mediaArtist?.contains(q, ignoreCase = true) == true ||
                item.mediaAlbum?.contains(q, ignoreCase = true) == true
        }
    }

    val albumBuckets = remember(tracks, unknownAlbumLabel, unknownArtistLabel) {
        tracks.groupBy { item ->
            item.mediaAlbum?.trim()?.takeIf { it.isNotBlank() } ?: ""
        }.map { (rawKey, groupTracks) ->
            val isUnknown = rawKey.isEmpty()
            val title = if (isUnknown) unknownAlbumLabel else rawKey
            val sortedTracks = groupTracks.sortedWith(
                Comparator<FileItem> { a, b ->
                    val discCmp = (a.discNumber ?: Int.MAX_VALUE).compareTo(b.discNumber ?: Int.MAX_VALUE)
                    if (discCmp != 0) return@Comparator discCmp
                    val trackCmp = (a.trackNumber ?: Int.MAX_VALUE).compareTo(b.trackNumber ?: Int.MAX_VALUE)
                    if (trackCmp != 0) return@Comparator trackCmp
                    FileSorter.compareFileNamesNaturally(a.name, b.name)
                },
            )
            val artist = sortedTracks.firstNotNullOfOrNull { it.mediaArtist?.takeIf { a -> a.isNotBlank() } }
                ?: unknownArtistLabel
            MusicGroupBucket(
                key = "alb:$rawKey",
                title = title,
                subtitle = artist,
                coverItem = sortedTracks.first(),
                tracks = sortedTracks,
                isUnknown = isUnknown,
            )
        }.sortedWith(compareBy<MusicGroupBucket> { it.isUnknown }.thenBy { it.title.lowercase() })
    }

    val artistBuckets = remember(tracks, unknownArtistLabel) {
        val grouped = linkedMapOf<String, MutableList<FileItem>>()
        val displayNames = linkedMapOf<String, String>()
        for (item in tracks) {
            val parts = splitArtistNames(item.mediaArtist)
            if (parts.isEmpty()) {
                grouped.getOrPut("") { mutableListOf() }.add(item)
                displayNames.putIfAbsent("", unknownArtistLabel)
            } else {
                for (name in parts) {
                    val norm = name.lowercase()
                    grouped.getOrPut(norm) { mutableListOf() }.add(item)
                    displayNames.putIfAbsent(norm, name)
                }
            }
        }
        grouped.map { (normKey, rawGroupTracks) ->
            val isUnknown = normKey.isEmpty()
            val title = displayNames[normKey] ?: unknownArtistLabel
            val uniqueTracks = rawGroupTracks.distinctBy { it.path }
            val albumCount = uniqueTracks.mapNotNull { it.mediaAlbum?.trim()?.takeIf { a -> a.isNotBlank() } }.distinct().size
            MusicGroupBucket(
                key = "art:$normKey",
                title = title,
                subtitle = albumCount.toString(),
                coverItem = uniqueTracks.first(),
                tracks = uniqueTracks,
                isUnknown = isUnknown,
            )
        }.sortedWith(compareBy<MusicGroupBucket> { it.isUnknown }.thenBy { it.title.lowercase() })
    }

    val folderBuckets = remember(tracks) {
        tracks.groupBy { track -> parentFolderDisplayName(track) ?: "Music" }
            .map { (folderName, groupTracks) ->
                MusicGroupBucket(
                    key = "fld:$folderName",
                    title = folderName,
                    subtitle = "",
                    coverItem = groupTracks.first(),
                    tracks = groupTracks,
                )
            }
            .sortedBy { it.title.lowercase() }
    }

    val trackByPath = remember(allMusicTracks) { allMusicTracks.associateBy { it.path } }

    val playlistBuckets = remember(playlists, trackByPath) {
        playlists.map { pl ->
            val resolvedTracks = pl.trackPaths.mapNotNull { trackByPath[it] }
            MusicGroupBucket(
                key = "pl:${pl.id}",
                title = pl.name,
                subtitle = pl.id,
                coverItem = resolvedTracks.firstOrNull(),
                tracks = resolvedTracks,
                playlistId = pl.id,
            )
        }
    }

    val activeDetailBucket = remember(selectedGroupKey, viewMode, albumBuckets, artistBuckets, folderBuckets, playlistBuckets) {
        val key = selectedGroupKey ?: return@remember null
        when (viewMode) {
            MusicViewMode.ALBUMS -> albumBuckets.firstOrNull { it.key == key }
            MusicViewMode.ARTISTS -> artistBuckets.firstOrNull { it.key == key }
            MusicViewMode.FOLDERS -> folderBuckets.firstOrNull { it.key == key }
            MusicViewMode.PLAYLISTS -> playlistBuckets.firstOrNull { it.key == key }
            MusicViewMode.TRACKS -> null
        }
    }

    val detailContentPadding = PaddingValues(
        start = sideMargin,
        end = sideMargin,
        top = AppSpace.space8,
        bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance,
    )

    SharedTransitionLayout(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
    ) {
        AnimatedContent(
            targetState = activeDetailBucket,
            contentKey = { it?.key ?: "__music_root__" },
            transitionSpec = {
                if (targetState != null && initialState == null) {
                    // Expanding an album / artist / folder into its hero detail page
                    (fadeIn(tween(260, easing = AppEasing.emphasizedDecelerate)) +
                        scaleIn(AppSprings.openContainer(), initialScale = 0.96f)) togetherWith
                        (fadeOut(tween(170, easing = AppEasing.standardAccelerate)) +
                            scaleOut(tween(180), targetScale = 0.97f))
                } else {
                    // Collapsing back into the grid/list
                    (fadeIn(tween(220, easing = AppEasing.emphasizedDecelerate)) +
                        scaleIn(AppSprings.pageTransition(), initialScale = 0.97f)) togetherWith
                        (fadeOut(tween(160, easing = AppEasing.standardAccelerate)) +
                            scaleOut(tween(160), targetScale = 0.96f))
                }
            },
            label = "musicAlbumExpand",
        ) { detailBucket ->
            val expandVisibilityScope = this@AnimatedContent
            if (detailBucket != null) {
                val detailListState = remember(detailBucket.key) { LazyListState() }
                val isDark = AppTheme.isDark
                var detailPalette by remember(detailBucket.key) { mutableStateOf<AlbumPalette?>(null) }
                val pageBg = currentSurfaceColor(SurfaceLevel.PAGE)
                val targetTopTint = detailPalette?.let { pal ->
                    Color(pal.glowPrimaryArgb).copy(alpha = if (isDark) 0.42f else 0.24f)
                } ?: if (viewMode == MusicViewMode.ALBUMS) {
                    scheme.primaryContainer.copy(alpha = if (isDark) 0.28f else 0.34f)
                } else {
                    pageBg
                }
                val targetMidTint = detailPalette?.let { pal ->
                    Color(pal.glowSecondaryArgb).copy(alpha = if (isDark) 0.22f else 0.14f)
                } ?: pageBg
                val animTopTint by animateColorAsState(targetTopTint, tween(450), label = "albPageTopTint")
                val animMidTint by animateColorAsState(targetMidTint, tween(450), label = "albPageMidTint")
                val heroGradient = Brush.linearGradient(
                    colors = listOf(
                        detailPalette?.let { Color(it.glowPrimaryArgb).copy(alpha = if (isDark) 0.48f else 0.30f) }
                            ?: scheme.primaryContainer.copy(alpha = if (isDark) 0.42f else 0.52f),
                        detailPalette?.let { Color(it.glowSecondaryArgb).copy(alpha = if (isDark) 0.24f else 0.16f) }
                            ?: scheme.secondaryContainer.copy(alpha = if (isDark) 0.22f else 0.26f),
                        currentSurfaceColor(SurfaceLevel.CARD),
                    ),
                )
                val coverShape = if (viewMode == MusicViewMode.ARTISTS) CircleShape else AppShapes.Lg

                LazyColumn(
                    state = detailListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to animTopTint,
                                    0.38f to animMidTint,
                                    0.78f to pageBg,
                                    1.0f to pageBg,
                                ),
                            ),
                        ),
                    contentPadding = detailContentPadding,
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                ) {
                    item(key = "mus_detail_header") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(top = AppSpace.space8),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space14),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                                ) {
                                    GlassCircleButton(
                                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = stringResource(R.string.common_back),
                                        onClick = { selectedGroupKey = null },
                                    )
                                    Text(
                                        text = when (viewMode) {
                                            MusicViewMode.ALBUMS -> stringResource(R.string.player_view_albums_meta)
                                            MusicViewMode.ARTISTS -> stringResource(R.string.player_view_artists)
                                            MusicViewMode.PLAYLISTS -> stringResource(R.string.player_view_playlists)
                                            else -> stringResource(R.string.player_view_albums)
                                        },
                                        style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                                detailBucket.playlistId?.let { plId ->
                                    val plObj = playlists.firstOrNull { it.id == plId }
                                    if (plObj != null) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                                            GlassCircleButton(
                                                icon = Icons.Rounded.Add,
                                                contentDescription = stringResource(R.string.player_playlist_add_songs),
                                                onClick = { pickingTracksForPlaylist = plObj },
                                            )
                                            GlassCircleButton(
                                                icon = Icons.Rounded.Edit,
                                                contentDescription = stringResource(R.string.player_playlist_rename),
                                                onClick = { renamingPlaylist = plObj },
                                            )
                                            GlassCircleButton(
                                                icon = Icons.Rounded.DeleteOutline,
                                                contentDescription = stringResource(R.string.player_playlist_delete),
                                                onClick = { deletingPlaylist = plObj },
                                            )
                                        }
                                    }
                                }
                            }

                            DashboardCard(
                                padding = PaddingValues(0.dp),
                                clipContent = true,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(heroGradient)
                                        .padding(AppSpace.space18),
                                    verticalArrangement = Arrangement.spacedBy(AppSpace.space16),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space16),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(96.dp)
                                                .sharedElement(
                                                    sharedContentState = rememberSharedContentState(key = "cover_${detailBucket.key}"),
                                                    animatedVisibilityScope = this@AnimatedContent,
                                                    boundsTransform = { _, _ -> spring(dampingRatio = 0.84f, stiffness = 360f) },
                                                )
                                                .origamiShadow(coverShape, ShadowLevel.E2, isDark)
                                                .clip(coverShape)
                                                .border(AppSizes.hairline, scheme.onSurface.copy(alpha = 0.08f), coverShape),
                                        ) {
                                            val coverItem = detailBucket.coverItem
                                            if (coverItem != null) {
                                                FileThumbnail(
                                                    item = coverItem,
                                                    size = 96.dp,
                                                    shape = coverShape,
                                                    onBitmapReady = { bmp ->
                                                        if (detailPalette == null) {
                                                            detailPalette = AlbumPaletteExtractor.fromBitmap(bmp)
                                                        }
                                                    },
                                                )
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(scheme.primaryContainer.copy(alpha = 0.7f)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                                        contentDescription = null,
                                                        tint = scheme.onPrimaryContainer,
                                                        modifier = Modifier.size(44.dp),
                                                    )
                                                }
                                            }
                                        }
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                        ) {
                                            Text(
                                                text = detailBucket.title,
                                                style = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                color = scheme.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.sharedBounds(
                                                    sharedContentState = rememberSharedContentState(key = "title_${detailBucket.key}"),
                                                    animatedVisibilityScope = this@AnimatedContent,
                                                    boundsTransform = { _, _ -> spring(dampingRatio = 0.86f, stiffness = 360f) },
                                                ),
                                            )
                                            when (viewMode) {
                                                MusicViewMode.ALBUMS -> {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                                    ) {
                                                        Text(
                                                            text = stringResource(R.string.player_tracks_count, detailBucket.tracks.size),
                                                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                            color = scheme.primary,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                        )
                                                        Text(
                                                            text = "·",
                                                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                                            color = scheme.onSurfaceVariant,
                                                        )
                                                        Text(
                                                            text = detailBucket.subtitle,
                                                            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                                            color = scheme.onSurfaceVariant,
                                                            maxLines = 1,
                                                            modifier = Modifier
                                                                .weight(1f)
                                                                .basicMarquee(
                                                                    iterations = Int.MAX_VALUE,
                                                                    velocity = 28.dp,
                                                                ),
                                                        )
                                                    }
                                                }
                                                MusicViewMode.ARTISTS -> {
                                                    val albCount = detailBucket.subtitle.toIntOrNull() ?: 0
                                                    Text(
                                                        text = if (albCount > 0) {
                                                            stringResource(R.string.player_artist_summary, albCount, detailBucket.tracks.size)
                                                        } else {
                                                            stringResource(R.string.player_tracks_count, detailBucket.tracks.size)
                                                        },
                                                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                                        color = scheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                else -> {
                                                    Text(
                                                        text = stringResource(R.string.player_tracks_count, detailBucket.tracks.size),
                                                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                                        color = scheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (detailBucket.tracks.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                                        ) {
                                            Button(
                                                onClick = { onPlayMusic(detailBucket.tracks.first(), detailBucket.tracks) },
                                                shape = AppShapes.Full,
                                                contentPadding = PaddingValues(horizontal = AppSpace.space18, vertical = AppSpace.space10),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(AppSpace.space4))
                                                Text(stringResource(R.string.player_play_all))
                                            }
                                            FilledTonalButton(
                                                onClick = {
                                                    val shuffled = detailBucket.tracks.shuffled()
                                                    if (shuffled.isNotEmpty()) onPlayMusic(shuffled.first(), shuffled)
                                                },
                                                shape = AppShapes.Full,
                                                contentPadding = PaddingValues(horizontal = AppSpace.space18, vertical = AppSpace.space10),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(17.dp))
                                                Spacer(Modifier.width(AppSpace.space4))
                                                Text(stringResource(R.string.player_shuffle))
                                            }
                                        }
                                    } else if (detailBucket.playlistId != null) {
                                        val plObj = playlists.firstOrNull { it.id == detailBucket.playlistId }
                                        if (plObj != null) {
                                            Button(
                                                onClick = { pickingTracksForPlaylist = plObj },
                                                shape = AppShapes.Full,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(AppSpace.space4))
                                                Text(stringResource(R.string.player_playlist_add_songs))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (detailBucket.tracks.isNotEmpty()) {
                        // Editorial 3-column stats bar for Albums: Track Count | Total Duration | Year / Format
                        if (viewMode == MusicViewMode.ALBUMS) {
                            item(key = "mus_detail_album_stats") {
                                val totalDurationMs = remember(detailBucket.tracks) {
                                    detailBucket.tracks.sumOf { it.durationMs ?: 0L }
                                }
                                val releaseYear = remember(detailBucket.tracks) {
                                    detailBucket.tracks.firstNotNullOfOrNull { it.year }
                                }
                                AlbumStatsStrip(
                                    trackCount = detailBucket.tracks.size,
                                    totalDurationMs = totalDurationMs,
                                    year = releaseYear,
                                )
                            }
                        }

                        item(key = "mus_detail_tracks_card") {
                            var tracksVisible by remember(detailBucket.key) { mutableStateOf(false) }
                            LaunchedEffect(detailBucket.key) { tracksVisible = true }
                            val tracksAlpha by animateFloatAsState(
                                targetValue = if (tracksVisible) 1f else 0f,
                                animationSpec = tween(260, delayMillis = 60, easing = AppEasing.emphasizedDecelerate),
                                label = "detailTracksAlpha",
                            )
                            val tracksOffset by animateFloatAsState(
                                targetValue = if (tracksVisible) 0f else 28f,
                                animationSpec = spring(dampingRatio = 0.85f, stiffness = 340f),
                                label = "detailTracksOffset",
                            )
                            if (viewMode == MusicViewMode.ALBUMS) {
                                val discGroups = remember(detailBucket.tracks) {
                                    detailBucket.tracks.groupBy { it.discNumber ?: 1 }.toSortedMap()
                                }
                                Column(
                                    modifier = Modifier.graphicsLayer {
                                        alpha = tracksAlpha
                                        translationY = tracksOffset
                                    },
                                    verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                                ) {
                                    discGroups.forEach { (discNum, discTracks) ->
                                        val discDurationMs = discTracks.sumOf { it.durationMs ?: 0L }
                                        val discMeta = if (discDurationMs > 0L) {
                                            "(${discTracks.size} / ${FileFormatters.formatDuration(discDurationMs)})"
                                        } else {
                                            "(${discTracks.size})"
                                        }
                                        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = AppSpace.space6),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                            ) {
                                                Text(
                                                    text = "DISC $discNum",
                                                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                    color = scheme.onSurface,
                                                )
                                                Text(
                                                    text = discMeta,
                                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                                    color = scheme.onSurfaceVariant,
                                                )
                                            }
                                            DashboardCard(
                                                padding = PaddingValues(vertical = AppSpace.space4),
                                                clipContent = true,
                                            ) {
                                                Column {
                                                    discTracks.forEachIndexed { idx, track ->
                                                        if (idx > 0) {
                                                            HorizontalDivider(
                                                                modifier = Modifier.padding(
                                                                    start = 48.dp,
                                                                    end = AppSpace.space14,
                                                                ),
                                                                thickness = AppSizes.hairline,
                                                                color = scheme.outlineVariant.copy(alpha = 0.5f),
                                                            )
                                                        }
                                                        val active = track.path == activeTrackPath
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .background(
                                                                    if (active) scheme.primaryContainer.copy(alpha = 0.45f)
                                                                    else Color.Transparent,
                                                                ),
                                                        ) {
                                                            AlbumDetailTrackRow(
                                                                index = idx + 1,
                                                                item = track,
                                                                isActive = active,
                                                                onClick = { onPlayMusic(track, detailBucket.tracks) },
                                                                onAddToPlaylist = { addToPlaylistTrackPath = track.path },
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                DashboardCard(
                                    padding = PaddingValues(vertical = AppSpace.space4),
                                    clipContent = true,
                                    modifier = Modifier.graphicsLayer {
                                        alpha = tracksAlpha
                                        translationY = tracksOffset
                                    },
                                ) {
                                    Column {
                                        detailBucket.tracks.forEachIndexed { idx, track ->
                                            if (idx > 0) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(
                                                        start = 72.dp,
                                                        end = AppSpace.space14,
                                                    ),
                                                    thickness = AppSizes.hairline,
                                                    color = scheme.outlineVariant.copy(alpha = 0.5f),
                                                )
                                            }
                                            val active = track.path == activeTrackPath
                                            val plId = detailBucket.playlistId
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(
                                                        if (active) scheme.primaryContainer.copy(alpha = 0.45f)
                                                        else Color.Transparent,
                                                    ),
                                            ) {
                                                MusicTrackRow(
                                                    item = track,
                                                    isActive = active,
                                                    onClick = { onPlayMusic(track, detailBucket.tracks) },
                                                    onAddToPlaylist = if (plId == null) {
                                                        { addToPlaylistTrackPath = track.path }
                                                    } else null,
                                                    onRemoveFromPlaylist = if (plId != null) {
                                                        { onRemoveTrackFromPlaylist(plId, track.path) }
                                                    } else null,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Copyright section (when present in audio metadata)
                        if (viewMode == MusicViewMode.ALBUMS) {
                            val copyrightText = detailBucket.tracks.firstNotNullOfOrNull { it.copyright?.takeIf { c -> c.isNotBlank() } }
                            if (copyrightText != null) {
                                item(key = "mus_detail_album_copyright") {
                                    Column(
                                        modifier = Modifier.padding(top = AppSpace.space4),
                                        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.player_album_copyright),
                                            style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                            color = scheme.onSurface,
                                            modifier = Modifier.padding(horizontal = AppSpace.space6),
                                        )
                                        DashboardCard(
                                            padding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space12),
                                        ) {
                                            Text(
                                                text = copyrightText,
                                                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                                color = scheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Contributing Artists section for Albums
                        if (viewMode == MusicViewMode.ALBUMS) {
                            item(key = "mus_detail_album_artists") {
                                val contributors = remember(detailBucket.tracks) {
                                    extractContributingArtists(detailBucket.tracks)
                                }
                                if (contributors.isNotEmpty()) {
                                    Column(
                                        modifier = Modifier.padding(top = AppSpace.space4),
                                        verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.player_contributing_artists),
                                            style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                            color = scheme.onSurface,
                                            modifier = Modifier.padding(horizontal = AppSpace.space6),
                                        )
                                        DashboardCard(
                                            padding = PaddingValues(vertical = AppSpace.space4),
                                            clipContent = true,
                                        ) {
                                            Column {
                                                contributors.forEachIndexed { idx, (artistName, count) ->
                                                    if (idx > 0) {
                                                        HorizontalDivider(
                                                            modifier = Modifier.padding(start = 68.dp, end = AppSpace.space14),
                                                            thickness = AppSizes.hairline,
                                                            color = scheme.outlineVariant.copy(alpha = 0.45f),
                                                        )
                                                    }
                                                    val matchingArtistBucket = artistBuckets.firstOrNull {
                                                        it.title.equals(artistName, ignoreCase = true)
                                                    }
                                                    val avatarItem = matchingArtistBucket?.coverItem ?: detailBucket.coverItem
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clickable(enabled = matchingArtistBucket != null) {
                                                                if (matchingArtistBucket != null) {
                                                                    viewMode = MusicViewMode.ARTISTS
                                                                    selectedGroupKey = matchingArtistBucket.key
                                                                }
                                                            }
                                                            .padding(horizontal = AppSpace.space14, vertical = AppSpace.space10),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                                                    ) {
                                                        if (avatarItem != null) {
                                                            FileThumbnail(
                                                                item = avatarItem,
                                                                size = 44.dp,
                                                                shape = CircleShape,
                                                            )
                                                        } else {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(44.dp)
                                                                    .clip(CircleShape)
                                                                    .background(scheme.primaryContainer),
                                                                contentAlignment = Alignment.Center,
                                                            ) {
                                                                Icon(Icons.Rounded.Person, null, tint = scheme.onPrimaryContainer)
                                                            }
                                                        }
                                                        Column(
                                                            modifier = Modifier.weight(1f),
                                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                                        ) {
                                                            Text(
                                                                text = artistName,
                                                                style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                                color = scheme.onSurface,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                            Text(
                                                                text = stringResource(R.string.player_tracks_count, count),
                                                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                                                color = scheme.onSurfaceVariant,
                                                            )
                                                        }
                                                        if (matchingArtistBucket != null) {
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
                                        }
                                    }
                                }
                            }
                        }
                    } else if (detailBucket.playlistId != null) {
                        item(key = "mus_detail_playlist_empty") {
                            val plObj = playlists.firstOrNull { it.id == detailBucket.playlistId }
                            EmptyStateView(
                                icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                title = stringResource(R.string.player_playlist_empty_title),
                                description = stringResource(R.string.player_playlist_empty_desc),
                                actionLabel = stringResource(R.string.player_playlist_add_songs),
                                onAction = { if (plObj != null) pickingTracksForPlaylist = plObj },
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = detailContentPadding,
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                ) {
                    // Main Header
                    item(key = "mus_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(top = AppSpace.space8, bottom = AppSpace.space4),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.nav_music),
                                    style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                )
                                Text(
                                    text = when (viewMode) {
                                        MusicViewMode.ALBUMS -> stringResource(R.string.player_albums_count, albumBuckets.size)
                                        MusicViewMode.ARTISTS -> stringResource(R.string.player_artists_count, artistBuckets.size)
                                        MusicViewMode.PLAYLISTS -> stringResource(R.string.player_playlists_count, playlists.size)
                                        else -> stringResource(R.string.player_tracks_count, tracks.size)
                                    },
                                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                                GlassCircleButton(
                                    icon = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                                    contentDescription = stringResource(R.string.common_search),
                                    active = searchOpen,
                                    onClick = {
                                        searchOpen = !searchOpen
                                        if (!searchOpen) onSearchQueryChange("")
                                    },
                                )
                                GlassCircleButton(
                                    icon = if (scanProgress.isScanning) Icons.Rounded.Stop else Icons.Rounded.Refresh,
                                    contentDescription = stringResource(if (scanProgress.isScanning) R.string.player_stop_scan else R.string.player_scan_now),
                                    active = scanProgress.isScanning,
                                    onClick = { if (scanProgress.isScanning) onCancelScan() else onScanAll() },
                                )
                            }
                        }
                    }

                    // Expandable search bar
                    item(key = "mus_search") {
                        AnimatedVisibility(
                            visible = searchOpen,
                            enter = expandVertically(AppSprings.openContainer()) + fadeIn(tween(180)),
                            exit = shrinkVertically(tween(180)) + fadeOut(tween(120)),
                        ) {
                            PlayerSearchField(
                                query = browse.searchQuery,
                                placeholder = stringResource(R.string.player_search_music),
                                onQueryChange = onSearchQueryChange,
                            )
                        }
                    }

                    // Scan / metadata reading progress banner
                    if (scanProgress.isScanning) {
                        item(key = "mus_scan_banner") {
                            ScanProgressBanner(progress = scanProgress, onCancel = onCancelScan)
                        }
                    }

                    // Play All / Shuffle quick actions
                    if (tracks.isNotEmpty() && viewMode != MusicViewMode.PLAYLISTS) {
                        item(key = "mus_actions") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Button(
                                    onClick = { onPlayMusic(tracks.first(), tracks) },
                                    shape = AppShapes.Full,
                                    contentPadding = PaddingValues(horizontal = AppSpace.space16, vertical = AppSpace.space8),
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(AppSpace.space4))
                                    Text(stringResource(R.string.player_play_all))
                                }
                                FilledTonalButton(
                                    onClick = {
                                        val shuffled = tracks.shuffled()
                                        if (shuffled.isNotEmpty()) onPlayMusic(shuffled.first(), shuffled)
                                    },
                                    shape = AppShapes.Full,
                                    contentPadding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space8),
                                ) {
                                    Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(AppSpace.space4))
                                    Text(stringResource(R.string.player_shuffle))
                                }
                            }
                        }
                    }

                    // View Mode Selector: Tracks / Albums / Artists / Folders / Playlists
                    item(key = "mus_view_modes") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(AppShapes.Full)
                                    .background(currentSurfaceColor(SurfaceLevel.CARD))
                                    .horizontalScroll(rememberScrollState())
                                    .padding(AppSpace.space4),
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                            ) {
                                MusicViewModeChip(
                                    label = stringResource(R.string.player_view_tracks),
                                    icon = Icons.Rounded.LibraryMusic,
                                    selected = viewMode == MusicViewMode.TRACKS,
                                    onClick = {
                                        viewMode = MusicViewMode.TRACKS
                                        selectedGroupKey = null
                                    },
                                )
                                MusicViewModeChip(
                                    label = stringResource(R.string.player_view_albums_meta),
                                    icon = Icons.Rounded.Album,
                                    selected = viewMode == MusicViewMode.ALBUMS,
                                    onClick = {
                                        viewMode = MusicViewMode.ALBUMS
                                        selectedGroupKey = null
                                    },
                                )
                                MusicViewModeChip(
                                    label = stringResource(R.string.player_view_artists),
                                    icon = Icons.Rounded.Person,
                                    selected = viewMode == MusicViewMode.ARTISTS,
                                    onClick = {
                                        viewMode = MusicViewMode.ARTISTS
                                        selectedGroupKey = null
                                    },
                                )
                                MusicViewModeChip(
                                    label = stringResource(R.string.player_view_albums),
                                    icon = Icons.Rounded.Folder,
                                    selected = viewMode == MusicViewMode.FOLDERS,
                                    onClick = {
                                        viewMode = MusicViewMode.FOLDERS
                                        selectedGroupKey = null
                                    },
                                )
                                MusicViewModeChip(
                                    label = stringResource(R.string.player_view_playlists),
                                    icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                    selected = viewMode == MusicViewMode.PLAYLISTS,
                                    onClick = {
                                        viewMode = MusicViewMode.PLAYLISTS
                                        selectedGroupKey = null
                                    },
                                )
                            }
                        }

                    // Source chips (whitelist folders)
                    if (viewMode != MusicViewMode.PLAYLISTS) {
                        item(key = "mus_sources") {
                            MediaSourceChipRow(
                                selectedKey = browse.selectedSourceKey,
                                showLocalChip = hasLocalMusicFolder,
                                localLabel = stringResource(R.string.player_source_local_music),
                                folders = musicFolders.filterNot { it.isRemote && it.connectionId in offlineServerIds },
                                onSelectSource = {
                                    selectedGroupKey = null
                                    onSelectSource(it)
                                },
                                onAddFolder = onOpenFolderPicker,
                            )
                        }
                    }

                    if (tracks.isEmpty() && !scanProgress.isScanning && viewMode != MusicViewMode.PLAYLISTS) {
                        item(key = "mus_empty") {
                            EmptyStateView(
                                icon = Icons.Rounded.MusicNote,
                                title = stringResource(R.string.player_empty_music_title),
                                description = stringResource(R.string.player_empty_music_whitelist_desc),
                                actionLabel = stringResource(R.string.player_add_folder),
                                onAction = onOpenFolderPicker,
                            )
                        }
                    } else {
                        item(key = "mus_mode_content") {
                            AnimatedContent(
                                targetState = viewMode,
                                transitionSpec = {
                                    val forward = targetState.ordinal > initialState.ordinal
                                    (slideInHorizontally(tween(240, easing = AppEasing.emphasizedDecelerate)) { if (forward) it / 10 else -it / 10 } +
                                        fadeIn(tween(200))) togetherWith
                                        (slideOutHorizontally(tween(170, easing = AppEasing.standardAccelerate)) { if (forward) -it / 14 else it / 14 } +
                                            fadeOut(tween(130)))
                                },
                                label = "musicViewModeSwitch",
                            ) { mode ->
                                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                                    when (mode) {
                                        MusicViewMode.TRACKS -> {
                                            tracks.forEach { track ->
                                                val active = track.path == activeTrackPath
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(AppShapes.Md)
                                                        .background(
                                                            if (active) scheme.primaryContainer.copy(alpha = 0.55f)
                                                            else currentSurfaceColor(SurfaceLevel.CARD),
                                                        ),
                                                ) {
                                                    MusicTrackRow(
                                                        item = track,
                                                        isActive = active,
                                                        onClick = { onPlayMusic(track, tracks) },
                                                        onAddToPlaylist = { addToPlaylistTrackPath = track.path },
                                                    )
                                                }
                                            }
                                        }

                                        MusicViewMode.ALBUMS -> {
                                            albumBuckets.chunked(2).forEach { pair ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                                                ) {
                                                    pair.forEach { bucket ->
                                                        AlbumGridCard(
                                                            bucket = bucket,
                                                            sharedTransitionScope = this@SharedTransitionLayout,
                                                            animatedVisibilityScope = expandVisibilityScope,
                                                            onClick = { selectedGroupKey = bucket.key },
                                                            onPlay = { onPlayMusic(bucket.tracks.first(), bucket.tracks) },
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                    }
                                                    if (pair.size == 1) {
                                                        Spacer(Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                        }

                                        MusicViewMode.ARTISTS -> {
                                            artistBuckets.forEach { bucket ->
                                                val albCount = bucket.subtitle.toIntOrNull() ?: 0
                                                val artistSub = if (albCount > 0) {
                                                    stringResource(R.string.player_artist_summary, albCount, bucket.tracks.size)
                                                } else {
                                                    stringResource(R.string.player_tracks_count, bucket.tracks.size)
                                                }
                                                MusicGroupListCard(
                                                    bucketKey = bucket.key,
                                                    title = bucket.title,
                                                    subtitle = artistSub,
                                                    coverItem = bucket.coverItem,
                                                    circularCover = true,
                                                    sharedTransitionScope = this@SharedTransitionLayout,
                                                    animatedVisibilityScope = expandVisibilityScope,
                                                    onClick = { selectedGroupKey = bucket.key },
                                                    onPlay = { if (bucket.tracks.isNotEmpty()) onPlayMusic(bucket.tracks.first(), bucket.tracks) },
                                                )
                                            }
                                        }

                                        MusicViewMode.FOLDERS -> {
                                            folderBuckets.forEach { bucket ->
                                                MusicGroupListCard(
                                                    bucketKey = bucket.key,
                                                    title = bucket.title,
                                                    subtitle = stringResource(R.string.player_tracks_count, bucket.tracks.size),
                                                    coverItem = bucket.coverItem,
                                                    circularCover = false,
                                                    sharedTransitionScope = this@SharedTransitionLayout,
                                                    animatedVisibilityScope = expandVisibilityScope,
                                                    onClick = { selectedGroupKey = bucket.key },
                                                    onPlay = { if (bucket.tracks.isNotEmpty()) onPlayMusic(bucket.tracks.first(), bucket.tracks) },
                                                )
                                            }
                                        }

                                        MusicViewMode.PLAYLISTS -> {
                                            FilledTonalButton(
                                                onClick = { showCreatePlaylistDialog = true },
                                                shape = AppShapes.Full,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(AppSpace.space6))
                                                Text(stringResource(R.string.player_playlist_new))
                                            }
                                            if (playlistBuckets.isEmpty()) {
                                                EmptyStateView(
                                                    icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                                    title = stringResource(R.string.player_playlists_empty_title),
                                                    description = stringResource(R.string.player_playlists_empty_desc),
                                                    actionLabel = stringResource(R.string.player_playlist_new),
                                                    onAction = { showCreatePlaylistDialog = true },
                                                )
                                            } else {
                                                playlistBuckets.forEach { bucket ->
                                                    MusicGroupListCard(
                                                        bucketKey = bucket.key,
                                                        title = bucket.title,
                                                        subtitle = stringResource(R.string.player_tracks_count, bucket.tracks.size),
                                                        coverItem = bucket.coverItem,
                                                        circularCover = false,
                                                        sharedTransitionScope = this@SharedTransitionLayout,
                                                        animatedVisibilityScope = expandVisibilityScope,
                                                        onClick = { selectedGroupKey = bucket.key },
                                                        onPlay = {
                                                            if (bucket.tracks.isNotEmpty()) {
                                                                onPlayMusic(bucket.tracks.first(), bucket.tracks)
                                                            } else {
                                                                selectedGroupKey = bucket.key
                                                            }
                                                        },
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
    }

    if (showCreatePlaylistDialog) {
        PlaylistNameDialog(
            title = stringResource(R.string.player_playlist_new),
            initialName = "",
            confirmLabel = stringResource(R.string.player_playlist_create),
            onConfirm = { name ->
                onCreatePlaylist(name, emptyList())
                showCreatePlaylistDialog = false
            },
            onDismiss = { showCreatePlaylistDialog = false },
        )
    }

    renamingPlaylist?.let { target ->
        PlaylistNameDialog(
            title = stringResource(R.string.player_playlist_rename),
            initialName = target.name,
            confirmLabel = stringResource(R.string.common_save),
            onConfirm = { name ->
                onRenamePlaylist(target.id, name)
                renamingPlaylist = null
            },
            onDismiss = { renamingPlaylist = null },
        )
    }

    deletingPlaylist?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingPlaylist = null },
            title = { Text(stringResource(R.string.player_playlist_delete)) },
            text = { Text(stringResource(R.string.player_playlist_delete_confirm, target.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeletePlaylist(target.id)
                        if (selectedGroupKey == "pl:${target.id}") selectedGroupKey = null
                        deletingPlaylist = null
                    },
                ) {
                    Text(stringResource(R.string.common_delete), color = scheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingPlaylist = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    addToPlaylistTrackPath?.let { trackPath ->
        AddTrackToPlaylistSheet(
            playlists = playlists,
            trackPath = trackPath,
            onSelectPlaylist = { playlistId ->
                onAddTracksToPlaylist(playlistId, listOf(trackPath))
                addToPlaylistTrackPath = null
            },
            onCreateAndAdd = { name ->
                onCreatePlaylist(name, listOf(trackPath))
                addToPlaylistTrackPath = null
            },
            onDismiss = { addToPlaylistTrackPath = null },
        )
    }

    pickingTracksForPlaylist?.let { pl ->
        PlaylistTracksPickerSheet(
            playlist = pl,
            allTracks = allMusicTracks,
            onConfirmAdd = { paths ->
                if (paths.isNotEmpty()) {
                    onAddTracksToPlaylist(pl.id, paths)
                }
                pickingTracksForPlaylist = null
            },
            onDismiss = { pickingTracksForPlaylist = null },
        )
    }
}
