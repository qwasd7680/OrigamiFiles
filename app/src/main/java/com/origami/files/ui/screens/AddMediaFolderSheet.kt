package com.origami.files.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.*
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddMediaFolderSheet(
    pickerState: FolderPickerState, rootPath: String, savedFolders: List<MediaLibraryFolder>,
    folderCounts: Map<String, Pair<Int, Int>>, offlineServerIds: Set<String> = emptySet(),
    remoteServers: List<SmbConnectionConfig>, onSwitchMode: (Boolean) -> Unit,
    onSelectServer: (SmbConnectionConfig) -> Unit, onAddRemoteServer: () -> Unit,
    onEnterFolder: (FileItem) -> Unit, onNavigateUp: () -> Unit, onRetry: () -> Unit,
    onConfirmAdd: (MediaFolderKind) -> Unit, onScanFolder: (MediaLibraryFolder) -> Unit,
    onCycleFolderKind: (MediaLibraryFolder) -> Unit, onRemoveFolder: (String) -> Unit, onDismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    var selectedKind by remember(pickerState.defaultKind, pickerState.isOpen) { mutableStateOf(pickerState.defaultKind) }
    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = AppSpace.space16).padding(bottom = AppSpace.space20), verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
            Text(stringResource(R.string.player_manage_folders), style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
            if (savedFolders.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(AppShapes.Md).background(currentSurfaceColor(SurfaceLevel.CARD)).padding(vertical = AppSpace.space6)) {
                Text(stringResource(R.string.player_added_folders_count, savedFolders.size), style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = AppSpace.space14, vertical = AppSpace.space4))
                savedFolders.forEachIndexed { idx, folder ->
                    if (idx > 0) HorizontalDivider(Modifier.padding(horizontal = AppSpace.space14), thickness = AppSizes.hairline, color = scheme.outlineVariant.copy(alpha = 0.5f))
                    val counts = folderCounts[MediaLibraryFolderStore.normalizeKey(folder.path)]
                    val isOffline = folder.isRemote && folder.connectionId in offlineServerIds
                    val tint = when { isOffline -> AppTheme.status.warning; folder.isRemote -> AppAccents.blue; else -> AppAccents.teal }
                    Row(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space14, vertical = AppSpace.space8), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        Icon(if (folder.isRemote) Icons.Rounded.Cloud else Icons.Rounded.Folder, null, tint = tint, modifier = Modifier.size(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(folder.label, style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (isOffline) Text(stringResource(R.string.player_folder_offline), style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily), color = AppTheme.status.warning)
                            else if (counts != null && (counts.first > 0 || counts.second > 0)) Text(stringResource(R.string.player_home_subtitle, counts.first, counts.second), style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                        }
                        TagBadge(stringResource(folder.kind.labelRes()), containerColor = scheme.primaryContainer.copy(alpha = 0.6f), contentColor = scheme.primary, modifier = Modifier.clickable { onCycleFolderKind(folder) })
                        IconButton({ onScanFolder(folder) }, Modifier.size(28.dp)) { Icon(Icons.Rounded.Refresh, stringResource(R.string.player_scan_now), tint = scheme.primary, modifier = Modifier.size(17.dp)) }
                        IconButton({ onRemoveFolder(folder.path) }, Modifier.size(28.dp)) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.common_delete), tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().clip(AppShapes.Full).background(currentSurfaceColor(SurfaceLevel.CARD)).padding(AppSpace.space4), horizontalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
                PickerSegmentChip(stringResource(R.string.player_picker_remote), Icons.Rounded.Cloud, pickerState.isRemote, { onSwitchMode(true) }, Modifier.weight(1f))
                PickerSegmentChip(stringResource(R.string.player_picker_local), Icons.Rounded.PhoneAndroid, !pickerState.isRemote, { onSwitchMode(false) }, Modifier.weight(1f))
            }
            if (pickerState.isRemote) {
                if (remoteServers.isEmpty()) DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                        Icon(Icons.Rounded.Dns, null, tint = scheme.primary, modifier = Modifier.size(30.dp))
                        Text(stringResource(R.string.player_no_remote_servers), style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                        Button(onAddRemoteServer, shape = AppShapes.Full) { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppSpace.space6)); Text(stringResource(R.string.remote_title_add)) }
                    }
                } else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    remoteServers.forEach { srv -> PillChip("${srv.protocol.label} · ${srv.displayLabel}", pickerState.selectedServer?.id == srv.id, { onSelectServer(srv) }) }
                    PillChip("+ ${stringResource(R.string.player_add_server_short)}", false, onAddRemoteServer)
                }
            } else if (pickerState.quickLocalFolders.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                pickerState.quickLocalFolders.forEach { dir -> PillChip(dir.name, pickerState.currentLocalPath.trimEnd('/') == dir.path.trimEnd('/'), { onEnterFolder(dir) }) }
            }
            if (!pickerState.isRemote || pickerState.selectedServer != null) {
                val displayPath = if (pickerState.isRemote) {
                    val srv = pickerState.selectedServer?.displayLabel.orEmpty()
                    if (pickerState.currentRemotePath.isBlank()) "$srv /" else "$srv / ${pickerState.currentRemotePath}"
                } else pickerState.currentLocalPath
                val canGoUp = if (pickerState.isRemote) pickerState.currentRemotePath.isNotEmpty()
                else pickerState.currentLocalPath.trimEnd('/') != rootPath.trimEnd('/') && File(pickerState.currentLocalPath).parent != null
                Row(Modifier.fillMaxWidth().clip(AppShapes.Md).background(currentSurfaceColor(SurfaceLevel.CARD)).padding(horizontal = AppSpace.space10, vertical = AppSpace.space8), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    if (canGoUp) IconButton(onNavigateUp, Modifier.size(30.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back), tint = scheme.primary, modifier = Modifier.size(18.dp)) }
                    else Icon(if (pickerState.isRemote) Icons.Rounded.Cloud else Icons.Rounded.FolderOpen, null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                    Text(displayPath, style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
                Box(Modifier.fillMaxWidth().heightIn(min = 132.dp, max = 224.dp).clip(AppShapes.Md).background(currentSurfaceColor(SurfaceLevel.CARD))) {
                    when {
                        pickerState.isLoading -> ContainedLoadingIndicator(Modifier.align(Alignment.Center))
                        pickerState.error != null -> Column(Modifier.align(Alignment.Center).padding(AppSpace.space16), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                            Text(pickerState.error, style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            TextButton(onRetry) { Text(stringResource(R.string.common_retry)) }
                        }
                        pickerState.folders.isEmpty() -> Text(stringResource(R.string.player_picker_no_subfolders), style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, modifier = Modifier.align(Alignment.Center))
                        else -> LazyColumn(Modifier.fillMaxSize()) { items(pickerState.folders, key = { "pk_${it.path}" }) { dir -> SubfolderItemRow(dir.name, null) { onEnterFolder(dir) } } }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.player_folder_type), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                    MediaFolderKind.entries.forEach { kind -> PillChip(stringResource(kind.labelRes()), selectedKind == kind, { selectedKind = kind }) }
                }
                Button({ onConfirmAdd(selectedKind) }, Modifier.fillMaxWidth(), shape = AppShapes.Full, contentPadding = PaddingValues(vertical = AppSpace.space12)) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppSpace.space6))
                    Text(stringResource(R.string.player_add_and_scan_folder), style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily))
                }
            }
        }
    }
}
