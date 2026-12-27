package com.origami.files.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.origami.files.R
import com.origami.files.data.ExifMetadata
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.RemoteProtocol
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*

private enum class DetailPrompt { RENAME, DELETE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileDetailSheet(
    item: FileItem, exif: ExifMetadata?, mediaMeta: List<Pair<String, String>>,
    onPreview: () -> Unit, onOpen: () -> Unit, onShare: () -> Unit, onDownloadSmb: (() -> Unit)? = null,
    onRename: (String) -> Unit, onDelete: () -> Unit, onExtractZip: () -> Unit,
    onAnalyzeApk: (() -> Unit)? = null, onOpenApkToolkit: (() -> Unit)? = null,
    onCopyPath: () -> Unit, onDismiss: () -> Unit,
) {
    var prompt by remember(item.path) { mutableStateOf<DetailPrompt?>(null) }
    val scrollState = rememberScrollState()

    if (prompt == DetailPrompt.RENAME) {
        TextInputDialog(
            title = stringResource(R.string.common_rename), initialValue = item.name,
            placeholder = stringResource(R.string.browser_rename_placeholder), confirmLabel = stringResource(R.string.common_save),
            onConfirm = { onRename(it); onDismiss() }, onDismiss = { prompt = null },
        )
        return
    }
    if (prompt == DetailPrompt.DELETE) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.browser_delete_single_title, item.name),
            message = stringResource(R.string.detail_delete_msg), confirmLabel = stringResource(R.string.common_delete),
            onConfirm = { onDelete(); onDismiss() }, onDismiss = { prompt = null },
        )
        return
    }

    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        val scheme = AppTheme.colorScheme
        val spacing = AppTheme.spacing
        Column(Modifier.fillMaxWidth().verticalScroll(scrollState).padding(bottom = AppSpace.space32), horizontalAlignment = Alignment.CenterHorizontally) {
            FileThumbnail(item, spacing.detailBadgeSize, AppShapes.badge(spacing.detailBadgeSize))
            Spacer(Modifier.height(AppSpace.space14))
            Text(item.name, style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, textAlign = TextAlign.Center, maxLines = 3, modifier = Modifier.padding(horizontal = AppSpace.space24))
            Spacer(Modifier.height(AppSpace.space4))
            Text(if (item.isDirectory) stringResource(R.string.common_folder) else "${item.category.displayName} · ${FileFormatters.formatBytes(item.sizeBytes)}", style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
            Spacer(Modifier.height(AppSpace.space18))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = spacing.listInsets.margin).clip(AppShapes.ListGroup).background(currentSurfaceColor(SurfaceLevel.CARD)).padding(spacing.buttonGroupInset),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                if (item.isDirectory) {
                    DetailActionButton(Icons.Rounded.FolderOpen, stringResource(R.string.common_open), true, { onDismiss(); onOpen() }, Modifier.weight(1f))
                } else {
                    DetailActionButton(Icons.Rounded.Description, stringResource(R.string.common_preview), true, { onDismiss(); onPreview() }, Modifier.weight(1f))
                    DetailActionButton(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.common_open), false, { onDismiss(); onOpen() }, Modifier.weight(1f))
                }
                if (!item.isDirectory && !item.isVirtualZipEntry && !item.isRemoteSmb && !item.isRootProtected) {
                    DetailActionButton(Icons.Rounded.Share, stringResource(R.string.common_share), false, { onDismiss(); onShare() }, Modifier.weight(1f))
                } else if (item.isRemoteSmb && onDownloadSmb != null) {
                    DetailActionButton(Icons.Rounded.Download, stringResource(if (item.isDirectory) R.string.detail_download_folder else R.string.common_download), false, { onDownloadSmb(); onDismiss() }, Modifier.weight(1f))
                }
                if (!item.isVirtualZipEntry) DetailActionButton(Icons.Rounded.DriveFileRenameOutline, stringResource(R.string.common_rename), false, { prompt = DetailPrompt.RENAME }, Modifier.weight(1f))
            }
            ListSectionHeader(stringResource(R.string.detail_section_basic), topPadding = AppSpace.space22)
            GroupedListSection {
                if (item.isRemoteSmb || item.isRootProtected) {
                    PrismListRow(stringResource(R.string.detail_source), value = if (item.isRemoteSmb) stringResource(R.string.detail_source_remote, (item.remoteProtocol ?: RemoteProtocol.SMB).label) else stringResource(R.string.detail_source_root))
                    ListRowDivider()
                }
                PrismListRow(stringResource(R.string.detail_type), value = if (item.extension.isNotEmpty()) "${item.category.displayName} (.${item.extension})" else item.category.displayName)
                if (!item.permissions.isNullOrBlank()) { ListRowDivider(); PrismListRow(stringResource(R.string.detail_permissions), value = item.permissions) }
                ListRowDivider()
                PrismListRow(stringResource(R.string.detail_size), value = if (item.isDirectory) item.childCount?.let { stringResource(R.string.common_items_count, it) } ?: "—" else FileFormatters.formatBytes(item.sizeBytes))
                ListRowDivider()
                PrismListRow(stringResource(R.string.detail_modified), value = FileFormatters.formatFullDate(item.lastModifiedMs))
                ListRowDivider()
                PrismListRow(stringResource(R.string.detail_path), subtitle = item.path, trailing = { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.detail_copy_path_cd), Modifier.size(AppSpace.space18), scheme.primary) }, onClick = onCopyPath)
            }
            if (exif != null && exif.entries.isNotEmpty()) {
                ListSectionHeader(stringResource(R.string.detail_section_exif), topPadding = AppSpace.space22)
                GroupedListSection { exif.entries.forEachIndexed { i, (k, v) -> if (i > 0) ListRowDivider(); PrismListRow(k, value = v) } }
            }
            if (mediaMeta.isNotEmpty()) {
                ListSectionHeader(stringResource(R.string.detail_section_media), topPadding = AppSpace.space22)
                GroupedListSection { mediaMeta.forEachIndexed { i, (k, v) -> if (i > 0) ListRowDivider(); PrismListRow(k, value = v) } }
            }
            if (!item.isVirtualZipEntry) {
                Spacer(Modifier.height(AppSpace.space18))
                GroupedListSection {
                    if (item.isApkPackage && onAnalyzeApk != null) { PrismListRow(stringResource(R.string.apk_analyze_btn), leadingIcon = Icons.Rounded.Analytics, leadingPlateColor = scheme.primary, showChevron = true, onClick = { onDismiss(); onAnalyzeApk() }); ListRowDivider(hasLeadingIcon = true) }
                    if (item.isApkPackage && onOpenApkToolkit != null) { PrismListRow(stringResource(R.string.apk_toolkit_btn), leadingIcon = Icons.Rounded.Build, leadingPlateColor = scheme.primary, showChevron = true, onClick = { onDismiss(); onOpenApkToolkit() }); ListRowDivider(hasLeadingIcon = true) }
                    if (item.isArchive) { PrismListRow(stringResource(R.string.detail_extract_here), leadingIcon = Icons.Rounded.Unarchive, leadingPlateColor = scheme.primary, onClick = { onExtractZip(); onDismiss() }); ListRowDivider(hasLeadingIcon = true) }
                    PrismListRow(stringResource(R.string.common_delete), leadingIcon = Icons.Rounded.Delete, titleColor = AppTheme.status.destructive, onClick = { prompt = DetailPrompt.DELETE })
                }
            }
        }
    }
}

@Composable
private fun DetailActionButton(icon: ImageVector, label: String, primary: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val bg = if (primary) AppTheme.colorScheme.primary else currentSurfaceColor(SurfaceLevel.INSET)
    val fg = if (primary) AppTheme.colorScheme.onPrimary else AppTheme.colorScheme.onSurface
    Column(modifier.clip(AppShapes.of(AppSpace.space18)).background(bg).clickable(onClick = onClick).padding(vertical = AppSpace.space12), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
        Icon(icon, label, tint = fg, modifier = Modifier.size(AppSpace.space20))
        Text(label, style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = fg, maxLines = 1)
    }
}
