package com.origami.files.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.*
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class MusicViewMode { TRACKS, ALBUMS, ARTISTS, FOLDERS, PLAYLISTS }

internal data class MusicGroupBucket(
    val key: String, val title: String, val subtitle: String,
    val coverItem: FileItem?, val tracks: List<FileItem>,
    val isUnknown: Boolean = false, val playlistId: String? = null,
)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PlayerMusicScreen(
    browse: PlayerBrowseState, scanProgress: PlayerScanProgress, mediaFolders: List<MediaLibraryFolder>,
    offlineServerIds: Set<String> = emptySet(), isOverlayActive: Boolean = false, playlists: List<UserPlaylist>,
    allMusicTracks: List<FileItem>, activeTrackPath: String?, onSelectSource: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit, onScanAll: () -> Unit, onCancelScan: () -> Unit,
    onOpenFolderPicker: () -> Unit, onPlayMusic: (FileItem, List<FileItem>) -> Unit,
    onCreatePlaylist: (String, List<String>) -> Unit, onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit, onAddTracksToPlaylist: (String, List<String>) -> Unit,
    onRemoveTrackFromPlaylist: (String, String) -> Unit, bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(), modifier: Modifier = Modifier,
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
        if (q.isEmpty()) browse.visibleItems else browse.visibleItems.filter {
            it.displayMediaTitle.contains(q, true) || it.name.contains(q, true) || it.mediaArtist?.contains(q, true) == true || it.mediaAlbum?.contains(q, true) == true
        }
    }

    // PERF: compute buckets lazily only for the active tab (avoid eager full-library grouping).
    val activeBuckets = remember(viewMode, tracks, playlists, allMusicTracks, unknownAlbum, unknownArtist) {
        when (viewMode) {
            MusicViewMode.TRACKS -> emptyList()
            MusicViewMode.ALBUMS -> buildAlbumBuckets(tracks, unknownAlbum, unknownArtist)
            MusicViewMode.ARTISTS -> buildArtistBuckets(tracks, unknownArtist)
            MusicViewMode.FOLDERS -> tracks.groupBy { it.path.substringBeforeLast('/', "") }
                .map { (k, list) -> MusicGroupBucket("fld:$k", parentFolderDisplayName(list.first()) ?: "Music", "", list.first(), list) }
                .sortedBy { it.title.lowercase() }
            MusicViewMode.PLAYLISTS -> {
                val byPath = allMusicTracks.associateBy { it.path }
                playlists.map { pl -> val r = pl.trackPaths.mapNotNull(byPath::get); MusicGroupBucket("pl:${pl.id}", pl.name, pl.id, r.firstOrNull(), r, playlistId = pl.id) }
            }
        }
    }
    val activeDetailBucket = remember(selectedGroupKey, activeBuckets) { selectedGroupKey?.let { k -> activeBuckets.firstOrNull { it.key == k } } }
    BackHandler(enabled = !isOverlayActive && activeDetailBucket != null) { selectedGroupKey = null }
    val contentPadding = PaddingValues(start = sideMargin, end = sideMargin, top = AppSpace.space8, bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance)

    SharedTransitionLayout(modifier.fillMaxSize().background(currentSurfaceColor(SurfaceLevel.PAGE))) {
        AnimatedContent(
            targetState = activeDetailBucket, contentKey = { it?.key ?: "__music_root__" },
            transitionSpec = {
                if (targetState != null && initialState == null) (fadeIn(tween(260, easing = AppEasing.emphasizedDecelerate)) + scaleIn(AppSprings.openContainer(), 0.96f)) togetherWith (fadeOut(tween(170, easing = AppEasing.standardAccelerate)) + scaleOut(tween(180), 0.97f))
                else (fadeIn(tween(220, easing = AppEasing.emphasizedDecelerate)) + scaleIn(AppSprings.pageTransition(), 0.97f)) togetherWith (fadeOut(tween(160, easing = AppEasing.standardAccelerate)) + scaleOut(tween(160), 0.96f))
            },
            label = "musicAlbumExpand",
        ) { detailBucket ->
            val animScope = this@AnimatedContent
            if (detailBucket != null) {
                MusicDetailPage(
                    detailBucket, viewMode, playlists, activeTrackPath, this@SharedTransitionLayout, animScope, contentPadding,
                    onBack = { selectedGroupKey = null }, onPlayMusic = onPlayMusic,
                    onAddTrackToPlaylist = { addToPlaylistTrackPath = it }, onRemoveTrackFromPlaylist = onRemoveTrackFromPlaylist,
                    onPickTracksForPlaylist = { pickingTracksForPlaylist = it }, onRenamePlaylist = { renamingPlaylist = it },
                    onDeletePlaylist = { deletingPlaylist = it }, onOpenArtist = { n -> viewMode = MusicViewMode.ARTISTS; selectedGroupKey = "art:${n.lowercase()}" },
                )
            } else {
                val subtitle = when (viewMode) {
                    MusicViewMode.ALBUMS -> stringResource(R.string.player_albums_count, activeBuckets.size)
                    MusicViewMode.ARTISTS -> stringResource(R.string.player_artists_count, activeBuckets.size)
                    MusicViewMode.PLAYLISTS -> stringResource(R.string.player_playlists_count, playlists.size)
                    else -> stringResource(R.string.player_tracks_count, tracks.size)
                }
                PlayerLibraryScreenShell(
                    title = stringResource(R.string.nav_music), subtitle = subtitle,
                    searchQuery = "", onSearchQueryChange = onSearchQueryChange, searchPlaceholder = stringResource(R.string.player_search_music),
                    modifier = Modifier.background(currentSurfaceColor(SurfaceLevel.PAGE)),
                    headerActions = {
                        GlassCircleButton(
                            icon = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.common_search),
                            onClick = { searchOpen = !searchOpen; if (!searchOpen) onSearchQueryChange("") },
                            active = searchOpen,
                        )
                        GlassCircleButton(
                            icon = if (scanProgress.isScanning) Icons.Rounded.Stop else Icons.Rounded.Refresh,
                            contentDescription = stringResource(if (scanProgress.isScanning) R.string.player_stop_scan else R.string.player_scan_now),
                            onClick = { if (scanProgress.isScanning) onCancelScan() else onScanAll() },
                            active = scanProgress.isScanning,
                        )
                    },
                    topBanner = {
                        AnimatedVisibility(searchOpen, enter = expandVertically(AppSprings.openContainer()) + fadeIn(tween(180)), exit = shrinkVertically(tween(180)) + fadeOut(tween(120))) {
                            PlayerSearchField(browse.searchQuery, stringResource(R.string.player_search_music), onSearchQueryChange)
                        }
                        if (scanProgress.isScanning) ScanProgressBanner(scanProgress, onCancelScan)
                    },
                    filterRow = {
                        Row(Modifier.fillMaxWidth().clip(AppShapes.Full).background(currentSurfaceColor(SurfaceLevel.CARD)).horizontalScroll(rememberScrollState()).padding(AppSpace.space4), horizontalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
                            listOf(
                                Triple(MusicViewMode.TRACKS, R.string.player_view_tracks, Icons.Rounded.LibraryMusic),
                                Triple(MusicViewMode.ALBUMS, R.string.player_view_albums_meta, Icons.Rounded.Album),
                                Triple(MusicViewMode.ARTISTS, R.string.player_view_artists, Icons.Rounded.Person),
                                Triple(MusicViewMode.FOLDERS, R.string.player_view_albums, Icons.Rounded.Folder),
                                Triple(MusicViewMode.PLAYLISTS, R.string.player_view_playlists, Icons.AutoMirrored.Rounded.PlaylistPlay),
                            ).forEach { (m, l, ic) -> MusicViewModeChip(stringResource(l), ic, viewMode == m, { viewMode = m; selectedGroupKey = null }) }
                        }
                        if (viewMode != MusicViewMode.PLAYLISTS) MediaSourceChipRow(browse.selectedSourceKey, hasLocalMusicFolder, stringResource(R.string.player_source_local_music), musicFolders.filterNot { it.isRemote && it.connectionId in offlineServerIds }, { selectedGroupKey = null; onSelectSource(it) }, onOpenFolderPicker)
                    },
                ) {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                        if (tracks.isNotEmpty() && viewMode != MusicViewMode.PLAYLISTS) item(key = "mus_actions") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8), verticalAlignment = Alignment.CenterVertically) {
                                Button({ onPlayMusic(tracks.first(), tracks) }, shape = AppShapes.Full, contentPadding = PaddingValues(horizontal = AppSpace.space16, vertical = AppSpace.space8)) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppSpace.space4)); Text(stringResource(R.string.player_play_all)) }
                                FilledTonalButton({ val s = tracks.shuffled(); if (s.isNotEmpty()) onPlayMusic(s.first(), s) }, shape = AppShapes.Full, contentPadding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space8)) { Icon(Icons.Rounded.Shuffle, null, Modifier.size(17.dp)); Spacer(Modifier.width(AppSpace.space4)); Text(stringResource(R.string.player_shuffle)) }
                            }
                        }
                        if (tracks.isEmpty() && !scanProgress.isScanning && viewMode != MusicViewMode.PLAYLISTS) item(key = "mus_empty") {
                            EmptyStateView(
                                icon = Icons.Rounded.MusicNote, title = stringResource(R.string.player_empty_music_title),
                                description = stringResource(R.string.player_empty_music_whitelist_desc),
                                actionLabel = stringResource(R.string.player_add_folder), onAction = onOpenFolderPicker,
                            )
                        } else when (viewMode) {
                            MusicViewMode.TRACKS -> items(tracks, key = { "track:${it.path}" }) { track ->
                                val active = track.path == activeTrackPath
                                Box(Modifier.fillMaxWidth().clip(AppShapes.Md).background(if (active) scheme.primaryContainer.copy(alpha = 0.55f) else currentSurfaceColor(SurfaceLevel.CARD))) {
                                    MusicTrackRow(track, active, { onPlayMusic(track, tracks) }, onAddToPlaylist = { addToPlaylistTrackPath = track.path })
                                }
                            }
                            MusicViewMode.ALBUMS -> items(activeBuckets.chunked(2), key = { "albums:${it.first().key}" }) { pair ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                                    pair.forEach { bucket ->
                                        MediaCoverCard(bucket.title, bucket.subtitle, { selectedGroupKey = bucket.key }, Modifier.weight(1f), badgeText = stringResource(R.string.player_tracks_count, bucket.tracks.size)) {
                                            Box(Modifier.fillMaxSize().sharedElement(rememberSharedContentState("cover_${bucket.key}"), animScope, boundsTransform = { _, _ -> spring(0.84f, 360f) })) {
                                                if (bucket.coverItem != null) FileThumbnail(bucket.coverItem, null, RectangleShape, Modifier.fillMaxSize())
                                                else Box(Modifier.fillMaxSize().background(scheme.primaryContainer.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Album, null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(44.dp)) }
                                            }
                                            Box(Modifier.align(Alignment.TopEnd).padding(AppSpace.space8).size(32.dp).clip(CircleShape).background(if (AppTheme.isDark) Color.Black.copy(alpha = 0.54f) else Color.White.copy(alpha = 0.9f)).clickable { onPlayMusic(bucket.tracks.first(), bucket.tracks) }, contentAlignment = Alignment.Center) {
                                                Icon(Icons.Rounded.PlayArrow, stringResource(R.string.player_play_all), tint = if (AppTheme.isDark) Color.White else scheme.primary, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                            MusicViewMode.ARTISTS, MusicViewMode.FOLDERS -> items(activeBuckets, key = { "${viewMode.name}:${it.key}" }) { bucket ->
                                val sub = if (viewMode == MusicViewMode.ARTISTS) bucket.subtitle.toIntOrNull()?.takeIf { it > 0 }?.let { stringResource(R.string.player_artist_summary, it, bucket.tracks.size) } ?: stringResource(R.string.player_tracks_count, bucket.tracks.size) else stringResource(R.string.player_tracks_count, bucket.tracks.size)
                                MusicGroupListCard(bucket.key, bucket.title, sub, bucket.coverItem, viewMode == MusicViewMode.ARTISTS, this@SharedTransitionLayout, animScope, { selectedGroupKey = bucket.key }) {
                                    if (bucket.tracks.isNotEmpty()) onPlayMusic(bucket.tracks.first(), bucket.tracks)
                                }
                            }
                            MusicViewMode.PLAYLISTS -> {
                                item(key = "new_playlist") {
                                    FilledTonalButton({ showCreatePlaylistDialog = true }, shape = AppShapes.Full, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppSpace.space6)); Text(stringResource(R.string.player_playlist_new)) }
                                }
                                if (activeBuckets.isEmpty()) item(key = "empty_playlists") {
                                    EmptyStateView(
                                        icon = Icons.AutoMirrored.Rounded.PlaylistPlay, title = stringResource(R.string.player_playlists_empty_title),
                                        description = stringResource(R.string.player_playlists_empty_desc),
                                        actionLabel = stringResource(R.string.player_playlist_new), onAction = { showCreatePlaylistDialog = true },
                                    )
                                }
                                else items(activeBuckets, key = { "playlist:${it.key}" }) { bucket ->
                                    MusicGroupListCard(bucket.key, bucket.title, stringResource(R.string.player_tracks_count, bucket.tracks.size), bucket.coverItem, false, this@SharedTransitionLayout, animScope, { selectedGroupKey = bucket.key }) {
                                        if (bucket.tracks.isNotEmpty()) onPlayMusic(bucket.tracks.first(), bucket.tracks) else selectedGroupKey = bucket.key
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylistDialog) TextInputDialog(stringResource(R.string.player_playlist_new), "", stringResource(R.string.player_playlist_name_hint), stringResource(R.string.player_playlist_create), { onCreatePlaylist(it, emptyList()); showCreatePlaylistDialog = false }, { showCreatePlaylistDialog = false })
    renamingPlaylist?.let { t -> TextInputDialog(stringResource(R.string.player_playlist_rename), t.name, stringResource(R.string.player_playlist_name_hint), stringResource(R.string.common_save), { onRenamePlaylist(t.id, it); renamingPlaylist = null }, { renamingPlaylist = null }) }
    deletingPlaylist?.let { t -> ConfirmDeleteDialog(stringResource(R.string.player_playlist_delete), stringResource(R.string.player_playlist_delete_confirm, t.name), onConfirm = { onDeletePlaylist(t.id); if (selectedGroupKey == "pl:${t.id}") selectedGroupKey = null; deletingPlaylist = null }, onDismiss = { deletingPlaylist = null }) }
    addToPlaylistTrackPath?.let { path -> AddTrackToPlaylistSheet(playlists, path, { onAddTracksToPlaylist(it, listOf(path)); addToPlaylistTrackPath = null }, { onCreatePlaylist(it, listOf(path)); addToPlaylistTrackPath = null }, { addToPlaylistTrackPath = null }) }
    pickingTracksForPlaylist?.let { pl -> PlaylistTracksPickerSheet(pl, allMusicTracks, { if (it.isNotEmpty()) onAddTracksToPlaylist(pl.id, it); pickingTracksForPlaylist = null }, { pickingTracksForPlaylist = null }) }
}

internal fun buildAlbumBuckets(tracks: List<FileItem>, unknownAlbum: String, unknownArtist: String) =
    tracks.groupBy { it.mediaAlbum?.trim()?.takeIf(String::isNotBlank) ?: "" }.map { (raw, list) ->
        val sorted = list.sortedWith(
            compareBy<FileItem> { it.discNumber ?: Int.MAX_VALUE }
                .thenBy { it.trackNumber ?: Int.MAX_VALUE }
                .thenComparator { a, b -> FileSorter.compareFileNamesNaturally(a.name, b.name) },
        )
        MusicGroupBucket("alb:$raw", raw.ifEmpty { unknownAlbum }, sorted.firstNotNullOfOrNull { it.mediaArtist?.takeIf(String::isNotBlank) } ?: unknownArtist, sorted.first(), sorted, raw.isEmpty())
    }.sortedWith(compareBy<MusicGroupBucket> { it.isUnknown }.thenBy { it.title.lowercase() })

private fun buildArtistBuckets(tracks: List<FileItem>, unknownArtist: String): List<MusicGroupBucket> {
    val grouped = linkedMapOf<String, MutableList<FileItem>>(); val names = linkedMapOf<String, String>()
    tracks.forEach { item ->
        val parts = splitArtistNames(item.mediaArtist)
        if (parts.isEmpty()) { grouped.getOrPut("") { mutableListOf() }.add(item); names.putIfAbsent("", unknownArtist) }
        else parts.forEach { n -> val k = n.lowercase(); grouped.getOrPut(k) { mutableListOf() }.add(item); names.putIfAbsent(k, n) }
    }
    return grouped.map { (k, list) ->
        val uniq = list.distinctBy { it.path }
        MusicGroupBucket("art:$k", names[k] ?: unknownArtist, uniq.mapNotNull { it.mediaAlbum?.trim()?.takeIf(String::isNotBlank) }.distinct().size.toString(), uniq.first(), uniq, k.isEmpty())
    }.sortedWith(compareBy<MusicGroupBucket> { it.isUnknown }.thenBy { it.title.lowercase() })
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun MusicDetailPage(
    bucket: MusicGroupBucket, viewMode: MusicViewMode, playlists: List<UserPlaylist>, activeTrackPath: String?,
    sharedTransitionScope: SharedTransitionScope, animatedVisibilityScope: AnimatedVisibilityScope, contentPadding: PaddingValues,
    onBack: () -> Unit, onPlayMusic: (FileItem, List<FileItem>) -> Unit, onAddTrackToPlaylist: (String) -> Unit,
    onRemoveTrackFromPlaylist: (String, String) -> Unit, onPickTracksForPlaylist: (UserPlaylist) -> Unit,
    onRenamePlaylist: (UserPlaylist) -> Unit, onDeletePlaylist: (UserPlaylist) -> Unit, onOpenArtist: (String) -> Unit,
) {
    val scheme = AppTheme.colorScheme; val isDark = AppTheme.isDark
    val detailListState = remember(bucket.key) { LazyListState() }
    var coverBitmap by remember(bucket.key) { mutableStateOf<Bitmap?>(null) }
    var palette by remember(bucket.key) { mutableStateOf<AlbumPalette?>(null) }
    // PERF: extract album palette off Main Thread.
    LaunchedEffect(coverBitmap) { coverBitmap?.let { bmp -> palette = withContext(Dispatchers.Default) { AlbumPaletteExtractor.fromBitmap(bmp) } } }

    val pageBg = currentSurfaceColor(SurfaceLevel.PAGE)
    val topTint by animateColorAsState(palette?.let { Color(it.glowPrimaryArgb).copy(alpha = if (isDark) 0.42f else 0.24f) } ?: if (viewMode == MusicViewMode.ALBUMS) scheme.primaryContainer.copy(alpha = if (isDark) 0.28f else 0.34f) else pageBg, tween(450), label = "albTop")
    val midTint by animateColorAsState(palette?.let { Color(it.glowSecondaryArgb).copy(alpha = if (isDark) 0.22f else 0.14f) } ?: pageBg, tween(450), label = "albMid")
    val heroGrad = Brush.linearGradient(listOf(palette?.let { Color(it.glowPrimaryArgb).copy(alpha = if (isDark) 0.48f else 0.30f) } ?: scheme.primaryContainer.copy(alpha = if (isDark) 0.42f else 0.52f), palette?.let { Color(it.glowSecondaryArgb).copy(alpha = if (isDark) 0.24f else 0.16f) } ?: scheme.secondaryContainer.copy(alpha = if (isDark) 0.22f else 0.26f), currentSurfaceColor(SurfaceLevel.CARD)))
    val coverShape = if (viewMode == MusicViewMode.ARTISTS) CircleShape else AppShapes.Lg

    LazyColumn(state = detailListState, modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(0.0f to topTint, 0.38f to midTint, 0.78f to pageBg, 1.0f to pageBg)), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
        item(key = "mus_detail_header") {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = AppSpace.space8), verticalArrangement = Arrangement.spacedBy(AppSpace.space14)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                        GlassCircleButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back), onClick = onBack)
                        Text(stringResource(when (viewMode) { MusicViewMode.ALBUMS -> R.string.player_view_albums_meta; MusicViewMode.ARTISTS -> R.string.player_view_artists; MusicViewMode.PLAYLISTS -> R.string.player_view_playlists; else -> R.string.player_view_albums }), style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                    }
                    bucket.playlistId?.let { id -> playlists.firstOrNull { it.id == id } }?.let { pl ->
                        var menu by remember { mutableStateOf(false) }
                        Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                            GlassCircleButton(Icons.Rounded.Add, stringResource(R.string.player_playlist_add_songs), onClick = { onPickTracksForPlaylist(pl) })
                            Box {
                                GlassCircleButton(Icons.Rounded.MoreHoriz, stringResource(R.string.common_more), onClick = { menu = true })
                                DropdownMenu(menu, { menu = false }, shape = AppShapes.Xl) {
                                    DropdownMenuItem(text = { Text(stringResource(R.string.player_playlist_rename)) }, onClick = { menu = false; onRenamePlaylist(pl) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.player_playlist_delete), color = AppTheme.status.destructive) }, onClick = { menu = false; onDeletePlaylist(pl) }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = AppTheme.status.destructive) })
                                }
                            }
                        }
                    }
                }
                DashboardCard(padding = PaddingValues(0.dp), clipContent = true) {
                    Column(Modifier.fillMaxWidth().background(heroGrad).padding(AppSpace.space18), verticalArrangement = Arrangement.spacedBy(AppSpace.space16)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space16)) {
                            with(sharedTransitionScope) {
                                Box(Modifier.size(96.dp).sharedElement(rememberSharedContentState("cover_${bucket.key}"), animatedVisibilityScope, boundsTransform = { _, _ -> spring(0.84f, 360f) }).origamiShadow(coverShape, ShadowLevel.E2, isDark).clip(coverShape).border(AppSizes.hairline, scheme.onSurface.copy(alpha = 0.08f), coverShape)) {
                                    if (bucket.coverItem != null) FileThumbnail(bucket.coverItem, 96.dp, coverShape, onBitmapReady = { if (coverBitmap == null) coverBitmap = it })
                                    else Box(Modifier.fillMaxSize().background(scheme.primaryContainer.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(44.dp)) }
                                }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                                Text(bucket.title, style = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val meta = when (viewMode) {
                                    MusicViewMode.ALBUMS -> "${stringResource(R.string.player_tracks_count, bucket.tracks.size)} · ${bucket.subtitle}"
                                    MusicViewMode.ARTISTS -> bucket.subtitle.toIntOrNull()?.takeIf { it > 0 }?.let { stringResource(R.string.player_artist_summary, it, bucket.tracks.size) } ?: stringResource(R.string.player_tracks_count, bucket.tracks.size)
                                    else -> stringResource(R.string.player_tracks_count, bucket.tracks.size)
                                }
                                Text(meta, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.basicMarquee(Int.MAX_VALUE, velocity = 28.dp))
                            }
                        }
                        if (bucket.tracks.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                            Button({ onPlayMusic(bucket.tracks.first(), bucket.tracks) }, shape = AppShapes.Full, modifier = Modifier.weight(1f)) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppSpace.space4)); Text(stringResource(R.string.player_play_all)) }
                            FilledTonalButton({ val s = bucket.tracks.shuffled(); if (s.isNotEmpty()) onPlayMusic(s.first(), s) }, shape = AppShapes.Full, modifier = Modifier.weight(1f)) { Icon(Icons.Rounded.Shuffle, null, Modifier.size(17.dp)); Spacer(Modifier.width(AppSpace.space4)); Text(stringResource(R.string.player_shuffle)) }
                        } else bucket.playlistId?.let { id -> playlists.firstOrNull { it.id == id } }?.let { pl ->
                            Button({ onPickTracksForPlaylist(pl) }, shape = AppShapes.Full, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppSpace.space4)); Text(stringResource(R.string.player_playlist_add_songs)) }
                        }
                    }
                }
            }
        }
        if (bucket.tracks.isNotEmpty()) {
            if (viewMode == MusicViewMode.ALBUMS) {
                item(key = "mus_detail_album_stats") { AlbumStatsStrip(bucket.tracks.size, bucket.tracks.sumOf { it.durationMs ?: 0L }, bucket.tracks.firstNotNullOfOrNull { it.year }) }
                bucket.tracks.groupBy { it.discNumber ?: 1 }.toSortedMap().forEach { (discNum, discTracks) ->
                    item(key = "disc:$discNum") {
                        val dur = discTracks.sumOf { it.durationMs ?: 0L }
                        Row(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space6), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                            Text("DISC $discNum", style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
                            Text(if (dur > 0L) "(${discTracks.size} / ${FileFormatters.formatDuration(dur)})" else "(${discTracks.size})", style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily).toTabular(), color = scheme.onSurfaceVariant)
                        }
                    }
                    itemsIndexed(discTracks, key = { i, t -> "disc:$discNum:$i:${t.path}" }) { idx, track ->
                        val active = track.path == activeTrackPath
                        Box(Modifier.fillMaxWidth().background(if (active) scheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent)) { AlbumDetailTrackRow(idx + 1, track, active, { onPlayMusic(track, bucket.tracks) }, onAddToPlaylist = { onAddTrackToPlaylist(track.path) }) }
                    }
                }
                bucket.tracks.firstNotNullOfOrNull { it.copyright?.takeIf(String::isNotBlank) }?.let { copy ->
                    item(key = "mus_detail_album_copyright") {
                        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                            Text(stringResource(R.string.player_album_copyright), style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, modifier = Modifier.padding(horizontal = AppSpace.space6))
                            DashboardCard(padding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space12)) { Text(copy, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant) }
                        }
                    }
                }
                val contributors = extractContributingArtists(bucket.tracks)
                if (contributors.isNotEmpty()) item(key = "mus_detail_album_artists") {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        Text(stringResource(R.string.player_contributing_artists), style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, modifier = Modifier.padding(horizontal = AppSpace.space6))
                        DashboardCard(padding = PaddingValues(vertical = AppSpace.space4), clipContent = true) {
                            Column {
                                contributors.forEachIndexed { idx, (name, count) ->
                                    if (idx > 0) HorizontalDivider(Modifier.padding(start = 68.dp, end = AppSpace.space14), thickness = AppSizes.hairline, color = scheme.outlineVariant.copy(alpha = 0.45f))
                                    Row(Modifier.fillMaxWidth().clickable { onOpenArtist(name) }.padding(horizontal = AppSpace.space14, vertical = AppSpace.space10), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                                        Box(Modifier.size(40.dp).clip(CircleShape).background(scheme.primaryContainer), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Person, null, tint = scheme.onPrimaryContainer) }
                                        Column(Modifier.weight(1f)) {
                                            Text(name, style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(stringResource(R.string.player_tracks_count, count), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                                        }
                                        Icon(Icons.Rounded.ChevronRight, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            } else items(bucket.tracks, key = { "detail:${it.path}" }) { track ->
                val active = track.path == activeTrackPath; val plId = bucket.playlistId
                Box(Modifier.fillMaxWidth().background(if (active) scheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent)) {
                    MusicTrackRow(track, active, { onPlayMusic(track, bucket.tracks) }, onAddToPlaylist = if (plId == null) ({ onAddTrackToPlaylist(track.path) }) else null, onRemoveFromPlaylist = if (plId != null) ({ onRemoveTrackFromPlaylist(plId, track.path) }) else null)
                }
            }
        } else bucket.playlistId?.let { id -> playlists.firstOrNull { it.id == id } }?.let { pl ->
            item(key = "mus_detail_playlist_empty") {
                EmptyStateView(
                    icon = Icons.AutoMirrored.Rounded.PlaylistPlay, title = stringResource(R.string.player_playlist_empty_title),
                    description = stringResource(R.string.player_playlist_empty_desc),
                    actionLabel = stringResource(R.string.player_playlist_add_songs), onAction = { onPickTracksForPlaylist(pl) },
                )
            }
        }
    }
}
