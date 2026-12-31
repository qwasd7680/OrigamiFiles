package com.origami.files.ui.screens.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.ApkArchiveInspector
import com.origami.files.data.ApkInstallRelation
import com.origami.files.data.ApkInstalledCompare
import com.origami.files.data.ApkMetadata
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.TagBadge
import com.origami.files.ui.components.sheetVerticalScroll
import com.origami.files.ui.screens.ApkExtraAction
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkPreviewSheet(
    item: FileItem,
    metadata: ApkMetadata?,
    onInstall: () -> Unit,
    onAnalyze: () -> Unit = {},
    apkExtraAction: ApkExtraAction? = null,
    onBrowseArchive: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    val infoRows = buildList {
        add(
            Triple(
                first = stringResource(R.string.apk_version),
                second = metadata?.let { "${it.versionName} (${it.versionCode})" }
                    ?: stringResource(R.string.common_unknown),
                third = null,
            ),
        )
        add(
            Triple(
                first = stringResource(R.string.apk_file_size),
                second = FileFormatters.formatBytes(item.sizeBytes),
                third = null,
            ),
        )
        add(
            Triple(
                first = stringResource(R.string.apk_min_sdk),
                second = metadata?.minSdk?.takeIf { it > 0 }?.let(ApkArchiveInspector::formatApiLabel)
                    ?: stringResource(R.string.common_unknown),
                third = null,
            ),
        )
        if (metadata != null && metadata.targetSdk > 0) {
            add(
                Triple(
                    first = stringResource(R.string.apk_target_sdk),
                    second = ApkArchiveInspector.formatApiLabel(metadata.targetSdk),
                    third = null,
                ),
            )
        }
        if (metadata != null) {
            add(
                Triple(
                    first = stringResource(R.string.apk_abi_label),
                    second = metadata.abis
                        .ifEmpty { listOf(stringResource(R.string.apk_abi_pure_java)) }
                        .joinToString(" · "),
                    third = null,
                ),
            )
        }
    }
    OrigamiBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        ApkSheetHeader(
            hero = {
                FileThumbnail(
                    item = item,
                    size = AppSpace.space76,
                    shape = AppShapes.badge(AppSpace.space76),
                )
            },
            title = metadata?.appName ?: item.name,
            subtitle = metadata?.packageName ?: stringResource(R.string.apk_default_sub),
            badge = metadata?.let {
                {
                    ApkInstallCompareBadges(
                        cmp = it.installedCompare,
                        modifier = Modifier.padding(horizontal = AppSpace.space20),
                        center = true,
                    )
                }
            },
            primaryLabel = stringResource(R.string.apk_install_btn),
            primaryIcon = Icons.Rounded.InstallMobile,
            onPrimary = {
                onInstall()
                onDismiss()
            },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space20),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                ApkPillAction(
                    label = stringResource(R.string.apk_analyze_btn),
                    icon = Icons.Rounded.Analytics,
                    onClick = onAnalyze,
                    modifier = Modifier.weight(1f),
                    tonal = true,
                )
                apkExtraAction?.let { action ->
                    ApkPillAction(
                        label = stringResource(action.label),
                        icon = Icons.Rounded.Build,
                        onClick = { action.open(item) },
                        modifier = Modifier.weight(1f),
                        tonal = true,
                    )
                }
            }
            Spacer(Modifier.height(AppSpace.space8))
            ApkPillAction(
                label = stringResource(R.string.apk_browse_contents_btn),
                icon = Icons.Rounded.FolderZip,
                onClick = onBrowseArchive,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space20),
            )
            SheetInfoSection(titleRes = R.string.apk_section_info, rows = infoRows)
            if (metadata != null && metadata.permissions.isNotEmpty()) {
                val permRows = metadata.permissions.take(10).map { perm ->
                    val desc = permissionDescriptionRes(
                        ApkArchiveInspector.classifyPermission(perm).descriptionKey,
                    )
                    Triple(
                        first = if (desc != null) stringResource(desc) else perm,
                        second = null,
                        third = if (desc != null) perm else null,
                    )
                }
                ListSectionHeader(
                    title = stringResource(R.string.apk_permissions, metadata.permissions.size),
                    topPadding = AppSpace.space22,
                )
                GroupedListSection {
                    permRows.forEachIndexed { idx, (t, _, s) ->
                        PrismListRow(
                            title = t,
                            subtitle = s,
                            leadingIcon = Icons.Rounded.Android,
                        )
                        if (idx < permRows.lastIndex) ListRowDivider()
                    }
                }
            }
        }
    }
}

@Composable
internal fun ApkSheetHeader(
    hero: @Composable () -> Unit,
    title: String,
    subtitle: String,
    primaryLabel: String,
    primaryIcon: ImageVector,
    onPrimary: () -> Unit,
    badge: (@Composable () -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    val scheme = AppTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .sheetVerticalScroll()
            .padding(bottom = AppSpace.space32),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        hero()
        if (badge != null) {
            Spacer(Modifier.height(AppSpace.space10))
            badge()
        }
        Spacer(Modifier.height(AppSpace.space12))
        Text(
            text = title,
            style = apkStyle(AppText.TITLE2, emphasized = true),
            color = scheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = AppSpace.space24),
        )
        Spacer(Modifier.height(AppSpace.space4))
        Text(
            text = subtitle,
            style = apkStyle(AppText.FOOTNOTE),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
            modifier = Modifier.padding(horizontal = AppSpace.space24),
        )
        Spacer(Modifier.height(AppSpace.space16))
        Button(
            onClick = onPrimary,
            shape = AppShapes.Full,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpace.space20)
                .height(AppSpace.space52),
        ) {
            Icon(primaryIcon, contentDescription = null, modifier = Modifier.size(AppSpace.space20))
            Spacer(Modifier.width(AppSpace.space6))
            Text(primaryLabel, style = apkStyle(AppText.CALLOUT, emphasized = true))
        }
        Spacer(Modifier.height(AppSpace.space10))
        body()
    }
}

@Composable
internal fun SheetInfoSection(titleRes: Int, rows: List<Triple<String, String?, String?>>) {
    ListSectionHeader(title = stringResource(titleRes), topPadding = AppSpace.space22)
    GroupedListSection {
        rows.forEachIndexed { i, (label, value, sub) ->
            PrismListRow(title = label, subtitle = sub, value = value)
            if (i < rows.lastIndex) ListRowDivider()
        }
    }
}

@Composable
internal fun ApkPillAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tonal: Boolean = false,
) {
    val content: @Composable RowScope.() -> Unit = {
        Icon(icon, contentDescription = null, modifier = Modifier.size(AppSpace.space16))
        Spacer(Modifier.width(AppSpace.space4))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (tonal) {
        FilledTonalButton(onClick = onClick, shape = AppShapes.Full, modifier = modifier, content = content)
    } else {
        OutlinedButton(onClick = onClick, shape = AppShapes.Full, modifier = modifier, content = content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ApkInstallCompareBadges(
    cmp: ApkInstalledCompare,
    modifier: Modifier = Modifier,
    center: Boolean = false,
) {
    val (relText, relTint) = when (cmp.relation) {
        ApkInstallRelation.UPGRADE -> stringResource(
            R.string.apk_install_upgrade,
            cmp.installedVersionName.orEmpty(),
            cmp.installedVersionCode ?: 0L,
        ) to AppTheme.status.success
        ApkInstallRelation.SAME_VERSION -> stringResource(R.string.apk_install_same) to AppAccents.blue
        ApkInstallRelation.DOWNGRADE -> stringResource(
            R.string.apk_install_downgrade,
            cmp.installedVersionName.orEmpty(),
            cmp.installedVersionCode ?: 0L,
        ) to AppTheme.status.warning
        ApkInstallRelation.UNKNOWN -> stringResource(R.string.apk_visibility_unknown) to
            AppTheme.colorScheme.onSurfaceVariant
        ApkInstallRelation.NOT_INSTALLED -> stringResource(R.string.apk_install_not_installed) to
            AppTheme.colorScheme.onSurfaceVariant
    }
    ApkBadgeFlow(modifier = modifier, center = center) {
        ApkTintedBadge(text = relText, tint = relTint)
        cmp.signatureMatches?.let { matches ->
            ApkTintedBadge(
                text = stringResource(if (matches) R.string.apk_sig_match else R.string.apk_sig_mismatch),
                tint = if (matches) AppTheme.status.success else AppTheme.status.destructive,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ApkBadgeFlow(
    modifier: Modifier = Modifier,
    center: Boolean = false,
    spacing: Dp = AppSpace.space6,
    content: @Composable FlowRowScope.() -> Unit,
) = FlowRow(
    modifier = modifier,
    horizontalArrangement = if (center) {
        Arrangement.spacedBy(spacing, Alignment.CenterHorizontally)
    } else {
        Arrangement.spacedBy(spacing)
    },
    verticalArrangement = Arrangement.spacedBy(spacing),
    content = content,
)

@Composable
internal fun ApkTintedBadge(text: String, tint: Color, modifier: Modifier = Modifier) = TagBadge(
    text = text,
    modifier = modifier,
    containerColor = tint.copy(alpha = 0.14f),
    contentColor = tint,
)

@Composable
internal fun ApkCard(
    padding: Dp = AppSpace.space16,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) = DashboardCard(padding = PaddingValues(padding), onClick = onClick, content = content)

@Composable
internal fun ApkStatusPanel(loading: Boolean, message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(AppSpace.space24),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
            ) {
                LoadingIndicator(Modifier.size(38.dp))
                Text(
                    text = message,
                    style = apkStyle(AppText.SUBHEADLINE),
                    color = AppTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            ApkCard(AppSpace.space20) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = AppTheme.status.warning,
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = message,
                        style = apkStyle(AppText.BODY),
                        color = AppTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
internal fun apkStyle(token: AppText, emphasized: Boolean = false, mono: Boolean = false) =
    token.style(
        emphasized = emphasized,
        fontFamily = if (mono) FontFamily.Monospace else AppTheme.fontFamily,
    )
