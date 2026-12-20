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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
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

@Composable
fun FileDetailSheet(
    item: FileItem,
    isFavorite: Boolean,
    md5Hash: String?,
    md5Loading: Boolean,
    exif: ExifMetadata?,
    mediaMeta: List<Pair<String, String>>,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onDownloadSmb: (() -> Unit)? = null,
    onToggleFavorite: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onExtractZip: () -> Unit,
    onComputeMd5: () -> Unit,
    onCopyPath: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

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
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = AppSpace.space32),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                FileThumbnail(
                    item = item,
                    size = spacing.detailBadgeSize,
                    shape = AppShapes.Xl,
                )
                Spacer(Modifier.height(AppSpace.space14))
                Text(
                    text = item.name,
                    style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = AppSpace.space24),
                )
                Spacer(Modifier.height(AppSpace.space4))
                Text(
                    text = if (item.isDirectory) "文件夹" else "${item.category.displayName} · ${FileFormatters.formatBytes(item.sizeBytes)}",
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
                    DetailActionButton(
                        icon = Icons.Rounded.OpenInNew,
                        label = "打开",
                        primary = true,
                        onClick = {
                            onDismiss()
                            onOpen()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (!item.isDirectory && !item.isVirtualZipEntry && !item.isRemoteSmb && !item.isRootProtected) {
                        DetailActionButton(
                            icon = Icons.Rounded.Share,
                            label = "分享",
                            onClick = onShare,
                            modifier = Modifier.weight(1f),
                        )
                    } else if (item.isRemoteSmb && !item.isDirectory && onDownloadSmb != null) {
                        DetailActionButton(
                            icon = Icons.Rounded.Download,
                            label = "下载",
                            onClick = {
                                onDownloadSmb()
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    DetailActionButton(
                        icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        label = if (isFavorite) "已收藏" else "收藏",
                        onClick = onToggleFavorite,
                        modifier = Modifier.weight(1f),
                    )
                    if (!item.isVirtualZipEntry) {
                        DetailActionButton(
                            icon = Icons.Rounded.DriveFileRenameOutline,
                            label = "重命名",
                            onClick = { showRenameDialog = true },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Basic Metadata Group
                ListSectionHeader(title = "基本信息", topPadding = AppSpace.space22)
                GroupedListSection {
                    if (item.isRemoteSmb || item.isRootProtected) {
                        PrismListRow(
                            title = "来源",
                            value = if (item.isRemoteSmb) "${(item.remoteProtocol ?: RemoteProtocol.SMB).label} 远程服务器" else "ROOT 系统路径",
                        )
                        ListRowDivider()
                    }
                    PrismListRow(
                        title = "类型",
                        value = if (item.extension.isNotEmpty()) "${item.category.displayName} (.${item.extension})" else item.category.displayName,
                    )
                    if (!item.permissions.isNullOrBlank()) {
                        ListRowDivider()
                        PrismListRow(
                            title = "权限",
                            value = item.permissions,
                        )
                    }
                    ListRowDivider()
                    PrismListRow(
                        title = "大小",
                        value = if (item.isDirectory) {
                            item.childCount?.let { "$it 项" } ?: "—"
                        } else FileFormatters.formatBytes(item.sizeBytes),
                    )
                    ListRowDivider()
                    PrismListRow(
                        title = "修改时间",
                        value = FileFormatters.formatFullDate(item.lastModifiedMs),
                    )
                    ListRowDivider()
                    PrismListRow(
                        title = "路径",
                        subtitle = item.path,
                        trailing = { Icon(Icons.Rounded.ContentCopy, "复制路径", modifier = Modifier.size(AppSpace.space18), tint = scheme.primary) },
                        onClick = onCopyPath,
                    )
                    if (!item.isDirectory && !item.isVirtualZipEntry) {
                        ListRowDivider()
                        PrismListRow(
                            title = "MD5 校验值",
                            subtitle = md5Hash ?: "点击计算",
                            leadingIcon = Icons.Rounded.Fingerprint,
                            trailing = if (md5Loading) {
                                { LoadingIndicator(modifier = Modifier.size(AppSpace.space22)) }
                            } else null,
                            onClick = onComputeMd5,
                        )
                    }
                }

                if (exif != null && exif.entries.isNotEmpty()) {
                    ListSectionHeader(title = "图片 EXIF 信息", topPadding = AppSpace.space22)
                    GroupedListSection {
                        exif.entries.forEachIndexed { idx, (k, v) ->
                            PrismListRow(title = k, value = v)
                            if (idx < exif.entries.lastIndex) ListRowDivider()
                        }
                    }
                }

                if (mediaMeta.isNotEmpty()) {
                    ListSectionHeader(title = "媒体信息", topPadding = AppSpace.space22)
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
                        if (item.isArchive) {
                            PrismListRow(
                                title = "解压到当前目录",
                                leadingIcon = Icons.Rounded.Unarchive,
                                leadingPlateColor = scheme.primary,
                                onClick = {
                                    onExtractZip()
                                    onDismiss()
                                },
                            )
                            ListRowDivider()
                        }
                        PrismListRow(
                            title = "删除",
                            leadingIcon = Icons.Rounded.Delete,
                            titleColor = AppTheme.status.destructive,
                            onClick = { showDeleteConfirm = true },
                        )
                    }
                }
            }
        }
    }

    if (showRenameDialog) {
        TextInputDialog(
            title = "重命名",
            initialValue = item.name,
            placeholder = "输入新名称",
            confirmLabel = "保存",
            onConfirm = {
                onRename(it)
                showRenameDialog = false
                onDismiss()
            },
            onDismiss = { showRenameDialog = false },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            shape = AppShapes.Alert,
            title = { Text("删除“${item.name}”？") },
            text = { Text("此操作会永久删除该文件，无法撤销。") },
            confirmButton = {
                Button(
                    onClick = {
                        onDelete()
                        showDeleteConfirm = false
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppTheme.status.destructive,
                        contentColor = Color.White,
                    ),
                    shape = AppShapes.Full,
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            },
        )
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
