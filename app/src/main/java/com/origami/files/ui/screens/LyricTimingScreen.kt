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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.BannerTone
import com.origami.files.data.FileFormatters
import com.origami.files.media.alignment.AlignmentStorageInfo
import com.origami.files.media.alignment.OnDeviceAlignment
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.HeroBackdropLobedShape
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.MorphToggleTile
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.StatusPill
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

private enum class ModelActionState {
    IDLE,
    DOWNLOADING,
    IMPORTING,
    DELETING,
}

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
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val scope = rememberCoroutineScope()

    var storageInfo by remember(storageInfoOverride) {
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
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var downloadStep by remember { mutableStateOf(0 to 3) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var showDeleteModelDialog by remember { mutableStateOf(false) }

    suspend fun refreshStorage() {
        if (storageInfoOverride != null) return
        storageInfo = withContext(Dispatchers.IO) { OnDeviceAlignment.inspect(context) }
    }

    LaunchedEffect(storageInfoOverride) {
        refreshStorage()
    }

    val isBusy = actionState != ModelActionState.IDLE
    val importSuccessMsg = stringResource(R.string.timing_import_success)
    val downloadSuccessMsg = stringResource(R.string.timing_download_success)
    val deleteModelSuccessMsg = stringResource(R.string.timing_models_removed)
    val cacheClearedMsg = stringResource(R.string.timing_cache_cleared)
    val badZipMsg = stringResource(R.string.timing_bad_zip)
    val downloadFailedMsg = stringResource(R.string.timing_download_failed)

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        actionState = ModelActionState.IMPORTING
        actionError = null
        scope.launch {
            try {
                OnDeviceAlignment.importOffline(context) { context.contentResolver.openInputStream(uri) }
                refreshStorage()
                onShowBanner(importSuccessMsg, BannerTone.SUCCESS)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("LyricAlignment", "Cannot import offline package", error)
                actionError = badZipMsg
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
        // Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = spacing.listInsets.margin, vertical = AppSpace.space8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
            ) {
                GlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    onClick = onBack,
                )
                Text(
                    text = stringResource(R.string.timing_title),
                    style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
            }
        }

        // Hero Card: Identity + Live Karaoke Preview + Morph Toggle + Capability Pills
        item {
            Spacer(Modifier.height(AppSpace.space6))
            DashboardCard(
                modifier = Modifier.padding(horizontal = spacing.listInsets.margin),
                clipContent = true,
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    HeroBackdropLobedShape(
                        isActive = (enabled && storageInfo.supported) || isBusy,
                        modifier = Modifier
                            .size(172.dp)
                            .align(Alignment.TopEnd)
                            .offset(x = 46.dp, y = (-32).dp),
                    )

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space16),
                    ) {
                        // Top identity + status badge
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space14),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(AppShapes.Lg)
                                    .background(
                                        Brush.linearGradient(
                                            colors = listOf(
                                                scheme.primaryContainer,
                                                scheme.secondaryContainer.copy(alpha = 0.85f),
                                            ),
                                        ),
                                    )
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
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                ) {
                                    Text(
                                        text = stringResource(R.string.timing_hero_title),
                                        style = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    when {
                                        !storageInfo.supported -> StatusPill(
                                            label = stringResource(R.string.timing_unsupported),
                                            isWarning = true,
                                        )
                                        isBusy -> StatusPill(
                                            label = stringResource(R.string.timing_installing),
                                            isPulsing = true,
                                        )
                                        enabled && storageInfo.modelsInstalled -> StatusPill(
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
                                Text(
                                    text = stringResource(R.string.timing_hero_subtitle),
                                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        // Live animated karaoke preview capsule
                        LyricTimingLivePreview(
                            active = enabled && storageInfo.supported,
                        )

                        // Expressive master toggle panel
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(AppShapes.Lg)
                                .background(currentSurfaceColor(SurfaceLevel.INSET))
                                .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.30f), AppShapes.Lg)
                                .padding(horizontal = AppSpace.space14, vertical = AppSpace.space8),
                        ) {
                            if (storageInfo.supported) {
                                MorphToggleTile(
                                    title = stringResource(R.string.timing_master_switch_title),
                                    subtitle = stringResource(
                                        if (enabled) R.string.timing_master_switch_sub_on
                                        else R.string.timing_master_switch_sub_off,
                                    ),
                                    icon = Icons.Rounded.AutoAwesome,
                                    checked = enabled,
                                    onCheckedChange = onToggleEnabled,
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
                                            style = AppText.CALLOUT.style(emphasized = true, fontFamily = AppTheme.fontFamily),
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

                        // Capability pills
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                        ) {
                            TimingMetaPill(text = stringResource(R.string.timing_chip_sources), emphasized = true)
                            TimingMetaPill(text = stringResource(R.string.timing_chip_languages))
                            TimingMetaPill(text = stringResource(R.string.timing_chip_duration))
                            TimingMetaPill(text = stringResource(R.string.timing_chip_nas_limit))
                            TimingMetaPill(text = stringResource(R.string.timing_chip_non_destructive))
                        }
                    }
                }
            }
        }

        // Model Package Section
        item {
            ListSectionHeader(title = stringResource(R.string.timing_section_model))
            DashboardCard(
                modifier = Modifier.padding(horizontal = spacing.listInsets.margin),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space14),
                ) {
                    val modelTint = when {
                        storageInfo.modelsInstalled -> AppTheme.status.success
                        else -> scheme.primary
                    }
                    val modelBg = when {
                        storageInfo.modelsInstalled -> AppTheme.status.successContainer
                        else -> scheme.primaryContainer
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(AppShapes.Md)
                                .background(modelBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.4.dp,
                                    color = modelTint,
                                )
                            } else {
                                Icon(
                                    imageVector = if (storageInfo.modelsInstalled) Icons.Rounded.CheckCircle else Icons.Rounded.CloudDownload,
                                    contentDescription = null,
                                    tint = modelTint,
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
                                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (storageInfo.modelsInstalled) {
                                    stringResource(
                                        R.string.timing_model_installed_sub,
                                        FileFormatters.formatBytes(storageInfo.installedBytes),
                                    )
                                } else {
                                    stringResource(
                                        R.string.timing_model_missing_sub,
                                        FileFormatters.formatBytes(storageInfo.expectedModelBytes),
                                    )
                                },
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
                        label = "modelActionProgress",
                    ) { busyState ->
                        when (busyState) {
                            ModelActionState.DOWNLOADING -> {
                                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = stringResource(
                                                R.string.timing_model_downloading_step,
                                                downloadStep.first,
                                                downloadStep.second,
                                            ),
                                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                            color = scheme.onSurface,
                                        )
                                        Text(
                                            text = "${(downloadProgress * 100).toInt()}%",
                                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                            color = scheme.primary,
                                        )
                                    }
                                    WavyMeter(progress = downloadProgress.coerceIn(0.08f, 1f))
                                }
                            }
                            ModelActionState.IMPORTING -> {
                                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                                    Text(
                                        text = stringResource(R.string.timing_importing),
                                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurface,
                                    )
                                    WavyMeter(progress = 0.6f)
                                }
                            }
                            ModelActionState.DELETING -> {
                                Text(
                                    text = stringResource(R.string.timing_models_removing),
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                            ModelActionState.IDLE -> {
                                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                                    if (!actionError.isNullOrBlank()) {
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
                                                text = actionError.orEmpty(),
                                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                                color = AppTheme.status.onWarningContainer,
                                            )
                                        }
                                    }

                                    if (!storageInfo.modelsInstalled) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                        ) {
                                            Button(
                                                onClick = {
                                                    actionState = ModelActionState.DOWNLOADING
                                                    downloadProgress = 0.08f
                                                    downloadStep = 0 to 3
                                                    actionError = null
                                                    scope.launch {
                                                        try {
                                                            OnDeviceAlignment.downloadModels(context) { done, total ->
                                                                downloadStep = done to total
                                                                downloadProgress = if (total > 0) done.toFloat() / total.toFloat() else 1f
                                                            }
                                                            refreshStorage()
                                                            onShowBanner(downloadSuccessMsg, BannerTone.SUCCESS)
                                                        } catch (cancelled: CancellationException) {
                                                            throw cancelled
                                                        } catch (error: Exception) {
                                                            Log.w("LyricAlignment", "Cannot download models", error)
                                                            actionError = downloadFailedMsg
                                                        } finally {
                                                            actionState = ModelActionState.IDLE
                                                        }
                                                    }
                                                },
                                                enabled = storageInfo.supported,
                                                shape = AppShapes.Full,
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = stringResource(R.string.timing_download_models),
                                                    style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            FilledTonalButton(
                                                onClick = {
                                                    zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed"))
                                                },
                                                enabled = storageInfo.supported,
                                                shape = AppShapes.Full,
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Icon(Icons.Rounded.FolderZip, null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = stringResource(R.string.timing_import_short),
                                                    style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                                        ) {
                                            FilledTonalButton(
                                                onClick = {
                                                    zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed"))
                                                },
                                                shape = AppShapes.Full,
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Icon(Icons.Rounded.FolderZip, null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = stringResource(R.string.timing_reimport_zip),
                                                    style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = { showDeleteModelDialog = true },
                                                shape = AppShapes.Full,
                                                colors = ButtonDefaults.outlinedButtonColors(
                                                    contentColor = AppTheme.status.destructive,
                                                ),
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Icon(Icons.Rounded.DeleteOutline, null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = stringResource(R.string.timing_remove_models),
                                                    style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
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

        // Cache & How It Works
        item {
            ListSectionHeader(title = stringResource(R.string.timing_section_cache_policy))
            GroupedListSection {
                PrismListRow(
                    title = stringResource(R.string.timing_cache_title),
                    subtitle = if (storageInfo.cachedTracks > 0) {
                        stringResource(
                            R.string.timing_cache_sub_count,
                            storageInfo.cachedTracks,
                            FileFormatters.formatBytes(storageInfo.cacheBytes),
                        )
                    } else {
                        stringResource(R.string.timing_cache_sub_empty)
                    },
                    value = if (storageInfo.cachedTracks > 0) stringResource(R.string.common_clear) else null,
                    leadingIcon = Icons.Rounded.DeleteSweep,
                    leadingPlateColor = if (storageInfo.cachedTracks > 0) AppTheme.status.warning else AppAccents.gray,
                    onClick = {
                        if (storageInfo.cachedTracks > 0 && !isBusy) showClearCacheDialog = true
                    },
                )
                ListRowDivider()
                PrismListRow(
                    title = stringResource(R.string.timing_nas_policy_title),
                    subtitle = stringResource(R.string.timing_nas_policy_sub),
                    leadingIcon = Icons.Rounded.CloudDone,
                    leadingPlateColor = AppAccents.teal,
                )
                ListRowDivider()
                PrismListRow(
                    title = stringResource(R.string.timing_privacy_title),
                    subtitle = stringResource(R.string.timing_privacy_sub),
                    leadingIcon = Icons.Rounded.Shield,
                    leadingPlateColor = AppAccents.green,
                )
            }
        }

        // Runtime & Attribution
        item {
            ListSectionHeader(title = stringResource(R.string.timing_section_runtime))
            GroupedListSection {
                PrismListRow(
                    title = stringResource(R.string.timing_runtime_title),
                    subtitle = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${storageInfo.activeAbi} · ExecuTorch 1.5.1",
                    value = stringResource(
                        if (storageInfo.supported) R.string.timing_runtime_ready
                        else R.string.timing_unsupported,
                    ),
                    leadingIcon = Icons.Rounded.Memory,
                    leadingPlateColor = if (storageInfo.supported) AppAccents.blue else AppTheme.status.warning,
                )
                ListRowDivider()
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

    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            shape = AppShapes.Alert,
            title = { Text(stringResource(R.string.timing_cache_title)) },
            text = { Text(stringResource(R.string.timing_cache_clear_dialog, storageInfo.cachedTracks)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearCacheDialog = false
                        scope.launch {
                            OnDeviceAlignment.clearCache(context)
                            refreshStorage()
                            onShowBanner(cacheClearedMsg, BannerTone.SUCCESS)
                        }
                    },
                ) {
                    Text(stringResource(R.string.common_clear), color = AppTheme.status.destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (showDeleteModelDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteModelDialog = false },
            shape = AppShapes.Alert,
            title = { Text(stringResource(R.string.timing_remove_models)) },
            text = { Text(stringResource(R.string.timing_remove_models_dialog)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteModelDialog = false
                        actionState = ModelActionState.DELETING
                        actionError = null
                        scope.launch {
                            try {
                                OnDeviceAlignment.deleteModels(context)
                                refreshStorage()
                                onShowBanner(deleteModelSuccessMsg, BannerTone.INFO)
                            } finally {
                                actionState = ModelActionState.IDLE
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.timing_remove_models), color = AppTheme.status.destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteModelDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun LyricTimingLivePreview(
    active: Boolean,
) {
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val sampleLine = stringResource(R.string.timing_preview_sample)
    val tokens = remember(sampleLine) {
        sampleLine.split('|').filter { it.isNotEmpty() }.ifEmpty { listOf(sampleLine) }
    }
    val sweep = if (active) {
        val transition = rememberInfiniteTransition(label = "karaokePreview")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = tokens.size.toFloat() + 1.2f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "karaokeSweep",
        ).value
    } else {
        -1f
    }

    val containerBrush = Brush.linearGradient(
        colors = if (active) {
            listOf(
                scheme.primaryContainer.copy(alpha = if (isDark) 0.42f else 0.55f),
                scheme.secondaryContainer.copy(alpha = if (isDark) 0.28f else 0.42f),
            )
        } else {
            val inset = currentSurfaceColor(SurfaceLevel.INSET)
            listOf(inset, inset)
        },
    )
    val borderColor by animateColorAsState(
        targetValue = if (active) scheme.primary.copy(alpha = 0.28f) else scheme.outlineVariant.copy(alpha = 0.28f),
        animationSpec = tween(260),
        label = "previewBorder",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.Lg)
            .background(containerBrush)
            .border(0.75.dp, borderColor, AppShapes.Lg)
            .padding(horizontal = AppSpace.space16, vertical = AppSpace.space14),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
            ) {
                MiniWaveformBars(active = active, phase = sweep)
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
                val tokenProgress = (sweep - idx).coerceIn(0f, 1f)
                val isCurrent = active && sweep >= idx && sweep < idx + 1f
                val isSung = active && sweep >= idx + 1f
                val liftPx = if (isCurrent) {
                    -sin(tokenProgress * PI).toFloat() * 4f
                } else if (isSung) {
                    -1.5f
                } else {
                    0f
                }
                val textColor = when {
                    !active -> scheme.onSurfaceVariant.copy(alpha = 0.65f)
                    isCurrent -> scheme.primary
                    isSung -> scheme.onSurface
                    else -> scheme.onSurface.copy(alpha = 0.36f)
                }
                Text(
                    text = token,
                    style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily).copy(
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                    ),
                    color = textColor,
                    modifier = Modifier.graphicsLayer {
                        translationY = liftPx
                        val s = if (isCurrent) 1f + 0.05f * sin(tokenProgress * PI).toFloat() else 1f
                        scaleX = s
                        scaleY = s
                    },
                )
            }
        }
    }
}

@Composable
private fun MiniWaveformBars(
    active: Boolean,
    phase: Float,
) {
    val scheme = AppTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.height(14.dp),
    ) {
        val heights = listOf(0.55f, 1.0f, 0.72f)
        heights.forEachIndexed { i, base ->
            val factor = if (active) {
                0.35f + 0.65f * ((sin((phase * 2.2 + i * 1.3)).toFloat() + 1f) * 0.5f)
            } else {
                base * 0.45f
            }
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height((14f * factor).dp.coerceAtLeast(3.dp))
                    .clip(AppShapes.Full)
                    .background(if (active) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.45f)),
            )
        }
    }
}

@Composable
private fun TimingMetaPill(
    text: String,
    emphasized: Boolean = false,
) {
    val scheme = AppTheme.colorScheme
    val bg = if (emphasized) scheme.primaryContainer else currentSurfaceColor(SurfaceLevel.INSET)
    val fg = if (emphasized) scheme.onPrimaryContainer else scheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = AppText.CAPTION1.style(emphasized = emphasized, fontFamily = AppTheme.fontFamily),
            color = fg,
            maxLines = 1,
        )
    }
}
