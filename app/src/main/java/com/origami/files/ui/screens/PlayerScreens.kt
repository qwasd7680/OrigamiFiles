package com.origami.files.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Edit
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.unit.Dp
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
import com.origami.files.ui.components.EditModeCardOverlay
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.StatusPill
import com.origami.files.ui.components.TagBadge
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ColorStyle
import com.origami.files.ui.theme.PlayerHomeCardId
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.toTabular
import kotlin.math.abs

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
        (audioState.positionMs.toFloat() / audioState.durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    val albumPal = audioState.resolvedMeta.albumPalette
    val progressColor = if (isDark && albumPal != null) Color(albumPal.accentArgb) else scheme.primary
    val swipeUpPx = with(density) { 40.dp.toPx() }
    val swipeDownPx = with(density) { 48.dp.toPx() }
    val swipeHorizPx = with(density) { 56.dp.toPx() }

    // BUG FIX: read latest callbacks & queue count inside pointerInput so drags never capture stale state.
    val latestTrackCount by rememberUpdatedState(audioState.tracks.size)
    val latestExpand by rememberUpdatedState(onExpand)
    val latestNext by rememberUpdatedState(onNext)
    val latestPrevious by rememberUpdatedState(onPrevious)
    val latestStop by rememberUpdatedState(onStop)

    GlassSurface(
        shape = AppShapes.Full,
        preset = GlassPreset.PILL,
        modifier = modifier
            .widthIn(max = AppSizes.navMaxWidth)
            .fillMaxWidth()
            .height(spacing.miniPlayerHeight)
            .pointerInput(Unit) {
                var dx = 0f
                var dy = 0f
                detectDragGestures(
                    onDragStart = {
                        dx = 0f
                        dy = 0f
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        dx += amount.x
                        dy += amount.y
                    },
                    onDragEnd = {
                        if (abs(dy) > abs(dx)) {
                            if (dy < -swipeUpPx) {
                                latestExpand()
                            } else if (dy > swipeDownPx) {
                                latestStop()
                            }
                        } else if (latestTrackCount > 1) {
                            if (dx < -swipeHorizPx) {
                                latestNext()
                            } else if (dx > swipeHorizPx) {
                                latestPrevious()
                            }
                        }
                        dx = 0f
                        dy = 0f
                    },
                    onDragCancel = {
                        dx = 0f
                        dy = 0f
                    },
                )
            }
            .clickable(onClick = onExpand),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scheme.secondaryContainer.copy(alpha = if (isDark) 0.28f else 0.34f)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = AppSpace.space8, end = AppSpace.space6),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space2),
            ) {
                val singleLine = spacing.fontScale > 1.4f
                // Keep all three independent touch targets. When space is tight
                // spend the artwork width on the title instead of clipping text.
                if (!singleLine || !spacing.compactLabels) {
                    val bmp = audioState.resolvedMeta.artworkBitmap
                    val coverSize = spacing.miniPlayerCoverSize
                    val coverShape = AppShapes.badge(coverSize)
                    if (bmp != null) {
                        val img = remember(bmp) { bmp.asImageBitmap() }
                        Image(
                            bitmap = img,
                            contentDescription = null,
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
                }
                Column(
                    modifier = Modifier.weight(1f).padding(start = AppSpace.space6),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
                ) {
                    Text(
                        text = audioState.displayTitle,
                        style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!singleLine && audioState.displaySubtitle.isNotBlank()) Text(
                        text = audioState.displaySubtitle,
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.size(spacing.minTouchTarget),
                ) {
                    Icon(
                        imageVector = if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (audioState.isPlaying) R.string.media_pause else R.string.media_play,
                        ),
                        tint = scheme.primary,
                        modifier = Modifier.size(AppSpace.space24),
                    )
                }
                if (audioState.tracks.size > 1) {
                    IconButton(
                        onClick = onNext,
                        modifier = Modifier.size(spacing.minTouchTarget),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.media_next),
                            tint = scheme.onSurface,
                            modifier = Modifier.size(AppSpace.space22),
                        )
                    }
                }
                IconButton(
                    onClick = onStop,
                    modifier = Modifier.size(spacing.minTouchTarget),
                ) {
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
    val enterEdit: () -> Unit = {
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
        item(key = "player_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = AppSpace.space8, bottom = AppSpace.space8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = AppSpace.space8)) {
                    Text(
                        text = stringResource(R.string.player_app_name),
                        style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = if (spacing.fontScale > 1.4f) 2 else 1,
                        autoSize = TextAutoSize.StepBased(AppText.HEADLINE.size, AppText.LARGE_TITLE.size),
                    )
                    val subtitle = when {
                        editMode -> stringResource(R.string.home_edit_subtitle)
                        mediaFolders.isNotEmpty() -> stringResource(
                            R.string.player_home_subtitle_folders,
                            countLabel(R.plurals.player_videos_count, state.allVideos.size),
                            countLabel(R.plurals.player_home_songs, state.allMusic.size),
                            countLabel(R.plurals.player_home_folders, mediaFolders.size),
                        )
                        else -> stringResource(R.string.player_whitelist_subtitle_empty)
                    }
                    Text(
                        text = subtitle,
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily).toTabular(),
                        color = if (editMode) scheme.primary else scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                GlassCircleButton(
                    icon = if (editMode) Icons.Rounded.Done else Icons.Rounded.Edit,
                    contentDescription = stringResource(if (editMode) R.string.common_done else R.string.home_edit_cards),
                    onClick = onToggleEditMode,
                    active = editMode,
                )
                if (!editMode) {
                    Spacer(Modifier.width(AppSpace.space8))
                    GlassCircleButton(
                        icon = if (state.scanProgress.isScanning) Icons.Rounded.Stop else Icons.Rounded.Refresh,
                        contentDescription = stringResource(
                            if (state.scanProgress.isScanning) R.string.player_stop_scan else R.string.player_scan_now,
                        ),
                        onClick = { if (state.scanProgress.isScanning) onCancelScan() else onScanAll() },
                        active = state.scanProgress.isScanning,
                    )
                }
            }
        }
        if (state.scanProgress.isScanning) {
            item(key = "player_scan_banner") {
                ScanProgressBanner(progress = state.scanProgress, onCancel = onCancelScan)
            }
        }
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
                DashboardCard(onClick = onToggleEditMode, onLongClick = enterEdit) {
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
                    DashboardCard(
                        padding = PaddingValues(vertical = AppSpace.space18),
                        editMode = editMode,
                        isDimmed = editMode && isHidden,
                        wigglePhase = idx.toFloat(),
                        onLongClick = enterEdit,
                    ) {
                        when (cardId) {
                            PlayerHomeCardId.RECENT_VIDEOS -> Column(
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                            ) {
                                DashboardCardHeader(
                                    editing = editMode,
                                    title = stringResource(R.string.player_recent_videos),
                                    modifier = Modifier.padding(horizontal = AppSpace.space18),
                                    icon = Icons.Rounded.Movie,
                                    trailing = {
                                        if (!editMode && state.allVideos.isNotEmpty()) {
                                            ActionTextPill(
                                                label = stringResource(R.string.player_see_all),
                                                onClick = onSeeAllVideos,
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
                                    val poster = remember(homeVideoGroups, scrapedVideoMetadata) {
                                        homeVideoGroups.any { scrapedVideoMetadata[it.key]?.posterRef != null }
                                    }
                                    val mixed = remember(homeVideoGroups) {
                                        homeVideoGroups.map { it.coverItem.sourceKey() }.toSet().size > 1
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
                                                posterAspect = poster,
                                                showSourceBadge = mixed,
                                                onClick = {
                                                    if (!editMode) {
                                                        if (group.isSeries || meta != null) {
                                                            onOpenVideoGroup(group)
                                                        } else {
                                                            onPlayVideo(group.coverItem)
                                                        }
                                                    }
                                                },
                                                onLongClick = enterEdit,
                                            )
                                        }
                                    }
                                }
                            }
                            PlayerHomeCardId.MUSIC_PICKS -> Column(
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                            ) {
                                DashboardCardHeader(
                                    editing = editMode,
                                    title = stringResource(R.string.player_music_picks),
                                    modifier = Modifier.padding(horizontal = AppSpace.space18),
                                    icon = Icons.Rounded.MusicNote,
                                    trailing = {
                                        if (!editMode && state.allMusic.isNotEmpty()) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                            ) {
                                                PillChip(
                                                    label = stringResource(R.string.player_shuffle),
                                                    emphasized = true,
                                                    onClick = onShuffleMusic,
                                                    icon = Icons.Rounded.Shuffle,
                                                )
                                                ActionTextPill(
                                                    label = stringResource(R.string.player_see_all),
                                                    onClick = onSeeAllMusic,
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
                                    val mixed = remember(state.allMusic) {
                                        state.allMusic.map { it.sourceKey() }.toSet().size > 1
                                    }
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = AppSpace.space18),
                                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                                    ) {
                                        items(state.allMusic.take(15), key = { "hm_${it.path}" }) { track ->
                                            MusicAlbumRailCard(
                                                item = track,
                                                showSourceBadge = mixed,
                                                onClick = { if (!editMode) onPlayMusic(track, state.allMusic) },
                                                onLongClick = enterEdit,
                                            )
                                        }
                                    }
                                }
                            }
                            PlayerHomeCardId.MEDIA_FOLDERS -> Column {
                                DashboardCardHeader(
                                    editing = editMode,
                                    title = stringResource(R.string.player_media_folders),
                                    modifier = Modifier.padding(horizontal = AppSpace.space18),
                                    icon = Icons.Rounded.FolderOpen,
                                    trailing = {
                                        if (!editMode) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                                            ) {
                                                if (mediaFolders.isNotEmpty()) {
                                                    ActionTextPill(
                                                        label = stringResource(R.string.player_scan_short),
                                                        onClick = { if (!state.scanProgress.isScanning) onScanAll() },
                                                    )
                                                }
                                                ActionTextPill(
                                                    label = stringResource(R.string.common_add),
                                                    onClick = { onOpenFolderPicker(MediaFolderKind.BOTH) },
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
                                    mediaFolders.forEachIndexed { fIdx, folder ->
                                        if (fIdx > 0) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = AppSpace.space18),
                                                thickness = AppSizes.hairline,
                                                color = scheme.outlineVariant.copy(alpha = 0.6f),
                                            )
                                        }
                                        val counts = state.folderCounts[MediaLibraryFolderStore.normalizeKey(folder.path)]
                                        val offline = folder.isRemote && folder.connectionId in state.offlineServerIds
                                        val isFolderScanning = state.scanProgress.isScanning &&
                                            state.scanProgress.folderLabel == folder.label
                                        MediaFolderRow(
                                            folder = folder,
                                            videoCount = counts?.first ?: 0,
                                            musicCount = counts?.second ?: 0,
                                            isScanning = isFolderScanning,
                                            isOffline = offline,
                                            onClick = {
                                                if (!editMode) {
                                                    if (offline) onScanFolder(folder) else onOpenFolderInPlayer(folder)
                                                }
                                            },
                                            onLongClick = enterEdit,
                                            onScan = { if (!editMode) onScanFolder(folder) },
                                            onRemove = { if (!editMode) onRemoveFolder(folder.path) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    EditModeCardOverlay(
                        visible = editMode,
                        hidden = isHidden,
                        cardTitle = stringResource(cardId.titleRes),
                        onMoveUp = if (cardId == visibleCards.first()) null else ({ onMoveCard(cardId, -1) }),
                        onMoveDown = if (cardId == visibleCards.last()) null else ({ onMoveCard(cardId, 1) }),
                        onToggleVisibility = { onToggleCardVisibility(cardId) },
                    )
                }
            }
        }
    }
}

private fun FileItem.sourceKey() =
    if (isRemoteSmb) "r:${remoteProtocol?.name}:$smbConnectionId" else "local"

@Composable
private fun ActionTextPill(label: String, onClick: () -> Unit) = Text(
    text = label,
    style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
    color = AppTheme.colorScheme.primary,
    modifier = Modifier
        .clip(AppShapes.Full)
        .clickable(onClick = onClick)
        .padding(horizontal = AppSpace.space10, vertical = AppSpace.space4),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RailCardFrame(
    width: Dp,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    artwork: @Composable BoxScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .width(width)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
    ) {
        Box(modifier = Modifier.fillMaxWidth(), content = artwork)
        Text(
            text = title,
            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = AppTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
            color = AppTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BoxScope.SourceBadgeOverlay(item: FileItem, show: Boolean) {
    if (show) {
        item.remoteProtocol?.let { protocol ->
            TagBadge(
                text = protocol.label,
                containerColor = Color.Black.copy(alpha = 0.58f),
                contentColor = Color.White,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(AppSpace.space6),
            )
        }
    }
}

@Composable
private fun VideoPosterRailCard(
    group: VideoLibraryGroup,
    metadata: ScrapedVideoMetadata?,
    posterAspect: Boolean,
    showSourceBadge: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val item = group.coverItem
    val title = metadata?.title?.takeIf(String::isNotBlank) ?: group.displayName
    val subDetail = if (group.isSeries && group.videos.size > 1) {
        countLabel(R.plurals.video_episodes_badge, group.videos.size)
    } else {
        metadata?.genres?.firstOrNull() ?: buildMediaItemMeta(item)
    }
    val sub = listOfNotNull((metadata?.year ?: group.query.year)?.toString(), subDetail).joinToString(" · ")
    RailCardFrame(
        width = if (posterAspect) 118.dp else 184.dp,
        title = title,
        subtitle = sub,
        onClick = onClick,
        onLongClick = onLongClick,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(if (posterAspect) 2f / 3f else 16f / 9f)
                .clip(AppShapes.Md),
        ) {
            VideoArtworkImage(
                artworkRef = if (posterAspect) metadata?.posterRef else (metadata?.backdropRef ?: metadata?.posterRef),
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                shape = AppShapes.Md,
                maxDimensionPx = 420,
                fallbackItem = item,
            )
            SourceBadgeOverlay(item = item, show = showSourceBadge)
            metadata?.rating?.let { rating ->
                VideoRatingBadge(
                    rating = rating,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(AppSpace.space6),
                )
            }
        }
    }
}

@Composable
private fun MusicAlbumRailCard(
    item: FileItem,
    showSourceBadge: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val subtitle = item.mediaArtist?.takeIf(String::isNotBlank)
        ?: item.mediaAlbum?.takeIf(String::isNotBlank)
        ?: buildMediaItemMeta(item)
    RailCardFrame(
        width = AppSizes.albumRailCover,
        title = item.displayMediaTitle,
        subtitle = subtitle,
        onClick = onClick,
        onLongClick = onLongClick,
    ) {
        Box {
            FileThumbnail(item = item, size = AppSizes.albumRailCover, shape = AppShapes.Md, artwork = true)
            SourceBadgeOverlay(item = item, show = showSourceBadge)
        }
    }
}

@Composable
private fun EmptyRailPrompt(text: String, actionLabel: String, onAction: () -> Unit) {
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
            color = AppTheme.colorScheme.onSurfaceVariant,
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
    isOffline: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onScan: () -> Unit,
    onRemove: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val tint = when {
        isOffline -> AppTheme.status.warning
        AppTheme.colors.colorStyle == ColorStyle.MONOCHROME -> scheme.onSurfaceVariant
        folder.isRemote -> AppAccents.blue
        else -> AppAccents.teal
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = AppSpace.space18, end = AppSpace.space8, top = AppSpace.space8, bottom = AppSpace.space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(AppShapes.badge(38.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (folder.isRemote) Icons.Rounded.Cloud else Icons.Rounded.Folder,
                contentDescription = null,
                tint = tint,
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
                listOfNotNull(
                    if (folder.matchesVideo() && videoCount > 0) {
                        countLabel(R.plurals.player_videos_count, videoCount)
                    } else {
                        null
                    },
                    if (folder.matchesMusic() && musicCount > 0) {
                        countLabel(R.plurals.player_tracks_count, musicCount)
                    } else {
                        null
                    },
                ).joinToString(" · ")
            }
            val origin = if (folder.isRemote) {
                "${folder.protocol?.label ?: "Remote"} · ${folder.remotePath.orEmpty().ifBlank { "/" }}"
            } else {
                stringResource(R.string.player_source_local)
            }
            val summary = listOfNotNull(origin, countText.takeIf(String::isNotBlank)).joinToString(" · ")
            Text(
                text = summary,
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = if (isOffline) AppTheme.status.warning else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!AppTheme.spacing.compactLabels) MediaSourceTag(stringResource(folder.kind.labelRes()))
        IconButton(
            onClick = onScan,
            modifier = Modifier.size(AppTheme.spacing.minTouchTarget),
            enabled = !isScanning,
        ) {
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
        RemoveMediaSourceButton(folder, onRemove)
    }
}
