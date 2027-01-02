package com.origami.files.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

private enum class SelectionPrompt { SHARE, FOLDERS, ARCHIVE }

private data class SelectionAction(val icon: ImageVector, @StringRes val label: Int, val click: () -> Unit)

@Composable
internal fun FileSelectionToolbar(
    items: List<FileItem>,
    remote: Boolean,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onDownload: () -> Unit,
    onShareNearby: (() -> Unit)?,
    onShare: (List<String>) -> Unit,
    onCompress: (offerShare: Boolean) -> Unit,
    onExtract: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val minTouch = AppTheme.spacing.minTouchTarget
    val style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily)
    val measurer = rememberTextMeasurer()
    var prompt by remember(items) { mutableStateOf<SelectionPrompt?>(null) }
    val extractable = remember(items) { items.all { it.canExtractHere } }
    val actions = buildList {
        add(SelectionAction(Icons.Rounded.ContentCopy, R.string.common_copy, onCopy))
        add(SelectionAction(Icons.Rounded.ContentCut, R.string.common_cut, onCut))
        if (remote) {
            add(SelectionAction(Icons.Rounded.Download, R.string.common_download, onDownload))
        } else {
            add(SelectionAction(Icons.Rounded.Share, R.string.common_share) {
                when {
                    items.any { it.isDirectory } -> prompt = SelectionPrompt.FOLDERS
                    onShareNearby != null && items.all { it.canShareNearby } -> prompt = SelectionPrompt.SHARE
                    else -> onShare(items.map { it.path })
                }
            })
            if (extractable) {
                add(SelectionAction(Icons.Rounded.Unarchive, R.string.common_extract) { prompt = SelectionPrompt.ARCHIVE })
            } else {
                add(SelectionAction(Icons.Rounded.FolderZip, R.string.common_compress) { onCompress(false) })
            }
        }
        add(SelectionAction(Icons.Rounded.Delete, R.string.common_delete, onDelete))
    }
    val labels = actions.map { stringResource(it.label) }
    val widest = remember(labels, style, measurer) {
        labels.maxOf { measurer.measure(it, style, softWrap = false).size.width }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val labelWidth = with(LocalDensity.current) { widest.toDp() } + AppSpace.space4
        val columns = if ((maxWidth - AppSpace.space16) / actions.size >= maxOf(minTouch, labelWidth)) {
            actions.size
        } else {
            (actions.size + 1) / 2
        }
        val shape = if (columns == actions.size) AppShapes.Full else AppShapes.ListGroup
        FlowRow(
            maxItemsInEachRow = columns,
            modifier = Modifier.fillMaxWidth().background(currentSurfaceColor(SurfaceLevel.CARD), shape)
                .padding(horizontal = AppSpace.space8, vertical = AppSpace.space6),
        ) {
            actions.forEachIndexed { index, action ->
                key(action.label) {
                    val fg = when (action.label) {
                        R.string.common_delete -> AppTheme.status.destructive
                        R.string.common_download -> scheme.primary
                        else -> scheme.onSurface
                    }
                    Box(Modifier.weight(1f)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().clip(AppShapes.Md)
                                .clickable(role = Role.Button, onClick = action.click)
                                .heightIn(min = minTouch)
                                .padding(horizontal = AppSpace.space2, vertical = AppSpace.space4),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space2, Alignment.CenterVertically),
                        ) {
                            Icon(action.icon, contentDescription = null, tint = fg, modifier = Modifier.size(AppSpace.space20))
                            Text(labels[index], style = style, textAlign = TextAlign.Center, color = fg)
                        }
                        if (action.label == R.string.common_share && onShareNearby != null) {
                            DropdownMenu(
                                expanded = prompt == SelectionPrompt.SHARE,
                                onDismissRequest = { prompt = null },
                                shape = AppShapes.Xl,
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.nearby_title)) },
                                    leadingIcon = { Icon(Icons.Rounded.WifiTethering, contentDescription = null) },
                                    onClick = {
                                        prompt = null
                                        onShareNearby()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.nearby_system_share)) },
                                    leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                    onClick = {
                                        prompt = null
                                        onShare(items.map { it.path })
                                    },
                                )
                            }
                        }
                        if (action.label == R.string.common_extract) {
                            DropdownMenu(
                                expanded = prompt == SelectionPrompt.ARCHIVE,
                                onDismissRequest = { prompt = null },
                                shape = AppShapes.Xl,
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.browser_extract_here)) },
                                    leadingIcon = { Icon(Icons.Rounded.Unarchive, contentDescription = null) },
                                    onClick = {
                                        prompt = null
                                        onExtract()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.common_compress)) },
                                    leadingIcon = { Icon(Icons.Rounded.FolderZip, contentDescription = null) },
                                    onClick = {
                                        prompt = null
                                        onCompress(false)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (prompt == SelectionPrompt.FOLDERS) {
        val files = items.filterNot { it.isDirectory }
        AlertDialog(
            onDismissRequest = { prompt = null },
            shape = AppShapes.Card,
            title = { Text(stringResource(R.string.file_share_has_folders)) },
            text = {
                Text(
                    stringResource(R.string.file_share_folders_body, items.size - files.size),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                Button(onClick = {
                    prompt = null
                    onCompress(true)
                }) { Text(stringResource(R.string.file_share_compress)) }
            },
            dismissButton = {
                if (files.isNotEmpty()) {
                    TextButton(onClick = {
                        prompt = null
                        onShare(files.map { it.path })
                    }) {
                        Text(stringResource(R.string.file_share_files_only, files.size))
                    }
                }
                TextButton(onClick = { prompt = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}
