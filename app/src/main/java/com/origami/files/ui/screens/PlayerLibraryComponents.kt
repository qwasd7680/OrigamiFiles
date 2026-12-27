package com.origami.files.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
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
import com.origami.files.data.*
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*
import java.io.File

@Composable
internal fun ScanProgressBanner(progress: PlayerScanProgress, onCancel: () -> Unit) = AsyncProgressBanner(
    title = stringResource(if (progress.isReadingTags) R.string.player_reading_tags_title else R.string.player_scanning_folder, progress.folderLabel.orEmpty()),
    subtitle = if (progress.isReadingTags) stringResource(R.string.player_reading_tags_stats, progress.taggedCount, progress.tagTotalCount)
    else stringResource(R.string.player_scanning_stats, progress.scannedDirs, progress.discoveredMedia),
    onStop = onCancel,
)

@Composable
internal fun MediaSourceChipRow(
    selectedKey: String,
    showLocalChip: Boolean,
    localLabel: String,
    folders: List<MediaLibraryFolder>,
    onSelectSource: (String) -> Unit,
    onAddFolder: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
        PillChip(stringResource(R.string.player_source_all), selectedKey == PlayerBrowseState.SOURCE_ALL, { onSelectSource(PlayerBrowseState.SOURCE_ALL) })
        if (showLocalChip) PillChip(localLabel, selectedKey == PlayerBrowseState.SOURCE_LOCAL, { onSelectSource(PlayerBrowseState.SOURCE_LOCAL) })
        folders.forEach { folder ->
            val key = MediaLibraryFolderStore.normalizeKey(folder.path)
            val prefix = if (folder.isRemote) "${folder.protocol?.label ?: "NAS"} · " else ""
            PillChip("$prefix${folder.label}", selectedKey == key, { onSelectSource(key) })
        }
        PillChip("+ ${stringResource(R.string.player_add_folder_short)}", false, onAddFolder)
    }
}

@Composable
internal fun SelectablePillChip(label: String, selected: Boolean, onClick: () -> Unit) =
    PillChip(label = label, selected = selected, onClick = onClick)

@Composable
internal fun PickerSegmentChip(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = AppTheme.colorScheme
    val fg = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant
    Row(
        modifier.clip(AppShapes.Full).background(if (selected) scheme.primaryContainer else Color.Transparent).clickable(onClick = onClick).padding(vertical = AppSpace.space8),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(AppSpace.space6))
        Text(label, style = AppText.FOOTNOTE.style(emphasized = selected, fontFamily = AppTheme.fontFamily), color = fg)
    }
}

@Composable
internal fun SubfolderItemRow(name: String, subtitle: String?, onClick: () -> Unit) {
    val scheme = AppTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = AppSpace.space14, vertical = AppSpace.space10), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
        Box(Modifier.size(36.dp).clip(AppShapes.badge(36.dp)).background(scheme.primaryContainer.copy(alpha = 0.65f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Folder, null, tint = scheme.primary, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@Composable
internal fun PlayerSearchField(query: String, placeholder: String, onQueryChange: (String) -> Unit) =
    OrigamiSearchField(query = query, onQueryChange = onQueryChange, placeholder = placeholder)

@Composable
internal fun MediaSourceTag(label: String) =
    TagBadge(text = label, containerColor = AppTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f), contentColor = AppTheme.colorScheme.onSurfaceVariant)

internal fun MediaFolderKind.labelRes(): Int = when (this) {
    MediaFolderKind.BOTH -> R.string.player_kind_both
    MediaFolderKind.VIDEO -> R.string.player_kind_video
    MediaFolderKind.MUSIC -> R.string.player_kind_music
}

internal fun parentFolderDisplayName(item: FileItem): String? = if (item.isRemoteSmb) {
    item.smbRelativePath.orEmpty().substringBeforeLast('/', "").substringAfterLast('/').takeIf(String::isNotBlank)
} else File(item.path).parentFile?.name?.takeIf(String::isNotBlank)

internal fun buildMediaItemMeta(item: FileItem): String = listOfNotNull(
    item.extension.uppercase().takeIf(String::isNotBlank),
    item.sizeBytes.takeIf { it > 0L }?.let(FileFormatters::formatBytes),
    item.remoteProtocol?.label,
).joinToString(" · ")

internal fun buildMediaItemMetaWithFolder(item: FileItem): String =
    listOfNotNull(parentFolderDisplayName(item), buildMediaItemMeta(item).takeIf(String::isNotBlank)).joinToString(" · ")

internal fun buildMusicTrackSubtitle(item: FileItem): String {
    val artist = item.mediaArtist?.takeIf(String::isNotBlank)
    val album = item.mediaAlbum?.takeIf(String::isNotBlank)
    return if (artist != null || album != null) listOfNotNull(artist, album, item.extension.uppercase().takeIf(String::isNotBlank)).joinToString(" · ")
    else buildMediaItemMetaWithFolder(item)
}
