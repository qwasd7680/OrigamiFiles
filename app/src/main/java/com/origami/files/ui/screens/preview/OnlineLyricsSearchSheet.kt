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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.OnlineLyricCandidate
import com.origami.files.media.OnlineLyricsSearchState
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
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = AppShapes.SheetTop,
        containerColor = colors.bgMid,
        contentColor = colors.onPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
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
                placeholder = {
                    Text(
                        text = stringResource(R.string.audio_search_lyrics_hint),
                        color = colors.onSecondary.copy(alpha = 0.7f),
                    )
                },
                singleLine = true,
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.onSecondary)
                },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = null, tint = colors.onSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                        IconButton(onClick = { onSearch(state.query) }, enabled = state.query.isNotBlank() && !state.isLoading) {
                            Icon(Icons.Rounded.Lyrics, contentDescription = stringResource(R.string.audio_search_lyrics), tint = colors.accent)
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(state.query) }),
                shape = AppShapes.Lg,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.surfaceRim,
                    focusedTextColor = colors.onPrimary,
                    unfocusedTextColor = colors.onPrimary,
                    cursorColor = colors.accent,
                    focusedContainerColor = colors.surfacePill,
                    unfocusedContainerColor = colors.surfacePill,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp),
            ) {
                when {
                    state.isLoading -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            LoadingIndicator(modifier = Modifier.size(32.dp), color = colors.accent)
                        }
                    }
                    state.searchedOnce && state.candidates.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.audio_lyrics_no_results),
                                style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                color = colors.onSecondary,
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) {
                            itemsIndexed(state.candidates, key = { _, c -> c.id }) { _, candidate ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(AppShapes.Lg)
                                        .background(colors.surfacePill.copy(alpha = 0.8f))
                                        .border(0.75.dp, colors.surfaceRim, AppShapes.Lg)
                                        .clickable { onSelect(candidate) }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = candidate.title.ifBlank { "-" },
                                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                            color = colors.onPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.size(8.dp))
                                        Text(
                                            text = "${candidate.score}",
                                            style = DashboardText.label(AppTheme.fontFamily),
                                            color = colors.accent,
                                        )
                                    }
                                    Text(
                                        text = buildList {
                                            candidate.artist.takeIf { it.isNotBlank() }?.let(::add)
                                            candidate.album.takeIf { it.isNotBlank() }?.let(::add)
                                            candidate.durationSec?.takeIf { it > 0 }?.let { add(FileFormatters.formatDuration(it * 1000L)) }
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
                                        LyricTagBadge(
                                            text = candidate.provider.label,
                                            tint = colors.onPrimary.copy(alpha = 0.86f),
                                            bg = colors.surfaceDock,
                                        )
                                        if (candidate.hasWordTiming) {
                                            LyricTagBadge(
                                                text = stringResource(R.string.audio_lyrics_badge_word),
                                                tint = colors.onAccent,
                                                bg = colors.accent,
                                            )
                                        } else if (candidate.hasSynced) {
                                            LyricTagBadge(
                                                text = stringResource(R.string.audio_lyrics_badge_synced),
                                                tint = colors.accent,
                                                bg = colors.accent.copy(alpha = 0.16f),
                                            )
                                        }
                                        if (candidate.hasTranslation) {
                                            LyricTagBadge(
                                                text = stringResource(R.string.audio_lyrics_badge_trans),
                                                tint = colors.accent,
                                                bg = colors.accent.copy(alpha = 0.16f),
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
}

@Composable
private fun LyricTagBadge(
    text: String,
    tint: Color,
    bg: Color,
) {
    Box(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = tint,
            maxLines = 1,
        )
    }
}
