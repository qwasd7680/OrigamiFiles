package com.origami.files.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.res.stringResource
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.SortField
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*

@Composable
fun CategoriesScreen(
    selectedCategory: FileCategory?, searchQuery: String, files: List<FileItem>, isLoading: Boolean,
    gridView: Boolean, sortField: SortField, sortAscending: Boolean,
    onSelectCategory: (FileCategory?) -> Unit, onSearchQueryChange: (String) -> Unit,
    onToggleGridView: () -> Unit, onSetSort: (SortField, Boolean) -> Unit,
    onOpenItem: (FileItem, List<FileItem>) -> Unit, onShowDetails: (FileItem) -> Unit,
    bottomPadding: PaddingValues, listState: LazyListState = rememberLazyListState(), modifier: Modifier = Modifier,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val margin = spacing.listInsets.margin
    var showSortMenu by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize().background(currentSurfaceColor(SurfaceLevel.PAGE)).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = margin, vertical = AppSpace.space12), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(selectedCategory?.displayName ?: stringResource(R.string.nav_categories), style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
                Text(stringResource(R.string.cat_summary_line, files.size, sortField.label, stringResource(if (sortAscending) R.string.common_ascending else R.string.common_descending)), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                GlassCircleButton(if (gridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, stringResource(R.string.common_switch_view), onToggleGridView)
                Box {
                    GlassCircleButton(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.common_sort), onClick = { showSortMenu = true })
                    DropdownMenu(showSortMenu, { showSortMenu = false }, shape = AppShapes.Xl) {
                        SortField.entries.forEach { field ->
                            val sel = sortField == field
                            DropdownMenuItem(
                                text = { Text(if (sel) stringResource(R.string.browser_sort_dir, field.label, stringResource(if (sortAscending) R.string.common_ascending else R.string.common_descending)) else field.label) },
                                leadingIcon = { if (sel) Icon(Icons.Rounded.Check, null) },
                                onClick = { onSetSort(field, if (sel) !sortAscending else true); showSortMenu = false },
                            )
                        }
                    }
                }
            }
        }
        OrigamiSearchField(searchQuery, onSearchQueryChange, stringResource(R.string.cat_search_placeholder), Modifier.padding(horizontal = margin))
        Spacer(Modifier.height(AppSpace.space10))
        LazyRow(contentPadding = PaddingValues(horizontal = margin), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
            item(key = "all") { PillChip(stringResource(R.string.common_all), selectedCategory == null, { onSelectCategory(null) }) }
            items(FileCategory.browseCategories, key = { it.name }) { cat -> PillChip(cat.displayName, selectedCategory == cat, { onSelectCategory(cat) }) }
        }
        Spacer(Modifier.height(AppSpace.space8))
        when {
            isLoading -> PageLoadingView(Modifier.fillMaxSize())
            files.isEmpty() -> EmptyStateView(selectedCategory?.icon ?: Icons.Rounded.FolderOpen, stringResource(R.string.cat_empty_title), stringResource(if (searchQuery.isNotBlank()) R.string.cat_empty_desc_search else R.string.cat_empty_desc_none))
            else -> AnimatedContent(gridView, transitionSpec = { (fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) + scaleIn(tween(AppDurations.OVERLAY_ENTER_MS), initialScale = 0.97f)) togetherWith fadeOut(tween(AppDurations.ICON_EXIT_MS)) }, label = "categoriesLayout") { isGrid ->
                if (isGrid) {
                    val cols = (spacing.screenWidth / spacing.gridMinCellWidth).toInt().coerceAtLeast(3)
                    LazyVerticalGrid(
                        GridCells.Fixed(cols),
                        contentPadding = PaddingValues(start = margin, end = margin, top = AppSpace.space4, bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space8), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        items(files, key = { it.path }) { item ->
                            FileGridCell(item, false, false, onClick = { onOpenItem(item, files) }, onLongClick = { onShowDetails(item) }, modifier = Modifier.animateItem(tween(AppDurations.MID_MS), AppSprings.sortableMove(), tween(AppDurations.SHORT_MS)))
                        }
                    }
                } else {
                    LazyColumn(state = listState, contentPadding = PaddingValues(top = AppSpace.space4, bottom = bottomPadding.calculateBottomPadding() + spacing.listBottomClearance)) {
                        itemsIndexed(files, key = { _, it -> it.path }, contentType = { _, _ -> "file" }) { idx, item ->
                            LazyGroupedRowContainer(idx, files.size, Modifier.animateItem(tween(AppDurations.MID_MS), AppSprings.sortableMove(), tween(AppDurations.SHORT_MS)), spacing.fileRowDividerInset) {
                                FileRow(item, false, false, onClick = { onOpenItem(item, files) }, onLongClick = { onShowDetails(item) }, onMoreClick = { onShowDetails(item) })
                            }
                        }
                    }
                }
            }
        }
    }
}
