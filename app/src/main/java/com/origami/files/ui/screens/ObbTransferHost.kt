package com.origami.files.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkManager
import com.origami.files.R
import com.origami.files.data.install.InstallMethod
import com.origami.files.data.install.ObbWorker
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace

@Composable
internal fun ObbTransferHost() {
    val state by ObbWorker.transfer.collectAsStateWithLifecycle()
    val transfer = state ?: return
    val request = transfer.request
    val context = LocalContext.current
    var choose by remember(transfer.id) { mutableStateOf(false) }
    val failed = transfer.error != null
    val close = { ObbWorker.transfer.value = null }
    if (choose) {
        InstallMethodDialog(
            selected = InstallMethod.valueOf(request.method).let {
                if (it == InstallMethod.DHIZUKU) InstallMethod.SYSTEM else it
            },
            onSelect = {
                close()
                ObbWorker.enqueue(context, request.copy(method = it.name))
            },
            onDismiss = { choose = false },
            obbOnly = true,
        )
        return
    }
    if (!failed && request.parts.sumOf { it.size } < ObbWorker.FOREGROUND_THRESHOLD) return
    AlertDialog(
        onDismissRequest = { if (failed) close() },
        shape = AppShapes.Card,
        title = { Text(if (failed) request.packageName else stringResource(R.string.installer_obb_working)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                if (transfer.error != null) {
                    Text(stringResource(transfer.error))
                } else {
                    Text("${request.packageName} · ${transfer.percent}%")
                    LinearProgressIndicator(progress = { transfer.percent / 100f }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            if (failed && transfer.error != R.string.installer_obb_changed) {
                TextButton(onClick = { choose = true }) { Text(stringResource(R.string.installer_obb_retry)) }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (!failed) WorkManager.getInstance(context).cancelWorkById(transfer.id)
                close()
            }) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}
