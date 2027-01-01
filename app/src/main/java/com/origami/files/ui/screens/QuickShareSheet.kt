package com.origami.files.ui.screens

import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.origami.files.R
import com.origami.files.data.AppPreferences
import com.origami.files.data.FileFormatters
import com.origami.files.data.nearby.ConnectStep
import com.origami.files.data.nearby.ShareIssue
import com.origami.files.data.nearby.SharePeer
import com.origami.files.data.nearby.ShareRoute
import com.origami.files.data.nearby.ShareSupport
import com.origami.files.data.nearby.sharePermissions
import com.origami.files.ui.components.AppDestination
import com.origami.files.ui.components.FileTypeBadge
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.LazyGroupedRowContainer
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.SheetLazyColumn
import com.origami.files.ui.components.TagBadge
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.toTabular
import java.io.File

@Composable
internal fun QuickShareHost(
    viewModel: MainViewModel,
    prefs: AppPreferences,
    rootPath: String,
    hasAccess: Boolean,
    onRequestStoragePermission: () -> Unit,
) {
    val controller = viewModel.quickShare
    val state by controller.state.collectAsStateWithLifecycle()
    val ui = state ?: return
    val support by controller.support.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val volumes by viewModel.dashboard.volumes.collectAsStateWithLifecycle()
    val roots = remember(rootPath, hasAccess, volumes) {
        buildList {
            add(File(rootPath))
            if (hasAccess) volumes.filterNot { it.isPrimary }.forEach { add(File(it.rootPath)) }
        }.distinct()
    }
    val picker = ui.picker
    if (picker != null) {
        // Returning from storage settings can change the allowed storage boundary.
        if (picker.roots != roots) {
            LaunchedEffect(roots) { picker.updateRoots(roots) }
            return
        }
        QuickShareFilePicker(
            state = picker,
            volumes = volumes,
            hasAccess = hasAccess,
            onGrant = onRequestStoragePermission,
            loadFolder = { root, folder -> viewModel.storageRepository.shareFolder(root, folder, prefs) },
            onFinish = { controller.finishPicking(picker, it) },
        )
        return
    }
    key(ui.id) {
        val permissions = remember { sharePermissions(ui.sending) }
        fun granted() = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            controller.permissionResult(ui.id, granted())
        }
        LaunchedEffect(ui.stage) {
            if (ui.stage == ShareStage.PERMISSIONS) {
                if (granted()) controller.permissionResult(ui.id, true)
                else request.launch(permissions.toTypedArray())
            }
        }
        QuickShareSheet(
            ui = ui,
            support = support,
            onPick = {
                val browser = viewModel.browser.value
                val current = browser.currentPath.takeIf {
                    viewModel.currentDestination.value == AppDestination.FILES &&
                        !browser.inSmbMode && !browser.inZipMode && !browser.isRootBrowsing
                }
                controller.pickFiles(roots, current?.let(::File))
            },
            onReceive = controller::receive,
            onChoose = controller::select,
            onDecision = controller::decide,
            onRetry = controller::retry,
            onFolder = {
                controller.dismiss()
                ui.destination?.let { viewModel.openDirectory(it.absolutePath, fromHome = true) }
            },
            onDismiss = controller::dismiss,
        )
    }
}

@Composable
internal fun QuickShareSheet(
    ui: QuickShareState,
    onPick: () -> Unit,
    onReceive: () -> Unit,
    onChoose: (SharePeer) -> Unit,
    onDecision: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onFolder: () -> Unit,
    onDismiss: () -> Unit,
    support: ShareSupport = ShareSupport(),
) {
    if (ui.stage == ShareStage.HOME && !support.available) return
    OrigamiBottomSheet(onDismissRequest = {
        if (ui.stage == ShareStage.OFFER) onDecision(false) else onDismiss()
    }) {
        val view = LocalView.current
        if (ui.stage !in listOf(ShareStage.HOME, ShareStage.FAILED, ShareStage.FINISHED)) {
            DisposableEffect(view) {
                val before = view.keepScreenOn
                view.keepScreenOn = true
                onDispose { view.keepScreenOn = before }
            }
        }
        key(ui.stage) {
            SheetLazyColumn(
                modifier = Modifier.weight(1f, fill = false),
                contentPadding = PaddingValues(bottom = AppSpace.space12),
            ) {
                item { ShareHeader(ui) }
                if (ui.stage == ShareStage.HOME) {
                    item {
                        GroupedListSection {
                            if (support.canSend) {
                                PrismListRow(
                                    title = stringResource(R.string.nearby_send),
                                    subtitle = stringResource(R.string.nearby_choose_files),
                                    leadingIcon = Icons.AutoMirrored.Rounded.Send,
                                    leadingPlateColor = AppTheme.colorScheme.primary,
                                    showChevron = true,
                                    onClick = onPick,
                                )
                            }
                            if (support.canSend && support.canReceive) ListRowDivider(hasLeadingIcon = true)
                            if (support.canReceive) {
                                PrismListRow(
                                    title = stringResource(R.string.nearby_receive),
                                    subtitle = stringResource(R.string.nearby_be_visible),
                                    leadingIcon = Icons.Rounded.Download,
                                    leadingPlateColor = AppTheme.colorScheme.tertiary,
                                    showChevron = true,
                                    onClick = onReceive,
                                )
                            }
                        }
                    }
                }
                if (ui.stage == ShareStage.SEARCHING) {
                    items(ui.peers, key = { it.id.toString() }) { peer ->
                        GroupedListSection {
                            PrismListRow(
                                title = peer.label(),
                                leadingIcon = Icons.Rounded.Devices,
                                leadingPlateColor = AppTheme.colorScheme.primary,
                                showChevron = true,
                                onClick = { onChoose(peer) },
                            )
                        }
                        Spacer(Modifier.height(AppSpace.space6))
                    }
                }
                val offer = ui.offer
                if (offer != null && ui.stage in listOf(ShareStage.OFFER, ShareStage.SEARCHING, ShareStage.WAITING)) {
                    val files = offer.files
                    item {
                        ListSectionHeader(
                            title = stringResource(R.string.nearby_summary, files.size, FileFormatters.formatBytes(offer.totalBytes)),
                            topPadding = AppSpace.space4,
                        )
                    }
                    itemsIndexed(files) { index, file ->
                        LazyGroupedRowContainer(index, files.size) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpace.space16, vertical = AppSpace.space10),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                            ) {
                                FileTypeBadge(FileCategory.fromFileName(file.name, false), AppSpace.space32)
                                Text(
                                    file.name,
                                    modifier = Modifier.weight(1f),
                                    style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                    color = AppTheme.colorScheme.onSurface,
                                )
                                Text(
                                    FileFormatters.formatBytes(file.size),
                                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                    color = AppTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            ShareActions(ui, onDecision, onRetry, onFolder, onDismiss)
            Spacer(Modifier.height(AppSpace.space16))
        }
    }
}

@Composable
private fun SharePeer.label(): String = "${model.ifBlank { stringResource(R.string.nearby_receiver) }} · $shortId"

@Composable
private fun ShareHeader(ui: QuickShareState) {
    val scheme = AppTheme.colorScheme
    val title = when (ui.stage) {
        ShareStage.HOME -> R.string.nearby_title
        ShareStage.PERMISSIONS, ShareStage.STARTING -> R.string.nearby_preparing
        ShareStage.SEARCHING -> R.string.nearby_searching
        ShareStage.VISIBLE -> R.string.nearby_visible
        ShareStage.CONNECTING -> R.string.nearby_connecting
        ShareStage.WAITING -> R.string.nearby_waiting
        ShareStage.OFFER -> R.string.nearby_incoming
        ShareStage.TRANSFER -> if (ui.sending) R.string.nearby_sending else R.string.nearby_receiving
        ShareStage.FINISHED -> if (ui.sending) R.string.nearby_sent else R.string.nearby_received
        ShareStage.FAILED -> R.string.nearby_failed
    }
    val hint = when (ui.stage) {
        ShareStage.HOME -> R.string.nearby_intro
        ShareStage.SEARCHING -> R.string.nearby_search_hint
        ShareStage.VISIBLE -> if (ui.directAvailable) R.string.nearby_visible_hint else R.string.nearby_lan_only
        ShareStage.CONNECTING -> when (ui.connectStep) {
            ConnectStep.DISCOVERY -> R.string.nearby_finding_hint
            ConnectStep.RECONFIRMED -> R.string.nearby_reconfirmed_hint
            ConnectStep.INVITATION -> R.string.nearby_connect_hint
            ConnectStep.ESTABLISHING -> R.string.nearby_establishing_hint
        }
        ShareStage.WAITING, ShareStage.OFFER -> R.string.nearby_check_code
        ShareStage.TRANSFER -> if (ui.reconnecting) R.string.nearby_reconnecting else R.string.nearby_keep_open
        ShareStage.FAILED -> when {
            ui.connectStep != ConnectStep.INVITATION -> ui.issue?.messageRes
            ui.issue == ShareIssue.TIMEOUT -> R.string.nearby_invitation_timeout
            ui.issue == ShareIssue.CONNECTION -> R.string.nearby_group_failed
            else -> ui.issue?.messageRes
        }
        else -> null
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpace.space24).padding(bottom = AppSpace.space16),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        when (ui.stage) {
            ShareStage.PERMISSIONS, ShareStage.STARTING, ShareStage.CONNECTING, ShareStage.SEARCHING ->
                LoadingIndicator(Modifier.size(AppSpace.space56))
            else -> {
                val glyph = when (ui.stage) {
                    ShareStage.VISIBLE -> Icons.AutoMirrored.Rounded.BluetoothSearching
                    ShareStage.FINISHED -> Icons.Rounded.CheckCircle
                    ShareStage.FAILED -> Icons.Rounded.ErrorOutline
                    else -> Icons.Rounded.WifiTethering
                }
                Box(
                    modifier = Modifier.size(AppSpace.space56).background(
                        if (ui.issue == null) scheme.primaryContainer else scheme.errorContainer, AppShapes.Xl,
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(glyph, null, tint = if (ui.issue == null) scheme.onPrimaryContainer else scheme.onErrorContainer,
                        modifier = Modifier.size(AppSpace.space32))
                }
            }
        }
        Text(
            text = if (ui.stage == ShareStage.OFFER) stringResource(title, ui.offer?.device.orEmpty()) else stringResource(title),
            style = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            textAlign = TextAlign.Center,
            color = scheme.onSurface,
        )
        if (ui.stage != ShareStage.FAILED) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
            ) {
                if (ui.stage == ShareStage.VISIBLE || ui.stage == ShareStage.CONNECTING) {
                    ui.peer?.let { TagBadge(it.label()) }
                }
                ui.route?.let { route ->
                    TagBadge(stringResource(if (route == ShareRoute.LAN) R.string.nearby_lan else R.string.nearby_direct))
                }
                TagBadge(stringResource(R.string.nearby_turbo), icon = Icons.Rounded.Lock)
            }
        }
        if (ui.stage == ShareStage.WAITING || ui.stage == ShareStage.OFFER) {
            Text(
                text = ui.code,
                style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
                color = scheme.primary,
            )
        }
        if (hint != null) ShareCaption(stringResource(hint))
        val offer = ui.offer
        val task = ui.task
        if (ui.stage == ShareStage.TRANSFER && task != null && offer != null) {
            Text(
                text = stringResource(R.string.nearby_progress, ui.index + 1, offer.files.size, offer.files[ui.index].name),
                style = AppText.CALLOUT.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
            )
            WavyMeter(task.progress, Modifier.fillMaxWidth().height(AppSpace.space12))
            ShareCaption("${task.progressPercent}% · ${FileFormatters.formatBytes(task.bytesProcessed)} / " +
                "${FileFormatters.formatBytes(task.totalBytes)} · ${FileFormatters.formatSpeed(task.speedBytesPerSec)}")
        }
        if (ui.stage == ShareStage.FINISHED && offer != null) {
            ShareCaption(stringResource(R.string.nearby_summary, offer.files.size, FileFormatters.formatBytes(offer.totalBytes)))
            if (task != null && task.speedBytesPerSec > 0L) {
                ShareCaption(stringResource(R.string.nearby_average_speed, task.speedBytesPerSec / 1_048_576.0))
            }
        }
        if (ui.stage == ShareStage.FAILED && ui.saved > 0) {
            ShareCaption(stringResource(R.string.nearby_saved_partial, ui.saved))
        }
        if (ui.destination != null && (ui.stage == ShareStage.OFFER || ui.saved > 0)) {
            ShareCaption(stringResource(R.string.nearby_save_to, ui.destination.absolutePath))
        }
    }
}

@Composable
private fun ShareCaption(text: String) {
    Text(
        text, textAlign = TextAlign.Center,
        color = AppTheme.colorScheme.onSurfaceVariant,
        style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
    )
}

@Composable
private fun ShareActions(
    ui: QuickShareState,
    onDecision: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val button = Modifier.fillMaxWidth().heightIn(min = AppSpace.space48)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = AppTheme.spacing.listInsets.margin),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (ui.stage == ShareStage.OFFER) {
            Button(onClick = { onDecision(true) }, modifier = button) { Text(stringResource(R.string.nearby_accept)) }
            TextButton(onClick = { onDecision(false) }) { Text(stringResource(R.string.nearby_decline)) }
            return@Column
        }
        if (ui.stage == ShareStage.FAILED) {
            val settings = when (ui.issue) {
                ShareIssue.PERMISSION -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                ShareIssue.WIFI_OFF -> Intent(Settings.ACTION_WIFI_SETTINGS)
                ShareIssue.BLUETOOTH_OFF -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                ShareIssue.LOCATION_OFF -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                else -> null
            }
            if (settings != null) {
                FilledTonalButton(onClick = {
                    runCatching { context.startActivity(settings) }.onFailure {
                        Toast.makeText(context, R.string.banner_no_app_open, Toast.LENGTH_LONG).show()
                    }
                }, modifier = button) { Text(stringResource(R.string.nearby_settings)) }
            }
            if (ui.issue != ShareIssue.DECLINED && ui.issue != ShareIssue.UNSUPPORTED && ui.saved == 0) {
                Button(onClick = onRetry, modifier = button) { Text(stringResource(R.string.common_retry)) }
            }
        }
        if (ui.saved > 0) {
            Button(onClick = onFolder, modifier = button) { Text(stringResource(R.string.browser_action_open_folder)) }
        }
        val label = when (ui.stage) {
            ShareStage.HOME, ShareStage.FINISHED, ShareStage.FAILED -> return@Column
            ShareStage.TRANSFER -> R.string.nearby_cancel_transfer
            else -> R.string.common_cancel
        }
        TextButton(onClick = onDismiss) { Text(stringResource(label)) }
    }
}
