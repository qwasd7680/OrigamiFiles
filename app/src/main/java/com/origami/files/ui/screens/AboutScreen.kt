package com.origami.files.ui.screens

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.data.AppReleaseInfo
import com.origami.files.data.AppUpdateRepository
import com.origami.files.data.AppUpdateState
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.HeroBackdropLobedShape
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.PrismSwitchRow
import com.origami.files.ui.components.SubPageTopBar
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AboutScreen(
    updateState: AppUpdateState,
    onBack: () -> Unit,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (AppReleaseInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstallUpdate: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyText: (String, String) -> Unit,
    bottomPadding: PaddingValues,
    modifier: Modifier = Modifier,
    autoCheckUpdates: Boolean = true,
    onToggleAutoCheckUpdates: (Boolean) -> Unit = {},
) {
    var showOss by remember { mutableStateOf(false) }
    BackHandler(enabled = showOss) { showOss = false }
    AnimatedContent(
        targetState = showOss,
        label = "aboutSubPage",
        modifier = modifier,
        transitionSpec = {
            if (targetState) {
                (slideInHorizontally(tween(220)) { it / 10 } + fadeIn(tween(180))) togetherWith
                    (slideOutHorizontally(tween(180)) { -it / 14 } + fadeOut(tween(140)))
            } else {
                (slideInHorizontally(tween(220)) { -it / 10 } + fadeIn(tween(180))) togetherWith
                    (slideOutHorizontally(tween(180)) { it / 14 } + fadeOut(tween(140)))
            }
        },
    ) { showingLicenses ->
        if (showingLicenses) {
            OpenSourceComponentsScreen(
                onBack = { showOss = false },
                onOpenUrl = onOpenUrl,
                bottomPadding = bottomPadding,
            )
            return@AnimatedContent
        }
        val scheme = AppTheme.colorScheme
        val margin = AppTheme.spacing.listInsets.margin
        val abi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty().ifBlank {
            stringResource(R.string.common_unknown)
        }
        val diag = "Origami Files v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})\n" +
            "Package: ${BuildConfig.APPLICATION_ID}\n" +
            "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
            "Device: ${Build.MANUFACTURER} ${Build.MODEL}\n" +
            "ABI: $abi\n" +
            "Repo: ${AppUpdateRepository.REPO_URL}"
        val copyRepoLbl = stringResource(R.string.about_copy_repo_label)
        val copyDiagLbl = stringResource(R.string.about_copy_diag_label)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(currentSurfaceColor(SurfaceLevel.PAGE)),
            contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding.calculateBottomPadding() + 40.dp),
        ) {
            item(key = "header") {
                SubPageTopBar(
                    title = stringResource(R.string.about_title),
                    onBack = onBack,
                    sideMargin = margin,
                )
            }
            item(key = "hero") {
                Spacer(Modifier.height(6.dp))
                DashboardCard(
                    modifier = Modifier.padding(horizontal = margin),
                    clipContent = true,
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        val isBusy = updateState is AppUpdateState.Checking ||
                            updateState is AppUpdateState.Downloading
                        HeroBackdropLobedShape(
                            isActive = isBusy,
                            modifier = Modifier
                                .size(164.dp)
                                .align(Alignment.TopEnd)
                                .offset(x = 42.dp, y = (-26).dp),
                        )
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                val iconGrad = Brush.linearGradient(
                                    listOf(
                                        scheme.primaryContainer,
                                        scheme.secondaryContainer.copy(alpha = 0.85f),
                                    ),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(60.dp)
                                        .clip(AppShapes.Lg)
                                        .background(iconGrad)
                                        .border(0.75.dp, scheme.primary.copy(alpha = 0.14f), AppShapes.Lg),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FolderZip,
                                        contentDescription = null,
                                        tint = scheme.onPrimaryContainer,
                                        modifier = Modifier.size(32.dp),
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "Origami Files",
                                        style = AppText.TITLE1.style(
                                            emphasized = true,
                                            fontFamily = AppTheme.fontFamily,
                                        ),
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_about_tagline),
                                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                MetaPill(text = "v${BuildConfig.VERSION_NAME}", emphasized = true)
                                MetaPill(text = BuildConfig.EDITION_NAME)
                                MetaPill(text = "Build ${BuildConfig.VERSION_CODE}")
                                MetaPill(text = "Android ${Build.VERSION.RELEASE}")
                            }
                            UpdateActionPanel(
                                updateState = updateState,
                                onCheckUpdate = onCheckUpdate,
                                onDownloadUpdate = onDownloadUpdate,
                                onCancelDownload = onCancelDownload,
                                onInstallUpdate = onInstallUpdate,
                                onOpenUrl = onOpenUrl,
                            )
                        }
                    }
                }
            }
            item(key = "dev") {
                ListSectionHeader(stringResource(R.string.about_developer))
                DeveloperM3eCard(
                    onOpenGithub = { onOpenUrl("https://github.com/${AppUpdateRepository.REPO_OWNER}") },
                    modifier = Modifier.padding(horizontal = margin),
                )
            }
            item(key = "links") {
                ListSectionHeader(stringResource(R.string.about_project_feedback))
                GroupedListSection {
                    PrismListRow(
                        title = stringResource(R.string.about_github_repo),
                        subtitle = "${AppUpdateRepository.REPO_OWNER}/${AppUpdateRepository.REPO_NAME}",
                        leadingIcon = Icons.Rounded.Code,
                        leadingPlateColor = Color(0xFF1C1C1E),
                        trailing = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = { onOpenUrl(AppUpdateRepository.REPO_URL) },
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.about_releases_title),
                        subtitle = stringResource(R.string.about_releases_sub),
                        leadingIcon = Icons.Rounded.NewReleases,
                        leadingPlateColor = scheme.primary,
                        showChevron = true,
                        onClick = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismSwitchRow(
                        title = stringResource(R.string.settings_auto_update_title),
                        subtitle = stringResource(R.string.settings_auto_update_sub),
                        checked = autoCheckUpdates,
                        onCheckedChange = onToggleAutoCheckUpdates,
                        leadingIcon = Icons.Rounded.Schedule,
                        leadingPlateColor = AppAccents.blue,
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.about_issues_title),
                        subtitle = stringResource(R.string.about_issues_sub),
                        leadingIcon = Icons.Rounded.BugReport,
                        leadingPlateColor = AppAccents.orange,
                        showChevron = true,
                        onClick = { onOpenUrl(AppUpdateRepository.ISSUES_URL) },
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.about_copy_repo),
                        subtitle = AppUpdateRepository.REPO_URL,
                        leadingIcon = Icons.Rounded.ContentCopy,
                        leadingPlateColor = AppAccents.indigo,
                        onClick = { onCopyText(copyRepoLbl, AppUpdateRepository.REPO_URL) },
                    )
                }
            }
            item(key = "features") {
                ListSectionHeader(stringResource(R.string.about_core_features))
                GroupedListSection {
                    PrismListRow(
                        title = stringResource(R.string.about_feat_storage_title),
                        subtitle = stringResource(R.string.about_feat_storage_sub),
                        leadingIcon = Icons.Rounded.Storage,
                        leadingPlateColor = AppAccents.green,
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.about_feat_remote_title),
                        subtitle = stringResource(R.string.about_feat_remote_sub),
                        leadingIcon = Icons.Rounded.CloudQueue,
                        leadingPlateColor = AppAccents.blue,
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.about_feat_media_title),
                        subtitle = stringResource(R.string.about_feat_media_sub),
                        leadingIcon = Icons.Rounded.AutoAwesome,
                        leadingPlateColor = AppAccents.teal,
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.about_feat_m3_title),
                        subtitle = stringResource(R.string.about_feat_m3_sub),
                        leadingIcon = Icons.Rounded.Palette,
                        leadingPlateColor = scheme.primary,
                    )
                }
            }
            item(key = "oss") {
                ListSectionHeader(stringResource(R.string.about_oss_section))
                GroupedListSection {
                    PrismListRow(
                        title = stringResource(R.string.about_oss_row_title),
                        subtitle = stringResource(R.string.about_oss_row_sub, openSourceComponentCount),
                        value = stringResource(R.string.common_view),
                        leadingIcon = Icons.Rounded.Info,
                        leadingPlateColor = scheme.primary,
                        showChevron = true,
                        onClick = { showOss = true },
                    )
                }
            }
            item(key = "build") {
                ListSectionHeader(stringResource(R.string.about_build_info))
                GroupedListSection {
                    PrismListRow(
                        title = stringResource(R.string.about_package_name),
                        subtitle = BuildConfig.APPLICATION_ID,
                        leadingIcon = Icons.Rounded.Smartphone,
                        leadingPlateColor = AppAccents.gray,
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.about_version_info),
                        value = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        leadingIcon = Icons.Rounded.SystemUpdate,
                        leadingPlateColor = AppAccents.gray,
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.about_abi_os),
                        subtitle = "${Build.MANUFACTURER} ${Build.MODEL}",
                        value = "$abi · API ${Build.VERSION.SDK_INT}",
                        leadingIcon = Icons.Rounded.Code,
                        leadingPlateColor = AppAccents.gray,
                    )
                    ListRowDivider(hasLeadingIcon = true)
                    PrismListRow(
                        title = stringResource(R.string.about_copy_diag),
                        subtitle = stringResource(R.string.about_copy_diag_sub),
                        leadingIcon = Icons.Rounded.ContentCopy,
                        leadingPlateColor = scheme.primary,
                        onClick = { onCopyText(copyDiagLbl, diag) },
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun MetaPill(
    text: String,
    emphasized: Boolean = false,
) {
    val scheme = AppTheme.colorScheme
    Box(
        modifier = Modifier
            .background(
                color = if (emphasized) scheme.primaryContainer else currentSurfaceColor(SurfaceLevel.INSET),
                shape = AppShapes.Full,
            )
            .border(
                width = 0.75.dp,
                color = if (emphasized) scheme.primary.copy(alpha = 0.2f) else scheme.outlineVariant.copy(alpha = 0.25f),
                shape = AppShapes.Full,
            )
            .padding(horizontal = 11.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = if (emphasized) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
