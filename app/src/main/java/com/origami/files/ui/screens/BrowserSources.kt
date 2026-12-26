package com.origami.files.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.origami.files.R
import com.origami.files.data.PinnedFolder
import com.origami.files.data.PinnedFolderStore
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.StorageScanPruner
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ElevatedSurfaceTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import java.io.File

@Composable
internal fun SourceSwitcherBar(
    state: BrowserState,
    rootPath: String,
    rootModeEnabled: Boolean,
    smbConnections: List<SmbConnectionConfig>,
    pinnedFolders: List<PinnedFolder>,
    onOpenLocal: () -> Unit,
    onOpenRoot: () -> Unit,
    onOpenPinned: (PinnedFolder) -> Unit,
    onManagePinned: () -> Unit,
    onOpenSmb: (SmbConnectionConfig) -> Unit,
    onEditSmb: (SmbConnectionConfig) -> Unit,
    onAddSmb: () -> Unit,
) {
    val spacing = AppTheme.spacing
    val currentNorm = StorageScanPruner.normalizePath(state.currentPath)
    val activePinned = pinnedFolders.firstOrNull { p ->
        if (p.isRemote) {
            state.activeSmbConfig?.id == p.connectionId &&
                SmbPathUtils.normalize(state.smbPath) == SmbPathUtils.normalize(p.remotePath.orEmpty())
        } else {
            !state.inSmbMode && !state.inZipMode && currentNorm == StorageScanPruner.normalizePath(p.path)
        }
    }
    val localSelected = activePinned == null && !state.inSmbMode && !state.isRootBrowsing && !state.inZipMode
    val rootSelected = activePinned == null && !state.inSmbMode && state.isRootBrowsing

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = AppSpace.space2, bottom = AppSpace.space4),
        contentPadding = PaddingValues(horizontal = spacing.listInsets.margin),
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "src_local") {
            SourceChip(
                icon = Icons.Rounded.Storage,
                label = stringResource(R.string.common_internal_storage),
                selected = localSelected,
                onClick = onOpenLocal,
            )
        }
        if (rootModeEnabled) {
            item(key = "src_root") {
                SourceChip(
                    icon = Icons.Rounded.AdminPanelSettings,
                    label = "ROOT /",
                    selected = rootSelected,
                    tintOverride = if (rootSelected) AppTheme.status.warning else null,
                    onClick = onOpenRoot,
                )
            }
        }
        items(pinnedFolders.size, key = { idx -> "pin_${pinnedFolders[idx].path}" }) { idx ->
            val pinned = pinnedFolders[idx]
            SourceChip(
                icon = if (pinned.isRemote) Icons.Rounded.Dns else Icons.Rounded.Folder,
                label = pinned.label,
                selected = activePinned?.path == pinned.path,
                onClick = { onOpenPinned(pinned) },
                onLongClick = onManagePinned,
            )
        }
        items(smbConnections.size, key = { idx -> "smb_${smbConnections[idx].id}" }) { idx ->
            val cfg = smbConnections[idx]
            SourceChip(
                icon = Icons.Rounded.Dns,
                label = cfg.displayLabel,
                selected = activePinned == null && state.activeSmbConfig?.id == cfg.id,
                onClick = { onOpenSmb(cfg) },
                onLongClick = { onEditSmb(cfg) },
            )
        }
        item(key = "src_manage") {
            SourceChip(
                icon = Icons.Rounded.Tune,
                label = stringResource(R.string.browser_quick_bar),
                selected = false,
                onClick = onManagePinned,
            )
        }
        item(key = "src_add_smb") {
            SourceChip(
                icon = Icons.Rounded.Add,
                label = stringResource(R.string.browser_remote_tab),
                selected = false,
                onClick = onAddSmb,
            )
        }
    }
}

@Composable
internal fun ManagePinnedFoldersSheet(
    rootPath: String,
    pinnedFolders: List<PinnedFolder>,
    currentCandidate: PinnedFolder?,
    onAdd: (PinnedFolder) -> Unit,
    onRemove: (String) -> Unit,
    onMove: (Int, Int) -> Unit,
    onAddSmb: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val normRoot = rootPath.trimEnd('/')
    val presets = remember(normRoot) {
        listOf(
            PinnedFolder("$normRoot/Download", "Download"),
            PinnedFolder("$normRoot/Download/Origami Files", "Origami Files"),
            PinnedFolder("$normRoot/Documents", "Documents"),
            PinnedFolder("$normRoot/DCIM", "DCIM"),
            PinnedFolder("$normRoot/Pictures", "Pictures"),
            PinnedFolder("$normRoot/Music", "Music"),
            PinnedFolder("$normRoot/Movies", "Movies"),
        ).filter { File(it.path).exists() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = AppShapes.SheetTop,
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        ElevatedSurfaceTheme {
            val scheme = AppTheme.colorScheme
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = AppSpace.space24),
            ) {
                item {
                    Text(
                        text = stringResource(R.string.browser_pin_sheet_title),
                        style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        modifier = Modifier.padding(horizontal = AppSpace.space20, vertical = AppSpace.space10),
                    )
                    Text(
                        text = stringResource(R.string.browser_pin_sheet_desc),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = AppSpace.space20, vertical = AppSpace.space4),
                    )
                }

                if (currentCandidate != null) {
                    val already = PinnedFolderStore.isPinned(pinnedFolders, currentCandidate.path)
                    item {
                        ListSectionHeader(title = stringResource(R.string.browser_pin_current_dir), topPadding = AppSpace.space14)
                        GroupedListSection {
                            PrismListRow(
                                title = currentCandidate.label,
                                subtitle = currentCandidate.path,
                                leadingIcon = Icons.Rounded.PushPin,
                                leadingPlateColor = if (already) scheme.outline else scheme.primary,
                                value = stringResource(if (already) R.string.browser_pin_already else R.string.common_add),
                                onClick = {
                                    if (already) onRemove(currentCandidate.path) else onAdd(currentCandidate)
                                },
                            )
                        }
                    }
                }

                item {
                    ListSectionHeader(title = stringResource(R.string.browser_pin_list_title, pinnedFolders.size), topPadding = AppSpace.space18)
                }
                if (pinnedFolders.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.browser_pin_empty),
                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = AppSpace.space20, vertical = AppSpace.space8),
                        )
                    }
                } else {
                    item {
                        GroupedListSection {
                            pinnedFolders.forEachIndexed { idx, folder ->
                                if (idx > 0) ListRowDivider(hasLeadingIcon = true)
                                PrismListRow(
                                    title = folder.label,
                                    subtitle = folder.path,
                                    leadingIcon = if (folder.isRemote) Icons.Rounded.Dns else Icons.Rounded.Folder,
                                    leadingPlateColor = scheme.primary,
                                    trailing = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                enabled = idx > 0,
                                                onClick = { onMove(idx, -1) },
                                                modifier = Modifier.size(AppSpace.space32),
                                            ) {
                                                Icon(
                                                    Icons.Rounded.ArrowUpward,
                                                    contentDescription = stringResource(R.string.common_move_up),
                                                    modifier = Modifier.size(AppSpace.space18),
                                                    tint = if (idx > 0) scheme.onSurface else scheme.outline.copy(alpha = 0.4f),
                                                )
                                            }
                                            IconButton(
                                                enabled = idx < pinnedFolders.lastIndex,
                                                onClick = { onMove(idx, 1) },
                                                modifier = Modifier.size(AppSpace.space32),
                                            ) {
                                                Icon(
                                                    Icons.Rounded.ArrowDownward,
                                                    contentDescription = stringResource(R.string.common_move_down),
                                                    modifier = Modifier.size(AppSpace.space18),
                                                    tint = if (idx < pinnedFolders.lastIndex) scheme.onSurface else scheme.outline.copy(alpha = 0.4f),
                                                )
                                            }
                                            IconButton(
                                                onClick = { onRemove(folder.path) },
                                                modifier = Modifier.size(AppSpace.space32),
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Close,
                                                    contentDescription = stringResource(R.string.common_remove),
                                                    modifier = Modifier.size(AppSpace.space18),
                                                    tint = AppTheme.status.destructive,
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                if (presets.isNotEmpty()) {
                    item {
                        ListSectionHeader(title = stringResource(R.string.browser_pin_common_title), topPadding = AppSpace.space18)
                        GroupedListSection {
                            presets.forEachIndexed { idx, preset ->
                                if (idx > 0) ListRowDivider(hasLeadingIcon = true)
                                val pinned = PinnedFolderStore.isPinned(pinnedFolders, preset.path)
                                PrismListRow(
                                    title = preset.label,
                                    subtitle = preset.path,
                                    leadingIcon = Icons.Rounded.Folder,
                                    value = stringResource(if (pinned) R.string.common_added else R.string.common_add),
                                    trailing = if (pinned) {
                                        {
                                            Icon(
                                                Icons.Rounded.Check,
                                                contentDescription = stringResource(R.string.common_added),
                                                tint = scheme.primary,
                                            )
                                        }
                                    } else null,
                                    onClick = {
                                        if (pinned) onRemove(preset.path) else onAdd(preset)
                                    },
                                )
                            }
                        }
                    }
                }

                item {
                    Spacer(Modifier.height(AppSpace.space12))
                    GroupedListSection {
                        PrismListRow(
                            title = stringResource(R.string.browser_add_remote_server),
                            leadingIcon = Icons.Rounded.Dns,
                            showChevron = true,
                            onClick = onAddSmb,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceChip(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    tintOverride: Color? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = AppSprings.cardPress(),
        label = "sourceChipScale",
    )
    val bg by animateColorAsState(
        targetValue = when {
            selected && tintOverride != null -> tintOverride.copy(alpha = 0.2f)
            selected -> scheme.primary
            else -> currentSurfaceColor(SurfaceLevel.CARD)
        },
        animationSpec = tween(AppDurations.SHORT_MS),
        label = "sourceChipBg",
    )
    val fg by animateColorAsState(
        targetValue = when {
            selected && tintOverride != null -> tintOverride
            selected -> scheme.onPrimary
            else -> scheme.onSurface
        },
        animationSpec = tween(AppDurations.SHORT_MS),
        label = "sourceChipFg",
    )
    Row(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(AppShapes.Full)
            .background(bg)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space6),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space5),
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(AppSpace.space14))
        Text(
            text = label,
            style = AppText.CAPTION1.style(emphasized = selected, fontFamily = AppTheme.fontFamily),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
internal fun BreadcrumbBar(
    state: BrowserState,
    rootPath: String,
    rootModeEnabled: Boolean,
    smbConnections: List<SmbConnectionConfig>,
    pinnedFolders: List<PinnedFolder>,
    onOpenLocal: () -> Unit,
    onOpenRoot: () -> Unit,
    onOpenPinned: (PinnedFolder) -> Unit,
    onManagePinned: () -> Unit,
    onOpenDirectory: (String) -> Unit,
    onOpenZipEntry: (String, String) -> Unit,
    onOpenSmb: (SmbConnectionConfig, String) -> Unit,
    onEditSmb: (SmbConnectionConfig) -> Unit,
    onAddSmb: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val spacing = AppTheme.spacing
    val rowState = rememberLazyListState()
    var showSourceMenu by remember { mutableStateOf(false) }
    data class Crumb(val label: String, val onClick: () -> Unit)

    val sourceIcon: ImageVector = when {
        state.activeSmbConfig != null -> Icons.Rounded.Dns
        state.isRootBrowsing && !state.currentPath.startsWith(rootPath) -> Icons.Rounded.AdminPanelSettings
        else -> Icons.Rounded.Storage
    }

    val crumbs = buildList {
        if (state.activeSmbConfig != null) {
            val cfg = state.activeSmbConfig
            val rootLabel = if (cfg.shareName.isNotBlank()) "${cfg.displayLabel}/${cfg.shareName}" else cfg.displayLabel
            add(Crumb(rootLabel) { onOpenSmb(cfg, "") })
            SmbPathUtils.segments(state.smbPath).forEach { (part, rel) ->
                add(Crumb(part) { onOpenSmb(cfg, rel) })
            }
        } else if (state.activeZipPath != null) {
            val zipFile = File(state.activeZipPath)
            add(Crumb(zipFile.name) { onOpenZipEntry(state.activeZipPath, "") })
            val parts = state.zipInnerPrefix.trimEnd('/').split('/').filter { it.isNotEmpty() }
            var acc = ""
            parts.forEach { part ->
                acc = "$acc$part/"
                val target = acc
                add(Crumb(part) { onOpenZipEntry(state.activeZipPath, target) })
            }
        } else if (state.isRootBrowsing && !state.currentPath.startsWith(rootPath)) {
            add(Crumb("/") { onOpenDirectory("/") })
            val parts = state.currentPath.trim('/').split('/').filter { it.isNotEmpty() }
            var acc = ""
            parts.forEach { part ->
                acc = "$acc/$part"
                val target = acc
                add(Crumb(part) { onOpenDirectory(target) })
            }
        } else {
            add(Crumb(stringResource(R.string.common_internal_storage)) { onOpenDirectory(rootPath) })
            val rel = if (state.currentPath.startsWith(rootPath)) {
                state.currentPath.removePrefix(rootPath).trimStart('/')
            } else {
                state.currentPath.trimStart('/')
            }
            if (rel.isNotEmpty()) {
                val base = if (state.currentPath.startsWith(rootPath)) rootPath else ""
                var acc = base
                rel.split('/').filter { it.isNotEmpty() }.forEach { part ->
                    acc = "$acc/$part"
                    val target = acc
                    add(Crumb(part) { onOpenDirectory(target) })
                }
            }
        }
    }

    LaunchedEffect(crumbs.size) {
        if (crumbs.isNotEmpty()) {
            rowState.animateScrollToItem(crumbs.lastIndex)
        }
    }

    LazyRow(
        state = rowState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = spacing.listInsets.margin),
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(crumbs) { idx, crumb ->
            val isFirst = idx == 0
            val isLast = idx == crumbs.lastIndex
            val bg = if (isLast) scheme.secondaryContainer else currentSurfaceColor(SurfaceLevel.INSET)
            val fg = if (isLast) scheme.onSecondaryContainer else scheme.onSurfaceVariant

            if (isFirst) {
                Box {
                    Row(
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .background(bg)
                            .clickable { showSourceMenu = true }
                            .padding(start = AppSpace.space10, end = AppSpace.space6, top = AppSpace.space6, bottom = AppSpace.space6),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                    ) {
                        Icon(
                            imageVector = sourceIcon,
                            contentDescription = stringResource(R.string.browser_switch_source_cd),
                            tint = fg,
                            modifier = Modifier.size(AppSpace.space14),
                        )
                        Text(
                            text = crumb.label,
                            style = AppText.CAPTION1.style(
                                emphasized = isLast,
                                fontFamily = AppTheme.fontFamily,
                            ),
                            color = fg,
                            maxLines = 1,
                        )
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = null,
                            tint = fg,
                            modifier = Modifier.size(AppSpace.space16),
                        )
                    }
                    DropdownMenu(
                        expanded = showSourceMenu,
                        onDismissRequest = { showSourceMenu = false },
                        shape = AppShapes.Xl,
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.common_internal_storage)) },
                            leadingIcon = { Icon(Icons.Rounded.Storage, null) },
                            onClick = {
                                showSourceMenu = false
                                onOpenLocal()
                            },
                        )
                        if (rootModeEnabled) {
                            DropdownMenuItem(
                                text = { Text("ROOT /") },
                                leadingIcon = { Icon(Icons.Rounded.AdminPanelSettings, null) },
                                onClick = {
                                    showSourceMenu = false
                                    onOpenRoot()
                                },
                            )
                        }
                        if (pinnedFolders.isNotEmpty()) {
                            HorizontalDivider(thickness = AppSizes.hairline, color = scheme.outlineVariant)
                            pinnedFolders.forEach { pinned ->
                                DropdownMenuItem(
                                    text = { Text(pinned.label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                                    leadingIcon = {
                                        Icon(if (pinned.isRemote) Icons.Rounded.Dns else Icons.Rounded.Folder, null)
                                    },
                                    onClick = {
                                        showSourceMenu = false
                                        onOpenPinned(pinned)
                                    },
                                )
                            }
                        }
                        if (smbConnections.isNotEmpty()) {
                            HorizontalDivider(thickness = AppSizes.hairline, color = scheme.outlineVariant)
                            smbConnections.forEach { cfg ->
                                DropdownMenuItem(
                                    text = { Text(cfg.displayLabel, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                                    leadingIcon = { Icon(Icons.Rounded.Dns, null) },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = {
                                                showSourceMenu = false
                                                onEditSmb(cfg)
                                            },
                                            modifier = Modifier.size(AppSpace.space32),
                                        ) {
                                            Icon(
                                                Icons.Rounded.Edit,
                                                contentDescription = stringResource(R.string.common_edit),
                                                modifier = Modifier.size(AppSpace.space16),
                                            )
                                        }
                                    },
                                    onClick = {
                                        showSourceMenu = false
                                        onOpenSmb(cfg, "")
                                    },
                                )
                            }
                        }
                        HorizontalDivider(thickness = AppSizes.hairline, color = scheme.outlineVariant)
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.browser_quick_bar)) },
                            leadingIcon = { Icon(Icons.Rounded.Tune, null) },
                            onClick = {
                                showSourceMenu = false
                                onManagePinned()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.browser_add_remote_server)) },
                            leadingIcon = { Icon(Icons.Rounded.Add, null) },
                            onClick = {
                                showSourceMenu = false
                                onAddSmb()
                            },
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .clip(AppShapes.Full)
                        .background(bg)
                        .clickable(enabled = !isLast, onClick = crumb.onClick)
                        .padding(horizontal = AppSpace.space12, vertical = AppSpace.space6),
                ) {
                    Text(
                        text = crumb.label,
                        style = AppText.CAPTION1.style(
                            emphasized = isLast,
                            fontFamily = AppTheme.fontFamily,
                        ),
                        color = fg,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
