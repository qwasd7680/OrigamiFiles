package com.origami.files.ui.screens

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ElevatedSurfaceTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@Composable
internal fun QuickFileActionSheet(
    item: FileItem,
    isPinnedToTopBar: Boolean = false,
    onTogglePin: (() -> Unit)? = null,
    onOpen: () -> Unit,
    onSelect: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onDownloadSmb: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = AppShapes.SheetTop,
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        ElevatedSurfaceTheme {
            val scheme = AppTheme.colorScheme
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = AppSpace.space28),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space20, vertical = AppSpace.space10),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                ) {
                    FileThumbnail(item = item, size = AppSpace.space44, shape = AppShapes.badge(AppSpace.space44))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            style = AppText.HEADLINE.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                        Text(
                            text = if (item.isDirectory) stringResource(R.string.common_folder) else "${item.category.displayName} · ${FileFormatters.formatBytes(item.sizeBytes)}",
                            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(Modifier.height(AppSpace.space6))
                GroupedListSection {
                    PrismListRow(
                        title = stringResource(if (item.isDirectory) R.string.browser_action_open_folder else R.string.browser_action_preview_open),
                        leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = onOpen,
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.browser_action_multiselect),
                        leadingIcon = Icons.Rounded.SelectAll,
                        onClick = onSelect,
                    )
                    if (onTogglePin != null) {
                        ListRowDivider(hasLeadingIcon = true)
                        PrismListRow(
                            title = stringResource(if (isPinnedToTopBar) R.string.browser_action_unpin else R.string.browser_action_pin),
                            leadingIcon = Icons.Rounded.PushPin,
                            onClick = onTogglePin,
                        )
                    }
                    if (!item.isVirtualZipEntry) {
                        if (item.isRemoteSmb) {
                            ListRowDivider(hasLeadingIcon = true)
                            PrismListRow(
                                title = stringResource(if (item.isDirectory) R.string.browser_action_download_folder else R.string.browser_action_download_file),
                                leadingIcon = Icons.Rounded.Download,
                                onClick = onDownloadSmb,
                            )
                        }
                        ListRowDivider(hasLeadingIcon = true)
                        PrismListRow(
                            title = stringResource(R.string.common_copy),
                            leadingIcon = Icons.Rounded.ContentCopy,
                            onClick = onCopy,
                        )
                        ListRowDivider(hasLeadingIcon = true)
                        PrismListRow(
                            title = stringResource(R.string.common_cut),
                            leadingIcon = Icons.Rounded.ContentCut,
                            onClick = onMove,
                        )
                        ListRowDivider(hasLeadingIcon = true)
                        PrismListRow(
                            title = stringResource(R.string.common_rename),
                            leadingIcon = Icons.Rounded.DriveFileRenameOutline,
                            onClick = onRename,
                        )
                        if (!item.isDirectory && !item.isRemoteSmb && !item.isRootProtected) {
                            ListRowDivider(hasLeadingIcon = true)
                            PrismListRow(
                                title = stringResource(R.string.common_share),
                                leadingIcon = Icons.Rounded.Share,
                                onClick = onShare,
                            )
                        }
                    }
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.common_details),
                        leadingIcon = Icons.Rounded.Info,
                        onClick = onDetails,
                    )
                }

                if (!item.isVirtualZipEntry) {
                    Spacer(Modifier.height(AppSpace.space12))
                    GroupedListSection {
                        PrismListRow(
                            title = stringResource(R.string.common_delete),
                            leadingIcon = Icons.Rounded.Delete,
                            titleColor = AppTheme.status.destructive,
                            onClick = onDelete,
                        )
                    }
                }
            }
        }
    }
}
