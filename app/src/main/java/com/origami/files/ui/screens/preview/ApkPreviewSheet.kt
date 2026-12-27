package com.origami.files.ui.screens.preview

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.*
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkPreviewSheet(
    item: FileItem,
    metadata: ApkMetadata?,
    onInstall: () -> Unit,
    onAnalyze: () -> Unit = {},
    onOpenToolkit: () -> Unit = {},
    onBrowseArchive: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val infoRows = buildList {
        add(Triple(stringResource(R.string.apk_version), metadata?.let { "${it.versionName} (${it.versionCode})" } ?: stringResource(R.string.common_unknown), null))
        add(Triple(stringResource(R.string.apk_file_size), FileFormatters.formatBytes(item.sizeBytes), null))
        add(Triple(stringResource(R.string.apk_min_sdk), metadata?.minSdk?.takeIf { it > 0 }?.let(ApkArchiveInspector::formatApiLabel) ?: stringResource(R.string.common_unknown), null))
        if (metadata != null && metadata.targetSdk > 0) add(Triple(stringResource(R.string.apk_target_sdk), ApkArchiveInspector.formatApiLabel(metadata.targetSdk), null))
        if (metadata != null) add(Triple(stringResource(R.string.apk_abi_label), metadata.abis.ifEmpty { listOf(stringResource(R.string.apk_abi_pure_java)) }.joinToString(" · "), null))
    }
    OrigamiBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        ApkSheetHeader(
            hero = { FileThumbnail(item = item, size = AppSpace.space76, shape = AppShapes.badge(AppSpace.space76)) },
            title = metadata?.appName ?: item.name,
            subtitle = metadata?.packageName ?: stringResource(R.string.apk_default_sub),
            badge = metadata?.let { { ApkInstallCompareBadges(it.installedCompare, Modifier.padding(horizontal = AppSpace.space20), center = true) } },
            primaryLabel = stringResource(R.string.apk_install_btn),
            primaryIcon = Icons.Rounded.InstallMobile,
            onPrimary = { onInstall(); onDismiss() },
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space20), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                ApkPillAction(stringResource(R.string.apk_analyze_btn), Icons.Rounded.Analytics, onAnalyze, Modifier.weight(1f), tonal = true)
                ApkPillAction(stringResource(R.string.apk_toolkit_btn), Icons.Rounded.Build, onOpenToolkit, Modifier.weight(1f), tonal = true)
            }
            Spacer(Modifier.height(AppSpace.space8))
            ApkPillAction(stringResource(R.string.apk_browse_contents_btn), Icons.Rounded.FolderZip, onBrowseArchive, Modifier.fillMaxWidth().padding(horizontal = AppSpace.space20))
            SheetInfoSection(R.string.apk_section_info, infoRows)
            if (metadata != null && metadata.permissions.isNotEmpty()) {
                val permRows = metadata.permissions.take(10).map { perm ->
                    val desc = permissionDescriptionRes(ApkArchiveInspector.classifyPermission(perm).descriptionKey)
                    Triple(if (desc != null) stringResource(desc) else perm, null, if (desc != null) perm else null)
                }
                ListSectionHeader(title = stringResource(R.string.apk_permissions, metadata.permissions.size), topPadding = AppSpace.space22)
                GroupedListSection {
                    permRows.forEachIndexed { idx, (t, _, s) -> PrismListRow(t, subtitle = s, leadingIcon = Icons.Rounded.Android); if (idx < permRows.lastIndex) ListRowDivider() }
                }
            }
        }
    }
}

@Composable
internal fun ApkSheetHeader(
    hero: @Composable () -> Unit, title: String, subtitle: String, primaryLabel: String, primaryIcon: ImageVector,
    onPrimary: () -> Unit, badge: (@Composable () -> Unit)? = null, body: @Composable ColumnScope.() -> Unit,
) {
    val scheme = AppTheme.colorScheme
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = AppSpace.space32), horizontalAlignment = Alignment.CenterHorizontally) {
        hero()
        if (badge != null) { Spacer(Modifier.height(AppSpace.space10)); badge() }
        Spacer(Modifier.height(AppSpace.space12))
        Text(title, style = apkStyle(AppText.TITLE2, true), color = scheme.onSurface, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = AppSpace.space24))
        Spacer(Modifier.height(AppSpace.space4))
        Text(subtitle, style = apkStyle(AppText.FOOTNOTE), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.padding(horizontal = AppSpace.space24))
        Spacer(Modifier.height(AppSpace.space16))
        Button(onClick = onPrimary, shape = AppShapes.Full, modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpace.space20).height(AppSpace.space52)) {
            Icon(primaryIcon, null, Modifier.size(AppSpace.space20)); Spacer(Modifier.width(AppSpace.space6))
            Text(primaryLabel, style = apkStyle(AppText.CALLOUT, true))
        }
        Spacer(Modifier.height(AppSpace.space10)); body()
    }
}

@Composable
internal fun SheetInfoSection(titleRes: Int, rows: List<Triple<String, String?, String?>>) {
    ListSectionHeader(title = stringResource(titleRes), topPadding = AppSpace.space22)
    GroupedListSection {
        rows.forEachIndexed { i, (label, value, sub) -> PrismListRow(label, value = value, subtitle = sub); if (i < rows.lastIndex) ListRowDivider() }
    }
}

@Composable
internal fun ApkPillAction(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, tonal: Boolean = false) {
    val content: @Composable RowScope.() -> Unit = { Icon(icon, null, Modifier.size(AppSpace.space16)); Spacer(Modifier.width(AppSpace.space4)); Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    if (tonal) FilledTonalButton(onClick = onClick, shape = AppShapes.Full, modifier = modifier, content = content)
    else OutlinedButton(onClick = onClick, shape = AppShapes.Full, modifier = modifier, content = content)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ApkInstallCompareBadges(cmp: ApkInstalledCompare, modifier: Modifier = Modifier, center: Boolean = false) {
    val (relText, relTint) = when (cmp.relation) {
        ApkInstallRelation.UPGRADE -> stringResource(R.string.apk_install_upgrade, cmp.installedVersionName.orEmpty(), cmp.installedVersionCode ?: 0L) to AppTheme.status.success
        ApkInstallRelation.SAME_VERSION -> stringResource(R.string.apk_install_same) to AppAccents.blue
        ApkInstallRelation.DOWNGRADE -> stringResource(R.string.apk_install_downgrade, cmp.installedVersionName.orEmpty(), cmp.installedVersionCode ?: 0L) to AppTheme.status.warning
        ApkInstallRelation.UNKNOWN -> stringResource(R.string.apk_visibility_unknown) to AppTheme.colorScheme.onSurfaceVariant
        ApkInstallRelation.NOT_INSTALLED -> stringResource(R.string.apk_install_not_installed) to AppTheme.colorScheme.onSurfaceVariant
    }
    ApkBadgeFlow(modifier = modifier, center = center) {
        ApkTintedBadge(relText, relTint)
        cmp.signatureMatches?.let { ApkTintedBadge(stringResource(if (it) R.string.apk_sig_match else R.string.apk_sig_mismatch), if (it) AppTheme.status.success else AppTheme.status.destructive) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ApkBadgeFlow(modifier: Modifier = Modifier, center: Boolean = false, spacing: Dp = AppSpace.space6, content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(modifier, if (center) Arrangement.spacedBy(spacing, Alignment.CenterHorizontally) else Arrangement.spacedBy(spacing), Arrangement.spacedBy(spacing), content = content)

@Composable
internal fun ApkTintedBadge(text: String, tint: Color, modifier: Modifier = Modifier) =
    TagBadge(text = text, containerColor = tint.copy(alpha = 0.14f), contentColor = tint, modifier = modifier)

@Composable
internal fun ApkCard(padding: Dp = AppSpace.space16, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) =
    DashboardCard(padding = PaddingValues(padding), onClick = onClick, content = content)

@Composable
internal fun ApkStatusPanel(loading: Boolean, message: String) {
    Box(Modifier.fillMaxSize().padding(AppSpace.space24), contentAlignment = Alignment.Center) {
        if (loading) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
            LoadingIndicator(Modifier.size(38.dp)); Text(message, style = apkStyle(AppText.SUBHEADLINE), color = AppTheme.colorScheme.onSurfaceVariant)
        } else ApkCard(AppSpace.space20) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                Icon(Icons.Rounded.WarningAmber, null, tint = AppTheme.status.warning, modifier = Modifier.size(36.dp))
                Text(message, style = apkStyle(AppText.BODY), color = AppTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
internal fun apkStyle(token: AppText, emphasized: Boolean = false, mono: Boolean = false) =
    token.style(emphasized = emphasized, fontFamily = if (mono) FontFamily.Monospace else AppTheme.fontFamily)
