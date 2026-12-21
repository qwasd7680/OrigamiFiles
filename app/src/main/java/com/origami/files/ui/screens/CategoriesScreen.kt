package com.origami.files.ui.screens

import androidx.compose.ui.res.stringResource
import com.origami.files.R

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.origami.files.data.FileItem
import com.origami.files.data.SortField
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FileGridCell
import com.origami.files.ui.components.FileRow
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.LazyGroupedRowContainer
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@Composable
fun CategoriesScreen(
    selectedCategory: FileCategory?,
    searchQuery: String,
    files: List<FileItem>,
    isLoading: Boolean,
    gridView: Boolean,
    sortField: SortField,
    sortAscending: Boolean,
    onSelectCategory: (FileCategory?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleGridView: () -> Unit,
    onSetSort: (SortField, Boolean) -> Unit,
    onOpenItem: (FileItem, List<FileItem>) -> Unit,
    onShowDetails: (FileItem) -> Unit,
    bottomPadding: PaddingValues,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val insetColor = currentSurfaceColor(SurfaceLevel.INSET)
    var showSortMenu by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE))
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = selectedCategory?.displayName ?: stringResource(R.string.nav_categories),
                    style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
                Text(
                    text = stringResource(
                        R.string.cat_summary_line,
                        files.size,
                        sortField.label,
                        stringResource(if (sortAscending) R.string.common_ascending else R.string.common_descending),
                    ),
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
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

        // Search field
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.listInsets.margin),
            placeholder = { Text(stringResource(R.string.cat_search_placeholder)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_clear))
                    }
                }
            },
            singleLine = true,
            shape = AppShapes.Full,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = insetColor,
                unfocusedContainerColor = insetColor,
                focusedBorderColor = scheme.primary,
                unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
            ),
        )

        Spacer(Modifier.height(AppSpace.space10))

        // Category Filter Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = spacing.listInsets.margin),
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
        ) {
            item {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { onSelectCategory(null) },
                    label = { Text(stringResource(R.string.common_all)) },
                    shape = AppShapes.Full,
                )
            }
            items(FileCategory.browseCategories) { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { onSelectCategory(cat) },
                    label = { Text(cat.displayName) },
                    shape = AppShapes.Full,
                )
            }
        }

        Spacer(Modifier.height(AppSpace.space8))

        when {
            isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingIndicator()
                }
            }
            files.isEmpty() -> {
                EmptyStateView(
                    icon = selectedCategory?.icon ?: Icons.Rounded.FolderOpen,
                    title = stringResource(R.string.cat_empty_title),
                    description = stringResource(if (searchQuery.isNotBlank()) R.string.cat_empty_desc_search else R.string.cat_empty_desc_none),
                )
            }
            else -> {
                AnimatedContent(
                    targetState = gridView,
                    transitionSpec = {
                        (fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) + scaleIn(tween(AppDurations.OVERLAY_ENTER_MS), initialScale = 0.97f)) togetherWith
                            fadeOut(tween(AppDurations.ICON_EXIT_MS))
                    },
                    label = "categoriesLayoutMode",
                ) { isGrid ->
                    if (isGrid) {
                        val cols = (spacing.screenWidth / spacing.gridMinCellWidth).toInt().coerceAtLeast(3)
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(cols),
                            contentPadding = PaddingValues(
                                start = spacing.listInsets.margin,
                                end = spacing.listInsets.margin,
                                top = AppSpace.space4,
                                bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance,
                            ),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        ) {
                            items(files, key = { it.path }) { item ->
                                FileGridCell(
                                    item = item,
                                    selectionMode = false,
                                    selected = false,
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = tween(AppDurations.MID_MS),
                                        placementSpec = AppSprings.sortableMove(),
                                        fadeOutSpec = tween(AppDurations.SHORT_MS),
                                    ),
                                    onClick = { onOpenItem(item, files) },
                                    onLongClick = { onShowDetails(item) },
                                )
                            }
                        }
                    } else {
                        val dividerInset = spacing.listInsets.leading + spacing.fileRowThumbSize + spacing.listBadgeTitleGap
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(
                                top = AppSpace.space4,
                                bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance,
                            ),
                        ) {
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
                                        selectionMode = false,
                                        selected = false,
                                        onClick = { onOpenItem(item, files) },
                                        onLongClick = { onShowDetails(item) },
                                        onMoreClick = { onShowDetails(item) },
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
