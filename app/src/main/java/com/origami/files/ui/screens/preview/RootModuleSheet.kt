package com.origami.files.ui.screens.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.RootModuleInfo
import com.origami.files.data.StorageRepository.DetectedRootManager
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ElevatedSurfaceTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@Composable
fun RootModuleSheet(
    item: FileItem,
    info: RootModuleInfo,
    managers: List<DetectedRootManager>,
    onInstallWithManager: (String?) -> Unit,
    onBrowseZip: () -> Unit,
    onExtractZip: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = AppShapes.SheetTop,
        containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
    ) {
        ElevatedSurfaceTheme {
            val scheme = AppTheme.colorScheme
            val font = AppTheme.fontFamily
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = AppSpace.space32),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(AppSpace.space76)
                        .background(scheme.primaryContainer, AppShapes.Xl),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Extension,
                        contentDescription = "模块包",
                        tint = scheme.onPrimaryContainer,
                        modifier = Modifier.size(AppSpace.space36),
                    )
                }
                Spacer(Modifier.height(AppSpace.space12))
                Text(
                    text = "Root 模块包",
                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = font),
                    color = scheme.primary,
                    modifier = Modifier
                        .background(scheme.primary.copy(alpha = 0.12f), AppShapes.Full)
                        .padding(horizontal = AppSpace.space10, vertical = AppSpace.space4),
                )
                Spacer(Modifier.height(AppSpace.space10))
                Text(
                    text = info.displayName,
                    style = AppText.TITLE2.style(emphasized = true, fontFamily = font),
                    color = scheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = AppSpace.space24),
                )
                Spacer(Modifier.height(AppSpace.space4))
                Text(
                    text = item.name,
                    style = AppText.FOOTNOTE.style(fontFamily = font),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    modifier = Modifier.padding(horizontal = AppSpace.space24),
                )
                Spacer(Modifier.height(AppSpace.space18))

                val singleManager = managers.singleOrNull()
                val primaryLabel = when {
                    singleManager != null -> "在 ${singleManager.label} 中安装"
                    managers.size > 1 -> "选择管理器安装"
                    else -> "安装模块"
                }
                Button(
                    onClick = {
                        onInstallWithManager(singleManager?.packageName)
                        onDismiss()
                    },
                    shape = AppShapes.Full,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space20)
                        .height(AppSpace.space52),
                ) {
                    Icon(Icons.Rounded.SystemUpdateAlt, null, modifier = Modifier.size(AppSpace.space20))
                    Spacer(Modifier.width(AppSpace.space8))
                    Text(primaryLabel, style = AppText.CALLOUT.style(emphasized = true, fontFamily = font))
                }
                Spacer(Modifier.height(AppSpace.space10))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space20),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
                ) {
                    OutlinedButton(
                        onClick = onBrowseZip,
                        shape = AppShapes.Full,
                        modifier = Modifier.weight(1f).height(AppSpace.space44),
                    ) {
                        Icon(Icons.Rounded.FolderZip, null, modifier = Modifier.size(AppSpace.space18))
                        Spacer(Modifier.width(AppSpace.space6))
                        Text("浏览压缩包", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            onExtractZip()
                            onDismiss()
                        },
                        shape = AppShapes.Full,
                        modifier = Modifier.weight(1f).height(AppSpace.space44),
                    ) {
                        Icon(Icons.Rounded.Unarchive, null, modifier = Modifier.size(AppSpace.space18))
                        Spacer(Modifier.width(AppSpace.space6))
                        Text("解压", maxLines = 1)
                    }
                }

                ListSectionHeader(title = "模块信息", topPadding = AppSpace.space22)
                GroupedListSection {
                    PrismListRow(title = "模块 ID", value = info.id)
                    ListRowDivider()
                    val versionText = listOfNotNull(
                        info.version.takeIf { it.isNotBlank() },
                        info.versionCode.takeIf { it.isNotBlank() }?.let { "($it)" },
                    ).joinToString(" ").ifBlank { "未知" }
                    PrismListRow(title = "版本", value = versionText)
                    if (info.author.isNotBlank()) {
                        ListRowDivider()
                        PrismListRow(title = "作者", value = info.author)
                    }
                    ListRowDivider()
                    PrismListRow(title = "文件大小", value = FileFormatters.formatBytes(item.sizeBytes))
                    if (info.componentsSummary.isNotEmpty()) {
                        ListRowDivider()
                        PrismListRow(
                            title = "包含内容",
                            subtitle = info.componentsSummary.joinToString(" · "),
                        )
                    }
                    if (info.description.isNotBlank()) {
                        ListRowDivider()
                        PrismListRow(
                            title = "简介",
                            subtitle = info.description,
                        )
                    }
                }
            }
        }
    }
}
