package com.origami.files.ui.screens.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.*
import com.origami.files.media.OnlineLyricsSearchState
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OnlineLyricsSearchSheet(
    state: OnlineLyricsSearchState,
    hasOnlineLyricOverride: Boolean,
    colors: ImmersivePlayerColors,
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onSelect: (OnlineLyricCandidate) -> Unit,
    onRestoreLocal: () -> Unit,
    onDismiss: () -> Unit,
) {
    OrigamiBottomSheet(onDismissRequest = onDismiss, dragHandle = null) {
        Column(Modifier.fillMaxWidth().background(colors.bgMid).padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).clip(AppShapes.Full).background(colors.onSecondary.copy(0.45f)))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(stringResource(R.string.audio_search_lyrics), style = AppText.HEADLINE.style(true, AppTheme.fontFamily), color = colors.onPrimary)
                if (hasOnlineLyricOverride) TextButton(onRestoreLocal) {
                    Icon(Icons.Rounded.Restore, null, tint = colors.accent, modifier = Modifier.size(16.dp)); Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.audio_lyrics_restore_local), style = AppText.CAPTION1.style(true, AppTheme.fontFamily), color = colors.accent)
                }
            }
            OutlinedTextField(
                value = state.query, onValueChange = onQueryChange, singleLine = true, shape = AppShapes.Lg, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.audio_search_lyrics_hint), color = colors.onSecondary.copy(0.7f)) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = colors.onSecondary) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.query.isNotEmpty()) IconButton({ onQueryChange("") }) {
                            Icon(Icons.Rounded.Close, null, tint = colors.onSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton({ onSearch(state.query) }, enabled = state.query.isNotBlank() && !state.isLoading) {
                            Icon(Icons.Rounded.Lyrics, stringResource(R.string.audio_search_lyrics), tint = colors.accent)
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(state.query) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent, unfocusedBorderColor = colors.surfaceRim,
                    focusedTextColor = colors.onPrimary, unfocusedTextColor = colors.onPrimary,
                    cursorColor = colors.accent, focusedContainerColor = colors.surfacePill, unfocusedContainerColor = colors.surfacePill,
                ),
            )
            Box(Modifier.fillMaxWidth().height(340.dp)) {
                when {
                    state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        LoadingIndicator(Modifier.size(32.dp), color = colors.accent)
                    }
                    state.searchedOnce && state.candidates.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.audio_lyrics_no_results), style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily), color = colors.onSecondary)
                    }
                    else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                        itemsIndexed(state.candidates, key = { _, c -> c.id }) { _, c ->
                            Column(Modifier.fillMaxWidth().clip(AppShapes.Lg).background(colors.surfacePill.copy(0.8f))
                                .border(0.75.dp, colors.surfaceRim, AppShapes.Lg).clickable { onSelect(c) }.padding(14.dp, 12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Text(c.title.ifBlank { "-" }, style = AppText.SUBHEADLINE.style(true, AppTheme.fontFamily),
                                        color = colors.onPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Spacer(Modifier.size(8.dp))
                                    Text("${c.score}", style = DashboardText.label(AppTheme.fontFamily), color = colors.accent)
                                }
                                Text(buildList {
                                    c.artist.takeIf { it.isNotBlank() }?.let(::add)
                                    c.album.takeIf { it.isNotBlank() }?.let(::add)
                                    c.durationSec?.takeIf { it > 0 }?.let { add(FileFormatters.formatDuration(it * 1000L)) }
                                }.joinToString(" · "), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = colors.onSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TagBadge(c.provider.label, containerColor = colors.surfaceDock, contentColor = colors.onPrimary.copy(0.86f))
                                    if (c.hasWordTiming) TagBadge(stringResource(R.string.audio_lyrics_badge_word), containerColor = colors.accent, contentColor = colors.onAccent)
                                    else if (c.hasSynced) TagBadge(stringResource(R.string.audio_lyrics_badge_synced), containerColor = colors.accent.copy(0.16f), contentColor = colors.accent)
                                    if (c.hasTranslation) TagBadge(stringResource(R.string.audio_lyrics_badge_trans), containerColor = colors.accent.copy(0.16f), contentColor = colors.accent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
