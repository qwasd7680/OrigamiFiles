package com.origami.files.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.data.ClipboardMode
import com.origami.files.data.ClipboardState
import com.origami.files.data.FileItem
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.SortField
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FileGridCell
import com.origami.files.ui.components.FileRow
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import java.io.File

@Composable
fun BrowserScreen(
    state: BrowserState,
    rootPath: String,
    rootModeEnabled: Boolean,
    smbConnections: List<SmbConnectionConfig>,
    gridView: Boolean,
    sortField: SortField,
    sortAscending: Boolean,
    clipboard: ClipboardState?,
    onNavigateUp: () -> Unit,
    onOpenDirectory: (String) -> Unit,
    onOpenZipEntry: (String, String) -> Unit,
    onOpenSmb: (SmbConnectionConfig, String) -> Unit,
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
    onCopySelected: (List<String>) -> Unit,
    onMoveSelected: (List<String>) -> Unit,
    onShareSelected: (List<String>) -> Unit,
    onCompressSelected: (List<String>, String) -> Unit,
    onDeleteSelected: (List<String>) -> Unit,
    onPasteHere: () -> Unit,
    onClearClipboard: () -> Unit,
    onExtractZipHere: () -> Unit,
    bottomPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val filteredItems = remember(state.items, state.searchQuery) {
        val q = state.searchQuery.trim().lowercase()
        if (q.isEmpty()) state.items else state.items.filter { it.name.lowercase().contains(q) }
    }
    val folders = remember(filteredItems) { filteredItems.filter { it.isDirectory } }
    val files = remember(filteredItems) { filteredItems.filter { !it.isDirectory } }

    var showSortMenu by remember { mutableStateOf(false) }
    var showCreateMenu by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showCompressDialog by remember { mutableStateOf(false) }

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
            if (state.inSelectionMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                        .padding(horizontal = spacing.listInsets.margin, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (state.inZipMode || state.inSmbMode || (state.currentPath.isNotEmpty() && state.currentPath != (if (rootModeEnabled) "/" else rootPath))) {
                            GlassCircleButton(
                                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "返回上一级",
                                onClick = onNavigateUp,
                            )
                        }
                        Text(
                            text = state.displayTitle,
                            style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassCircleButton(
                            icon = Icons.Rounded.Search,
                            contentDescription = "搜索",
                            active = state.searchActive,
                            onClick = { onSearchActiveChange(!state.searchActive) },
                        )
                        GlassCircleButton(
                            icon = if (gridView) Icons.Rounded.ViewList else Icons.Rounded.GridView,
                            contentDescription = "切换视图",
                            onClick = onToggleGridView,
                        )
                        Box {
                            GlassCircleButton(
                                icon = Icons.Rounded.Sort,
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

            // Inline Search Bar
            AnimatedVisibility(visible = state.searchActive && !state.inSelectionMode) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin, vertical = 4.dp),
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

            // Source Switcher Bar (Local / Root / SMB shares)
            if (!state.inSelectionMode) {
                SourceSwitcherBar(
                    state = state,
                    rootPath = rootPath,
                    rootModeEnabled = rootModeEnabled,
                    smbConnections = smbConnections,
                    onOpenLocal = { onOpenDirectory(rootPath) },
                    onOpenRoot = { onOpenDirectory("/") },
                    onOpenSmb = { cfg -> onOpenSmb(cfg, "") },
                    onAddSmb = onAddSmb,
                )
            }

            // Breadcrumb Pills
            BreadcrumbBar(
                state = state,
                rootPath = rootPath,
                onOpenDirectory = onOpenDirectory,
                onOpenZipEntry = onOpenZipEntry,
                onOpenSmb = onOpenSmb,
                modifier = Modifier.padding(vertical = 4.dp),
            )

            // Virtual ZIP banner action
            if (state.inZipMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin, vertical = 4.dp)
                        .clip(AppShapes.Lg)
                        .background(scheme.primaryContainer)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "压缩包虚拟浏览",
                        style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onPrimaryContainer,
                    )
                    TextButton(onClick = onExtractZipHere) {
                        Icon(Icons.Rounded.Unarchive, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("解压到此处")
                    }
                }
            }

            // Clipboard Paste Bar
            if (clipboard != null && !state.inZipMode && !state.inSelectionMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin, vertical = 4.dp)
                        .clip(AppShapes.Lg)
                        .background(scheme.primaryContainer)
                        .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "待${if (clipboard.mode == ClipboardMode.COPY) "复制" else "移动"} ${clipboard.paths.size} 项",
                        style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onPrimaryContainer,
                    )
                    Row {
                        TextButton(onClick = onClearClipboard) { Text("取消") }
                        Button(
                            onClick = onPasteHere,
                            shape = AppShapes.Full,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Rounded.ContentPaste, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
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
                            icon = Icons.Rounded.FolderOpen,
                            title = "无法访问此目录",
                            description = state.error,
                            actionLabel = "重试",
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
                    gridView -> {
                        val cols = (spacing.screenWidth / spacing.gridMinCellWidth).toInt().coerceAtLeast(3)
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(cols),
                            contentPadding = PaddingValues(
                                start = spacing.listInsets.margin,
                                end = spacing.listInsets.margin,
                                top = 8.dp,
                                bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance + 72.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(filteredItems, key = { it.path }) { item ->
                                FileGridCell(
                                    item = item,
                                    selectionMode = state.inSelectionMode,
                                    selected = item.path in state.selectedPaths,
                                    onClick = {
                                        if (state.inSelectionMode) onToggleSelect(item.path)
                                        else onOpenItem(item, filteredItems)
                                    },
                                    onLongClick = { onToggleSelect(item.path) },
                                )
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                top = 4.dp,
                                bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance + 72.dp,
                            ),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            if (folders.isNotEmpty()) {
                                item(key = "header_folders") {
                                    ListSectionHeader(title = "文件夹（${folders.size}）", topPadding = 12.dp)
                                }
                                item(key = "group_folders") {
                                    GroupedListSection {
                                        folders.forEachIndexed { idx, item ->
                                            FileRow(
                                                item = item,
                                                selectionMode = state.inSelectionMode,
                                                selected = item.path in state.selectedPaths,
                                                onClick = {
                                                    if (state.inSelectionMode) onToggleSelect(item.path)
                                                    else onOpenItem(item, filteredItems)
                                                },
                                                onLongClick = { onToggleSelect(item.path) },
                                                onMoreClick = { onShowDetails(item) },
                                            )
                                            if (idx < folders.lastIndex) {
                                                ListRowDivider(startInset = spacing.listInsets.leading + spacing.fileRowThumbSize + spacing.listBadgeTitleGap)
                                            }
                                        }
                                    }
                                }
                            }
                            if (files.isNotEmpty()) {
                                item(key = "header_files") {
                                    ListSectionHeader(
                                        title = "文件（${files.size}）",
                                        topPadding = if (folders.isEmpty()) 12.dp else 24.dp,
                                    )
                                }
                                item(key = "group_files") {
                                    GroupedListSection {
                                        files.forEachIndexed { idx, item ->
                                            FileRow(
                                                item = item,
                                                selectionMode = state.inSelectionMode,
                                                selected = item.path in state.selectedPaths,
                                                onClick = {
                                                    if (state.inSelectionMode) onToggleSelect(item.path)
                                                    else onOpenItem(item, filteredItems)
                                                },
                                                onLongClick = { onToggleSelect(item.path) },
                                                onMoreClick = { onShowDetails(item) },
                                            )
                                            if (idx < files.lastIndex) {
                                                ListRowDivider(startInset = spacing.listInsets.leading + spacing.fileRowThumbSize + spacing.listBadgeTitleGap)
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

        // FAB for New Folder / New File (hidden in selection or zip mode)
        if (!state.inSelectionMode && !state.inZipMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = spacing.listInsets.margin,
                        bottom = bottomPadding.calculateBottomPadding() + 16.dp,
                    ),
            ) {
                FloatingActionButton(
                    onClick = { showCreateMenu = true },
                    shape = AppShapes.Xl,
                    containerColor = scheme.primary,
                    contentColor = scheme.onPrimary,
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "新建")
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
                        leadingIcon = { Icon(Icons.Rounded.NoteAdd, null) },
                        onClick = {
                            showCreateMenu = false
                            showNewFileDialog = true
                        },
                    )
                }
            }
        }

        // Multi-Select Glass Action Toolbar (replaces / floats above bottom nav area)
        AnimatedVisibility(
            visible = state.inSelectionMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            GlassSurface(
                shape = AppShapes.Full,
                preset = GlassPreset.PILL,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val selected = state.selectedPaths.toList()
                    ToolbarAction(Icons.Rounded.ContentCopy, "复制") { onCopySelected(selected) }
                    ToolbarAction(Icons.Rounded.DriveFileMove, "移动") { onMoveSelected(selected) }
                    ToolbarAction(Icons.Rounded.Share, "分享") { onShareSelected(selected) }
                    ToolbarAction(Icons.Rounded.FolderZip, "压缩") { showCompressDialog = true }
                    ToolbarAction(Icons.Rounded.Delete, "删除", tint = AppTheme.status.destructive) {
                        showDeleteConfirm = true
                    }
                }
            }
        }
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
}

@Composable
private fun ToolbarAction(
    icon: ImageVector,
    label: String,
    tint: Color = AppTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(AppShapes.Md)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            text = label,
            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = tint,
        )
    }
}

@Composable
private fun SourceSwitcherBar(
    state: BrowserState,
    rootPath: String,
    rootModeEnabled: Boolean,
    smbConnections: List<SmbConnectionConfig>,
    onOpenLocal: () -> Unit,
    onOpenRoot: () -> Unit,
    onOpenSmb: (SmbConnectionConfig) -> Unit,
    onAddSmb: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val spacing = AppTheme.spacing
    val localSelected = !state.inSmbMode && !state.isRootBrowsing && !state.inZipMode
    val rootSelected = !state.inSmbMode && state.isRootBrowsing

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 4.dp),
        contentPadding = PaddingValues(horizontal = spacing.listInsets.margin),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item {
            SourceChip(
                icon = Icons.Rounded.Storage,
                label = "内部存储",
                selected = localSelected,
                onClick = onOpenLocal,
            )
        }
        if (rootModeEnabled) {
            item {
                SourceChip(
                    icon = Icons.Rounded.AdminPanelSettings,
                    label = "ROOT /",
                    selected = rootSelected,
                    tintOverride = if (rootSelected) AppTheme.status.warning else null,
                    onClick = onOpenRoot,
                )
            }
        }
        items(smbConnections.size) { idx ->
            val cfg = smbConnections[idx]
            SourceChip(
                icon = Icons.Rounded.Dns,
                label = cfg.displayLabel,
                selected = state.activeSmbConfig?.id == cfg.id,
                onClick = { onOpenSmb(cfg) },
            )
        }
        item {
            SourceChip(
                icon = Icons.Rounded.Add,
                label = "SMB",
                selected = false,
                onClick = onAddSmb,
            )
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
) {
    val scheme = AppTheme.colorScheme
    val bg = when {
        selected && tintOverride != null -> tintOverride.copy(alpha = 0.2f)
        selected -> scheme.primary
        else -> currentSurfaceColor(SurfaceLevel.CARD)
    }
    val fg = when {
        selected && tintOverride != null -> tintOverride
        selected -> scheme.onPrimary
        else -> scheme.onSurface
    }
    Row(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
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
    data class Crumb(val label: String, val onClick: () -> Unit)

    val crumbs = buildList {
        if (state.activeSmbConfig != null) {
            val cfg = state.activeSmbConfig
            add(Crumb("${cfg.displayLabel}/${cfg.shareName}") { onOpenSmb(cfg, "") })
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

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = spacing.listInsets.margin),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                    .padding(horizontal = 12.dp, vertical = 6.dp),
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
