package com.origami.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.MediaFolderKind
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.MediaLibraryFolderStore
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

// ═══════════════════════════════════════════════════════════════════════════════
//  4. Add / Manage Whitelist Remote & Local Media Folders Sheet
// ═══════════════════════════════════════════════════════════════════════════════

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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedKind by remember(pickerState.defaultKind, pickerState.isOpen) {
        mutableStateOf(pickerState.defaultKind)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = AppSpace.space16)
                .padding(bottom = AppSpace.space20),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            Text(
                text = stringResource(R.string.player_manage_folders),
                style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
            )

            // Existing whitelisted media folders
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
                                tint = when {
                                    isOffline -> AppTheme.status.warning
                                    folder.isRemote -> AppAccents.blue
                                    else -> AppAccents.teal
                                },
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = folder.label,
                                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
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
                                        text = stringResource(R.string.player_home_subtitle, counts.first, counts.second),
                                        style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                text = stringResource(folder.kind.labelRes()),
                                style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.primary,
                                modifier = Modifier
                                    .clip(AppShapes.Full)
                                    .background(scheme.primaryContainer.copy(alpha = 0.6f))
                                    .clickable { onCycleFolderKind(folder) }
                                    .padding(horizontal = AppSpace.space8, vertical = 3.dp),
                            )
                            IconButton(
                                onClick = { onScanFolder(folder) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.player_scan_now),
                                    tint = scheme.primary,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                            IconButton(
                                onClick = { onRemoveFolder(folder.path) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.common_delete),
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Remote vs Local mode segmented switcher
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

            // Remote server chips OR quick local whitelist shortcuts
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
                        remoteServers.forEach { server ->
                            val selected = pickerState.selectedServer?.id == server.id
                            SelectablePillChip(
                                label = "${server.protocol.label} · ${server.displayLabel}",
                                selected = selected,
                                onClick = { onSelectServer(server) },
                            )
                        }
                        SelectablePillChip(
                            label = "+ ${stringResource(R.string.player_add_server_short)}",
                            selected = false,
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
                        SelectablePillChip(
                            label = dir.name,
                            selected = pickerState.currentLocalPath.trimEnd('/') == dir.path.trimEnd('/'),
                            onClick = { onEnterFolder(dir) },
                        )
                    }
                }
            }

            // Directory browser area
            val canBrowse = !pickerState.isRemote || pickerState.selectedServer != null
            if (canBrowse) {
                val displayPath = if (pickerState.isRemote) {
                    val srv = pickerState.selectedServer?.displayLabel.orEmpty()
                    if (pickerState.currentRemotePath.isBlank()) "$srv /" else "$srv / ${pickerState.currentRemotePath}"
                } else {
                    pickerState.currentLocalPath
                }
                val canGoUp = if (pickerState.isRemote) {
                    pickerState.currentRemotePath.isNotEmpty()
                } else {
                    pickerState.currentLocalPath.trimEnd('/') != rootPath.trimEnd('/') && java.io.File(pickerState.currentLocalPath).parent != null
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
                        IconButton(onClick = onNavigateUp, modifier = Modifier.size(30.dp)) {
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
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }

                // Child directory list
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 132.dp, max = 224.dp)
                        .clip(AppShapes.Md)
                        .background(currentSurfaceColor(SurfaceLevel.CARD)),
                ) {
                    when {
                        pickerState.isLoading -> {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(28.dp),
                                strokeWidth = 2.5.dp,
                            )
                        }
                        pickerState.error != null -> {
                            Column(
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
                        }
                        pickerState.folders.isEmpty() -> {
                            Text(
                                text = stringResource(R.string.player_picker_no_subfolders),
                                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.Center),
                            )
                        }
                        else -> {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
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

                // Folder category selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.player_folder_type),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                    MediaFolderKind.entries.forEach { kind ->
                        SelectablePillChip(
                            label = stringResource(kind.labelRes()),
                            selected = selectedKind == kind,
                            onClick = { selectedKind = kind },
                        )
                    }
                }

                // Confirm add & recursively scan current folder
                Button(
                    onClick = { onConfirmAdd(selectedKind) },
                    modifier = Modifier.fillMaxWidth(),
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
}
