package com.origami.files.ui.screens

import androidx.annotation.PluralsRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.MediaFolderKind
import com.origami.files.data.MediaLibraryFolder
import com.origami.files.data.MediaLibraryFolderStore
import com.origami.files.ui.components.AsyncProgressBanner
import com.origami.files.ui.components.OrigamiSearchField
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.TagBadge
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import java.io.File

@Composable
internal fun countLabel(@PluralsRes resource: Int, count: Int): String =
    pluralStringResource(resource, count, count)

@Composable
internal fun ScanProgressBanner(
    progress: PlayerScanProgress,
    onCancel: () -> Unit,
) {
    val title = if (progress.isReadingTags) {
        stringResource(R.string.player_reading_tags_title, progress.folderLabel.orEmpty())
    } else {
        stringResource(R.string.player_scanning_folder, progress.folderLabel.orEmpty())
    }
    val subtitle = if (progress.isReadingTags) {
        stringResource(R.string.player_reading_tags_stats, progress.taggedCount, progress.tagTotalCount)
    } else {
        stringResource(R.string.player_scanning_stats, progress.scannedDirs, progress.discoveredMedia)
    }
    AsyncProgressBanner(
        title = title,
        subtitle = subtitle,
        onStop = onCancel,
    )
}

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
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Keep the add action reachable even when a long folder list scrolls.
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .horizontalScroll(rememberScrollState())
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
        ) {
            PillChip(
                label = stringResource(R.string.player_source_all),
                selected = selectedKey == PlayerBrowseState.SOURCE_ALL,
                horizontalPadding = AppSpace.space12,
                onClick = { onSelectSource(PlayerBrowseState.SOURCE_ALL) },
            )
            if (showLocalChip) {
                PillChip(
                    label = localLabel,
                    selected = selectedKey == PlayerBrowseState.SOURCE_LOCAL,
                    horizontalPadding = AppSpace.space12,
                    onClick = { onSelectSource(PlayerBrowseState.SOURCE_LOCAL) },
                )
            }
            folders.forEach { folder ->
                val key = MediaLibraryFolderStore.normalizeKey(folder.path)
                val prefix = if (folder.isRemote) "${folder.protocol?.label ?: "NAS"} · " else ""
                PillChip(
                    label = "$prefix${folder.label}",
                    selected = selectedKey == key,
                    horizontalPadding = AppSpace.space12,
                    onClick = { onSelectSource(key) },
                )
            }
        }
        PillChip(
            label = stringResource(R.string.player_add_folder_short),
            icon = Icons.Rounded.Add,
            horizontalPadding = AppSpace.space12,
            onClick = onAddFolder,
        )
    }
}

@Composable
internal fun SelectablePillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) = PillChip(
    label = label,
    selected = selected,
    onClick = onClick,
)

@Composable
internal fun PickerSegmentChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val fg = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant
    Row(
        modifier = modifier
            .clip(AppShapes.Full)
            .background(if (selected) scheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = AppSpace.space8),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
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
                .clip(AppShapes.badge(36.dp))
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
) = OrigamiSearchField(
    query = query,
    onQueryChange = onQueryChange,
    placeholder = placeholder,
    shape = AppShapes.Full,
    surface = SurfaceLevel.CARD,
)

@Composable
internal fun MediaSourceTag(label: String) = TagBadge(
    text = label,
    containerColor = AppTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
    contentColor = AppTheme.colorScheme.onSurfaceVariant,
)

internal fun MediaFolderKind.labelRes(): Int = when (this) {
    MediaFolderKind.BOTH -> R.string.player_kind_both
    MediaFolderKind.VIDEO -> R.string.player_kind_video
    MediaFolderKind.MUSIC -> R.string.player_kind_music
}

internal fun parentFolderDisplayName(item: FileItem): String? = if (item.isRemoteSmb) {
    item.smbRelativePath
        .orEmpty()
        .substringBeforeLast('/', "")
        .substringAfterLast('/')
        .takeIf(String::isNotBlank)
} else {
    File(item.path).parentFile?.name?.takeIf(String::isNotBlank)
}

internal fun buildMediaItemMeta(item: FileItem): String = listOfNotNull(
    item.extension.uppercase().takeIf(String::isNotBlank),
    item.sizeBytes.takeIf { it > 0L }?.let(FileFormatters::formatBytes),
    item.remoteProtocol?.label,
).joinToString(" · ")

internal fun buildMediaItemMetaWithFolder(item: FileItem): String = listOfNotNull(
    parentFolderDisplayName(item),
    buildMediaItemMeta(item).takeIf(String::isNotBlank),
).joinToString(" · ")

internal fun buildMusicTrackSubtitle(item: FileItem): String {
    val artist = item.mediaArtist?.takeIf(String::isNotBlank)
    val album = item.mediaAlbum?.takeIf(String::isNotBlank)
    return if (artist != null || album != null) {
        listOfNotNull(
            artist,
            album,
            item.extension.uppercase().takeIf(String::isNotBlank),
        ).joinToString(" · ")
    } else {
        buildMediaItemMetaWithFolder(item)
    }
}
