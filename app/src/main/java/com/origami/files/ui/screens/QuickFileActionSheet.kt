package com.origami.files.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.sheetVerticalScroll
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickFileActionSheet(
    item: FileItem,
    isPinnedToTopBar: Boolean = false,
    onTogglePin: (() -> Unit)? = null,
    onOpen: () -> Unit,
    onExtract: () -> Unit,
    onSelect: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onShareNearby: (() -> Unit)?,
    onDownloadSmb: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        val scheme = AppTheme.colorScheme
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetVerticalScroll()
                .padding(bottom = AppSpace.space28),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space20, vertical = AppSpace.space10),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
            ) {
                FileThumbnail(
                    item = item,
                    size = AppSpace.space44,
                    shape = AppShapes.badge(AppSpace.space44),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        style = AppText.HEADLINE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                    val subtitle = if (item.isDirectory) {
                        stringResource(R.string.common_folder)
                    } else {
                        "${item.category.displayName} · ${item.sizeLabel}"
                    }
                    Text(
                        text = subtitle,
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(AppSpace.space6))
            GroupedListSection {
                val actions = buildList {
                    val openLabel = if (item.isDirectory) {
                        R.string.browser_action_open_folder
                    } else {
                        R.string.browser_action_preview_open
                    }
                    add(Triple(openLabel, Icons.AutoMirrored.Rounded.OpenInNew, onOpen))
                    if (item.canExtractHere) {
                        add(Triple(R.string.browser_extract_here, Icons.Rounded.Unarchive, onExtract))
                    }
                    add(Triple(R.string.browser_action_multiselect, Icons.Rounded.SelectAll, onSelect))
                    if (onTogglePin != null) {
                        val pinLabel = if (isPinnedToTopBar) {
                            R.string.browser_action_unpin
                        } else {
                            R.string.browser_action_pin
                        }
                        add(Triple(pinLabel, Icons.Rounded.PushPin, onTogglePin))
                    }
                    if (!item.isVirtualZipEntry) {
                        if (item.isRemoteSmb) {
                            val downloadLabel = if (item.isDirectory) {
                                R.string.browser_action_download_folder
                            } else {
                                R.string.browser_action_download_file
                            }
                            add(Triple(downloadLabel, Icons.Rounded.Download, onDownloadSmb))
                        }
                        add(Triple(R.string.common_copy, Icons.Rounded.ContentCopy, onCopy))
                        add(Triple(R.string.common_cut, Icons.Rounded.ContentCut, onMove))
                        add(Triple(R.string.common_rename, Icons.Rounded.DriveFileRenameOutline, onRename))
                        if (!item.isDirectory && !item.isRemoteSmb && !item.isRootProtected) {
                            add(Triple(R.string.common_share, Icons.Rounded.Share, onShare))
                            if (item.canShareNearby && onShareNearby != null) {
                                add(Triple(R.string.nearby_title, Icons.Rounded.WifiTethering, onShareNearby))
                            }
                        }
                    }
                    add(Triple(R.string.common_details, Icons.Rounded.Info, onDetails))
                }
                actions.forEachIndexed { i, (labelRes, icon, action) ->
                    if (i > 0) ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(labelRes),
                        leadingIcon = icon,
                        onClick = action,
                    )
                }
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
