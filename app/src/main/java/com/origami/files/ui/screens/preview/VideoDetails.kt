@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.origami.files.ui.screens.preview

import androidx.compose.ui.res.stringResource
import com.origami.files.R

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.media3.common.C
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.media.VideoAspectMode
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.LazyGroupedRowContainer
import com.origami.files.ui.theme.*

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
    val format = state.tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }?.let { group ->
        (0 until group.length).firstOrNull { group.isTrackSelected(it) }?.let(group::getTrackFormat)
    }
    val metadata = listOfNotNull(
        video.extension.uppercase(), format?.videoDescription()?.takeIf { it.isNotEmpty() },
        FileFormatters.formatBytes(video.sizeBytes), video.remoteProtocol?.label,
    ).joinToString("  ·  ")
    LaunchedEffect(index) { listState.scrollToItem(0) }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(bottom = AppSpace.space24),
    ) {
        item(key = "current") {
            Column(Modifier.fillMaxWidth().background(currentSurfaceColor(SurfaceLevel.CARD))
                .padding(top = AppSpace.space16, bottom = AppSpace.space12)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = margin), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                        Text(video.name, style = AppText.TITLE3.style(true, font), color = scheme.onSurface,
                            maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
                        Text(metadata, style = AppText.CAPTION1.style(fontFamily = font), color = scheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { state.choose(VideoMenu.INFO) }) {
                        Icon(Icons.Rounded.Info, stringResource(R.string.video_menu_info), tint = scheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(AppSpace.space12))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = margin),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    ActionPill(Icons.Rounded.Audiotrack, stringResource(R.string.video_menu_audio), audio.size.takeIf { it > 1 }?.toString()) {
                        state.choose(VideoMenu.AUDIO)
                    }
                    ActionPill(Icons.Rounded.Subtitles, stringResource(R.string.video_menu_captions),
                        if (state.mutedCaptions) stringResource(R.string.common_off) else text.size.takeIf { it > 0 }?.toString()) {
                        state.choose(VideoMenu.CAPTIONS)
                    }
                    ActionPill(Icons.Rounded.Speed, stringResource(R.string.video_menu_speed), speedLabel(state.speed)) { state.choose(VideoMenu.SPEED) }
                    ActionPill(Icons.Rounded.AspectRatio, stringResource(R.string.video_menu_aspect), stringResource(state.aspectMode.shortLabelRes)) { state.choose(VideoMenu.ASPECT) }
                    ActionPill(Icons.Rounded.PictureInPictureAlt, stringResource(R.string.video_pill_pip), null, onEnterPip)
                    ActionPill(Icons.Rounded.Headphones, stringResource(R.string.video_pill_bg), if (backgroundPlay) stringResource(R.string.common_on) else null, onToggleBackgroundPlay)
                }
                if (state.audioDecoderName == null && audio.isNotEmpty() && audio.none { it.supported }) {
                    Text(stringResource(R.string.video_no_audio_decoder), color = AppTheme.status.warning,
                        style = AppText.FOOTNOTE.style(fontFamily = font),
                        modifier = Modifier.padding(start = margin, top = AppSpace.space8))
                }
                if (state.withoutSidecars || state.mutedCaptions) {
                    val captionHint = stringResource(
                        if (state.mutedCaptions && state.withoutSidecars) R.string.video_retry_muted_captions
                        else if (state.withoutSidecars) R.string.video_retry_no_ext_captions
                        else R.string.video_captions_off,
                    )
                    Text(captionHint, style = AppText.FOOTNOTE.style(fontFamily = font),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = margin, top = AppSpace.space8))
                }
            }
        }
        item(key = "heading") {
            Row(Modifier.fillMaxWidth().padding(horizontal = margin, vertical = AppSpace.space8),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null, tint = scheme.primary)
                Spacer(Modifier.width(AppSpace.space6))
                Text(stringResource(R.string.video_folder_videos), style = AppText.HEADLINE.style(true, font), color = scheme.onSurface)
                Spacer(Modifier.width(AppSpace.space8))
                Text("${index + 1} / ${videos.size}", style = DashboardText.label(font), color = scheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                if (videos.size > 1) {
                    Text(stringResource(R.string.video_autoplay), style = AppText.FOOTNOTE.style(fontFamily = font), color = scheme.onSurfaceVariant)
                    Spacer(Modifier.width(AppSpace.space6))
                    Switch(checked = autoNext, onCheckedChange = onAutoNext)
                }
            }
        }
        if (videos.size < 2) {
            item {
                Text(stringResource(R.string.video_no_other_videos), style = AppText.SUBHEADLINE.style(fontFamily = font),
                    color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = margin, vertical = AppSpace.space16))
            }
        }
        items(videos.size - 1, key = { row -> videos[if (row < index) row else row + 1].path }) { row ->
            val number = if (row < index) row else row + 1
            val item = videos[number]
            LazyGroupedRowContainer(row, videos.size - 1) {
                Row(Modifier.fillMaxWidth().clickable { onPick(number) }.padding(AppSpace.space12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                    FileThumbnail(
                        item, size = null, shape = AppShapes.Badge,
                        modifier = Modifier.width(AppSizes.videoPreviewWidth).height(AppSizes.videoPreviewHeight)
                            .background(currentSurfaceColor(SurfaceLevel.INSET), AppShapes.Badge),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        Text(item.name, style = AppText.SUBHEADLINE.style(true, font), color = scheme.onSurface,
                            maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                            if (number == index + 1) Text(stringResource(R.string.video_up_next), style = AppText.CAPTION1.style(true, font), color = scheme.primary)
                            Text("${item.extension.uppercase()} · ${FileFormatters.formatBytes(item.sizeBytes)}",
                                style = AppText.CAPTION1.style(fontFamily = font), color = scheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionPill(icon: ImageVector, title: String, value: String?, action: () -> Unit) {
    Row(Modifier.clip(AppShapes.Full).background(currentSurfaceColor(SurfaceLevel.BLOCK)).clickable(onClick = action)
        .heightIn(min = AppTheme.spacing.minTouchTarget).padding(horizontal = AppSpace.space12),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
        Icon(icon, null, Modifier.size(AppSpace.space18), tint = AppTheme.colorScheme.onSurface)
        Text(title, style = AppText.FOOTNOTE.style(true, AppTheme.fontFamily), color = AppTheme.colorScheme.onSurface)
        if (value != null) Text(value, style = DashboardText.label(AppTheme.fontFamily), color = AppTheme.colorScheme.primary)
    }
}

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
    val overrides = player.trackSelectionParameters.overrides.values
    val automatic = overrides.none { it.mediaTrackGroup.type == type } && (audio || !state.mutedCaptions)
    val info = if (menu == VideoMenu.INFO) buildList {
        add(stringResource(R.string.video_info_file) to video.name)
        add(stringResource(R.string.video_info_video) to (player.videoFormat?.videoDescription()?.ifBlank { stringResource(R.string.video_info_detecting) } ?: stringResource(R.string.video_info_no_video_track)))
        add(stringResource(R.string.video_info_video_decoder) to (state.videoDecoderName ?: stringResource(R.string.video_info_not_enabled)))
        add(stringResource(R.string.video_info_audio) to (state.tracks.choices(C.TRACK_TYPE_AUDIO).firstOrNull { it.selected }?.description ?: stringResource(R.string.video_info_no_audio_track)))
        add(stringResource(R.string.video_info_audio_decoder) to (state.audioDecoderName ?: stringResource(R.string.video_info_not_enabled)))
        add(stringResource(R.string.video_menu_captions) to (choices.firstOrNull { it.selected }?.name ?: stringResource(R.string.common_off)))
        add(stringResource(R.string.video_info_source) to (video.remoteProtocol?.label ?: stringResource(R.string.video_info_local_file)))
    } else emptyList()
    ModalBottomSheet(
        onDismissRequest = dismiss, shape = AppShapes.SheetTop,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = AppSizes.videoSheetHeight),
            contentPadding = PaddingValues(horizontal = AppSpace.space16, vertical = AppSpace.space12)) {
            item {
                Text(menu.title, style = AppText.TITLE3.style(true, AppTheme.fontFamily),
                    color = scheme.onSurface, modifier = Modifier.padding(start = AppSpace.space12, bottom = AppSpace.space12))
            }
            when (menu) {
                VideoMenu.SPEED -> {
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = AppSpace.space12, vertical = AppSpace.space6),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        ) {
                            Text(
                                stringResource(R.string.video_long_press_speed),
                                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                modifier = Modifier.weight(1f),
                            )
                            listOf(2f, 2.5f, 3f).forEach { boost ->
                                FilterChip(
                                    selected = state.longPressSpeed == boost,
                                    onClick = { state.longPressSpeed = boost },
                                    label = { Text(speedLabel(boost)) },
                                    shape = AppShapes.Full,
                                )
                            }
                        }
                    }
                    itemsIndexed(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f)) { _, rate ->
                        OptionRow(speedLabel(rate), if (rate == 1f) stringResource(R.string.video_normal_speed) else "", state.speed == rate) {
                            player.setPlaybackSpeed(rate)
                            dismiss()
                        }
                    }
                }
                VideoMenu.ASPECT -> itemsIndexed(VideoAspectMode.entries) { _, mode ->
                    OptionRow(mode.title, mode.description, state.aspectMode == mode) {
                        state.aspectMode = mode
                        dismiss()
                    }
                }
                VideoMenu.INFO -> itemsIndexed(info) { _, pair ->
                    OptionRow(pair.first, pair.second, false, action = null)
                }
                VideoMenu.EPISODES -> {
                    if (videos.isEmpty()) item {
                        OptionRow(stringResource(R.string.video_no_other_videos), "", false, action = null)
                    } else {
                        itemsIndexed(videos) { idx, ep ->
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
                    if (!audio) item {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = AppSpace.space12),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        ) {
                            Text(stringResource(R.string.video_subtitle_size), style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                modifier = Modifier.weight(1f))
                            listOf(
                                stringResource(R.string.video_size_small),
                                stringResource(R.string.video_size_medium),
                                stringResource(R.string.video_size_large),
                            ).forEachIndexed { i, name ->
                                FilterChip(selected = state.subtitleSize == i, onClick = { state.subtitleSize = i },
                                    label = { Text(name) }, shape = AppShapes.Full)
                            }
                        }
                    }
                    item {
                        val current = choices.firstOrNull { it.selected }?.name
                        val hint = when {
                            automatic && current != null -> stringResource(R.string.video_track_using, current)
                            audio -> stringResource(R.string.video_track_auto_audio)
                            else -> stringResource(R.string.video_track_auto_sub)
                        }
                        OptionRow(stringResource(R.string.video_track_auto), hint, automatic) {
                            player.selectTrack(type, null)
                            if (!audio) state.mutedCaptions = false
                            dismiss()
                        }
                    }
                    if (!audio) item {
                        OptionRow(stringResource(R.string.video_turn_off_sub), "", state.mutedCaptions) {
                            state.mutedCaptions = true
                            player.selectTrack(type, null, disabled = true)
                            dismiss()
                        }
                    }
                    if (choices.isEmpty()) item {
                        OptionRow(
                            stringResource(if (audio) R.string.video_no_audio_tracks else R.string.video_no_sub_tracks),
                            if (audio) "" else stringResource(R.string.video_sub_formats),
                            false,
                            action = null,
                        )
                    }
                    itemsIndexed(choices) { _, choice ->
                        OptionRow(choice.name, choice.description, choice.selected && !automatic, choice.supported) {
                            player.selectTrack(type, choice)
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
private fun OptionRow(title: String, description: String, selected: Boolean, enabled: Boolean = true, action: (() -> Unit)?) {
    val scheme = AppTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(AppShapes.Md)
        .background(if (selected) scheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
        .then(if (action != null) Modifier.clickable(enabled = enabled, onClick = action) else Modifier)
        .heightIn(min = AppTheme.spacing.minTouchTarget).padding(horizontal = AppSpace.space16, vertical = AppSpace.space12),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = AppText.BODY.style(selected, AppTheme.fontFamily),
                color = if (!enabled) scheme.outline else if (selected) scheme.onPrimaryContainer else scheme.onSurface)
            if (description.isNotBlank()) Text(description, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant)
        }
        if (selected) Icon(Icons.Rounded.Check, stringResource(R.string.common_selected), tint = scheme.primary)
    }
}
