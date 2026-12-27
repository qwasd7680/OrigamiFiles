package com.origami.files.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.TransferStatus
import com.origami.files.data.TransferTask
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransferSheet(tasks: List<TransferTask>, onCancelTask: (String) -> Unit, onClearFinished: () -> Unit, onDismiss: () -> Unit) {
    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        val scheme = AppTheme.colorScheme
        Column(Modifier.fillMaxWidth().padding(bottom = AppSpace.space28)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space20, vertical = AppSpace.space8), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.transfer_sheet_title), style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
                if (tasks.any { !it.active }) TextButton(onClearFinished) {
                    Icon(Icons.Rounded.DeleteSweep, null, Modifier.size(AppSpace.space18)); Spacer(Modifier.size(AppSpace.space4)); Text(stringResource(R.string.transfer_clear_finished))
                }
            }
            if (tasks.isEmpty()) {
                EmptyStateView(Icons.Rounded.SwapVert, stringResource(R.string.transfer_empty_title), stringResource(R.string.transfer_empty_desc))
            } else {
                LazyColumn(Modifier.fillMaxWidth()) {
                    itemsIndexed(tasks, key = { _, t -> t.id }) { i, task ->
                        LazyGroupedRowContainer(i, tasks.size, dividerStartInset = AppSizes.transferDividerInset) {
                            val accent = when (task.status) { TransferStatus.COMPLETED -> AppTheme.status.success; TransferStatus.FAILED -> AppTheme.status.destructive; else -> scheme.primary }
                            val statusText = when (task.status) {
                                TransferStatus.QUEUED -> stringResource(R.string.home_transfer_queued)
                                TransferStatus.RUNNING -> "${task.progressPercent}% · ${FileFormatters.formatBytes(task.bytesProcessed)} / ${FileFormatters.formatBytes(task.totalBytes)} · ${FileFormatters.formatSpeed(task.speedBytesPerSec)} · ${FileFormatters.formatEta(task.etaSeconds)}"
                                TransferStatus.COMPLETED -> stringResource(R.string.transfer_status_completed, FileFormatters.formatBytes(task.totalBytes))
                                TransferStatus.FAILED -> stringResource(R.string.transfer_status_failed, task.errorMessage ?: stringResource(R.string.common_unknown_error))
                                TransferStatus.CANCELLED -> stringResource(R.string.home_transfer_cancelled)
                            }
                            Column(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space16, vertical = AppSpace.space12), verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                                    FileTypeBadge(task.category, AppSpace.space36)
                                    Column(Modifier.weight(1f)) {
                                        Text("${task.type.label} · ${task.title}", style = AppText.BODY.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                                        Text(statusText, style = DashboardText.label(AppTheme.fontFamily), color = if (task.status == TransferStatus.COMPLETED || task.status == TransferStatus.FAILED) accent else scheme.onSurfaceVariant, maxLines = 1)
                                    }
                                    when (task.status) {
                                        TransferStatus.QUEUED, TransferStatus.RUNNING -> IconButton({ onCancelTask(task.id) }) { Icon(Icons.Rounded.Cancel, stringResource(R.string.common_cancel), tint = scheme.onSurfaceVariant) }
                                        TransferStatus.COMPLETED -> Icon(Icons.Rounded.CheckCircle, null, tint = AppTheme.status.success)
                                        TransferStatus.FAILED -> Icon(Icons.Rounded.Error, null, tint = AppTheme.status.destructive)
                                        TransferStatus.CANCELLED -> Icon(Icons.Rounded.Cancel, null, tint = scheme.onSurfaceVariant)
                                    }
                                }
                                WavyMeter(task.progress, amplitudeFraction = if (task.status == TransferStatus.RUNNING) 1f else 0f, color = accent)
                            }
                        }
                    }
                }
            }
        }
    }
}
