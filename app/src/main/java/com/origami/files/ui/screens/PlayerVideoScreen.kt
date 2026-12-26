package com.origami.files.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.AlbumPalette
import com.origami.files.data.AlbumPaletteExtractor
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.ScrapedEpisodeInfo
import com.origami.files.data.ScrapedVideoMetadata
import com.origami.files.data.SortField
import com.origami.files.data.VideoCatalog
import com.origami.files.data.VideoLibraryGroup
import com.origami.files.data.VideoLibraryGrouper
import com.origami.files.data.VideoScrapeConfig
import com.origami.files.data.VideoTitleParser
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
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ═══════════════════════════════════════════════════════════════════════════════
//  2. Origami Player — Video Library Screen (Poster Wall / Folders / All Videos)
// ═══════════════════════════════════════════════════════════════════════════════

private enum class VideoViewMode {
    LIBRARY,
    FOLDERS,
    ALL,
}

internal data class VideoFolderBucket(
    val key: String,
    val name: String,
    val parentPathHint: String,
    val coverItem: FileItem,
    val videos: List<FileItem>,
    val totalBytes: Long,
)

internal fun groupVideosByFolder(
    videos: List<FileItem>,
    fallbackName: String = "Videos",
): List<VideoFolderBucket> {
    if (videos.isEmpty()) return emptyList()
    val grouped = linkedMapOf<String, MutableList<FileItem>>()
    for (video in videos) {
        val key = if (video.isRemoteSmb) {
            val parentRel = video.smbRelativePath.orEmpty().substringBeforeLast('/', "")
            "r:${video.remoteProtocol?.name.orEmpty()}:${video.smbConnectionId.orEmpty()}:$parentRel"
        } else {
            "l:${File(video.path).parent.orEmpty()}"
        }
        grouped.getOrPut(key) { mutableListOf() }.add(video)
    }
    return grouped.map { (key, groupVideos) ->
        val first = groupVideos.first()
        val folderName = parentFolderDisplayName(first) ?: fallbackName
        val hint = if (first.isRemoteSmb) {
            val rel = first.smbRelativePath.orEmpty().substringBeforeLast('/', "")
            val parentOfFolder = rel.substringBeforeLast('/', "")
            parentOfFolder.ifBlank { first.remoteProtocol?.label.orEmpty() }
        } else {
            File(first.path).parentFile?.parentFile?.name.orEmpty()
        }
        val sorted = FileSorter.sort(
            groupVideos,
            SortField.NAME,
            ascending = true,
            smartNumericSort = true,
        ).items
        VideoFolderBucket(
            key = key,
            name = folderName,
            parentPathHint = hint,
            coverItem = sorted.first(),
            videos = sorted,
            totalBytes = sorted.sumOf { it.sizeBytes.coerceAtLeast(0L) },
        )
    }.sortedWith(Comparator { a, b -> FileSorter.naturalCompare(a.name, b.name) })
}

private sealed interface VideoDetailTarget {
    val contentKey: String

    data class MediaGroup(val group: VideoLibraryGroup) : VideoDetailTarget {
        override val contentKey: String = "grp_${group.key}"
    }

    data class Folder(val bucket: VideoFolderBucket) : VideoDetailTarget {
        override val contentKey: String = "fld_${bucket.key}"
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PlayerVideoScreen(
    browse: PlayerBrowseState,
    scanProgress: PlayerScanProgress,
    mediaFolders: List<MediaLibraryFolder>,
    modifier: Modifier = Modifier,
    catalog: VideoCatalog = VideoCatalog.EMPTY,
    metadataState: VideoMetadataUiState = VideoMetadataUiState(),
    scrapeConfig: VideoScrapeConfig = VideoScrapeConfig(),
    offlineServerIds: Set<String> = emptySet(),
    isOverlayActive: Boolean = false,
    initialOpenGroupKey: String? = null,
    onConsumeInitialOpenGroupKey: () -> Unit = {},
    onSelectSource: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onScanAll: () -> Unit,
    onCancelScan: () -> Unit,
    onScrapeAll: () -> Unit = {},
    onCancelScrape: () -> Unit = {},
    onScrapeGroup: (VideoLibraryGroup) -> Unit = {},
    onOpenManualMatch: (VideoLibraryGroup) -> Unit = {},
    onOpenScrapeSettings: () -> Unit = {},
    onOpenFolderPicker: () -> Unit,
    onPlayVideo: (FileItem) -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val sideMargin = if (spacing.viewMode.isDesktop) AppSpace.space20 else spacing.mobileSideMargin
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var viewMode by rememberSaveable { mutableStateOf(VideoViewMode.LIBRARY) }
    var selectedGroupKey by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedFolderKey by rememberSaveable { mutableStateOf<String?>(null) }

    val fallbackFolderName = stringResource(R.string.nav_videos)

    LaunchedEffect(initialOpenGroupKey) {
        if (!initialOpenGroupKey.isNullOrBlank()) {
            viewMode = VideoViewMode.LIBRARY
            selectedFolderKey = null
            selectedGroupKey = initialOpenGroupKey
            onConsumeInitialOpenGroupKey()
        }
    }

    val videoFolders = remember(mediaFolders) { mediaFolders.filter { it.matchesVideo() } }
    val hasLocalVideoFolder = remember(videoFolders) { videoFolders.any { !it.isRemote } }

    val allSourceGroups by produceState(
        initialValue = if (browse.selectedSourceKey == PlayerBrowseState.SOURCE_ALL) catalog.groups else emptyList(),
        catalog, browse.visibleItems,
    ) {
        value = withContext(Dispatchers.Default) { catalog.groupsFor(browse.visibleItems) }
    }

    val query = browse.searchQuery.trim()
    val libraryGroups = remember(allSourceGroups, metadataState.metadataByKey, query) {
        if (query.isEmpty()) allSourceGroups
        else allSourceGroups.filter { group ->
            val meta = metadataState.metadataByKey[group.key]
            group.displayName.contains(query, ignoreCase = true) ||
                group.videos.any { it.name.contains(query, ignoreCase = true) } ||
                meta?.title?.contains(query, ignoreCase = true) == true ||
                meta?.originalTitle?.contains(query, ignoreCase = true) == true ||
                meta?.genres?.any { it.contains(query, ignoreCase = true) } == true ||
                meta?.cast?.any { it.contains(query, ignoreCase = true) } == true
        }
    }

    val videos = remember(browse.visibleItems, catalog, metadataState.metadataByKey, query) {
        if (query.isEmpty()) browse.visibleItems
        else browse.visibleItems.filter { item ->
            val meta = catalog.byPath[item.path]?.let { metadataState.metadataByKey[it.key] }
            item.name.contains(query, ignoreCase = true) ||
                parentFolderDisplayName(item)?.contains(query, ignoreCase = true) == true ||
                meta?.title?.contains(query, ignoreCase = true) == true ||
                meta?.originalTitle?.contains(query, ignoreCase = true) == true
        }
    }
    val folderBuckets by produceState<List<VideoFolderBucket>>(
        emptyList(), videos, fallbackFolderName, viewMode,
    ) {
        value = if (viewMode == VideoViewMode.FOLDERS) withContext(Dispatchers.Default) {
            groupVideosByFolder(videos, fallbackName = fallbackFolderName)
        } else emptyList()
    }

    val activeDetail: VideoDetailTarget? = remember(selectedGroupKey, selectedFolderKey, allSourceGroups, folderBuckets) {
        when {
            selectedGroupKey != null -> allSourceGroups.firstOrNull { it.key == selectedGroupKey }?.let(VideoDetailTarget::MediaGroup)
            selectedFolderKey != null -> folderBuckets.firstOrNull { it.key == selectedFolderKey }?.let(VideoDetailTarget::Folder)
            else -> null
        }
    }

    BackHandler(enabled = !isOverlayActive && activeDetail != null) {
        selectedGroupKey = null
        selectedFolderKey = null
    }

    val contentPadding = PaddingValues(
        start = sideMargin,
        end = sideMargin,
        top = AppSpace.space8,
        bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance,
    )
    val posterColumns = if (spacing.viewMode.isDesktop) 5 else 3

    SharedTransitionLayout(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
    ) {
        AnimatedContent(
            targetState = activeDetail,
            contentKey = { it?.contentKey ?: "__video_root__" },
            transitionSpec = {
                if (targetState != null && initialState == null) {
                    (fadeIn(tween(260, easing = AppEasing.emphasizedDecelerate)) +
                        scaleIn(AppSprings.openContainer(), initialScale = 0.96f)) togetherWith
                        (fadeOut(tween(170, easing = AppEasing.standardAccelerate)) +
                            scaleOut(tween(180), targetScale = 0.97f))
                } else {
                    (fadeIn(tween(220, easing = AppEasing.emphasizedDecelerate)) +
                        scaleIn(AppSprings.pageTransition(), initialScale = 0.97f)) togetherWith
                        (fadeOut(tween(160, easing = AppEasing.standardAccelerate)) +
                            scaleOut(tween(160), targetScale = 0.96f))
                }
            },
            label = "videoDetailExpand",
        ) { detailTarget ->
            val expandVisibilityScope = this@AnimatedContent
            when (detailTarget) {
                is VideoDetailTarget.MediaGroup -> {
                    val group = detailTarget.group
                    val meta = metadataState.metadataByKey[group.key]
                    VideoMediaDetailView(
                        group = group,
                        metadata = meta,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = expandVisibilityScope,
                        contentPadding = contentPadding,
                        onBack = { selectedGroupKey = null },
                        onPlayVideo = onPlayVideo,
                        onManualMatch = { onOpenManualMatch(group) },
                    )
                }

                is VideoDetailTarget.Folder -> {
                    val folderBucket = detailTarget.bucket
                    val matchedSeries = allSourceGroups.firstOrNull {
                        it.key == catalog.byPath[folderBucket.coverItem.path]?.key && it.isSeries
                    }
                    if (matchedSeries != null) {
                        VideoMediaDetailView(
                            group = matchedSeries,
                            metadata = metadataState.metadataByKey[matchedSeries.key],
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = expandVisibilityScope,
                            contentPadding = contentPadding,
                            onBack = { selectedFolderKey = null },
                            onPlayVideo = onPlayVideo,
                            onManualMatch = { onOpenManualMatch(matchedSeries) },
                        )
                    } else {
                        VideoFolderDetailView(
                            folderBucket = folderBucket,
                            metadataByKey = metadataState.metadataByKey,
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = expandVisibilityScope,
                            contentPadding = contentPadding,
                            onBack = { selectedFolderKey = null },
                            onPlayVideo = onPlayVideo,
                        )
                    }
                }

                null -> {
                    val posterRows = remember(libraryGroups, posterColumns) {
                        libraryGroups.chunked(posterColumns)
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = contentPadding,
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                    ) {
                        // Header
                        item(key = "vid_header") {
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
                                        text = stringResource(R.string.nav_videos),
                                        style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurface,
                                    )
                                    Text(
                                        text = when (viewMode) {
                                            VideoViewMode.LIBRARY -> stringResource(R.string.video_library_items_count, libraryGroups.size)
                                            VideoViewMode.FOLDERS -> stringResource(R.string.player_video_folders_count, folderBuckets.size)
                                            VideoViewMode.ALL -> stringResource(R.string.player_videos_count, videos.size)
                                        },
                                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                                    var showMoreMenu by remember { mutableStateOf(false) }
                                    GlassCircleButton(
                                        icon = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                                        contentDescription = stringResource(R.string.common_search),
                                        active = searchOpen,
                                        onClick = {
                                            searchOpen = !searchOpen
                                            if (!searchOpen) onSearchQueryChange("")
                                        },
                                    )
                                    Box {
                                        GlassCircleButton(
                                            icon = Icons.Rounded.MoreHoriz,
                                            contentDescription = stringResource(R.string.common_more),
                                            active = metadataState.isScraping || scanProgress.isScanning,
                                            onClick = { showMoreMenu = true },
                                        )
                                        DropdownMenu(
                                            expanded = showMoreMenu,
                                            onDismissRequest = { showMoreMenu = false },
                                            shape = AppShapes.Xl,
                                        ) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        stringResource(
                                                            if (metadataState.isScraping) R.string.player_stop_scan
                                                            else R.string.video_scrape_btn,
                                                        ),
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        if (metadataState.isScraping) Icons.Rounded.Stop else Icons.Rounded.AutoAwesome,
                                                        null,
                                                    )
                                                },
                                                onClick = {
                                                    showMoreMenu = false
                                                    if (metadataState.isScraping) onCancelScrape() else onScrapeAll()
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.video_scrape_settings_title)) },
                                                leadingIcon = { Icon(Icons.Rounded.Tune, null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    onOpenScrapeSettings()
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        stringResource(
                                                            if (scanProgress.isScanning) R.string.player_stop_scan
                                                            else R.string.player_scan_now,
                                                        ),
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        if (scanProgress.isScanning) Icons.Rounded.Stop else Icons.Rounded.Refresh,
                                                        null,
                                                    )
                                                },
                                                onClick = {
                                                    showMoreMenu = false
                                                    if (scanProgress.isScanning) onCancelScan() else onScanAll()
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Expandable search field
                        item(key = "vid_search") {
                            AnimatedVisibility(
                                visible = searchOpen,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut(),
                            ) {
                                PlayerSearchField(
                                    query = browse.searchQuery,
                                    placeholder = stringResource(R.string.player_search_videos),
                                    onQueryChange = onSearchQueryChange,
                                )
                            }
                        }

                        // Scan progress banner
                        if (scanProgress.isScanning) {
                            item(key = "vid_scan_banner") {
                                ScanProgressBanner(progress = scanProgress, onCancel = onCancelScan)
                            }
                        }

                        // Live metadata scrape progress banner
                        if (metadataState.isScraping) {
                            item(key = "vid_scrape_banner") {
                                VideoScrapeProgressBanner(
                                    currentTitle = metadataState.currentTitle,
                                    done = metadataState.scrapedDone,
                                    total = metadataState.scrapedTotal,
                                    onCancel = onCancelScrape,
                                )
                            }
                        }

                        // Gentle one-tap TMDB configuration prompt when videos exist & TMDB key is still empty
                        if (viewMode == VideoViewMode.LIBRARY && videos.isNotEmpty() && scrapeConfig.enabled && !scrapeConfig.hasTmdbKey) {
                            item(key = "vid_tmdb_hint") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(AppShapes.Lg)
                                        .background(scheme.primaryContainer.copy(alpha = 0.42f))
                                        .clickable(onClick = onOpenScrapeSettings)
                                        .padding(horizontal = AppSpace.space14, vertical = AppSpace.space10),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Key,
                                        contentDescription = null,
                                        tint = scheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.video_scrape_setup_banner),
                                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 2,
                                    )
                                    Text(
                                        text = stringResource(R.string.video_match_configure_tmdb),
                                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = scheme.primary,
                                    )
                                }
                            }
                        }

                        // View mode selector: Poster Library / Folders / All Videos
                        item(key = "vid_view_modes") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(AppShapes.Full)
                                    .background(currentSurfaceColor(SurfaceLevel.CARD))
                                    .padding(AppSpace.space4),
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                            ) {
                                MusicViewModeChip(
                                    label = stringResource(R.string.video_view_posters),
                                    icon = Icons.Rounded.GridView,
                                    selected = viewMode == VideoViewMode.LIBRARY,
                                    onClick = {
                                        viewMode = VideoViewMode.LIBRARY
                                        selectedGroupKey = null
                                        selectedFolderKey = null
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                MusicViewModeChip(
                                    label = stringResource(R.string.player_view_albums),
                                    icon = Icons.Rounded.Folder,
                                    selected = viewMode == VideoViewMode.FOLDERS,
                                    onClick = {
                                        viewMode = VideoViewMode.FOLDERS
                                        selectedGroupKey = null
                                        selectedFolderKey = null
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                MusicViewModeChip(
                                    label = stringResource(R.string.player_source_all),
                                    icon = Icons.Rounded.Movie,
                                    selected = viewMode == VideoViewMode.ALL,
                                    onClick = {
                                        viewMode = VideoViewMode.ALL
                                        selectedGroupKey = null
                                        selectedFolderKey = null
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        // Source filter chips (whitelist folders)
                        item(key = "vid_sources") {
                            MediaSourceChipRow(
                                selectedKey = browse.selectedSourceKey,
                                showLocalChip = hasLocalVideoFolder,
                                localLabel = stringResource(R.string.player_source_local_videos),
                                folders = videoFolders.filterNot { it.isRemote && it.connectionId in offlineServerIds },
                                onSelectSource = {
                                    selectedGroupKey = null
                                    selectedFolderKey = null
                                    onSelectSource(it)
                                },
                                onAddFolder = onOpenFolderPicker,
                            )
                        }

                        if ((if (viewMode == VideoViewMode.LIBRARY) libraryGroups.isEmpty() else videos.isEmpty()) && !scanProgress.isScanning) {
                            item(key = "vid_empty") {
                                EmptyStateView(
                                    icon = Icons.Rounded.Movie,
                                    title = stringResource(R.string.player_empty_videos_title),
                                    description = stringResource(R.string.player_empty_videos_whitelist_desc),
                                    actionLabel = stringResource(R.string.player_add_folder),
                                    onAction = onOpenFolderPicker,
                                )
                            }
                        } else if (viewMode == VideoViewMode.LIBRARY) {
                            val hasMixedSources = libraryGroups.map { g ->
                                val item = g.coverItem
                                if (item.isRemoteSmb) "r:${item.remoteProtocol?.name}:${item.smbConnectionId}" else "local"
                            }.toSet().size > 1
                            items(
                                items = posterRows,
                                key = { row -> "prow_${row.first().key}" },
                            ) { rowGroups ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                                ) {
                                    rowGroups.forEach { group ->
                                        VideoPosterWallCard(
                                            group = group,
                                            metadata = metadataState.metadataByKey[group.key],
                                            showSourceBadge = hasMixedSources,
                                            sharedTransitionScope = this@SharedTransitionLayout,
                                            animatedVisibilityScope = expandVisibilityScope,
                                            onClick = { selectedGroupKey = group.key },
                                            onLongClick = { onOpenManualMatch(group) },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    repeat(posterColumns - rowGroups.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        } else if (viewMode == VideoViewMode.FOLDERS) {
                            items(folderBuckets, key = { "vfolder_${it.key}" }) { bucket ->
                                val seriesMeta = catalog.byPath[bucket.coverItem.path]
                                    ?.takeIf { it.isSeries }?.let { metadataState.metadataByKey[it.key] }
                                VideoFolderCard(
                                    bucket = bucket,
                                    metadata = seriesMeta,
                                    sharedTransitionScope = this@SharedTransitionLayout,
                                    animatedVisibilityScope = expandVisibilityScope,
                                    onClick = { selectedFolderKey = bucket.key },
                                    onPlay = { onPlayVideo(bucket.videos.first()) },
                                )
                            }
                        } else {
                            items(videos, key = { "v_${it.path}" }) { video ->
                                val directMeta = catalog.byPath[video.path]?.let { metadataState.metadataByKey[it.key] }
                                VideoListCard(
                                    item = video,
                                    metadata = directMeta,
                                    onClick = { onPlayVideo(video) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Poster Wall Card (2:3 vertical movie/series poster)
// ═══════════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalFoundationApi::class)
@Composable
private fun VideoPosterWallCard(
    group: VideoLibraryGroup,
    metadata: ScrapedVideoMetadata?,
    showSourceBadge: Boolean,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val displayTitle = metadata?.title?.takeIf { it.isNotBlank() } ?: group.displayName
    val subtitle = remember(group, metadata) {
        buildList {
            (metadata?.year ?: group.query.year)?.let { add(it.toString()) }
            metadata?.genres?.firstOrNull()?.let { add(it) }
                ?: group.coverItem.extension.uppercase().takeIf { it.isNotBlank() }?.let { add(it) }
        }.joinToString(" · ")
    }

    with(sharedTransitionScope) {
        Column(
            modifier = modifier
                .clip(AppShapes.Md)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .sharedElement(
                        sharedContentState = rememberSharedContentState(key = "vposter_${group.key}"),
                        animatedVisibilityScope = animatedVisibilityScope,
                        boundsTransform = { _, _ -> spring(dampingRatio = 0.84f, stiffness = 360f) },
                    )
                    .origamiShadow(AppShapes.Md, ShadowLevel.E1, isDark)
                    .clip(AppShapes.Md),
            ) {
                VideoArtworkImage(
                    artworkRef = metadata?.posterRef,
                    contentDescription = displayTitle,
                    shape = AppShapes.Md,
                    maxDimensionPx = 420,
                    fallbackItem = group.coverItem,
                    modifier = Modifier.fillMaxSize(),
                )

                // Subtle bottom readability vignette
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.56f)),
                            ),
                        ),
                )

                // Top-left protocol pill (shown only when media library mixes multiple sources)
                if (showSourceBadge) {
                    group.coverItem.remoteProtocol?.let { proto ->
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(AppSpace.space5)
                                .background(Color.Black.copy(alpha = 0.58f), AppShapes.Full)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = proto.label,
                                style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = Color.White,
                            )
                        }
                    }
                }

                // Top-right star rating badge
                metadata?.rating?.let { rating ->
                    VideoRatingBadge(
                        rating = rating,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(AppSpace.space5),
                    )
                }

                // Bottom-right episode count pill for TV/Anime series
                if (group.isSeries && group.videos.size > 1) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(AppSpace.space5)
                            .background(Color.Black.copy(alpha = 0.66f), AppShapes.Full)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.video_episodes_badge, group.videos.size),
                            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(start = 3.dp, end = 3.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = displayTitle,
                    style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.sharedBounds(
                        sharedContentState = rememberSharedContentState(key = "vgtitle_${group.key}"),
                        animatedVisibilityScope = animatedVisibilityScope,
                        boundsTransform = { _, _ -> spring(dampingRatio = 0.86f, stiffness = 360f) },
                    ),
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Cinematic Scraped Movie / Series Detail Screen
// ═══════════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalLayoutApi::class)
@Composable
private fun VideoMediaDetailView(
    group: VideoLibraryGroup,
    metadata: ScrapedVideoMetadata?,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onPlayVideo: (FileItem) -> Unit,
    onManualMatch: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val detailListState = remember(group.key) { LazyListState() }
    var overviewExpanded by remember(group.key) { mutableStateOf(false) }
    var selectedSeason by remember(group.key) { mutableStateOf<Int?>(null) }
    var extractedPalette by remember(group.key, metadata?.posterRef) { mutableStateOf<AlbumPalette?>(null) }

    val displayTitle = metadata?.title?.takeIf { it.isNotBlank() } ?: group.displayName
    val filteredVideos = remember(group.videos, selectedSeason) {
        val s = selectedSeason ?: return@remember group.videos
        group.videos.filter { video ->
            val ep = VideoTitleParser.extractEpisodeForVideo(
                video.name,
                VideoLibraryGrouper.parentFolderNameOf(video),
            )
            (ep?.season ?: VideoTitleParser.extractSeasonFromFolderName(VideoLibraryGrouper.parentFolderNameOf(video)) ?: 1) == s
        }
    }

    val heroTintPrimary = extractedPalette?.let { Color(it.glowPrimaryArgb) } ?: scheme.primaryContainer
    val heroTintSecondary = extractedPalette?.let { Color(it.glowSecondaryArgb) } ?: scheme.secondaryContainer
    val cardSurface = currentSurfaceColor(SurfaceLevel.CARD)

    with(sharedTransitionScope) {
        LazyColumn(
            state = detailListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            item(key = "vdetail_hero") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = AppSpace.space8),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                ) {
                    // Top navigation bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                    ) {
                        GlassCircleButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                            onClick = onBack,
                        )
                        Text(
                            text = stringResource(if (group.isSeries) R.string.video_type_tv else R.string.video_type_movie),
                            style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }

                    // Hero Backdrop + Poster Card
                    DashboardCard(
                        padding = PaddingValues(0.dp),
                        clipContent = true,
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            // Backdrop image layer
                            val backdropRef = metadata?.backdropRef ?: metadata?.posterRef
                            if (!backdropRef.isNullOrBlank()) {
                                VideoArtworkImage(
                                    artworkRef = backdropRef,
                                    contentDescription = null,
                                    shape = AppShapes.Xl,
                                    maxDimensionPx = 960,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(210.dp),
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(210.dp)
                                        .background(
                                            Brush.verticalGradient(
                                                colors = listOf(
                                                    heroTintPrimary.copy(alpha = if (isDark) 0.25f else 0.16f),
                                                    cardSurface.copy(alpha = if (isDark) 0.78f else 0.80f),
                                                    cardSurface,
                                                ),
                                            ),
                                        ),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(210.dp)
                                        .background(
                                            Brush.linearGradient(
                                                colors = listOf(
                                                    heroTintPrimary.copy(alpha = if (isDark) 0.40f else 0.44f),
                                                    heroTintSecondary.copy(alpha = if (isDark) 0.22f else 0.24f),
                                                    cardSurface,
                                                ),
                                            ),
                                        ),
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(AppSpace.space16),
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space14),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space14),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    // 2:3 Poster inset
                                    Box(
                                        modifier = Modifier
                                            .width(104.dp)
                                            .aspectRatio(2f / 3f)
                                            .sharedElement(
                                                sharedContentState = rememberSharedContentState(key = "vposter_${group.key}"),
                                                animatedVisibilityScope = animatedVisibilityScope,
                                                boundsTransform = { _, _ -> spring(dampingRatio = 0.84f, stiffness = 360f) },
                                            )
                                            .origamiShadow(AppShapes.Md, ShadowLevel.E2, isDark)
                                            .clip(AppShapes.Md),
                                    ) {
                                        VideoArtworkImage(
                                            artworkRef = metadata?.posterRef,
                                            contentDescription = displayTitle,
                                            shape = AppShapes.Md,
                                            maxDimensionPx = 480,
                                            fallbackItem = group.coverItem,
                                            onBitmapLoaded = { bmp: Bitmap ->
                                                if (extractedPalette == null) {
                                                    extractedPalette = runCatching {
                                                        AlbumPaletteExtractor.fromBitmap(bmp)
                                                    }.getOrNull()
                                                }
                                            },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                    ) {
                                        Text(
                                            text = displayTitle,
                                            style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                            color = scheme.onSurface,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.sharedBounds(
                                                sharedContentState = rememberSharedContentState(key = "vgtitle_${group.key}"),
                                                animatedVisibilityScope = animatedVisibilityScope,
                                                boundsTransform = { _, _ -> spring(dampingRatio = 0.86f, stiffness = 360f) },
                                            ),
                                        )
                                        if (metadata != null && metadata.originalTitle.isNotBlank()) {
                                            Text(
                                                text = metadata.originalTitle,
                                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily).copy(fontStyle = FontStyle.Italic),
                                                color = scheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }

                                        // Rating + Provider + Year + Runtime pills
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                        ) {
                                            metadata?.rating?.let { r -> VideoRatingBadge(rating = r) }
                                            metadata?.provider?.let { p -> VideoProviderBadge(provider = p) }
                                        }

                                        val metaLine = buildList {
                                            (metadata?.year ?: group.query.year)?.let { add(it.toString()) }
                                            metadata?.runtimeMinutes?.let { add(stringResource(R.string.video_runtime_min, it)) }
                                            if (group.isSeries) {
                                                add(stringResource(R.string.video_episodes_badge, group.videos.size))
                                            }
                                            if (group.totalBytes > 0L) add(FileFormatters.formatBytes(group.totalBytes))
                                            group.coverItem.remoteProtocol?.let { add(it.label) }
                                        }.joinToString(" · ")
                                        if (metaLine.isNotBlank()) {
                                            Text(
                                                text = metaLine,
                                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                                color = scheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }

                                        if (metadata != null && metadata.genres.isNotEmpty()) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space5),
                                                verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
                                            ) {
                                                metadata.genres.take(4).forEach { genre ->
                                                    MediaSourceTag(label = genre)
                                                }
                                            }
                                        }
                                    }
                                }

                                // Primary Action Bar
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                ) {
                                    Button(
                                        onClick = { onPlayVideo(filteredVideos.firstOrNull() ?: group.videos.first()) },
                                        shape = AppShapes.Full,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(AppSpace.space4))
                                        Text(
                                            text = stringResource(if (group.isSeries) R.string.player_play_all else R.string.video_play_now),
                                            maxLines = 1,
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = onManualMatch,
                                        shape = AppShapes.Full,
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.ManageSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(AppSpace.space4))
                                        Text(stringResource(R.string.video_scrape_rematch), maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Synopsis & Cast Card
            if (metadata != null && (metadata.overview.isNotBlank() || metadata.cast.isNotEmpty())) {
                item(key = "vdetail_overview") {
                    DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                            if (metadata.overview.isNotBlank()) {
                                Text(
                                    text = stringResource(R.string.video_synopsis_title),
                                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                )
                                Text(
                                    text = metadata.overview,
                                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = if (overviewExpanded) Int.MAX_VALUE else 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable { overviewExpanded = !overviewExpanded },
                                )
                                if (metadata.overview.length > 120) {
                                    Text(
                                        text = stringResource(if (overviewExpanded) R.string.video_collapse_less else R.string.video_expand_more),
                                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = scheme.primary,
                                        modifier = Modifier.clickable { overviewExpanded = !overviewExpanded },
                                    )
                                }
                            }
                            if (metadata.cast.isNotEmpty()) {
                                Text(
                                    text = stringResource(R.string.video_cast_title),
                                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                ) {
                                    metadata.cast.forEach { actor ->
                                        Box(
                                            modifier = Modifier
                                                .clip(AppShapes.Full)
                                                .background(currentSurfaceColor(SurfaceLevel.PAGE))
                                                .border(AppSizes.hairline, scheme.outlineVariant.copy(alpha = 0.6f), AppShapes.Full)
                                                .padding(horizontal = AppSpace.space10, vertical = AppSpace.space5),
                                        ) {
                                            Text(
                                                text = actor,
                                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                                color = scheme.onSurface,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Multi-Season Filter Chips
            if (group.isSeries && group.seasons.size > 1) {
                item(key = "vdetail_seasons") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        SelectablePillChip(
                            label = stringResource(R.string.player_source_all),
                            selected = selectedSeason == null,
                            onClick = { selectedSeason = null },
                        )
                        group.seasons.forEach { s ->
                            val label = if (s == 0) {
                                stringResource(R.string.video_season_specials)
                            } else {
                                stringResource(R.string.video_season_label, s)
                            }
                            SelectablePillChip(
                                label = label,
                                selected = selectedSeason == s,
                                onClick = { selectedSeason = s },
                            )
                        }
                    }
                }
            }

            // Section Title
            item(key = "vdetail_ep_header") {
                Text(
                    text = if (group.isSeries) {
                        stringResource(R.string.video_episodes_section, filteredVideos.size)
                    } else {
                        stringResource(R.string.video_file_section)
                    },
                    style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    modifier = Modifier.padding(top = AppSpace.space4, start = AppSpace.space4),
                )
            }

            // Episode / File Cards
            items(filteredVideos, key = { "vdep_${it.path}" }) { video ->
                val epKey = remember(video.path) {
                    VideoTitleParser.extractEpisodeForVideo(
                        video.name,
                        VideoLibraryGrouper.parentFolderNameOf(video),
                    )
                }
                val epInfo = remember(metadata, epKey) {
                    if (epKey != null) metadata?.episodeFor(epKey.season, epKey.episode) else null
                }
                ScrapedEpisodeCard(
                    item = video,
                    seasonNumber = epKey?.season,
                    episodeNumber = epKey?.episode,
                    showSeasonPrefix = group.seasons.size > 1,
                    episodeInfo = epInfo,
                    onClick = { onPlayVideo(video) },
                )
            }
        }
    }
}

@Composable
private fun ScrapedEpisodeCard(
    item: FileItem,
    seasonNumber: Int?,
    episodeNumber: Int?,
    showSeasonPrefix: Boolean,
    episodeInfo: ScrapedEpisodeInfo?,
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val epBadge = remember(seasonNumber, episodeNumber, showSeasonPrefix) {
        when {
            episodeNumber == null -> null
            showSeasonPrefix && seasonNumber != null -> "S%02dE%02d".format(seasonNumber, episodeNumber)
            else -> "E%02d".format(episodeNumber)
        }
    }
    val rawStem = item.name.substringBeforeLast('.').ifBlank { item.name }
    val title = episodeInfo?.title?.takeIf { it.isNotBlank() } ?: rawStem
    val metaLine = buildList {
        episodeInfo?.airDate?.takeIf { it.isNotBlank() }?.let { add(it) }
        episodeInfo?.runtimeMinutes?.let { add(stringResource(R.string.video_runtime_min, it)) }
        val ext = item.extension.uppercase()
        if (ext.isNotBlank()) add(ext)
        if (item.sizeBytes > 0L) add(FileFormatters.formatBytes(item.sizeBytes))
        item.remoteProtocol?.let { add(it.label) }
    }.joinToString(" · ")

    DashboardCard(
        padding = PaddingValues(AppSpace.space10),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(128.dp)
                    .aspectRatio(16f / 9f)
                    .clip(AppShapes.Sm),
            ) {
                VideoArtworkImage(
                    artworkRef = episodeInfo?.stillRef,
                    contentDescription = title,
                    shape = AppShapes.Sm,
                    maxDimensionPx = 360,
                    fallbackItem = item,
                    modifier = Modifier.fillMaxSize(),
                )
                epBadge?.let { badge ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(AppSpace.space4)
                            .background(Color.Black.copy(alpha = 0.68f), AppShapes.Full)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = badge,
                            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = Color.White,
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = title,
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (episodeInfo != null && episodeInfo.overview.isNotBlank()) {
                    Text(
                        text = episodeInfo.overview,
                        style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = metaLine,
                    style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Generic Folder Detail View (for non-series mixed folders like /Movies or /Download)
// ═══════════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun VideoFolderDetailView(
    folderBucket: VideoFolderBucket,
    metadataByKey: Map<String, ScrapedVideoMetadata>,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onPlayVideo: (FileItem) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val detailListState = remember(folderBucket.key) { LazyListState() }
    val heroGradient = Brush.linearGradient(
        colors = listOf(
            scheme.primaryContainer.copy(alpha = if (isDark) 0.40f else 0.48f),
            scheme.secondaryContainer.copy(alpha = if (isDark) 0.20f else 0.24f),
            currentSurfaceColor(SurfaceLevel.CARD),
        ),
    )

    with(sharedTransitionScope) {
        LazyColumn(
            state = detailListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            item(key = "vid_folder_detail_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = AppSpace.space8),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space14),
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
                        Text(
                            text = stringResource(R.string.player_view_albums),
                            style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }

                    DashboardCard(
                        padding = PaddingValues(0.dp),
                        clipContent = true,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(heroGradient)
                                .padding(AppSpace.space16),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space14),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space14),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(120.dp)
                                        .aspectRatio(16f / 9f)
                                        .sharedElement(
                                            sharedContentState = rememberSharedContentState(key = "vcover_${folderBucket.key}"),
                                            animatedVisibilityScope = animatedVisibilityScope,
                                            boundsTransform = { _, _ -> spring(dampingRatio = 0.84f, stiffness = 360f) },
                                        )
                                        .origamiShadow(AppShapes.Sm, ShadowLevel.E2, isDark)
                                        .clip(AppShapes.Sm),
                                ) {
                                    FileThumbnail(
                                        item = folderBucket.coverItem,
                                        size = null,
                                        shape = AppShapes.Sm,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
                                ) {
                                    Text(
                                        text = folderBucket.name,
                                        style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.sharedBounds(
                                            sharedContentState = rememberSharedContentState(key = "vtitle_${folderBucket.key}"),
                                            animatedVisibilityScope = animatedVisibilityScope,
                                            boundsTransform = { _, _ -> spring(dampingRatio = 0.86f, stiffness = 360f) },
                                        ),
                                    )
                                    Text(
                                        text = buildList {
                                            add(stringResource(R.string.player_videos_count, folderBucket.videos.size))
                                            if (folderBucket.totalBytes > 0L) add(FileFormatters.formatBytes(folderBucket.totalBytes))
                                            folderBucket.coverItem.remoteProtocol?.let { add(it.label) }
                                        }.joinToString(" · "),
                                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            Button(
                                onClick = { onPlayVideo(folderBucket.videos.first()) },
                                shape = AppShapes.Full,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(AppSpace.space4))
                                Text(stringResource(R.string.player_play_all))
                            }
                        }
                    }
                }
            }

            items(folderBucket.videos, key = { "vf_${it.path}" }) { video ->
                VideoListCard(
                    item = video,
                    metadata = metadataByKey["file:${video.path}"],
                    onClick = { onPlayVideo(video) },
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun VideoFolderCard(
    bucket: VideoFolderBucket,
    metadata: ScrapedVideoMetadata?,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onClick: () -> Unit,
    onPlay: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val displayTitle = metadata?.title?.takeIf { it.isNotBlank() } ?: bucket.name
    with(sharedTransitionScope) {
        DashboardCard(
            padding = PaddingValues(AppSpace.space10),
            onClick = onClick,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(120.dp)
                        .aspectRatio(16f / 9f)
                        .sharedElement(
                            sharedContentState = rememberSharedContentState(key = "vcover_${bucket.key}"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = { _, _ -> spring(dampingRatio = 0.84f, stiffness = 360f) },
                        )
                        .clip(AppShapes.Sm),
                ) {
                    VideoArtworkImage(
                        artworkRef = metadata?.backdropRef ?: metadata?.posterRef,
                        contentDescription = displayTitle,
                        shape = AppShapes.Sm,
                        maxDimensionPx = 360,
                        fallbackItem = bucket.coverItem,
                        modifier = Modifier.fillMaxSize(),
                    )
                    bucket.coverItem.remoteProtocol?.let { proto ->
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(AppSpace.space4)
                                .background(Color.Black.copy(alpha = 0.6f), AppShapes.Full)
                                .padding(horizontal = AppSpace.space5, vertical = 1.dp),
                        ) {
                            Text(
                                text = proto.label,
                                style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = Color.White,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(AppSpace.space4)
                            .background(Color.Black.copy(alpha = 0.62f), AppShapes.Full)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = bucket.videos.size.toString(),
                            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = Color.White,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
                ) {
                    Text(
                        text = displayTitle,
                        style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.sharedBounds(
                            sharedContentState = rememberSharedContentState(key = "vtitle_${bucket.key}"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = { _, _ -> spring(dampingRatio = 0.86f, stiffness = 360f) },
                        ),
                    )
                    Text(
                        text = buildList {
                            metadata?.year?.let { add(it.toString()) }
                            add(stringResource(R.string.player_videos_count, bucket.videos.size))
                            if (bucket.totalBytes > 0L) add(FileFormatters.formatBytes(bucket.totalBytes))
                            bucket.parentPathHint.takeIf { it.isNotBlank() && it != bucket.coverItem.remoteProtocol?.label }?.let { add(it) }
                        }.joinToString(" · "),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onPlay, modifier = Modifier.size(34.dp)) {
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

@Composable
private fun VideoListCard(
    item: FileItem,
    metadata: ScrapedVideoMetadata? = null,
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val epKey = remember(item.path) {
        VideoTitleParser.extractEpisodeForVideo(
            item.name,
            VideoLibraryGrouper.parentFolderNameOf(item),
        )
    }
    val epInfo = remember(metadata, epKey) {
        if (epKey != null) metadata?.episodeFor(epKey.season, epKey.episode) else null
    }
    val rawTitle = item.name.substringBeforeLast('.').ifBlank { item.name }
    val displayTitle = when {
        epInfo != null && epInfo.title.isNotBlank() && metadata != null ->
            "${metadata.title} · E%02d ${epInfo.title}".format(epInfo.episode)
        metadata != null && metadata.mediaType == com.origami.files.data.VideoMediaType.MOVIE ->
            metadata.title
        else -> rawTitle
    }
    val thumbRef = epInfo?.stillRef ?: metadata?.backdropRef ?: metadata?.posterRef

    DashboardCard(
        padding = PaddingValues(AppSpace.space10),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(132.dp)
                    .aspectRatio(16f / 9f)
                    .clip(AppShapes.Sm),
            ) {
                VideoArtworkImage(
                    artworkRef = thumbRef,
                    contentDescription = displayTitle,
                    shape = AppShapes.Sm,
                    maxDimensionPx = 360,
                    fallbackItem = item,
                    modifier = Modifier.fillMaxSize(),
                )
                item.remoteProtocol?.let { proto ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(AppSpace.space4)
                            .background(Color.Black.copy(alpha = 0.6f), AppShapes.Full)
                            .padding(horizontal = AppSpace.space5, vertical = 1.dp),
                    ) {
                        Text(
                            text = proto.label,
                            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = Color.White,
                        )
                    }
                }
                metadata?.rating?.let { r ->
                    VideoRatingBadge(
                        rating = r,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(AppSpace.space4),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
            ) {
                Text(
                    text = displayTitle,
                    style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildList {
                        metadata?.year?.let { add(it.toString()) }
                        add(buildMediaItemMetaWithFolder(item))
                    }.joinToString(" · "),
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
