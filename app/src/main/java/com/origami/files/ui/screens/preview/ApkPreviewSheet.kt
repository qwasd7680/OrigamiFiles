package com.origami.files.ui.screens.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.origami.files.data.ApkMetadata
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ElevatedSurfaceTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@Composable
fun ApkPreviewSheet(
    item: FileItem,
    metadata: ApkMetadata?,
    onInstall: () -> Unit,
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
                    .padding(bottom = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                FileThumbnail(
                    item = item,
                    size = 76.dp,
                    shape = AppShapes.Xl,
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = metadata?.appName ?: item.name,
                    style = AppText.TITLE2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = metadata?.packageName ?: "安装包文件",
                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = {
                        onInstall()
                        onDismiss()
                    },
                    shape = AppShapes.Full,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .height(52.dp),
                ) {
                    Icon(Icons.Rounded.InstallMobile, null)
                    Spacer(Modifier.padding(4.dp))
                    Text("安装应用")
                }

                ListSectionHeader(title = "安装包信息", topPadding = 22.dp)
                GroupedListSection {
                    PrismListRow(title = "版本", value = metadata?.let { "${it.versionName} (${it.versionCode})" } ?: "未知")
                    ListRowDivider()
                    PrismListRow(title = "文件大小", value = FileFormatters.formatBytes(item.sizeBytes))
                    ListRowDivider()
                    PrismListRow(title = "最低系统", value = metadata?.minSdk?.takeIf { it > 0 }?.let { "API $it" } ?: "未知")
                }

                if (!metadata?.permissions.isNullOrEmpty()) {
                    ListSectionHeader(title = "申请权限（${metadata!!.permissions.size}）", topPadding = 22.dp)
                    GroupedListSection {
                        metadata.permissions.take(15).forEachIndexed { idx, perm ->
                            PrismListRow(
                                title = perm.substringAfterLast('.'),
                                subtitle = perm,
                                leadingIcon = Icons.Rounded.Android,
                            )
                            if (idx < minOf(metadata.permissions.lastIndex, 14)) ListRowDivider()
                        }
                    }
                }
            }
        }
    }
}
