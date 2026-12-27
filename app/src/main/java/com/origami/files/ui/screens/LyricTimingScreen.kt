package com.origami.files.ui.screens

import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*
import kotlinx.coroutines.*
import kotlin.math.PI
import kotlin.math.sin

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
    var info by remember(storageInfoOverride) { mutableStateOf(storageInfoOverride ?: AlignmentStorageInfo(true, false, 0L, OnDeviceAlignment.expectedModelBytes, 0, 0L, Build.SUPPORTED_64_BIT_ABIS.firstOrNull().orEmpty())) }
    var actionState by remember { mutableStateOf(ModelActionState.IDLE) }; var progress by remember { mutableFloatStateOf(0f) }
    var step by remember { mutableStateOf(0 to 3) }; var errorMsg by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }; var confirmDelete by remember { mutableStateOf(false) }

    suspend fun refresh() { if (storageInfoOverride == null) info = withContext(Dispatchers.IO) { OnDeviceAlignment.inspect(context) } }
    LaunchedEffect(storageInfoOverride) { refresh() }
    val isBusy = actionState != ModelActionState.IDLE
    val importOk = stringResource(R.string.timing_import_success); val downloadOk = stringResource(R.string.timing_download_success)
    val deleteOk = stringResource(R.string.timing_models_removed); val cacheOk = stringResource(R.string.timing_cache_cleared)
    val badZipMsg = stringResource(R.string.timing_bad_zip); val downloadErrMsg = stringResource(R.string.timing_download_failed)

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        actionState = ModelActionState.IMPORTING; errorMsg = null
        scope.launch {
            try { OnDeviceAlignment.importOffline(context) { context.contentResolver.openInputStream(uri) }; refresh(); onShowBanner(importOk, BannerTone.SUCCESS) }
            catch (c: CancellationException) { throw c }
            catch (e: Exception) { Log.w("LyricAlignment", "Cannot import offline package", e); errorMsg = badZipMsg }
            finally { actionState = ModelActionState.IDLE }
        }
    }
    val launchZip = { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed")) }
    val startDownload = {
        actionState = ModelActionState.DOWNLOADING; progress = 0.08f; step = 0 to 3; errorMsg = null
        scope.launch {
            try {
                OnDeviceAlignment.downloadModels(context) { d, t -> step = d to t; progress = if (t > 0) d.toFloat() / t else 1f }
                refresh(); onShowBanner(downloadOk, BannerTone.SUCCESS)
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) { Log.w("LyricAlignment", "Cannot download models", e); errorMsg = downloadErrMsg }
            finally { actionState = ModelActionState.IDLE }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(top = AppSpace.space8, bottom = bottomPadding.calculateBottomPadding() + AppSpace.space40),
    ) {
        item(key = "header") { SubPageTopBar(stringResource(R.string.timing_title), onBack, sideMargin = margin) }
        item(key = "hero") {
            Spacer(Modifier.height(AppSpace.space6))
            DashboardCard(Modifier.padding(horizontal = margin), clipContent = true) {
                Box(Modifier.fillMaxWidth()) {
                    HeroBackdropLobedShape((enabled && info.supported) || isBusy, Modifier.size(172.dp).align(Alignment.TopEnd).offset(x = 46.dp, y = (-32).dp))
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpace.space16)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space14)) {
                            Box(
                                Modifier.size(56.dp).clip(AppShapes.Lg).background(Brush.linearGradient(listOf(scheme.primaryContainer, scheme.secondaryContainer.copy(alpha = 0.85f)))).border(0.75.dp, scheme.primary.copy(alpha = 0.16f), AppShapes.Lg),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.GraphicEq, null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(30.dp)) }
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                                Text(stringResource(R.string.timing_hero_title), style = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                when {
                                    !info.supported -> StatusPill(stringResource(R.string.timing_unsupported), isWarning = true)
                                    isBusy -> StatusPill(stringResource(R.string.timing_installing), isPulsing = true)
                                    enabled && info.modelsInstalled -> StatusPill(stringResource(R.string.timing_pill_ready))
                                    enabled -> StatusPill(stringResource(R.string.timing_pill_on_demand), isNeutral = true)
                                    else -> StatusPill(stringResource(R.string.timing_state_off), isNeutral = true)
                                }
                            }
                        }
                        LyricTimingLivePreview(enabled && info.supported)
                        Box(
                            Modifier.fillMaxWidth().clip(AppShapes.Lg).background(currentSurfaceColor(SurfaceLevel.INSET))
                                .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.30f), AppShapes.Lg).padding(horizontal = AppSpace.space14, vertical = AppSpace.space8),
                        ) {
                            if (info.supported) {
                                MorphToggleTile(stringResource(R.string.timing_master_switch_title), stringResource(if (enabled) R.string.timing_master_switch_sub_on else R.string.timing_master_switch_sub_off), Icons.Rounded.AutoAwesome, enabled, onToggleEnabled, subtitleMaxLines = 2)
                            } else {
                                Row(Modifier.fillMaxWidth().padding(vertical = AppSpace.space6), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                                    Box(Modifier.size(44.dp).clip(AppShapes.Md).background(AppTheme.status.warningContainer), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.WarningAmber, null, tint = AppTheme.status.warning, modifier = Modifier.size(22.dp)) }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
                                        Text(stringResource(R.string.timing_unsupported_title), style = AppText.CALLOUT.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
                                        Text(stringResource(R.string.timing_unsupported_desc), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8), verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                            TagBadge(stringResource(R.string.timing_chip_languages), containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer)
                            TagBadge(stringResource(R.string.timing_chip_duration), containerColor = currentSurfaceColor(SurfaceLevel.INSET), contentColor = scheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item(key = "model") {
            val tint = if (info.modelsInstalled) AppTheme.status.success else scheme.primary
            val bg = if (info.modelsInstalled) AppTheme.status.successContainer else scheme.primaryContainer
            ListSectionHeader(title = stringResource(R.string.timing_section_model))
            DashboardCard(Modifier.padding(horizontal = margin)) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpace.space14)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                        Box(Modifier.size(42.dp).clip(AppShapes.Md).background(bg), contentAlignment = Alignment.Center) {
                            if (isBusy) LoadingIndicator(Modifier.size(22.dp), color = tint)
                            else Icon(if (info.modelsInstalled) Icons.Rounded.CheckCircle else Icons.Rounded.CloudDownload, null, tint = tint, modifier = Modifier.size(22.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
                            Text(stringResource(R.string.timing_model_card_title), style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (info.modelsInstalled) stringResource(R.string.timing_model_installed_sub, FileFormatters.formatBytes(info.installedBytes)) else stringResource(R.string.timing_model_missing_sub, FileFormatters.formatBytes(info.expectedModelBytes)), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    AnimatedContent(actionState, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "modelAction") { state ->
                        when (state) {
                            ModelActionState.DOWNLOADING -> Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(stringResource(R.string.timing_model_downloading_step, step.first, step.second), style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
                                    Text("${(progress * 100).toInt()}%", style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.primary)
                                }
                                WavyMeter(progress.coerceIn(0.08f, 1f))
                            }
                            ModelActionState.IMPORTING -> Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                                Text(stringResource(R.string.timing_importing), style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
                                WavyMeter(0.6f)
                            }
                            ModelActionState.DELETING -> Text(stringResource(R.string.timing_models_removing), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                            ModelActionState.IDLE -> Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                                errorMsg?.takeIf(String::isNotBlank)?.let {
                                    Row(Modifier.fillMaxWidth().clip(AppShapes.Md).background(AppTheme.status.warningContainer.copy(alpha = 0.7f)).padding(horizontal = AppSpace.space12, vertical = AppSpace.space8), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                                        Icon(Icons.Rounded.WarningAmber, null, tint = AppTheme.status.warning, modifier = Modifier.size(16.dp))
                                        Text(it, style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = AppTheme.status.onWarningContainer)
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                                    if (!info.modelsInstalled) {
                                        ActionBtn(stringResource(R.string.timing_download_models), Icons.Rounded.Download, info.supported, { startDownload() }, Modifier.weight(1f), primary = true)
                                        ActionBtn(stringResource(R.string.timing_import_short), Icons.Rounded.FolderZip, info.supported, launchZip, Modifier.weight(1f))
                                    } else {
                                        ActionBtn(stringResource(R.string.timing_reimport_zip), Icons.Rounded.FolderZip, true, launchZip, Modifier.weight(1f))
                                        ActionBtn(stringResource(R.string.timing_remove_models), Icons.Rounded.DeleteOutline, true, { confirmDelete = true }, Modifier.weight(1f), destructive = true)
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
                    stringResource(R.string.timing_get_offline_zip_title), subtitle = stringResource(R.string.timing_get_offline_zip_sub),
                    leadingIcon = Icons.Rounded.FolderZip, leadingPlateColor = AppAccents.indigo,
                    trailing = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) },
                    onClick = { onOpenUrl(OnDeviceAlignment.OFFLINE_PACKAGE_URL) },
                )
            }
        }
        item(key = "cache") {
            ListSectionHeader(title = stringResource(R.string.timing_section_cache_policy))
            GroupedListSection {
                PrismListRow(
                    stringResource(R.string.timing_cache_title),
                    subtitle = if (info.cachedTracks > 0) stringResource(R.string.timing_cache_sub_count, info.cachedTracks, FileFormatters.formatBytes(info.cacheBytes)) else stringResource(R.string.timing_cache_sub_empty),
                    value = if (info.cachedTracks > 0) stringResource(R.string.common_clear) else null,
                    leadingIcon = Icons.Rounded.DeleteSweep, leadingPlateColor = if (info.cachedTracks > 0) AppTheme.status.warning else AppAccents.gray,
                    onClick = { if (info.cachedTracks > 0 && !isBusy) confirmClear = true },
                )
                ListRowDivider(); PrismListRow(stringResource(R.string.timing_nas_policy_title), subtitle = stringResource(R.string.timing_nas_policy_sub), leadingIcon = Icons.Rounded.CloudDone, leadingPlateColor = AppAccents.teal)
                ListRowDivider(); PrismListRow(stringResource(R.string.timing_privacy_title), subtitle = stringResource(R.string.timing_privacy_sub), leadingIcon = Icons.Rounded.Shield, leadingPlateColor = AppAccents.green)
            }
        }
        item(key = "runtime") {
            ListSectionHeader(title = stringResource(R.string.timing_section_runtime))
            GroupedListSection {
                PrismListRow(
                    stringResource(R.string.timing_runtime_title),
                    subtitle = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${info.activeAbi} · ExecuTorch 1.5.1",
                    value = stringResource(if (info.supported) R.string.timing_runtime_ready else R.string.timing_unsupported),
                    leadingIcon = Icons.Rounded.Memory, leadingPlateColor = if (info.supported) AppAccents.blue else AppTheme.status.warning,
                )
                ListRowDivider()
                PrismListRow(stringResource(R.string.timing_attribution_title), subtitle = stringResource(R.string.timing_attribution_sub), leadingIcon = Icons.Rounded.Info, leadingPlateColor = AppAccents.gray, showChevron = true, onClick = { onOpenUrl(OnDeviceAlignment.UPSTREAM_RELEASE_URL) })
            }
            Spacer(Modifier.height(AppSpace.space16))
        }
    }

    if (confirmClear) ConfirmDeleteDialog(stringResource(R.string.timing_cache_title), stringResource(R.string.timing_cache_clear_dialog, info.cachedTracks), stringResource(R.string.common_clear), { confirmClear = false; scope.launch { OnDeviceAlignment.clearCache(context); refresh(); onShowBanner(cacheOk, BannerTone.SUCCESS) } }, { confirmClear = false })
    if (confirmDelete) ConfirmDeleteDialog(stringResource(R.string.timing_remove_models), stringResource(R.string.timing_remove_models_dialog), stringResource(R.string.timing_remove_models), { confirmDelete = false; actionState = ModelActionState.DELETING; errorMsg = null; scope.launch { try { OnDeviceAlignment.deleteModels(context); refresh(); onShowBanner(deleteOk, BannerTone.INFO) } finally { actionState = ModelActionState.IDLE } } }, { confirmDelete = false })
}

@Composable
private fun ActionBtn(label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit, modifier: Modifier, primary: Boolean = false, destructive: Boolean = false) {
    val pad = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    val content: @Composable RowScope.() -> Unit = {
        Icon(icon, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
        Text(label, style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    when {
        primary -> Button(onClick, modifier, enabled, shape = AppShapes.Full, contentPadding = pad, content = content)
        destructive -> OutlinedButton(onClick, modifier, enabled, shape = AppShapes.Full, colors = ButtonDefaults.outlinedButtonColors(contentColor = AppTheme.status.destructive), contentPadding = pad, content = content)
        else -> FilledTonalButton(onClick, modifier, enabled, shape = AppShapes.Full, contentPadding = pad, content = content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LyricTimingLivePreview(active: Boolean) {
    val scheme = AppTheme.colorScheme
    val sample = stringResource(R.string.timing_preview_sample)
    val tokens = remember(sample) { sample.split('|').filter(String::isNotEmpty).ifEmpty { listOf(sample) } }
    val sweep = if (active) rememberInfiniteTransition(label = "k").animateFloat(0f, tokens.size + 1.2f, infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Restart), label = "s").value else -1f
    val inset = currentSurfaceColor(SurfaceLevel.INSET)
    val brush = Brush.linearGradient(if (active) listOf(scheme.primaryContainer.copy(alpha = if (AppTheme.isDark) 0.42f else 0.55f), scheme.secondaryContainer.copy(alpha = if (AppTheme.isDark) 0.28f else 0.42f)) else listOf(inset, inset))
    val border by animateColorAsState(if (active) scheme.primary.copy(alpha = 0.28f) else scheme.outlineVariant.copy(alpha = 0.28f), tween(260), label = "b")
    Column(Modifier.fillMaxWidth().clip(AppShapes.Lg).background(brush).border(0.75.dp, border, AppShapes.Lg).padding(horizontal = AppSpace.space16, vertical = AppSpace.space14), verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.height(14.dp)) {
                    listOf(0.55f, 1.0f, 0.72f).forEachIndexed { i, base ->
                        val f = if (active) 0.35f + 0.65f * ((sin(sweep * 2.2 + i * 1.3).toFloat() + 1f) * 0.5f) else base * 0.45f
                        Box(Modifier.width(2.5.dp).height((14f * f).dp.coerceAtLeast(3.dp)).clip(AppShapes.Full).background(if (active) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.45f)))
                    }
                }
                Text(stringResource(R.string.timing_preview_label), style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = if (active) scheme.primary else scheme.onSurfaceVariant)
            }
            Text(if (active) "00:01.24 · NLA v3" else "LRC / TXT", style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant.copy(alpha = 0.85f))
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space4), verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
            tokens.forEachIndexed { idx, token ->
                val p = (sweep - idx).coerceIn(0f, 1f)
                val curr = active && sweep >= idx && sweep < idx + 1f
                val sung = active && sweep >= idx + 1f
                Text(
                    token,
                    style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily).copy(fontWeight = if (curr) FontWeight.Bold else FontWeight.SemiBold),
                    color = when { !active -> scheme.onSurfaceVariant.copy(alpha = 0.65f); curr -> scheme.primary; sung -> scheme.onSurface; else -> scheme.onSurface.copy(alpha = 0.36f) },
                    modifier = Modifier.graphicsLayer {
                        translationY = if (curr) -sin(p * PI).toFloat() * 4f else if (sung) -1.5f else 0f
                        val s = if (curr) 1f + 0.05f * sin(p * PI).toFloat() else 1f; scaleX = s; scaleY = s
                    },
                )
            }
        }
    }
}
