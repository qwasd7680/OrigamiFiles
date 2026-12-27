package com.origami.files.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import com.origami.files.data.*
import com.origami.files.media.AudioPlayerState
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*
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
    val progress = if (audioState.durationMs > 0L) (audioState.positionMs.toFloat() / audioState.durationMs).coerceIn(0f, 1f) else 0f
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
        shape = AppShapes.Full, preset = GlassPreset.PILL,
        modifier = modifier.widthIn(max = AppSizes.navMaxWidth).fillMaxWidth().height(spacing.miniPlayerHeight)
            .pointerInput(Unit) {
                var dx = 0f; var dy = 0f
                detectDragGestures(
                    onDragStart = { dx = 0f; dy = 0f },
                    onDrag = { change, amount -> change.consume(); dx += amount.x; dy += amount.y },
                    onDragEnd = {
                        if (abs(dy) > abs(dx)) { if (dy < -swipeUpPx) latestExpand() else if (dy > swipeDownPx) latestStop() }
                        else if (latestTrackCount > 1) { if (dx < -swipeHorizPx) latestNext() else if (dx > swipeHorizPx) latestPrevious() }
                        dx = 0f; dy = 0f
                    },
                    onDragCancel = { dx = 0f; dy = 0f },
                )
            }
            .clickable(onClick = onExpand),
    ) {
        Box(Modifier.fillMaxSize().background(scheme.secondaryContainer.copy(alpha = if (isDark) 0.28f else 0.34f))) {
            Row(Modifier.fillMaxSize().padding(start = AppSpace.space8, end = AppSpace.space6), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                val bmp = audioState.resolvedMeta.artworkBitmap
                val coverSize = spacing.miniPlayerCoverSize
                val coverShape = AppShapes.badge(coverSize)
                if (bmp != null) {
                    val img = remember(bmp) { bmp.asImageBitmap() }
                    Image(img, audioState.displayTitle, contentScale = ContentScale.Crop, modifier = Modifier.size(coverSize).clip(coverShape))
                } else FileThumbnail(track, coverSize, coverShape)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
                    Text(audioState.displayTitle, style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(audioState.displaySubtitle, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onTogglePlay, Modifier.size(AppSpace.space36)) { Icon(if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (audioState.isPlaying) R.string.media_pause else R.string.media_play), tint = scheme.primary, modifier = Modifier.size(AppSpace.space24)) }
                if (audioState.tracks.size > 1) IconButton(onNext, Modifier.size(AppSpace.space34)) { Icon(Icons.Rounded.SkipNext, stringResource(R.string.media_next), tint = scheme.onSurface, modifier = Modifier.size(AppSpace.space22)) }
                IconButton(onStop, Modifier.size(AppSpace.space32)) { Icon(Icons.Rounded.Close, stringResource(R.string.common_close), tint = scheme.onSurfaceVariant, modifier = Modifier.size(AppSpace.space18)) }
            }
            if (audioState.durationMs > 0L) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = AppSpace.space16).height(AppSpace.space2).clip(AppShapes.Full).background(scheme.onSurface.copy(alpha = 0.10f))) {
                    Box(Modifier.fillMaxWidth(progress).height(AppSpace.space2).background(progressColor))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlayerHomeScreen(
    state: PlayerLibraryUiState, mediaFolders: List<MediaLibraryFolder>, modifier: Modifier = Modifier,
    homeVideoGroups: List<VideoLibraryGroup> = emptyList(), scrapedVideoMetadata: Map<String, ScrapedVideoMetadata> = emptyMap(),
    cardOrder: List<PlayerHomeCardId>, hiddenCards: Set<PlayerHomeCardId>, editMode: Boolean,
    onToggleEditMode: () -> Unit, onMoveCard: (PlayerHomeCardId, Int) -> Unit, onToggleCardVisibility: (PlayerHomeCardId) -> Unit,
    hasAllFilesAccess: Boolean, onRequestPermission: () -> Unit, onScanAll: () -> Unit, onScanFolder: (MediaLibraryFolder) -> Unit,
    onCancelScan: () -> Unit, onOpenFolderPicker: (MediaFolderKind) -> Unit, onOpenFolderInPlayer: (MediaLibraryFolder) -> Unit,
    onRemoveFolder: (String) -> Unit, onPlayVideo: (FileItem) -> Unit, onOpenVideoGroup: (VideoLibraryGroup) -> Unit = { onPlayVideo(it.coverItem) },
    onPlayMusic: (FileItem, List<FileItem>) -> Unit, onShuffleMusic: () -> Unit, onSeeAllVideos: () -> Unit, onSeeAllMusic: () -> Unit,
    bottomPadding: PaddingValues, listState: LazyListState = rememberLazyListState(),
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val sideMargin = if (spacing.viewMode.isDesktop) AppSpace.space20 else spacing.mobileSideMargin
    val visibleCards = remember(cardOrder, hiddenCards, editMode) { cardOrder.filterNot { !editMode && it in hiddenCards } }
    val enterEdit: () -> Unit = { if (!editMode) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onToggleEditMode() } }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(start = sideMargin, end = sideMargin, top = AppSpace.space8, bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance),
        verticalArrangement = Arrangement.spacedBy(spacing.cardGap),
    ) {
        item(key = "player_header") {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(top = AppSpace.space8, bottom = AppSpace.space8), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.player_app_name), style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val subtitle = when {
                        editMode -> stringResource(R.string.home_edit_subtitle)
                        mediaFolders.isNotEmpty() -> stringResource(R.string.player_home_subtitle_folders, state.allVideos.size, state.allMusic.size, mediaFolders.size)
                        else -> stringResource(R.string.player_whitelist_subtitle_empty)
                    }
                    Text(subtitle, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily).toTabular(), color = if (editMode) scheme.primary else scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (editMode) GlassCircleButton(Icons.Rounded.Done, stringResource(R.string.common_done), onClick = onToggleEditMode, active = true)
                else GlassCircleButton(
                    icon = if (state.scanProgress.isScanning) Icons.Rounded.Stop else Icons.Rounded.Refresh,
                    contentDescription = stringResource(if (state.scanProgress.isScanning) R.string.player_stop_scan else R.string.player_scan_now),
                    onClick = { if (state.scanProgress.isScanning) onCancelScan() else onScanAll() },
                    active = state.scanProgress.isScanning,
                )
            }
        }
        if (state.scanProgress.isScanning) item(key = "player_scan_banner") { ScanProgressBanner(state.scanProgress, onCancelScan) }
        if (!hasAllFilesAccess) item(key = "player_perm") {
            DashboardCard(padding = PaddingValues(horizontal = AppSpace.space18, vertical = AppSpace.space14), onClick = onRequestPermission) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                    StatusPill(stringResource(R.string.home_sandbox_mode), isWarning = true)
                    Text(stringResource(R.string.player_grant_access_hint), style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (visibleCards.isEmpty()) item(key = "player_all_hidden") {
            DashboardCard(onClick = onToggleEditMode, onLongClick = enterEdit) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.home_edit_cards), style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
                    Text(stringResource(R.string.common_edit), style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.primary)
                }
            }
        }
        visibleCards.forEachIndexed { idx, cardId ->
            val isHidden = cardId in hiddenCards
            item(key = "player_card_${cardId.name}") {
                Box(Modifier.fillMaxWidth().animateItem(placementSpec = AppSprings.sortableMove())) {
                    DashboardCard(
                        padding = PaddingValues(vertical = AppSpace.space18), editMode = editMode,
                        isDimmed = editMode && isHidden, wigglePhase = idx.toFloat(),
                        onClick = if (editMode && isHidden) ({ onToggleCardVisibility(cardId) }) else null,
                        onLongClick = enterEdit,
                    ) {
                        when (cardId) {
                            PlayerHomeCardId.RECENT_VIDEOS -> Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                                DashboardCardHeader(
                                    title = stringResource(R.string.player_recent_videos), modifier = Modifier.padding(horizontal = AppSpace.space18), icon = Icons.Rounded.Movie,
                                    trailing = { if (!editMode && state.allVideos.isNotEmpty()) ActionTextPill(stringResource(R.string.player_see_all), onSeeAllVideos) },
                                )
                                if (state.allVideos.isEmpty()) EmptyRailPrompt(stringResource(R.string.player_empty_videos_whitelist_short), stringResource(R.string.player_add_folder)) { if (!editMode) onOpenFolderPicker(MediaFolderKind.VIDEO) }
                                else {
                                    val poster = remember(homeVideoGroups, scrapedVideoMetadata) { homeVideoGroups.any { scrapedVideoMetadata[it.key]?.posterRef != null } }
                                    val mixed = remember(homeVideoGroups) { homeVideoGroups.map { it.coverItem.sourceKey() }.toSet().size > 1 }
                                    LazyRow(contentPadding = PaddingValues(horizontal = AppSpace.space18), horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                                        items(homeVideoGroups, key = { "hv_${it.key}" }) { group ->
                                            val meta = scrapedVideoMetadata[group.key]
                                            VideoPosterRailCard(group, meta, poster, mixed, { if (!editMode) if (group.isSeries || meta != null) onOpenVideoGroup(group) else onPlayVideo(group.coverItem) }, enterEdit)
                                        }
                                    }
                                }
                            }
                            PlayerHomeCardId.MUSIC_PICKS -> Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                                DashboardCardHeader(
                                    title = stringResource(R.string.player_music_picks), modifier = Modifier.padding(horizontal = AppSpace.space18), icon = Icons.Rounded.MusicNote,
                                    trailing = {
                                        if (!editMode && state.allMusic.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                                            PillChip(stringResource(R.string.player_shuffle), true, onShuffleMusic, icon = Icons.Rounded.Shuffle)
                                            ActionTextPill(stringResource(R.string.player_see_all), onSeeAllMusic)
                                        }
                                    },
                                )
                                if (state.allMusic.isEmpty()) EmptyRailPrompt(stringResource(R.string.player_empty_music_whitelist_short), stringResource(R.string.player_add_folder)) { if (!editMode) onOpenFolderPicker(MediaFolderKind.MUSIC) }
                                else {
                                    val mixed = remember(state.allMusic) { state.allMusic.map { it.sourceKey() }.toSet().size > 1 }
                                    LazyRow(contentPadding = PaddingValues(horizontal = AppSpace.space18), horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                                        items(state.allMusic.take(15), key = { "hm_${it.path}" }) { track ->
                                            MusicAlbumRailCard(track, mixed, { if (!editMode) onPlayMusic(track, state.allMusic) }, enterEdit)
                                        }
                                    }
                                }
                            }
                            PlayerHomeCardId.MEDIA_FOLDERS -> Column {
                                DashboardCardHeader(
                                    title = stringResource(R.string.player_media_folders), modifier = Modifier.padding(horizontal = AppSpace.space18), icon = Icons.Rounded.FolderOpen,
                                    trailing = {
                                        if (!editMode) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
                                            if (mediaFolders.isNotEmpty()) ActionTextPill(stringResource(R.string.player_scan_short)) { if (!state.scanProgress.isScanning) onScanAll() }
                                            ActionTextPill(stringResource(R.string.common_add)) { onOpenFolderPicker(MediaFolderKind.BOTH) }
                                        }
                                    },
                                )
                                if (mediaFolders.isEmpty()) Column(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space18, vertical = AppSpace.space12), verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                                    Text(stringResource(R.string.player_folders_empty_desc), style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily).toTabular(), color = scheme.onSurfaceVariant)
                                    FilledTonalButton({ if (!editMode) onOpenFolderPicker(MediaFolderKind.BOTH) }, shape = AppShapes.Full) {
                                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppSpace.space6)); Text(stringResource(R.string.player_add_remote_or_local_folder))
                                    }
                                } else mediaFolders.forEachIndexed { fIdx, folder ->
                                    if (fIdx > 0) HorizontalDivider(Modifier.padding(horizontal = AppSpace.space18), thickness = AppSizes.hairline, color = scheme.outlineVariant.copy(alpha = 0.6f))
                                    val counts = state.folderCounts[MediaLibraryFolderStore.normalizeKey(folder.path)]
                                    val offline = folder.isRemote && folder.connectionId in state.offlineServerIds
                                    MediaFolderRow(folder, counts?.first ?: 0, counts?.second ?: 0, state.scanProgress.isScanning && state.scanProgress.folderLabel == folder.label, offline, { if (!editMode) if (offline) onScanFolder(folder) else onOpenFolderInPlayer(folder) }, enterEdit, { if (!editMode) onScanFolder(folder) }, { if (!editMode) onRemoveFolder(folder.path) })
                                }
                            }
                        }
                    }
                    AnimatedVisibility(editMode, enter = scaleIn(AppSprings.dialog()) + fadeIn(tween(AppDurations.SHORT_MS)), exit = scaleOut(tween(AppDurations.OVERLAY_EXIT_MS)) + fadeOut(tween(AppDurations.FAST_FADE_MS)), modifier = Modifier.align(Alignment.TopEnd).padding(AppSpace.space10)) {
                        EditModeCardOverlay({ onMoveCard(cardId, -1) }, { onMoveCard(cardId, 1) }, if (isHidden) null else ({ onToggleCardVisibility(cardId) }))
                    }
                }
            }
        }
    }
}

private fun FileItem.sourceKey() = if (isRemoteSmb) "r:${remoteProtocol?.name}:$smbConnectionId" else "local"

@Composable
private fun ActionTextPill(label: String, onClick: () -> Unit) = Text(
    label, style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = AppTheme.colorScheme.primary,
    modifier = Modifier.clip(AppShapes.Full).clickable(onClick = onClick).padding(horizontal = AppSpace.space10, vertical = AppSpace.space4),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RailCardFrame(width: Dp, title: String, subtitle: String, onClick: () -> Unit, onLongClick: () -> Unit, artwork: @Composable BoxScope.() -> Unit) {
    Column(Modifier.width(width).combinedClickable(remember { MutableInteractionSource() }, null, onClick = onClick, onLongClick = onLongClick), verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
        Box(Modifier.fillMaxWidth(), content = artwork)
        Text(title, style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = AppTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = AppTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun BoxScope.SourceBadgeOverlay(item: FileItem, show: Boolean) {
    if (show) item.remoteProtocol?.let { TagBadge(it.label, containerColor = Color.Black.copy(alpha = 0.58f), contentColor = Color.White, modifier = Modifier.align(Alignment.TopStart).padding(AppSpace.space6)) }
}

@Composable
private fun VideoPosterRailCard(group: VideoLibraryGroup, metadata: ScrapedVideoMetadata?, posterAspect: Boolean, showSourceBadge: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val item = group.coverItem
    val title = metadata?.title?.takeIf(String::isNotBlank) ?: group.displayName
    val sub = listOfNotNull((metadata?.year ?: group.query.year)?.toString(), if (group.isSeries && group.videos.size > 1) stringResource(R.string.video_episodes_badge, group.videos.size) else metadata?.genres?.firstOrNull() ?: buildMediaItemMeta(item)).joinToString(" · ")
    RailCardFrame(if (posterAspect) 118.dp else 184.dp, title, sub, onClick, onLongClick) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (posterAspect) 2f / 3f else 16f / 9f).clip(AppShapes.Md)) {
            VideoArtworkImage(
                artworkRef = if (posterAspect) metadata?.posterRef else (metadata?.backdropRef ?: metadata?.posterRef),
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                shape = AppShapes.Md,
                maxDimensionPx = 420,
                fallbackItem = item,
            )
            SourceBadgeOverlay(item, showSourceBadge)
            metadata?.rating?.let { VideoRatingBadge(it, Modifier.align(Alignment.TopEnd).padding(AppSpace.space6)) }
        }
    }
}

@Composable
private fun MusicAlbumRailCard(item: FileItem, showSourceBadge: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    RailCardFrame(126.dp, item.displayMediaTitle, item.mediaArtist?.takeIf(String::isNotBlank) ?: item.mediaAlbum?.takeIf(String::isNotBlank) ?: buildMediaItemMeta(item), onClick, onLongClick) {
        Box { FileThumbnail(item, 126.dp, AppShapes.Md); SourceBadgeOverlay(item, showSourceBadge) }
    }
}

@Composable
private fun EmptyRailPrompt(text: String, actionLabel: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space18, vertical = AppSpace.space6), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(text, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = AppTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        TextButton(onAction) { Text(actionLabel) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaFolderRow(folder: MediaLibraryFolder, videoCount: Int, musicCount: Int, isScanning: Boolean, isOffline: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onScan: () -> Unit, onRemove: () -> Unit) {
    val scheme = AppTheme.colorScheme
    val tint = when { isOffline -> AppTheme.status.warning; folder.isRemote -> AppAccents.blue; else -> AppAccents.teal }
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = AppSpace.space18, vertical = AppSpace.space12), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
        Box(Modifier.size(38.dp).clip(AppShapes.badge(38.dp)).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { Icon(if (folder.isRemote) Icons.Rounded.Cloud else Icons.Rounded.Folder, null, tint = tint, modifier = Modifier.size(20.dp)) }
        Column(Modifier.weight(1f)) {
            Text(folder.label, style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val countText = if (isOffline) stringResource(R.string.player_folder_offline) else listOfNotNull(if (folder.matchesVideo() && videoCount > 0) stringResource(R.string.player_videos_count, videoCount) else null, if (folder.matchesMusic() && musicCount > 0) stringResource(R.string.player_tracks_count, musicCount) else null).joinToString(" · ")
            val origin = if (folder.isRemote) "${folder.protocol?.label ?: "Remote"} · ${folder.remotePath.orEmpty().ifBlank { "/" }}" else stringResource(R.string.player_source_local)
            Text(listOfNotNull(origin, countText.takeIf(String::isNotBlank)).joinToString(" · "), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = if (isOffline) AppTheme.status.warning else scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MediaSourceTag(stringResource(folder.kind.labelRes()))
        IconButton(onScan, Modifier.size(32.dp), enabled = !isScanning) { if (isScanning) LoadingIndicator(Modifier.size(18.dp)) else Icon(Icons.Rounded.Refresh, stringResource(R.string.player_scan_now), tint = scheme.primary, modifier = Modifier.size(18.dp)) }
        IconButton(onRemove, Modifier.size(32.dp)) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.common_delete), tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
    }
}
