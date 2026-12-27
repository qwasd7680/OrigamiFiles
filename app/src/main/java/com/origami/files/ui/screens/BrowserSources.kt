package com.origami.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.data.PinnedFolder
import com.origami.files.data.PinnedFolderStore
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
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
    val normRoot = rootPath.trimEnd('/')
    val presets = remember(normRoot) {
        listOf("Download", "Download/Origami Files", "Documents", "DCIM", "Pictures", "Music", "Movies")
            .map { PinnedFolder(path = "$normRoot/$it", label = it.substringAfterLast('/')) }
            .filter { File(it.path).exists() }
    }

    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        val scheme = AppTheme.colorScheme
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = AppSpace.space24),
        ) {
            item(key = "pin_header") {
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
            currentCandidate?.let { cand ->
                val already = PinnedFolderStore.isPinned(pinnedFolders, cand.path)
                item(key = "pin_current") {
                    ListSectionHeader(
                        title = stringResource(R.string.browser_pin_current_dir),
                        topPadding = AppSpace.space14,
                    )
                    GroupedListSection {
                        PrismListRow(
                            title = cand.label,
                            subtitle = cand.path,
                            leadingIcon = Icons.Rounded.PushPin,
                            leadingPlateColor = if (already) scheme.outline else scheme.primary,
                            value = stringResource(if (already) R.string.browser_pin_already else R.string.common_add),
                            onClick = { if (already) onRemove(cand.path) else onAdd(cand) },
                        )
                    }
                }
            }
            item(key = "pin_list_hdr") {
                ListSectionHeader(
                    title = stringResource(R.string.browser_pin_list_title, pinnedFolders.size),
                    topPadding = AppSpace.space18,
                )
            }
            if (pinnedFolders.isEmpty()) {
                item(key = "pin_empty") {
                    Text(
                        text = stringResource(R.string.browser_pin_empty),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = AppSpace.space20, vertical = AppSpace.space8),
                    )
                }
            } else {
                item(key = "pin_list") {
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
                                            onClick = { onMove(idx, -1) },
                                            enabled = idx > 0,
                                            modifier = Modifier.size(AppSpace.space32),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowUpward,
                                                contentDescription = stringResource(R.string.common_move_up),
                                                modifier = Modifier.size(AppSpace.space18),
                                                tint = if (idx > 0) {
                                                    scheme.onSurface
                                                } else {
                                                    scheme.outline.copy(alpha = 0.4f)
                                                },
                                            )
                                        }
                                        IconButton(
                                            onClick = { onMove(idx, 1) },
                                            enabled = idx < pinnedFolders.lastIndex,
                                            modifier = Modifier.size(AppSpace.space32),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowDownward,
                                                contentDescription = stringResource(R.string.common_move_down),
                                                modifier = Modifier.size(AppSpace.space18),
                                                tint = if (idx < pinnedFolders.lastIndex) {
                                                    scheme.onSurface
                                                } else {
                                                    scheme.outline.copy(alpha = 0.4f)
                                                },
                                            )
                                        }
                                        IconButton(
                                            onClick = { onRemove(folder.path) },
                                            modifier = Modifier.size(AppSpace.space32),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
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
                item(key = "pin_presets") {
                    ListSectionHeader(
                        title = stringResource(R.string.browser_pin_common_title),
                        topPadding = AppSpace.space18,
                    )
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
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = stringResource(R.string.common_added),
                                            tint = scheme.primary,
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = { if (pinned) onRemove(preset.path) else onAdd(preset) },
                            )
                        }
                    }
                }
            }
            item(key = "pin_add_smb") {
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
    val rowState = rememberLazyListState()
    var showSourceMenu by remember { mutableStateOf(false) }
    data class Crumb(val key: String, val label: String, val onClick: () -> Unit)

    val sourceIcon: ImageVector = when {
        state.activeSmbConfig != null -> Icons.Rounded.Dns
        state.isRootBrowsing && !state.currentPath.startsWith(rootPath) -> Icons.Rounded.AdminPanelSettings
        else -> Icons.Rounded.Storage
    }
    val internalLabel = stringResource(R.string.common_internal_storage)
    val crumbs = buildList {
        when {
            state.activeSmbConfig != null -> {
                val cfg = state.activeSmbConfig
                val rootLabel = if (cfg.shareName.isNotBlank()) {
                    "${cfg.displayLabel}/${cfg.shareName}"
                } else {
                    cfg.displayLabel
                }
                add(Crumb(key = "smb:${cfg.id}:", label = rootLabel) { onOpenSmb(cfg, "") })
                SmbPathUtils.segments(state.smbPath).forEach { (part, rel) ->
                    add(Crumb(key = "smb:${cfg.id}:$rel", label = part) { onOpenSmb(cfg, rel) })
                }
            }
            state.activeZipPath != null -> {
                val zp = state.activeZipPath
                add(Crumb(key = "zip:$zp:", label = File(zp).name) { onOpenZipEntry(zp, "") })
                var acc = ""
                state.zipInnerPrefix.trimEnd('/').split('/').filter(String::isNotEmpty).forEach { part ->
                    acc = "$acc$part/"
                    val target = acc
                    add(Crumb(key = "zip:$zp:$target", label = part) { onOpenZipEntry(zp, target) })
                }
            }
            state.isRootBrowsing && !state.currentPath.startsWith(rootPath) -> {
                add(Crumb(key = "root:/", label = "/") { onOpenDirectory("/") })
                var acc = ""
                state.currentPath.trim('/').split('/').filter(String::isNotEmpty).forEach { part ->
                    acc = "$acc/$part"
                    val target = acc
                    add(Crumb(key = "root:$target", label = part) { onOpenDirectory(target) })
                }
            }
            else -> {
                add(Crumb(key = "local:$rootPath", label = internalLabel) { onOpenDirectory(rootPath) })
                val rel = if (state.currentPath.startsWith(rootPath)) {
                    state.currentPath.removePrefix(rootPath).trimStart('/')
                } else {
                    state.currentPath.trimStart('/')
                }
                var acc = if (state.currentPath.startsWith(rootPath)) rootPath else ""
                rel.split('/').filter(String::isNotEmpty).forEach { part ->
                    acc = "$acc/$part"
                    val target = acc
                    add(Crumb(key = "local:$target", label = part) { onOpenDirectory(target) })
                }
            }
        }
    }

    LaunchedEffect(crumbs.size) {
        if (crumbs.isNotEmpty()) rowState.animateScrollToItem(crumbs.lastIndex)
    }

    LazyRow(
        state = rowState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = AppTheme.spacing.listInsets.margin),
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        itemsIndexed(crumbs, key = { idx, crumb -> "$idx:${crumb.key}" }) { idx, crumb ->
            val isLast = idx == crumbs.lastIndex
            val bg = if (isLast) scheme.secondaryContainer else currentSurfaceColor(SurfaceLevel.INSET)
            val fg = if (isLast) scheme.onSecondaryContainer else scheme.onSurfaceVariant
            if (idx == 0) {
                Box {
                    Row(
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .background(bg)
                            .clickable { showSourceMenu = true }
                            .padding(
                                start = AppSpace.space10,
                                end = AppSpace.space6,
                                top = AppSpace.space6,
                                bottom = AppSpace.space6,
                            ),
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
                            style = AppText.CAPTION1.style(emphasized = isLast, fontFamily = AppTheme.fontFamily),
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
                            text = { Text(internalLabel) },
                            onClick = {
                                showSourceMenu = false
                                onOpenLocal()
                            },
                            leadingIcon = { Icon(Icons.Rounded.Storage, contentDescription = null) },
                        )
                        if (rootModeEnabled) {
                            DropdownMenuItem(
                                text = { Text("ROOT /") },
                                onClick = {
                                    showSourceMenu = false
                                    onOpenRoot()
                                },
                                leadingIcon = { Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null) },
                            )
                        }
                        if (pinnedFolders.isNotEmpty()) {
                            HorizontalDivider(thickness = AppSizes.hairline, color = scheme.outlineVariant)
                            pinnedFolders.forEach { pinned ->
                                DropdownMenuItem(
                                    text = { Text(pinned.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = {
                                        showSourceMenu = false
                                        onOpenPinned(pinned)
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (pinned.isRemote) {
                                                Icons.Rounded.Dns
                                            } else {
                                                Icons.Rounded.Folder
                                            },
                                            contentDescription = null,
                                        )
                                    },
                                )
                            }
                        }
                        if (smbConnections.isNotEmpty()) {
                            HorizontalDivider(thickness = AppSizes.hairline, color = scheme.outlineVariant)
                            smbConnections.forEach { cfg ->
                                DropdownMenuItem(
                                    text = { Text(cfg.displayLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = {
                                        showSourceMenu = false
                                        onOpenSmb(cfg, "")
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.Dns, contentDescription = null) },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = {
                                                showSourceMenu = false
                                                onEditSmb(cfg)
                                            },
                                            modifier = Modifier.size(AppSpace.space32),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Edit,
                                                contentDescription = stringResource(R.string.common_edit),
                                                modifier = Modifier.size(AppSpace.space16),
                                            )
                                        }
                                    },
                                )
                            }
                        }
                        HorizontalDivider(thickness = AppSizes.hairline, color = scheme.outlineVariant)
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.browser_quick_bar)) },
                            onClick = {
                                showSourceMenu = false
                                onManagePinned()
                            },
                            leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.browser_add_remote_server)) },
                            onClick = {
                                showSourceMenu = false
                                onAddSmb()
                            },
                            leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) },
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
                        style = AppText.CAPTION1.style(emphasized = isLast, fontFamily = AppTheme.fontFamily),
                        color = fg,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
