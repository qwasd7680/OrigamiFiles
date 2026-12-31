package com.origami.files.ui.screens.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.ui.components.SheetLazyColumn
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme

@Composable
internal fun AudioPlaylistSheet(
    tracks: List<FileItem>,
    activeIndex: Int,
    colors: ImmersivePlayerColors,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AudioPlayerSheet(colors, onDismiss) {
        Text(
            text = stringResource(R.string.audio_folder_tracks, tracks.size),
            style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = colors.onPrimary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
        )
        SheetLazyColumn(
            background = colors.bgMid,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 24.dp),
            modifier = Modifier.fillMaxWidth().heightIn(max = 384.dp),
        ) {
            itemsIndexed(tracks, key = { _, t -> t.path }) { idx, track ->
                val active = idx == activeIndex
                val meta = buildList {
                    track.mediaArtist?.takeIf { it.isNotBlank() }?.let(::add)
                    track.mediaAlbum?.takeIf { it.isNotBlank() }?.let(::add)
                    if (isEmpty()) {
                        if (track.extension.isNotBlank()) add(track.extension.uppercase())
                        if (track.sizeBytes > 0L) add(FileFormatters.formatBytes(track.sizeBytes))
                        track.remoteProtocol?.let { add(it.label) }
                    }
                }.joinToString(" · ")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.Md)
                        .background(
                            if (active) colors.accent.copy(alpha = 0.22f) else colors.surfacePill.copy(alpha = 0.65f),
                        )
                        .then(
                            if (active) {
                                Modifier.border(0.75.dp, colors.accent.copy(alpha = 0.55f), AppShapes.Md)
                            } else {
                                Modifier
                            },
                        )
                        .clickable { onSelect(idx) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = if (active) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = if (active) colors.accent else colors.onSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = track.displayMediaTitle,
                            style = AppText.SUBHEADLINE.style(
                                emphasized = active,
                                fontFamily = AppTheme.fontFamily,
                            ),
                            color = if (active) colors.accent else colors.onPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = meta,
                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                            color = colors.onSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
