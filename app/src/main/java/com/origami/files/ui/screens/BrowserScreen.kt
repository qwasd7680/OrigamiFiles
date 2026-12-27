package com.origami.files.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.data.*
import com.origami.files.ui.components.*
import com.origami.files.ui.components.TextInputDialog as SharedTextInputDialog
import com.origami.files.ui.theme.*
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
    val filteredItems = remember(state.items, state.searchQuery) { state.items.matchingNames(state.searchQuery) }
    val folders = remember(filteredItems) { filteredItems.filter { it.isDirectory } }
    val files = remember(filteredItems) { filteredItems.filter { !it.isDirectory } }

    LaunchedEffect(state.loadedLocationKey, state.locationKey, state.isLoading, gridView) {
        val settled = state.loadedLocationKey
        if (settled.isEmpty() || settled != state.locationKey || state.isLoading) return@LaunchedEffect
        if (lastAppliedLocationKey != settled) {
            val saved = getSavedScrollPosition(settled, gridView)
            if (gridView) gridState.scrollToItem(saved.index.coerceIn(0, (filteredItems.size - 1).coerceAtLeast(0)), saved.offset.coerceAtLeast(0))
            else {
                val total = folders.size + files.size + (if (folders.isNotEmpty()) 1 else 0) + (if (files.isNotEmpty()) 1 else 0)
                listState.scrollToItem(saved.index.coerceIn(0, (total - 1).coerceAtLeast(0)), saved.offset.coerceAtLeast(0))
            }
            onLocationScrollApplied(settled)
        }
        snapshotFlow {
            if (gridView) gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
            else listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { (idx, off) -> if (state.searchQuery.isEmpty() && state.items.isNotEmpty()) onSaveScrollPosition(settled, gridView, idx, off) }
    }

    val isScrolled by remember(gridView, listState, gridState) {
        derivedStateOf {
            if (gridView) gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 20
            else listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 20
        }
    }
    var uploadLocation by rememberSaveable { mutableStateOf<String?>(null) }
    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { docs ->
        if (docs.isNotEmpty() && state.inSmbMode && uploadLocation == state.locationKey) onUploadFiles(docs)
        uploadLocation = null
    }
    var showMoreMenu by remember { mutableStateOf(false) }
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
            state.inZipMode -> "ZIP · "
            else -> ""
        }
        append(if (prefix.isEmpty()) stringResource(R.string.common_items_count, filteredItems.size) else stringResource(R.string.browser_subtitle_items, prefix, filteredItems.size))
        if (state.isNumericSortActive) append(stringResource(R.string.browser_subtitle_numeric))
    }

    Box(modifier.fillMaxSize().background(currentSurfaceColor(SurfaceLevel.PAGE))) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            AnimatedContent(
                targetState = state.inSelectionMode,
                transitionSpec = {
                    (fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) + slideInVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { if (targetState) -it / 4 else it / 4 }) togetherWith
                        (fadeOut(tween(AppDurations.ICON_EXIT_MS)) + slideOutVertically(tween(AppDurations.ICON_EXIT_MS)) { if (targetState) it / 4 else -it / 4 })
                },
                label = "browserTopBar",
            ) { inSelect ->
                if (inSelect) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space10), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                            GlassCircleButton(Icons.Rounded.Close, stringResource(R.string.browser_deselect_cd), onClick = onClearSelection)
                            Text(stringResource(R.string.browser_selected_count, state.selectedPaths.size), style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
                        }
                        GlassCircleButton(Icons.Rounded.SelectAll, stringResource(R.string.common_select_all), onClick = onSelectAll)
                    }
                } else {
                    val curNorm = StorageScanPruner.normalizePath(state.currentPath)
                    val rootNorm = StorageScanPruner.normalizePath(rootPath)
                    val entryNorm = state.entryRootPath?.takeIf(String::isNotEmpty)?.let(StorageScanPruner::normalizePath)
                    val atHomeRoot = BrowserNavigationPolicy.isAtReturnToHomeRoot(state.toLocation(), rootPath, rootModeEnabled)
                    val showBack = state.openedFromHome || state.inZipMode || (state.inSmbMode && state.smbPath.isNotEmpty()) || state.hasZipReturnOrigin ||
                        (curNorm.isNotEmpty() && curNorm != rootNorm && curNorm != "/" && curNorm != entryNorm)
                    Row(Modifier.fillMaxWidth().padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space8), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                            if (showBack) GlassCircleButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(if (atHomeRoot) R.string.browser_nav_home_cd else R.string.browser_nav_up_cd), onClick = onNavigateUp)
                            Column(Modifier.weight(1f)) {
                                Text(state.displayTitle, style = (if (isScrolled) AppText.PAGE_TITLE else AppText.LARGE_TITLE).style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(subtitleText, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily).toTabular(), color = scheme.onSurfaceVariant, maxLines = 1)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                            GlassCircleButton(Icons.Rounded.Search, stringResource(R.string.common_search), onClick = { onSearchActiveChange(!state.searchActive) }, active = state.searchActive)
                            Box {
                                GlassCircleButton(Icons.Rounded.MoreHoriz, stringResource(R.string.browser_more_options_cd), onClick = { showMoreMenu = true })
                                DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }, shape = AppShapes.Xl) {
                                    Text(stringResource(R.string.browser_menu_view), style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = AppSpace.space16, vertical = AppSpace.space6))
                                    Row(Modifier.padding(horizontal = AppSpace.space12, vertical = AppSpace.space4), horizontalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                                        PillChip(stringResource(R.string.browser_view_list), !gridView, { if (gridView) onToggleGridView() }, icon = Icons.AutoMirrored.Rounded.ViewList)
                                        PillChip(stringResource(R.string.browser_view_grid), gridView, { if (!gridView) onToggleGridView() }, icon = Icons.Rounded.GridView)
                                    }
                                    HorizontalDivider(Modifier.padding(vertical = AppSpace.space6), thickness = AppSizes.hairline, color = scheme.outlineVariant)
                                    Text(stringResource(R.string.browser_menu_sort), style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = AppSpace.space16, vertical = AppSpace.space4))
                                    SortField.entries.forEach { field ->
                                        val selected = sortField == field
                                        val label = if (selected) stringResource(R.string.browser_sort_dir, field.label, stringResource(if (sortAscending) R.string.common_ascending else R.string.common_descending)) else field.label
                                        DropdownMenuItem({ Text(label) }, { onSetSort(field, if (selected) !sortAscending else true); showMoreMenu = false }, leadingIcon = { if (selected) Icon(Icons.Rounded.Check, null) })
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = state.searchActive && !state.inSelectionMode) {
                OrigamiSearchField(state.searchQuery, onSearchQueryChange, stringResource(R.string.browser_search_placeholder), Modifier.padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space4))
            }

            BreadcrumbBar(
                state, rootPath, rootModeEnabled, smbConnections, pinnedFolders,
                onOpenLocal = { onSwitchSourceDirectory(rootPath) },
                onOpenRoot = { onSwitchSourceDirectory("/") },
                onOpenPinned = { p -> if (p.isRemote) smbConnections.firstOrNull { it.id == p.connectionId }?.let { onOpenSmb(it, p.remotePath.orEmpty()) } else onSwitchSourceDirectory(p.path) },
                onManagePinned = { showManagePinned = true },
                onOpenDirectory = onOpenDirectory,
                onOpenZipEntry = onOpenZipEntry,
                onOpenSmb = onOpenSmb,
                onEditSmb = onEditSmb,
                onAddSmb = onAddSmb,
                modifier = Modifier.padding(vertical = AppSpace.space4),
            )

            AnimatedVisibility(state.inZipMode, enter = expandVertically(AppSprings.sortableMove()) + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)), exit = shrinkVertically(tween(AppDurations.OVERLAY_ENTER_MS)) + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS))) {
                Row(Modifier.fillMaxWidth().padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space4).clip(AppShapes.Lg).background(scheme.primaryContainer).padding(horizontal = AppSpace.space14, vertical = AppSpace.space8), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.browser_zip_banner), style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onPrimaryContainer)
                    TextButton(onClick = onExtractZipHere) { Icon(Icons.Rounded.Unarchive, null, Modifier.size(AppSpace.space16)); Spacer(Modifier.width(AppSpace.space4)); Text(stringResource(R.string.browser_extract_here)) }
                }
            }

            AnimatedVisibility(
                visible = clipboard != null && !state.inZipMode && !state.inSelectionMode && !(state.inSmbMode && clipboard.fromRoot || state.isRootBrowsing && clipboard.isRemote),
                enter = expandVertically(AppSprings.sortableMove()) + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
                exit = shrinkVertically(tween(AppDurations.OVERLAY_ENTER_MS)) + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
            ) {
                val cb = clipboard ?: return@AnimatedVisibility
                val uploading = state.inSmbMode && !cb.isRemote && cb.mode == ClipboardMode.COPY
                Row(Modifier.fillMaxWidth().padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space4).clip(AppShapes.Lg).background(scheme.primaryContainer).padding(start = AppSpace.space14, end = AppSpace.space6, top = AppSpace.space4, bottom = AppSpace.space4), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(if (cb.mode == ClipboardMode.COPY) R.string.browser_clipboard_copy else R.string.browser_clipboard_move, cb.items.size), Modifier.weight(1f), style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onPrimaryContainer)
                    Row {
                        TextButton(onClick = onClearClipboard) { Text(stringResource(R.string.common_cancel)) }
                        Button(onClick = onPasteHere, enabled = !state.isLoading && state.error == null && state.loadedLocationKey == state.locationKey, shape = AppShapes.Full, contentPadding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space6)) {
                            Icon(if (uploading) Icons.Rounded.Upload else Icons.Rounded.ContentPaste, null, Modifier.size(AppSpace.space16)); Spacer(Modifier.width(AppSpace.space4)); Text(stringResource(if (uploading) R.string.transfer_upload else R.string.common_paste))
                        }
                    }
                }
            }

            val pullState = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = state.isLoading, onRefresh = onRefresh, state = pullState,
                indicator = { PullToRefreshDefaults.LoadingIndicator(pullState, state.isLoading, Modifier.align(Alignment.TopCenter)) },
                modifier = Modifier.weight(1f),
            ) {
                val listBottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance + AppSpace.space72
                when {
                    state.error != null -> ErrorStateView(
                        title = if (state.inSmbMode) stringResource(R.string.browser_err_remote, state.activeSmbConfig?.protocol?.label ?: "") else stringResource(R.string.browser_err_dir),
                        description = state.error,
                        retryLabel = stringResource(if (state.inSmbMode && state.activeSmbConfig != null) R.string.browser_retry_conn else R.string.common_retry),
                        onRetry = onRefresh,
                        details = state.error,
                        icon = if (state.inSmbMode) Icons.Rounded.Dns else Icons.Rounded.FolderOpen,
                    )
                    filteredItems.isEmpty() && !state.isLoading -> EmptyStateView(Icons.Rounded.FolderOpen, stringResource(if (state.searchQuery.isNotBlank()) R.string.browser_empty_search_title else R.string.browser_empty_folder_title), stringResource(if (state.searchQuery.isNotBlank()) R.string.browser_empty_search_desc else R.string.browser_empty_folder_desc))
                    else -> AnimatedContent(gridView, transitionSpec = { (fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) + scaleIn(tween(AppDurations.OVERLAY_ENTER_MS), 0.97f)) togetherWith fadeOut(tween(AppDurations.ICON_EXIT_MS)) }, label = "browserLayout") { isGrid ->
                        if (isGrid) {
                            val cols = (spacing.screenWidth / spacing.gridMinCellWidth).toInt().coerceAtLeast(3)
                            LazyVerticalGrid(
                                state = gridState, columns = GridCells.Fixed(cols),
                                contentPadding = PaddingValues(start = spacing.listInsets.margin, end = spacing.listInsets.margin, top = AppSpace.space8, bottom = listBottom),
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space8), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8), modifier = Modifier.fillMaxSize(),
                            ) {
                                items(filteredItems, key = { it.path }, contentType = { if (it.isDirectory) "folder" else "file" }) { item ->
                                    FileGridCell(item, state.inSelectionMode, item.path in state.selectedPaths, { if (state.inSelectionMode) onToggleSelect(item.path) else onOpenItem(item, filteredItems) }, { onToggleSelect(item.path) }, Modifier.animateItem(tween(AppDurations.MID_MS), AppSprings.sortableMove(), tween(AppDurations.SHORT_MS)))
                                }
                            }
                        } else {
                            val folderHeader = stringResource(R.string.browser_section_folders, folders.size)
                            val fileHeader = stringResource(R.string.browser_section_files, files.size)
                            val sections = listOfNotNull(
                                folders.takeIf(List<FileItem>::isNotEmpty)?.let { Triple("folder", folderHeader, it) },
                                files.takeIf(List<FileItem>::isNotEmpty)?.let { Triple("file", fileHeader, it) },
                            )
                            LazyColumn(modifier = Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(top = AppSpace.space4, bottom = listBottom)) {
                                sections.forEachIndexed { sIdx, (kind, header, items) ->
                                    item(key = "header_$kind", contentType = "header") { ListSectionHeader(header, topPadding = if (sIdx == 0) AppSpace.space10 else AppSpace.space22) }
                                    itemsIndexed(items, key = { _, it -> it.path }, contentType = { _, _ -> kind }) { idx, item ->
                                        LazyGroupedRowContainer(idx, items.size, Modifier.animateItem(tween(AppDurations.MID_MS), AppSprings.sortableMove(), tween(AppDurations.SHORT_MS)), dividerStartInset = spacing.fileRowDividerInset) {
                                            FileRow(item, state.inSelectionMode, item.path in state.selectedPaths, { if (state.inSelectionMode) onToggleSelect(item.path) else onOpenItem(item, filteredItems) }, { quickActionItem = item }, { quickActionItem = item })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val fabRot by animateFloatAsState(if (showCreateMenu) 45f else 0f, AppSprings.dialog(), label = "fabRotate")
        AnimatedVisibility(
            visible = !state.inSelectionMode && !state.inZipMode,
            enter = scaleIn(AppSprings.dialog()) + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
            exit = scaleOut(tween(AppDurations.PRESS_MS)) + fadeOut(tween(AppDurations.FAST_FADE_MS)),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = spacing.listInsets.margin, bottom = bottomPadding.calculateBottomPadding() + AppSpace.space16),
        ) {
            Box {
                FloatingActionButton({ showCreateMenu = true }, shape = AppShapes.Xl, containerColor = scheme.primary, contentColor = scheme.onPrimary) {
                    Icon(Icons.Rounded.Add, stringResource(R.string.browser_new_cd), Modifier.graphicsLayer { rotationZ = fabRot })
                }
                DropdownMenu(expanded = showCreateMenu, onDismissRequest = { showCreateMenu = false }, shape = AppShapes.Xl) {
                    if (state.inSmbMode) DropdownMenuItem({ Text(stringResource(R.string.browser_upload_files)) }, { showCreateMenu = false; uploadLocation = state.locationKey; uploadPicker.launch(arrayOf("*/*")) }, leadingIcon = { Icon(Icons.Rounded.Upload, null) }, enabled = !state.isLoading && state.error == null && state.loadedLocationKey == state.locationKey)
                    DropdownMenuItem({ Text(stringResource(R.string.browser_new_folder)) }, { showCreateMenu = false; showNewFolder = true }, leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) })
                    DropdownMenuItem({ Text(stringResource(R.string.browser_new_text)) }, { showCreateMenu = false; showNewFile = true }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.NoteAdd, null) })
                }
            }
        }

        AnimatedVisibility(
            visible = state.inSelectionMode,
            enter = slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)),
            exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = AppSpace.space16, vertical = AppSpace.space14),
        ) {
            GlassSurface(shape = AppShapes.Full, preset = GlassPreset.PILL, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space8, vertical = AppSpace.space6), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    val sel = state.selectedPaths.toList()
                    val local = !state.inSmbMode && !state.inZipMode
                    ToolbarAction(Icons.Rounded.ContentCopy, stringResource(R.string.common_copy), enabled = !state.inZipMode) { onCopySelected(sel) }
                    ToolbarAction(Icons.Rounded.ContentCut, stringResource(R.string.common_cut), enabled = !state.inZipMode) { onMoveSelected(sel) }
                    if (state.inSmbMode) ToolbarAction(Icons.Rounded.Download, stringResource(R.string.common_download), tint = scheme.primary) { onDownloadSelectedSmb(sel); onClearSelection() }
                    else {
                        ToolbarAction(Icons.Rounded.Share, stringResource(R.string.common_share), enabled = local) { onShareSelected(sel) }
                        ToolbarAction(Icons.Rounded.FolderZip, stringResource(R.string.common_compress), enabled = local) { showCompress = true }
                    }
                    ToolbarAction(Icons.Rounded.Delete, stringResource(R.string.common_delete), tint = AppTheme.status.destructive, enabled = !state.inZipMode) { showDeleteConfirm = true }
                }
            }
        }
    }

    quickActionItem?.let { item ->
        val pin = if (item.isDirectory && !item.isVirtualZipEntry) PinnedFolder(item.path, item.name, if (item.isRemoteSmb) (item.smbConnectionId ?: state.activeSmbConfig?.id) else null, if (item.isRemoteSmb) item.smbRelativePath else null) else null
        QuickFileActionSheet(
            item = item,
            isPinnedToTopBar = pin?.let { PinnedFolderStore.isPinned(pinnedFolders, it.path) } ?: false,
            onTogglePin = pin?.let { c -> { quickActionItem = null; onTogglePinnedFolder(c) } },
            onOpen = { quickActionItem = null; onOpenItem(item, filteredItems) },
            onSelect = { quickActionItem = null; onToggleSelect(item.path) },
            onCopy = { quickActionItem = null; onCopySelected(listOf(item.path)) },
            onMove = { quickActionItem = null; onMoveSelected(listOf(item.path)) },
            onRename = { quickActionItem = null; renameTarget = item },
            onShare = { quickActionItem = null; onShareSelected(listOf(item.path)) },
            onDownloadSmb = { quickActionItem = null; onDownloadSmbItem(item) },
            onDetails = { quickActionItem = null; onShowDetails(item) },
            onDelete = { quickActionItem = null; deleteSingleTarget = item },
            onDismiss = { quickActionItem = null },
        )
    }
    renameTarget?.let { t -> SharedTextInputDialog(stringResource(R.string.common_rename), t.name, stringResource(R.string.browser_rename_placeholder), stringResource(R.string.common_save), { onRenameItem(t, it); renameTarget = null }, { renameTarget = null }) }
    deleteSingleTarget?.let { t -> ConfirmDeleteDialog(stringResource(R.string.browser_delete_single_title, t.name), stringResource(R.string.browser_delete_single_msg), onConfirm = { onDeleteSelected(listOf(t.path)); deleteSingleTarget = null }, onDismiss = { deleteSingleTarget = null }) }
    if (showNewFolder) SharedTextInputDialog(stringResource(R.string.browser_new_folder), "", stringResource(R.string.browser_new_folder_placeholder), stringResource(R.string.common_create), { onCreateFolder(it); showNewFolder = false }, { showNewFolder = false })
    if (showNewFile) SharedTextInputDialog(stringResource(R.string.browser_new_text), stringResource(R.string.browser_default_text_name), stringResource(R.string.browser_new_text_placeholder), stringResource(R.string.common_create), { onCreateTextFile(it); showNewFile = false }, { showNewFile = false })
    if (showCompress) SharedTextInputDialog(stringResource(R.string.browser_compress_title), stringResource(R.string.browser_default_zip_name), stringResource(R.string.browser_compress_placeholder), stringResource(R.string.browser_compress_confirm), { onCompressSelected(state.selectedPaths.toList(), it); showCompress = false }, { showCompress = false })
    if (showDeleteConfirm) ConfirmDeleteDialog(stringResource(R.string.browser_delete_multi_title, state.selectedPaths.size), stringResource(R.string.browser_delete_multi_msg), onConfirm = { onDeleteSelected(state.selectedPaths.toList()); showDeleteConfirm = false }, onDismiss = { showDeleteConfirm = false })
    if (showManagePinned) {
        val candidate = when {
            state.inZipMode -> null
            state.activeSmbConfig != null -> {
                val cfg = state.activeSmbConfig; val rel = state.smbPath.trim('/')
                PinnedFolder("${cfg.protocol.uriScheme}://${cfg.id}/$rel".trimEnd('/'), rel.substringAfterLast('/').ifBlank { cfg.displayLabel }, cfg.id, rel)
            }
            else -> StorageScanPruner.normalizePath(state.currentPath).let { norm -> if (norm == StorageScanPruner.normalizePath(rootPath) || norm == "/") null else PinnedFolder(norm, File(norm).name.ifBlank { norm }) }
        }
        ManagePinnedFoldersSheet(rootPath, pinnedFolders, candidate, onAddPinnedFolder, onRemovePinnedFolder, onMovePinnedFolder, { showManagePinned = false; onAddSmb() }, { showManagePinned = false })
    }
}

@Composable
private fun ToolbarAction(icon: ImageVector, label: String, tint: Color = AppTheme.colorScheme.onSurface, enabled: Boolean = true, onClick: () -> Unit) {
    val fg = if (enabled) tint else AppTheme.colorScheme.outline
    Column(Modifier.clip(AppShapes.Md).clickable(enabled = enabled, onClick = onClick).padding(horizontal = AppSpace.space10, vertical = AppSpace.space6), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
        Icon(icon, label, tint = fg, modifier = Modifier.size(AppSpace.space20))
        Text(label, style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = fg)
    }
}

/** Forwarding wrapper preserving `com.origami.files.ui.screens.TextInputDialog` signature for sibling files. */
@Composable
fun TextInputDialog(title: String, initialValue: String, placeholder: String, confirmLabel: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) =
    SharedTextInputDialog(title, initialValue, placeholder, confirmLabel, onConfirm, onDismiss)
