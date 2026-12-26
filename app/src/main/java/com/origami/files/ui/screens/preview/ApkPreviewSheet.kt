package com.origami.files.ui.screens.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.ApkArchiveInspector
import com.origami.files.data.ApkInstallRelation
import com.origami.files.data.ApkMetadata
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ElevatedSurfaceTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@OptIn(ExperimentalLayoutApi::class)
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
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = AppSpace.space32),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                FileThumbnail(
                    item = item,
                    size = AppSpace.space76,
                    shape = AppShapes.badge(AppSpace.space76),
                )
                Spacer(Modifier.height(AppSpace.space14))
                Text(
                    text = metadata?.appName ?: item.name,
                    style = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = AppSpace.space24),
                )
                Spacer(Modifier.height(AppSpace.space4))
                Text(
                    text = metadata?.packageName ?: stringResource(R.string.apk_default_sub),
                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )

                // Installed version & signature status pills
                if (metadata != null) {
                    Spacer(Modifier.height(AppSpace.space10))
                    FlowRow(
                        modifier = Modifier.padding(horizontal = AppSpace.space20),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    ) {
                        val cmp = metadata.installedCompare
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
                            ApkInstallRelation.UNKNOWN -> stringResource(R.string.apk_visibility_unknown) to scheme.onSurfaceVariant
                            ApkInstallRelation.NOT_INSTALLED -> stringResource(R.string.apk_install_not_installed) to scheme.onSurfaceVariant
                        }
                        ApkSheetBadge(text = relText, tint = relTint)
                        cmp.signatureMatches?.let { match ->
                            ApkSheetBadge(
                                text = stringResource(if (match) R.string.apk_sig_match else R.string.apk_sig_mismatch),
                                tint = if (match) AppTheme.status.success else AppTheme.status.destructive,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(AppSpace.space16))
                Button(
                    onClick = {
                        onInstall()
                        onDismiss()
                    },
                    shape = AppShapes.Full,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space20)
                        .height(AppSpace.space52),
                ) {
                    Icon(Icons.Rounded.InstallMobile, null)
                    Spacer(Modifier.width(AppSpace.space6))
                    Text(stringResource(R.string.apk_install_btn))
                }
                Spacer(Modifier.height(AppSpace.space10))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space20),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    FilledTonalButton(
                        onClick = onAnalyze,
                        shape = AppShapes.Full,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Analytics, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(AppSpace.space4))
                        Text(stringResource(R.string.apk_analyze_btn), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = onOpenToolkit,
                        shape = AppShapes.Full,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(AppSpace.space4))
                        Text(stringResource(R.string.apk_toolkit_btn), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(AppSpace.space8))
                OutlinedButton(
                    onClick = onBrowseArchive,
                    shape = AppShapes.Full,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space20),
                ) {
                    Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(AppSpace.space6))
                    Text(stringResource(R.string.apk_browse_contents_btn), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                ListSectionHeader(title = stringResource(R.string.apk_section_info), topPadding = AppSpace.space22)
                GroupedListSection {
                    PrismListRow(
                        title = stringResource(R.string.apk_version),
                        value = metadata?.let { "${it.versionName} (${it.versionCode})" } ?: stringResource(R.string.common_unknown),
                    )
                    ListRowDivider()
                    PrismListRow(
                        title = stringResource(R.string.apk_file_size),
                        value = FileFormatters.formatBytes(item.sizeBytes),
                    )
                    ListRowDivider()
                    PrismListRow(
                        title = stringResource(R.string.apk_min_sdk),
                        value = metadata?.minSdk?.takeIf { it > 0 }?.let(ApkArchiveInspector::formatApiLabel) ?: stringResource(R.string.common_unknown),
                    )
                    if (metadata != null && metadata.targetSdk > 0) {
                        ListRowDivider()
                        PrismListRow(
                            title = stringResource(R.string.apk_target_sdk),
                            value = ApkArchiveInspector.formatApiLabel(metadata.targetSdk),
                        )
                    }
                    if (metadata != null) {
                        ListRowDivider()
                        PrismListRow(
                            title = stringResource(R.string.apk_abi_label),
                            value = if (metadata.abis.isEmpty()) stringResource(R.string.apk_abi_pure_java)
                            else metadata.abis.joinToString(" · "),
                        )
                    }
                }

                if (metadata != null && metadata.permissions.isNotEmpty()) {
                    ListSectionHeader(title = stringResource(R.string.apk_permissions, metadata.permissions.size), topPadding = AppSpace.space22)
                    GroupedListSection {
                        metadata.permissions.take(10).forEachIndexed { idx, perm ->
                            val classified = ApkArchiveInspector.classifyPermission(perm)
                            val descRes = permissionDescriptionRes(classified.descriptionKey)
                            PrismListRow(
                                title = if (descRes != null) stringResource(descRes) else perm,
                                subtitle = if (descRes != null) perm else null,
                                leadingIcon = Icons.Rounded.Android,
                            )
                            if (idx < minOf(metadata.permissions.lastIndex, 9)) ListRowDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApkSheetBadge(
    text: String,
    tint: Color,
) {
    Box(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 9.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
