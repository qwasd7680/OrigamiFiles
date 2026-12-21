package com.origami.files.ui.screens

import androidx.compose.ui.res.stringResource
import com.origami.files.R

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.data.BrowserNavigationPolicy
import com.origami.files.data.ClipboardMode
import com.origami.files.data.ClipboardState
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.PinnedFolder
import com.origami.files.data.PinnedFolderStore
import com.origami.files.data.matchingNames
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.SortField
import com.origami.files.data.StorageScanPruner
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FileGridCell
import com.origami.files.ui.components.FileRow
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.LazyGroupedRowContainer
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ElevatedSurfaceTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import java.io.File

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
    onDownloadSmbItem: (FileItem) -> Unit,
    onDownloadSelectedSmb: (List<String>) -> Unit = {},
    onCopySelected: (List<String>) -> Unit,
    onMoveSelected: (List<String>) -> Unit,
    onShareSelected: (List<String>) -> Unit,
    onCompressSelected: (List<String>, String) -> Unit,
    onDeleteSelected: (List<String>) -> Unit,
    onPasteHere: () -> Unit,
    onClearClipboard: () -> Unit,
    onExtractZipHere: () -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    gridState: LazyGridState = rememberLazyGridState(),
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val filteredItems = remember(state.items, state.searchQuery) {
        state.items.matchingNames(state.searchQuery)
    }
    val folders = remember(filteredItems) { filteredItems.filter { it.isDirectory } }
    val files = remember(filteredItems) { filteredItems.filter { !it.isDirectory } }

    var showSortMenu by remember { mutableStateOf(false) }
    var showCreateMenu by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showCompressDialog by remember { mutableStateOf(false) }
    var quickActionItem by remember { mutableStateOf<FileItem?>(null) }
    var renameTarget by remember { mutableStateOf<FileItem?>(null) }
    var deleteSingleTarget by remember { mutableStateOf<FileItem?>(null) }
    var showManagePinnedSheet by remember { mutableStateOf(false) }

    val subtitleText = buildString {
        when {
            state.activeSmbConfig != null -> append(stringResource(R.string.browser_subtitle_items, "${state.activeSmbConfig.protocol.label} · ", filteredItems.size))
            state.isRootBrowsing -> append(stringResource(R.string.browser_subtitle_items, "ROOT · ", filteredItems.size))
            state.inZipMode -> append(stringResource(R.string.browser_subtitle_items, "ZIP · ", filteredItems.size))
            else -> append(stringResource(R.string.common_items_count, filteredItems.size))
        }
        if (state.isNumericSortActive) {
            append(stringResource(R.string.browser_subtitle_numeric))
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // Top bar: Selection mode or regular header
            AnimatedContent(
                targetState = state.inSelectionMode,
                transitionSpec = {
                    (fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) + slideInVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { if (targetState) -it / 4 else it / 4 }) togetherWith
                        (fadeOut(tween(AppDurations.ICON_EXIT_MS)) + slideOutVertically(tween(AppDurations.ICON_EXIT_MS)) { if (targetState) it / 4 else -it / 4 })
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
                            val currentNorm = StorageScanPruner.normalizePath(state.currentPath)
                            val rootNorm = StorageScanPruner.normalizePath(rootPath)
                            val entryNorm = state.entryRootPath?.takeIf { it.isNotEmpty() }?.let(StorageScanPruner::normalizePath)
                            val atHomeRoot = BrowserNavigationPolicy.isAtReturnToHomeRoot(
                                loc = state.toLocation(),
                                primaryRoot = rootPath,
                                rootModeEnabled = rootModeEnabled,
                            )
                            val showBackButton = state.openedFromHome ||
                                state.inZipMode ||
                                (state.inSmbMode && state.smbPath.isNotEmpty()) ||
                                state.hasZipReturnOrigin ||
                                (currentNorm.isNotEmpty() && currentNorm != rootNorm && currentNorm != "/" && currentNorm != entryNorm)
                            if (showBackButton) {
                                GlassCircleButton(
                                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(if (atHomeRoot) R.string.browser_nav_home_cd else R.string.browser_nav_up_cd),
                                    onClick = onNavigateUp,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = state.displayTitle,
                                    style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = subtitleText,
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                            GlassCircleButton(
                                icon = Icons.Rounded.Search,
                                contentDescription = stringResource(R.string.common_search),
                                active = state.searchActive,
                                onClick = { onSearchActiveChange(!state.searchActive) },
                            )
                            GlassCircleButton(
                                icon = if (gridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                                contentDescription = stringResource(R.string.common_switch_view),
                                onClick = onToggleGridView,
                            )
                            Box {
                                GlassCircleButton(
                                    icon = Icons.AutoMirrored.Rounded.Sort,
                                    contentDescription = stringResource(R.string.common_sort),
                                    onClick = { showSortMenu = true },
                                )
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                    shape = AppShapes.Xl,
                                ) {
                                    SortField.entries.forEach { field ->
                                        val selected = sortField == field
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = if (selected) {
                                                        stringResource(
                                                            R.string.browser_sort_dir,
                                                            field.label,
                                                            stringResource(if (sortAscending) R.string.common_ascending else R.string.common_descending),
                                                        )
                                                    } else field.label,
                                                )
                                            },
                                            leadingIcon = {
                                                if (selected) Icon(Icons.Rounded.Check, null)
                                            },
                                            onClick = {
                                                val nextAsc = if (selected) !sortAscending else true
                                                onSetSort(field, nextAsc)
                                                showSortMenu = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Inline Search Bar
            AnimatedVisibility(visible = state.searchActive && !state.inSelectionMode) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space4),
                    placeholder = { Text(stringResource(R.string.browser_search_placeholder)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(Icons.Rounded.Close, stringResource(R.string.common_clear))
                            }
                        }
                    },
                    singleLine = true,
                    shape = AppShapes.Md,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = currentSurfaceColor(SurfaceLevel.INSET),
                        unfocusedContainerColor = currentSurfaceColor(SurfaceLevel.INSET),
                        focusedBorderColor = scheme.primary,
                        unfocusedBorderColor = Color.Transparent,
                    ),
                )
            }

            // Source Switcher Bar (Local / Root / Custom Pinned Folders / Remote shares)
            if (!state.inSelectionMode) {
                SourceSwitcherBar(
                    state = state,
                    rootPath = rootPath,
                    rootModeEnabled = rootModeEnabled,
                    smbConnections = smbConnections,
                    pinnedFolders = pinnedFolders,
                    onOpenLocal = { onSwitchSourceDirectory(rootPath) },
                    onOpenRoot = { onSwitchSourceDirectory("/") },
                    onOpenPinned = { pinned ->
                        if (pinned.isRemote) {
                            val cfg = smbConnections.firstOrNull { it.id == pinned.connectionId }
                            if (cfg != null) onOpenSmb(cfg, pinned.remotePath.orEmpty())
                        } else {
                            onSwitchSourceDirectory(pinned.path)
                        }
                    },
                    onManagePinned = { showManagePinnedSheet = true },
                    onOpenSmb = { cfg -> onOpenSmb(cfg, "") },
                    onEditSmb = onEditSmb,
                    onAddSmb = onAddSmb,
                )
            }

            // Auto-scrolling Breadcrumb Pills
            BreadcrumbBar(
                state = state,
                rootPath = rootPath,
                onOpenDirectory = onOpenDirectory,
                onOpenZipEntry = onOpenZipEntry,
                onOpenSmb = onOpenSmb,
                modifier = Modifier.padding(vertical = AppSpace.space4),
            )

            // Virtual ZIP banner action
            AnimatedVisibility(
                visible = state.inZipMode,
                enter = expandVertically(AppSprings.sortableMove()) + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                exit = shrinkVertically(tween(AppDurations.OVERLAY_ENTER_MS)) + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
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
                        text = stringResource(R.string.browser_zip_banner),
                        style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onPrimaryContainer,
                    )
                    TextButton(onClick = onExtractZipHere) {
                        Icon(Icons.Rounded.Unarchive, null, modifier = Modifier.size(AppSpace.space16))
                        Spacer(Modifier.width(AppSpace.space4))
                        Text(stringResource(R.string.browser_extract_here))
                    }
                }
            }

            // Clipboard Paste Bar
            AnimatedVisibility(
                visible = clipboard != null && !state.inZipMode && !state.inSmbMode && !state.inSelectionMode,
                enter = expandVertically(AppSprings.sortableMove()) + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                exit = shrinkVertically(tween(AppDurations.OVERLAY_ENTER_MS)) + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
            ) {
                val activeClipboard = clipboard ?: return@AnimatedVisibility
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space4)
                        .clip(AppShapes.Lg)
                        .background(scheme.primaryContainer)
                        .padding(start = AppSpace.space14, end = AppSpace.space6, top = AppSpace.space4, bottom = AppSpace.space4),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(
                            if (activeClipboard.mode == ClipboardMode.COPY) R.string.browser_clipboard_copy else R.string.browser_clipboard_move,
                            activeClipboard.paths.size,
                        ),
                        style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onPrimaryContainer,
                    )
                    Row {
                        TextButton(onClick = onClearClipboard) { Text(stringResource(R.string.common_cancel)) }
                        Button(
                            onClick = onPasteHere,
                            shape = AppShapes.Full,
                            contentPadding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space6),
                        ) {
                            Icon(Icons.Rounded.ContentPaste, null, modifier = Modifier.size(AppSpace.space16))
                            Spacer(Modifier.width(AppSpace.space4))
                            Text(stringResource(R.string.common_paste))
                        }
                    }
                }
            }

            // Main Content Area with Pull-to-Refresh
            PullToRefreshBox(
                isRefreshing = state.isLoading,
                onRefresh = onRefresh,
                modifier = Modifier.weight(1f),
            ) {
                when {
                    state.error != null -> {
                        EmptyStateView(
                            icon = if (state.inSmbMode) Icons.Rounded.Dns else Icons.Rounded.FolderOpen,
                            title = if (state.inSmbMode) stringResource(R.string.browser_err_remote, state.activeSmbConfig?.protocol?.label ?: "") else stringResource(R.string.browser_err_dir),
                            description = state.error,
                            actionLabel = stringResource(if (state.inSmbMode && state.activeSmbConfig != null) R.string.browser_retry_conn else R.string.common_retry),
                            onAction = onRefresh,
                        )
                    }
                    filteredItems.isEmpty() && !state.isLoading -> {
                        EmptyStateView(
                            icon = Icons.Rounded.FolderOpen,
                            title = stringResource(if (state.searchQuery.isNotBlank()) R.string.browser_empty_search_title else R.string.browser_empty_folder_title),
                            description = stringResource(if (state.searchQuery.isNotBlank()) R.string.browser_empty_search_desc else R.string.browser_empty_folder_desc),
                        )
                    }
                    else -> {
                        AnimatedContent(
                            targetState = gridView,
                            transitionSpec = {
                                (fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) + scaleIn(tween(AppDurations.OVERLAY_ENTER_MS), initialScale = 0.97f)) togetherWith
                                    fadeOut(tween(AppDurations.ICON_EXIT_MS))
                            },
                            label = "browserLayoutMode",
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
                                        bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance + AppSpace.space72,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    items(filteredItems, key = { it.path }, contentType = { if (it.isDirectory) "folder" else "file" }) { item ->
                                        FileGridCell(
                                            item = item,
                                            selectionMode = state.inSelectionMode,
                                            selected = item.path in state.selectedPaths,
                                            modifier = Modifier.animateItem(
                                                fadeInSpec = tween(AppDurations.MID_MS),
                                                placementSpec = AppSprings.sortableMove(),
                                                fadeOutSpec = tween(AppDurations.SHORT_MS),
                                            ),
                                            onClick = {
                                                if (state.inSelectionMode) onToggleSelect(item.path)
                                                else onOpenItem(item, filteredItems)
                                            },
                                            onLongClick = { onToggleSelect(item.path) },
                                        )
                                    }
                                }
                            } else {
                                val dividerInset = spacing.listInsets.leading + spacing.fileRowThumbSize + spacing.listBadgeTitleGap
                                LazyColumn(
                                    state = listState,
                                    contentPadding = PaddingValues(
                                        top = AppSpace.space4,
                                        bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance + AppSpace.space72,
                                    ),
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    if (folders.isNotEmpty()) {
                                        item(key = "header_folders", contentType = "header") {
                                            ListSectionHeader(title = stringResource(R.string.browser_section_folders, folders.size), topPadding = AppSpace.space10)
                                        }
                                        itemsIndexed(
                                            items = folders,
                                            key = { _, item -> item.path },
                                            contentType = { _, _ -> "folder" },
                                        ) { idx, item ->
                                            LazyGroupedRowContainer(
                                                index = idx,
                                                count = folders.size,
                                                modifier = Modifier.animateItem(
                                                    fadeInSpec = tween(AppDurations.MID_MS),
                                                    placementSpec = AppSprings.sortableMove(),
                                                    fadeOutSpec = tween(AppDurations.SHORT_MS),
                                                ),
                                                dividerStartInset = dividerInset,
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
                                    if (files.isNotEmpty()) {
                                        item(key = "header_files", contentType = "header") {
                                            ListSectionHeader(
                                                title = stringResource(R.string.browser_section_files, files.size),
                                                topPadding = if (folders.isEmpty()) AppSpace.space10 else AppSpace.space22,
                                            )
                                        }
                                        itemsIndexed(
                                            items = files,
                                            key = { _, item -> item.path },
                                            contentType = { _, _ -> "file" },
                                        ) { idx, item ->
                                            LazyGroupedRowContainer(
                                                index = idx,
                                                count = files.size,
                                                modifier = Modifier.animateItem(
                                                    fadeInSpec = tween(AppDurations.MID_MS),
                                                    placementSpec = AppSprings.sortableMove(),
                                                    fadeOutSpec = tween(AppDurations.SHORT_MS),
                                                ),
                                                dividerStartInset = dividerInset,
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
        }

        // FAB for New Folder / New File
        val fabRotation by animateFloatAsState(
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
                        Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.browser_new_cd),
                        modifier = Modifier.graphicsLayer { rotationZ = fabRotation },
                    )
                }
                DropdownMenu(
                    expanded = showCreateMenu,
                    onDismissRequest = { showCreateMenu = false },
                    shape = AppShapes.Xl,
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browser_new_folder)) },
                        leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) },
                        onClick = {
                            showCreateMenu = false
                            showNewFolderDialog = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.browser_new_text)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.NoteAdd, null) },
                        onClick = {
                            showCreateMenu = false
                            showNewFileDialog = true
                        },
                    )
                }
            }
        }

        // Multi-Select Glass Action Toolbar
        AnimatedVisibility(
            visible = state.inSelectionMode,
            enter = slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
            exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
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
                    val selected = state.selectedPaths.toList()
                    val local = !state.inSmbMode && !state.inZipMode
                    if (state.inSmbMode) {
                        ToolbarAction(Icons.Rounded.Download, stringResource(R.string.common_download), tint = scheme.primary) {
                            onDownloadSelectedSmb(selected)
                            onClearSelection()
                        }
                    } else {
                        ToolbarAction(Icons.Rounded.ContentCopy, stringResource(R.string.common_copy), enabled = local) { onCopySelected(selected) }
                        ToolbarAction(Icons.AutoMirrored.Rounded.DriveFileMove, stringResource(R.string.common_move), enabled = local) { onMoveSelected(selected) }
                        ToolbarAction(Icons.Rounded.Share, stringResource(R.string.common_share), enabled = local) { onShareSelected(selected) }
                        ToolbarAction(Icons.Rounded.FolderZip, stringResource(R.string.common_compress), enabled = local) { showCompressDialog = true }
                    }
                    ToolbarAction(Icons.Rounded.Delete, stringResource(R.string.common_delete), tint = AppTheme.status.destructive, enabled = !state.inZipMode) {
                        showDeleteConfirm = true
                    }
                }
            }
        }
    }

    // Quick Action Sheet (1-tap actions without needing multi-select)
    quickActionItem?.let { item ->
        val pinnedCandidate = if (item.isDirectory && !item.isVirtualZipEntry) {
            PinnedFolder(
                path = item.path,
                label = item.name,
                connectionId = if (item.isRemoteSmb) (item.smbConnectionId ?: state.activeSmbConfig?.id) else null,
                remotePath = if (item.isRemoteSmb) item.smbRelativePath else null,
            )
        } else null
        QuickFileActionSheet(
            item = item,
            isPinnedToTopBar = pinnedCandidate?.let { PinnedFolderStore.isPinned(pinnedFolders, it.path) } ?: false,
            onTogglePin = pinnedCandidate?.let { candidate ->
                {
                    quickActionItem = null
                    onTogglePinnedFolder(candidate)
                }
            },
            onOpen = {
                quickActionItem = null
                onOpenItem(item, filteredItems)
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
        AlertDialog(
            onDismissRequest = { deleteSingleTarget = null },
            shape = AppShapes.Alert,
            title = { Text(stringResource(R.string.browser_delete_single_title, target.name)) },
            text = { Text(stringResource(R.string.browser_delete_single_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteSelected(listOf(target.path))
                        deleteSingleTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppTheme.status.destructive,
                        contentColor = Color.White,
                    ),
                    shape = AppShapes.Full,
                ) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteSingleTarget = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    if (showNewFolderDialog) {
        TextInputDialog(
            title = stringResource(R.string.browser_new_folder),
            initialValue = "",
            placeholder = stringResource(R.string.browser_new_folder_placeholder),
            confirmLabel = stringResource(R.string.common_create),
            onConfirm = {
                onCreateFolder(it)
                showNewFolderDialog = false
            },
            onDismiss = { showNewFolderDialog = false },
        )
    }

    if (showNewFileDialog) {
        TextInputDialog(
            title = stringResource(R.string.browser_new_text),
            initialValue = stringResource(R.string.browser_default_text_name),
            placeholder = stringResource(R.string.browser_new_text_placeholder),
            confirmLabel = stringResource(R.string.common_create),
            onConfirm = {
                onCreateTextFile(it)
                showNewFileDialog = false
            },
            onDismiss = { showNewFileDialog = false },
        )
    }

    if (showCompressDialog) {
        TextInputDialog(
            title = stringResource(R.string.browser_compress_title),
            initialValue = stringResource(R.string.browser_default_zip_name),
            placeholder = stringResource(R.string.browser_compress_placeholder),
            confirmLabel = stringResource(R.string.browser_compress_confirm),
            onConfirm = {
                onCompressSelected(state.selectedPaths.toList(), it)
                showCompressDialog = false
            },
            onDismiss = { showCompressDialog = false },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            shape = AppShapes.Alert,
            title = { Text(stringResource(R.string.browser_delete_multi_title, state.selectedPaths.size)) },
            text = { Text(stringResource(R.string.browser_delete_multi_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteSelected(state.selectedPaths.toList())
                        showDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppTheme.status.destructive,
                        contentColor = Color.White,
                    ),
                    shape = AppShapes.Full,
                ) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    if (showManagePinnedSheet) {
        val currentFolderCandidate = when {
            state.inZipMode -> null
            state.activeSmbConfig != null -> {
                val cfg = state.activeSmbConfig
                val rel = state.smbPath.trim('/')
                val label = rel.substringAfterLast('/').ifBlank { cfg.displayLabel }
                val uri = "${cfg.protocol.uriScheme}://${cfg.id}/$rel".trimEnd('/')
                PinnedFolder(path = uri, label = label, connectionId = cfg.id, remotePath = rel)
            }
            else -> {
                val norm = StorageScanPruner.normalizePath(state.currentPath)
                if (norm == StorageScanPruner.normalizePath(rootPath) || norm == "/") null
                else PinnedFolder(
                    path = norm,
                    label = File(norm).name.ifBlank { norm },
                )
            }
        }
        ManagePinnedFoldersSheet(
            rootPath = rootPath,
            pinnedFolders = pinnedFolders,
            currentCandidate = currentFolderCandidate,
            onAdd = onAddPinnedFolder,
            onRemove = onRemovePinnedFolder,
            onMove = onMovePinnedFolder,
            onAddSmb = {
                showManagePinnedSheet = false
                onAddSmb()
            },
            onDismiss = { showManagePinnedSheet = false },
        )
    }
}

@Composable
private fun QuickFileActionSheet(
    item: FileItem,
    isPinnedToTopBar: Boolean = false,
    onTogglePin: (() -> Unit)? = null,
    onOpen: () -> Unit,
    onSelect: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onDownloadSmb: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = AppShapes.SheetTop,
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        ElevatedSurfaceTheme {
            val scheme = AppTheme.colorScheme
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = AppSpace.space28),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space20, vertical = AppSpace.space10),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                ) {
                    FileThumbnail(item = item, size = AppSpace.space44, shape = AppShapes.Md)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            style = AppText.HEADLINE.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                        Text(
                            text = if (item.isDirectory) stringResource(R.string.common_folder) else "${item.category.displayName} · ${FileFormatters.formatBytes(item.sizeBytes)}",
                            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(Modifier.height(AppSpace.space6))
                GroupedListSection {
                    PrismListRow(
                        title = stringResource(if (item.isDirectory) R.string.browser_action_open_folder else R.string.browser_action_preview_open),
                        leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = onOpen,
                    )
                    ListRowDivider()
                    PrismListRow(
                        title = stringResource(R.string.browser_action_multiselect),
                        leadingIcon = Icons.Rounded.SelectAll,
                        onClick = onSelect,
                    )
                    if (onTogglePin != null) {
                        ListRowDivider()
                        PrismListRow(
                            title = stringResource(if (isPinnedToTopBar) R.string.browser_action_unpin else R.string.browser_action_pin),
                            leadingIcon = Icons.Rounded.PushPin,
                            onClick = onTogglePin,
                        )
                    }
                    if (!item.isVirtualZipEntry) {
                        if (item.isRemoteSmb) {
                            ListRowDivider()
                            PrismListRow(
                                title = stringResource(if (item.isDirectory) R.string.browser_action_download_folder else R.string.browser_action_download_file),
                                leadingIcon = Icons.Rounded.Download,
                                onClick = onDownloadSmb,
                            )
                        }
                        if (!item.isRemoteSmb) {
                            ListRowDivider()
                            PrismListRow(
                                title = stringResource(R.string.common_copy),
                                leadingIcon = Icons.Rounded.ContentCopy,
                                onClick = onCopy,
                            )
                            ListRowDivider()
                            PrismListRow(
                                title = stringResource(R.string.common_move),
                                leadingIcon = Icons.AutoMirrored.Rounded.DriveFileMove,
                                onClick = onMove,
                            )
                        }
                        ListRowDivider()
                        PrismListRow(
                            title = stringResource(R.string.common_rename),
                            leadingIcon = Icons.Rounded.DriveFileRenameOutline,
                            onClick = onRename,
                        )
                        if (!item.isDirectory && !item.isRemoteSmb && !item.isRootProtected) {
                            ListRowDivider()
                            PrismListRow(
                                title = stringResource(R.string.common_share),
                                leadingIcon = Icons.Rounded.Share,
                                onClick = onShare,
                            )
                        }
                    }
                    ListRowDivider()
                    PrismListRow(
                        title = stringResource(R.string.common_details),
                        leadingIcon = Icons.Rounded.Info,
                        onClick = onDetails,
                    )
                }

                if (!item.isVirtualZipEntry) {
                    Spacer(Modifier.height(AppSpace.space12))
                    GroupedListSection {
                        PrismListRow(
                            title = stringResource(R.string.common_delete),
                            leadingIcon = Icons.Rounded.Delete,
                            titleColor = AppTheme.status.destructive,
                            onClick = onDelete,
                        )
                    }
                }
            }
        }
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
    Column(
        modifier = Modifier
            .clip(AppShapes.Md)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = AppSpace.space10, vertical = AppSpace.space6),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) tint else AppTheme.colorScheme.outline, modifier = Modifier.size(AppSpace.space20))
        Text(
            text = label,
            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = if (enabled) tint else AppTheme.colorScheme.outline,
        )
    }
}

@Composable
private fun SourceSwitcherBar(
    state: BrowserState,
    rootPath: String,
    rootModeEnabled: Boolean,
    smbConnections: List<SmbConnectionConfig>,
    pinnedFolders: List<PinnedFolder>,
    onOpenLocal: () -> Unit,
    onOpenRoot: () -> Unit,
    onOpenPinned: (PinnedFolder) -> Unit,
    onManagePinned: () -> Unit,
    onOpenSmb: (SmbConnectionConfig) -> Unit,
    onEditSmb: (SmbConnectionConfig) -> Unit,
    onAddSmb: () -> Unit,
) {
    val spacing = AppTheme.spacing
    val currentNorm = StorageScanPruner.normalizePath(state.currentPath)
    val activePinned = pinnedFolders.firstOrNull { p ->
        if (p.isRemote) {
            state.activeSmbConfig?.id == p.connectionId &&
                SmbPathUtils.normalize(state.smbPath) == SmbPathUtils.normalize(p.remotePath.orEmpty())
        } else {
            !state.inSmbMode && !state.inZipMode && currentNorm == StorageScanPruner.normalizePath(p.path)
        }
    }
    val localSelected = activePinned == null && !state.inSmbMode && !state.isRootBrowsing && !state.inZipMode
    val rootSelected = activePinned == null && !state.inSmbMode && state.isRootBrowsing

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = AppSpace.space2, bottom = AppSpace.space4),
        contentPadding = PaddingValues(horizontal = spacing.listInsets.margin),
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "src_local") {
            SourceChip(
                icon = Icons.Rounded.Storage,
                label = stringResource(R.string.common_internal_storage),
                selected = localSelected,
                onClick = onOpenLocal,
            )
        }
        if (rootModeEnabled) {
            item(key = "src_root") {
                SourceChip(
                    icon = Icons.Rounded.AdminPanelSettings,
                    label = "ROOT /",
                    selected = rootSelected,
                    tintOverride = if (rootSelected) AppTheme.status.warning else null,
                    onClick = onOpenRoot,
                )
            }
        }
        items(pinnedFolders.size, key = { idx -> "pin_${pinnedFolders[idx].path}" }) { idx ->
            val pinned = pinnedFolders[idx]
            SourceChip(
                icon = if (pinned.isRemote) Icons.Rounded.Dns else Icons.Rounded.Folder,
                label = pinned.label,
                selected = activePinned?.path == pinned.path,
                onClick = { onOpenPinned(pinned) },
                onLongClick = onManagePinned,
            )
        }
        items(smbConnections.size, key = { idx -> "smb_${smbConnections[idx].id}" }) { idx ->
            val cfg = smbConnections[idx]
            SourceChip(
                icon = Icons.Rounded.Dns,
                label = cfg.displayLabel,
                selected = activePinned == null && state.activeSmbConfig?.id == cfg.id,
                onClick = { onOpenSmb(cfg) },
                onLongClick = { onEditSmb(cfg) },
            )
        }
        item(key = "src_manage") {
            SourceChip(
                icon = Icons.Rounded.Tune,
                label = stringResource(R.string.browser_quick_bar),
                selected = false,
                onClick = onManagePinned,
            )
        }
        item(key = "src_add_smb") {
            SourceChip(
                icon = Icons.Rounded.Add,
                label = stringResource(R.string.browser_remote_tab),
                selected = false,
                onClick = onAddSmb,
            )
        }
    }
}

@Composable
private fun ManagePinnedFoldersSheet(
    rootPath: String,
    pinnedFolders: List<PinnedFolder>,
    currentCandidate: PinnedFolder?,
    onAdd: (PinnedFolder) -> Unit,
    onRemove: (String) -> Unit,
    onMove: (Int, Int) -> Unit,
    onAddSmb: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val normRoot = rootPath.trimEnd('/')
    val presets = remember(normRoot) {
        listOf(
            PinnedFolder("$normRoot/Download", "Download"),
            PinnedFolder("$normRoot/Download/Origami Files", "Origami Files"),
            PinnedFolder("$normRoot/Documents", "Documents"),
            PinnedFolder("$normRoot/DCIM", "DCIM"),
            PinnedFolder("$normRoot/Pictures", "Pictures"),
            PinnedFolder("$normRoot/Music", "Music"),
            PinnedFolder("$normRoot/Movies", "Movies"),
        ).filter { File(it.path).exists() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = AppShapes.SheetTop,
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        ElevatedSurfaceTheme {
            val scheme = AppTheme.colorScheme
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = AppSpace.space24),
            ) {
                item {
                    Text(
                        text = stringResource(R.string.browser_pin_sheet_title),
                        style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        modifier = Modifier.padding(horizontal = AppSpace.space20, vertical = AppSpace.space10),
                    )
                    Text(
                        text = stringResource(R.string.browser_pin_sheet_desc),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = AppSpace.space20, vertical = AppSpace.space4),
                    )
                }

                if (currentCandidate != null) {
                    val already = PinnedFolderStore.isPinned(pinnedFolders, currentCandidate.path)
                    item {
                        ListSectionHeader(title = stringResource(R.string.browser_pin_current_dir), topPadding = AppSpace.space14)
                        GroupedListSection {
                            PrismListRow(
                                title = currentCandidate.label,
                                subtitle = currentCandidate.path,
                                leadingIcon = Icons.Rounded.PushPin,
                                leadingPlateColor = if (already) scheme.outline else scheme.primary,
                                value = stringResource(if (already) R.string.browser_pin_already else R.string.common_add),
                                onClick = {
                                    if (already) onRemove(currentCandidate.path) else onAdd(currentCandidate)
                                },
                            )
                        }
                    }
                }

                item {
                    ListSectionHeader(title = stringResource(R.string.browser_pin_list_title, pinnedFolders.size), topPadding = AppSpace.space18)
                }
                if (pinnedFolders.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.browser_pin_empty),
                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = AppSpace.space20, vertical = AppSpace.space8),
                        )
                    }
                } else {
                    item {
                        GroupedListSection {
                            pinnedFolders.forEachIndexed { idx, folder ->
                                if (idx > 0) ListRowDivider()
                                PrismListRow(
                                    title = folder.label,
                                    subtitle = folder.path,
                                    leadingIcon = if (folder.isRemote) Icons.Rounded.Dns else Icons.Rounded.Folder,
                                    leadingPlateColor = scheme.primary,
                                    trailing = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                enabled = idx > 0,
                                                onClick = { onMove(idx, -1) },
                                                modifier = Modifier.size(AppSpace.space32),
                                            ) {
                                                Icon(
                                                    Icons.Rounded.ArrowUpward,
                                                    contentDescription = stringResource(R.string.common_move_up),
                                                    modifier = Modifier.size(AppSpace.space18),
                                                    tint = if (idx > 0) scheme.onSurface else scheme.outline.copy(alpha = 0.4f),
                                                )
                                            }
                                            IconButton(
                                                enabled = idx < pinnedFolders.lastIndex,
                                                onClick = { onMove(idx, 1) },
                                                modifier = Modifier.size(AppSpace.space32),
                                            ) {
                                                Icon(
                                                    Icons.Rounded.ArrowDownward,
                                                    contentDescription = stringResource(R.string.common_move_down),
                                                    modifier = Modifier.size(AppSpace.space18),
                                                    tint = if (idx < pinnedFolders.lastIndex) scheme.onSurface else scheme.outline.copy(alpha = 0.4f),
                                                )
                                            }
                                            IconButton(
                                                onClick = { onRemove(folder.path) },
                                                modifier = Modifier.size(AppSpace.space32),
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Close,
                                                    contentDescription = stringResource(R.string.common_remove),
                                                    modifier = Modifier.size(AppSpace.space18),
                                                    tint = AppTheme.status.destructive,
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                if (presets.isNotEmpty()) {
                    item {
                        ListSectionHeader(title = stringResource(R.string.browser_pin_common_title), topPadding = AppSpace.space18)
                        GroupedListSection {
                            presets.forEachIndexed { idx, preset ->
                                if (idx > 0) ListRowDivider()
                                val pinned = PinnedFolderStore.isPinned(pinnedFolders, preset.path)
                                PrismListRow(
                                    title = preset.label,
                                    subtitle = preset.path,
                                    leadingIcon = Icons.Rounded.Folder,
                                    value = stringResource(if (pinned) R.string.common_added else R.string.common_add),
                                    trailing = if (pinned) {
                                        {
                                            Icon(
                                                Icons.Rounded.Check,
                                                contentDescription = stringResource(R.string.common_added),
                                                tint = scheme.primary,
                                            )
                                        }
                                    } else null,
                                    onClick = {
                                        if (pinned) onRemove(preset.path) else onAdd(preset)
                                    },
                                )
                            }
                        }
                    }
                }

                item {
                    Spacer(Modifier.height(AppSpace.space12))
                    GroupedListSection {
                        PrismListRow(
                            title = stringResource(R.string.browser_add_remote_server),
                            leadingIcon = Icons.Rounded.Dns,
                            showChevron = true,
                            onClick = onAddSmb,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceChip(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    tintOverride: Color? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = AppSprings.cardPress(),
        label = "sourceChipScale",
    )
    val bg by animateColorAsState(
        targetValue = when {
            selected && tintOverride != null -> tintOverride.copy(alpha = 0.2f)
            selected -> scheme.primary
            else -> currentSurfaceColor(SurfaceLevel.CARD)
        },
        animationSpec = tween(AppDurations.SHORT_MS),
        label = "sourceChipBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            selected && tintOverride != null -> tintOverride
            selected -> scheme.onPrimary
            else -> scheme.onSurface
        },
        animationSpec = tween(AppDurations.SHORT_MS),
        label = "sourceChipFg",
    )
    Row(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(AppShapes.Full)
            .background(bg)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space6),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space5),
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(AppSpace.space14))
        Text(
            text = label,
            style = AppText.CAPTION1.style(emphasized = selected, fontFamily = AppTheme.fontFamily),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun BreadcrumbBar(
    state: BrowserState,
    rootPath: String,
    onOpenDirectory: (String) -> Unit,
    onOpenZipEntry: (String, String) -> Unit,
    onOpenSmb: (SmbConnectionConfig, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val spacing = AppTheme.spacing
    val rowState = rememberLazyListState()
    data class Crumb(val label: String, val onClick: () -> Unit)

    val crumbs = buildList {
        if (state.activeSmbConfig != null) {
            val cfg = state.activeSmbConfig
            val rootLabel = if (cfg.shareName.isNotBlank()) "${cfg.displayLabel}/${cfg.shareName}" else cfg.displayLabel
            add(Crumb(rootLabel) { onOpenSmb(cfg, "") })
            SmbPathUtils.segments(state.smbPath).forEach { (part, rel) ->
                add(Crumb(part) { onOpenSmb(cfg, rel) })
            }
        } else if (state.activeZipPath != null) {
            val zipFile = File(state.activeZipPath)
            add(Crumb(zipFile.name) { onOpenZipEntry(state.activeZipPath, "") })
            val parts = state.zipInnerPrefix.trimEnd('/').split('/').filter { it.isNotEmpty() }
            var acc = ""
            parts.forEach { part ->
                acc = "$acc$part/"
                val target = acc
                add(Crumb(part) { onOpenZipEntry(state.activeZipPath, target) })
            }
        } else if (state.isRootBrowsing && !state.currentPath.startsWith(rootPath)) {
            add(Crumb("/") { onOpenDirectory("/") })
            val parts = state.currentPath.trim('/').split('/').filter { it.isNotEmpty() }
            var acc = ""
            parts.forEach { part ->
                acc = "$acc/$part"
                val target = acc
                add(Crumb(part) { onOpenDirectory(target) })
            }
        } else {
            add(Crumb(stringResource(R.string.common_internal_storage)) { onOpenDirectory(rootPath) })
            val rel = if (state.currentPath.startsWith(rootPath)) {
                state.currentPath.removePrefix(rootPath).trimStart('/')
            } else {
                state.currentPath.trimStart('/')
            }
            if (rel.isNotEmpty()) {
                val base = if (state.currentPath.startsWith(rootPath)) rootPath else ""
                var acc = base
                rel.split('/').filter { it.isNotEmpty() }.forEach { part ->
                    acc = "$acc/$part"
                    val target = acc
                    add(Crumb(part) { onOpenDirectory(target) })
                }
            }
        }
    }

    LaunchedEffect(crumbs.size) {
        if (crumbs.isNotEmpty()) {
            rowState.animateScrollToItem(crumbs.lastIndex)
        }
    }

    LazyRow(
        state = rowState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = spacing.listInsets.margin),
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(crumbs) { idx, crumb ->
            val isLast = idx == crumbs.lastIndex
            Box(
                modifier = Modifier
                    .clip(AppShapes.Full)
                    .background(
                        if (isLast) scheme.primaryContainer else currentSurfaceColor(SurfaceLevel.INSET),
                    )
                    .clickable(enabled = !isLast, onClick = crumb.onClick)
                    .padding(horizontal = AppSpace.space12, vertical = AppSpace.space6),
            ) {
                Text(
                    text = crumb.label,
                    style = AppText.CAPTION1.style(
                        emphasized = isLast,
                        fontFamily = AppTheme.fontFamily,
                    ),
                    color = if (isLast) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun TextInputDialog(
    title: String,
    initialValue: String,
    placeholder: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = AppShapes.Alert,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(placeholder) },
                singleLine = true,
                shape = AppShapes.Md,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { if (text.isNotBlank()) onConfirm(text.trim()) },
                shape = AppShapes.Full,
                enabled = text.isNotBlank(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}
