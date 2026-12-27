package com.origami.files.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.StorageInsightKind
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageInsightSheet(
    kind: StorageInsightKind, items: List<FileItem>, isScanning: Boolean, isDeleting: Boolean = false,
    rootPath: String, onRescan: () -> Unit, onOpenItem: (FileItem, List<FileItem>) -> Unit,
    onShowDetails: (FileItem) -> Unit, onDeleteScanned: (List<FileItem>, StorageInsightKind) -> Unit, onDismiss: () -> Unit,
) {
    var selectedPaths by remember(kind) { mutableStateOf(emptySet<String>()) }
    var pendingDeletion by remember(kind) { mutableStateOf<List<FileItem>?>(null) }
    LaunchedEffect(items) {
        if (selectedPaths.isNotEmpty()) {
            val next = selectedPaths.intersect(items.map { it.path }.toSet())
            if (next.size != selectedPaths.size) selectedPaths = next
        }
    }
    val totalBytes = remember(items) { items.sumOf { it.sizeBytes } }
    val selectedItems = remember(items, selectedPaths) { if (selectedPaths.isEmpty()) emptyList() else items.filter { it.path in selectedPaths } }
    val selectedBytes = remember(selectedItems) { selectedItems.sumOf { it.sizeBytes } }
    val allSelected = items.isNotEmpty() && selectedPaths.size == items.size

    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        val scheme = AppTheme.colorScheme
        val lead = AppTheme.spacing.listInsets.leading
        Column(Modifier.fillMaxWidth().heightIn(max = AppSizes.insightMaxHeight).padding(bottom = AppSpace.space24)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space20, vertical = AppSpace.space8), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(kind.title, style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
                    Text(if (isScanning) stringResource(R.string.insight_scanning_sub) else stringResource(R.string.insight_summary_sub, items.size, FileFormatters.formatBytes(totalBytes)), style = DashboardText.label(AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (items.isNotEmpty()) IconButton(enabled = !isDeleting, onClick = { selectedPaths = if (allSelected) emptySet() else items.map { it.path }.toSet() }) {
                        Icon(Icons.Rounded.SelectAll, stringResource(if (allSelected) R.string.common_deselect_all else R.string.common_select_all), tint = if (allSelected) scheme.primary else scheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onRescan, enabled = !isScanning && !isDeleting) { Icon(Icons.Rounded.Refresh, stringResource(R.string.insight_rescan_cd), tint = scheme.primary) }
                }
            }
            when {
                isScanning && items.isEmpty() -> Box(Modifier.fillMaxWidth().height(AppSizes.emptyInsightHeight), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                        LoadingIndicator()
                        Text(stringResource(R.string.insight_scanning_body), style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                    }
                }
                items.isEmpty() -> EmptyStateView(
                    icon = if (kind == StorageInsightKind.LARGE_FILES) Icons.AutoMirrored.Rounded.InsertDriveFile else Icons.Rounded.CleaningServices,
                    title = stringResource(if (kind == StorageInsightKind.LARGE_FILES) R.string.insight_empty_large_title else R.string.insight_empty_clean_title),
                    description = stringResource(if (kind == StorageInsightKind.LARGE_FILES) R.string.insight_empty_large_desc else R.string.insight_empty_clean_desc),
                    actionLabel = stringResource(R.string.home_scan_btn_rescan), onAction = onRescan,
                )
                else -> {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(top = AppSpace.space8, bottom = AppSpace.space12)) {
                        itemsIndexed(items, key = { _, it -> it.path }, contentType = { _, _ -> "insight_file" }) { idx, item ->
                            val selected = item.path in selectedPaths
                            val rel = item.path.removePrefix(rootPath).trimStart('/').substringBeforeLast('/', "").ifBlank { stringResource(R.string.common_internal_storage) }
                            val bg by animateColorAsState(if (selected) scheme.primary.copy(alpha = 0.08f) else Color.Transparent, tween(AppDurations.SHORT_MS), label = "rowBg")
                            val scale by animateFloatAsState(if (selected) 1.08f else 0.94f, AppSprings.cardPress(), label = "checkScale")
                            LazyGroupedRowContainer(idx, items.size, Modifier.animateItem(tween(AppDurations.FADE_TAB_MS), AppSprings.sortableMove(), tween(AppDurations.OVERLAY_ENTER_MS)), lead + AppSpace.space76) {
                                Row(Modifier.fillMaxWidth().background(bg).clickable { onOpenItem(item, items) }.padding(horizontal = lead, vertical = AppSpace.space10), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(AppSpace.space34).clip(AppShapes.Full).clickable { selectedPaths = if (selected) selectedPaths - item.path else selectedPaths + item.path }, contentAlignment = Alignment.Center) {
                                        Icon(if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, stringResource(if (selected) R.string.common_selected else R.string.common_unselected), tint = if (selected) scheme.primary else scheme.onSurfaceVariant, modifier = Modifier.size(AppSpace.space22).graphicsLayer { scaleX = scale; scaleY = scale })
                                    }
                                    Spacer(Modifier.width(AppSpace.space6))
                                    FileThumbnail(item, AppSpace.space40, AppShapes.badge(AppSpace.space40))
                                    Spacer(Modifier.width(AppSpace.space10))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
                                        Text(item.name, style = AppText.BODY.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                                        Text("${FileFormatters.formatBytes(item.sizeBytes)} · $rel · ${FileFormatters.formatRelativeDate(item.lastModifiedMs)}", style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    IconButton({ onShowDetails(item) }) { Icon(Icons.Rounded.MoreHoriz, stringResource(R.string.common_details), tint = scheme.onSurfaceVariant) }
                                }
                            }
                        }
                    }
                    AnimatedVisibility(selectedPaths.isNotEmpty() || isDeleting, enter = slideInVertically(AppSprings.navLensTravel()) { it / 2 } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS)) + expandVertically(), exit = slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it / 2 } + fadeOut(tween(AppDurations.OVERLAY_EXIT_MS)) + shrinkVertically()) {
                        Button(
                            onClick = { pendingDeletion = selectedItems }, enabled = !isDeleting && selectedItems.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(AppTheme.status.destructive, Color.White), shape = AppShapes.Full,
                            modifier = Modifier.fillMaxWidth().padding(start = AppSpace.space20, end = AppSpace.space20, top = AppSpace.space8).height(AppSizes.cleanupButton),
                        ) {
                            if (isDeleting) { LoadingIndicator(Modifier.size(AppSpace.space18), color = Color.White); Spacer(Modifier.width(AppSpace.space8)); Text(stringResource(R.string.insight_cleaning)) }
                            else { Icon(Icons.Rounded.Delete, null, Modifier.size(AppSpace.space18)); Spacer(Modifier.width(AppSpace.space6)); Text(stringResource(R.string.insight_clean_selected, selectedPaths.size, FileFormatters.formatBytes(selectedBytes))) }
                        }
                    }
                }
            }
        }
    }

    pendingDeletion?.let { list ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.insight_confirm_title, list.size),
            message = stringResource(R.string.insight_confirm_msg, FileFormatters.formatBytes(list.sumOf { it.sizeBytes })),
            confirmLabel = stringResource(R.string.insight_clean_btn),
            onConfirm = { selectedPaths = emptySet(); pendingDeletion = null; onDeleteScanned(list, kind) },
            onDismiss = { pendingDeletion = null },
        )
    }
}
