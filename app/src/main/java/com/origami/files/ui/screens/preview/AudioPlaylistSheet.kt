package com.origami.files.ui.screens.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.*
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.theme.*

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
        Column(Modifier.fillMaxWidth().background(colors.bgMid).padding(top = 12.dp, bottom = 24.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).clip(AppShapes.Full).background(colors.onSecondary.copy(0.45f)))
            Text(stringResource(R.string.audio_folder_tracks, tracks.size), style = AppText.HEADLINE.style(true, AppTheme.fontFamily),
                color = colors.onPrimary, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp))
            LazyColumn(Modifier.fillMaxWidth().height(360.dp), contentPadding = PaddingValues(16.dp, 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    Row(Modifier.fillMaxWidth().clip(AppShapes.Md)
                        .background(if (active) colors.accent.copy(0.22f) else colors.surfacePill.copy(0.65f))
                        .then(if (active) Modifier.border(0.75.dp, colors.accent.copy(0.55f), AppShapes.Md) else Modifier)
                        .clickable { onSelect(idx) }.padding(14.dp, 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(if (active) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote, null,
                            tint = if (active) colors.accent else colors.onSecondary, modifier = Modifier.size(20.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.displayMediaTitle, style = AppText.SUBHEADLINE.style(active, AppTheme.fontFamily),
                                color = if (active) colors.accent else colors.onPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(meta, style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = colors.onSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
