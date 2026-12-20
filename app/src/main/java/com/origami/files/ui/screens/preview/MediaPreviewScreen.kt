package com.origami.files.ui.screens.preview

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.RemoteFiles
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.DashboardText
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun MediaPreviewScreen(
    item: FileItem,
    remoteFiles: RemoteFiles,
    onClose: () -> Unit,
    onOpenExternal: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val player = remember(item.path) { newMediaPlayer(context) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(item.isRemoteSmb) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorMessage = null
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                errorMessage = "内置播放器暂不支持此编码或格式（${error.errorCodeName}）"
            }
        }
        player.addListener(listener)
        player.setMediaSource(mediaSource(context, item, remoteFiles))
        player.prepare()
        player.play()
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player) {
        while (true) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.coerceAtLeast(0L)
            delay(250L)
        }
    }

    val bg = currentSurfaceColor(SurfaceLevel.PAGE)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = AppSpace.space24, vertical = AppSpace.space16),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            FileThumbnail(
                item = item,
                size = AppSizes.albumArtwork,
                shape = AppShapes.CardMobile,
            )
            Spacer(Modifier.height(AppSpace.space28))
            Text(
                text = item.name,
                style = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = AppTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(AppSpace.space6))
            val subtitle = buildString {
                if (item.isRemoteSmb) {
                    append("${(item.remoteProtocol ?: RemoteProtocol.SMB).label} 流媒体 · ")
                }
                append(FileFormatters.formatBytes(item.sizeBytes))
            }
            Text(
                text = subtitle,
                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                color = AppTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(AppSpace.space32))

            val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
            WavyMeter(
                progress = progress,
                amplitudeFraction = if (isPlaying && !isBuffering) 1f else 0f,
            )
            Spacer(Modifier.height(AppSpace.space8))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = FileFormatters.formatDuration(positionMs),
                    style = DashboardText.label(AppTheme.fontFamily),
                    color = AppTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = FileFormatters.formatDuration(durationMs),
                    style = DashboardText.label(AppTheme.fontFamily),
                    color = AppTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(AppSpace.space24))
            GlassSurface(shape = AppShapes.Full, preset = GlassPreset.PILL) {
                Row(
                    modifier = Modifier.padding(horizontal = AppSpace.space16, vertical = AppSpace.space10),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space20),
                ) {
                    IconButton(onClick = { player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L)) }) {
                        Icon(Icons.Rounded.Replay10, "后退 10 秒")
                    }
                    FilledIconButton(
                        onClick = { if (player.isPlaying) player.pause() else player.play() },
                        modifier = Modifier.size(AppSpace.space56),
                        shape = AppShapes.Full,
                    ) {
                        Icon(
                            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (isPlaying) "暂停" else "播放",
                            modifier = Modifier.size(AppSpace.space30),
                        )
                    }
                    IconButton(onClick = { player.seekTo((player.currentPosition + 10_000L).coerceAtMost(durationMs)) }) {
                        Icon(Icons.Rounded.Forward10, "前进 10 秒")
                    }
                }
            }
        }

        // Buffering overlay for remote streams
        if (isBuffering && errorMessage == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LoadingIndicator()
                    if (item.isRemoteSmb) {
                        Spacer(Modifier.height(AppSpace.space10))
                        Text(
                            text = "${(item.remoteProtocol ?: RemoteProtocol.SMB).label} 流媒体缓冲中…",
                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                            color = AppTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Playback error overlay with external player fallback
        errorMessage?.let { err ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.82f))
                    .padding(horizontal = AppSpace.space32),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VideocamOff,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.size(AppSpace.space48),
                    )
                    Text(
                        text = err,
                        style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                        color = Color.White.copy(alpha = 0.9f),
                        textAlign = TextAlign.Center,
                    )
                    if (onOpenExternal != null) {
                        Button(
                            onClick = onOpenExternal,
                            shape = AppShapes.Full,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(AppSpace.space18))
                            Spacer(Modifier.size(AppSpace.space6))
                            Text("用外部播放器打开")
                        }
                    }
                }
            }
        }

        // Top floating bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = AppSpace.space16, vertical = AppSpace.space12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            GlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                onClick = onClose,
                useLiveBlur = false,
            )
            if (onOpenExternal != null) {
                GlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = "外部播放器打开",
                    onClick = onOpenExternal,
                    useLiveBlur = false,
                )
            }
        }
    }
}
