package com.origami.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.MediaFolderKind
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.MediaLibraryFolderStore
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import java.io.File

@Composable
internal fun ScanProgressBanner(
    progress: PlayerScanProgress,
    onCancel: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    DashboardCard(
        padding = PaddingValues(horizontal = AppSpace.space16, vertical = AppSpace.space12),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.2.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (progress.isReadingTags) {
                        stringResource(R.string.player_reading_tags_title, progress.folderLabel.orEmpty())
                    } else {
                        stringResource(R.string.player_scanning_folder, progress.folderLabel.orEmpty())
                    },
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (progress.isReadingTags) {
                        stringResource(R.string.player_reading_tags_stats, progress.taggedCount, progress.tagTotalCount)
                    } else {
                        stringResource(R.string.player_scanning_stats, progress.scannedDirs, progress.discoveredMedia)
                    },
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.player_stop_scan))
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Shared Helper Composables
// ═══════════════════════════════════════════════════════════════════════════════

@Composable
internal fun MediaSourceChipRow(
    selectedKey: String,
    showLocalChip: Boolean,
    localLabel: String,
    folders: List<MediaLibraryFolder>,
    onSelectSource: (String) -> Unit,
    onAddFolder: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
    ) {
        SelectablePillChip(
            label = stringResource(R.string.player_source_all),
            selected = selectedKey == PlayerBrowseState.SOURCE_ALL,
            onClick = { onSelectSource(PlayerBrowseState.SOURCE_ALL) },
        )
        if (showLocalChip) {
            SelectablePillChip(
                label = localLabel,
                selected = selectedKey == PlayerBrowseState.SOURCE_LOCAL,
                onClick = { onSelectSource(PlayerBrowseState.SOURCE_LOCAL) },
            )
        }
        folders.forEach { folder ->
            val key = MediaLibraryFolderStore.normalizeKey(folder.path)
            val prefix = if (folder.isRemote) "${folder.protocol?.label ?: "NAS"} · " else ""
            SelectablePillChip(
                label = "$prefix${folder.label}",
                selected = selectedKey == key,
                onClick = { onSelectSource(key) },
            )
        }
        SelectablePillChip(
            label = "+ ${stringResource(R.string.player_add_folder_short)}",
            selected = false,
            onClick = onAddFolder,
        )
    }
}

@Composable
internal fun SelectablePillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val bg = if (selected) scheme.primary else currentSurfaceColor(SurfaceLevel.CARD)
    val fg = if (selected) scheme.onPrimary else scheme.onSurface
    Box(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(bg)
            .then(
                if (!selected) Modifier.border(AppSizes.hairline, scheme.outlineVariant.copy(alpha = 0.7f), AppShapes.Full)
                else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpace.space14, vertical = AppSpace.space7),
    ) {
        Text(
            text = label,
            style = AppText.FOOTNOTE.style(emphasized = selected, fontFamily = AppTheme.fontFamily),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
internal fun PickerSegmentChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val bg = if (selected) scheme.primaryContainer else Color.Transparent
    val fg = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant
    Row(
        modifier = modifier
            .clip(AppShapes.Full)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = AppSpace.space8),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(AppSpace.space6))
        Text(
            text = label,
            style = AppText.FOOTNOTE.style(emphasized = selected, fontFamily = AppTheme.fontFamily),
            color = fg,
        )
    }
}

@Composable
internal fun SubfolderItemRow(
    name: String,
    subtitle: String?,
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpace.space14, vertical = AppSpace.space10),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(AppShapes.Sm)
                .background(scheme.primaryContainer.copy(alpha = 0.65f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun PlayerSearchField(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(placeholder) },
        singleLine = true,
        shape = AppShapes.Full,
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_clear))
                }
            }
        } else null,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = currentSurfaceColor(SurfaceLevel.CARD),
            unfocusedContainerColor = currentSurfaceColor(SurfaceLevel.CARD),
            focusedBorderColor = scheme.primary,
            unfocusedBorderColor = scheme.outlineVariant.copy(alpha = 0.6f),
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun MediaSourceTag(label: String) {
    val scheme = AppTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(scheme.surfaceVariant.copy(alpha = 0.7f))
            .padding(horizontal = AppSpace.space8, vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
        )
    }
}

internal fun MediaFolderKind.labelRes(): Int = when (this) {
    MediaFolderKind.BOTH -> R.string.player_kind_both
    MediaFolderKind.VIDEO -> R.string.player_kind_video
    MediaFolderKind.MUSIC -> R.string.player_kind_music
}

internal fun parentFolderDisplayName(item: FileItem): String? = if (item.isRemoteSmb) {
    item.smbRelativePath.orEmpty().substringBeforeLast('/', "").substringAfterLast('/').takeIf { it.isNotBlank() }
} else {
    File(item.path).parentFile?.name?.takeIf { it.isNotBlank() }
}

internal fun buildMediaItemMeta(item: FileItem): String = buildList {
    val ext = item.extension.uppercase()
    if (ext.isNotBlank()) add(ext)
    if (item.sizeBytes > 0L) add(FileFormatters.formatBytes(item.sizeBytes))
    item.remoteProtocol?.let { add(it.label) }
}.joinToString(" · ")

internal fun buildMediaItemMetaWithFolder(item: FileItem): String = buildList {
    parentFolderDisplayName(item)?.let { add(it) }
    val ext = item.extension.uppercase()
    if (ext.isNotBlank()) add(ext)
    if (item.sizeBytes > 0L) add(FileFormatters.formatBytes(item.sizeBytes))
    item.remoteProtocol?.let { add(it.label) }
}.joinToString(" · ")

internal fun buildMusicTrackSubtitle(item: FileItem): String {
    val artist = item.mediaArtist?.takeIf { it.isNotBlank() }
    val album = item.mediaAlbum?.takeIf { it.isNotBlank() }
    if (artist != null || album != null) {
        return buildList {
            artist?.let { add(it) }
            album?.let { add(it) }
            val ext = item.extension.uppercase()
            if (ext.isNotBlank()) add(ext)
        }.joinToString(" · ")
    }
    return buildMediaItemMetaWithFolder(item)
}
