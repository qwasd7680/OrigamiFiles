package com.origami.files.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.RectangleShape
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
import com.origami.files.ui.components.ConfirmDeleteDialog
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.MediaCoverCard
import com.origami.files.ui.components.PlayerLibraryScreenShell
import com.origami.files.ui.components.TextInputDialog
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
import com.origami.files.ui.theme.toTabular
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class MusicViewMode { TRACKS, ALBUMS, ARTISTS, FOLDERS, PLAYLISTS }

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

    val unknownAlbum = stringResource(R.string.player_unknown_album)
    val unknownArtist = stringResource(R.string.player_unknown_artist)
    val musicFolders = remember(mediaFolders) { mediaFolders.filter { it.matchesMusic() } }
    val hasLocalMusicFolder = remember(musicFolders) { musicFolders.any { !it.isRemote } }
    val tracks = remember(browse.visibleItems, browse.searchQuery) {
        val q = browse.searchQuery.trim()
        if (q.isEmpty()) {
            browse.visibleItems
        } else {
            browse.visibleItems.filter {
                it.displayMediaTitle.contains(q, ignoreCase = true) ||
                    it.name.contains(q, ignoreCase = true) ||
                    it.mediaArtist?.contains(q, ignoreCase = true) == true ||
                    it.mediaAlbum?.contains(q, ignoreCase = true) == true
            }
        }
    }

    // PERF: compute buckets lazily only for the active tab (avoid eager full-library grouping).
    val activeBuckets = remember(viewMode, tracks, playlists, allMusicTracks, unknownAlbum, unknownArtist) {
        when (viewMode) {
            MusicViewMode.TRACKS -> emptyList()
            MusicViewMode.ALBUMS -> buildAlbumBuckets(tracks, unknownAlbum, unknownArtist)
            MusicViewMode.ARTISTS -> buildArtistBuckets(tracks, unknownArtist)
            MusicViewMode.FOLDERS -> tracks
                .groupBy { it.path.substringBeforeLast('/', "") }
                .map { (k, list) ->
                    MusicGroupBucket(
                        key = "fld:$k",
                        title = parentFolderDisplayName(list.first()) ?: "Music",
                        subtitle = "",
                        coverItem = list.first(),
                        tracks = list,
                    )
                }
                .sortedBy { it.title.lowercase() }
            MusicViewMode.PLAYLISTS -> {
                val byPath = allMusicTracks.associateBy { it.path }
                playlists.map { pl ->
                    val resolved = pl.trackPaths.mapNotNull(byPath::get)
                    MusicGroupBucket(
                        key = "pl:${pl.id}",
                        title = pl.name,
                        subtitle = pl.id,
                        coverItem = resolved.firstOrNull(),
                        tracks = resolved,
                        playlistId = pl.id,
                    )
                }
            }
        }
    }
    val activeDetailBucket = remember(selectedGroupKey, activeBuckets) {
        selectedGroupKey?.let { k -> activeBuckets.firstOrNull { it.key == k } }
    }
    BackHandler(enabled = !isOverlayActive && activeDetailBucket != null) { selectedGroupKey = null }
    val contentPadding = PaddingValues(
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
                    (fadeIn(tween(260, easing = AppEasing.emphasizedDecelerate)) +
                        scaleIn(AppSprings.openContainer(), 0.96f)) togetherWith
                        (fadeOut(tween(170, easing = AppEasing.standardAccelerate)) +
                            scaleOut(tween(180), 0.97f))
                } else {
                    (fadeIn(tween(220, easing = AppEasing.emphasizedDecelerate)) +
                        scaleIn(AppSprings.pageTransition(), 0.97f)) togetherWith
                        (fadeOut(tween(160, easing = AppEasing.standardAccelerate)) +
                            scaleOut(tween(160), 0.96f))
                }
            },
            label = "musicAlbumExpand",
        ) { detailBucket ->
            val animScope = this@AnimatedContent
            if (detailBucket != null) {
                MusicDetailPage(
                    bucket = detailBucket,
                    viewMode = viewMode,
                    playlists = playlists,
                    activeTrackPath = activeTrackPath,
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = animScope,
                    contentPadding = contentPadding,
                    onBack = { selectedGroupKey = null },
                    onPlayMusic = onPlayMusic,
                    onAddTrackToPlaylist = { addToPlaylistTrackPath = it },
                    onRemoveTrackFromPlaylist = onRemoveTrackFromPlaylist,
                    onPickTracksForPlaylist = { pickingTracksForPlaylist = it },
                    onRenamePlaylist = { renamingPlaylist = it },
                    onDeletePlaylist = { deletingPlaylist = it },
                    onOpenArtist = { name ->
                        viewMode = MusicViewMode.ARTISTS
                        selectedGroupKey = "art:${name.lowercase()}"
                    },
                )
            } else {
                val subtitle = when (viewMode) {
                    MusicViewMode.ALBUMS -> stringResource(R.string.player_albums_count, activeBuckets.size)
                    MusicViewMode.ARTISTS -> stringResource(R.string.player_artists_count, activeBuckets.size)
                    MusicViewMode.PLAYLISTS -> stringResource(R.string.player_playlists_count, playlists.size)
                    else -> stringResource(R.string.player_tracks_count, tracks.size)
                }
                PlayerLibraryScreenShell(
                    title = stringResource(R.string.nav_music),
                    subtitle = subtitle,
                    searchQuery = "",
                    onSearchQueryChange = onSearchQueryChange,
                    searchPlaceholder = stringResource(R.string.player_search_music),
                    modifier = Modifier.background(currentSurfaceColor(SurfaceLevel.PAGE)),
                    headerActions = {
                        GlassCircleButton(
                            icon = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.common_search),
                            onClick = {
                                searchOpen = !searchOpen
                                if (!searchOpen) onSearchQueryChange("")
                            },
                            active = searchOpen,
                        )
                        GlassCircleButton(
                            icon = if (scanProgress.isScanning) Icons.Rounded.Stop else Icons.Rounded.Refresh,
                            contentDescription = stringResource(
                                if (scanProgress.isScanning) R.string.player_stop_scan else R.string.player_scan_now,
                            ),
                            onClick = { if (scanProgress.isScanning) onCancelScan() else onScanAll() },
                            active = scanProgress.isScanning,
                        )
                    },
                    topBanner = {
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
                        if (scanProgress.isScanning) {
                            ScanProgressBanner(progress = scanProgress, onCancel = onCancelScan)
                        }
                    },
                    filterRow = {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(AppShapes.Full)
                                .background(currentSurfaceColor(SurfaceLevel.CARD))
                                .horizontalScroll(rememberScrollState())
                                .padding(AppSpace.space4),
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                        ) {
                            val tabs = listOf(
                                Triple(MusicViewMode.TRACKS, R.string.player_view_tracks, Icons.Rounded.LibraryMusic),
                                Triple(MusicViewMode.ALBUMS, R.string.player_view_albums_meta, Icons.Rounded.Album),
                                Triple(MusicViewMode.ARTISTS, R.string.player_view_artists, Icons.Rounded.Person),
                                Triple(MusicViewMode.FOLDERS, R.string.player_view_albums, Icons.Rounded.Folder),
                                Triple(
                                    MusicViewMode.PLAYLISTS,
                                    R.string.player_view_playlists,
                                    Icons.AutoMirrored.Rounded.PlaylistPlay,
                                ),
                            )
                            tabs.forEach { (mode, labelRes, icon) ->
                                MusicViewModeChip(
                                    label = stringResource(labelRes),
                                    icon = icon,
                                    selected = viewMode == mode,
                                    onClick = {
                                        viewMode = mode
                                        selectedGroupKey = null
                                    },
                                )
                            }
                        }
                        if (viewMode != MusicViewMode.PLAYLISTS) {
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
                    },
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = contentPadding,
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                    ) {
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
                                        contentPadding = PaddingValues(
                                            horizontal = AppSpace.space16,
                                            vertical = AppSpace.space8,
                                        ),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(AppSpace.space4))
                                        Text(stringResource(R.string.player_play_all))
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            val shuffled = tracks.shuffled()
                                            if (shuffled.isNotEmpty()) onPlayMusic(shuffled.first(), shuffled)
                                        },
                                        shape = AppShapes.Full,
                                        contentPadding = PaddingValues(
                                            horizontal = AppSpace.space14,
                                            vertical = AppSpace.space8,
                                        ),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Shuffle,
                                            contentDescription = null,
                                            modifier = Modifier.size(17.dp),
                                        )
                                        Spacer(Modifier.width(AppSpace.space4))
                                        Text(stringResource(R.string.player_shuffle))
                                    }
                                }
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
                            when (viewMode) {
                                MusicViewMode.TRACKS -> items(tracks, key = { "track:${it.path}" }) { track ->
                                    val active = track.path == activeTrackPath
                                    val rowBg = if (active) {
                                        scheme.primaryContainer.copy(alpha = 0.55f)
                                    } else {
                                        currentSurfaceColor(SurfaceLevel.CARD)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(AppShapes.Md)
                                            .background(rowBg),
                                    ) {
                                        MusicTrackRow(
                                            item = track,
                                            isActive = active,
                                            onClick = { onPlayMusic(track, tracks) },
                                            onAddToPlaylist = { addToPlaylistTrackPath = track.path },
                                        )
                                    }
                                }
                                MusicViewMode.ALBUMS -> items(
                                    items = activeBuckets.chunked(2),
                                    key = { "albums:${it.first().key}" },
                                ) { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                                    ) {
                                        pair.forEach { bucket ->
                                            MediaCoverCard(
                                                title = bucket.title,
                                                subtitle = bucket.subtitle,
                                                onClick = { selectedGroupKey = bucket.key },
                                                modifier = Modifier.weight(1f),
                                                badgeText = stringResource(
                                                    R.string.player_tracks_count,
                                                    bucket.tracks.size,
                                                ),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .sharedElement(
                                                            sharedContentState = rememberSharedContentState(
                                                                "cover_${bucket.key}",
                                                            ),
                                                            animatedVisibilityScope = animScope,
                                                            boundsTransform = { _, _ -> spring(0.84f, 360f) },
                                                        ),
                                                ) {
                                                    if (bucket.coverItem != null) {
                                                        FileThumbnail(
                                                            item = bucket.coverItem,
                                                            size = null,
                                                            shape = RectangleShape,
                                                            modifier = Modifier.fillMaxSize(),
                                                        )
                                                    } else {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .background(scheme.primaryContainer.copy(alpha = 0.6f)),
                                                            contentAlignment = Alignment.Center,
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Rounded.Album,
                                                                contentDescription = null,
                                                                tint = scheme.onPrimaryContainer,
                                                                modifier = Modifier.size(44.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                                val playBg = if (AppTheme.isDark) {
                                                    Color.Black.copy(alpha = 0.54f)
                                                } else {
                                                    Color.White.copy(alpha = 0.9f)
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(AppSpace.space8)
                                                        .size(32.dp)
                                                        .clip(CircleShape)
                                                        .background(playBg)
                                                        .clickable {
                                                            onPlayMusic(bucket.tracks.first(), bucket.tracks)
                                                        },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.PlayArrow,
                                                        contentDescription = stringResource(R.string.player_play_all),
                                                        tint = if (AppTheme.isDark) Color.White else scheme.primary,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                            }
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                                MusicViewMode.ARTISTS, MusicViewMode.FOLDERS -> items(
                                    items = activeBuckets,
                                    key = { "${viewMode.name}:${it.key}" },
                                ) { bucket ->
                                    val sub = if (viewMode == MusicViewMode.ARTISTS) {
                                        bucket.subtitle.toIntOrNull()?.takeIf { it > 0 }?.let { albumCount ->
                                            stringResource(R.string.player_artist_summary, albumCount, bucket.tracks.size)
                                        } ?: stringResource(R.string.player_tracks_count, bucket.tracks.size)
                                    } else {
                                        stringResource(R.string.player_tracks_count, bucket.tracks.size)
                                    }
                                    MusicGroupListCard(
                                        bucketKey = bucket.key,
                                        title = bucket.title,
                                        subtitle = sub,
                                        coverItem = bucket.coverItem,
                                        circularCover = viewMode == MusicViewMode.ARTISTS,
                                        sharedTransitionScope = this@SharedTransitionLayout,
                                        animatedVisibilityScope = animScope,
                                        onClick = { selectedGroupKey = bucket.key },
                                        onPlay = {
                                            if (bucket.tracks.isNotEmpty()) {
                                                onPlayMusic(bucket.tracks.first(), bucket.tracks)
                                            }
                                        },
                                    )
                                }
                                MusicViewMode.PLAYLISTS -> {
                                    item(key = "new_playlist") {
                                        FilledTonalButton(
                                            onClick = { showCreatePlaylistDialog = true },
                                            shape = AppShapes.Full,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Add,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(Modifier.width(AppSpace.space6))
                                            Text(stringResource(R.string.player_playlist_new))
                                        }
                                    }
                                    if (activeBuckets.isEmpty()) {
                                        item(key = "empty_playlists") {
                                            EmptyStateView(
                                                icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                                title = stringResource(R.string.player_playlists_empty_title),
                                                description = stringResource(R.string.player_playlists_empty_desc),
                                                actionLabel = stringResource(R.string.player_playlist_new),
                                                onAction = { showCreatePlaylistDialog = true },
                                            )
                                        }
                                    } else {
                                        items(activeBuckets, key = { "playlist:${it.key}" }) { bucket ->
                                            MusicGroupListCard(
                                                bucketKey = bucket.key,
                                                title = bucket.title,
                                                subtitle = stringResource(
                                                    R.string.player_tracks_count,
                                                    bucket.tracks.size,
                                                ),
                                                coverItem = bucket.coverItem,
                                                circularCover = false,
                                                sharedTransitionScope = this@SharedTransitionLayout,
                                                animatedVisibilityScope = animScope,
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

    if (showCreatePlaylistDialog) {
        TextInputDialog(
            title = stringResource(R.string.player_playlist_new),
            initialValue = "",
            placeholder = stringResource(R.string.player_playlist_name_hint),
            confirmLabel = stringResource(R.string.player_playlist_create),
            onConfirm = {
                onCreatePlaylist(it, emptyList())
                showCreatePlaylistDialog = false
            },
            onDismiss = { showCreatePlaylistDialog = false },
        )
    }
    renamingPlaylist?.let { target ->
        TextInputDialog(
            title = stringResource(R.string.player_playlist_rename),
            initialValue = target.name,
            placeholder = stringResource(R.string.player_playlist_name_hint),
            confirmLabel = stringResource(R.string.common_save),
            onConfirm = {
                onRenamePlaylist(target.id, it)
                renamingPlaylist = null
            },
            onDismiss = { renamingPlaylist = null },
        )
    }
    deletingPlaylist?.let { target ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.player_playlist_delete),
            message = stringResource(R.string.player_playlist_delete_confirm, target.name),
            onConfirm = {
                onDeletePlaylist(target.id)
                if (selectedGroupKey == "pl:${target.id}") selectedGroupKey = null
                deletingPlaylist = null
            },
            onDismiss = { deletingPlaylist = null },
        )
    }
    addToPlaylistTrackPath?.let { path ->
        AddTrackToPlaylistSheet(
            playlists = playlists,
            trackPath = path,
            onSelectPlaylist = {
                onAddTracksToPlaylist(it, listOf(path))
                addToPlaylistTrackPath = null
            },
            onCreateAndAdd = {
                onCreatePlaylist(it, listOf(path))
                addToPlaylistTrackPath = null
            },
            onDismiss = { addToPlaylistTrackPath = null },
        )
    }
    pickingTracksForPlaylist?.let { pl ->
        PlaylistTracksPickerSheet(
            playlist = pl,
            allTracks = allMusicTracks,
            onConfirmAdd = {
                if (it.isNotEmpty()) onAddTracksToPlaylist(pl.id, it)
                pickingTracksForPlaylist = null
            },
            onDismiss = { pickingTracksForPlaylist = null },
        )
    }
}

internal fun buildAlbumBuckets(tracks: List<FileItem>, unknownAlbum: String, unknownArtist: String) =
    tracks.groupBy { it.mediaAlbum?.trim()?.takeIf(String::isNotBlank) ?: "" }.map { (raw, list) ->
        val sorted = list.sortedWith(
            compareBy<FileItem> { it.discNumber ?: Int.MAX_VALUE }
                .thenBy { it.trackNumber ?: Int.MAX_VALUE }
                .thenComparator { a, b -> FileSorter.compareFileNamesNaturally(a.name, b.name) },
        )
        val artist = sorted.firstNotNullOfOrNull { it.mediaArtist?.takeIf(String::isNotBlank) } ?: unknownArtist
        MusicGroupBucket(
            key = "alb:$raw",
            title = raw.ifEmpty { unknownAlbum },
            subtitle = artist,
            coverItem = sorted.first(),
            tracks = sorted,
            isUnknown = raw.isEmpty(),
        )
    }.sortedWith(compareBy<MusicGroupBucket> { it.isUnknown }.thenBy { it.title.lowercase() })

private fun buildArtistBuckets(tracks: List<FileItem>, unknownArtist: String): List<MusicGroupBucket> {
    val grouped = linkedMapOf<String, MutableList<FileItem>>()
    val names = linkedMapOf<String, String>()
    tracks.forEach { item ->
        val parts = splitArtistNames(item.mediaArtist)
        if (parts.isEmpty()) {
            grouped.getOrPut("") { mutableListOf() }.add(item)
            names.putIfAbsent("", unknownArtist)
        } else {
            parts.forEach { name ->
                val key = name.lowercase()
                grouped.getOrPut(key) { mutableListOf() }.add(item)
                names.putIfAbsent(key, name)
            }
        }
    }
    return grouped.map { (k, list) ->
        val uniq = list.distinctBy { it.path }
        val albumCount = uniq.mapNotNull { it.mediaAlbum?.trim()?.takeIf(String::isNotBlank) }.distinct().size
        MusicGroupBucket(
            key = "art:$k",
            title = names[k] ?: unknownArtist,
            subtitle = albumCount.toString(),
            coverItem = uniq.first(),
            tracks = uniq,
            isUnknown = k.isEmpty(),
        )
    }.sortedWith(compareBy<MusicGroupBucket> { it.isUnknown }.thenBy { it.title.lowercase() })
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun MusicDetailPage(
    bucket: MusicGroupBucket,
    viewMode: MusicViewMode,
    playlists: List<UserPlaylist>,
    activeTrackPath: String?,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onPlayMusic: (FileItem, List<FileItem>) -> Unit,
    onAddTrackToPlaylist: (String) -> Unit,
    onRemoveTrackFromPlaylist: (String, String) -> Unit,
    onPickTracksForPlaylist: (UserPlaylist) -> Unit,
    onRenamePlaylist: (UserPlaylist) -> Unit,
    onDeletePlaylist: (UserPlaylist) -> Unit,
    onOpenArtist: (String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val detailListState = remember(bucket.key) { LazyListState() }
    var coverBitmap by remember(bucket.key) { mutableStateOf<Bitmap?>(null) }
    var palette by remember(bucket.key) { mutableStateOf<AlbumPalette?>(null) }
    // PERF: extract album palette off Main Thread.
    LaunchedEffect(coverBitmap) {
        coverBitmap?.let { bmp ->
            palette = withContext(Dispatchers.Default) { AlbumPaletteExtractor.fromBitmap(bmp) }
        }
    }

    val pageBg = currentSurfaceColor(SurfaceLevel.PAGE)
    val topTintTarget = palette?.let {
        Color(it.glowPrimaryArgb).copy(alpha = if (isDark) 0.42f else 0.24f)
    } ?: if (viewMode == MusicViewMode.ALBUMS) {
        scheme.primaryContainer.copy(alpha = if (isDark) 0.28f else 0.34f)
    } else {
        pageBg
    }
    val topTint by animateColorAsState(topTintTarget, tween(450), label = "albTop")
    val midTintTarget = palette?.let {
        Color(it.glowSecondaryArgb).copy(alpha = if (isDark) 0.22f else 0.14f)
    } ?: pageBg
    val midTint by animateColorAsState(midTintTarget, tween(450), label = "albMid")
    val heroStart = palette?.let {
        Color(it.glowPrimaryArgb).copy(alpha = if (isDark) 0.48f else 0.30f)
    } ?: scheme.primaryContainer.copy(alpha = if (isDark) 0.42f else 0.52f)
    val heroMid = palette?.let {
        Color(it.glowSecondaryArgb).copy(alpha = if (isDark) 0.24f else 0.16f)
    } ?: scheme.secondaryContainer.copy(alpha = if (isDark) 0.22f else 0.26f)
    val heroGrad = Brush.linearGradient(listOf(heroStart, heroMid, currentSurfaceColor(SurfaceLevel.CARD)))
    val coverShape = if (viewMode == MusicViewMode.ARTISTS) CircleShape else AppShapes.Lg

    LazyColumn(
        state = detailListState,
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.0f to topTint,
                    0.38f to midTint,
                    0.78f to pageBg,
                    1.0f to pageBg,
                ),
            ),
        contentPadding = contentPadding,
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
                            onClick = onBack,
                        )
                        val headerLabelRes = when (viewMode) {
                            MusicViewMode.ALBUMS -> R.string.player_view_albums_meta
                            MusicViewMode.ARTISTS -> R.string.player_view_artists
                            MusicViewMode.PLAYLISTS -> R.string.player_view_playlists
                            else -> R.string.player_view_albums
                        }
                        Text(
                            text = stringResource(headerLabelRes),
                            style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    bucket.playlistId?.let { id -> playlists.firstOrNull { it.id == id } }?.let { pl ->
                        var menu by remember { mutableStateOf(false) }
                        Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                            GlassCircleButton(
                                icon = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.player_playlist_add_songs),
                                onClick = { onPickTracksForPlaylist(pl) },
                            )
                            Box {
                                GlassCircleButton(
                                    icon = Icons.Rounded.MoreHoriz,
                                    contentDescription = stringResource(R.string.common_more),
                                    onClick = { menu = true },
                                )
                                DropdownMenu(
                                    expanded = menu,
                                    onDismissRequest = { menu = false },
                                    shape = AppShapes.Xl,
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.player_playlist_rename)) },
                                        onClick = {
                                            menu = false
                                            onRenamePlaylist(pl)
                                        },
                                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = stringResource(R.string.player_playlist_delete),
                                                color = AppTheme.status.destructive,
                                            )
                                        },
                                        onClick = {
                                            menu = false
                                            onDeletePlaylist(pl)
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = null,
                                                tint = AppTheme.status.destructive,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                DashboardCard(padding = PaddingValues(0.dp), clipContent = true) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(heroGrad)
                            .padding(AppSpace.space18),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space16),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space16),
                        ) {
                            with(sharedTransitionScope) {
                                Box(
                                    modifier = Modifier
                                        .size(96.dp)
                                        .sharedElement(
                                            sharedContentState = rememberSharedContentState("cover_${bucket.key}"),
                                            animatedVisibilityScope = animatedVisibilityScope,
                                            boundsTransform = { _, _ -> spring(0.84f, 360f) },
                                        )
                                        .origamiShadow(coverShape, ShadowLevel.E2, isDark)
                                        .clip(coverShape)
                                        .border(AppSizes.hairline, scheme.onSurface.copy(alpha = 0.08f), coverShape),
                                ) {
                                    if (bucket.coverItem != null) {
                                        FileThumbnail(
                                            item = bucket.coverItem,
                                            size = 96.dp,
                                            shape = coverShape,
                                            onBitmapReady = { if (coverBitmap == null) coverBitmap = it },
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
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                            ) {
                                Text(
                                    text = bucket.title,
                                    style = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = when (viewMode) {
                                    MusicViewMode.ALBUMS ->
                                        "${stringResource(R.string.player_tracks_count, bucket.tracks.size)} · " +
                                            bucket.subtitle
                                    MusicViewMode.ARTISTS ->
                                        bucket.subtitle.toIntOrNull()?.takeIf { it > 0 }?.let { albumCount ->
                                            stringResource(R.string.player_artist_summary, albumCount, bucket.tracks.size)
                                        } ?: stringResource(R.string.player_tracks_count, bucket.tracks.size)
                                    else -> stringResource(R.string.player_tracks_count, bucket.tracks.size)
                                }
                                Text(
                                    text = meta,
                                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.basicMarquee(Int.MAX_VALUE, velocity = 28.dp),
                                )
                            }
                        }
                        if (bucket.tracks.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                            ) {
                                Button(
                                    onClick = { onPlayMusic(bucket.tracks.first(), bucket.tracks) },
                                    shape = AppShapes.Full,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(AppSpace.space4))
                                    Text(stringResource(R.string.player_play_all))
                                }
                                FilledTonalButton(
                                    onClick = {
                                        val shuffled = bucket.tracks.shuffled()
                                        if (shuffled.isNotEmpty()) onPlayMusic(shuffled.first(), shuffled)
                                    },
                                    shape = AppShapes.Full,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(AppSpace.space4))
                                    Text(stringResource(R.string.player_shuffle))
                                }
                            }
                        } else {
                            bucket.playlistId?.let { id -> playlists.firstOrNull { it.id == id } }?.let { pl ->
                                Button(
                                    onClick = { onPickTracksForPlaylist(pl) },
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
        if (bucket.tracks.isNotEmpty()) {
            if (viewMode == MusicViewMode.ALBUMS) {
                item(key = "mus_detail_album_stats") {
                    AlbumStatsStrip(
                        trackCount = bucket.tracks.size,
                        totalDurationMs = bucket.tracks.sumOf { it.durationMs ?: 0L },
                        year = bucket.tracks.firstNotNullOfOrNull { it.year },
                    )
                }
                bucket.tracks.groupBy { it.discNumber ?: 1 }.toSortedMap().forEach { (discNum, discTracks) ->
                    item(key = "disc:$discNum") {
                        val dur = discTracks.sumOf { it.durationMs ?: 0L }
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
                            val discSummary = if (dur > 0L) {
                                "(${discTracks.size} / ${FileFormatters.formatDuration(dur)})"
                            } else {
                                "(${discTracks.size})"
                            }
                            Text(
                                text = discSummary,
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily).toTabular(),
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    itemsIndexed(
                        items = discTracks,
                        key = { i, t -> "disc:$discNum:$i:${t.path}" },
                    ) { idx, track ->
                        val active = track.path == activeTrackPath
                        val rowBg = if (active) scheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(rowBg),
                        ) {
                            AlbumDetailTrackRow(
                                index = idx + 1,
                                item = track,
                                isActive = active,
                                onClick = { onPlayMusic(track, bucket.tracks) },
                                onAddToPlaylist = { onAddTrackToPlaylist(track.path) },
                            )
                        }
                    }
                }
                bucket.tracks.firstNotNullOfOrNull { it.copyright?.takeIf(String::isNotBlank) }?.let { copy ->
                    item(key = "mus_detail_album_copyright") {
                        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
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
                                    text = copy,
                                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                val contributors = extractContributingArtists(bucket.tracks)
                if (contributors.isNotEmpty()) {
                    item(key = "mus_detail_album_artists") {
                        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                            Text(
                                text = stringResource(R.string.player_contributing_artists),
                                style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                                modifier = Modifier.padding(horizontal = AppSpace.space6),
                            )
                            DashboardCard(padding = PaddingValues(vertical = AppSpace.space4), clipContent = true) {
                                Column {
                                    contributors.forEachIndexed { idx, (name, count) ->
                                        if (idx > 0) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 68.dp, end = AppSpace.space14),
                                                thickness = AppSizes.hairline,
                                                color = scheme.outlineVariant.copy(alpha = 0.45f),
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onOpenArtist(name) }
                                                .padding(horizontal = AppSpace.space14, vertical = AppSpace.space10),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(CircleShape)
                                                    .background(scheme.primaryContainer),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Person,
                                                    contentDescription = null,
                                                    tint = scheme.onPrimaryContainer,
                                                )
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = name,
                                                    style = AppText.BODY.style(
                                                        emphasized = true,
                                                        fontFamily = AppTheme.fontFamily,
                                                    ),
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
            } else {
                items(bucket.tracks, key = { "detail:${it.path}" }) { track ->
                    val active = track.path == activeTrackPath
                    val plId = bucket.playlistId
                    val rowBg = if (active) scheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(rowBg),
                    ) {
                        MusicTrackRow(
                            item = track,
                            isActive = active,
                            onClick = { onPlayMusic(track, bucket.tracks) },
                            onAddToPlaylist = if (plId == null) ({ onAddTrackToPlaylist(track.path) }) else null,
                            onRemoveFromPlaylist = if (plId != null) {
                                { onRemoveTrackFromPlaylist(plId, track.path) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        } else {
            bucket.playlistId?.let { id -> playlists.firstOrNull { it.id == id } }?.let { pl ->
                item(key = "mus_detail_playlist_empty") {
                    EmptyStateView(
                        icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                        title = stringResource(R.string.player_playlist_empty_title),
                        description = stringResource(R.string.player_playlist_empty_desc),
                        actionLabel = stringResource(R.string.player_playlist_add_songs),
                        onAction = { onPickTracksForPlaylist(pl) },
                    )
                }
            }
        }
    }
}
