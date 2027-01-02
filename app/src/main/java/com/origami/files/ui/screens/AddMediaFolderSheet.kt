package com.origami.files.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.MediaFolderKind
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.MediaLibraryFolderStore
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.ui.components.ConfirmDeleteDialog
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.SheetLazyColumn
import com.origami.files.ui.components.TagBadge
import com.origami.files.ui.components.sheetVerticalScroll
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@Composable
internal fun RemoveMediaSourceButton(folder: MediaLibraryFolder, onRemove: () -> Unit) {
    var confirming by remember(folder.path) { mutableStateOf(false) }
    val label = stringResource(R.string.player_remove_source)
    IconButton(
        onClick = { confirming = true },
        modifier = Modifier.size(AppTheme.spacing.minTouchTarget),
    ) {
        Icon(
            imageVector = Icons.Rounded.RemoveCircleOutline,
            contentDescription = label,
            tint = AppTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(AppSpace.space20),
        )
    }
    if (confirming) {
        val location = if (folder.isRemote) folder.remotePath?.ifBlank { null } ?: folder.label else folder.path
        ConfirmDeleteDialog(
            title = label,
            message = stringResource(R.string.player_remove_source_note, location),
            confirmLabel = stringResource(R.string.common_remove),
            destructive = false,
            onConfirm = {
                confirming = false
                onRemove()
            },
            onDismiss = { confirming = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddMediaFolderSheet(
    pickerState: FolderPickerState,
    rootPath: String,
    savedFolders: List<MediaLibraryFolder>,
    folderCounts: Map<String, Pair<Int, Int>>,
    offlineServerIds: Set<String> = emptySet(),
    remoteServers: List<SmbConnectionConfig>,
    onSwitchMode: (Boolean) -> Unit,
    onSelectServer: (SmbConnectionConfig) -> Unit,
    onAddRemoteServer: () -> Unit,
    onEnterFolder: (FileItem) -> Unit,
    onNavigateUp: () -> Unit,
    onRetry: () -> Unit,
    onConfirmAdd: (MediaFolderKind) -> Unit,
    onScanFolder: (MediaLibraryFolder) -> Unit,
    onCycleFolderKind: (MediaLibraryFolder) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    var selectedKind by remember(pickerState.defaultKind, pickerState.isOpen) {
        mutableStateOf(pickerState.defaultKind)
    }

    val canAdd = !pickerState.isRemote || pickerState.selectedServer != null
    val canGoUp = pickerState.canNavigateUp(rootPath)
    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        BackHandler(enabled = canGoUp, onBack = onNavigateUp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .sheetVerticalScroll()
                .padding(horizontal = AppSpace.space16)
                .padding(bottom = if (canAdd) AppSpace.space12 else AppSpace.space20),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            Text(
                text = stringResource(R.string.player_manage_folders),
                style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
            )
            if (savedFolders.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.Md)
                        .background(currentSurfaceColor(SurfaceLevel.CARD))
                        .padding(vertical = AppSpace.space6),
                ) {
                    Text(
                        text = stringResource(R.string.player_added_folders_count, savedFolders.size),
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = AppSpace.space14, vertical = AppSpace.space4),
                    )
                    savedFolders.forEachIndexed { idx, folder ->
                        if (idx > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = AppSpace.space14),
                                thickness = AppSizes.hairline,
                                color = scheme.outlineVariant.copy(alpha = 0.5f),
                            )
                        }
                        val counts = folderCounts[MediaLibraryFolderStore.normalizeKey(folder.path)]
                        val isOffline = folder.isRemote && folder.connectionId in offlineServerIds
                        val tint = when {
                            isOffline -> AppTheme.status.warning
                            folder.isRemote -> AppAccents.blue
                            else -> AppAccents.teal
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = AppSpace.space14, vertical = AppSpace.space8),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        ) {
                            Icon(
                                imageVector = if (folder.isRemote) Icons.Rounded.Cloud else Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = folder.label,
                                    style = AppText.SUBHEADLINE.style(
                                        emphasized = true,
                                        fontFamily = AppTheme.fontFamily,
                                    ),
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (isOffline) {
                                    Text(
                                        text = stringResource(R.string.player_folder_offline),
                                        style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                                        color = AppTheme.status.warning,
                                    )
                                } else if (counts != null && (counts.first > 0 || counts.second > 0)) {
                                    Text(
                                        text = stringResource(
                                            R.string.player_home_subtitle,
                                            counts.first,
                                            counts.second,
                                        ),
                                        style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                            TagBadge(
                                text = stringResource(folder.kind.labelRes()),
                                containerColor = scheme.primaryContainer.copy(alpha = 0.6f),
                                contentColor = scheme.primary,
                                modifier = Modifier.clickable { onCycleFolderKind(folder) },
                            )
                            IconButton(
                                onClick = { onScanFolder(folder) },
                                modifier = Modifier.size(AppTheme.spacing.minTouchTarget),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.player_scan_now),
                                    tint = scheme.primary,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                            RemoveMediaSourceButton(folder) {
                                onRemoveFolder(folder.path)
                                onDismiss()
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.Full)
                    .background(currentSurfaceColor(SurfaceLevel.CARD))
                    .padding(AppSpace.space4),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
            ) {
                PickerSegmentChip(
                    label = stringResource(R.string.player_picker_remote),
                    icon = Icons.Rounded.Cloud,
                    selected = pickerState.isRemote,
                    onClick = { onSwitchMode(true) },
                    modifier = Modifier.weight(1f),
                )
                PickerSegmentChip(
                    label = stringResource(R.string.player_picker_local),
                    icon = Icons.Rounded.PhoneAndroid,
                    selected = !pickerState.isRemote,
                    onClick = { onSwitchMode(false) },
                    modifier = Modifier.weight(1f),
                )
            }
            if (pickerState.isRemote) {
                if (remoteServers.isEmpty()) {
                    DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(30.dp),
                            )
                            Text(
                                text = stringResource(R.string.player_no_remote_servers),
                                style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                            Button(onClick = onAddRemoteServer, shape = AppShapes.Full) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(AppSpace.space6))
                                Text(stringResource(R.string.remote_title_add))
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        remoteServers.forEach { srv ->
                            PillChip(
                                label = "${srv.protocol.label} · ${srv.displayLabel}",
                                selected = pickerState.selectedServer?.id == srv.id,
                                onClick = { onSelectServer(srv) },
                            )
                        }
                        PillChip(
                            label = "+ ${stringResource(R.string.player_add_server_short)}",
                            onClick = onAddRemoteServer,
                        )
                    }
                }
            } else if (pickerState.quickLocalFolders.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    pickerState.quickLocalFolders.forEach { dir ->
                        PillChip(
                            label = dir.name,
                            selected = pickerState.currentLocalPath.trimEnd('/') == dir.path.trimEnd('/'),
                            onClick = { onEnterFolder(dir) },
                        )
                    }
                }
            }
            if (canAdd) {
                val displayPath = if (pickerState.isRemote) {
                    val srv = pickerState.selectedServer?.displayLabel.orEmpty()
                    if (pickerState.currentRemotePath.isBlank()) {
                        "$srv /"
                    } else {
                        "$srv / ${pickerState.currentRemotePath}"
                    }
                } else {
                    pickerState.currentLocalPath
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.Md)
                        .background(currentSurfaceColor(SurfaceLevel.CARD))
                        .padding(horizontal = AppSpace.space10, vertical = AppSpace.space8),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    if (canGoUp) {
                        IconButton(
                            onClick = onNavigateUp,
                            modifier = Modifier.size(AppTheme.spacing.minTouchTarget),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.common_back),
                                tint = scheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        Icon(
                            imageVector = if (pickerState.isRemote) Icons.Rounded.Cloud else Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = displayPath,
                        style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 132.dp, max = 224.dp)
                        .clip(AppShapes.Md)
                        .background(currentSurfaceColor(SurfaceLevel.CARD)),
                ) {
                    when {
                        pickerState.isLoading -> ContainedLoadingIndicator(modifier = Modifier.align(Alignment.Center))
                        pickerState.error != null -> Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(AppSpace.space16),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        ) {
                            Text(
                                text = pickerState.error,
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(onClick = onRetry) {
                                Text(stringResource(R.string.common_retry))
                            }
                        }
                        pickerState.folders.isEmpty() -> Text(
                            text = stringResource(R.string.player_picker_no_subfolders),
                            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center),
                        )
                        else -> SheetLazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(vertical = AppSpace.space8),
                            background = currentSurfaceColor(SurfaceLevel.CARD),
                        ) {
                            items(pickerState.folders, key = { "pk_${it.path}" }) { dir ->
                                SubfolderItemRow(
                                    name = dir.name,
                                    subtitle = null,
                                    onClick = { onEnterFolder(dir) },
                                )
                            }
                        }
                    }
                }
            }
        }
        if (canAdd) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space16)
                    .padding(top = AppSpace.space4, bottom = AppSpace.space12),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.player_folder_type),
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
                MediaFolderKind.entries.forEach { kind ->
                    PillChip(
                        label = stringResource(kind.labelRes()),
                        selected = selectedKind == kind,
                        onClick = { selectedKind = kind },
                    )
                }
            }
            Button(
                onClick = { onConfirmAdd(selectedKind) },
                enabled = !pickerState.isLoading && pickerState.error == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = AppSpace.space16, end = AppSpace.space16, bottom = AppSpace.space20),
                shape = AppShapes.Full,
                contentPadding = PaddingValues(vertical = AppSpace.space12),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(AppSpace.space6))
                Text(
                    text = stringResource(R.string.player_add_and_scan_folder),
                    style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                )
            }
        }
    }
}
