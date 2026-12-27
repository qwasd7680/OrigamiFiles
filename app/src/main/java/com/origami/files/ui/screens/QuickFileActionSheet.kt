package com.origami.files.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickFileActionSheet(
    item: FileItem, isPinnedToTopBar: Boolean = false, onTogglePin: (() -> Unit)? = null,
    onOpen: () -> Unit, onSelect: () -> Unit, onCopy: () -> Unit, onMove: () -> Unit,
    onRename: () -> Unit, onShare: () -> Unit, onDownloadSmb: () -> Unit,
    onDetails: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit,
) {
    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        val scheme = AppTheme.colorScheme
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = AppSpace.space28)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space20, vertical = AppSpace.space10), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                FileThumbnail(item, AppSpace.space44, AppShapes.badge(AppSpace.space44))
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = AppText.HEADLINE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    Text(if (item.isDirectory) stringResource(R.string.common_folder) else "${item.category.displayName} · ${FileFormatters.formatBytes(item.sizeBytes)}", style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(AppSpace.space6))
            GroupedListSection {
                val actions = buildList {
                    add(Triple(if (item.isDirectory) R.string.browser_action_open_folder else R.string.browser_action_preview_open, Icons.AutoMirrored.Rounded.OpenInNew, onOpen))
                    add(Triple(R.string.browser_action_multiselect, Icons.Rounded.SelectAll, onSelect))
                    if (onTogglePin != null) add(Triple(if (isPinnedToTopBar) R.string.browser_action_unpin else R.string.browser_action_pin, Icons.Rounded.PushPin, onTogglePin))
                    if (!item.isVirtualZipEntry) {
                        if (item.isRemoteSmb) add(Triple(if (item.isDirectory) R.string.browser_action_download_folder else R.string.browser_action_download_file, Icons.Rounded.Download, onDownloadSmb))
                        add(Triple(R.string.common_copy, Icons.Rounded.ContentCopy, onCopy))
                        add(Triple(R.string.common_cut, Icons.Rounded.ContentCut, onMove))
                        add(Triple(R.string.common_rename, Icons.Rounded.DriveFileRenameOutline, onRename))
                        if (!item.isDirectory && !item.isRemoteSmb && !item.isRootProtected) add(Triple(R.string.common_share, Icons.Rounded.Share, onShare))
                    }
                    add(Triple(R.string.common_details, Icons.Rounded.Info, onDetails))
                }
                actions.forEachIndexed { i, (labelRes, icon, action) ->
                    if (i > 0) ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(stringResource(labelRes), leadingIcon = icon, onClick = action)
                }
            }
            if (!item.isVirtualZipEntry) {
                Spacer(Modifier.height(AppSpace.space12))
                GroupedListSection { PrismListRow(stringResource(R.string.common_delete), leadingIcon = Icons.Rounded.Delete, titleColor = AppTheme.status.destructive, onClick = onDelete) }
            }
        }
    }
}
