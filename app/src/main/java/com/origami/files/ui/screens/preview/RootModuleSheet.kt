package com.origami.files.ui.screens.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.RootModuleInfo
import com.origami.files.data.StorageRepository.DetectedRootManager
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppTheme

@OptIn(ExperimentalMaterial3Api::class)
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
    val scheme = AppTheme.colorScheme
    var choosing by remember { mutableStateOf(false) }
    val singleManager = managers.singleOrNull()
    val primaryLabel = when {
        singleManager != null -> stringResource(R.string.mod_install_in, singleManager.label)
        managers.size > 1 -> stringResource(R.string.mod_choose_manager)
        else -> stringResource(R.string.mod_install)
    }
    val versionText = listOfNotNull(
        info.version.takeIf(String::isNotBlank),
        info.versionCode.takeIf(String::isNotBlank)?.let { "($it)" },
    ).joinToString(" ").ifBlank { stringResource(R.string.common_unknown) }
    val rows = buildList {
        add(Triple(stringResource(R.string.mod_id), info.id, null))
        add(Triple(stringResource(R.string.apk_version), versionText, null))
        if (info.author.isNotBlank()) {
            add(Triple(stringResource(R.string.mod_author), info.author, null))
        }
        add(Triple(stringResource(R.string.apk_file_size), FileFormatters.formatBytes(item.sizeBytes), null))
        if (info.componentsSummary.isNotEmpty()) {
            add(Triple(stringResource(R.string.mod_contents), null, info.componentsSummary.joinToString(" · ")))
        }
        if (info.description.isNotBlank()) {
            add(Triple(stringResource(R.string.mod_description), null, info.description))
        }
    }
    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        ApkSheetHeader(
            hero = {
                Box(
                    modifier = Modifier
                        .size(AppSpace.space76)
                        .background(scheme.primaryContainer, AppShapes.Xl),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Extension,
                        contentDescription = stringResource(R.string.mod_icon_cd),
                        tint = scheme.onPrimaryContainer,
                        modifier = Modifier.size(AppSpace.space36),
                    )
                }
            },
            title = info.displayName,
            subtitle = item.name,
            badge = { ApkTintedBadge(text = stringResource(R.string.mod_label), tint = scheme.primary) },
            primaryLabel = primaryLabel,
            primaryIcon = Icons.Rounded.SystemUpdateAlt,
            onPrimary = {
                if (managers.size > 1) {
                    choosing = !choosing
                } else {
                    onInstallWithManager(singleManager?.packageName)
                    onDismiss()
                }
            },
        ) {
            if (choosing) {
                managers.forEach { m ->
                    TextButton(
                        onClick = {
                            onInstallWithManager(m.packageName)
                            onDismiss()
                        },
                    ) {
                        Text(m.label)
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space20),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
            ) {
                ApkPillAction(
                    label = stringResource(R.string.mod_browse_zip),
                    icon = Icons.Rounded.FolderZip,
                    onClick = onBrowseZip,
                    modifier = Modifier
                        .weight(1f)
                        .height(AppSpace.space44),
                )
                ApkPillAction(
                    label = stringResource(R.string.common_extract),
                    icon = Icons.Rounded.Unarchive,
                    onClick = {
                        onExtractZip()
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(AppSpace.space44),
                )
            }
            SheetInfoSection(titleRes = R.string.mod_section_info, rows = rows)
        }
    }
}
