package com.origami.files.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.SavedDownload
import com.origami.files.data.TransferStatus
import com.origami.files.data.TransferTask
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FileTypeBadge
import com.origami.files.ui.components.LazyGroupedRowContainer
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.SheetLazyColumn
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.components.sheetVerticalScroll
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.DashboardText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransferSheet(
    tasks: List<TransferTask>,
    onCancelTask: (String) -> Unit,
    onClearFinished: () -> Unit,
    onDismiss: () -> Unit,
    onResume: (String) -> Unit = {},
    onOpenDownload: ((SavedDownload, Set<String>) -> Unit)? = null,
) {
    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        val scheme = AppTheme.colorScheme
        Column(modifier = Modifier.fillMaxWidth()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space20, vertical = AppSpace.space8),
                itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.transfer_sheet_title),
                    style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
                if (tasks.any { !it.active && it.status != TransferStatus.PAUSED }) {
                    TextButton(onClick = onClearFinished) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(AppSpace.space18))
                        Spacer(Modifier.size(AppSpace.space4))
                        Text(stringResource(R.string.transfer_clear_finished))
                    }
                }
            }
            if (tasks.isEmpty()) {
                EmptyStateView(
                    icon = Icons.Rounded.SwapVert,
                    title = stringResource(R.string.transfer_empty_title),
                    description = stringResource(R.string.transfer_empty_desc),
                    modifier = Modifier.sheetVerticalScroll(),
                )
            } else {
                SheetLazyColumn(modifier = Modifier.fillMaxWidth()) {
                    itemsIndexed(tasks, key = { _, t -> t.id }) { i, task ->
                        LazyGroupedRowContainer(
                            index = i,
                            count = tasks.size,
                            dividerStartInset = AppSizes.transferDividerInset,
                        ) {
                            val accent = when (task.status) {
                                TransferStatus.COMPLETED -> AppTheme.status.success
                                TransferStatus.FAILED -> AppTheme.status.destructive
                                else -> scheme.primary
                            }
                            val saved = task.savedDownload
                            val displayName = if (saved?.itemCount == 1) saved.path.substringAfterLast('/') else task.title
                            val statusText = when (task.status) {
                                TransferStatus.QUEUED -> stringResource(R.string.home_transfer_queued)
                                TransferStatus.PAUSED -> task.errorMessage ?: stringResource(R.string.archive_paused)
                                TransferStatus.RUNNING -> buildString {
                                    append(task.progressLabel)
                                    if (task.totalBytes > 0) {
                                        append(" · ${FileFormatters.formatBytes(task.bytesProcessed)}")
                                        append(" / ${FileFormatters.formatBytes(task.totalBytes)}")
                                    }
                                    if (task.speedBytesPerSec > 0) append(" · ${FileFormatters.formatSpeed(task.speedBytesPerSec)}")
                                    if (task.etaSeconds > 0) append(" · ${FileFormatters.formatEta(task.etaSeconds)}")
                                }
                                TransferStatus.COMPLETED -> stringResource(
                                    R.string.transfer_status_completed,
                                    FileFormatters.formatBytes(task.totalBytes),
                                )
                                TransferStatus.FAILED -> stringResource(
                                    R.string.transfer_status_failed,
                                    task.errorMessage ?: stringResource(R.string.common_unknown_error),
                                )
                                TransferStatus.CANCELLED -> stringResource(R.string.home_transfer_cancelled)
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = AppSpace.space16, vertical = AppSpace.space12),
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                                ) {
                                    FileTypeBadge(category = task.category, size = AppSpace.space36)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${task.type.label} · $displayName",
                                            style = AppText.BODY.style(
                                                emphasized = true,
                                                fontFamily = AppTheme.fontFamily,
                                            ),
                                            color = scheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.MiddleEllipsis,
                                        )
                                        val isHighlight = task.status == TransferStatus.COMPLETED ||
                                            task.status == TransferStatus.FAILED
                                        Text(
                                            text = statusText,
                                            style = DashboardText.label(AppTheme.fontFamily),
                                            color = if (isHighlight) accent else scheme.onSurfaceVariant,
                                            maxLines = if (task.errorMessage != null) 3 else 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (BuildConfig.IS_FULL && task.bytesFreed > 0L) {
                                            Text(
                                                stringResource(R.string.archive_freed, FileFormatters.formatBytes(task.bytesFreed)),
                                                style = DashboardText.label(AppTheme.fontFamily),
                                                color = scheme.primary,
                                            )
                                        }
                                    }
                                    when (task.status) {
                                        TransferStatus.QUEUED, TransferStatus.RUNNING -> {
                                            IconButton(onClick = { onCancelTask(task.id) }) {
                                                val pause = BuildConfig.IS_FULL && task.inPlace && task.status == TransferStatus.RUNNING
                                                Icon(
                                                    if (pause) Icons.Rounded.Pause else Icons.Rounded.Cancel,
                                                    contentDescription = stringResource(if (pause) R.string.archive_pause else R.string.common_cancel),
                                                    tint = scheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        TransferStatus.PAUSED -> if (BuildConfig.IS_FULL) {
                                            TextButton(onClick = { task.archivePath?.let(onResume) }) {
                                                Text(stringResource(R.string.archive_resume))
                                            }
                                        }
                                        TransferStatus.COMPLETED -> {
                                            if (saved != null && onOpenDownload != null) {
                                                TextButton(onClick = { onOpenDownload(saved, setOf(task.id)) }) {
                                                    Text(stringResource(R.string.download_open_now))
                                                }
                                            } else {
                                                Icon(
                                                    Icons.Rounded.CheckCircle,
                                                    contentDescription = null,
                                                    tint = AppTheme.status.success,
                                                )
                                            }
                                        }
                                        TransferStatus.FAILED -> {
                                            Icon(
                                                Icons.Rounded.Error,
                                                contentDescription = null,
                                                tint = AppTheme.status.destructive,
                                            )
                                        }
                                        TransferStatus.CANCELLED -> {
                                            Icon(
                                                Icons.Rounded.Cancel,
                                                contentDescription = null,
                                                tint = scheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                if (saved != null) {
                                    Text(
                                        text = saved.path,
                                        style = DashboardText.label(AppTheme.fontFamily),
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                                WavyMeter(
                                    progress = task.progress,
                                    amplitudeFraction = if (task.status == TransferStatus.RUNNING) 1f else 0f,
                                    color = accent,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
