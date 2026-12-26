package com.origami.files.ui.screens

import androidx.compose.ui.res.stringResource
import com.origami.files.R

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.StorageInsightKind
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.LazyGroupedRowContainer
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.DashboardText
import com.origami.files.ui.theme.ElevatedSurfaceTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@Composable
fun StorageInsightSheet(
    kind: StorageInsightKind,
    items: List<FileItem>,
    isScanning: Boolean,
    isDeleting: Boolean = false,
    rootPath: String,
    onRescan: () -> Unit,
    onOpenItem: (FileItem, List<FileItem>) -> Unit,
    onShowDetails: (FileItem) -> Unit,
    onDeleteScanned: (List<FileItem>, StorageInsightKind) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedPaths by remember(kind) { mutableStateOf(emptySet<String>()) }
    var pendingDeletion by remember(kind) { mutableStateOf<List<FileItem>?>(null) }

    LaunchedEffect(items) {
        if (selectedPaths.isNotEmpty()) {
            val validPaths = items.map { it.path }.toSet()
            val intersected = selectedPaths.intersect(validPaths)
            if (intersected.size != selectedPaths.size) {
                selectedPaths = intersected
            }
        }
    }

    val totalBytes = remember(items) { items.sumOf { it.sizeBytes } }
    val selectedItems = remember(items, selectedPaths) {
        if (selectedPaths.isEmpty()) emptyList() else items.filter { it.path in selectedPaths }
    }
    val selectedBytes = remember(selectedItems) { selectedItems.sumOf { it.sizeBytes } }
    val allSelected = items.isNotEmpty() && selectedPaths.size == items.size

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = AppShapes.SheetTop,
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        ElevatedSurfaceTheme {
            val scheme = AppTheme.colorScheme
            val spacing = AppTheme.spacing
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = AppSizes.insightMaxHeight)
                    .padding(bottom = AppSpace.space24),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space20, vertical = AppSpace.space8),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = kind.title,
                            style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                        Text(
                            text = if (isScanning) stringResource(R.string.insight_scanning_sub) else stringResource(R.string.insight_summary_sub, items.size, FileFormatters.formatBytes(totalBytes)),
                            style = DashboardText.label(AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (items.isNotEmpty()) {
                            IconButton(
                                enabled = !isDeleting,
                                onClick = {
                                    selectedPaths = if (allSelected) emptySet() else items.map { it.path }.toSet()
                                },
                            ) {
                                Icon(
                                    Icons.Rounded.SelectAll,
                                    contentDescription = stringResource(if (allSelected) R.string.common_deselect_all else R.string.common_select_all),
                                    tint = if (allSelected) scheme.primary else scheme.onSurfaceVariant,
                                )
                            }
                        }
                        IconButton(onClick = onRescan, enabled = !isScanning && !isDeleting) {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.insight_rescan_cd),
                                tint = scheme.primary,
                            )
                        }
                    }
                }

                when {
                    isScanning && items.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(AppSizes.emptyInsightHeight),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                            ) {
                                LoadingIndicator()
                                Text(
                                    text = stringResource(R.string.insight_scanning_body),
                                    style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    items.isEmpty() -> {
                        EmptyStateView(
                            icon = if (kind == StorageInsightKind.LARGE_FILES) Icons.Rounded.InsertDriveFile else Icons.Rounded.CleaningServices,
                            title = stringResource(if (kind == StorageInsightKind.LARGE_FILES) R.string.insight_empty_large_title else R.string.insight_empty_clean_title),
                            description = stringResource(if (kind == StorageInsightKind.LARGE_FILES) R.string.insight_empty_large_desc else R.string.insight_empty_clean_desc),
                            actionLabel = stringResource(R.string.home_scan_btn_rescan),
                            onAction = onRescan,
                        )
                    }
                    else -> {
                        val dividerInset = spacing.listInsets.leading + AppSpace.space76
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false),
                            contentPadding = PaddingValues(top = AppSpace.space8, bottom = AppSpace.space12),
                        ) {
                            itemsIndexed(
                                items = items,
                                key = { _, item -> item.path },
                                contentType = { _, _ -> "insight_file" },
                            ) { idx, item ->
                                val selected = item.path in selectedPaths
                                val relPath = item.path
                                    .removePrefix(rootPath)
                                    .trimStart('/')
                                    .substringBeforeLast('/', "")
                                    .ifBlank { stringResource(R.string.common_internal_storage) }

                                val rowBg by animateColorAsState(
                                    targetValue = if (selected) scheme.primary.copy(alpha = 0.08f) else Color.Transparent,
                                    animationSpec = tween(AppDurations.SHORT_MS),
                                    label = "insightRowBg",
                                )
                                val checkScale by animateFloatAsState(
                                    targetValue = if (selected) 1.08f else 0.94f,
                                    animationSpec = AppSprings.cardPress(),
                                    label = "insightCheckScale",
                                )

                                LazyGroupedRowContainer(
                                    index = idx,
                                    count = items.size,
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = tween(AppDurations.FADE_TAB_MS),
                                        placementSpec = AppSprings.sortableMove(),
                                        fadeOutSpec = tween(AppDurations.OVERLAY_ENTER_MS),
                                    ),
                                    dividerStartInset = dividerInset,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(rowBg)
                                            .clickable { onOpenItem(item, items) }
                                            .padding(horizontal = spacing.listInsets.leading, vertical = AppSpace.space10),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(AppSpace.space34)
                                                .clip(AppShapes.Full)
                                                .clickable {
                                                    selectedPaths = if (selected) selectedPaths - item.path else selectedPaths + item.path
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                                contentDescription = stringResource(if (selected) R.string.common_selected else R.string.common_unselected),
                                                tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .size(AppSpace.space22)
                                                    .graphicsLayer {
                                                        scaleX = checkScale
                                                        scaleY = checkScale
                                                    },
                                            )
                                        }
                                        Spacer(Modifier.width(AppSpace.space6))
                                        FileThumbnail(item = item, size = AppSpace.space40, shape = AppShapes.badge(AppSpace.space40))
                                        Spacer(Modifier.width(AppSpace.space10))
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
                                        ) {
                                            Text(
                                                text = item.name,
                                                style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                                                color = scheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.MiddleEllipsis,
                                            )
                                            Text(
                                                text = "${FileFormatters.formatBytes(item.sizeBytes)} · $relPath · ${FileFormatters.formatRelativeDate(item.lastModifiedMs)}",
                                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                                color = scheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        IconButton(onClick = { onShowDetails(item) }) {
                                            Icon(
                                                Icons.Rounded.MoreHoriz,
                                                contentDescription = stringResource(R.string.common_details),
                                                tint = scheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = selectedPaths.isNotEmpty() || isDeleting,
                            enter = slideInVertically(AppSprings.navLensTravel()) { it / 2 } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) + expandVertically(),
                            exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it / 2 } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)) + shrinkVertically(),
                        ) {
                            Column {
                                Spacer(Modifier.height(AppSpace.space8))
                                Button(
                                    onClick = { pendingDeletion = selectedItems },
                                    enabled = !isDeleting && selectedItems.isNotEmpty(),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AppTheme.status.destructive,
                                        contentColor = Color.White,
                                    ),
                                    shape = AppShapes.Full,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = AppSpace.space20)
                                        .height(AppSizes.cleanupButton),
                                ) {
                                    if (isDeleting) {
                                        LoadingIndicator(
                                            modifier = Modifier.size(AppSpace.space18),
                                            color = Color.White,
                                        )
                                        Spacer(Modifier.width(AppSpace.space8))
                                        Text(stringResource(R.string.insight_cleaning))
                                    } else {
                                        Icon(Icons.Rounded.Delete, null, modifier = Modifier.size(AppSpace.space18))
                                        Spacer(Modifier.width(AppSpace.space6))
                                        Text(stringResource(R.string.insight_clean_selected, selectedPaths.size, FileFormatters.formatBytes(selectedBytes)))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDeletion?.let { toDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeletion = null },
            shape = AppShapes.Card,
            title = { Text(stringResource(R.string.insight_confirm_title, toDelete.size)) },
            text = { Text(stringResource(R.string.insight_confirm_msg, FileFormatters.formatBytes(toDelete.sumOf { it.sizeBytes }))) },
            confirmButton = {
                Button(
                    onClick = {
                        selectedPaths = emptySet()
                        pendingDeletion = null
                        onDeleteScanned(toDelete, kind)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppTheme.status.destructive,
                        contentColor = Color.White,
                    ),
                    shape = AppShapes.Full,
                ) { Text(stringResource(R.string.insight_clean_btn)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletion = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}
