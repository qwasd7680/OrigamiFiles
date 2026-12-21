package com.origami.files.ui.screens

import androidx.compose.ui.res.stringResource
import com.origami.files.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.data.FileFormatters
import com.origami.files.data.TransferStatus
import com.origami.files.data.TransferTask
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FileTypeBadge
import com.origami.files.ui.components.LazyGroupedRowContainer
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.DashboardText
import com.origami.files.ui.theme.ElevatedSurfaceTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@Composable
fun TransferSheet(
    tasks: List<TransferTask>,
    onCancelTask: (String) -> Unit,
    onClearFinished: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = AppShapes.SheetTop,
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        ElevatedSurfaceTheme {
            val scheme = AppTheme.colorScheme
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = AppSpace.space28),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space20, vertical = AppSpace.space8),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.transfer_sheet_title),
                        style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                    )
                    if (tasks.any { !it.active }) {
                        TextButton(onClick = onClearFinished) {
                            Icon(Icons.Rounded.DeleteSweep, null, modifier = Modifier.size(AppSpace.space18))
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
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        itemsIndexed(tasks, key = { _, task -> task.id }) { index, task ->
                            LazyGroupedRowContainer(index, tasks.size, dividerStartInset = AppSizes.transferDividerInset) {
                                TransferTaskRow(task = task, onCancel = { onCancelTask(task.id) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferTaskRow(
    task: TransferTask,
    onCancel: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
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
                    text = "${task.type.label} · ${task.title}",
                    style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                val statusText = when (task.status) {
                    TransferStatus.QUEUED -> stringResource(R.string.home_transfer_queued)
                    TransferStatus.RUNNING ->
                        "${task.progressPercent}% · ${FileFormatters.formatBytes(task.bytesProcessed)} / ${FileFormatters.formatBytes(task.totalBytes)} · ${FileFormatters.formatSpeed(task.speedBytesPerSec)} · ${FileFormatters.formatEta(task.etaSeconds)}"
                    TransferStatus.COMPLETED -> stringResource(R.string.transfer_status_completed, FileFormatters.formatBytes(task.totalBytes))
                    TransferStatus.FAILED -> stringResource(R.string.transfer_status_failed, task.errorMessage ?: stringResource(R.string.common_unknown_error))
                    TransferStatus.CANCELLED -> stringResource(R.string.home_transfer_cancelled)
                }
                Text(
                    text = statusText,
                    style = DashboardText.label(AppTheme.fontFamily),
                    color = when (task.status) {
                        TransferStatus.COMPLETED -> AppTheme.status.success
                        TransferStatus.FAILED -> AppTheme.status.destructive
                        else -> scheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
            when (task.status) {
                TransferStatus.QUEUED, TransferStatus.RUNNING -> {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Rounded.Cancel, stringResource(R.string.common_cancel), tint = scheme.onSurfaceVariant)
                    }
                }
                TransferStatus.COMPLETED -> Icon(Icons.Rounded.CheckCircle, null, tint = AppTheme.status.success)
                TransferStatus.FAILED -> Icon(Icons.Rounded.Error, null, tint = AppTheme.status.destructive)
                TransferStatus.CANCELLED -> Icon(Icons.Rounded.Cancel, null, tint = scheme.onSurfaceVariant)
            }
        }
        WavyMeter(
            progress = task.progress,
            amplitudeFraction = if (task.status == TransferStatus.RUNNING) 1f else 0f,
            color = when (task.status) {
                TransferStatus.COMPLETED -> AppTheme.status.success
                TransferStatus.FAILED -> AppTheme.status.destructive
                else -> scheme.primary
            },
        )
    }
}
