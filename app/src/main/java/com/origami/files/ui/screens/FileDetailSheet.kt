package com.origami.files.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.origami.files.R
import com.origami.files.data.ExifMetadata
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.RemoteProtocol
import com.origami.files.ui.components.ConfirmDeleteDialog
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.TextInputDialog
import com.origami.files.ui.components.sheetVerticalScroll
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

private enum class DetailPrompt { RENAME, DELETE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileDetailSheet(
    item: FileItem,
    exif: ExifMetadata?,
    mediaMeta: List<Pair<String, String>>,
    onPreview: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onQuickShare: (() -> Unit)? = null,
    onDownloadSmb: (() -> Unit)? = null,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onExtractZip: () -> Unit,
    onAnalyzeApk: (() -> Unit)? = null,
    apkExtraAction: ApkExtraAction? = null,
    onCopyPath: () -> Unit,
    onDismiss: () -> Unit,
    remoteLabel: String? = null,
) {
    var prompt by remember(item.path) { mutableStateOf<DetailPrompt?>(null) }
    val scrollState = rememberScrollState()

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
        ConfirmDeleteDialog(
            title = stringResource(R.string.browser_delete_multi_title, 1),
            targets = listOf(item),
            remoteLabel = remoteLabel,
            message = stringResource(R.string.detail_delete_msg),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                onDelete()
                onDismiss()
            },
            onDismiss = { prompt = null },
        )
        return
    }

    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        val scheme = AppTheme.colorScheme
        val spacing = AppTheme.spacing
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetVerticalScroll(scrollState)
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
                modifier = Modifier.padding(horizontal = AppSpace.space24),
            )
            Spacer(Modifier.height(AppSpace.space4))
            val summary = if (item.isDirectory) {
                stringResource(R.string.common_folder)
            } else {
                "${item.category.displayName} · ${item.sizeLabel}"
            }
            Text(
                text = summary,
                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(AppSpace.space18))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.listInsets.margin)
                    .clip(AppShapes.ListGroup)
                    .background(currentSurfaceColor(SurfaceLevel.CARD))
                    .padding(spacing.buttonGroupInset),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                if (item.isDirectory || item.isRemoteArchive) {
                    DetailActionButton(
                        icon = Icons.Rounded.FolderOpen,
                        label = stringResource(
                            if (item.isDirectory) R.string.common_open else R.string.browser_action_preview_open,
                        ),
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
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        label = stringResource(R.string.common_open),
                        primary = false,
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
                        primary = false,
                        onClick = {
                            onDismiss()
                            onShare()
                        },
                        modifier = Modifier.weight(1f),
                    )
                } else if (item.isRemoteSmb && onDownloadSmb != null) {
                    val downloadLabel = stringResource(
                        if (item.isDirectory) R.string.detail_download_folder else R.string.common_download,
                    )
                    DetailActionButton(
                        icon = Icons.Rounded.Download,
                        label = downloadLabel,
                        primary = false,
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
                        primary = false,
                        onClick = { prompt = DetailPrompt.RENAME },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            ListSectionHeader(stringResource(R.string.detail_section_basic), topPadding = AppSpace.space22)
            GroupedListSection {
                if (item.isRemoteSmb || item.isRootProtected) {
                    val sourceValue = if (item.isRemoteSmb) {
                        stringResource(
                            R.string.detail_source_remote,
                            (item.remoteProtocol ?: RemoteProtocol.SMB).label,
                        )
                    } else {
                        stringResource(R.string.detail_source_root)
                    }
                    PrismListRow(
                        title = stringResource(R.string.detail_source),
                        value = sourceValue,
                    )
                    ListRowDivider()
                }
                val typeValue = if (item.extension.isNotEmpty()) {
                    "${item.category.displayName} (.${item.extension})"
                } else {
                    item.category.displayName
                }
                PrismListRow(
                    title = stringResource(R.string.detail_type),
                    value = typeValue,
                )
                if (!item.permissions.isNullOrBlank()) {
                    ListRowDivider()
                    PrismListRow(
                        title = stringResource(R.string.detail_permissions),
                        value = item.permissions,
                    )
                }
                ListRowDivider()
                val sizeValue = if (item.isDirectory) {
                    item.childCount?.let { stringResource(R.string.common_items_count, it) } ?: "—"
                } else {
                    item.sizeLabel
                }
                PrismListRow(
                    title = stringResource(R.string.detail_size),
                    value = sizeValue,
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
                    trailing = {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(R.string.detail_copy_path_cd),
                            modifier = Modifier.size(AppSpace.space18),
                            tint = scheme.primary,
                        )
                    },
                    onClick = onCopyPath,
                )
            }
            if (exif != null && exif.entries.isNotEmpty()) {
                ListSectionHeader(stringResource(R.string.detail_section_exif), topPadding = AppSpace.space22)
                GroupedListSection {
                    exif.entries.forEachIndexed { i, (k, v) ->
                        if (i > 0) ListRowDivider()
                        PrismListRow(title = k, value = v)
                    }
                }
            }
            if (mediaMeta.isNotEmpty()) {
                ListSectionHeader(stringResource(R.string.detail_section_media), topPadding = AppSpace.space22)
                GroupedListSection {
                    mediaMeta.forEachIndexed { i, (k, v) ->
                        if (i > 0) ListRowDivider()
                        PrismListRow(title = k, value = v)
                    }
                }
            }
            if (!item.isVirtualZipEntry) {
                Spacer(Modifier.height(AppSpace.space18))
                GroupedListSection {
                    if (item.canShareNearby && onQuickShare != null) {
                        PrismListRow(
                            title = stringResource(R.string.nearby_title),
                            leadingIcon = Icons.Rounded.WifiTethering,
                            leadingPlateColor = scheme.primary,
                            showChevron = true,
                            onClick = {
                                onDismiss()
                                onQuickShare()
                            },
                        )
                        ListRowDivider(hasLeadingIcon = true)
                    }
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
                    if (item.isApkPackage && apkExtraAction != null) {
                        PrismListRow(
                            title = stringResource(apkExtraAction.label),
                            leadingIcon = Icons.Rounded.Build,
                            leadingPlateColor = scheme.primary,
                            showChevron = true,
                            onClick = {
                                onDismiss()
                                apkExtraAction.open(item)
                            },
                        )
                        ListRowDivider(hasLeadingIcon = true)
                    }
                    if (item.canExtractHere) {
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

@Composable
private fun DetailActionButton(
    icon: ImageVector,
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (primary) AppTheme.colorScheme.primary else currentSurfaceColor(SurfaceLevel.INSET)
    val fg = if (primary) AppTheme.colorScheme.onPrimary else AppTheme.colorScheme.onSurface
    Column(
        modifier = modifier
            .clip(AppShapes.of(AppSpace.space18))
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
