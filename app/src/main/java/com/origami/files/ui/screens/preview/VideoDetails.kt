@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.origami.files.ui.screens.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.media3.common.C
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.media.VideoAspectMode
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.LazyGroupedRowContainer
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.SheetLazyColumn
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.DashboardText
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

internal fun speedLabel(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"

@Composable
internal fun VideoDetails(
    state: VideoState,
    video: FileItem,
    videos: List<FileItem>,
    index: Int,
    autoNext: Boolean,
    onAutoNext: (Boolean) -> Unit,
    backgroundPlay: Boolean,
    onToggleBackgroundPlay: () -> Unit,
    onEnterPip: () -> Unit,
    onPick: (Int) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val margin = AppTheme.spacing.listInsets.margin
    val font = AppTheme.fontFamily
    val audio = remember(state.tracks) { state.tracks.choices(C.TRACK_TYPE_AUDIO) }
    val text = remember(state.tracks) { state.tracks.choices(C.TRACK_TYPE_TEXT) }
    val format = state.tracks.groups
        .firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
        ?.let { g ->
            (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let(g::getTrackFormat)
        }
    val metadata = listOfNotNull(
        video.extension.uppercase(),
        format?.videoDescription()?.takeIf { it.isNotEmpty() },
        FileFormatters.formatBytes(video.sizeBytes),
        video.remoteProtocol?.label,
    ).joinToString("  ·  ")
    val siblingCount = (videos.size - 1).coerceAtLeast(0)
    LaunchedEffect(index) { listState.scrollToItem(0) }
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = AppSpace.space24),
    ) {
        item(key = "current") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(currentSurfaceColor(SurfaceLevel.CARD))
                    .padding(top = AppSpace.space16, bottom = AppSpace.space12),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = margin),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    ) {
                        Text(
                            text = video.name,
                            style = AppText.TITLE3.style(emphasized = true, fontFamily = font),
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                        Text(
                            text = metadata,
                            style = AppText.CAPTION1.style(fontFamily = font),
                            color = scheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { state.choose(VideoMenu.INFO) }) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = stringResource(R.string.video_menu_info),
                            tint = scheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(AppSpace.space12))
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = margin),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    ActionPill(
                        icon = Icons.Rounded.Audiotrack,
                        title = stringResource(R.string.video_menu_audio),
                        value = audio.size.takeIf { it > 1 }?.toString(),
                    ) { state.choose(VideoMenu.AUDIO) }
                    ActionPill(
                        icon = Icons.Rounded.Subtitles,
                        title = stringResource(R.string.video_menu_captions),
                        value = if (state.mutedCaptions) {
                            stringResource(R.string.common_off)
                        } else {
                            text.size.takeIf { it > 0 }?.toString()
                        },
                    ) { state.choose(VideoMenu.CAPTIONS) }
                    ActionPill(
                        icon = Icons.Rounded.Speed,
                        title = stringResource(R.string.video_menu_speed),
                        value = speedLabel(state.speed),
                    ) { state.choose(VideoMenu.SPEED) }
                    ActionPill(
                        icon = Icons.Rounded.AspectRatio,
                        title = stringResource(R.string.video_menu_aspect),
                        value = stringResource(state.aspectMode.shortLabelRes),
                    ) { state.choose(VideoMenu.ASPECT) }
                    ActionPill(
                        icon = Icons.Rounded.PictureInPictureAlt,
                        title = stringResource(R.string.video_pill_pip),
                        value = null,
                        action = onEnterPip,
                    )
                    ActionPill(
                        icon = Icons.Rounded.Headphones,
                        title = stringResource(R.string.video_pill_bg),
                        value = if (backgroundPlay) stringResource(R.string.common_on) else null,
                        action = onToggleBackgroundPlay,
                    )
                }
                if (state.audioDecoderName == null && audio.isNotEmpty() && audio.none { it.supported }) {
                    Text(
                        text = stringResource(R.string.video_no_audio_decoder),
                        color = AppTheme.status.warning,
                        style = AppText.FOOTNOTE.style(fontFamily = font),
                        modifier = Modifier.padding(start = margin, top = AppSpace.space8),
                    )
                }
                if (state.withoutSidecars || state.mutedCaptions) {
                    val hintRes = when {
                        state.mutedCaptions && state.withoutSidecars -> R.string.video_retry_muted_captions
                        state.withoutSidecars -> R.string.video_retry_no_ext_captions
                        else -> R.string.video_captions_off
                    }
                    Text(
                        text = stringResource(hintRes),
                        style = AppText.FOOTNOTE.style(fontFamily = font),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = margin, top = AppSpace.space8),
                    )
                }
            }
        }
        item(key = "heading") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = margin, vertical = AppSpace.space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null, tint = scheme.primary)
                Spacer(Modifier.width(AppSpace.space6))
                Text(
                    text = stringResource(R.string.video_folder_videos),
                    style = AppText.HEADLINE.style(emphasized = true, fontFamily = font),
                    color = scheme.onSurface,
                )
                Spacer(Modifier.width(AppSpace.space8))
                Text(
                    text = "${(index + 1).coerceAtMost(videos.size)} / ${videos.size}",
                    style = DashboardText.label(font),
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                if (videos.size > 1) {
                    Text(
                        text = stringResource(R.string.video_autoplay),
                        style = AppText.FOOTNOTE.style(fontFamily = font),
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(AppSpace.space6))
                    Switch(checked = autoNext, onCheckedChange = onAutoNext)
                }
            }
        }
        if (videos.size < 2) {
            item(key = "empty") {
                Text(
                    text = stringResource(R.string.video_no_other_videos),
                    style = AppText.SUBHEADLINE.style(fontFamily = font),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = margin, vertical = AppSpace.space16),
                )
            }
        }
        items(siblingCount, key = { row -> videos[if (row < index) row else row + 1].path }) { row ->
            val number = if (row < index) row else row + 1
            val item = videos[number]
            LazyGroupedRowContainer(index = row, count = siblingCount) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(number) }
                        .padding(AppSpace.space12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                ) {
                    FileThumbnail(
                        item = item,
                        size = null,
                        shape = AppShapes.Md,
                        modifier = Modifier
                            .width(AppSizes.videoPreviewWidth)
                            .height(AppSizes.videoPreviewHeight)
                            .background(currentSurfaceColor(SurfaceLevel.INSET), AppShapes.Md),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        Text(
                            text = item.name,
                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = font),
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                        ) {
                            if (number == index + 1) {
                                Text(
                                    text = stringResource(R.string.video_up_next),
                                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = font),
                                    color = scheme.primary,
                                )
                            }
                            Text(
                                text = "${item.extension.uppercase()} · ${FileFormatters.formatBytes(item.sizeBytes)}",
                                style = AppText.CAPTION1.style(fontFamily = font),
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

@Composable
private fun ActionPill(icon: ImageVector, title: String, value: String?, action: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(currentSurfaceColor(SurfaceLevel.BLOCK))
            .clickable(onClick = action)
            .heightIn(min = AppTheme.spacing.minTouchTarget)
            .padding(horizontal = AppSpace.space12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(AppSpace.space18),
            tint = AppTheme.colorScheme.onSurface,
        )
        Text(
            text = title,
            style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = AppTheme.colorScheme.onSurface,
        )
        if (value != null) {
            Text(value, style = DashboardText.label(AppTheme.fontFamily), color = AppTheme.colorScheme.primary)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoOptions(
    menu: VideoMenu,
    state: VideoState,
    video: FileItem,
    videos: List<FileItem> = emptyList(),
    currentIndex: Int = 0,
    onPickEpisode: (Int) -> Unit = {},
    dismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val player = state.player
    val audio = menu == VideoMenu.AUDIO
    val type = if (audio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
    val choices = remember(state.tracks, type) { state.tracks.choices(type) }
    val automatic = player.trackSelectionParameters.overrides.values.none {
        it.mediaTrackGroup.type == type
    } && (audio || !state.mutedCaptions)
    val info = if (menu == VideoMenu.INFO) {
        listOf(
            stringResource(R.string.video_info_file) to video.name,
            stringResource(R.string.video_info_video) to (
                player.videoFormat?.videoDescription()?.ifBlank { stringResource(R.string.video_info_detecting) }
                    ?: stringResource(R.string.video_info_no_video_track)
                ),
            stringResource(R.string.video_info_video_decoder) to (
                state.videoDecoderName ?: stringResource(R.string.video_info_not_enabled)
                ),
            stringResource(R.string.video_info_audio) to (
                state.tracks.choices(C.TRACK_TYPE_AUDIO).firstOrNull { it.selected }?.description
                    ?: stringResource(R.string.video_info_no_audio_track)
                ),
            stringResource(R.string.video_info_audio_decoder) to (
                state.audioDecoderName ?: stringResource(R.string.video_info_not_enabled)
                ),
            stringResource(R.string.video_menu_captions) to (
                choices.firstOrNull { it.selected }?.name ?: stringResource(R.string.common_off)
                ),
            stringResource(R.string.video_info_source) to (
                video.remoteProtocol?.label ?: stringResource(R.string.video_info_local_file)
                ),
        )
    } else {
        emptyList()
    }

    OrigamiBottomSheet(onDismissRequest = dismiss) {
        SheetLazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = AppSizes.videoSheetHeight),
            contentPadding = PaddingValues(
                start = AppSpace.space16,
                end = AppSpace.space16,
                top = AppSpace.space12,
                bottom = AppSpace.space24,
            ),
        ) {
            item(key = "title") {
                Text(
                    text = menu.title,
                    style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    modifier = Modifier.padding(start = AppSpace.space12, bottom = AppSpace.space12),
                )
            }
            when (menu) {
                VideoMenu.SPEED -> {
                    item(key = "boost") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = AppSpace.space12, vertical = AppSpace.space6),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        ) {
                            Text(
                                text = stringResource(R.string.video_long_press_speed),
                                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                modifier = Modifier.weight(1f),
                            )
                            listOf(2f, 2.5f, 3f).forEach { boost ->
                                PillChip(
                                    label = speedLabel(boost),
                                    selected = state.longPressSpeed == boost,
                                    onClick = { state.longPressSpeed = boost },
                                )
                            }
                        }
                    }
                    items(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f), key = { "spd_$it" }) { rate ->
                        OptionRow(
                            title = speedLabel(rate),
                            description = if (rate == 1f) stringResource(R.string.video_normal_speed) else "",
                            selected = state.speed == rate,
                        ) {
                            player.setPlaybackSpeed(rate)
                            dismiss()
                        }
                    }
                }
                VideoMenu.ASPECT -> items(VideoAspectMode.entries, key = { "asp_${it.name}" }) { mode ->
                    OptionRow(
                        title = mode.title,
                        description = mode.description,
                        selected = state.aspectMode == mode,
                    ) {
                        state.aspectMode = mode
                        dismiss()
                    }
                }
                VideoMenu.INFO -> items(info, key = { "info_${it.first}" }) { (k, v) ->
                    OptionRow(title = k, description = v, selected = false, action = null)
                }
                VideoMenu.EPISODES -> {
                    if (videos.isEmpty()) {
                        item(key = "ep_empty") {
                            OptionRow(
                                title = stringResource(R.string.video_no_other_videos),
                                description = "",
                                selected = false,
                                action = null,
                            )
                        }
                    } else {
                        itemsIndexed(videos, key = { i, ep -> "ep_${i}_${ep.path}" }) { idx, ep ->
                            OptionRow(
                                title = ep.name,
                                description = "${ep.extension.uppercase()} · ${FileFormatters.formatBytes(ep.sizeBytes)}",
                                selected = idx == currentIndex,
                            ) {
                                onPickEpisode(idx)
                                dismiss()
                            }
                        }
                    }
                }
                else -> {
                    if (!audio) {
                        item(key = "sub_size") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = AppSpace.space12, vertical = AppSpace.space6),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            ) {
                                Text(
                                    text = stringResource(R.string.video_subtitle_size),
                                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                    modifier = Modifier.weight(1f),
                                )
                                listOf(
                                    R.string.video_size_small,
                                    R.string.video_size_medium,
                                    R.string.video_size_large,
                                ).forEachIndexed { i, res ->
                                    PillChip(
                                        label = stringResource(res),
                                        selected = state.subtitleSize == i,
                                        onClick = { state.subtitleSize = i },
                                    )
                                }
                            }
                        }
                    }
                    item(key = "trk_auto") {
                        val current = choices.firstOrNull { it.selected }?.name
                        val hint = when {
                            automatic && current != null -> stringResource(R.string.video_track_using, current)
                            audio -> stringResource(R.string.video_track_auto_audio)
                            else -> stringResource(R.string.video_track_auto_sub)
                        }
                        OptionRow(
                            title = stringResource(R.string.video_track_auto),
                            description = hint,
                            selected = automatic,
                        ) {
                            player.selectTrack(type, null)
                            if (!audio) state.mutedCaptions = false
                            dismiss()
                        }
                    }
                    if (!audio) {
                        item(key = "trk_off") {
                            OptionRow(
                                title = stringResource(R.string.video_turn_off_sub),
                                description = "",
                                selected = state.mutedCaptions,
                            ) {
                                state.mutedCaptions = true
                                player.selectTrack(type, null, disabled = true)
                                dismiss()
                            }
                        }
                    }
                    if (choices.isEmpty()) {
                        item(key = "trk_empty") {
                            OptionRow(
                                title = stringResource(
                                    if (audio) R.string.video_no_audio_tracks else R.string.video_no_sub_tracks,
                                ),
                                description = if (audio) "" else stringResource(R.string.video_sub_formats),
                                selected = false,
                                action = null,
                            )
                        }
                    }
                    itemsIndexed(choices, key = { i, c -> "trk_${i}_${c.group.mediaTrackGroup.id}_${c.index}" }) { _, c ->
                        OptionRow(
                            title = c.name,
                            description = c.description,
                            selected = c.selected && !automatic,
                            enabled = c.supported,
                        ) {
                            player.selectTrack(type, c)
                            if (!audio) state.mutedCaptions = false
                            dismiss()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionRow(
    title: String,
    description: String,
    selected: Boolean,
    enabled: Boolean = true,
    action: (() -> Unit)?,
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.Md)
            .background(if (selected) scheme.primaryContainer else Color.Transparent)
            .then(if (action != null) Modifier.clickable(enabled = enabled, onClick = action) else Modifier)
            .heightIn(min = AppTheme.spacing.minTouchTarget)
            .padding(horizontal = AppSpace.space16, vertical = AppSpace.space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppText.BODY.style(emphasized = selected, fontFamily = AppTheme.fontFamily),
                color = when {
                    !enabled -> scheme.outline
                    selected -> scheme.onPrimaryContainer
                    else -> scheme.onSurface
                },
            )
            if (description.isNotBlank()) {
                Text(
                    text = description,
                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = stringResource(R.string.common_selected),
                tint = scheme.primary,
            )
        }
    }
}
