package com.origami.files.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.data.archive.ArchiveFormat
import com.origami.files.data.BrowserNavigationPolicy
import com.origami.files.data.ClipboardMode
import com.origami.files.data.ClipboardState
import com.origami.files.data.FileItem
import com.origami.files.data.PinnedFolder
import com.origami.files.data.PinnedFolderStore
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SortField
import com.origami.files.data.StorageScanPruner
import com.origami.files.data.matchingNames
import com.origami.files.ui.components.ConfirmDeleteDialog
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.ErrorStateView
import com.origami.files.ui.components.FileGridCell
import com.origami.files.ui.components.FileRow
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.LazyGroupedRowContainer
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.OrigamiSearchField
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.TextInputDialog
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.toTabular
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    state: BrowserState,
    rootPath: String,
    rootModeEnabled: Boolean,
    smbConnections: List<SmbConnectionConfig>,
    pinnedFolders: List<PinnedFolder> = emptyList(),
    onAddPinnedFolder: (PinnedFolder) -> Unit = {},
    onTogglePinnedFolder: (PinnedFolder) -> Unit = {},
    onRemovePinnedFolder: (String) -> Unit = {},
    onMovePinnedFolder: (Int, Int) -> Unit = { _, _ -> },
    gridView: Boolean,
    sortField: SortField,
    sortAscending: Boolean,
    clipboard: ClipboardState?,
    onNavigateUp: () -> Unit,
    onOpenDirectory: (String) -> Unit,
    onJumpToPath: suspend (String) -> Boolean,
    onSwitchSourceDirectory: (String) -> Unit = onOpenDirectory,
    onOpenZipEntry: (String, String) -> Unit,
    onOpenSmb: (SmbConnectionConfig, String) -> Unit,
    onEditSmb: (SmbConnectionConfig) -> Unit,
    onAddSmb: () -> Unit,
    onRefresh: () -> Unit,
    onToggleGridView: () -> Unit,
    onSetSort: (SortField, Boolean) -> Unit,
    onSearchActiveChange: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenItem: (FileItem, List<FileItem>) -> Unit,
    onToggleSelect: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onShowDetails: (FileItem) -> Unit,
    onCreateFolder: (String) -> Unit,
    onCreateTextFile: (String) -> Unit,
    onRenameItem: (FileItem, String) -> Unit,
    onUploadFiles: (List<Uri>) -> Unit,
    onDownloadSmbItem: (FileItem) -> Unit,
    onDownloadSelectedSmb: (List<String>) -> Unit = {},
    onCopySelected: (List<String>) -> Unit,
    onMoveSelected: (List<String>) -> Unit,
    onShareSelected: (List<String>) -> Unit,
    onOpenQuickShare: (() -> Unit)?,
    onShareNearby: ((List<String>) -> Unit)?,
    onCompressSelected: (List<String>, String) -> Unit,
    onExtractSelected: (List<FileItem>) -> Unit,
    onDeleteSelected: (List<String>) -> Unit,
    onPasteHere: () -> Unit,
    onClearClipboard: () -> Unit,
    onExtractZipHere: () -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    gridState: LazyGridState = rememberLazyGridState(),
    lastAppliedLocationKey: String = "",
    onLocationScrollApplied: (String) -> Unit = {},
    getSavedScrollPosition: (locationKey: String, isGrid: Boolean) -> BrowserScrollPosition = { _, _ ->
        BrowserScrollPosition()
    },
    onSaveScrollPosition: (locationKey: String, isGrid: Boolean, index: Int, offset: Int) -> Unit = { _, _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val filteredItems = remember(state.items, state.searchQuery) { state.items.matchingNames(state.searchQuery) }
    val folders = remember(filteredItems) { filteredItems.filter { it.isDirectory } }
    val files = remember(filteredItems) { filteredItems.filter { !it.isDirectory } }

    LaunchedEffect(state.loadedLocationKey, state.locationKey, state.isLoading, gridView) {
        val settled = state.loadedLocationKey
        if (settled.isEmpty() || settled != state.locationKey || state.isLoading) return@LaunchedEffect
        if (lastAppliedLocationKey != settled) {
            val saved = getSavedScrollPosition(settled, gridView)
            if (gridView) {
                gridState.scrollToItem(
                    index = saved.index.coerceIn(0, (filteredItems.size - 1).coerceAtLeast(0)),
                    scrollOffset = saved.offset.coerceAtLeast(0),
                )
            } else {
                val total = folders.size +
                    files.size +
                    (if (folders.isNotEmpty()) 1 else 0) +
                    (if (files.isNotEmpty()) 1 else 0)
                listState.scrollToItem(
                    index = saved.index.coerceIn(0, (total - 1).coerceAtLeast(0)),
                    scrollOffset = saved.offset.coerceAtLeast(0),
                )
            }
            onLocationScrollApplied(settled)
        }
        snapshotFlow {
            if (gridView) gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
            else listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { (idx, off) ->
            if (state.searchQuery.isEmpty() && state.items.isNotEmpty()) {
                onSaveScrollPosition(settled, gridView, idx, off)
            }
        }
    }

    val isScrolled by remember(gridView, listState, gridState) {
        derivedStateOf {
            if (gridView) gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 20
            else listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 20
        }
    }
    var uploadLocation by rememberSaveable { mutableStateOf<String?>(null) }
    val uploadPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { docs ->
        if (docs.isNotEmpty() && state.inSmbMode && uploadLocation == state.locationKey) onUploadFiles(docs)
        uploadLocation = null
    }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showPathDialog by rememberSaveable(state.locationKey) { mutableStateOf(false) }
    var showCreateMenu by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    var showNewFile by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showCompress by remember { mutableStateOf(false) }
    var quickActionItem by remember { mutableStateOf<FileItem?>(null) }
    var renameTarget by remember { mutableStateOf<FileItem?>(null) }
    var deleteSingleTarget by remember { mutableStateOf<FileItem?>(null) }
    var showManagePinned by remember { mutableStateOf(false) }

    val subtitleText = buildString {
        val prefix = when {
            state.activeSmbConfig != null -> "${state.activeSmbConfig.protocol.label} · "
            state.isRootBrowsing -> "ROOT · "
            state.activeZipPath != null -> (ArchiveFormat.fromName(state.activeZipPath)?.label ?: "ZIP") + " · "
            else -> ""
        }
        append(
            if (prefix.isEmpty()) stringResource(R.string.common_items_count, filteredItems.size)
            else stringResource(R.string.browser_subtitle_items, prefix, filteredItems.size),
        )
        if (state.isNumericSortActive) append(stringResource(R.string.browser_subtitle_numeric))
    }

    Box(modifier.fillMaxSize().background(currentSurfaceColor(SurfaceLevel.PAGE))) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            AnimatedContent(
                targetState = state.inSelectionMode,
                transitionSpec = {
                    val enter = fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) +
                        slideInVertically(tween(AppDurations.OVERLAY_ENTER_MS)) {
                            if (targetState) -it / 4 else it / 4
                        }
                    val exit = fadeOut(tween(AppDurations.ICON_EXIT_MS)) +
                        slideOutVertically(tween(AppDurations.ICON_EXIT_MS)) {
                            if (targetState) it / 4 else -it / 4
                        }
                    enter togetherWith exit
                },
                label = "browserTopBar",
            ) { inSelect ->
                if (inSelect) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space10),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        ) {
                            GlassCircleButton(
                                icon = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.browser_deselect_cd),
                                onClick = onClearSelection,
                            )
                            Text(
                                text = stringResource(R.string.browser_selected_count, state.selectedPaths.size),
                                style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                            )
                        }
                        GlassCircleButton(
                            icon = Icons.Rounded.SelectAll,
                            contentDescription = stringResource(R.string.common_select_all),
                            onClick = onSelectAll,
                        )
                    }
                } else {
                    val curNorm = StorageScanPruner.normalizePath(state.currentPath)
                    val rootNorm = StorageScanPruner.normalizePath(rootPath)
                    val entryNorm = state.entryRootPath
                        ?.takeIf(String::isNotEmpty)
                        ?.let(StorageScanPruner::normalizePath)
                    val atHomeRoot = state.zipReturnSmbConfig == null && BrowserNavigationPolicy.isAtReturnToHomeRoot(
                        loc = state.toLocation(),
                        primaryRoot = rootPath,
                        rootModeEnabled = rootModeEnabled,
                    )
                    val showBack = state.openedFromHome ||
                        state.inZipMode ||
                        (state.inSmbMode && state.smbPath.isNotEmpty()) ||
                        state.hasZipReturnOrigin ||
                        (curNorm.isNotEmpty() && curNorm != rootNorm && curNorm != "/" && curNorm != entryNorm)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space8),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                        ) {
                            if (showBack) {
                                GlassCircleButton(
                                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(
                                        if (atHomeRoot) R.string.browser_nav_home_cd else R.string.browser_nav_up_cd,
                                    ),
                                    onClick = onNavigateUp,
                                )
                            }
                            Column(
                                Modifier.weight(1f).clickable(
                                    onClickLabel = stringResource(R.string.browser_jump_title),
                                    onClick = { showPathDialog = true },
                                ),
                            ) {
                                val titleToken = if (isScrolled) AppText.PAGE_TITLE else AppText.LARGE_TITLE
                                Text(
                                    text = state.displayTitle,
                                    style = titleToken.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = subtitleText,
                                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily).toTabular(),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                            GlassCircleButton(
                                icon = Icons.Rounded.Search,
                                contentDescription = stringResource(R.string.common_search),
                                onClick = { onSearchActiveChange(!state.searchActive) },
                                active = state.searchActive,
                            )
                            Box {
                                GlassCircleButton(
                                    icon = Icons.Rounded.MoreHoriz,
                                    contentDescription = stringResource(R.string.browser_more_options_cd),
                                    onClick = { showMoreMenu = true },
                                )
                                DropdownMenu(
                                    expanded = showMoreMenu,
                                    onDismissRequest = { showMoreMenu = false },
                                    shape = AppShapes.Xl,
                                ) {
                                    if (onOpenQuickShare != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.nearby_title)) },
                                            leadingIcon = { Icon(Icons.Rounded.WifiTethering, contentDescription = null) },
                                            onClick = {
                                                showMoreMenu = false
                                                onOpenQuickShare()
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.browser_jump_title)) },
                                        leadingIcon = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                                        onClick = {
                                            showMoreMenu = false
                                            showPathDialog = true
                                        },
                                    )
                                    HorizontalDivider()
                                    Text(
                                        text = stringResource(R.string.browser_menu_view),
                                        style = AppText.CAPTION1.style(
                                            emphasized = true,
                                            fontFamily = AppTheme.fontFamily,
                                        ),
                                        color = scheme.onSurfaceVariant,
                                        modifier = Modifier.padding(
                                            horizontal = AppSpace.space16,
                                            vertical = AppSpace.space6,
                                        ),
                                    )
                                    Row(
                                        modifier = Modifier.padding(
                                            horizontal = AppSpace.space12,
                                            vertical = AppSpace.space4,
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                    ) {
                                        PillChip(
                                            label = stringResource(R.string.browser_view_list),
                                            selected = !gridView,
                                            onClick = { if (gridView) onToggleGridView() },
                                            icon = Icons.AutoMirrored.Rounded.ViewList,
                                        )
                                        PillChip(
                                            label = stringResource(R.string.browser_view_grid),
                                            selected = gridView,
                                            onClick = { if (!gridView) onToggleGridView() },
                                            icon = Icons.Rounded.GridView,
                                        )
                                    }
                                    HorizontalDivider(
                                        modifier = Modifier.padding(vertical = AppSpace.space6),
                                        thickness = AppSizes.hairline,
                                        color = scheme.outlineVariant,
                                    )
                                    Text(
                                        text = stringResource(R.string.browser_menu_sort),
                                        style = AppText.CAPTION1.style(
                                            emphasized = true,
                                            fontFamily = AppTheme.fontFamily,
                                        ),
                                        color = scheme.onSurfaceVariant,
                                        modifier = Modifier.padding(
                                            horizontal = AppSpace.space16,
                                            vertical = AppSpace.space4,
                                        ),
                                    )
                                    SortField.entries.forEach { field ->
                                        val selected = sortField == field
                                        val label = if (selected) {
                                            val dir = stringResource(
                                                if (sortAscending) R.string.common_ascending
                                                else R.string.common_descending,
                                            )
                                            stringResource(R.string.browser_sort_dir, field.label, dir)
                                        } else {
                                            field.label
                                        }
                                        DropdownMenuItem(
                                            text = { Text(label) },
                                            onClick = {
                                                onSetSort(field, if (selected) !sortAscending else true)
                                                showMoreMenu = false
                                            },
                                            leadingIcon = {
                                                if (selected) Icon(Icons.Rounded.Check, contentDescription = null)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = state.searchActive && !state.inSelectionMode) {
                OrigamiSearchField(
                    query = state.searchQuery,
                    onQueryChange = onSearchQueryChange,
                    placeholder = stringResource(R.string.browser_search_placeholder),
                    modifier = Modifier.padding(
                        horizontal = spacing.listInsets.margin,
                        vertical = AppSpace.space4,
                    ),
                )
            }

            BreadcrumbBar(
                state = state,
                rootPath = rootPath,
                rootModeEnabled = rootModeEnabled,
                smbConnections = smbConnections,
                pinnedFolders = pinnedFolders,
                onOpenLocal = { onSwitchSourceDirectory(rootPath) },
                onOpenRoot = { onSwitchSourceDirectory("/") },
                onOpenPinned = { pinned ->
                    if (pinned.isRemote) {
                        smbConnections.firstOrNull { it.id == pinned.connectionId }?.let {
                            onOpenSmb(it, pinned.remotePath.orEmpty())
                        }
                    } else {
                        onSwitchSourceDirectory(pinned.path)
                    }
                },
                onManagePinned = { showManagePinned = true },
                onOpenDirectory = onOpenDirectory,
                onOpenZipEntry = onOpenZipEntry,
                onOpenSmb = onOpenSmb,
                onEditSmb = onEditSmb,
                onAddSmb = onAddSmb,
                modifier = Modifier.padding(vertical = AppSpace.space4),
            )

            AnimatedVisibility(
                visible = state.inZipMode,
                enter = expandVertically(AppSprings.sortableMove()) + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                exit = shrinkVertically(tween(AppDurations.OVERLAY_ENTER_MS)) +
                    fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space4)
                        .clip(AppShapes.Lg)
                        .background(scheme.primaryContainer)
                        .padding(horizontal = AppSpace.space14, vertical = AppSpace.space8),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = when {
                            state.remoteArchive == null -> stringResource(R.string.browser_zip_banner)
                            state.isLoading -> stringResource(R.string.archive_reading)
                            else -> stringResource(
                                R.string.archive_remote_readonly,
                                state.remoteArchive.item.remoteProtocol?.label.orEmpty(),
                            )
                        },
                        style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onPrimaryContainer,
                    )
                    if (state.canExtractActiveArchive) {
                        TextButton(onClick = onExtractZipHere) {
                            Icon(Icons.Rounded.Unarchive, contentDescription = null, modifier = Modifier.size(AppSpace.space16))
                            Spacer(Modifier.width(AppSpace.space4))
                            Text(stringResource(R.string.browser_extract_here))
                        }
                    }
                }
            }

            val clipboardVisible = clipboard != null &&
                !state.inZipMode &&
                !state.inSelectionMode &&
                !(state.inSmbMode && clipboard.fromRoot || state.isRootBrowsing && clipboard.isRemote)
            AnimatedVisibility(
                visible = clipboardVisible,
                enter = expandVertically(AppSprings.sortableMove()) + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                exit = shrinkVertically(tween(AppDurations.OVERLAY_ENTER_MS)) +
                    fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
            ) {
                val cb = clipboard ?: return@AnimatedVisibility
                val uploading = state.inSmbMode && !cb.isRemote && cb.mode == ClipboardMode.COPY
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space4)
                        .clip(AppShapes.Lg)
                        .background(scheme.primaryContainer)
                        .padding(
                            start = AppSpace.space14,
                            end = AppSpace.space6,
                            top = AppSpace.space4,
                            bottom = AppSpace.space4,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(
                            if (cb.mode == ClipboardMode.COPY) R.string.browser_clipboard_copy
                            else R.string.browser_clipboard_move,
                            cb.items.size,
                        ),
                        modifier = Modifier.weight(1f),
                        style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onPrimaryContainer,
                    )
                    Row {
                        TextButton(onClick = onClearClipboard) {
                            Text(stringResource(R.string.common_cancel))
                        }
                        Button(
                            onClick = onPasteHere,
                            enabled = !state.isLoading && state.error == null && state.loadedLocationKey == state.locationKey,
                            shape = AppShapes.Full,
                            contentPadding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space6),
                        ) {
                            Icon(
                                imageVector = if (uploading) Icons.Rounded.Upload else Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                modifier = Modifier.size(AppSpace.space16),
                            )
                            Spacer(Modifier.width(AppSpace.space4))
                            Text(
                                stringResource(
                                    if (uploading) R.string.transfer_upload else R.string.common_paste,
                                ),
                            )
                        }
                    }
                }
            }

            val pullState = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = state.isLoading,
                onRefresh = onRefresh,
                state = pullState,
                indicator = {
                    PullToRefreshDefaults.LoadingIndicator(
                        state = pullState,
                        isRefreshing = state.isLoading,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                },
                modifier = Modifier.weight(1f),
            ) {
                val listBottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance + AppSpace.space72
                when {
                    state.error != null -> ErrorStateView(
                        title = when {
                            state.inZipMode -> stringResource(R.string.archive_preview_failed)
                            state.inSmbMode -> stringResource(R.string.browser_err_remote, state.activeSmbConfig?.protocol?.label ?: "")
                            else -> stringResource(R.string.browser_err_dir)
                        },
                        description = state.error,
                        retryLabel = stringResource(
                            if (state.inSmbMode && state.activeSmbConfig != null) R.string.browser_retry_conn
                            else R.string.common_retry,
                        ),
                        onRetry = onRefresh,
                        details = if (state.remoteArchive == null) state.error else state.errorDetails,
                        icon = if (state.inSmbMode) Icons.Rounded.Dns else Icons.Rounded.FolderOpen,
                    )
                    filteredItems.isEmpty() && !state.isLoading -> EmptyStateView(
                        icon = Icons.Rounded.FolderOpen,
                        title = stringResource(
                            if (state.searchQuery.isNotBlank()) R.string.browser_empty_search_title
                            else R.string.browser_empty_folder_title,
                        ),
                        description = stringResource(
                            if (state.searchQuery.isNotBlank()) R.string.browser_empty_search_desc
                            else R.string.browser_empty_folder_desc,
                        ),
                    )
                    else -> AnimatedContent(
                        targetState = gridView,
                        transitionSpec = {
                            val enter = fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) +
                                scaleIn(tween(AppDurations.OVERLAY_ENTER_MS), 0.97f)
                            enter togetherWith fadeOut(tween(AppDurations.ICON_EXIT_MS))
                        },
                        label = "browserLayout",
                    ) { isGrid ->
                        if (isGrid) {
                            val cols = (spacing.screenWidth / spacing.gridMinCellWidth).toInt().coerceAtLeast(3)
                            LazyVerticalGrid(
                                state = gridState,
                                columns = GridCells.Fixed(cols),
                                contentPadding = PaddingValues(
                                    start = spacing.listInsets.margin,
                                    end = spacing.listInsets.margin,
                                    top = AppSpace.space8,
                                    bottom = listBottom,
                                ),
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(
                                    items = filteredItems,
                                    key = { it.path },
                                    contentType = { if (it.isDirectory) "folder" else "file" },
                                ) { item ->
                                    FileGridCell(
                                        item = item,
                                        selectionMode = state.inSelectionMode,
                                        selected = item.path in state.selectedPaths,
                                        onClick = {
                                            if (state.inSelectionMode) onToggleSelect(item.path)
                                            else onOpenItem(item, filteredItems)
                                        },
                                        onLongClick = { onToggleSelect(item.path) },
                                        modifier = Modifier.animateItem(
                                            fadeInSpec = tween(AppDurations.MID_MS),
                                            placementSpec = AppSprings.sortableMove(),
                                            fadeOutSpec = tween(AppDurations.SHORT_MS),
                                        ),
                                    )
                                }
                            }
                        } else {
                            val folderHeader = stringResource(R.string.browser_section_folders, folders.size)
                            val fileHeader = stringResource(R.string.browser_section_files, files.size)
                            val sections = listOfNotNull(
                                folders.takeIf(List<FileItem>::isNotEmpty)?.let { Triple("folder", folderHeader, it) },
                                files.takeIf(List<FileItem>::isNotEmpty)?.let { Triple("file", fileHeader, it) },
                            )
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                state = listState,
                                contentPadding = PaddingValues(top = AppSpace.space4, bottom = listBottom),
                            ) {
                                sections.forEachIndexed { sIdx, (kind, header, items) ->
                                    item(key = "header_$kind", contentType = "header") {
                                        ListSectionHeader(
                                            title = header,
                                            topPadding = if (sIdx == 0) AppSpace.space10 else AppSpace.space22,
                                        )
                                    }
                                    itemsIndexed(
                                        items = items,
                                        key = { _, it -> it.path },
                                        contentType = { _, _ -> kind },
                                    ) { idx, item ->
                                        LazyGroupedRowContainer(
                                            index = idx,
                                            count = items.size,
                                            modifier = Modifier.animateItem(
                                                fadeInSpec = tween(AppDurations.MID_MS),
                                                placementSpec = AppSprings.sortableMove(),
                                                fadeOutSpec = tween(AppDurations.SHORT_MS),
                                            ),
                                            dividerStartInset = spacing.fileRowDividerInset,
                                        ) {
                                            FileRow(
                                                item = item,
                                                selectionMode = state.inSelectionMode,
                                                selected = item.path in state.selectedPaths,
                                                onClick = {
                                                    if (state.inSelectionMode) onToggleSelect(item.path)
                                                    else onOpenItem(item, filteredItems)
                                                },
                                                onLongClick = { quickActionItem = item },
                                                onMoreClick = { quickActionItem = item },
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

        val fabRot by animateFloatAsState(
            targetValue = if (showCreateMenu) 45f else 0f,
            animationSpec = AppSprings.dialog(),
            label = "fabRotate",
        )
        AnimatedVisibility(
            visible = !state.inSelectionMode && !state.inZipMode,
            enter = scaleIn(AppSprings.dialog()) + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
            exit = scaleOut(tween(AppDurations.PRESS_MS)) + fadeOut(tween(AppDurations.FAST_FADE_MS)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(
                    end = spacing.listInsets.margin,
                    bottom = bottomPadding.calculateBottomPadding() + AppSpace.space16,
                ),
        ) {
            Box {
                FloatingActionButton(
                    onClick = { showCreateMenu = true },
                    shape = AppShapes.Xl,
                    containerColor = scheme.primary,
                    contentColor = scheme.onPrimary,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.browser_new_cd),
                        modifier = Modifier.graphicsLayer { rotationZ = fabRot },
                    )
                }
                DropdownMenu(
                    expanded = showCreateMenu,
                    onDismissRequest = { showCreateMenu = false },
                    shape = AppShapes.Xl,
                ) {
                    if (state.inSmbMode) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.browser_upload_files)) },
                            onClick = {
                                showCreateMenu = false
                                uploadLocation = state.locationKey
                                uploadPicker.launch(arrayOf("*/*"))
                            },
                            leadingIcon = { Icon(Icons.Rounded.Upload, contentDescription = null) },
                            enabled = !state.isLoading && state.error == null && state.loadedLocationKey == state.locationKey,
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browser_new_folder)) },
                        onClick = {
                            showCreateMenu = false
                            showNewFolder = true
                        },
                        leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browser_new_text)) },
                        onClick = {
                            showCreateMenu = false
                            showNewFile = true
                        },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.NoteAdd, contentDescription = null) },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = state.inSelectionMode,
            enter = slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
            exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } +
                fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = AppSpace.space16, vertical = AppSpace.space14),
        ) {
            GlassSurface(
                shape = AppShapes.Full,
                preset = GlassPreset.PILL,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space8, vertical = AppSpace.space6),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val sel = state.selectedPaths.toList()
                    val local = !state.inSmbMode && !state.inZipMode
                    ToolbarAction(
                        icon = Icons.Rounded.ContentCopy,
                        label = stringResource(R.string.common_copy),
                        enabled = !state.inZipMode,
                        onClick = { onCopySelected(sel) },
                    )
                    ToolbarAction(
                        icon = Icons.Rounded.ContentCut,
                        label = stringResource(R.string.common_cut),
                        enabled = !state.inZipMode,
                        onClick = { onMoveSelected(sel) },
                    )
                    if (state.inSmbMode) {
                        ToolbarAction(
                            icon = Icons.Rounded.Download,
                            label = stringResource(R.string.common_download),
                            tint = scheme.primary,
                            onClick = {
                                onDownloadSelectedSmb(sel)
                                onClearSelection()
                            },
                        )
                    } else {
                        val canShareNearby = onShareNearby != null && remember(state.items, state.selectedPaths) {
                            state.items.count { it.path in state.selectedPaths && it.canShareNearby } == sel.size
                        }
                        Box {
                            var shareMenu by remember(canShareNearby) { mutableStateOf(false) }
                            ToolbarAction(
                                icon = Icons.Rounded.Share,
                                label = stringResource(R.string.common_share),
                                enabled = local,
                                onClick = {
                                    if (canShareNearby) shareMenu = true else onShareSelected(sel)
                                },
                            )
                            DropdownMenu(
                                expanded = shareMenu && canShareNearby,
                                onDismissRequest = { shareMenu = false },
                                shape = AppShapes.Xl,
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.nearby_title)) },
                                    leadingIcon = { Icon(Icons.Rounded.WifiTethering, contentDescription = null) },
                                    onClick = {
                                        shareMenu = false
                                        onShareNearby?.invoke(sel)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.nearby_system_share)) },
                                    leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                    onClick = {
                                        shareMenu = false
                                        onShareSelected(sel)
                                    },
                                )
                            }
                        }
                        val archives = remember(state.items, state.selectedPaths) {
                            state.items.filter { it.path in state.selectedPaths && it.canExtractHere }
                        }
                        val extractable = local && sel.isNotEmpty() && archives.size == sel.size
                        Box {
                            var archiveMenu by remember { mutableStateOf(false) }
                            ToolbarAction(
                                icon = if (extractable) Icons.Rounded.Unarchive else Icons.Rounded.FolderZip,
                                label = stringResource(if (extractable) R.string.common_extract else R.string.common_compress),
                                enabled = local,
                                onClick = { if (extractable) archiveMenu = true else showCompress = true },
                            )
                            if (extractable) DropdownMenu(
                                expanded = archiveMenu,
                                onDismissRequest = { archiveMenu = false },
                                shape = AppShapes.Xl,
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.browser_extract_here)) },
                                    leadingIcon = { Icon(Icons.Rounded.Unarchive, contentDescription = null) },
                                    onClick = {
                                        archiveMenu = false
                                        onExtractSelected(archives)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.common_compress)) },
                                    leadingIcon = { Icon(Icons.Rounded.FolderZip, contentDescription = null) },
                                    onClick = {
                                        archiveMenu = false
                                        showCompress = true
                                    },
                                )
                            }
                        }
                    }
                    ToolbarAction(
                        icon = Icons.Rounded.Delete,
                        label = stringResource(R.string.common_delete),
                        tint = AppTheme.status.destructive,
                        enabled = !state.inZipMode,
                        onClick = { showDeleteConfirm = true },
                    )
                }
            }
        }
    }

    quickActionItem?.let { item ->
        val pin = if (item.isDirectory && !item.isVirtualZipEntry) {
            PinnedFolder(
                path = item.path,
                label = item.name,
                connectionId = if (item.isRemoteSmb) item.smbConnectionId ?: state.activeSmbConfig?.id else null,
                remotePath = if (item.isRemoteSmb) item.smbRelativePath else null,
            )
        } else {
            null
        }
        QuickFileActionSheet(
            item = item,
            isPinnedToTopBar = pin?.let { PinnedFolderStore.isPinned(pinnedFolders, it.path) } ?: false,
            onTogglePin = pin?.let { candidate ->
                {
                    quickActionItem = null
                    onTogglePinnedFolder(candidate)
                }
            },
            onOpen = {
                quickActionItem = null
                onOpenItem(item, filteredItems)
            },
            onExtract = {
                quickActionItem = null
                onExtractSelected(listOf(item))
            },
            onSelect = {
                quickActionItem = null
                onToggleSelect(item.path)
            },
            onCopy = {
                quickActionItem = null
                onCopySelected(listOf(item.path))
            },
            onMove = {
                quickActionItem = null
                onMoveSelected(listOf(item.path))
            },
            onRename = {
                quickActionItem = null
                renameTarget = item
            },
            onShare = {
                quickActionItem = null
                onShareSelected(listOf(item.path))
            },
            onShareNearby = if (onShareNearby == null) null else ({
                quickActionItem = null
                onShareNearby(listOf(item.path))
            }),
            onDownloadSmb = {
                quickActionItem = null
                onDownloadSmbItem(item)
            },
            onDetails = {
                quickActionItem = null
                onShowDetails(item)
            },
            onDelete = {
                quickActionItem = null
                deleteSingleTarget = item
            },
            onDismiss = { quickActionItem = null },
        )
    }
    if (showPathDialog) {
        BrowserPathDialog(
            initialPath = state.editablePath(rootPath),
            scoped = state.inZipMode || state.inSmbMode,
            onJump = onJumpToPath,
            onDismiss = { showPathDialog = false },
        )
    }
    renameTarget?.let { target ->
        TextInputDialog(
            title = stringResource(R.string.common_rename),
            initialValue = target.name,
            placeholder = stringResource(R.string.browser_rename_placeholder),
            confirmLabel = stringResource(R.string.common_save),
            onConfirm = {
                onRenameItem(target, it)
                renameTarget = null
            },
            onDismiss = { renameTarget = null },
        )
    }
    deleteSingleTarget?.let { target ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.browser_delete_single_title, target.name),
            message = stringResource(R.string.browser_delete_single_msg),
            onConfirm = {
                onDeleteSelected(listOf(target.path))
                deleteSingleTarget = null
            },
            onDismiss = { deleteSingleTarget = null },
        )
    }
    if (showNewFolder) {
        TextInputDialog(
            title = stringResource(R.string.browser_new_folder),
            initialValue = "",
            placeholder = stringResource(R.string.browser_new_folder_placeholder),
            confirmLabel = stringResource(R.string.common_create),
            onConfirm = {
                onCreateFolder(it)
                showNewFolder = false
            },
            onDismiss = { showNewFolder = false },
        )
    }
    if (showNewFile) {
        TextInputDialog(
            title = stringResource(R.string.browser_new_text),
            initialValue = stringResource(R.string.browser_default_text_name),
            placeholder = stringResource(R.string.browser_new_text_placeholder),
            confirmLabel = stringResource(R.string.common_create),
            onConfirm = {
                onCreateTextFile(it)
                showNewFile = false
            },
            onDismiss = { showNewFile = false },
        )
    }
    if (showCompress) {
        CompressArchiveDialog(
            onConfirm = {
                onCompressSelected(state.selectedPaths.toList(), it)
                showCompress = false
            },
            onDismiss = { showCompress = false },
        )
    }
    if (showDeleteConfirm) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.browser_delete_multi_title, state.selectedPaths.size),
            message = stringResource(R.string.browser_delete_multi_msg),
            onConfirm = {
                onDeleteSelected(state.selectedPaths.toList())
                showDeleteConfirm = false
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }
    if (showManagePinned) {
        val candidate = when {
            state.inZipMode -> null
            state.activeSmbConfig != null -> {
                val cfg = state.activeSmbConfig
                val rel = state.smbPath.trim('/')
                PinnedFolder(
                    path = "${cfg.protocol.uriScheme}://${cfg.id}/$rel".trimEnd('/'),
                    label = rel.substringAfterLast('/').ifBlank { cfg.displayLabel },
                    connectionId = cfg.id,
                    remotePath = rel,
                )
            }
            else -> StorageScanPruner.normalizePath(state.currentPath).let { norm ->
                if (norm == StorageScanPruner.normalizePath(rootPath) || norm == "/") null
                else PinnedFolder(path = norm, label = File(norm).name.ifBlank { norm })
            }
        }
        ManagePinnedFoldersSheet(
            rootPath = rootPath,
            pinnedFolders = pinnedFolders,
            currentCandidate = candidate,
            onAdd = onAddPinnedFolder,
            onRemove = onRemovePinnedFolder,
            onMove = onMovePinnedFolder,
            onAddSmb = {
                showManagePinned = false
                onAddSmb()
            },
            onDismiss = { showManagePinned = false },
        )
    }
}

@Composable
private fun ToolbarAction(
    icon: ImageVector,
    label: String,
    tint: Color = AppTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val fg = if (enabled) tint else AppTheme.colorScheme.outline
    Column(
        modifier = Modifier
            .clip(AppShapes.Md)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = AppSpace.space10, vertical = AppSpace.space6),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = fg, modifier = Modifier.size(AppSpace.space20))
        Text(
            text = label,
            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = fg,
        )
    }
}
