package com.origami.files.ui.screens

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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.SortField
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ShadowLevel
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.origamiShadow
import java.io.File

// ═══════════════════════════════════════════════════════════════════════════════
//  2. Origami Player — Video Library Screen (All Videos / Grouped by Folder)
// ═══════════════════════════════════════════════════════════════════════════════

private enum class VideoViewMode {
    ALL,
    FOLDERS,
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

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PlayerVideoScreen(
    browse: PlayerBrowseState,
    scanProgress: PlayerScanProgress,
    mediaFolders: List<MediaLibraryFolder>,
    offlineServerIds: Set<String> = emptySet(),
    onSelectSource: (String) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onScanAll: () -> Unit,
    onCancelScan: () -> Unit,
    onOpenFolderPicker: () -> Unit,
    onPlayVideo: (FileItem) -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val sideMargin = if (spacing.viewMode.isDesktop) AppSpace.space20 else spacing.mobileSideMargin
    var searchOpen by remember { mutableStateOf(false) }
    var viewMode by remember { mutableStateOf(VideoViewMode.ALL) }
    var selectedFolderKey by remember { mutableStateOf<String?>(null) }

    val fallbackFolderName = stringResource(R.string.nav_videos)

    BackHandler(enabled = selectedFolderKey != null) {
        selectedFolderKey = null
    }

    val videoFolders = remember(mediaFolders) { mediaFolders.filter { it.matchesVideo() } }
    val hasLocalVideoFolder = remember(videoFolders) { videoFolders.any { !it.isRemote } }
    val videos = remember(browse.visibleItems, browse.searchQuery) {
        val q = browse.searchQuery.trim()
        if (q.isEmpty()) browse.visibleItems
        else browse.visibleItems.filter { item ->
            item.name.contains(q, ignoreCase = true) ||
                parentFolderDisplayName(item)?.contains(q, ignoreCase = true) == true
        }
    }
    val folderBuckets = remember(videos, fallbackFolderName) {
        groupVideosByFolder(videos, fallbackName = fallbackFolderName)
    }
    val activeFolderBucket = remember(selectedFolderKey, folderBuckets) {
        selectedFolderKey?.let { key -> folderBuckets.firstOrNull { it.key == key } }
    }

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
            targetState = activeFolderBucket,
            contentKey = { it?.key ?: "__video_root__" },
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
            label = "videoFolderExpand",
        ) { folderBucket ->
            val expandVisibilityScope = this@AnimatedContent
            if (folderBucket != null) {
                val detailListState = remember(folderBucket.key) { LazyListState() }
                val isDark = AppTheme.isDark
                val heroGradient = Brush.linearGradient(
                    colors = listOf(
                        scheme.primaryContainer.copy(alpha = if (isDark) 0.40f else 0.48f),
                        scheme.secondaryContainer.copy(alpha = if (isDark) 0.20f else 0.24f),
                        currentSurfaceColor(SurfaceLevel.CARD),
                    ),
                )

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
                                    onClick = { selectedFolderKey = null },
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
                                                    animatedVisibilityScope = expandVisibilityScope,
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
                                                    animatedVisibilityScope = expandVisibilityScope,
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
                            onClick = { onPlayVideo(video) },
                        )
                    }
                }
            } else {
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
                                        VideoViewMode.FOLDERS -> stringResource(R.string.player_video_folders_count, folderBuckets.size)
                                        VideoViewMode.ALL -> stringResource(R.string.player_videos_count, videos.size)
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

                    // View mode selector: All videos / Grouped by folder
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
                                label = stringResource(R.string.player_source_all),
                                icon = Icons.Rounded.Movie,
                                selected = viewMode == VideoViewMode.ALL,
                                onClick = {
                                    viewMode = VideoViewMode.ALL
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
                                selectedFolderKey = null
                                onSelectSource(it)
                            },
                            onAddFolder = onOpenFolderPicker,
                        )
                    }

                    if (videos.isEmpty() && !scanProgress.isScanning) {
                        item(key = "vid_empty") {
                            EmptyStateView(
                                icon = Icons.Rounded.Movie,
                                title = stringResource(R.string.player_empty_videos_title),
                                description = stringResource(R.string.player_empty_videos_whitelist_desc),
                                actionLabel = stringResource(R.string.player_add_folder),
                                onAction = onOpenFolderPicker,
                            )
                        }
                    } else if (viewMode == VideoViewMode.FOLDERS) {
                        items(folderBuckets, key = { "vfolder_${it.key}" }) { bucket ->
                            VideoFolderCard(
                                bucket = bucket,
                                sharedTransitionScope = this@SharedTransitionLayout,
                                animatedVisibilityScope = expandVisibilityScope,
                                onClick = { selectedFolderKey = bucket.key },
                                onPlay = { onPlayVideo(bucket.videos.first()) },
                            )
                        }
                    } else {
                        items(videos, key = { "v_${it.path}" }) { video ->
                            VideoListCard(
                                item = video,
                                onClick = { onPlayVideo(video) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun VideoFolderCard(
    bucket: VideoFolderBucket,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onClick: () -> Unit,
    onPlay: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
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
                    FileThumbnail(
                        item = bucket.coverItem,
                        size = null,
                        shape = AppShapes.Sm,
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
                        text = bucket.name,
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
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    DashboardCard(
        padding = PaddingValues(AppSpace.space10),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.width(132.dp)) {
                FileThumbnail(
                    item = item,
                    size = null,
                    shape = AppShapes.Sm,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f),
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
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
            ) {
                Text(
                    text = item.name.substringBeforeLast('.').ifBlank { item.name },
                    style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildMediaItemMetaWithFolder(item),
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
