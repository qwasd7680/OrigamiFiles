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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.runtime.key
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.AlbumPalette
import com.origami.files.data.AlbumPaletteExtractor
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.ScrapedVideoMetadata
import com.origami.files.data.SortField
import com.origami.files.data.VideoCatalog
import com.origami.files.data.VideoLibraryGroup
import com.origami.files.data.VideoLibraryGrouper
import com.origami.files.data.VideoMediaType
import com.origami.files.data.VideoScrapeConfig
import com.origami.files.data.VideoTitleParser
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.PlayerLibraryScreenShell
import com.origami.files.ui.components.Segment
import com.origami.files.ui.components.SegmentedPicker
import com.origami.files.ui.components.TagBadge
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

private enum class VideoViewMode { LIBRARY, FOLDERS, ALL }

internal data class VideoFolderBucket(
    val key: String,
    val name: String,
    val parentPathHint: String,
    val coverItem: FileItem,
    val videos: List<FileItem>,
    val totalBytes: Long,
)

internal fun groupVideosByFolder(videos: List<FileItem>, fallbackName: String = "Videos"): List<VideoFolderBucket> {
    if (videos.isEmpty()) return emptyList()
    val grouped = linkedMapOf<String, MutableList<FileItem>>()
    for (video in videos) {
        val key = if (video.isRemoteSmb) {
            val relParent = video.smbRelativePath.orEmpty().substringBeforeLast('/', "")
            "r:${video.remoteProtocol?.name.orEmpty()}:${video.smbConnectionId.orEmpty()}:$relParent"
        } else {
            "l:${File(video.path).parent.orEmpty()}"
        }
        grouped.getOrPut(key) { mutableListOf() }.add(video)
    }
    return grouped.map { (key, list) ->
        val first = list.first()
        val hint = if (first.isRemoteSmb) {
            first.smbRelativePath
                .orEmpty()
                .substringBeforeLast('/', "")
                .substringBeforeLast('/', "")
                .ifBlank { first.remoteProtocol?.label.orEmpty() }
        } else {
            File(first.path).parentFile?.parentFile?.name.orEmpty()
        }
        val sorted = FileSorter.sort(
            items = list,
            field = SortField.NAME,
            ascending = true,
            smartNumericSort = true,
        ).items
        VideoFolderBucket(
            key = key,
            name = parentFolderDisplayName(first) ?: fallbackName,
            parentPathHint = hint,
            coverItem = sorted.first(),
            videos = sorted,
            totalBytes = sorted.sumOf { it.sizeBytes.coerceAtLeast(0L) },
        )
    }.sortedWith { a, b -> FileSorter.naturalCompare(a.name, b.name) }
}

private sealed interface VideoDetailTarget {
    val contentKey: String
    data class MediaGroup(val group: VideoLibraryGroup) : VideoDetailTarget {
        override val contentKey = "grp_${group.key}"
    }
    data class Folder(val bucket: VideoFolderBucket) : VideoDetailTarget {
        override val contentKey = "fld_${bucket.key}"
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
    onSetScrapeExcluded: (String, Boolean) -> Unit = { _, _ -> },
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
        catalog,
        browse.visibleItems,
    ) {
        value = withContext(Dispatchers.Default) { catalog.groupsFor(browse.visibleItems) }
    }

    val query = browse.searchQuery.trim()
    val libraryGroups = remember(allSourceGroups, metadataState.metadataByKey, query) {
        if (query.isEmpty()) {
            allSourceGroups
        } else {
            allSourceGroups.filter { g ->
                val m = metadataState.metadataByKey[g.key]
                g.displayName.contains(query, ignoreCase = true) ||
                    g.videos.any { it.name.contains(query, ignoreCase = true) } ||
                    m?.title?.contains(query, ignoreCase = true) == true ||
                    m?.originalTitle?.contains(query, ignoreCase = true) == true ||
                    m?.genres?.any { it.contains(query, ignoreCase = true) } == true ||
                    m?.cast?.any { it.contains(query, ignoreCase = true) } == true
            }
        }
    }
    val videos = remember(browse.visibleItems, catalog, metadataState.metadataByKey, query) {
        if (query.isEmpty()) {
            browse.visibleItems
        } else {
            browse.visibleItems.filter { item ->
                val m = catalog.byPath[item.path]?.let { metadataState.metadataByKey[it.key] }
                item.name.contains(query, ignoreCase = true) ||
                    parentFolderDisplayName(item)?.contains(query, ignoreCase = true) == true ||
                    m?.title?.contains(query, ignoreCase = true) == true ||
                    m?.originalTitle?.contains(query, ignoreCase = true) == true
            }
        }
    }
    val folderBuckets by produceState<List<VideoFolderBucket>>(emptyList(), videos, fallbackFolderName, viewMode) {
        value = if (viewMode == VideoViewMode.FOLDERS) {
            withContext(Dispatchers.Default) { groupVideosByFolder(videos, fallbackFolderName) }
        } else {
            emptyList()
        }
    }
    val activeDetail: VideoDetailTarget? = remember(selectedGroupKey, selectedFolderKey, allSourceGroups, folderBuckets) {
        when {
            selectedGroupKey != null -> allSourceGroups
                .firstOrNull { it.key == selectedGroupKey }
                ?.let(VideoDetailTarget::MediaGroup)
            selectedFolderKey != null -> folderBuckets
                .firstOrNull { it.key == selectedFolderKey }
                ?.let(VideoDetailTarget::Folder)
            else -> null
        }
    }

    BackHandler(enabled = !isOverlayActive && activeDetail != null) {
        selectedGroupKey = null
        selectedFolderKey = null
    }

    val detailPadding = PaddingValues(
        start = sideMargin,
        end = sideMargin,
        top = AppSpace.space8,
        bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance,
    )
    val posterColumns = spacing.posterColumns

    val posterRows = remember(libraryGroups, posterColumns) { libraryGroups.chunked(posterColumns) }
    val hasMixedSources = remember(libraryGroups) {
        libraryGroups.map {
            if (it.coverItem.isRemoteSmb) {
                "r:${it.coverItem.remoteProtocol?.name}:${it.coverItem.smbConnectionId}"
            } else {
                "local"
            }
        }.toSet().size > 1
    }

    SharedTransitionLayout(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
    ) {
        AnimatedContent(
            targetState = activeDetail,
            contentKey = { it?.contentKey ?: "__video_root__" },
            transitionSpec = {
                val springSpec = if (targetState != null && initialState == null) {
                    AppSprings.openContainer<Float>()
                } else {
                    AppSprings.pageTransition<Float>()
                }
                (fadeIn(tween(240, easing = AppEasing.emphasizedDecelerate)) +
                    scaleIn(springSpec, initialScale = 0.96f)) togetherWith
                    (fadeOut(tween(165, easing = AppEasing.standardAccelerate)) +
                        scaleOut(tween(170), targetScale = 0.97f))
            },
            label = "videoDetailExpand",
        ) { detailTarget ->
            val scope = this@AnimatedContent
            when (detailTarget) {
                is VideoDetailTarget.MediaGroup -> VideoMediaDetailView(
                    group = detailTarget.group,
                    metadata = metadataState.metadataByKey[detailTarget.group.key],
                    sharedTransitionScope = this@SharedTransitionLayout,
                    animatedVisibilityScope = scope,
                    contentPadding = detailPadding,
                    onBack = { selectedGroupKey = null },
                    onPlayVideo = onPlayVideo,
                    scrapeExcluded = detailTarget.group.key in metadataState.excludedKeys,
                    onSetScrapeExcluded = { onSetScrapeExcluded(detailTarget.group.key, it) },
                    onManualMatch = { onOpenManualMatch(detailTarget.group) },
                )
                is VideoDetailTarget.Folder -> {
                    val bucket = detailTarget.bucket
                    val matched = allSourceGroups.firstOrNull {
                        it.key == catalog.byPath[bucket.coverItem.path]?.key && it.isSeries
                    }
                    if (matched != null) {
                        VideoMediaDetailView(
                            group = matched,
                            metadata = metadataState.metadataByKey[matched.key],
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = scope,
                            contentPadding = detailPadding,
                            onBack = { selectedFolderKey = null },
                            onPlayVideo = onPlayVideo,
                            scrapeExcluded = matched.key in metadataState.excludedKeys,
                            onSetScrapeExcluded = { onSetScrapeExcluded(matched.key, it) },
                            onManualMatch = { onOpenManualMatch(matched) },
                        )
                    } else {
                        VideoFolderDetailView(
                            folderBucket = bucket,
                            metadataByKey = metadataState.metadataByKey,
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = scope,
                            contentPadding = detailPadding,
                            onBack = { selectedFolderKey = null },
                            onPlayVideo = onPlayVideo,
                        )
                    }
                }
                null -> PlayerLibraryScreenShell(
                    title = stringResource(R.string.nav_videos),
                    subtitle = when (viewMode) {
                        VideoViewMode.LIBRARY -> countLabel(R.plurals.video_library_items_count, libraryGroups.size)
                        VideoViewMode.FOLDERS -> countLabel(R.plurals.player_video_folders_count, folderBuckets.size)
                        VideoViewMode.ALL -> countLabel(R.plurals.player_videos_count, videos.size)
                    },
                    listState = listState,
                    contentPadding = detailPadding,
                    headerActions = {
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
                                onClick = { showMoreMenu = true },
                                active = metadataState.isScraping || scanProgress.isScanning,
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
                                                if (metadataState.isScraping) {
                                                    R.string.player_stop_scan
                                                } else {
                                                    R.string.video_scrape_btn
                                                },
                                            ),
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (metadataState.isScraping) {
                                                Icons.Rounded.Stop
                                            } else {
                                                Icons.Rounded.AutoAwesome
                                            },
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        if (metadataState.isScraping) onCancelScrape() else onScrapeAll()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.video_scrape_settings_title)) },
                                    leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        onOpenScrapeSettings()
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(
                                                if (scanProgress.isScanning) {
                                                    R.string.player_stop_scan
                                                } else {
                                                    R.string.player_scan_now
                                                },
                                            ),
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (scanProgress.isScanning) {
                                                Icons.Rounded.Stop
                                            } else {
                                                Icons.Rounded.Refresh
                                            },
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        if (scanProgress.isScanning) onCancelScan() else onScanAll()
                                    },
                                )
                            }
                        }
                    },
                    topBanner = {
                        AnimatedVisibility(
                            visible = searchOpen,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut(),
                        ) {
                            PlayerSearchField(
                                query = browse.searchQuery,
                                onQueryChange = onSearchQueryChange,
                                placeholder = stringResource(R.string.player_search_videos),
                            )
                        }
                        if (scanProgress.isScanning) {
                            ScanProgressBanner(progress = scanProgress, onCancel = onCancelScan)
                        }
                        if (metadataState.isScraping) {
                            VideoScrapeProgressBanner(
                                currentTitle = metadataState.currentTitle,
                                done = metadataState.scrapedDone,
                                total = metadataState.scrapedTotal,
                                onCancel = onCancelScrape,
                            )
                        }
                        val showSetupBanner = viewMode == VideoViewMode.LIBRARY &&
                            videos.isNotEmpty() &&
                            scrapeConfig.enabled &&
                            !scrapeConfig.hasTmdbKey
                        if (showSetupBanner) {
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
                                    modifier = Modifier.size(AppSpace.space18),
                                )
                                Text(
                                    text = stringResource(R.string.video_scrape_setup_banner),
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = stringResource(R.string.video_match_configure_tmdb),
                                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.primary,
                                )
                            }
                        }
                    },
                    filterRow = {
                        SegmentedPicker(
                            options = listOf(
                                Segment(VideoViewMode.LIBRARY, stringResource(R.string.video_view_posters), Icons.Rounded.GridView),
                                Segment(VideoViewMode.FOLDERS, stringResource(R.string.player_view_albums), Icons.Rounded.Folder),
                                Segment(VideoViewMode.ALL, stringResource(R.string.player_source_all), Icons.Rounded.Movie),
                            ),
                            selected = viewMode,
                            onSelect = { mode ->
                                viewMode = mode
                                selectedGroupKey = null
                                selectedFolderKey = null
                            },
                        )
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
                    },
                ) {
                    val isEmpty = if (viewMode == VideoViewMode.LIBRARY) {
                        libraryGroups.isEmpty()
                    } else {
                        videos.isEmpty()
                    }
                    if (isEmpty && !scanProgress.isScanning) {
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
                        items(posterRows, key = { "prow_${it.first().key}" }) { rowGroups ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                            ) {
                                rowGroups.forEach { group ->
                                    key(group.key) {
                                        VideoPosterWallCard(
                                            group = group,
                                            metadata = metadataState.metadataByKey[group.key],
                                            showSourceBadge = hasMixedSources,
                                            sharedTransitionScope = this@SharedTransitionLayout,
                                            animatedVisibilityScope = scope,
                                            onClick = { selectedGroupKey = group.key },
                                            onLongClick = {
                                                if (group.key in metadataState.excludedKeys) {
                                                    selectedGroupKey = group.key
                                                } else {
                                                    onOpenManualMatch(group)
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                repeat(posterColumns - rowGroups.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    } else if (viewMode == VideoViewMode.FOLDERS) {
                        items(folderBuckets, key = { "vfolder_${it.key}" }) { bucket ->
                            val seriesMeta = catalog.byPath[bucket.coverItem.path]
                                ?.takeIf { it.isSeries }
                                ?.let { metadataState.metadataByKey[it.key] }
                            val displayTitle = seriesMeta?.title?.takeIf { it.isNotBlank() } ?: bucket.name
                            val meta = buildList {
                                seriesMeta?.year?.let { add(it.toString()) }
                                add(countLabel(R.plurals.player_videos_count, bucket.videos.size))
                                if (bucket.totalBytes > 0L) add(FileFormatters.formatBytes(bucket.totalBytes))
                                bucket.parentPathHint
                                    .takeIf { it.isNotBlank() && it != bucket.coverItem.remoteProtocol?.label }
                                    ?.let(::add)
                            }.joinToString(" · ")
                            with(this@SharedTransitionLayout) {
                                VideoHorizontalCard(
                                    title = displayTitle,
                                    metaLine = meta,
                                    artworkRef = seriesMeta?.backdropRef ?: seriesMeta?.posterRef,
                                    fallbackItem = bucket.coverItem,
                                    thumbWidth = 120.dp,
                                    topLeftBadge = bucket.coverItem.remoteProtocol?.label,
                                    bottomRightText = bucket.videos.size.toString(),
                                    onClick = { selectedFolderKey = bucket.key },
                                    onPlay = { onPlayVideo(bucket.videos.first()) },
                                    thumbModifier = Modifier.sharedElement(
                                        sharedContentState = rememberSharedContentState("vcover_${bucket.key}"),
                                        animatedVisibilityScope = scope,
                                        boundsTransform = { _, _ -> spring(0.84f, 360f) },
                                    ),
                                    titleModifier = Modifier.sharedBounds(
                                        sharedContentState = rememberSharedContentState("vtitle_${bucket.key}"),
                                        animatedVisibilityScope = scope,
                                        boundsTransform = { _, _ -> spring(0.86f, 360f) },
                                    ),
                                )
                            }
                        }
                    } else {
                        items(videos, key = { "v_${it.path}" }) { video ->
                            VideoListRow(
                                video = video,
                                metadata = catalog.byPath[video.path]?.let { metadataState.metadataByKey[it.key] },
                                onClick = { onPlayVideo(video) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoListRow(video: FileItem, metadata: ScrapedVideoMetadata?, onClick: () -> Unit) {
    val epKey = remember(video.path) {
        VideoTitleParser.extractEpisodeForVideo(video.name, VideoLibraryGrouper.parentFolderNameOf(video))
    }
    val epInfo = remember(metadata, epKey) {
        if (epKey != null) metadata?.episodeFor(epKey.season, epKey.episode) else null
    }
    val rawTitle = video.name.substringBeforeLast('.').ifBlank { video.name }
    val title = when {
        epInfo != null && epInfo.title.isNotBlank() && metadata != null ->
            "${metadata.title} · E%02d ${epInfo.title}".format(epInfo.episode)
        metadata != null && metadata.mediaType == VideoMediaType.MOVIE -> metadata.title
        else -> rawTitle
    }
    val meta = buildList {
        metadata?.year?.let { add(it.toString()) }
        add(buildMediaItemMetaWithFolder(video))
    }.joinToString(" · ")
    VideoHorizontalCard(
        title = title,
        metaLine = meta,
        artworkRef = epInfo?.stillRef ?: metadata?.backdropRef ?: metadata?.posterRef,
        fallbackItem = video,
        thumbWidth = 132.dp,
        topLeftBadge = video.remoteProtocol?.label,
        bottomRightRating = metadata?.rating,
        onClick = onClick,
    )
}

@Composable
private fun VideoHorizontalCard(
    title: String,
    metaLine: String,
    artworkRef: String?,
    fallbackItem: FileItem,
    thumbWidth: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    overview: String? = null,
    topLeftBadge: String? = null,
    bottomRightText: String? = null,
    bottomRightRating: Double? = null,
    onPlay: (() -> Unit)? = null,
    thumbModifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    DashboardCard(padding = PaddingValues(AppSpace.space10), onClick = onClick, modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = thumbModifier
                    .width(thumbWidth)
                    .aspectRatio(16f / 9f)
                    .clip(AppShapes.Sm),
            ) {
                VideoArtworkImage(
                    artworkRef = artworkRef,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    shape = AppShapes.Sm,
                    maxDimensionPx = 360,
                    fallbackItem = fallbackItem,
                )
                topLeftBadge?.let { badge ->
                    TagBadge(
                        text = badge,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(AppSpace.space4),
                        containerColor = Color.Black.copy(alpha = 0.62f),
                        contentColor = Color.White,
                    )
                }
                bottomRightRating?.let { rating ->
                    VideoRatingBadge(
                        rating = rating,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(AppSpace.space4),
                    )
                }
                if (bottomRightRating == null && !bottomRightText.isNullOrBlank()) {
                    TagBadge(
                        text = bottomRightText,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(AppSpace.space4),
                        containerColor = Color.Black.copy(alpha = 0.64f),
                        contentColor = Color.White,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
            ) {
                Text(
                    text = title,
                    style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = titleModifier,
                )
                if (!overview.isNullOrBlank()) {
                    Text(
                        text = overview,
                        style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = metaLine,
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onPlay != null) {
                IconButton(onClick = onPlay, modifier = Modifier.size(AppSpace.space34)) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.media_play),
                        tint = scheme.primary,
                        modifier = Modifier.size(AppSpace.space22),
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(AppSpace.space18),
                )
            }
        }
    }
}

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
            val detail = metadata?.genres?.firstOrNull()
                ?: group.coverItem.extension.uppercase().takeIf { it.isNotBlank() }
            detail?.let(::add)
        }.joinToString(" · ")
    }
    with(sharedTransitionScope) {
        Column(
            modifier = modifier
                .clip(AppShapes.Md)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .sharedElement(
                        sharedContentState = rememberSharedContentState("vposter_${group.key}"),
                        animatedVisibilityScope = animatedVisibilityScope,
                        boundsTransform = { _, _ -> spring(0.84f, 360f) },
                    )
                    .origamiShadow(AppShapes.Md, ShadowLevel.E1, isDark)
                    .clip(AppShapes.Md),
            ) {
                VideoArtworkImage(
                    artworkRef = metadata?.posterRef,
                    contentDescription = displayTitle,
                    modifier = Modifier.fillMaxSize(),
                    shape = AppShapes.Md,
                    maxDimensionPx = 420,
                    fallbackItem = group.coverItem,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.56f))),
                        ),
                )
                if (showSourceBadge) {
                    group.coverItem.remoteProtocol?.let { protocol ->
                        TagBadge(
                            text = protocol.label,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(AppSpace.space5),
                            containerColor = Color.Black.copy(alpha = 0.58f),
                            contentColor = Color.White,
                        )
                    }
                }
                metadata?.rating?.let { rating ->
                    VideoRatingBadge(
                        rating = rating,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(AppSpace.space5),
                    )
                }
                if (group.isSeries && group.videos.size > 1) {
                    TagBadge(
                        text = countLabel(R.plurals.video_episodes_badge, group.videos.size),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(AppSpace.space5),
                        containerColor = Color.Black.copy(alpha = 0.66f),
                        contentColor = Color.White,
                    )
                }
            }
            Column(
                modifier = Modifier.padding(start = AppSpace.space3, end = AppSpace.space3, bottom = AppSpace.space4),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
            ) {
                Text(
                    text = displayTitle,
                    style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.sharedBounds(
                        sharedContentState = rememberSharedContentState("vgtitle_${group.key}"),
                        animatedVisibilityScope = animatedVisibilityScope,
                        boundsTransform = { _, _ -> spring(0.86f, 360f) },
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
    scrapeExcluded: Boolean,
    onSetScrapeExcluded: (Boolean) -> Unit,
    onManualMatch: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val detailListState = remember(group.key) { LazyListState() }
    var overviewExpanded by remember(group.key) { mutableStateOf(false) }
    var selectedSeason by remember(group.key) { mutableStateOf<Int?>(null) }
    var paletteBitmap by remember(group.key, metadata?.posterRef) { mutableStateOf<Bitmap?>(null) }
    var extractedPalette by remember(group.key, metadata?.posterRef) { mutableStateOf<AlbumPalette?>(null) }
    // Extract album palette off the main thread.
    LaunchedEffect(paletteBitmap) {
        val bmp = paletteBitmap ?: return@LaunchedEffect
        extractedPalette = withContext(Dispatchers.Default) {
            runCatching { AlbumPaletteExtractor.fromBitmap(bmp) }.getOrNull()
        }
    }
    val displayTitle = metadata?.title?.takeIf { it.isNotBlank() } ?: group.displayName
    val filteredVideos = remember(group.videos, selectedSeason) {
        val s = selectedSeason ?: return@remember group.videos
        group.videos.filter { video ->
            val parent = VideoLibraryGrouper.parentFolderNameOf(video)
            val ep = VideoTitleParser.extractEpisodeForVideo(video.name, parent)
            (ep?.season ?: VideoTitleParser.extractSeasonFromFolderName(parent) ?: 1) == s
        }
    }
    val heroTintPrimary = extractedPalette?.let { Color(it.glowPrimaryArgb) } ?: scheme.primaryContainer
    val heroTintSecondary = extractedPalette?.let { Color(it.glowSecondaryArgb) } ?: scheme.secondaryContainer
    val cardSurface = currentSurfaceColor(SurfaceLevel.CARD)

    with(sharedTransitionScope) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = detailListState,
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
                            text = stringResource(
                                if (group.isSeries) R.string.video_type_tv else R.string.video_type_movie,
                            ),
                            style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        var showMenu by remember(group.key) { mutableStateOf(false) }
                        Box {
                            GlassCircleButton(
                                icon = Icons.Rounded.MoreHoriz,
                                contentDescription = stringResource(R.string.common_more),
                                onClick = { showMenu = true },
                                active = showMenu,
                            )
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false },
                                shape = AppShapes.Xl,
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(
                                                if (scrapeExcluded) R.string.video_scrape_resume
                                                else R.string.video_scrape_exclude,
                                            ),
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        onSetScrapeExcluded(!scrapeExcluded)
                                    },
                                )
                            }
                        }
                    }
                    DashboardCard(padding = PaddingValues(0.dp), clipContent = true) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            val backdropRef = metadata?.backdropRef ?: metadata?.posterRef
                            if (!backdropRef.isNullOrBlank()) {
                                VideoArtworkImage(
                                    artworkRef = backdropRef,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(210.dp),
                                    shape = AppShapes.Xl,
                                    maxDimensionPx = 960,
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(210.dp)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(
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
                                                listOf(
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
                                    Box(
                                        modifier = Modifier
                                            .width(104.dp)
                                            .aspectRatio(2f / 3f)
                                            .sharedElement(
                                                sharedContentState = rememberSharedContentState("vposter_${group.key}"),
                                                animatedVisibilityScope = animatedVisibilityScope,
                                                boundsTransform = { _, _ -> spring(0.84f, 360f) },
                                            )
                                            .origamiShadow(AppShapes.Md, ShadowLevel.E2, isDark)
                                            .clip(AppShapes.Md),
                                    ) {
                                        VideoArtworkImage(
                                            artworkRef = metadata?.posterRef,
                                            contentDescription = displayTitle,
                                            modifier = Modifier.fillMaxSize(),
                                            shape = AppShapes.Md,
                                            maxDimensionPx = 480,
                                            fallbackItem = group.coverItem,
                                            onBitmapLoaded = { if (paletteBitmap == null) paletteBitmap = it },
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                    ) {
                                        Text(
                                            text = displayTitle,
                                            style = AppText.TITLE3.style(
                                                emphasized = true,
                                                fontFamily = AppTheme.fontFamily,
                                            ),
                                            color = scheme.onSurface,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.sharedBounds(
                                                sharedContentState = rememberSharedContentState("vgtitle_${group.key}"),
                                                animatedVisibilityScope = animatedVisibilityScope,
                                                boundsTransform = { _, _ -> spring(0.86f, 360f) },
                                            ),
                                        )
                                        if (metadata != null && metadata.originalTitle.isNotBlank()) {
                                            Text(
                                                text = metadata.originalTitle,
                                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily)
                                                    .copy(fontStyle = FontStyle.Italic),
                                                color = scheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                        ) {
                                            metadata?.rating?.let { VideoRatingBadge(it) }
                                            metadata?.provider?.let { VideoProviderBadge(it) }
                                        }
                                        val metaLine = buildList {
                                            (metadata?.year ?: group.query.year)?.let { add(it.toString()) }
                                            metadata?.runtimeMinutes?.let {
                                                add(stringResource(R.string.video_runtime_min, it))
                                            }
                                            if (group.isSeries) {
                                                add(countLabel(R.plurals.video_episodes_badge, group.videos.size))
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
                                                    TagBadge(
                                                        text = genre,
                                                        containerColor = scheme.surfaceVariant.copy(alpha = 0.7f),
                                                        contentColor = scheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                ) {
                                    Button(
                                        onClick = { onPlayVideo(filteredVideos.firstOrNull() ?: group.videos.first()) },
                                        shape = AppShapes.Full,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(AppSpace.space18),
                                        )
                                        Spacer(Modifier.width(AppSpace.space4))
                                        Text(
                                            text = stringResource(
                                                if (group.isSeries) R.string.player_play_all else R.string.video_play_now,
                                            ),
                                            maxLines = 1,
                                        )
                                    }
                                    if (!scrapeExcluded) {
                                        FilledTonalButton(
                                            onClick = onManualMatch,
                                            shape = AppShapes.Full,
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.ManageSearch,
                                                contentDescription = null,
                                                modifier = Modifier.size(AppSpace.space18),
                                            )
                                            Spacer(Modifier.width(AppSpace.space4))
                                            Text(stringResource(R.string.video_scrape_rematch), maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (metadata != null && (metadata.overview.isNotBlank() || metadata.cast.isNotEmpty())) {
                item(key = "vdetail_overview") {
                    DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                            if (metadata.overview.isNotBlank()) {
                                Text(
                                    text = stringResource(R.string.video_synopsis_title),
                                    style = AppText.SUBHEADLINE.style(
                                        emphasized = true,
                                        fontFamily = AppTheme.fontFamily,
                                    ),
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
                                        text = stringResource(
                                            if (overviewExpanded) {
                                                R.string.video_collapse_less
                                            } else {
                                                R.string.video_expand_more
                                            },
                                        ),
                                        style = AppText.CAPTION1.style(
                                            emphasized = true,
                                            fontFamily = AppTheme.fontFamily,
                                        ),
                                        color = scheme.primary,
                                        modifier = Modifier.clickable { overviewExpanded = !overviewExpanded },
                                    )
                                }
                            }
                            if (metadata.cast.isNotEmpty()) {
                                Text(
                                    text = stringResource(R.string.video_cast_title),
                                    style = AppText.SUBHEADLINE.style(
                                        emphasized = true,
                                        fontFamily = AppTheme.fontFamily,
                                    ),
                                    color = scheme.onSurface,
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                                    itemsIndexed(
                                        items = metadata.cast,
                                        key = { i, actor -> "cast_${i}_$actor" },
                                    ) { _, actor ->
                                        TagBadge(
                                            text = actor,
                                            textStyle = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                            padding = PaddingValues(horizontal = AppSpace.space10, vertical = AppSpace.space5),
                                            modifier = Modifier.border(
                                                width = AppSizes.hairline,
                                                color = scheme.outlineVariant.copy(alpha = 0.6f),
                                                shape = AppShapes.Full,
                                            ),
                                            containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
                                            contentColor = scheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (group.isSeries && group.seasons.size > 1) {
                item(key = "vdetail_seasons") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        item(key = "season_all") {
                            PillChip(
                                label = stringResource(R.string.player_source_all),
                                selected = selectedSeason == null,
                                onClick = { selectedSeason = null },
                            )
                        }
                        items(group.seasons, key = { "season_$it" }) { season ->
                            val label = if (season == 0) {
                                stringResource(R.string.video_season_specials)
                            } else {
                                stringResource(R.string.video_season_label, season)
                            }
                            PillChip(
                                label = label,
                                selected = selectedSeason == season,
                                onClick = { selectedSeason = season },
                            )
                        }
                    }
                }
            }
            item(key = "vdetail_ep_header") {
                val sectionTitle = if (group.isSeries) {
                    stringResource(R.string.video_episodes_section, filteredVideos.size)
                } else {
                    stringResource(R.string.video_file_section)
                }
                Text(
                    text = sectionTitle,
                    style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    modifier = Modifier.padding(top = AppSpace.space4, start = AppSpace.space4),
                )
            }
            items(filteredVideos, key = { "vdep_${it.path}" }) { video ->
                val epKey = remember(video.path) {
                    VideoTitleParser.extractEpisodeForVideo(video.name, VideoLibraryGrouper.parentFolderNameOf(video))
                }
                val epInfo = remember(metadata, epKey) {
                    if (epKey != null) metadata?.episodeFor(epKey.season, epKey.episode) else null
                }
                val epBadge = when {
                    epKey == null -> null
                    group.seasons.size > 1 -> "S%02dE%02d".format(epKey.season, epKey.episode)
                    else -> "E%02d".format(epKey.episode)
                }
                val title = epInfo?.title?.takeIf { it.isNotBlank() }
                    ?: video.name.substringBeforeLast('.').ifBlank { video.name }
                val meta = buildList {
                    epInfo?.airDate?.takeIf { it.isNotBlank() }?.let(::add)
                    epInfo?.runtimeMinutes?.let { add(stringResource(R.string.video_runtime_min, it)) }
                    video.extension.uppercase().takeIf { it.isNotBlank() }?.let(::add)
                    if (video.sizeBytes > 0L) add(FileFormatters.formatBytes(video.sizeBytes))
                    video.remoteProtocol?.let { add(it.label) }
                }.joinToString(" · ")
                VideoHorizontalCard(
                    title = title,
                    overview = epInfo?.overview,
                    metaLine = meta,
                    artworkRef = epInfo?.stillRef,
                    fallbackItem = video,
                    thumbWidth = 128.dp,
                    topLeftBadge = epBadge,
                    onClick = { onPlayVideo(video) },
                )
            }
        }
    }
}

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
        listOf(
            scheme.primaryContainer.copy(alpha = 0.44f),
            scheme.secondaryContainer.copy(alpha = 0.22f),
            currentSurfaceColor(SurfaceLevel.CARD),
        ),
    )
    with(sharedTransitionScope) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = detailListState,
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
                    DashboardCard(padding = PaddingValues(0.dp), clipContent = true) {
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
                                            sharedContentState = rememberSharedContentState(
                                                "vcover_${folderBucket.key}",
                                            ),
                                            animatedVisibilityScope = animatedVisibilityScope,
                                            boundsTransform = { _, _ -> spring(0.84f, 360f) },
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
                                        style = AppText.TITLE3.style(
                                            emphasized = true,
                                            fontFamily = AppTheme.fontFamily,
                                        ),
                                        color = scheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.sharedBounds(
                                            sharedContentState = rememberSharedContentState(
                                                "vtitle_${folderBucket.key}",
                                            ),
                                            animatedVisibilityScope = animatedVisibilityScope,
                                            boundsTransform = { _, _ -> spring(0.86f, 360f) },
                                        ),
                                    )
                                    val folderMeta = buildList {
                                        add(countLabel(R.plurals.player_videos_count, folderBucket.videos.size))
                                        if (folderBucket.totalBytes > 0L) {
                                            add(FileFormatters.formatBytes(folderBucket.totalBytes))
                                        }
                                        folderBucket.coverItem.remoteProtocol?.let { add(it.label) }
                                    }.joinToString(" · ")
                                    Text(
                                        text = folderMeta,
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
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(AppSpace.space18),
                                )
                                Spacer(Modifier.width(AppSpace.space4))
                                Text(stringResource(R.string.player_play_all))
                            }
                        }
                    }
                }
            }
            items(folderBucket.videos, key = { "vf_${it.path}" }) { video ->
                VideoListRow(
                    video = video,
                    metadata = metadataByKey["file:${video.path}"],
                    onClick = { onPlayVideo(video) },
                )
            }
        }
    }
}
