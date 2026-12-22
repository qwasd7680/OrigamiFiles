package com.origami.files.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.AlbumPalette
import com.origami.files.data.AlbumPaletteExtractor
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.MediaFolderKind
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.MediaLibraryFolderStore
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SortField
import com.origami.files.data.UserPlaylist
import com.origami.files.media.AudioPlayerState
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.DashboardCardHeader
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.StatusPill
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.PlayerHomeCardId
import com.origami.files.ui.theme.ShadowLevel
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.origamiShadow
import java.io.File

// ═══════════════════════════════════════════════════════════════════════════════
//  0. Floating Mini Player Bar (persistent background music in Origami Player)
// ═══════════════════════════════════════════════════════════════════════════════

@Composable
fun PlayerMiniPlayerBar(
    audioState: AudioPlayerState,
    onExpand: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = audioState.currentTrack ?: return
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val progress = if (audioState.durationMs > 0L) {
        (audioState.positionMs.toFloat() / audioState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val albumPal = audioState.resolvedMeta.albumPalette
    val accentTint = albumPal?.let {
        Color(it.glowPrimaryArgb).copy(alpha = if (isDark) 0.24f else 0.12f)
    } ?: audioState.resolvedMeta.ambientColorArgb?.let {
        Color(it).copy(alpha = if (isDark) 0.20f else 0.10f)
    } ?: Color.Transparent
    val progressColor = if (isDark && albumPal != null) Color(albumPal.accentArgb) else scheme.primary

    GlassSurface(
        shape = AppShapes.Xl,
        preset = GlassPreset.REGULAR,
        modifier = modifier
            .widthIn(max = AppSizes.navMaxWidth + 40.dp)
            .fillMaxWidth()
            .clickable(onClick = onExpand),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(accentTint),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = AppSpace.space10, end = AppSpace.space6, top = AppSpace.space8, bottom = AppSpace.space6),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
            ) {
                val bmp = audioState.resolvedMeta.artworkBitmap
                if (bmp != null) {
                    val img = remember(bmp) { bmp.asImageBitmap() }
                    Image(
                        bitmap = img,
                        contentDescription = audioState.displayTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(AppShapes.Sm),
                    )
                } else {
                    FileThumbnail(
                        item = track,
                        size = 42.dp,
                        shape = AppShapes.Sm,
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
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
                        style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(onClick = onTogglePlay, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(if (audioState.isPlaying) R.string.media_pause else R.string.media_play),
                        tint = scheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }

                if (audioState.tracks.size > 1) {
                    IconButton(onClick = onNext, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.media_next),
                            tint = scheme.onSurface,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                IconButton(onClick = onStop, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (audioState.durationMs > 0L) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = progressColor,
                    trackColor = scheme.onSurface.copy(alpha = 0.08f),
                )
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
    onPlayMusic: (FileItem, List<FileItem>) -> Unit,
    onShuffleMusic: () -> Unit,
    onSeeAllVideos: () -> Unit,
    onSeeAllMusic: () -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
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
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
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
                            padding = PaddingValues(vertical = AppSpace.space16),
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
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = AppSpace.space18),
                                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                                    ) {
                                        items(state.allVideos.take(12), key = { "hv_${it.path}" }) { video ->
                                            VideoPosterRailCard(
                                                item = video,
                                                onClick = { if (!editMode) onPlayVideo(video) },
                                                onLongClick = enterEditMode,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        PlayerHomeCardId.MUSIC_PICKS -> DashboardCard(
                            padding = PaddingValues(vertical = AppSpace.space16),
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
                                                        .background(scheme.primaryContainer.copy(alpha = 0.7f))
                                                        .clickable(onClick = onShuffleMusic)
                                                        .padding(horizontal = AppSpace.space10, vertical = AppSpace.space4),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Shuffle,
                                                        contentDescription = null,
                                                        tint = scheme.onPrimaryContainer,
                                                        modifier = Modifier.size(14.dp),
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.player_shuffle),
                                                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                        color = scheme.onPrimaryContainer,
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
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = AppSpace.space18),
                                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                                    ) {
                                        items(picks, key = { "hm_${it.path}" }) { track ->
                                            MusicAlbumRailCard(
                                                item = track,
                                                onClick = { if (!editMode) onPlayMusic(track, state.allMusic) },
                                                onLongClick = enterEditMode,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        PlayerHomeCardId.MEDIA_FOLDERS -> DashboardCard(
                            padding = PaddingValues(vertical = AppSpace.space14),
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
                                            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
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
                                        MediaFolderRow(
                                            folder = folder,
                                            videoCount = counts?.first ?: 0,
                                            musicCount = counts?.second ?: 0,
                                            isScanning = state.scanProgress.isScanning && state.scanProgress.folderLabel == folder.label,
                                            onClick = { if (!editMode) onOpenFolderInPlayer(folder) },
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

@Composable
private fun ScanProgressBanner(
    progress: PlayerScanProgress,
    onCancel: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    DashboardCard(
        padding = PaddingValues(horizontal = AppSpace.space16, vertical = AppSpace.space12),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.2.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (progress.isReadingTags) {
                        stringResource(R.string.player_reading_tags_title, progress.folderLabel.orEmpty())
                    } else {
                        stringResource(R.string.player_scanning_folder, progress.folderLabel.orEmpty())
                    },
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (progress.isReadingTags) {
                        stringResource(R.string.player_reading_tags_stats, progress.taggedCount, progress.tagTotalCount)
                    } else {
                        stringResource(R.string.player_scanning_stats, progress.scannedDirs, progress.discoveredMedia)
                    },
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.player_stop_scan))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoPosterRailCard(
    item: FileItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    val scheme = AppTheme.colorScheme
    Column(
        modifier = Modifier
            .width(184.dp)
            .combinedClickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            FileThumbnail(
                item = item,
                size = null,
                shape = AppShapes.Md,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f),
            )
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
            style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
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
            style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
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
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onScan: () -> Unit,
    onRemove: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val iconColor = if (folder.isRemote) AppAccents.blue else AppAccents.teal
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
                .clip(AppShapes.Sm)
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
            val countText = buildList {
                if (folder.matchesVideo() && videoCount > 0) add(stringResource(R.string.player_videos_count, videoCount))
                if (folder.matchesMusic() && musicCount > 0) add(stringResource(R.string.player_tracks_count, musicCount))
            }.joinToString(" · ")
            val originText = if (folder.isRemote) {
                "${folder.protocol?.label ?: "Remote"} · ${folder.remotePath.orEmpty().ifBlank { "/" }}"
            } else {
                stringResource(R.string.player_source_local)
            }
            Text(
                text = listOfNotNull(originText, countText.takeIf { it.isNotBlank() }).joinToString(" · "),
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        MediaSourceTag(label = stringResource(folder.kind.labelRes()))
        IconButton(onClick = onScan, enabled = !isScanning, modifier = Modifier.size(32.dp)) {
            if (isScanning) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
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
                            folders = videoFolders,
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

private data class MusicGroupBucket(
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
    var searchOpen by remember { mutableStateOf(false) }
    var viewMode by remember { mutableStateOf(MusicViewMode.TRACKS) }
    var selectedGroupKey by remember { mutableStateOf<String?>(null) }

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var renamingPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }
    var deletingPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }
    var addToPlaylistTrackPath by remember { mutableStateOf<String?>(null) }
    var pickingTracksForPlaylist by remember { mutableStateOf<UserPlaylist?>(null) }

    val unknownAlbumLabel = stringResource(R.string.player_unknown_album)
    val unknownArtistLabel = stringResource(R.string.player_unknown_artist)

    BackHandler(enabled = selectedGroupKey != null) {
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
                                folders = musicFolders,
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

@Composable
private fun MusicViewModeChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (selected) scheme.primaryContainer else Color.Transparent,
        animationSpec = tween(220, easing = AppEasing.standard),
        label = "modeChipBg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        animationSpec = tween(200, easing = AppEasing.standard),
        label = "modeChipFg",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.1f else 1f,
        animationSpec = AppSprings.cardPress(),
        label = "modeChipIconScale",
    )
    Row(
        modifier = modifier
            .clip(AppShapes.Full)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = AppSpace.space7, horizontal = AppSpace.space12),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier
                .size(14.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                },
        )
        Spacer(Modifier.width(AppSpace.space4))
        Text(
            text = label,
            style = AppText.CAPTION1.style(emphasized = selected, fontFamily = AppTheme.fontFamily),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun AlbumGridCard(
    bucket: MusicGroupBucket,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    with(sharedTransitionScope) {
        DashboardCard(
            modifier = modifier,
            padding = PaddingValues(0.dp),
            clipContent = true,
            onClick = onClick,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Edge-to-edge square cover with subtle corner scrim + quick play button
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .sharedElement(
                            sharedContentState = rememberSharedContentState(key = "cover_${bucket.key}"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = { _, _ -> spring(dampingRatio = 0.84f, stiffness = 360f) },
                        ),
                ) {
                    if (bucket.coverItem != null) {
                        FileThumbnail(
                            item = bucket.coverItem,
                            size = null,
                            shape = androidx.compose.ui.graphics.RectangleShape,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(scheme.primaryContainer.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Album, null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(44.dp))
                        }
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(54.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.36f)),
                                ),
                            ),
                    )
                    // Floating translucent play button (plays entire album immediately)
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(AppSpace.space8)
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(
                                if (isDark) Color.Black.copy(alpha = 0.52f)
                                else Color.White.copy(alpha = 0.90f),
                            )
                            .border(
                                0.75.dp,
                                if (isDark) Color.White.copy(alpha = 0.22f)
                                else Color.Black.copy(alpha = 0.06f),
                                CircleShape,
                            )
                            .clickable(onClick = onPlay),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.player_play_all),
                            tint = if (isDark) Color.White else scheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                // Album title + [track count on LEFT (never truncated) | scrolling marquee artist on RIGHT]
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space12, vertical = AppSpace.space10),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
                ) {
                    Text(
                        text = bucket.title,
                        style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.sharedBounds(
                            sharedContentState = rememberSharedContentState(key = "title_${bucket.key}"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = { _, _ -> spring(dampingRatio = 0.86f, stiffness = 360f) },
                        ),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    ) {
                        Text(
                            text = stringResource(R.string.player_tracks_count, bucket.tracks.size),
                            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.primary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(AppShapes.Full)
                                .background(scheme.primaryContainer.copy(alpha = if (isDark) 0.48f else 0.65f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Text(
                            text = bucket.subtitle,
                            style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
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
            }
        }
    }
}

private val ARTIST_SPLIT_REGEX = Regex("\\s*(?:/|;|、|\\s+&\\s+)\\s*")
private val LOSSLESS_EXTENSIONS = setOf("flac", "alac", "wav", "aiff", "aif", "ape", "dsf", "dff", "wv")

internal fun splitArtistNames(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.split(ARTIST_SPLIT_REGEX)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }
}

internal fun extractContributingArtists(tracks: List<FileItem>): List<Pair<String, Int>> {
    val counts = linkedMapOf<String, Int>()
    for (track in tracks) {
        val names = splitArtistNames(track.mediaArtist)
        for (name in names) {
            val existingKey = counts.keys.firstOrNull { it.equals(name, ignoreCase = true) } ?: name
            counts[existingKey] = (counts[existingKey] ?: 0) + 1
        }
    }
    return counts.entries
        .sortedByDescending { it.value }
        .map { it.key to it.value }
}

@Composable
private fun AlbumStatsStrip(
    trackCount: Int,
    totalDurationMs: Long,
    year: Int?,
) {
    val scheme = AppTheme.colorScheme
    DashboardCard(
        padding = PaddingValues(horizontal = AppSpace.space12, vertical = AppSpace.space12),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AlbumStatCell(
                value = trackCount.toString(),
                label = stringResource(R.string.player_stat_tracks),
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .width(AppSizes.hairline)
                    .height(28.dp)
                    .background(scheme.outlineVariant.copy(alpha = 0.65f)),
            )
            AlbumStatCell(
                value = if (totalDurationMs > 0L) FileFormatters.formatDuration(totalDurationMs) else "--:--",
                label = stringResource(R.string.player_stat_duration),
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .width(AppSizes.hairline)
                    .height(28.dp)
                    .background(scheme.outlineVariant.copy(alpha = 0.65f)),
            )
            AlbumStatCell(
                value = year?.toString() ?: "--",
                label = stringResource(R.string.player_stat_year),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AlbumStatCell(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurface,
            maxLines = 1,
        )
        Text(
            text = label,
            style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun AlbumDetailTrackRow(
    index: Int,
    item: FileItem,
    isActive: Boolean,
    onClick: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    val isLossless = item.extension.lowercase() in LOSSLESS_EXTENSIONS
    val qualityBadge = if (isLossless) "SQ" else item.extension.uppercase().takeIf { it.isNotBlank() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpace.space14, vertical = AppSpace.space12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        Box(
            modifier = Modifier.width(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (isActive) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                Text(
                    text = (item.trackNumber ?: index).toString(),
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = item.displayMediaTitle,
                style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = if (isActive) scheme.primary else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isLossless) {
                    Text(
                        text = "SQ",
                        style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.primary,
                        modifier = Modifier
                            .clip(AppShapes.Xs)
                            .background(scheme.primaryContainer.copy(alpha = 0.72f))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
                item.mediaArtist?.takeIf { it.isNotBlank() }?.let { artist ->
                    Text(
                        text = artist,
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
        }
        item.durationMs?.takeIf { it > 0L }?.let { dur ->
            Text(
                text = FileFormatters.formatDuration(dur),
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = if (isActive) scheme.primary else scheme.onSurfaceVariant,
            )
        }
        if (onAddToPlaylist != null) {
            IconButton(onClick = onAddToPlaylist, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.player_add_to_playlist),
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun MusicGroupListCard(
    bucketKey: String,
    title: String,
    subtitle: String,
    coverItem: FileItem?,
    circularCover: Boolean,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onClick: () -> Unit,
    onPlay: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    with(sharedTransitionScope) {
        DashboardCard(
            padding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space10),
            onClick = onClick,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
            ) {
                val coverShape = if (circularCover) CircleShape else AppShapes.Sm
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .sharedElement(
                            sharedContentState = rememberSharedContentState(key = "cover_$bucketKey"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = { _, _ -> spring(dampingRatio = 0.84f, stiffness = 360f) },
                        )
                        .clip(coverShape),
                ) {
                    if (coverItem != null) {
                        FileThumbnail(
                            item = coverItem,
                            size = 50.dp,
                            shape = coverShape,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(scheme.primaryContainer.copy(alpha = 0.72f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                contentDescription = null,
                                tint = scheme.onPrimaryContainer,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.sharedBounds(
                            sharedContentState = rememberSharedContentState(key = "title_$bucketKey"),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = { _, _ -> spring(dampingRatio = 0.86f, stiffness = 360f) },
                        ),
                    )
                    Text(
                        text = subtitle,
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onPlay, modifier = Modifier.size(36.dp)) {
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
private fun MusicTrackRow(
    item: FileItem,
    isActive: Boolean,
    onClick: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space10),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        FileThumbnail(
            item = item,
            size = 48.dp,
            shape = AppShapes.Sm,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = item.displayMediaTitle,
                style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = if (isActive) scheme.primary else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildMusicTrackSubtitle(item),
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        item.durationMs?.takeIf { it > 0L }?.let { dur ->
            Text(
                text = FileFormatters.formatDuration(dur),
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
            )
        }
        if (onAddToPlaylist != null) {
            IconButton(onClick = onAddToPlaylist, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    contentDescription = stringResource(R.string.player_add_to_playlist),
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (onRemoveFromPlaylist != null) {
            IconButton(onClick = onRemoveFromPlaylist, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.player_playlist_remove_track),
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun PlaylistNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    val scheme = AppTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.player_playlist_name_hint)) },
                shape = AppShapes.Md,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = scheme.primary,
                    unfocusedBorderColor = scheme.outlineVariant,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim()) },
                enabled = name.isNotBlank(),
                shape = AppShapes.Full,
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTrackToPlaylistSheet(
    playlists: List<UserPlaylist>,
    trackPath: String,
    onSelectPlaylist: (String) -> Unit,
    onCreateAndAdd: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    var showNewInput by remember { mutableStateOf(playlists.isEmpty()) }
    var newName by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = AppShapes.SheetTop,
        containerColor = currentSurfaceColor(SurfaceLevel.CARD),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = AppSpace.space20, vertical = AppSpace.space8),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            Text(
                text = stringResource(R.string.player_add_to_playlist),
                style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
            )

            if (showNewInput) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.player_playlist_name_hint)) },
                        shape = AppShapes.Md,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { onCreateAndAdd(newName.trim()) },
                        enabled = newName.isNotBlank(),
                        shape = AppShapes.Full,
                    ) {
                        Text(stringResource(R.string.player_playlist_create))
                    }
                }
            } else {
                FilledTonalButton(
                    onClick = { showNewInput = true },
                    shape = AppShapes.Full,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(AppSpace.space6))
                    Text(stringResource(R.string.player_playlist_new))
                }
            }

            if (playlists.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    items(playlists, key = { it.id }) { pl ->
                        val alreadyIn = trackPath in pl.trackPaths
                        DashboardCard(
                            padding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space10),
                            onClick = { onSelectPlaylist(pl.id) },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(AppShapes.Sm)
                                        .background(scheme.primaryContainer.copy(alpha = 0.7f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (alreadyIn) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.PlaylistPlay,
                                        contentDescription = null,
                                        tint = scheme.onPrimaryContainer,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pl.name,
                                        style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(R.string.player_tracks_count, pl.trackPaths.size),
                                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(AppSpace.space8))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistTracksPickerSheet(
    playlist: UserPlaylist,
    allTracks: List<FileItem>,
    onConfirmAdd: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val existing = remember(playlist.trackPaths) { playlist.trackPaths.toSet() }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }

    val filtered = remember(allTracks, query, existing) {
        val q = query.trim()
        allTracks.filter { item ->
            item.path !in existing && (
                q.isEmpty() ||
                    item.displayMediaTitle.contains(q, ignoreCase = true) ||
                    item.mediaArtist?.contains(q, ignoreCase = true) == true ||
                    item.mediaAlbum?.contains(q, ignoreCase = true) == true
                )
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = AppShapes.SheetTop,
        containerColor = currentSurfaceColor(SurfaceLevel.CARD),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = AppSpace.space20, vertical = AppSpace.space8),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.player_playlist_add_songs),
                    style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
                Button(
                    onClick = { onConfirmAdd(selected.toList()) },
                    enabled = selected.isNotEmpty(),
                    shape = AppShapes.Full,
                ) {
                    Text(stringResource(R.string.player_playlist_confirm_add, selected.size))
                }
            }

            PlayerSearchField(
                query = query,
                placeholder = stringResource(R.string.player_search_music),
                onQueryChange = { query = it },
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
            ) {
                items(filtered, key = { it.path }) { track ->
                    val checked = track.path in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppShapes.Md)
                            .background(if (checked) scheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
                            .clickable {
                                selected = if (checked) selected - track.path else selected + track.path
                            }
                            .padding(horizontal = AppSpace.space10, vertical = AppSpace.space8),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(if (checked) scheme.primary else Color.Transparent)
                                .border(1.5.dp, if (checked) scheme.primary else scheme.outlineVariant, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (checked) {
                                Icon(Icons.Rounded.Check, null, tint = scheme.onPrimary, modifier = Modifier.size(15.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.displayMediaTitle,
                                style = AppText.BODY.style(emphasized = checked, fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildMusicTrackSubtitle(track),
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(AppSpace.space8))
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  4. Add / Manage Whitelist Remote & Local Media Folders Sheet
// ═══════════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddMediaFolderSheet(
    pickerState: FolderPickerState,
    savedFolders: List<MediaLibraryFolder>,
    folderCounts: Map<String, Pair<Int, Int>>,
    remoteServers: List<SmbConnectionConfig>,
    onSwitchMode: (Boolean) -> Unit,
    onSelectServer: (SmbConnectionConfig) -> Unit,
    onAddRemoteServer: () -> Unit,
    onEnterFolder: (FileItem) -> Unit,
    onNavigateUp: () -> Unit,
    onRetry: () -> Unit,
    onConfirmAdd: (MediaFolderKind) -> Unit,
    onScanFolder: (MediaLibraryFolder) -> Unit,
    onCycleFolderKind: (MediaLibraryFolder) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedKind by remember(pickerState.defaultKind, pickerState.isOpen) {
        mutableStateOf(pickerState.defaultKind)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = AppSpace.space16)
                .padding(bottom = AppSpace.space20),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            Text(
                text = stringResource(R.string.player_manage_folders),
                style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
            )

            // Existing whitelisted media folders
            if (savedFolders.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.Md)
                        .background(currentSurfaceColor(SurfaceLevel.CARD))
                        .padding(vertical = AppSpace.space6),
                ) {
                    Text(
                        text = stringResource(R.string.player_added_folders_count, savedFolders.size),
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = AppSpace.space14, vertical = AppSpace.space4),
                    )
                    savedFolders.take(5).forEachIndexed { idx, folder ->
                        if (idx > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = AppSpace.space14),
                                thickness = AppSizes.hairline,
                                color = scheme.outlineVariant.copy(alpha = 0.5f),
                            )
                        }
                        val counts = folderCounts[MediaLibraryFolderStore.normalizeKey(folder.path)]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = AppSpace.space14, vertical = AppSpace.space8),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        ) {
                            Icon(
                                imageVector = if (folder.isRemote) Icons.Rounded.Cloud else Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = if (folder.isRemote) AppAccents.blue else AppAccents.teal,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = folder.label,
                                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (counts != null && (counts.first > 0 || counts.second > 0)) {
                                    Text(
                                        text = stringResource(R.string.player_home_subtitle, counts.first, counts.second),
                                        style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                text = stringResource(folder.kind.labelRes()),
                                style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.primary,
                                modifier = Modifier
                                    .clip(AppShapes.Full)
                                    .background(scheme.primaryContainer.copy(alpha = 0.6f))
                                    .clickable { onCycleFolderKind(folder) }
                                    .padding(horizontal = AppSpace.space8, vertical = 3.dp),
                            )
                            IconButton(
                                onClick = { onScanFolder(folder) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.player_scan_now),
                                    tint = scheme.primary,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                            IconButton(
                                onClick = { onRemoveFolder(folder.path) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.common_delete),
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Remote vs Local mode segmented switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.Full)
                    .background(currentSurfaceColor(SurfaceLevel.CARD))
                    .padding(AppSpace.space4),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
            ) {
                PickerSegmentChip(
                    label = stringResource(R.string.player_picker_remote),
                    icon = Icons.Rounded.Cloud,
                    selected = pickerState.isRemote,
                    onClick = { onSwitchMode(true) },
                    modifier = Modifier.weight(1f),
                )
                PickerSegmentChip(
                    label = stringResource(R.string.player_picker_local),
                    icon = Icons.Rounded.PhoneAndroid,
                    selected = !pickerState.isRemote,
                    onClick = { onSwitchMode(false) },
                    modifier = Modifier.weight(1f),
                )
            }

            // Remote server chips OR quick local whitelist shortcuts
            if (pickerState.isRemote) {
                if (remoteServers.isEmpty()) {
                    DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(30.dp),
                            )
                            Text(
                                text = stringResource(R.string.player_no_remote_servers),
                                style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                            Button(onClick = onAddRemoteServer, shape = AppShapes.Full) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(AppSpace.space6))
                                Text(stringResource(R.string.remote_title_add))
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        remoteServers.forEach { server ->
                            val selected = pickerState.selectedServer?.id == server.id
                            SelectablePillChip(
                                label = "${server.protocol.label} · ${server.displayLabel}",
                                selected = selected,
                                onClick = { onSelectServer(server) },
                            )
                        }
                        SelectablePillChip(
                            label = "+ ${stringResource(R.string.player_add_server_short)}",
                            selected = false,
                            onClick = onAddRemoteServer,
                        )
                    }
                }
            } else if (pickerState.quickLocalFolders.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    pickerState.quickLocalFolders.forEach { dir ->
                        SelectablePillChip(
                            label = dir.name,
                            selected = pickerState.currentLocalPath.trimEnd('/') == dir.path.trimEnd('/'),
                            onClick = { onEnterFolder(dir) },
                        )
                    }
                }
            }

            // Directory browser area
            val canBrowse = !pickerState.isRemote || pickerState.selectedServer != null
            if (canBrowse) {
                val displayPath = if (pickerState.isRemote) {
                    val srv = pickerState.selectedServer?.displayLabel.orEmpty()
                    if (pickerState.currentRemotePath.isBlank()) "$srv /" else "$srv / ${pickerState.currentRemotePath}"
                } else {
                    pickerState.currentLocalPath
                }
                val canGoUp = if (pickerState.isRemote) {
                    pickerState.currentRemotePath.isNotEmpty()
                } else {
                    pickerState.currentLocalPath.count { it == '/' } > 3
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.Md)
                        .background(currentSurfaceColor(SurfaceLevel.CARD))
                        .padding(horizontal = AppSpace.space10, vertical = AppSpace.space8),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    if (canGoUp) {
                        IconButton(onClick = onNavigateUp, modifier = Modifier.size(30.dp)) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.common_back),
                                tint = scheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        Icon(
                            imageVector = if (pickerState.isRemote) Icons.Rounded.Cloud else Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = displayPath,
                        style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Child directory list
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 132.dp, max = 224.dp)
                        .clip(AppShapes.Md)
                        .background(currentSurfaceColor(SurfaceLevel.CARD)),
                ) {
                    when {
                        pickerState.isLoading -> {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(28.dp),
                                strokeWidth = 2.5.dp,
                            )
                        }
                        pickerState.error != null -> {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(AppSpace.space16),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            ) {
                                Text(
                                    text = pickerState.error,
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(onClick = onRetry) {
                                    Text(stringResource(R.string.common_retry))
                                }
                            }
                        }
                        pickerState.folders.isEmpty() -> {
                            Text(
                                text = stringResource(R.string.player_picker_no_subfolders),
                                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.Center),
                            )
                        }
                        else -> {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                items(pickerState.folders, key = { "pk_${it.path}" }) { dir ->
                                    SubfolderItemRow(
                                        name = dir.name,
                                        subtitle = null,
                                        onClick = { onEnterFolder(dir) },
                                    )
                                }
                            }
                        }
                    }
                }

                // Folder category selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.player_folder_type),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                    MediaFolderKind.entries.forEach { kind ->
                        SelectablePillChip(
                            label = stringResource(kind.labelRes()),
                            selected = selectedKind == kind,
                            onClick = { selectedKind = kind },
                        )
                    }
                }

                // Confirm add & recursively scan current folder
                Button(
                    onClick = { onConfirmAdd(selectedKind) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = AppShapes.Full,
                    contentPadding = PaddingValues(vertical = AppSpace.space12),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(AppSpace.space6))
                    Text(
                        text = stringResource(R.string.player_add_and_scan_folder),
                        style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    )
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Shared Helper Composables
// ═══════════════════════════════════════════════════════════════════════════════

@Composable
private fun MediaSourceChipRow(
    selectedKey: String,
    showLocalChip: Boolean,
    localLabel: String,
    folders: List<MediaLibraryFolder>,
    onSelectSource: (String) -> Unit,
    onAddFolder: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
    ) {
        SelectablePillChip(
            label = stringResource(R.string.player_source_all),
            selected = selectedKey == PlayerBrowseState.SOURCE_ALL,
            onClick = { onSelectSource(PlayerBrowseState.SOURCE_ALL) },
        )
        if (showLocalChip) {
            SelectablePillChip(
                label = localLabel,
                selected = selectedKey == PlayerBrowseState.SOURCE_LOCAL,
                onClick = { onSelectSource(PlayerBrowseState.SOURCE_LOCAL) },
            )
        }
        folders.forEach { folder ->
            val key = MediaLibraryFolderStore.normalizeKey(folder.path)
            val prefix = if (folder.isRemote) "${folder.protocol?.label ?: "NAS"} · " else ""
            SelectablePillChip(
                label = "$prefix${folder.label}",
                selected = selectedKey == key,
                onClick = { onSelectSource(key) },
            )
        }
        SelectablePillChip(
            label = "+ ${stringResource(R.string.player_add_folder_short)}",
            selected = false,
            onClick = onAddFolder,
        )
    }
}

@Composable
private fun SelectablePillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val bg = if (selected) scheme.primary else currentSurfaceColor(SurfaceLevel.CARD)
    val fg = if (selected) scheme.onPrimary else scheme.onSurface
    Box(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(bg)
            .then(
                if (!selected) Modifier.border(AppSizes.hairline, scheme.outlineVariant.copy(alpha = 0.7f), AppShapes.Full)
                else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpace.space14, vertical = AppSpace.space7),
    ) {
        Text(
            text = label,
            style = AppText.FOOTNOTE.style(emphasized = selected, fontFamily = AppTheme.fontFamily),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun PickerSegmentChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val bg = if (selected) scheme.primaryContainer else Color.Transparent
    val fg = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant
    Row(
        modifier = modifier
            .clip(AppShapes.Full)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = AppSpace.space8),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(AppSpace.space6))
        Text(
            text = label,
            style = AppText.FOOTNOTE.style(emphasized = selected, fontFamily = AppTheme.fontFamily),
            color = fg,
        )
    }
}

@Composable
private fun SubfolderItemRow(
    name: String,
    subtitle: String?,
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpace.space14, vertical = AppSpace.space10),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(AppShapes.Sm)
                .background(scheme.primaryContainer.copy(alpha = 0.65f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun PlayerSearchField(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(placeholder) },
        singleLine = true,
        shape = AppShapes.Full,
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_clear))
                }
            }
        } else null,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = currentSurfaceColor(SurfaceLevel.CARD),
            unfocusedContainerColor = currentSurfaceColor(SurfaceLevel.CARD),
            focusedBorderColor = scheme.primary,
            unfocusedBorderColor = scheme.outlineVariant.copy(alpha = 0.6f),
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun MediaSourceTag(label: String) {
    val scheme = AppTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(scheme.surfaceVariant.copy(alpha = 0.7f))
            .padding(horizontal = AppSpace.space8, vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
        )
    }
}

private fun MediaFolderKind.labelRes(): Int = when (this) {
    MediaFolderKind.BOTH -> R.string.player_kind_both
    MediaFolderKind.VIDEO -> R.string.player_kind_video
    MediaFolderKind.MUSIC -> R.string.player_kind_music
}

private fun parentFolderDisplayName(item: FileItem): String? = if (item.isRemoteSmb) {
    item.smbRelativePath.orEmpty().substringBeforeLast('/', "").substringAfterLast('/').takeIf { it.isNotBlank() }
} else {
    File(item.path).parentFile?.name?.takeIf { it.isNotBlank() }
}

private fun buildMediaItemMeta(item: FileItem): String = buildList {
    val ext = item.extension.uppercase()
    if (ext.isNotBlank()) add(ext)
    if (item.sizeBytes > 0L) add(FileFormatters.formatBytes(item.sizeBytes))
    item.remoteProtocol?.let { add(it.label) }
}.joinToString(" · ")

private fun buildMediaItemMetaWithFolder(item: FileItem): String = buildList {
    parentFolderDisplayName(item)?.let { add(it) }
    val ext = item.extension.uppercase()
    if (ext.isNotBlank()) add(ext)
    if (item.sizeBytes > 0L) add(FileFormatters.formatBytes(item.sizeBytes))
    item.remoteProtocol?.let { add(it.label) }
}.joinToString(" · ")

private fun buildMusicTrackSubtitle(item: FileItem): String {
    val artist = item.mediaArtist?.takeIf { it.isNotBlank() }
    val album = item.mediaAlbum?.takeIf { it.isNotBlank() }
    if (artist != null || album != null) {
        return buildList {
            artist?.let { add(it) }
            album?.let { add(it) }
            val ext = item.extension.uppercase()
            if (ext.isNotBlank()) add(ext)
        }.joinToString(" · ")
    }
    return buildMediaItemMetaWithFolder(item)
}
