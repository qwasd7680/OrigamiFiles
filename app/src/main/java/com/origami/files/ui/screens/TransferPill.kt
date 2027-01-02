package com.origami.files.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.origami.files.R
import com.origami.files.data.AppUpdateState
import com.origami.files.data.FileFormatters
import com.origami.files.data.SavedDownload
import com.origami.files.data.TransferStatus
import com.origami.files.data.TransferTask
import com.origami.files.data.TransferType
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.toTabular
import java.io.File
import kotlinx.coroutines.delay

internal data class DownloadNotice(val taskIds: Set<String>, val saved: SavedDownload)

/** A multi-selection downloads in parallel. Offer its folder once the entire batch settles. */
internal fun List<TransferTask>.downloadNotice(): DownloadNotice? {
    val latest = firstOrNull { it.savedDownload?.pending == true } ?: return null
    val batchId = latest.downloadBatchId
    if (batchId != null) {
        val batch = filter { it.downloadBatchId == batchId }
        if (batch.any { it.active }) return null
        val pending = batch.filter { it.savedDownload?.pending == true }
        val parent = File(requireNotNull(latest.savedDownload).path).parent
        if (pending.size > 1 && parent != null && pending.all { File(requireNotNull(it.savedDownload).path).parent == parent }) {
            return DownloadNotice(
                pending.mapTo(mutableSetOf()) { it.id },
                SavedDownload(parent, isDirectory = true, itemCount = pending.size),
            )
        }
    }
    return DownloadNotice(setOf(latest.id), requireNotNull(latest.savedDownload))
}

@Composable
internal fun BoxScope.UpdatePillHost(
    viewModel: MainViewModel,
    showTransferPill: Boolean,
    showDownloadPill: Boolean,
    showUpdatePill: Boolean,
    miniPlayerVisible: Boolean,
    imagePreview: Boolean,
    onHeightChanged: (Dp) -> Unit = {},
) {
    val transferTasks by viewModel.transferTasks.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val activeTransfer = transferTasks.firstOrNull {
        it.status == TransferStatus.RUNNING && (showTransferPill || (showDownloadPill && it.type == TransferType.DOWNLOAD))
    }
    val notice = if (showDownloadPill) transferTasks.downloadNotice() else null
    val downloading = updateState as? AppUpdateState.Downloading
    val spacing = AppTheme.spacing
    val baseBottom = when {
        imagePreview -> AppSpace.space72 + AppSpace.space12
        spacing.viewMode.isDesktop -> AppSpace.space18
        else -> spacing.navBarHeight + spacing.navBarBottomPadding + AppSpace.space12
    }
    val pill = when {
        activeTransfer != null -> ProgressPillInfo(
            title = "${activeTransfer.type.label} · ${activeTransfer.title}",
            metric = when {
                activeTransfer.inPlace && activeTransfer.bytesFreed > 0 -> {
                    val freed = stringResource(R.string.archive_freed, FileFormatters.formatBytes(activeTransfer.bytesFreed))
                    "${activeTransfer.progressLabel} · $freed"
                }
                activeTransfer.speedBytesPerSec > 0 ->
                    "${activeTransfer.progressLabel} · ${FileFormatters.formatSpeed(activeTransfer.speedBytesPerSec)}"
                else -> activeTransfer.progressLabel
            },
            progress = activeTransfer.progress,
            overflow = TextOverflow.MiddleEllipsis,
            onClick = viewModel::openTransferSheet,
        )
        downloading != null && showUpdatePill && notice == null -> ProgressPillInfo(
            title = stringResource(R.string.update_notif_downloading_title, downloading.release.tagName),
            metric = "${(downloading.progress * 100f).toInt().coerceIn(0, 100)}%",
            progress = downloading.progress,
            overflow = TextOverflow.Ellipsis,
            onClick = viewModel::openUpdatePage,
        )
        else -> null
    }
    val miniInset = if (miniPlayerVisible) spacing.miniPlayerHeight + spacing.miniPlayerGap else AppSpace.space0
    LiveProgressPill(
        pill = pill,
        bottomPadding = baseBottom + miniInset,
        download = notice,
        onOpen = { viewModel.openDownload(it.saved, it.taskIds) },
        onDismiss = viewModel.transferManager::dismissDownloads,
        onShowTasks = viewModel::openTransferSheet,
        onHeightChanged = onHeightChanged,
    )
}

internal data class ProgressPillInfo(
    val title: String,
    val metric: String,
    val progress: Float,
    val overflow: TextOverflow,
    val onClick: () -> Unit,
)

@Composable
internal fun BoxScope.LiveProgressPill(
    pill: ProgressPillInfo?,
    bottomPadding: Dp,
    download: DownloadNotice? = null,
    onOpen: (DownloadNotice) -> Unit = {},
    onDismiss: (Set<String>) -> Unit = {},
    onShowTasks: () -> Unit = {},
    onHeightChanged: (Dp) -> Unit = {},
) {
    // Only visible time counts. A hidden sheet, a backgrounded app, or a change
    // of transfer progress must not consume the user's chance to open the file.
    if (download != null) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val timeout = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
            originalTimeoutMillis = AppDurations.BANNER_ACTION_HOLD_MS,
            containsIcons = true, containsText = true, containsControls = true,
        ) ?: AppDurations.BANNER_ACTION_HOLD_MS
        val dismiss by rememberUpdatedState(onDismiss)
        LaunchedEffect(lifecycle, download.taskIds, timeout) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(timeout)
                dismiss(download.taskIds)
            }
        }
    }
    val visible = pill != null || download != null
    var outgoing by remember { mutableStateOf(pill to download) }
    if (visible) SideEffect { outgoing = pill to download }
    val reducedMotion = AppTheme.reducedMotion
    AnimatedVisibility(
        visible = visible,
        enter = if (reducedMotion) EnterTransition.None else {
            slideInVertically(AppSprings.navLensTravel()) { it } + fadeIn(tween(AppDurations.OVERLAY_ENTER_MS))
        },
        exit = if (reducedMotion) ExitTransition.None else {
            slideOutVertically(tween(AppDurations.OVERLAY_ENTER_MS)) { it } +
                fadeOut(tween(AppDurations.OVERLAY_EXIT_MS))
        },
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(start = AppSpace.space20, end = AppSpace.space20, bottom = bottomPadding)
            .widthIn(max = AppTheme.spacing.bannerMaxWidth),
    ) {
        val (progress, result) = if (visible) pill to download else outgoing
        val density = LocalDensity.current
        DisposableEffect(Unit) {
            onDispose { onHeightChanged(AppSpace.space0) }
        }
        GlassSurface(
            shape = AppShapes.Xl,
            preset = GlassPreset.PILL,
            modifier = Modifier.fillMaxWidth().then(
                if (reducedMotion) Modifier else Modifier.animateContentSize(
                    animationSpec = tween(AppDurations.OVERLAY_ENTER_MS),
                    alignment = Alignment.BottomCenter,
                ),
            ),
        ) {
            // Keep the last file reachable above the result.
            Column(Modifier.onSizeChanged { size -> onHeightChanged(with(density) { size.height.toDp() }) }) {
                if (progress != null) ProgressRow(progress, enabled = visible)
                if (result != null) {
                    DownloadResultRow(
                        result.saved,
                        enabled = visible,
                        onOpen = { onOpen(result) },
                        onShowTasks = {
                            onDismiss(result.taskIds)
                            onShowTasks()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgressRow(frame: ProgressPillInfo, enabled: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = frame.onClick)
            .padding(horizontal = AppSpace.space16, vertical = AppSpace.space10),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = frame.title,
                style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = AppTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = frame.overflow,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = frame.metric,
                style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
                color = AppTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
        WavyMeter(progress = frame.progress, amplitudeFraction = 0.8f)
    }
}

@Composable
private fun DownloadResultRow(
    result: SavedDownload,
    enabled: Boolean,
    onOpen: () -> Unit,
    onShowTasks: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = AppSpace.space16, end = AppSpace.space10),
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f)
                .semantics { liveRegion = LiveRegionMode.Polite }
                .clickable(enabled = enabled, onClickLabel = stringResource(R.string.transfer_sheet_title), onClick = onShowTasks)
                .padding(vertical = AppSpace.space12),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
            ) {
                Icon(
                    Icons.Rounded.CheckCircle, contentDescription = null,
                    modifier = Modifier.size(AppSpace.space18), tint = AppTheme.status.success,
                )
                Text(
                    when {
                        result.operation != TransferType.DOWNLOAD ->
                            stringResource(R.string.home_transfer_completed, result.operation.label)
                        result.itemCount > 1 -> stringResource(R.string.download_complete_multiple, result.itemCount)
                        else -> stringResource(R.string.download_complete)
                    },
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = AppTheme.colorScheme.onSurface,
                )
            }
            if (result.openParent && result.itemCount > 1) {
                Text(
                    stringResource(R.string.transfer_local_summary, result.itemCount, result.renamedCount),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                )
            }
            SavedPath(result.path)
        }
        Button(
            onClick = onOpen,
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space10),
        ) {
            Text(stringResource(result.actionLabel))
        }
    }
}

@Composable
private fun SavedPath(path: String) {
    val style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily)
    val color = AppTheme.colorScheme.onSurfaceVariant
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val fits = remember(path, style, width, measurer) {
            !measurer.measure(path, style, maxLines = 3, constraints = Constraints(maxWidth = width)).hasVisualOverflow
        }
        if (fits) {
            Text(path, style = style, color = color)
        } else {
            // Preserve both the destination and the end of the filename (including
            // collision suffixes). The transfer sheet and accessibility keep the full path.
            Column(Modifier.clearAndSetSemantics { text = AnnotatedString(path) }) {
                Text(path.substringBeforeLast('/') + "/", style = style, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(path.substringAfterLast('/'), style = style, color = color, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
        }
    }
}
