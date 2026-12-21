package com.origami.files.ui.screens.preview

import androidx.compose.ui.res.stringResource
import com.origami.files.R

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
import com.origami.files.ui.theme.AppSpace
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
                    .padding(bottom = AppSpace.space32),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                FileThumbnail(
                    item = item,
                    size = AppSpace.space76,
                    shape = AppShapes.Xl,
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
                Spacer(Modifier.height(AppSpace.space18))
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
                    Spacer(Modifier.padding(AppSpace.space4))
                    Text(stringResource(R.string.apk_install_btn))
                }

                ListSectionHeader(title = stringResource(R.string.apk_section_info), topPadding = AppSpace.space22)
                GroupedListSection {
                    PrismListRow(title = stringResource(R.string.apk_version), value = metadata?.let { "${it.versionName} (${it.versionCode})" } ?: stringResource(R.string.common_unknown))
                    ListRowDivider()
                    PrismListRow(title = stringResource(R.string.apk_file_size), value = FileFormatters.formatBytes(item.sizeBytes))
                    ListRowDivider()
                    PrismListRow(title = stringResource(R.string.apk_min_sdk), value = metadata?.minSdk?.takeIf { it > 0 }?.let { "API $it" } ?: stringResource(R.string.common_unknown))
                }

                if (!metadata?.permissions.isNullOrEmpty()) {
                    ListSectionHeader(title = stringResource(R.string.apk_permissions, metadata!!.permissions.size), topPadding = AppSpace.space22)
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
