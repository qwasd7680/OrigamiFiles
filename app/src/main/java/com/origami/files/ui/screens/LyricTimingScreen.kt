package com.origami.files.ui.screens

import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.BannerTone
import com.origami.files.data.FileFormatters
import com.origami.files.media.alignment.AlignmentStorageInfo
import com.origami.files.media.alignment.OnDeviceAlignment
import com.origami.files.ui.components.ConfirmDeleteDialog
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.HeroBackdropLobedShape
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.MorphToggleTile
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.StatusPill
import com.origami.files.ui.components.SubPageTopBar
import com.origami.files.ui.components.TagBadge
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ModelActionState { IDLE, DOWNLOADING, IMPORTING, DELETING }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LyricTimingScreen(
    enabled: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onOpenUrl: (String) -> Unit,
    onShowBanner: (String, BannerTone) -> Unit,
    onBack: () -> Unit,
    bottomPadding: PaddingValues,
    modifier: Modifier = Modifier,
    storageInfoOverride: AlignmentStorageInfo? = null,
) {
    val context = LocalContext.current.applicationContext
    val scheme = AppTheme.colorScheme
    val margin = AppTheme.spacing.listInsets.margin
    val scope = rememberCoroutineScope()
    var info by remember(storageInfoOverride) {
        mutableStateOf(
            storageInfoOverride ?: AlignmentStorageInfo(
                supported = true,
                modelsInstalled = false,
                installedBytes = 0L,
                expectedModelBytes = OnDeviceAlignment.expectedModelBytes,
                cachedTracks = 0,
                cacheBytes = 0L,
                activeAbi = Build.SUPPORTED_64_BIT_ABIS.firstOrNull().orEmpty(),
            ),
        )
    }
    var actionState by remember { mutableStateOf(ModelActionState.IDLE) }
    var progress by remember { mutableFloatStateOf(0f) }
    var step by remember { mutableStateOf(0 to 3) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    suspend fun refresh() {
        if (storageInfoOverride == null) {
            info = withContext(Dispatchers.IO) { OnDeviceAlignment.inspect(context) }
        }
    }
    LaunchedEffect(storageInfoOverride) { refresh() }
    val isBusy = actionState != ModelActionState.IDLE
    val importOk = stringResource(R.string.timing_import_success)
    val downloadOk = stringResource(R.string.timing_download_success)
    val deleteOk = stringResource(R.string.timing_models_removed)
    val cacheOk = stringResource(R.string.timing_cache_cleared)
    val badZipMsg = stringResource(R.string.timing_bad_zip)
    val downloadErrMsg = stringResource(R.string.timing_download_failed)

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        actionState = ModelActionState.IMPORTING
        errorMsg = null
        scope.launch {
            try {
                OnDeviceAlignment.importOffline(context) { context.contentResolver.openInputStream(uri) }
                refresh()
                onShowBanner(importOk, BannerTone.SUCCESS)
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                Log.w("LyricAlignment", "Cannot import offline package", e)
                errorMsg = badZipMsg
            } finally {
                actionState = ModelActionState.IDLE
            }
        }
    }
    val launchZip = { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed")) }
    val startDownload = {
        actionState = ModelActionState.DOWNLOADING
        progress = 0.08f
        step = 0 to 3
        errorMsg = null
        scope.launch {
            try {
                OnDeviceAlignment.downloadModels(context) { d, t ->
                    step = d to t
                    progress = if (t > 0) d.toFloat() / t else 1f
                }
                refresh()
                onShowBanner(downloadOk, BannerTone.SUCCESS)
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                Log.w("LyricAlignment", "Cannot download models", e)
                errorMsg = downloadErrMsg
            } finally {
                actionState = ModelActionState.IDLE
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(
            top = AppSpace.space8,
            bottom = bottomPadding.calculateBottomPadding() + AppSpace.space40,
        ),
    ) {
        item(key = "header") {
            SubPageTopBar(
                title = stringResource(R.string.timing_title),
                onBack = onBack,
                sideMargin = margin,
            )
        }
        item(key = "hero") {
            Spacer(Modifier.height(AppSpace.space6))
            DashboardCard(
                modifier = Modifier.padding(horizontal = margin),
                clipContent = true,
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    HeroBackdropLobedShape(
                        isActive = (enabled && info.supported) || isBusy,
                        modifier = Modifier
                            .size(172.dp)
                            .align(Alignment.TopEnd)
                            .offset(x = 46.dp, y = (-32).dp),
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space16),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space14),
                        ) {
                            val iconGrad = Brush.linearGradient(
                                listOf(
                                    scheme.primaryContainer,
                                    scheme.secondaryContainer.copy(alpha = 0.85f),
                                ),
                            )
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(AppShapes.Lg)
                                    .background(iconGrad)
                                    .border(0.75.dp, scheme.primary.copy(alpha = 0.16f), AppShapes.Lg),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = scheme.onPrimaryContainer,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            FlowRow(
                                modifier = Modifier.weight(1f),
                                itemVerticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
                            ) {
                                Text(
                                    text = stringResource(R.string.timing_hero_title),
                                    style = AppText.TITLE2.style(
                                        emphasized = true,
                                        fontFamily = AppTheme.fontFamily,
                                    ),
                                    color = scheme.onSurface,
                                    maxLines = 2,
                                )
                                when {
                                    !info.supported -> StatusPill(
                                        label = stringResource(R.string.timing_unsupported),
                                        isWarning = true,
                                    )
                                    isBusy -> StatusPill(
                                        label = stringResource(R.string.timing_installing),
                                        isPulsing = true,
                                    )
                                    enabled && info.modelsInstalled -> StatusPill(
                                        label = stringResource(R.string.timing_pill_ready),
                                    )
                                    enabled -> StatusPill(
                                        label = stringResource(R.string.timing_pill_on_demand),
                                        isNeutral = true,
                                    )
                                    else -> StatusPill(
                                        label = stringResource(R.string.timing_state_off),
                                        isNeutral = true,
                                    )
                                }
                            }
                        }
                        LyricTimingLivePreview(active = enabled && info.supported)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(AppShapes.Lg)
                                .background(currentSurfaceColor(SurfaceLevel.INSET))
                                .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.30f), AppShapes.Lg)
                                .padding(horizontal = AppSpace.space14, vertical = AppSpace.space8),
                        ) {
                            if (info.supported) {
                                val switchSub = stringResource(
                                    if (enabled) R.string.timing_master_switch_sub_on else R.string.timing_master_switch_sub_off,
                                )
                                MorphToggleTile(
                                    title = stringResource(R.string.timing_master_switch_title),
                                    subtitle = switchSub,
                                    icon = Icons.Rounded.AutoAwesome,
                                    checked = enabled,
                                    onCheckedChange = onToggleEnabled,
                                    subtitleMaxLines = 2,
                                )
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = AppSpace.space6),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(AppShapes.Md)
                                            .background(AppTheme.status.warningContainer),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = AppTheme.status.warning,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.timing_unsupported_title),
                                            style = AppText.CALLOUT.style(
                                                emphasized = true,
                                                fontFamily = AppTheme.fontFamily,
                                            ),
                                            color = scheme.onSurface,
                                        )
                                        Text(
                                            text = stringResource(R.string.timing_unsupported_desc),
                                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                            color = scheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                        ) {
                            TagBadge(
                                text = stringResource(R.string.timing_chip_languages),
                                textStyle = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                padding = PaddingValues(horizontal = AppSpace.space10, vertical = AppSpace.space4),
                                containerColor = scheme.primaryContainer,
                                contentColor = scheme.onPrimaryContainer,
                            )
                            TagBadge(
                                text = stringResource(R.string.timing_chip_duration),
                                textStyle = AppText.CAPTION1.style(emphasized = false, fontFamily = AppTheme.fontFamily),
                                padding = PaddingValues(horizontal = AppSpace.space10, vertical = AppSpace.space4),
                                containerColor = currentSurfaceColor(SurfaceLevel.INSET),
                                contentColor = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        item(key = "model") {
            val tint = if (info.modelsInstalled) AppTheme.status.success else scheme.primary
            val bg = if (info.modelsInstalled) AppTheme.status.successContainer else scheme.primaryContainer
            ListSectionHeader(title = stringResource(R.string.timing_section_model))
            DashboardCard(modifier = Modifier.padding(horizontal = margin)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space14),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(AppShapes.Md)
                                .background(bg),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isBusy) {
                                LoadingIndicator(modifier = Modifier.size(22.dp), color = tint)
                            } else {
                                Icon(
                                    imageVector = if (info.modelsInstalled) {
                                        Icons.Rounded.CheckCircle
                                    } else {
                                        Icons.Rounded.CloudDownload
                                    },
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
                        ) {
                            Text(
                                text = stringResource(R.string.timing_model_card_title),
                                style = AppText.SUBHEADLINE.style(
                                    emphasized = true,
                                    fontFamily = AppTheme.fontFamily,
                                ),
                                color = scheme.onSurface,
                                maxLines = 3,
                            )
                            val modelSub = if (info.modelsInstalled) {
                                stringResource(
                                    R.string.timing_model_installed_sub,
                                    FileFormatters.formatBytes(info.installedBytes),
                                )
                            } else {
                                stringResource(
                                    R.string.timing_model_missing_sub,
                                    FileFormatters.formatBytes(info.expectedModelBytes),
                                )
                            }
                            Text(
                                text = modelSub,
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    AnimatedContent(
                        targetState = actionState,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        label = "modelAction",
                    ) { state ->
                        when (state) {
                            ModelActionState.DOWNLOADING -> Column(
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.timing_model_downloading_step,
                                            step.first,
                                            step.second,
                                        ),
                                        style = AppText.CAPTION1.style(
                                            emphasized = true,
                                            fontFamily = AppTheme.fontFamily,
                                        ),
                                        color = scheme.onSurface,
                                    )
                                    Text(
                                        text = "${(progress * 100).toInt()}%",
                                        style = AppText.CAPTION1.style(
                                            emphasized = true,
                                            fontFamily = AppTheme.fontFamily,
                                        ),
                                        color = scheme.primary,
                                    )
                                }
                                WavyMeter(progress = progress.coerceIn(0.08f, 1f))
                            }
                            ModelActionState.IMPORTING -> Column(
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            ) {
                                Text(
                                    text = stringResource(R.string.timing_importing),
                                    style = AppText.CAPTION1.style(
                                        emphasized = true,
                                        fontFamily = AppTheme.fontFamily,
                                    ),
                                    color = scheme.onSurface,
                                )
                                WavyMeter(progress = 0.6f)
                            }
                            ModelActionState.DELETING -> Text(
                                text = stringResource(R.string.timing_models_removing),
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                            ModelActionState.IDLE -> Column(
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
                            ) {
                                errorMsg?.takeIf(String::isNotBlank)?.let {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(AppShapes.Md)
                                            .background(AppTheme.status.warningContainer.copy(alpha = 0.7f))
                                            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space8),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = AppTheme.status.warning,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = it,
                                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                            color = AppTheme.status.onWarningContainer,
                                        )
                                    }
                                }
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    maxItemsInEachRow = if (AppTheme.spacing.compactLabels) 1 else 2,
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                    verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                ) {
                                    if (!info.modelsInstalled) {
                                        ActionBtn(
                                            label = stringResource(R.string.timing_download_models),
                                            icon = Icons.Rounded.Download,
                                            enabled = info.supported,
                                            onClick = { startDownload() },
                                            modifier = Modifier.weight(1f),
                                            primary = true,
                                        )
                                        ActionBtn(
                                            label = stringResource(R.string.timing_import_short),
                                            icon = Icons.Rounded.FolderZip,
                                            enabled = info.supported,
                                            onClick = launchZip,
                                            modifier = Modifier.weight(1f),
                                        )
                                    } else {
                                        ActionBtn(
                                            label = stringResource(R.string.timing_reimport_zip),
                                            icon = Icons.Rounded.FolderZip,
                                            enabled = true,
                                            onClick = launchZip,
                                            modifier = Modifier.weight(1f),
                                        )
                                        ActionBtn(
                                            label = stringResource(R.string.timing_remove_models),
                                            icon = Icons.Rounded.DeleteOutline,
                                            enabled = true,
                                            onClick = { confirmDelete = true },
                                            modifier = Modifier.weight(1f),
                                            destructive = true,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(AppSpace.space10))
            GroupedListSection {
                PrismListRow(
                    title = stringResource(R.string.timing_get_offline_zip_title),
                    subtitle = stringResource(R.string.timing_get_offline_zip_sub),
                    leadingIcon = Icons.Rounded.FolderZip,
                    leadingPlateColor = AppAccents.indigo,
                    trailing = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = { onOpenUrl(OnDeviceAlignment.OFFLINE_PACKAGE_URL) },
                )
            }
        }
        item(key = "cache") {
            ListSectionHeader(title = stringResource(R.string.timing_section_cache_policy))
            GroupedListSection {
                val cacheSub = if (info.cachedTracks > 0) {
                    stringResource(
                        R.string.timing_cache_sub_count,
                        info.cachedTracks,
                        FileFormatters.formatBytes(info.cacheBytes),
                    )
                } else {
                    stringResource(R.string.timing_cache_sub_empty)
                }
                PrismListRow(
                    title = stringResource(R.string.timing_cache_title),
                    subtitle = cacheSub,
                    value = if (info.cachedTracks > 0) stringResource(R.string.common_clear) else null,
                    leadingIcon = Icons.Rounded.DeleteSweep,
                    leadingPlateColor = if (info.cachedTracks > 0) AppTheme.status.warning else AppAccents.gray,
                    onClick = { if (info.cachedTracks > 0 && !isBusy) confirmClear = true },
                )
                ListRowDivider(hasLeadingIcon = true)
                PrismListRow(
                    title = stringResource(R.string.timing_nas_policy_title),
                    subtitle = stringResource(R.string.timing_nas_policy_sub),
                    leadingIcon = Icons.Rounded.CloudDone,
                    leadingPlateColor = AppAccents.teal,
                )
                ListRowDivider(hasLeadingIcon = true)
                PrismListRow(
                    title = stringResource(R.string.timing_privacy_title),
                    subtitle = stringResource(R.string.timing_privacy_sub),
                    leadingIcon = Icons.Rounded.Shield,
                    leadingPlateColor = AppAccents.green,
                )
            }
        }
        item(key = "runtime") {
            ListSectionHeader(title = stringResource(R.string.timing_section_runtime))
            GroupedListSection {
                PrismListRow(
                    title = stringResource(R.string.timing_runtime_title),
                    subtitle = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
                        "${info.activeAbi} · ExecuTorch 1.5.1",
                    value = stringResource(
                        if (info.supported) R.string.timing_runtime_ready else R.string.timing_unsupported,
                    ),
                    leadingIcon = Icons.Rounded.Memory,
                    leadingPlateColor = if (info.supported) AppAccents.blue else AppTheme.status.warning,
                )
                ListRowDivider(hasLeadingIcon = true)
                PrismListRow(
                    title = stringResource(R.string.timing_attribution_title),
                    subtitle = stringResource(R.string.timing_attribution_sub),
                    leadingIcon = Icons.Rounded.Info,
                    leadingPlateColor = AppAccents.gray,
                    showChevron = true,
                    onClick = { onOpenUrl(OnDeviceAlignment.UPSTREAM_RELEASE_URL) },
                )
            }
            Spacer(Modifier.height(AppSpace.space16))
        }
    }

    if (confirmClear) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.timing_cache_title),
            message = stringResource(R.string.timing_cache_clear_dialog, info.cachedTracks),
            confirmLabel = stringResource(R.string.common_clear),
            onConfirm = {
                confirmClear = false
                scope.launch {
                    OnDeviceAlignment.clearCache(context)
                    refresh()
                    onShowBanner(cacheOk, BannerTone.SUCCESS)
                }
            },
            onDismiss = { confirmClear = false },
        )
    }
    if (confirmDelete) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.timing_remove_models),
            message = stringResource(R.string.timing_remove_models_dialog),
            confirmLabel = stringResource(R.string.timing_remove_models),
            onConfirm = {
                confirmDelete = false
                actionState = ModelActionState.DELETING
                errorMsg = null
                scope.launch {
                    try {
                        OnDeviceAlignment.deleteModels(context)
                        refresh()
                        onShowBanner(deleteOk, BannerTone.INFO)
                    } finally {
                        actionState = ModelActionState.IDLE
                    }
                }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun ActionBtn(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    primary: Boolean = false,
    destructive: Boolean = false,
) {
    val pad = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    val content: @Composable RowScope.() -> Unit = {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            textAlign = TextAlign.Center,
        )
    }
    when {
        primary -> Button(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = AppShapes.Full,
            contentPadding = pad,
            content = content,
        )
        destructive -> OutlinedButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = AppShapes.Full,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = AppTheme.status.destructive),
            contentPadding = pad,
            content = content,
        )
        else -> FilledTonalButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            shape = AppShapes.Full,
            contentPadding = pad,
            content = content,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LyricTimingLivePreview(active: Boolean) {
    val scheme = AppTheme.colorScheme
    val sample = stringResource(R.string.timing_preview_sample)
    val tokens = remember(sample) { sample.split('|').filter(String::isNotEmpty).ifEmpty { listOf(sample) } }
    val sweep = if (active && !AppTheme.reducedMotion) {
        rememberInfiniteTransition(label = "karaokePreview").animateFloat(
            initialValue = 0f,
            targetValue = tokens.size + 1.2f,
            animationSpec = infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Restart),
            label = "karaokeSweep",
        ).value
    } else if (active) {
        tokens.size * 0.5f
    } else {
        -1f
    }
    val inset = currentSurfaceColor(SurfaceLevel.INSET)
    val brush = Brush.linearGradient(
        if (active) {
            listOf(
                scheme.primaryContainer.copy(alpha = if (AppTheme.isDark) 0.42f else 0.55f),
                scheme.secondaryContainer.copy(alpha = if (AppTheme.isDark) 0.28f else 0.42f),
            )
        } else {
            listOf(inset, inset)
        },
    )
    val border by animateColorAsState(
        targetValue = if (active) scheme.primary.copy(alpha = 0.28f) else scheme.outlineVariant.copy(alpha = 0.28f),
        animationSpec = tween(260),
        label = "previewBorder",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.Lg)
            .background(brush)
            .border(0.75.dp, border, AppShapes.Lg)
            .padding(horizontal = AppSpace.space16, vertical = AppSpace.space14),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.height(14.dp),
                ) {
                    listOf(0.55f, 1.0f, 0.72f).forEachIndexed { i, base ->
                        val f = if (active) {
                            0.35f + 0.65f * ((sin(sweep * 2.2 + i * 1.3).toFloat() + 1f) * 0.5f)
                        } else {
                            base * 0.45f
                        }
                        Box(
                            modifier = Modifier
                                .width(2.5.dp)
                                .height((14f * f).dp.coerceAtLeast(3.dp))
                                .clip(AppShapes.Full)
                                .background(
                                    if (active) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.45f),
                                ),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.timing_preview_label),
                    style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = if (active) scheme.primary else scheme.onSurfaceVariant,
                )
            }
            Text(
                text = if (active) "00:01.24 · NLA v3" else "LRC / TXT",
                style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
        ) {
            tokens.forEachIndexed { idx, token ->
                val p = (sweep - idx).coerceIn(0f, 1f)
                val curr = active && sweep >= idx && sweep < idx + 1f
                val sung = active && sweep >= idx + 1f
                val tokenColor = when {
                    !active -> scheme.onSurfaceVariant.copy(alpha = 0.65f)
                    curr -> scheme.primary
                    sung -> scheme.onSurface
                    else -> scheme.onSurface.copy(alpha = 0.36f)
                }
                Text(
                    text = token,
                    style = AppText.TITLE3.style(
                        emphasized = true,
                        fontFamily = AppTheme.fontFamily,
                    ).copy(fontWeight = if (curr) FontWeight.Bold else FontWeight.SemiBold),
                    color = tokenColor,
                    modifier = Modifier.graphicsLayer {
                        translationY = when {
                            curr -> -sin(p * PI).toFloat() * 4f
                            sung -> -1.5f
                            else -> 0f
                        }
                        val s = if (curr) 1f + 0.05f * sin(p * PI).toFloat() else 1f
                        scaleX = s
                        scaleY = s
                    },
                )
            }
        }
    }
}
