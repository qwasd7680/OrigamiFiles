package com.origami.files.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.AppReleaseInfo
import com.origami.files.data.AppUpdateRepository
import com.origami.files.data.AppUpdateState
import com.origami.files.data.FileFormatters
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@Composable
private fun UpdatePanelHeader(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    titleColor: Color = AppTheme.colorScheme.onSurface,
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(AppShapes.Md)
                .background(iconBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun UpdateActionPanel(
    updateState: AppUpdateState,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (AppReleaseInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstallUpdate: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val insetColor = currentSurfaceColor(SurfaceLevel.INSET)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.Lg)
            .background(insetColor)
            .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), AppShapes.Lg)
            .padding(14.dp),
    ) {
        AnimatedContent(
            targetState = updateState,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "aboutUpdateState",
        ) { state ->
            when (state) {
                AppUpdateState.Idle -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        UpdatePanelHeader(
                            icon = Icons.Rounded.SystemUpdate,
                            iconTint = scheme.primary,
                            iconBg = scheme.primaryContainer,
                            title = AppStrings.get(R.string.about_update_card_title),
                            subtitle = AppStrings.get(R.string.about_update_card_idle_sub),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                                shape = AppShapes.Full,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = "Releases",
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(14.dp))
                            }
                            Button(
                                onClick = onCheckUpdate,
                                shape = AppShapes.Full,
                                modifier = Modifier.weight(1.25f),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = AppStrings.get(R.string.settings_update_title),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                AppUpdateState.Checking -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(AppShapes.Md)
                                .background(scheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.5.dp,
                                color = scheme.primary,
                            )
                        }
                        Text(
                            text = AppStrings.get(R.string.about_update_checking_msg),
                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                    }
                }

                is AppUpdateState.UpToDate -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        UpdatePanelHeader(
                            icon = Icons.Rounded.CheckCircle,
                            iconTint = AppTheme.status.success,
                            iconBg = AppTheme.status.success.copy(alpha = 0.14f),
                            title = AppStrings.get(R.string.about_update_uptodate_title),
                            subtitle = AppStrings.get(
                                R.string.about_update_uptodate_sub,
                                state.currentVersion,
                                state.latestTag?.let { AppStrings.get(R.string.about_update_remote_tag, it) }.orEmpty(),
                            ),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                                shape = AppShapes.Full,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Text("Releases", maxLines = 1, softWrap = false)
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(14.dp))
                            }
                            FilledTonalButton(
                                onClick = onCheckUpdate,
                                shape = AppShapes.Full,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(AppStrings.get(R.string.about_recheck), maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }

                is AppUpdateState.NoReleaseYet -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        UpdatePanelHeader(
                            icon = Icons.Rounded.Info,
                            iconTint = scheme.primary,
                            iconBg = scheme.primaryContainer,
                            title = AppStrings.get(R.string.settings_update_none),
                            subtitle = AppStrings.get(R.string.about_no_release_sub),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onOpenUrl(AppUpdateRepository.REPO_URL) },
                                shape = AppShapes.Full,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(AppStrings.get(R.string.about_view_repo), maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = onCheckUpdate,
                                shape = AppShapes.Full,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(AppStrings.get(R.string.about_recheck), maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }

                is AppUpdateState.UpdateAvailable -> {
                    val release = state.release
                    val dateLabel = release.publishedAt.takeIf { it.length >= 10 }?.substring(0, 10)
                    val subtitle = buildString {
                        append(release.releaseName)
                        if (dateLabel != null) append(" · $dateLabel")
                        if (release.apkAsset != null && release.apkAsset.sizeBytes > 0L) {
                            append(" · ${FileFormatters.formatBytes(release.apkAsset.sizeBytes)}")
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        UpdatePanelHeader(
                            icon = Icons.Rounded.NewReleases,
                            iconTint = AppTheme.status.success,
                            iconBg = AppTheme.status.success.copy(alpha = 0.14f),
                            title = AppStrings.get(R.string.about_new_version, release.tagName),
                            subtitle = subtitle,
                            titleColor = AppTheme.status.success,
                        )
                        if (release.body.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(92.dp)
                                    .clip(AppShapes.Md)
                                    .background(currentSurfaceColor(SurfaceLevel.CARD))
                                    .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.25f), AppShapes.Md)
                                    .verticalScroll(rememberScrollState())
                                    .padding(10.dp),
                            ) {
                                Text(
                                    text = release.body,
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onOpenUrl(release.htmlUrl) },
                                shape = AppShapes.Full,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(AppStrings.get(R.string.about_open_releases), maxLines = 1, softWrap = false)
                            }
                            if (release.apkAsset != null) {
                                Button(
                                    onClick = { onDownloadUpdate(release) },
                                    shape = AppShapes.Full,
                                    modifier = Modifier.weight(1.25f),
                                ) {
                                    Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(AppStrings.get(R.string.about_download_install), maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }

                is AppUpdateState.Downloading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = AppStrings.get(R.string.about_downloading_tag, state.release.tagName),
                                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                            )
                            Text(
                                text = "${(state.progress * 100).toInt()}%",
                                style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.primary,
                            )
                        }
                        WavyMeter(progress = state.progress)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val bytesText = if (state.totalBytes > 0L) {
                                "${FileFormatters.formatBytes(state.downloadedBytes)} / ${FileFormatters.formatBytes(state.totalBytes)}"
                            } else {
                                FileFormatters.formatBytes(state.downloadedBytes)
                            }
                            Text(
                                text = bytesText,
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                            TextButton(onClick = onCancelDownload) {
                                Text(AppStrings.get(R.string.common_cancel))
                            }
                        }
                    }
                }

                is AppUpdateState.ReadyToInstall -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        UpdatePanelHeader(
                            icon = Icons.Rounded.InstallMobile,
                            iconTint = AppTheme.status.success,
                            iconBg = AppTheme.status.success.copy(alpha = 0.14f),
                            title = AppStrings.get(R.string.about_ready_title),
                            subtitle = state.release.tagName,
                            titleColor = AppTheme.status.success,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onCheckUpdate,
                                shape = AppShapes.Full,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(AppStrings.get(R.string.about_recheck), maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = { onInstallUpdate(state.apkPath) },
                                shape = AppShapes.Full,
                                modifier = Modifier.weight(1.25f),
                            ) {
                                Icon(Icons.Rounded.InstallMobile, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(AppStrings.get(R.string.about_install_now), maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }

                is AppUpdateState.Error -> {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        UpdatePanelHeader(
                            icon = Icons.Rounded.ErrorOutline,
                            iconTint = AppTheme.status.warning,
                            iconBg = AppTheme.status.warning.copy(alpha = 0.14f),
                            title = AppStrings.get(R.string.about_update_card_title),
                            subtitle = state.message,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                                shape = AppShapes.Full,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(AppStrings.get(R.string.about_open_releases), maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = onCheckUpdate,
                                shape = AppShapes.Full,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(AppStrings.get(R.string.common_retry), maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
    }
}
