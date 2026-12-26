package com.origami.files.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.automirrored.rounded.Sort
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
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.ErrorStateView
import com.origami.files.ui.components.FileGridCell
import com.origami.files.ui.components.FileRow
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.LazyGroupedRowContainer
import com.origami.files.ui.components.ListSectionHeader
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
    onUploadFiles: (List<Uri>) -> Unit,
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
    lastAppliedLocationKey: String = "",
    onLocationScrollApplied: (String) -> Unit = {},
    getSavedScrollPosition: (locationKey: String, isGrid: Boolean) -> BrowserScrollPosition = { _, _ -> BrowserScrollPosition() },
    onSaveScrollPosition: (locationKey: String, isGrid: Boolean, index: Int, offset: Int) -> Unit = { _, _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val filteredItems = remember(state.items, state.searchQuery) {
        state.items.matchingNames(state.searchQuery)
    }
    val folders = remember(filteredItems) { filteredItems.filter { it.isDirectory } }
    val files = remember(filteredItems) { filteredItems.filter { !it.isDirectory } }

    LaunchedEffect(state.loadedLocationKey, state.locationKey, state.isLoading, gridView) {
        val settledKey = state.loadedLocationKey
        if (settledKey.isEmpty() || settledKey != state.locationKey || state.isLoading) return@LaunchedEffect
        if (lastAppliedLocationKey != settledKey) {
            val saved = getSavedScrollPosition(settledKey, gridView)
            if (gridView) {
                val maxIdx = (filteredItems.size - 1).coerceAtLeast(0)
                gridState.scrollToItem(saved.index.coerceIn(0, maxIdx), saved.offset.coerceAtLeast(0))
            } else {
                val totalLazyItems = folders.size + files.size +
                    (if (folders.isNotEmpty()) 1 else 0) +
                    (if (files.isNotEmpty()) 1 else 0)
                val maxIdx = (totalLazyItems - 1).coerceAtLeast(0)
                listState.scrollToItem(saved.index.coerceIn(0, maxIdx), saved.offset.coerceAtLeast(0))
            }
            onLocationScrollApplied(settledKey)
        }
        snapshotFlow {
            if (gridView) {
                gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
            } else {
                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            }
        }.collect { (index, offset) ->
            if (state.searchQuery.isEmpty() && state.items.isNotEmpty()) {
                onSaveScrollPosition(settledKey, gridView, index, offset)
            }
        }
    }

    var showMoreMenu by remember { mutableStateOf(false) }
    val isScrolled by remember(gridView, listState, gridState) {
        derivedStateOf {
            if (gridView) {
                gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 20
            } else {
                listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 20
            }
        }
    }
    var uploadLocation by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { documents ->
        if (documents.isNotEmpty() && state.inSmbMode && uploadLocation == state.locationKey) {
            onUploadFiles(documents)
        }
        uploadLocation = null
    }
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
                                    style = (if (isScrolled) AppText.PAGE_TITLE else AppText.LARGE_TITLE)
                                        .style(emphasized = true, fontFamily = AppTheme.fontFamily),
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
                                active = state.searchActive,
                                onClick = { onSearchActiveChange(!state.searchActive) },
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
                                    Text(
                                        text = stringResource(R.string.browser_menu_view),
                                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = AppSpace.space16, vertical = AppSpace.space6),
                                    )
                                    Row(
                                        modifier = Modifier
                                            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space4)
                                            .background(currentSurfaceColor(SurfaceLevel.INSET), AppShapes.Md)
                                            .padding(AppSpace.space4),
                                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                                    ) {
                                        val listSelected = !gridView
                                        Row(
                                            modifier = Modifier
                                                .clip(AppShapes.of(AppSpace.space12))
                                                .background(if (listSelected) scheme.secondaryContainer else Color.Transparent)
                                                .clickable {
                                                    if (gridView) onToggleGridView()
                                                }
                                                .padding(horizontal = AppSpace.space12, vertical = AppSpace.space8),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Rounded.ViewList,
                                                contentDescription = null,
                                                tint = if (listSelected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                                                modifier = Modifier.size(AppSpace.space18),
                                            )
                                            Text(
                                                text = stringResource(R.string.browser_view_list),
                                                style = AppText.FOOTNOTE.style(emphasized = listSelected, fontFamily = AppTheme.fontFamily),
                                                color = if (listSelected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .clip(AppShapes.of(AppSpace.space12))
                                                .background(if (gridView) scheme.secondaryContainer else Color.Transparent)
                                                .clickable {
                                                    if (!gridView) onToggleGridView()
                                                }
                                                .padding(horizontal = AppSpace.space12, vertical = AppSpace.space8),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                        ) {
                                            Icon(
                                                Icons.Rounded.GridView,
                                                contentDescription = null,
                                                tint = if (gridView) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                                                modifier = Modifier.size(AppSpace.space18),
                                            )
                                            Text(
                                                text = stringResource(R.string.browser_view_grid),
                                                style = AppText.FOOTNOTE.style(emphasized = gridView, fontFamily = AppTheme.fontFamily),
                                                color = if (gridView) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    HorizontalDivider(
                                        modifier = Modifier.padding(vertical = AppSpace.space6),
                                        thickness = AppSizes.hairline,
                                        color = scheme.outlineVariant,
                                    )
                                    Text(
                                        text = stringResource(R.string.browser_menu_sort),
                                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = AppSpace.space16, vertical = AppSpace.space4),
                                    )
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
                                                showMoreMenu = false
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

            // Single-row Breadcrumb Bar with merged Source Switcher dropdown on first crumb (DESIGN.md v3 §9.2)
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
                        val cfg = smbConnections.firstOrNull { it.id == pinned.connectionId }
                        if (cfg != null) onOpenSmb(cfg, pinned.remotePath.orEmpty())
                    } else {
                        onSwitchSourceDirectory(pinned.path)
                    }
                },
                onManagePinned = { showManagePinnedSheet = true },
                onOpenDirectory = onOpenDirectory,
                onOpenZipEntry = onOpenZipEntry,
                onOpenSmb = onOpenSmb,
                onEditSmb = onEditSmb,
                onAddSmb = onAddSmb,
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
                visible = clipboard != null && !state.inZipMode && !state.inSelectionMode &&
                    !(state.inSmbMode && clipboard.fromRoot || state.isRootBrowsing && clipboard.isRemote),
                enter = expandVertically(AppSprings.sortableMove()) + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                exit = shrinkVertically(tween(AppDurations.OVERLAY_ENTER_MS)) + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
            ) {
                val activeClipboard = clipboard ?: return@AnimatedVisibility
                val uploading = state.inSmbMode && !activeClipboard.isRemote && activeClipboard.mode == ClipboardMode.COPY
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
                            activeClipboard.items.size,
                        ),
                        modifier = Modifier.weight(1f),
                        style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onPrimaryContainer,
                    )
                    Row {
                        TextButton(onClick = onClearClipboard) { Text(stringResource(R.string.common_cancel)) }
                        Button(
                            onClick = onPasteHere,
                            enabled = !state.isLoading && state.error == null && state.loadedLocationKey == state.locationKey,
                            shape = AppShapes.Full,
                            contentPadding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space6),
                        ) {
                            Icon(if (uploading) Icons.Rounded.Upload else Icons.Rounded.ContentPaste, null, modifier = Modifier.size(AppSpace.space16))
                            Spacer(Modifier.width(AppSpace.space4))
                            Text(stringResource(if (uploading) R.string.transfer_upload else R.string.common_paste))
                        }
                    }
                }
            }

            // Main Content Area with M3E Pull-to-Refresh LoadingIndicator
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
                when {
                    state.error != null -> {
                        ErrorStateView(
                            icon = if (state.inSmbMode) Icons.Rounded.Dns else Icons.Rounded.FolderOpen,
                            title = if (state.inSmbMode) stringResource(R.string.browser_err_remote, state.activeSmbConfig?.protocol?.label ?: "") else stringResource(R.string.browser_err_dir),
                            description = state.error,
                            details = state.error,
                            retryLabel = stringResource(if (state.inSmbMode && state.activeSmbConfig != null) R.string.browser_retry_conn else R.string.common_retry),
                            onRetry = onRefresh,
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
                                val dividerInset = spacing.fileRowDividerInset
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
                    if (state.inSmbMode) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.browser_upload_files)) },
                            leadingIcon = { Icon(Icons.Rounded.Upload, null) },
                            enabled = !state.isLoading && state.error == null && state.loadedLocationKey == state.locationKey,
                            onClick = {
                                showCreateMenu = false
                                uploadLocation = state.locationKey
                                uploadPicker.launch(arrayOf("*/*"))
                            },
                        )
                    }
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
                    val selected = state.selectedPaths.toList()
                    val local = !state.inSmbMode && !state.inZipMode
                    ToolbarAction(Icons.Rounded.ContentCopy, stringResource(R.string.common_copy), enabled = !state.inZipMode) { onCopySelected(selected) }
                    ToolbarAction(Icons.Rounded.ContentCut, stringResource(R.string.common_cut), enabled = !state.inZipMode) { onMoveSelected(selected) }
                    if (state.inSmbMode) {
                        ToolbarAction(Icons.Rounded.Download, stringResource(R.string.common_download), tint = scheme.primary) {
                            onDownloadSelectedSmb(selected)
                            onClearSelection()
                        }
                    } else {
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
            shape = AppShapes.Card,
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
            shape = AppShapes.Card,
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
        shape = AppShapes.Card,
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
