package com.origami.files.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.UserPlaylist
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*

@Composable
internal fun PlaylistNameDialog(title: String, initialName: String, confirmLabel: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) =
    TextInputDialog(title, initialName, stringResource(R.string.player_playlist_name_hint), confirmLabel, onConfirm, onDismiss)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTrackToPlaylistSheet(
    playlists: List<UserPlaylist>, trackPath: String,
    onSelectPlaylist: (String) -> Unit, onCreateAndAdd: (String) -> Unit, onDismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    var showNewInput by remember { mutableStateOf(playlists.isEmpty()) }
    var newName by remember { mutableStateOf("") }
    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = AppSpace.space20, vertical = AppSpace.space8), verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
            Text(stringResource(R.string.player_add_to_playlist), style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
            if (showNewInput) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                OutlinedTextField(newName, { newName = it }, singleLine = true, placeholder = { Text(stringResource(R.string.player_playlist_name_hint)) }, shape = AppShapes.Md, modifier = Modifier.weight(1f))
                Button({ onCreateAndAdd(newName.trim()) }, enabled = newName.isNotBlank(), shape = AppShapes.Full) { Text(stringResource(R.string.player_playlist_create)) }
            } else FilledTonalButton({ showNewInput = true }, shape = AppShapes.Full, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppSpace.space6)); Text(stringResource(R.string.player_playlist_new))
            }
            if (playlists.isNotEmpty()) LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                items(playlists, key = { it.id }) { pl ->
                    DashboardCard(padding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space10), onClick = { onSelectPlaylist(pl.id) }) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                            Box(Modifier.size(38.dp).clip(AppShapes.Sm).background(scheme.primaryContainer.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
                                Icon(if (trackPath in pl.trackPaths) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.PlaylistPlay, null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(pl.name, style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(stringResource(R.string.player_tracks_count, pl.trackPaths.size), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(AppSpace.space8))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistTracksPickerSheet(
    playlist: UserPlaylist, allTracks: List<FileItem>,
    onConfirmAdd: (List<String>) -> Unit, onDismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val existing = remember(playlist.trackPaths) { playlist.trackPaths.toSet() }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    val filtered = remember(allTracks, query, existing) {
        val q = query.trim()
        allTracks.filter { it.path !in existing && (q.isEmpty() || it.displayMediaTitle.contains(q, true) || it.mediaArtist?.contains(q, true) == true || it.mediaAlbum?.contains(q, true) == true) }
    }
    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = AppSpace.space20, vertical = AppSpace.space8), verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.player_playlist_add_songs), style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
                Button({ onConfirmAdd(selected.toList()) }, enabled = selected.isNotEmpty(), shape = AppShapes.Full) { Text(stringResource(R.string.player_playlist_confirm_add, selected.size)) }
            }
            OrigamiSearchField(query, { query = it }, stringResource(R.string.player_search_music))
            LazyColumn(Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 380.dp), verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                items(filtered, key = { it.path }) { track ->
                    val checked = track.path in selected
                    Row(
                        Modifier.fillMaxWidth().clip(AppShapes.Md).background(if (checked) scheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
                            .clickable { selected = if (checked) selected - track.path else selected + track.path }
                            .padding(horizontal = AppSpace.space10, vertical = AppSpace.space8),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                    ) {
                        Box(Modifier.size(24.dp).clip(CircleShape).background(if (checked) scheme.primary else Color.Transparent).border(1.5.dp, if (checked) scheme.primary else scheme.outlineVariant, CircleShape), contentAlignment = Alignment.Center) {
                            if (checked) Icon(Icons.Rounded.Check, null, tint = scheme.onPrimary, modifier = Modifier.size(15.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(track.displayMediaTitle, style = AppText.BODY.style(emphasized = checked, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(buildMusicTrackSubtitle(track), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Spacer(Modifier.height(AppSpace.space8))
        }
    }
}
