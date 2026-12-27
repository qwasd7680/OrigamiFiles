package com.origami.files.ui.screens.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.OnlineLyricCandidate
import com.origami.files.media.OnlineLyricsSearchState
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.TagBadge
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.DashboardText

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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bgMid)
                .padding(horizontal = 20.dp)
                .padding(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(36.dp, 4.dp)
                    .clip(AppShapes.Full)
                    .background(colors.onSecondary.copy(alpha = 0.45f)),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.audio_search_lyrics),
                    style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = colors.onPrimary,
                )
                if (hasOnlineLyricOverride) {
                    TextButton(onClick = onRestoreLocal) {
                        Icon(
                            imageVector = Icons.Rounded.Restore,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(
                            text = stringResource(R.string.audio_lyrics_restore_local),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = colors.accent,
                        )
                    }
                }
            }
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                singleLine = true,
                shape = AppShapes.Lg,
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        text = stringResource(R.string.audio_search_lyrics_hint),
                        color = colors.onSecondary.copy(alpha = 0.7f),
                    )
                },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.onSecondary) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = null,
                                    tint = colors.onSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = { onSearch(state.query) },
                            enabled = state.query.isNotBlank() && !state.isLoading,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lyrics,
                                contentDescription = stringResource(R.string.audio_search_lyrics),
                                tint = colors.accent,
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(state.query) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.surfaceRim,
                    focusedTextColor = colors.onPrimary,
                    unfocusedTextColor = colors.onPrimary,
                    cursorColor = colors.accent,
                    focusedContainerColor = colors.surfacePill,
                    unfocusedContainerColor = colors.surfacePill,
                ),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
            ) {
                when {
                    state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        LoadingIndicator(Modifier.size(32.dp), color = colors.accent)
                    }
                    state.searchedOnce && state.candidates.isEmpty() -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.audio_lyrics_no_results),
                            style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                            color = colors.onSecondary,
                        )
                    }
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        itemsIndexed(state.candidates, key = { _, c -> c.id }) { _, c ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(AppShapes.Lg)
                                    .background(colors.surfacePill.copy(alpha = 0.8f))
                                    .border(0.75.dp, colors.surfaceRim, AppShapes.Lg)
                                    .clickable { onSelect(c) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = c.title.ifBlank { "-" },
                                        style = AppText.SUBHEADLINE.style(
                                            emphasized = true,
                                            fontFamily = AppTheme.fontFamily,
                                        ),
                                        color = colors.onPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.size(8.dp))
                                    Text(
                                        text = "${c.score}",
                                        style = DashboardText.label(AppTheme.fontFamily),
                                        color = colors.accent,
                                    )
                                }
                                Text(
                                    text = buildList {
                                        c.artist.takeIf { it.isNotBlank() }?.let(::add)
                                        c.album.takeIf { it.isNotBlank() }?.let(::add)
                                        c.durationSec?.takeIf { it > 0 }?.let {
                                            add(FileFormatters.formatDuration(it * 1000L))
                                        }
                                    }.joinToString(" · "),
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = colors.onSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TagBadge(
                                        text = c.provider.label,
                                        containerColor = colors.surfaceDock,
                                        contentColor = colors.onPrimary.copy(alpha = 0.86f),
                                    )
                                    if (c.hasWordTiming) {
                                        TagBadge(
                                            text = stringResource(R.string.audio_lyrics_badge_word),
                                            containerColor = colors.accent,
                                            contentColor = colors.onAccent,
                                        )
                                    } else if (c.hasSynced) {
                                        TagBadge(
                                            text = stringResource(R.string.audio_lyrics_badge_synced),
                                            containerColor = colors.accent.copy(alpha = 0.16f),
                                            contentColor = colors.accent,
                                        )
                                    }
                                    if (c.hasTranslation) {
                                        TagBadge(
                                            text = stringResource(R.string.audio_lyrics_badge_trans),
                                            containerColor = colors.accent.copy(alpha = 0.16f),
                                            contentColor = colors.accent,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
