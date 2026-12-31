package com.origami.files.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.OrigamiSearchField
import com.origami.files.ui.components.SheetLazyColumn
import com.origami.files.ui.components.TextInputDialog
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme

@Composable
internal fun PlaylistNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) = TextInputDialog(
    title = title,
    initialValue = initialName,
    placeholder = stringResource(R.string.player_playlist_name_hint),
    confirmLabel = confirmLabel,
    onConfirm = onConfirm,
    onDismiss = onDismiss,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTrackToPlaylistSheet(
    playlists: List<UserPlaylist>,
    trackPath: String,
    onSelectPlaylist: (String) -> Unit,
    onCreateAndAdd: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    var showNewInput by remember { mutableStateOf(playlists.isEmpty()) }
    var newName by remember { mutableStateOf("") }

    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpace.space20)
                .padding(top = AppSpace.space8),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            Text(
                text = stringResource(R.string.player_add_to_playlist),
                style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
            )
            if (showNewInput) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.player_playlist_name_hint)) },
                        shape = AppShapes.Md,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { onCreateAndAdd(newName.trim()) },
                        enabled = newName.isNotBlank(),
                        shape = AppShapes.Full,
                    ) {
                        Text(stringResource(R.string.player_playlist_create))
                    }
                }
            } else {
                FilledTonalButton(
                    onClick = { showNewInput = true },
                    shape = AppShapes.Full,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(AppSpace.space6))
                    Text(stringResource(R.string.player_playlist_new))
                }
            }
            if (playlists.isNotEmpty()) {
                SheetLazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 348.dp),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    items(playlists, key = { it.id }) { pl ->
                        DashboardCard(
                            padding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space10),
                            onClick = { onSelectPlaylist(pl.id) },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(AppShapes.Sm)
                                        .background(scheme.primaryContainer.copy(alpha = 0.7f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val icon = if (trackPath in pl.trackPaths) {
                                        Icons.Rounded.Check
                                    } else {
                                        Icons.AutoMirrored.Rounded.PlaylistPlay
                                    }
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = scheme.onPrimaryContainer,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pl.name,
                                        style = AppText.BODY.style(
                                            emphasized = true,
                                            fontFamily = AppTheme.fontFamily,
                                        ),
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = countLabel(R.plurals.player_tracks_count, pl.trackPaths.size),
                                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(AppSpace.space12))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistTracksPickerSheet(
    playlist: UserPlaylist,
    allTracks: List<FileItem>,
    onConfirmAdd: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val existing = remember(playlist.trackPaths) { playlist.trackPaths.toSet() }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    val filtered = remember(allTracks, query, existing) {
        val q = query.trim()
        allTracks.filter { track ->
            track.path !in existing && (
                q.isEmpty() ||
                    track.displayMediaTitle.contains(q, ignoreCase = true) ||
                    track.mediaArtist?.contains(q, ignoreCase = true) == true ||
                    track.mediaAlbum?.contains(q, ignoreCase = true) == true
                )
        }
    }

    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpace.space20)
                .padding(top = AppSpace.space8),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
            ) {
                Text(
                    text = stringResource(R.string.player_playlist_add_songs),
                    style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
                Button(
                    onClick = { onConfirmAdd(selected.toList()) },
                    enabled = selected.isNotEmpty(),
                    shape = AppShapes.Full,
                ) {
                    Text(stringResource(R.string.player_playlist_confirm_add, selected.size))
                }
            }
            OrigamiSearchField(
                query = query,
                onQueryChange = { query = it },
                placeholder = stringResource(R.string.player_search_music),
            )
            SheetLazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 406.dp),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
            ) {
                if (filtered.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.browser_empty_search_title),
                            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = AppSpace.space12),
                        )
                    }
                }
                items(filtered, key = { it.path }) { track ->
                    val checked = track.path in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppShapes.Md)
                            .background(if (checked) scheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
                            .clickable {
                                selected = if (checked) selected - track.path else selected + track.path
                            }
                            .padding(horizontal = AppSpace.space10, vertical = AppSpace.space8),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(if (checked) scheme.primary else Color.Transparent)
                                .border(
                                    width = 1.5.dp,
                                    color = if (checked) scheme.primary else scheme.outlineVariant,
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (checked) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = scheme.onPrimary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.displayMediaTitle,
                                style = AppText.BODY.style(
                                    emphasized = checked,
                                    fontFamily = AppTheme.fontFamily,
                                ),
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = buildMusicTrackSubtitle(track),
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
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
