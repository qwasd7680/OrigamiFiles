package com.origami.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.StorageVolumeInfo
import com.origami.files.data.catchingUnlessCancelled
import com.origami.files.data.matchingNames
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.ErrorStateView
import com.origami.files.ui.components.FileRow
import com.origami.files.ui.components.LazyGroupedRowContainer
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.OrigamiSearchField
import com.origami.files.ui.components.PageLoadingView
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.toTabular
import java.io.File

@Composable
internal fun QuickShareFilePicker(
    state: QuickSharePickerState,
    volumes: List<StorageVolumeInfo>,
    hasAccess: Boolean,
    onGrant: () -> Unit,
    loadFolder: suspend (File, File) -> List<FileItem>,
    onFinish: (confirm: Boolean) -> Unit,
) {
    val wide = AppTheme.spacing.viewMode.isDesktop
    val page = currentSurfaceColor(SurfaceLevel.PAGE)
    val primary = stringResource(if (hasAccess) R.string.common_internal_storage else R.string.nearby_picker_app_files)
    val labels = remember(state.roots, primary, volumes) {
        state.roots.associateWith { root ->
            if (root == state.roots.first()) primary
            else volumes.firstOrNull { it.rootPath == root.path }?.label ?: root.name
        }
    }
    Dialog(
        onDismissRequest = { if (!state.back()) onFinish(false) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val short = maxHeight < AppSizes.pickerCompactHeight
            val panel = wide && !short
            val frame = if (panel) {
                Modifier.safeDrawingPadding().padding(AppSpace.space20).widthIn(max = AppSizes.formMaxWidth)
            } else Modifier.background(page).safeDrawingPadding()
            Surface(
                modifier = frame.fillMaxSize(),
                color = page,
                contentColor = AppTheme.colorScheme.onSurface,
                shape = if (panel) AppShapes.Card else RectangleShape,
            ) {
                PickerBody(state, labels, short && wide, onGrant.takeUnless { hasAccess }, loadFolder, onFinish)
            }
        }
    }
}

@Composable
private fun PickerBody(
    state: QuickSharePickerState,
    labels: Map<File, String>,
    compact: Boolean,
    onGrant: (() -> Unit)?,
    loadFolder: suspend (File, File) -> List<FileItem>,
    onFinish: (Boolean) -> Unit,
) {
    val folder = state.directory
    var reload by remember(folder) { mutableIntStateOf(0) }
    // Never allow the previous folder's rows to be tapped while the new one loads.
    val listing by key(folder, reload) {
        produceState<Result<List<FileItem>>?>(null) {
            value = catchingUnlessCancelled { loadFolder(state.root, folder) }
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (compact) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { PickerHeader(state, onCancel = { onFinish(false) }) }
                Column(Modifier.weight(1f)) { PickerActions(state, inHeader = true, onNext = { onFinish(true) }) }
            }
        } else {
            PickerHeader(state, onCancel = { onFinish(false) })
        }
        if (!state.reviewing && state.query == null && (!compact || listing?.isFailure == true)) {
            PickerPath(state, labels)
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            when {
                state.reviewing -> PickerContents(state, state.selected.values.toList(), labels)
                listing == null -> PageLoadingView(onCancel = { onFinish(false) })
                listing?.isFailure == true -> ErrorStateView(
                    title = stringResource(R.string.browser_err_dir),
                    description = stringResource(R.string.err_dir_unreadable),
                    retryLabel = stringResource(R.string.common_retry),
                    onRetry = { reload++ },
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
                else -> PickerContents(state, listing?.getOrNull().orEmpty(), labels, onGrant, compact)
            }
        }
        if (!compact) PickerActions(state, onNext = { onFinish(true) })
    }
}

@Composable
private fun PickerHeader(state: QuickSharePickerState, onCancel: () -> Unit) {
    val searching = state.query != null && !state.reviewing
    Row(
        Modifier.fillMaxWidth().padding(horizontal = AppSpace.space8, vertical = AppSpace.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (searching || state.reviewing) {
            IconButton(onClick = { state.back() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
            }
        } else {
            IconButton(onClick = onCancel) {
                Icon(Icons.Rounded.Close, stringResource(R.string.common_cancel))
            }
        }
        if (searching) {
            val focus = remember { FocusRequester() }
            OrigamiSearchField(
                query = state.query.orEmpty(),
                onQueryChange = { state.query = it },
                placeholder = stringResource(R.string.browser_search_placeholder),
                modifier = Modifier.weight(1f).padding(end = AppSpace.space8).focusRequester(focus),
                surface = SurfaceLevel.CARD,
            )
            LaunchedEffect(focus) { focus.requestFocus() }
        } else {
            Text(
                text = stringResource(if (state.reviewing) R.string.nearby_picker_selected else R.string.nearby_picker_title),
                modifier = Modifier.weight(1f),
                style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = AppTheme.colorScheme.onSurface,
            )
            if (state.reviewing) {
                TextButton(onClick = { state.toggle(state.selected.values.toList()) }) {
                    Text(stringResource(R.string.nearby_picker_clear))
                }
            } else {
                IconButton(onClick = { state.query = "" }) {
                    Icon(Icons.Rounded.Search, stringResource(R.string.common_search))
                }
            }
        }
    }
}

@Composable
private fun PickerPath(state: QuickSharePickerState, labels: Map<File, String>) {
    val path = remember(state.directory) {
        generateSequence(state.directory) { if (it == state.root) null else it.parentFile }.toList().asReversed()
    }
    val spacing = AppTheme.spacing
    val maxCrumbs = when {
        spacing.viewMode.isDesktop -> 5
        spacing.compactLabels -> 2
        else -> 3
    }
    val collapsed = path.size > maxCrumbs
    val visiblePath = if (collapsed) path.takeLast(2) else path
    val row = rememberLazyListState()
    LaunchedEffect(visiblePath) { row.scrollToItem(visiblePath.lastIndex) }
    Row(
        Modifier.fillMaxWidth().padding(start = AppSpace.space8, bottom = AppSpace.space6),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (path.size > 1) {
            IconButton(onClick = { state.back() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.browser_nav_up_cd))
            }
        }
        if (labels.size > 1 || collapsed) {
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) {
                    if (collapsed) {
                        Icon(Icons.Rounded.MoreHoriz, stringResource(R.string.nearby_picker_parents))
                    } else Icon(Icons.Rounded.Storage, stringResource(R.string.browser_switch_source_cd))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = AppShapes.Xl) {
                    labels.forEach { (root, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = { menu = false; state.navigate(root) },
                        )
                    }
                    if (collapsed) path.drop(1).dropLast(2).forEach { parent ->
                        DropdownMenuItem(text = { Text(parent.name) }, onClick = { menu = false; state.navigate(parent) })
                    }
                }
            }
        }
        LazyRow(
            state = row,
            contentPadding = PaddingValues(start = AppSpace.space8, end = AppSpace.space16),
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
        ) {
            itemsIndexed(visiblePath, key = { _, dir -> dir.path }) { index, dir ->
                PillChip(
                    label = labels[dir] ?: dir.name,
                    icon = if (index == 0 && path.size == 1 && labels.size == 1) Icons.Rounded.Storage else null,
                    selected = index == visiblePath.lastIndex,
                    onClick = { state.navigate(dir) },
                    horizontalPadding = if (path.size > 2) AppSpace.space10 else AppSpace.space14,
                    modifier = Modifier.widthIn(max = AppTheme.spacing.screenWidth * 0.6f),
                )
            }
        }
    }
}

@Composable
private fun PickerContents(
    state: QuickSharePickerState,
    items: List<FileItem>,
    labels: Map<File, String>,
    onGrant: (() -> Unit)? = null,
    scrollPath: Boolean = false,
) {
    val review = state.reviewing
    val visible = remember(items, state.query, review) {
        if (review) items else items.matchingNames(state.query.orEmpty())
    }
    val sections = remember(visible, review) {
        if (review) visible.groupBy { File(it.path).parentFile!! }
        else visible.groupBy { if (it.isDirectory) state.directory else null }
    }
    val location = if (review) "selected" else state.directory.path + if (state.query != null) "/search/" else ""
    val spacing = AppTheme.spacing
    key(location) {
        val saved = state.scroll.get(location, false)
        val scroll = rememberLazyListState(saved.index, saved.offset)
        DisposableEffect(scroll) {
            onDispose {
                state.scroll.save(location, false, scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset)
            }
        }
        LaunchedEffect(state.query) { if (!review && state.query != null) scroll.scrollToItem(0) }
        LazyColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(bottom = AppSpace.space16)) {
            if (scrollPath && state.query == null) item(key = "path") { PickerPath(state, labels) }
            if (onGrant != null && state.query == null && state.directory == state.root) {
                item(key = "access") {
                    TextButton(onClick = onGrant, modifier = Modifier.padding(horizontal = spacing.listInsets.margin)) {
                        Text(stringResource(R.string.nearby_picker_grant))
                    }
                }
            }
            if (visible.isEmpty()) {
                item(key = "empty") {
                    val searching = !state.query.isNullOrBlank()
                    EmptyStateView(
                        icon = if (searching) Icons.Rounded.SearchOff else Icons.Rounded.FolderOpen,
                        title = stringResource(if (searching) R.string.browser_empty_search_title else R.string.browser_empty_folder_title),
                        description = stringResource(if (searching) R.string.browser_empty_search_desc else R.string.nearby_picker_empty),
                    )
                }
            }
            sections.forEach { (parent, rows) ->
                val folders = rows.first().isDirectory
                item(key = "header:$parent", contentType = "header") {
                    if (review && parent != null) {
                        val root = requireNotNull(state.rootOf(parent))
                        val display = labels.getValue(root) + parent.path.removePrefix(root.path)
                        Text(
                            text = display, maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                            modifier = Modifier.padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space10),
                            style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = AppTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        ListSectionHeader(
                            title = stringResource(
                                if (folders) R.string.browser_section_folders else R.string.browser_section_files, rows.size,
                            ),
                            topPadding = AppSpace.space8,
                        ) {
                            if (!folders) {
                                val all = rows.all { it.path in state.selected }
                                TextButton(onClick = { state.toggle(rows) }) {
                                    Text(stringResource(if (all) R.string.common_deselect_all else R.string.common_select_all))
                                }
                            }
                        }
                    }
                }
                pickerRows(state, rows)
            }
        }
    }
}

private fun LazyListScope.pickerRows(state: QuickSharePickerState, rows: List<FileItem>) {
    itemsIndexed(rows, key = { _, item -> item.path }) { index, item ->
        val selected = item.path in state.selected
        val action = {
            if (item.isDirectory) state.navigate(File(item.path)) else state.toggle(listOf(item))
        }
        val selectionSpace = if (item.isDirectory) AppSpace.space0 else AppSpace.space36
        LazyGroupedRowContainer(index, rows.size, dividerStartInset = AppTheme.spacing.fileRowDividerInset + selectionSpace) {
            FileRow(
                item = item, selectionMode = !item.isDirectory, selected = selected,
                onClick = action, onLongClick = action,
                modifier = if (item.isDirectory) Modifier else Modifier.semantics {
                    role = Role.Checkbox
                    toggleableState = ToggleableState(selected)
                },
            )
        }
    }
}

@Composable
private fun PickerActions(state: QuickSharePickerState, inHeader: Boolean = false, onNext: () -> Unit) {
    val scheme = AppTheme.colorScheme
    val count = state.selected.size
    if (state.limitReached) {
        Text(
            text = stringResource(R.string.nearby_too_many),
            modifier = Modifier.padding(horizontal = AppTheme.spacing.listInsets.margin),
            color = scheme.error, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
        )
    }
    Row(
        Modifier.fillMaxWidth().background(currentSurfaceColor(if (inHeader) SurfaceLevel.PAGE else SurfaceLevel.CARD))
            .padding(horizontal = AppTheme.spacing.listInsets.margin, vertical = AppSpace.space10),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        val review = state.reviewing
        val summaryAction = if (count > 0 && !review) Modifier.clip(AppShapes.Md).clickable(
            role = Role.Button, onClickLabel = stringResource(R.string.nearby_picker_review),
        ) { state.reviewing = true } else Modifier
        Row(
            Modifier.weight(1f).then(summaryAction).heightIn(min = AppTheme.spacing.minTouchTarget),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
        ) {
            Column(Modifier.weight(1f, fill = false)) {
                Text(
                    text = if (count == 0) stringResource(R.string.nearby_picker_hint)
                    else stringResource(R.string.browser_selected_count, count),
                    style = AppText.CALLOUT.style(emphasized = count > 0, fontFamily = AppTheme.fontFamily).toTabular(),
                    color = if (count == 0) scheme.onSurfaceVariant else scheme.onSurface,
                )
                if (count > 0) {
                    Text(
                        text = FileFormatters.formatBytes(state.selected.values.sumOf { it.sizeBytes }),
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily).toTabular(),
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            if (count > 0 && !review) Icon(Icons.Rounded.ExpandLess, null, tint = scheme.primary)
        }
        Button(onClick = onNext, enabled = count > 0, modifier = Modifier.heightIn(min = AppTheme.spacing.minTouchTarget)) {
            Text(stringResource(R.string.nearby_picker_next))
        }
    }
}
