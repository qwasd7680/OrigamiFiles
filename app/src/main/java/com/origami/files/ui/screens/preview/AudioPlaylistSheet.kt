package com.origami.files.ui.screens.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudioPlaylistSheet(
    tracks: List<FileItem>,
    activeIndex: Int,
    colors: ImmersivePlayerColors,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    OrigamiBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgMid)
                .padding(top = 12.dp, bottom = 24.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(36.dp, 4.dp)
                    .clip(AppShapes.Full)
                    .background(colors.onSecondary.copy(alpha = 0.45f)),
            )
            Text(
                text = stringResource(R.string.audio_folder_tracks, tracks.size),
                style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = colors.onPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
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
}
