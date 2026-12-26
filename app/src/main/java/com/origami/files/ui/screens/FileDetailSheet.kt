package com.origami.files.ui.screens

import androidx.compose.ui.res.stringResource
import com.origami.files.R

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.data.ExifMetadata
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.RemoteProtocol
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ElevatedSurfaceTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

private enum class DetailPrompt { RENAME, DELETE }

@Composable
fun FileDetailSheet(
    item: FileItem,
    exif: ExifMetadata?,
    mediaMeta: List<Pair<String, String>>,
    onPreview: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDownloadSmb: (() -> Unit)? = null,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onExtractZip: () -> Unit,
    onAnalyzeApk: (() -> Unit)? = null,
    onOpenApkToolkit: (() -> Unit)? = null,
    onCopyPath: () -> Unit,
    onDismiss: () -> Unit,
) {
    var prompt by remember(item.path) { mutableStateOf<DetailPrompt?>(null) }
    val scrollState = rememberScrollState()

    // Give just one modal window input focus. Cancelling a prompt restores the same file and scroll position.
    if (prompt == DetailPrompt.RENAME) {
        TextInputDialog(
            title = stringResource(R.string.common_rename),
            initialValue = item.name,
            placeholder = stringResource(R.string.browser_rename_placeholder),
            confirmLabel = stringResource(R.string.common_save),
            onConfirm = {
                onRename(it)
                onDismiss()
            },
            onDismiss = { prompt = null },
        )
        return
    }

    if (prompt == DetailPrompt.DELETE) {
        AlertDialog(
            onDismissRequest = { prompt = null },
            shape = AppShapes.Card,
            title = { Text(stringResource(R.string.browser_delete_single_title, item.name)) },
            text = { Text(stringResource(R.string.detail_delete_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        onDelete()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppTheme.status.destructive,
                        contentColor = Color.White,
                    ),
                    shape = AppShapes.Full,
                ) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { prompt = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
        return
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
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
                    .verticalScroll(scrollState)
                    .padding(bottom = AppSpace.space32),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                FileThumbnail(
                    item = item,
                    size = spacing.detailBadgeSize,
                    shape = AppShapes.badge(spacing.detailBadgeSize),
                )
                Spacer(Modifier.height(AppSpace.space14))
                Text(
                    text = item.name,
                    style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    modifier = Modifier.padding(horizontal = AppSpace.space24),
                )
                Spacer(Modifier.height(AppSpace.space4))
                Text(
                    text = if (item.isDirectory) stringResource(R.string.common_folder) else "${item.category.displayName} · ${FileFormatters.formatBytes(item.sizeBytes)}",
                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(AppSpace.space18))

                // Concentric Quick Action Button Group
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.listInsets.margin)
                        .clip(AppShapes.ListGroup)
                        .background(currentSurfaceColor(SurfaceLevel.CARD))
                        .padding(spacing.buttonGroupInset),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    if (item.isDirectory) {
                        DetailActionButton(
                            icon = Icons.Rounded.FolderOpen,
                            label = stringResource(R.string.common_open),
                            primary = true,
                            onClick = {
                                onDismiss()
                                onOpen()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        DetailActionButton(
                            icon = Icons.Rounded.Description,
                            label = stringResource(R.string.common_preview),
                            primary = true,
                            onClick = {
                                onDismiss()
                                onPreview()
                            },
                            modifier = Modifier.weight(1f),
                        )
                        DetailActionButton(
                            icon = Icons.Rounded.OpenInNew,
                            label = stringResource(R.string.common_open),
                            onClick = {
                                onDismiss()
                                onOpen()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (!item.isDirectory && !item.isVirtualZipEntry && !item.isRemoteSmb && !item.isRootProtected) {
                        DetailActionButton(
                            icon = Icons.Rounded.Share,
                            label = stringResource(R.string.common_share),
                            onClick = {
                                onDismiss()
                                onShare()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    } else if (item.isRemoteSmb && onDownloadSmb != null) {
                        DetailActionButton(
                            icon = Icons.Rounded.Download,
                            label = stringResource(if (item.isDirectory) R.string.detail_download_folder else R.string.common_download),
                            onClick = {
                                onDownloadSmb()
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (!item.isVirtualZipEntry) {
                        DetailActionButton(
                            icon = Icons.Rounded.DriveFileRenameOutline,
                            label = stringResource(R.string.common_rename),
                            onClick = { prompt = DetailPrompt.RENAME },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Basic Metadata Group
                ListSectionHeader(title = stringResource(R.string.detail_section_basic), topPadding = AppSpace.space22)
                GroupedListSection {
                    if (item.isRemoteSmb || item.isRootProtected) {
                        PrismListRow(
                            title = stringResource(R.string.detail_source),
                            value = if (item.isRemoteSmb) stringResource(R.string.detail_source_remote, (item.remoteProtocol ?: RemoteProtocol.SMB).label) else stringResource(R.string.detail_source_root),
                        )
                        ListRowDivider()
                    }
                    PrismListRow(
                        title = stringResource(R.string.detail_type),
                        value = if (item.extension.isNotEmpty()) "${item.category.displayName} (.${item.extension})" else item.category.displayName,
                    )
                    if (!item.permissions.isNullOrBlank()) {
                        ListRowDivider()
                        PrismListRow(
                            title = stringResource(R.string.detail_permissions),
                            value = item.permissions,
                        )
                    }
                    ListRowDivider()
                    PrismListRow(
                        title = stringResource(R.string.detail_size),
                        value = if (item.isDirectory) {
                            item.childCount?.let { stringResource(R.string.common_items_count, it) } ?: "—"
                        } else FileFormatters.formatBytes(item.sizeBytes),
                    )
                    ListRowDivider()
                    PrismListRow(
                        title = stringResource(R.string.detail_modified),
                        value = FileFormatters.formatFullDate(item.lastModifiedMs),
                    )
                    ListRowDivider()
                    PrismListRow(
                        title = stringResource(R.string.detail_path),
                        subtitle = item.path,
                        trailing = { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.detail_copy_path_cd), modifier = Modifier.size(AppSpace.space18), tint = scheme.primary) },
                        onClick = onCopyPath,
                    )
                }

                if (exif != null && exif.entries.isNotEmpty()) {
                    ListSectionHeader(title = stringResource(R.string.detail_section_exif), topPadding = AppSpace.space22)
                    GroupedListSection {
                        exif.entries.forEachIndexed { idx, (k, v) ->
                            PrismListRow(title = k, value = v)
                            if (idx < exif.entries.lastIndex) ListRowDivider()
                        }
                    }
                }

                if (mediaMeta.isNotEmpty()) {
                    ListSectionHeader(title = stringResource(R.string.detail_section_media), topPadding = AppSpace.space22)
                    GroupedListSection {
                        mediaMeta.forEachIndexed { idx, (k, v) ->
                            PrismListRow(title = k, value = v)
                            if (idx < mediaMeta.lastIndex) ListRowDivider()
                        }
                    }
                }

                if (!item.isVirtualZipEntry) {
                    Spacer(Modifier.height(AppSpace.space18))
                    GroupedListSection {
                        if (item.isApkPackage && onAnalyzeApk != null) {
                            PrismListRow(
                                title = stringResource(R.string.apk_analyze_btn),
                                leadingIcon = Icons.Rounded.Analytics,
                                leadingPlateColor = scheme.primary,
                                showChevron = true,
                                onClick = {
                                    onDismiss()
                                    onAnalyzeApk()
                                },
                            )
                            ListRowDivider(hasLeadingIcon = true)
                        }
                        if (item.isApkPackage && onOpenApkToolkit != null) {
                            PrismListRow(
                                title = stringResource(R.string.apk_toolkit_btn),
                                leadingIcon = Icons.Rounded.Build,
                                leadingPlateColor = scheme.primary,
                                showChevron = true,
                                onClick = {
                                    onDismiss()
                                    onOpenApkToolkit()
                                },
                            )
                            ListRowDivider(hasLeadingIcon = true)
                        }
                        if (item.isArchive) {
                            PrismListRow(
                                title = stringResource(R.string.detail_extract_here),
                                leadingIcon = Icons.Rounded.Unarchive,
                                leadingPlateColor = scheme.primary,
                                onClick = {
                                    onExtractZip()
                                    onDismiss()
                                },
                            )
                            ListRowDivider(hasLeadingIcon = true)
                        }
                        PrismListRow(
                            title = stringResource(R.string.common_delete),
                            leadingIcon = Icons.Rounded.Delete,
                            titleColor = AppTheme.status.destructive,
                            onClick = { prompt = DetailPrompt.DELETE },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailActionButton(
    icon: ImageVector,
    label: String,
    primary: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val bg = if (primary) scheme.primary else currentSurfaceColor(SurfaceLevel.INSET)
    val fg = if (primary) scheme.onPrimary else scheme.onSurface

    Column(
        modifier = modifier
            .clip(AppShapes.of(AppSpace.space18)) // 26 outer - 8 inset = 18 concentric!
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = AppSpace.space12),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
    ) {
        Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(AppSpace.space20))
        Text(
            text = label,
            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = fg,
            maxLines = 1,
        )
    }
}
