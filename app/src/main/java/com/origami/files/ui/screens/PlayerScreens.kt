package com.origami.files.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.MediaFolderKind
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.MediaLibraryFolderStore
import com.origami.files.data.ScrapedVideoMetadata
import com.origami.files.data.VideoLibraryGroup
import com.origami.files.media.AudioPlayerState
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.DashboardCardHeader
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.StatusPill
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.PlayerHomeCardId
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.toTabular

// ═══════════════════════════════════════════════════════════════════════════════
//  0. Floating Mini Player Bar (persistent background music in Origami Player)
// ═══════════════════════════════════════════════════════════════════════════════

@Composable
fun PlayerMiniPlayerBar(
    audioState: AudioPlayerState,
    onExpand: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = audioState.currentTrack ?: return
    val scheme = AppTheme.colorScheme
    val spacing = AppTheme.spacing
    val isDark = AppTheme.isDark
    val density = LocalDensity.current
    val progress = if (audioState.durationMs > 0L) {
        (audioState.positionMs.toFloat() / audioState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val albumPal = audioState.resolvedMeta.albumPalette
    val accentTint = scheme.secondaryContainer.copy(alpha = if (isDark) 0.28f else 0.34f)
    val progressColor = if (isDark && albumPal != null) Color(albumPal.accentArgb) else scheme.primary
    val swipeUpPx = with(density) { 40.dp.toPx() }
    val swipeDownPx = with(density) { 48.dp.toPx() }
    val swipeHorizPx = with(density) { 56.dp.toPx() }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }

    GlassSurface(
        shape = AppShapes.Full,
        preset = GlassPreset.PILL,
        modifier = modifier
            .widthIn(max = AppSizes.navMaxWidth)
            .fillMaxWidth()
            .height(spacing.miniPlayerHeight)
            .pointerInput(audioState.tracks.size) {
                detectDragGestures(
                    onDragStart = {
                        dragX = 0f
                        dragY = 0f
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        dragX += amount.x
                        dragY += amount.y
                    },
                    onDragEnd = {
                        val absX = kotlin.math.abs(dragX)
                        val absY = kotlin.math.abs(dragY)
                        if (absY > absX) {
                            when {
                                dragY < -swipeUpPx -> onExpand()
                                dragY > swipeDownPx -> onStop()
                            }
                        } else if (audioState.tracks.size > 1) {
                            when {
                                dragX < -swipeHorizPx -> onNext()
                                dragX > swipeHorizPx -> onPrevious()
                            }
                        }
                        dragX = 0f
                        dragY = 0f
                    },
                    onDragCancel = {
                        dragX = 0f
                        dragY = 0f
                    },
                )
            }
            .clickable(onClick = onExpand),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(accentTint),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = AppSpace.space8, end = AppSpace.space6),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
            ) {
                val bmp = audioState.resolvedMeta.artworkBitmap
                val coverSize = spacing.miniPlayerCoverSize
                val coverShape = AppShapes.badge(coverSize)
                if (bmp != null) {
                    val img = remember(bmp) { bmp.asImageBitmap() }
                    Image(
                        bitmap = img,
                        contentDescription = audioState.displayTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(coverSize)
                            .clip(coverShape),
                    )
                } else {
                    FileThumbnail(
                        item = track,
                        size = coverSize,
                        shape = coverShape,
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
                ) {
                    Text(
                        text = audioState.displayTitle,
                        style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = audioState.displaySubtitle,
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(onClick = onTogglePlay, modifier = Modifier.size(AppSpace.space36)) {
                    Icon(
                        imageVector = if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(if (audioState.isPlaying) R.string.media_pause else R.string.media_play),
                        tint = scheme.primary,
                        modifier = Modifier.size(AppSpace.space24),
                    )
                }

                if (audioState.tracks.size > 1) {
                    IconButton(onClick = onNext, modifier = Modifier.size(AppSpace.space34)) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.media_next),
                            tint = scheme.onSurface,
                            modifier = Modifier.size(AppSpace.space22),
                        )
                    }
                }

                IconButton(onClick = onStop, modifier = Modifier.size(AppSpace.space32)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(AppSpace.space18),
                    )
                }
            }

            if (audioState.durationMs > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space16)
                        .height(AppSpace.space2)
                        .clip(AppShapes.Full)
                        .background(scheme.onSurface.copy(alpha = 0.10f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(AppSpace.space2)
                            .background(progressColor),
                    )
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  1. Origami Player — Home Screen
// ═══════════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlayerHomeScreen(
    state: PlayerLibraryUiState,
    mediaFolders: List<MediaLibraryFolder>,
    modifier: Modifier = Modifier,
    homeVideoGroups: List<VideoLibraryGroup> = emptyList(),
    scrapedVideoMetadata: Map<String, ScrapedVideoMetadata> = emptyMap(),
    cardOrder: List<PlayerHomeCardId>,
    hiddenCards: Set<PlayerHomeCardId>,
    editMode: Boolean,
    onToggleEditMode: () -> Unit,
    onMoveCard: (PlayerHomeCardId, Int) -> Unit,
    onToggleCardVisibility: (PlayerHomeCardId) -> Unit,
    hasAllFilesAccess: Boolean,
    onRequestPermission: () -> Unit,
    onScanAll: () -> Unit,
    onScanFolder: (MediaLibraryFolder) -> Unit,
    onCancelScan: () -> Unit,
    onOpenFolderPicker: (MediaFolderKind) -> Unit,
    onOpenFolderInPlayer: (MediaLibraryFolder) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onPlayVideo: (FileItem) -> Unit,
    onOpenVideoGroup: (VideoLibraryGroup) -> Unit = { onPlayVideo(it.coverItem) },
    onPlayMusic: (FileItem, List<FileItem>) -> Unit,
    onShuffleMusic: () -> Unit,
    onSeeAllVideos: () -> Unit,
    onSeeAllMusic: () -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val sideMargin = if (spacing.viewMode.isDesktop) AppSpace.space20 else spacing.mobileSideMargin
    val visibleCards = remember(cardOrder, hiddenCards, editMode) {
        cardOrder.filterNot { !editMode && it in hiddenCards }
    }
    val enterEditMode: () -> Unit = {
        if (!editMode) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onToggleEditMode()
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(
            start = sideMargin,
            end = sideMargin,
            top = AppSpace.space8,
            bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.cardGap),
    ) {
        // Header: "Origami Player"
        item(key = "player_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = AppSpace.space8, bottom = AppSpace.space8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.player_app_name),
                        style = AppText.LARGE_TITLE.style(
                            emphasized = true,
                            fontFamily = AppTheme.fontFamily,
                        ),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (editMode) {
                            stringResource(R.string.home_edit_subtitle)
                        } else if (mediaFolders.isNotEmpty()) {
                            stringResource(
                                R.string.player_home_subtitle_folders,
                                state.allVideos.size,
                                state.allMusic.size,
                                mediaFolders.size,
                            )
                        } else {
                            stringResource(R.string.player_whitelist_subtitle_empty)
                        },
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily).toTabular(),
                        color = if (editMode) scheme.primary else scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    if (editMode) {
                        GlassCircleButton(
                            icon = Icons.Rounded.Done,
                            contentDescription = stringResource(R.string.common_done),
                            active = true,
                            onClick = onToggleEditMode,
                        )
                    } else {
                        GlassCircleButton(
                            icon = if (state.scanProgress.isScanning) Icons.Rounded.Stop else Icons.Rounded.Refresh,
                            contentDescription = stringResource(if (state.scanProgress.isScanning) R.string.player_stop_scan else R.string.player_scan_now),
                            active = state.scanProgress.isScanning,
                            onClick = {
                                if (state.scanProgress.isScanning) onCancelScan() else onScanAll()
                            },
                        )
                    }
                }
            }
        }

        // Live recursive scan progress banner
        if (state.scanProgress.isScanning) {
            item(key = "player_scan_banner") {
                ScanProgressBanner(
                    progress = state.scanProgress,
                    onCancel = onCancelScan,
                )
            }
        }

        // Permission banner when needed
        if (!hasAllFilesAccess) {
            item(key = "player_perm") {
                DashboardCard(
                    padding = PaddingValues(horizontal = AppSpace.space18, vertical = AppSpace.space14),
                    onClick = onRequestPermission,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                    ) {
                        StatusPill(label = stringResource(R.string.home_sandbox_mode), isWarning = true)
                        Text(
                            text = stringResource(R.string.player_grant_access_hint),
                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (visibleCards.isEmpty()) {
            item(key = "player_all_hidden") {
                DashboardCard(
                    onClick = onToggleEditMode,
                    onLongClick = enterEditMode,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.home_edit_cards),
                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.common_edit),
                            style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.primary,
                        )
                    }
                }
            }
        }

        visibleCards.forEachIndexed { idx, cardId ->
            val isHidden = cardId in hiddenCards
            item(key = "player_card_${cardId.name}") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem(placementSpec = AppSprings.sortableMove()),
                ) {
                    when (cardId) {
                        PlayerHomeCardId.RECENT_VIDEOS -> DashboardCard(
                            padding = PaddingValues(vertical = AppSpace.space18),
                            editMode = editMode,
                            isDimmed = editMode && isHidden,
                            wigglePhase = idx.toFloat(),
                            onLongClick = enterEditMode,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                                DashboardCardHeader(
                                    title = stringResource(R.string.player_recent_videos),
                                    icon = Icons.Rounded.Movie,
                                    modifier = Modifier.padding(horizontal = AppSpace.space18),
                                    trailing = {
                                        if (!editMode && state.allVideos.isNotEmpty()) {
                                            Text(
                                                text = stringResource(R.string.player_see_all),
                                                style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                color = scheme.primary,
                                                modifier = Modifier
                                                    .clip(AppShapes.Full)
                                                    .clickable(onClick = onSeeAllVideos)
                                                    .padding(horizontal = AppSpace.space10, vertical = AppSpace.space4),
                                            )
                                        }
                                    },
                                )
                                if (state.allVideos.isEmpty()) {
                                    EmptyRailPrompt(
                                        text = stringResource(R.string.player_empty_videos_whitelist_short),
                                        actionLabel = stringResource(R.string.player_add_folder),
                                        onAction = { if (!editMode) onOpenFolderPicker(MediaFolderKind.VIDEO) },
                                    )
                                } else {
                                    val hasAnyPoster = remember(homeVideoGroups, scrapedVideoMetadata) {
                                        homeVideoGroups.any { scrapedVideoMetadata[it.key]?.posterRef != null }
                                    }
                                    val hasMixedVideoSources = remember(homeVideoGroups) {
                                        homeVideoGroups.map { g ->
                                            val item = g.coverItem
                                            if (item.isRemoteSmb) "r:${item.remoteProtocol?.name}:${item.smbConnectionId}" else "local"
                                        }.toSet().size > 1
                                    }
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = AppSpace.space18),
                                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                                    ) {
                                        items(homeVideoGroups, key = { "hv_${it.key}" }) { group ->
                                            val meta = scrapedVideoMetadata[group.key]
                                            VideoPosterRailCard(
                                                group = group,
                                                metadata = meta,
                                                posterAspect = hasAnyPoster,
                                                showSourceBadge = hasMixedVideoSources,
                                                onClick = {
                                                    if (!editMode) {
                                                        if (group.isSeries || meta != null) {
                                                            onOpenVideoGroup(group)
                                                        } else {
                                                            onPlayVideo(group.coverItem)
                                                        }
                                                    }
                                                },
                                                onLongClick = enterEditMode,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        PlayerHomeCardId.MUSIC_PICKS -> DashboardCard(
                            padding = PaddingValues(vertical = AppSpace.space18),
                            editMode = editMode,
                            isDimmed = editMode && isHidden,
                            wigglePhase = idx.toFloat(),
                            onLongClick = enterEditMode,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                                DashboardCardHeader(
                                    title = stringResource(R.string.player_music_picks),
                                    icon = Icons.Rounded.MusicNote,
                                    modifier = Modifier.padding(horizontal = AppSpace.space18),
                                    trailing = {
                                        if (!editMode && state.allMusic.isNotEmpty()) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .clip(AppShapes.Full)
                                                        .background(scheme.secondaryContainer)
                                                        .clickable(onClick = onShuffleMusic)
                                                        .padding(horizontal = AppSpace.space10, vertical = AppSpace.space4),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Shuffle,
                                                        contentDescription = null,
                                                        tint = scheme.onSecondaryContainer,
                                                        modifier = Modifier.size(14.dp),
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.player_shuffle),
                                                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                        color = scheme.onSecondaryContainer,
                                                    )
                                                }
                                                Text(
                                                    text = stringResource(R.string.player_see_all),
                                                    style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                    color = scheme.primary,
                                                    modifier = Modifier
                                                        .clip(AppShapes.Full)
                                                        .clickable(onClick = onSeeAllMusic)
                                                        .padding(horizontal = AppSpace.space8, vertical = AppSpace.space4),
                                                )
                                            }
                                        }
                                    },
                                )
                                if (state.allMusic.isEmpty()) {
                                    EmptyRailPrompt(
                                        text = stringResource(R.string.player_empty_music_whitelist_short),
                                        actionLabel = stringResource(R.string.player_add_folder),
                                        onAction = { if (!editMode) onOpenFolderPicker(MediaFolderKind.MUSIC) },
                                    )
                                } else {
                                    val picks = state.allMusic.take(15)
                                    val hasMixedMusicSources = remember(state.allMusic) {
                                        state.allMusic.map { t ->
                                            if (t.isRemoteSmb) "r:${t.remoteProtocol?.name}:${t.smbConnectionId}" else "local"
                                        }.toSet().size > 1
                                    }
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = AppSpace.space18),
                                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                                    ) {
                                        items(picks, key = { "hm_${it.path}" }) { track ->
                                            MusicAlbumRailCard(
                                                item = track,
                                                showSourceBadge = hasMixedMusicSources,
                                                onClick = { if (!editMode) onPlayMusic(track, state.allMusic) },
                                                onLongClick = enterEditMode,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        PlayerHomeCardId.MEDIA_FOLDERS -> DashboardCard(
                            padding = PaddingValues(vertical = AppSpace.space18),
                            editMode = editMode,
                            isDimmed = editMode && isHidden,
                            wigglePhase = idx.toFloat(),
                            onLongClick = enterEditMode,
                        ) {
                            Column {
                                DashboardCardHeader(
                                    title = stringResource(R.string.player_media_folders),
                                    icon = Icons.Rounded.FolderOpen,
                                    modifier = Modifier.padding(horizontal = AppSpace.space18),
                                    trailing = {
                                        if (!editMode) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                                            ) {
                                                if (mediaFolders.isNotEmpty()) {
                                                    Text(
                                                        text = stringResource(R.string.player_scan_short),
                                                        style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                        color = scheme.primary,
                                                        modifier = Modifier
                                                            .clip(AppShapes.Full)
                                                            .clickable(enabled = !state.scanProgress.isScanning, onClick = onScanAll)
                                                            .padding(horizontal = AppSpace.space8, vertical = AppSpace.space4),
                                                    )
                                                }
                                                Text(
                                                    text = stringResource(R.string.common_add),
                                                    style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                    color = scheme.primary,
                                                    modifier = Modifier
                                                        .clip(AppShapes.Full)
                                                        .clickable { onOpenFolderPicker(MediaFolderKind.BOTH) }
                                                        .padding(horizontal = AppSpace.space10, vertical = AppSpace.space4),
                                                )
                                            }
                                        }
                                    },
                                )
                                if (mediaFolders.isEmpty()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = AppSpace.space18, vertical = AppSpace.space12),
                                        verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.player_folders_empty_desc),
                                            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily).toTabular(),
                                            color = scheme.onSurfaceVariant,
                                        )
                                        FilledTonalButton(
                                            onClick = { if (!editMode) onOpenFolderPicker(MediaFolderKind.BOTH) },
                                            shape = AppShapes.Full,
                                        ) {
                                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(AppSpace.space6))
                                            Text(stringResource(R.string.player_add_remote_or_local_folder))
                                        }
                                    }
                                } else {
                                    Spacer(Modifier.height(AppSpace.space4))
                                    mediaFolders.forEachIndexed { fIdx, folder ->
                                        if (fIdx > 0) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = AppSpace.space18),
                                                thickness = AppSizes.hairline,
                                                color = scheme.outlineVariant.copy(alpha = 0.6f),
                                            )
                                        }
                                        val counts = state.folderCounts[MediaLibraryFolderStore.normalizeKey(folder.path)]
                                        val isOffline = folder.isRemote && folder.connectionId in state.offlineServerIds
                                        MediaFolderRow(
                                            folder = folder,
                                            videoCount = counts?.first ?: 0,
                                            musicCount = counts?.second ?: 0,
                                            isScanning = state.scanProgress.isScanning && state.scanProgress.folderLabel == folder.label,
                                            isOffline = isOffline,
                                            onClick = {
                                                if (!editMode) {
                                                    if (isOffline) onScanFolder(folder) else onOpenFolderInPlayer(folder)
                                                }
                                            },
                                            onLongClick = enterEditMode,
                                            onScan = { if (!editMode) onScanFolder(folder) },
                                            onRemove = { if (!editMode) onRemoveFolder(folder.path) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Floating edit controls pill (move up/down + show/hide) matching HomeScreen
                    AnimatedVisibility(
                        visible = editMode,
                        enter = scaleIn(AppSprings.dialog()) + fadeIn(tween(AppDurations.SHORT_MS)),
                        exit = scaleOut(tween(AppDurations.OVERLAY_EXIT_MS)) + fadeOut(tween(AppDurations.FAST_FADE_MS)),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(AppSpace.space10),
                    ) {
                        Row(
                            modifier = Modifier.background(
                                currentSurfaceColor(SurfaceLevel.BLOCK),
                                AppShapes.Full,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = { onMoveCard(cardId, -1) },
                                modifier = Modifier.size(AppSpace.space34),
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, stringResource(R.string.common_move_up), modifier = Modifier.size(AppSpace.space16))
                            }
                            IconButton(
                                onClick = { onMoveCard(cardId, 1) },
                                modifier = Modifier.size(AppSpace.space34),
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, stringResource(R.string.common_move_down), modifier = Modifier.size(AppSpace.space16))
                            }
                            IconButton(
                                onClick = { onToggleCardVisibility(cardId) },
                                modifier = Modifier.size(AppSpace.space34),
                            ) {
                                Icon(
                                    if (isHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    stringResource(if (isHidden) R.string.common_show else R.string.common_hide),
                                    tint = if (isHidden) scheme.onSurfaceVariant else scheme.primary,
                                    modifier = Modifier.size(AppSpace.space16),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoPosterRailCard(
    group: VideoLibraryGroup,
    metadata: ScrapedVideoMetadata?,
    posterAspect: Boolean,
    showSourceBadge: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    val scheme = AppTheme.colorScheme
    val item = group.coverItem
    val cardWidth = if (posterAspect) 118.dp else 184.dp
    val ratio = if (posterAspect) 2f / 3f else 16f / 9f
    val displayTitle = metadata?.title?.takeIf { it.isNotBlank() } ?: group.displayName
    val subtitle = buildList {
        (metadata?.year ?: group.query.year)?.let { add(it.toString()) }
        if (group.isSeries && group.videos.size > 1) {
            add(stringResource(R.string.video_episodes_badge, group.videos.size))
        } else {
            metadata?.genres?.firstOrNull()?.let { add(it) } ?: add(buildMediaItemMeta(item))
        }
    }.joinToString(" · ")

    Column(
        modifier = Modifier
            .width(cardWidth)
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio)
                .clip(AppShapes.Md),
        ) {
            VideoArtworkImage(
                artworkRef = if (posterAspect) metadata?.posterRef else (metadata?.backdropRef ?: metadata?.posterRef),
                contentDescription = displayTitle,
                shape = AppShapes.Md,
                maxDimensionPx = 420,
                fallbackItem = item,
                modifier = Modifier.fillMaxSize(),
            )
            if (showSourceBadge) {
                item.remoteProtocol?.let { proto ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(AppSpace.space6)
                            .background(Color.Black.copy(alpha = 0.58f), AppShapes.Full)
                            .padding(horizontal = AppSpace.space6, vertical = 2.dp),
                    ) {
                        Text(
                            text = proto.label,
                            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = Color.White,
                        )
                    }
                }
            }
            metadata?.rating?.let { rating ->
                VideoRatingBadge(
                    rating = rating,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(AppSpace.space6),
                )
            }
        }
        Text(
            text = displayTitle,
            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MusicAlbumRailCard(
    item: FileItem,
    showSourceBadge: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    val scheme = AppTheme.colorScheme
    Column(
        modifier = Modifier
            .width(126.dp)
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
    ) {
        Box {
            FileThumbnail(
                item = item,
                size = 126.dp,
                shape = AppShapes.Md,
            )
            if (showSourceBadge) {
                item.remoteProtocol?.let { proto ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(AppSpace.space6)
                            .background(Color.Black.copy(alpha = 0.58f), AppShapes.Full)
                            .padding(horizontal = AppSpace.space6, vertical = 2.dp),
                    ) {
                        Text(
                            text = proto.label,
                            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = Color.White,
                        )
                    }
                }
            }
        }
        Text(
            text = item.displayMediaTitle,
            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = item.mediaArtist?.takeIf { it.isNotBlank() }
                ?: item.mediaAlbum?.takeIf { it.isNotBlank() }
                ?: buildMediaItemMeta(item),
            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmptyRailPrompt(
    text: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpace.space18, vertical = AppSpace.space6),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = text,
            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onAction) {
            Text(actionLabel)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaFolderRow(
    folder: MediaLibraryFolder,
    videoCount: Int,
    musicCount: Int,
    isScanning: Boolean,
    isOffline: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onScan: () -> Unit,
    onRemove: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val iconColor = when {
        isOffline -> AppTheme.status.warning
        folder.isRemote -> AppAccents.blue
        else -> AppAccents.teal
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = AppSpace.space18, vertical = AppSpace.space12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(AppShapes.badge(38.dp))
                .background(iconColor.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (folder.isRemote) Icons.Rounded.Cloud else Icons.Rounded.Folder,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = folder.label,
                style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val countText = if (isOffline) {
                stringResource(R.string.player_folder_offline)
            } else {
                buildList {
                    if (folder.matchesVideo() && videoCount > 0) add(stringResource(R.string.player_videos_count, videoCount))
                    if (folder.matchesMusic() && musicCount > 0) add(stringResource(R.string.player_tracks_count, musicCount))
                }.joinToString(" · ")
            }
            val originText = if (folder.isRemote) {
                "${folder.protocol?.label ?: "Remote"} · ${folder.remotePath.orEmpty().ifBlank { "/" }}"
            } else {
                stringResource(R.string.player_source_local)
            }
            Text(
                text = listOfNotNull(originText, countText.takeIf { it.isNotBlank() }).joinToString(" · "),
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = if (isOffline) AppTheme.status.warning else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        MediaSourceTag(label = stringResource(folder.kind.labelRes()))
        IconButton(onClick = onScan, enabled = !isScanning, modifier = Modifier.size(32.dp)) {
            if (isScanning) {
                LoadingIndicator(modifier = Modifier.size(18.dp))
            } else {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.player_scan_now),
                    tint = scheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = stringResource(R.string.common_delete),
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
