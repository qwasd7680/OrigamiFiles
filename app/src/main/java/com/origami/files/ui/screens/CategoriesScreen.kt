package com.origami.files.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Deselect
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.SortField
import com.origami.files.ui.components.ConfirmDeleteDialog
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FileGridCell
import com.origami.files.ui.components.FileRow
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.LazyGroupedRowContainer
import com.origami.files.ui.components.OrigamiSearchField
import com.origami.files.ui.components.PageLoadingView
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.rememberFileNameHints
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesScreen(
    selectedCategory: FileCategory?,
    searchQuery: String,
    files: List<FileItem>,
    isLoading: Boolean,
    isDeleting: Boolean,
    gridView: Boolean,
    sortField: SortField,
    sortAscending: Boolean,
    onSelectCategory: (FileCategory?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleGridView: () -> Unit,
    onSetSort: (SortField, Boolean) -> Unit,
    onOpenItem: (FileItem, List<FileItem>) -> Unit,
    onShowDetails: (FileItem) -> Unit,
    onDeleteSelected: (List<String>) -> Unit,
    bottomPadding: PaddingValues,
    onRefresh: () -> Unit,
    scrollStates: SaveableStateHolder = rememberSaveableStateHolder(),
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val margin = spacing.listInsets.margin
    var showSortMenu by remember { mutableStateOf(false) }
    // A selection belongs to one result set. Never delete hidden matches after a filter change.
    var selection by remember(selectedCategory, searchQuery, files, isLoading) {
        mutableStateOf<Set<String>?>(null)
    }
    val selectionMode = selection != null
    val selectedPaths = selection.orEmpty()
    val nameHints = rememberFileNameHints(files)
    var confirmDelete by remember(selection) { mutableStateOf(false) }
    BackHandler(enabled = selectionMode) { selection = null }

    fun toggle(path: String) {
        selection = if (path in selectedPaths) selectedPaths - path else selectedPaths + path
    }

    fun click(item: FileItem) {
        if (selectionMode) toggle(item.path) else onOpenItem(item, files)
    }

    if (confirmDelete && !isDeleting) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.browser_delete_multi_title, selectedPaths.size),
            targets = remember(files, selectedPaths) { files.filter { it.path in selectedPaths } },
            message = stringResource(R.string.browser_delete_multi_msg),
            onConfirm = {
                onDeleteSelected(selectedPaths.toList())
                selection = null
            },
            onDismiss = { confirmDelete = false },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE))
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = margin, vertical = AppSpace.space12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (selectionMode) stringResource(R.string.browser_selected_count, selectedPaths.size)
                    else selectedCategory?.displayName ?: stringResource(R.string.nav_categories),
                    style = (if (selectionMode) AppText.PAGE_TITLE else AppText.LARGE_TITLE)
                        .style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sortDirLabel = stringResource(
                    if (sortAscending) R.string.common_ascending else R.string.common_descending,
                )
                Text(
                    text = stringResource(R.string.cat_summary_line, files.size, sortField.label, sortDirLabel),
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) actions@{
                if (selectionMode) {
                    val allSelected = selectedPaths.size == files.size
                    GlassCircleButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.browser_deselect_cd),
                        onClick = { selection = null },
                    )
                    GlassCircleButton(
                        icon = if (allSelected) Icons.Rounded.Deselect else Icons.Rounded.SelectAll,
                        contentDescription = stringResource(
                            if (allSelected) R.string.common_deselect_all else R.string.common_select_all,
                        ),
                        onClick = {
                            selection = if (allSelected) emptySet() else files.mapTo(linkedSetOf()) { it.path }
                        },
                    )
                    GlassCircleButton(
                        icon = Icons.Rounded.Delete,
                        contentDescription = stringResource(R.string.common_delete),
                        tint = AppTheme.status.destructive,
                        enabled = selectedPaths.isNotEmpty() && !isDeleting,
                        onClick = { confirmDelete = true },
                    )
                    return@actions
                }
                GlassCircleButton(
                    icon = Icons.Rounded.Checklist,
                    contentDescription = stringResource(R.string.browser_action_multiselect),
                    enabled = files.isNotEmpty() && !isLoading && !isDeleting,
                    onClick = { selection = emptySet() },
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
                            val sel = sortField == field
                            val dirLabel = stringResource(
                                if (sortAscending) R.string.common_ascending else R.string.common_descending,
                            )
                            val itemText = if (sel) {
                                stringResource(R.string.browser_sort_dir, field.label, dirLabel)
                            } else {
                                field.label
                            }
                            DropdownMenuItem(
                                text = { Text(itemText) },
                                leadingIcon = { if (sel) Icon(Icons.Rounded.Check, contentDescription = null) },
                                onClick = {
                                    onSetSort(field, if (sel) !sortAscending else true)
                                    showSortMenu = false
                                },
                            )
                        }
                    }
                }
            }
        }
        OrigamiSearchField(
            query = searchQuery,
            onQueryChange = onSearchQueryChange,
            placeholder = stringResource(R.string.cat_search_placeholder),
            modifier = Modifier.padding(horizontal = margin),
        )
        Spacer(Modifier.height(AppSpace.space10))
        LazyRow(
            contentPadding = PaddingValues(horizontal = margin),
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
        ) {
            item(key = "all") {
                PillChip(
                    label = stringResource(R.string.common_all),
                    selected = selectedCategory == null,
                    onClick = { onSelectCategory(null) },
                )
            }
            items(FileCategory.browseCategories, key = { it.name }) { cat ->
                PillChip(
                    label = cat.displayName,
                    selected = selectedCategory == cat,
                    onClick = { onSelectCategory(cat) },
                )
            }
        }
        Spacer(Modifier.height(AppSpace.space8))
        if (isLoading) {
            PageLoadingView(Modifier.fillMaxSize())
            return@Column
        }
        PullToRefreshBox(
            isRefreshing = isLoading,
            onRefresh = onRefresh,
            enabled = !selectionMode && !isDeleting,
            modifier = Modifier.fillMaxSize(),
        ) {
            if (files.isEmpty()) {
                EmptyStateView(
                    icon = selectedCategory?.icon ?: Icons.Rounded.FolderOpen,
                    title = stringResource(R.string.cat_empty_title),
                    description = stringResource(
                        if (searchQuery.isNotBlank()) R.string.cat_empty_desc_search else R.string.cat_empty_desc_none,
                    ),
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                )
                return@PullToRefreshBox
            }
            AnimatedContent(
                targetState = gridView,
                transitionSpec = {
                    val enter = fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) +
                        scaleIn(tween(AppDurations.OVERLAY_ENTER_MS), initialScale = 0.97f)
                    enter togetherWith fadeOut(tween(AppDurations.ICON_EXIT_MS))
                },
                label = "categoriesLayout",
            ) { isGrid ->
                scrollStates.SaveableStateProvider("${selectedCategory?.name}:$isGrid") {
                    if (isGrid) {
                        val cols = spacing.fileGridColumns
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(cols),
                            contentPadding = PaddingValues(
                                start = margin,
                                end = margin,
                                top = AppSpace.space4,
                                bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance,
                            ),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        ) {
                            items(files, key = { it.path }) { item ->
                                FileGridCell(
                                    item = item,
                                    selectionMode = selectionMode,
                                    nameHint = nameHints[item.path],
                                    selected = item.path in selectedPaths,
                                    onClick = { click(item) },
                                    onLongClick = { toggle(item.path) },
                                    onMoreClick = { onShowDetails(item) },
                                    moreLabel = stringResource(R.string.file_details_for, item.name),
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = tween(AppDurations.MID_MS),
                                        placementSpec = AppSprings.sortableMove(),
                                        fadeOutSpec = tween(AppDurations.SHORT_MS),
                                    ),
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                top = AppSpace.space4,
                                bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance,
                            ),
                        ) {
                            itemsIndexed(
                                items = files,
                                key = { _, it -> it.path },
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
                                    dividerStartInset = spacing.fileRowDividerInset,
                                ) {
                                    FileRow(
                                        item = item,
                                        selectionMode = selectionMode,
                                        selected = item.path in selectedPaths,
                                        onClick = { click(item) },
                                        onLongClick = { toggle(item.path) },
                                        onMoreClick = { onShowDetails(item) },
                                        moreLabel = stringResource(R.string.file_details_for, item.name),
                                        nameHint = nameHints[item.path],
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
