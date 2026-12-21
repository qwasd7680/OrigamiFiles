package com.origami.files.ui.screens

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
            state.activeSmbConfig != null -> append("${state.activeSmbConfig.protocol.label} · ${filteredItems.size} 项")
            state.isRootBrowsing -> append("ROOT · ${filteredItems.size} 项")
            state.inZipMode -> append("ZIP · ${filteredItems.size} 项")
            else -> append("${filteredItems.size} 项")
        }
        if (state.isNumericSortActive) {
            append(" · 序号排序")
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
                                contentDescription = "取消选择",
                                onClick = onClearSelection,
                            )
                            Text(
                                text = "已选 ${state.selectedPaths.size} 项",
                                style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                            )
                        }
                        GlassCircleButton(
                            icon = Icons.Rounded.SelectAll,
                            contentDescription = "全选",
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
                                    contentDescription = if (atHomeRoot) "返回主页" else "返回上一级",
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
                                contentDescription = "搜索",
                                active = state.searchActive,
                                onClick = { onSearchActiveChange(!state.searchActive) },
                            )
                            GlassCircleButton(
                                icon = if (gridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                                contentDescription = "切换视图",
                                onClick = onToggleGridView,
                            )
                            Box {
                                GlassCircleButton(
                                    icon = Icons.AutoMirrored.Rounded.Sort,
                                    contentDescription = "排序",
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
                                                    text = if (selected) "${field.label}（${if (sortAscending) "升序" else "降序"}）" else field.label,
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
                    placeholder = { Text("在当前目录搜索…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(Icons.Rounded.Close, "清除")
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
                        text = "压缩包虚拟浏览",
                        style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onPrimaryContainer,
                    )
                    TextButton(onClick = onExtractZipHere) {
                        Icon(Icons.Rounded.Unarchive, null, modifier = Modifier.size(AppSpace.space16))
                        Spacer(Modifier.width(AppSpace.space4))
                        Text("解压到此处")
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
                        text = "待${if (activeClipboard.mode == ClipboardMode.COPY) "复制" else "移动"} ${activeClipboard.paths.size} 项",
                        style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onPrimaryContainer,
                    )
                    Row {
                        TextButton(onClick = onClearClipboard) { Text("取消") }
                        Button(
                            onClick = onPasteHere,
                            shape = AppShapes.Full,
                            contentPadding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space6),
                        ) {
                            Icon(Icons.Rounded.ContentPaste, null, modifier = Modifier.size(AppSpace.space16))
                            Spacer(Modifier.width(AppSpace.space4))
                            Text("粘贴")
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
                            title = if (state.inSmbMode) "${state.activeSmbConfig?.protocol?.label} 连接失败" else "无法访问此目录",
                            description = state.error,
                            actionLabel = if (state.inSmbMode && state.activeSmbConfig != null) "重试连接" else "重试",
                            onAction = onRefresh,
                        )
                    }
                    filteredItems.isEmpty() && !state.isLoading -> {
                        EmptyStateView(
                            icon = Icons.Rounded.FolderOpen,
                            title = if (state.searchQuery.isNotBlank()) "未找到匹配项" else "空文件夹",
                            description = if (state.searchQuery.isNotBlank()) "尝试缩短或更换搜索词" else "点击右下角 + 可以新建文件夹或文本文件",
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
                                            ListSectionHeader(title = "文件夹（${folders.size}）", topPadding = AppSpace.space10)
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
                                                title = "文件（${files.size}）",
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
                        contentDescription = "新建",
                        modifier = Modifier.graphicsLayer { rotationZ = fabRotation },
                    )
                }
                DropdownMenu(
                    expanded = showCreateMenu,
                    onDismissRequest = { showCreateMenu = false },
                    shape = AppShapes.Xl,
                ) {
                    DropdownMenuItem(
                        text = { Text("新建文件夹") },
                        leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) },
                        onClick = {
                            showCreateMenu = false
                            showNewFolderDialog = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("新建文本文件") },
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
                        ToolbarAction(Icons.Rounded.Download, "下载", tint = scheme.primary) {
                            onDownloadSelectedSmb(selected)
                            onClearSelection()
                        }
                    } else {
                        ToolbarAction(Icons.Rounded.ContentCopy, "复制", enabled = local) { onCopySelected(selected) }
                        ToolbarAction(Icons.AutoMirrored.Rounded.DriveFileMove, "移动", enabled = local) { onMoveSelected(selected) }
                        ToolbarAction(Icons.Rounded.Share, "分享", enabled = local) { onShareSelected(selected) }
                        ToolbarAction(Icons.Rounded.FolderZip, "压缩", enabled = local) { showCompressDialog = true }
                    }
                    ToolbarAction(Icons.Rounded.Delete, "删除", tint = AppTheme.status.destructive, enabled = !state.inZipMode) {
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
            title = "重命名",
            initialValue = target.name,
            placeholder = "输入新名称",
            confirmLabel = "保存",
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
            title = { Text("删除“${target.name}”？") },
            text = { Text("此操作会永久删除该文件或文件夹，无法撤销。") },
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
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteSingleTarget = null }) { Text("取消") }
            },
        )
    }

    if (showNewFolderDialog) {
        TextInputDialog(
            title = "新建文件夹",
            initialValue = "",
            placeholder = "输入文件夹名称",
            confirmLabel = "创建",
            onConfirm = {
                onCreateFolder(it)
                showNewFolderDialog = false
            },
            onDismiss = { showNewFolderDialog = false },
        )
    }

    if (showNewFileDialog) {
        TextInputDialog(
            title = "新建文本文件",
            initialValue = "未命名.txt",
            placeholder = "输入文件名（含扩展名）",
            confirmLabel = "创建",
            onConfirm = {
                onCreateTextFile(it)
                showNewFileDialog = false
            },
            onDismiss = { showNewFileDialog = false },
        )
    }

    if (showCompressDialog) {
        TextInputDialog(
            title = "压缩为 ZIP",
            initialValue = "归档.zip",
            placeholder = "输入压缩包名称",
            confirmLabel = "开始压缩",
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
            title = { Text("删除 ${state.selectedPaths.size} 项？") },
            text = { Text("此操作会永久删除所选文件或文件夹，无法撤销。") },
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
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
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
                            text = if (item.isDirectory) "文件夹" else "${item.category.displayName} · ${FileFormatters.formatBytes(item.sizeBytes)}",
                            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(Modifier.height(AppSpace.space6))
                GroupedListSection {
                    PrismListRow(
                        title = if (item.isDirectory) "打开文件夹" else "预览 / 打开",
                        leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = onOpen,
                    )
                    ListRowDivider()
                    PrismListRow(
                        title = "多选模式",
                        leadingIcon = Icons.Rounded.SelectAll,
                        onClick = onSelect,
                    )
                    if (onTogglePin != null) {
                        ListRowDivider()
                        PrismListRow(
                            title = if (isPinnedToTopBar) "从顶部栏取消固定" else "固定到顶部栏",
                            leadingIcon = Icons.Rounded.PushPin,
                            onClick = onTogglePin,
                        )
                    }
                    if (!item.isVirtualZipEntry) {
                        if (item.isRemoteSmb) {
                            ListRowDivider()
                            PrismListRow(
                                title = if (item.isDirectory) "下载文件夹到本地" else "下载到本地（Download）",
                                leadingIcon = Icons.Rounded.Download,
                                onClick = onDownloadSmb,
                            )
                        }
                        if (!item.isRemoteSmb) {
                            ListRowDivider()
                            PrismListRow(
                                title = "复制",
                                leadingIcon = Icons.Rounded.ContentCopy,
                                onClick = onCopy,
                            )
                            ListRowDivider()
                            PrismListRow(
                                title = "移动",
                                leadingIcon = Icons.AutoMirrored.Rounded.DriveFileMove,
                                onClick = onMove,
                            )
                        }
                        ListRowDivider()
                        PrismListRow(
                            title = "重命名",
                            leadingIcon = Icons.Rounded.DriveFileRenameOutline,
                            onClick = onRename,
                        )
                        if (!item.isDirectory && !item.isRemoteSmb && !item.isRootProtected) {
                            ListRowDivider()
                            PrismListRow(
                                title = "分享",
                                leadingIcon = Icons.Rounded.Share,
                                onClick = onShare,
                            )
                        }
                    }
                    ListRowDivider()
                    PrismListRow(
                        title = "详细信息",
                        leadingIcon = Icons.Rounded.Info,
                        onClick = onDetails,
                    )
                }

                if (!item.isVirtualZipEntry) {
                    Spacer(Modifier.height(AppSpace.space12))
                    GroupedListSection {
                        PrismListRow(
                            title = "删除",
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
                label = "内部存储",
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
                label = "快捷栏",
                selected = false,
                onClick = onManagePinned,
            )
        }
        item(key = "src_add_smb") {
            SourceChip(
                icon = Icons.Rounded.Add,
                label = "远程",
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
                        text = "自定义顶部快捷栏",
                        style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        modifier = Modifier.padding(horizontal = AppSpace.space20, vertical = AppSpace.space10),
                    )
                    Text(
                        text = "添加常用文件夹（如 Download）并调整显示顺序，长按顶部栏快捷项也可打开此菜单。",
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = AppSpace.space20, vertical = AppSpace.space4),
                    )
                }

                if (currentCandidate != null) {
                    val already = PinnedFolderStore.isPinned(pinnedFolders, currentCandidate.path)
                    item {
                        ListSectionHeader(title = "当前目录", topPadding = AppSpace.space14)
                        GroupedListSection {
                            PrismListRow(
                                title = currentCandidate.label,
                                subtitle = currentCandidate.path,
                                leadingIcon = Icons.Rounded.PushPin,
                                leadingPlateColor = if (already) scheme.outline else scheme.primary,
                                value = if (already) "已固定" else "添加",
                                onClick = {
                                    if (already) onRemove(currentCandidate.path) else onAdd(currentCandidate)
                                },
                            )
                        }
                    }
                }

                item {
                    ListSectionHeader(title = "已固定（${pinnedFolders.size}）", topPadding = AppSpace.space18)
                }
                if (pinnedFolders.isEmpty()) {
                    item {
                        Text(
                            text = "尚未固定自定义文件夹，可从下方常用目录快速添加，或在文件列表中长按任意文件夹选择「固定到顶部栏」。",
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
                                                    contentDescription = "上移",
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
                                                    contentDescription = "下移",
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
                                                    contentDescription = "移除",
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
                        ListSectionHeader(title = "常用目录快速添加", topPadding = AppSpace.space18)
                        GroupedListSection {
                            presets.forEachIndexed { idx, preset ->
                                if (idx > 0) ListRowDivider()
                                val pinned = PinnedFolderStore.isPinned(pinnedFolders, preset.path)
                                PrismListRow(
                                    title = preset.label,
                                    subtitle = preset.path,
                                    leadingIcon = Icons.Rounded.Folder,
                                    value = if (pinned) "已添加" else "添加",
                                    trailing = if (pinned) {
                                        {
                                            Icon(
                                                Icons.Rounded.Check,
                                                contentDescription = "已添加",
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
                            title = "添加远程服务器（SMB / FTP / SFTP / WebDAV）",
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
            add(Crumb("内部存储") { onOpenDirectory(rootPath) })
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
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
