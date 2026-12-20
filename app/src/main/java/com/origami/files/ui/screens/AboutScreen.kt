package com.origami.files.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.BuildConfig
import com.origami.files.data.AppReleaseInfo
import com.origami.files.data.AppUpdateRepository
import com.origami.files.data.AppUpdateState
import com.origami.files.data.FileFormatters
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.HeroBackdropLobedShape
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.WavyMeter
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
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val primaryAbi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty().ifBlank { "未知" }
    val diagnosticsSummary = buildString {
        appendLine("Origami Files v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
        appendLine("Package: ${BuildConfig.APPLICATION_ID}")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("ABI: $primaryAbi")
        append("Repo: ${AppUpdateRepository.REPO_URL}")
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
        contentPadding = PaddingValues(
            top = 8.dp,
            bottom = bottomPadding.calculateBottomPadding() + 40.dp,
        ),
    ) {
        // Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = spacing.listInsets.margin, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    onClick = onBack,
                )
                Text(
                    text = "关于",
                    style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                )
            }
        }

        // Hero Identity + Interactive Update Card
        item {
            Spacer(Modifier.height(6.dp))
            DashboardCard(
                modifier = Modifier.padding(horizontal = spacing.listInsets.margin),
                clipContent = true,
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    HeroBackdropLobedShape(
                        isActive = updateState is AppUpdateState.Checking || updateState is AppUpdateState.Downloading,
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
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(AppShapes.Lg)
                                    .background(scheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderZip,
                                    contentDescription = null,
                                    tint = scheme.onPrimaryContainer,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Origami Files",
                                    style = AppText.TITLE1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Material You + M3 Expressive · 多格式文件管理器",
                                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            MetaPill(text = "v${BuildConfig.VERSION_NAME}")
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

        // Project & Repository Links
        item {
            ListSectionHeader(title = "项目与反馈")
            GroupedListSection {
                PrismListRow(
                    title = "GitHub 仓库",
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
                ListRowDivider()
                PrismListRow(
                    title = "版本发布（Releases）",
                    subtitle = "查看历史版本与安装包下载",
                    leadingIcon = Icons.Rounded.NewReleases,
                    leadingPlateColor = scheme.primary,
                    showChevron = true,
                    onClick = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                )
                ListRowDivider()
                PrismListRow(
                    title = "问题反馈（Issues）",
                    subtitle = "提交 Bug 报告或功能建议",
                    leadingIcon = Icons.Rounded.BugReport,
                    leadingPlateColor = Color(0xFFFF8D28),
                    showChevron = true,
                    onClick = { onOpenUrl(AppUpdateRepository.ISSUES_URL) },
                )
                ListRowDivider()
                PrismListRow(
                    title = "复制仓库地址",
                    subtitle = AppUpdateRepository.REPO_URL,
                    leadingIcon = Icons.Rounded.ContentCopy,
                    leadingPlateColor = Color(0xFF5856D6),
                    onClick = { onCopyText("GitHub 仓库地址", AppUpdateRepository.REPO_URL) },
                )
            }
        }

        // Key Highlights
        item {
            ListSectionHeader(title = "核心特性")
            GroupedListSection {
                PrismListRow(
                    title = "本地存储与 ROOT 完整访问",
                    subtitle = "支持外部存储、压缩包虚拟浏览及 su 权限管理受保护目录",
                    leadingIcon = Icons.Rounded.Storage,
                    leadingPlateColor = Color(0xFF34C759),
                )
                ListRowDivider()
                PrismListRow(
                    title = "SMB / FTP / SFTP 远程互联",
                    subtitle = "凭据加密存储与 SFTP 主机指纹校验，图片免下载直连预览",
                    leadingIcon = Icons.Rounded.CloudQueue,
                    leadingPlateColor = Color(0xFF007AFF),
                )
                ListRowDivider()
                PrismListRow(
                    title = "多格式内置预览与播放器",
                    subtitle = "分栏视频页（MKV 内封/外挂字幕、多音轨与 FFmpeg 杜比软解）、图片缩放、PDF 与代码高亮",
                    leadingIcon = Icons.Rounded.AutoAwesome,
                    leadingPlateColor = Color(0xFF00C7BE),
                )
                ListRowDivider()
                PrismListRow(
                    title = "Material 3 Expressive 设计",
                    subtitle = "动态取色、纯黑 OLED、可拖动液态玻璃底部导航与弹簧动效",
                    leadingIcon = Icons.Rounded.Palette,
                    leadingPlateColor = scheme.primary,
                )
            }
        }

        // Acknowledgements
        item {
            ListSectionHeader(title = "设计与开源致谢")
            GroupedListSection {
                PrismListRow(
                    title = "prism_ui",
                    subtitle = "视觉规范与圆角分层设计参考",
                    leadingIcon = Icons.Rounded.Palette,
                    leadingPlateColor = Color(0xFFAF52DE),
                    onClick = { onOpenUrl("https://github.com/chen08209/prism_ui") },
                    showChevron = true,
                )
                ListRowDivider()
                PrismListRow(
                    title = "核心开源组件",
                    subtitle = "Jetpack Compose · Material 3 · Haze · Capsule · MaterialKolor · Coil 3 · Media3 · SMBJ · Commons Net · JSch",
                    leadingIcon = Icons.Rounded.Info,
                    leadingPlateColor = Color(0xFF8E8E93),
                )
            }
        }

        // Build & Device Diagnostics
        item {
            ListSectionHeader(title = "构建与设备信息")
            GroupedListSection {
                PrismListRow(
                    title = "应用包名",
                    subtitle = BuildConfig.APPLICATION_ID,
                    leadingIcon = Icons.Rounded.Smartphone,
                    leadingPlateColor = Color(0xFF8E8E93),
                )
                ListRowDivider()
                PrismListRow(
                    title = "版本信息",
                    value = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    leadingIcon = Icons.Rounded.SystemUpdate,
                    leadingPlateColor = Color(0xFF8E8E93),
                )
                ListRowDivider()
                PrismListRow(
                    title = "主架构 ABI / 系统",
                    subtitle = "${Build.MANUFACTURER} ${Build.MODEL}",
                    value = "$primaryAbi · API ${Build.VERSION.SDK_INT}",
                    leadingIcon = Icons.Rounded.Code,
                    leadingPlateColor = Color(0xFF8E8E93),
                )
                ListRowDivider()
                PrismListRow(
                    title = "复制诊断信息",
                    subtitle = "反馈问题时可直接粘贴",
                    leadingIcon = Icons.Rounded.ContentCopy,
                    leadingPlateColor = scheme.primary,
                    onClick = { onCopyText("诊断信息", diagnosticsSummary) },
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun MetaPill(text: String) {
    val scheme = AppTheme.colorScheme
    Box(
        modifier = Modifier
            .background(currentSurfaceColor(SurfaceLevel.INSET), AppShapes.Full)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun UpdateActionPanel(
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
            .padding(14.dp),
    ) {
        AnimatedContent(
            targetState = updateState,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "aboutUpdateState",
        ) { state ->
            when (state) {
                AppUpdateState.Idle -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "应用更新",
                                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                            )
                            Text(
                                text = "从 GitHub Releases 检查新版本",
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { onOpenUrl(AppUpdateRepository.RELEASES_URL) }) {
                                Text("Releases")
                            }
                            Button(onClick = onCheckUpdate, shape = AppShapes.Full) {
                                Text("检查更新")
                            }
                        }
                    }
                }

                AppUpdateState.Checking -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = scheme.primary,
                        )
                        Text(
                            text = "正在检查 GitHub Releases…",
                            style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                    }
                }

                is AppUpdateState.UpToDate -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = AppTheme.status.success,
                                modifier = Modifier.size(20.dp),
                            )
                            Column {
                                Text(
                                    text = "已是最新版本",
                                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                )
                                Text(
                                    text = "当前 v${state.currentVersion}${state.latestTag?.let { " · 远端 $it" }.orEmpty()}",
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                        OutlinedButton(onClick = onCheckUpdate, shape = AppShapes.Full) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("重新检查")
                        }
                    }
                }

                is AppUpdateState.NoReleaseYet -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Column {
                                Text(
                                    text = "仓库暂未发布 Release",
                                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                )
                                Text(
                                    text = "推送代码并发布 Release 后即可在此处一键检查与更新",
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onCheckUpdate, shape = AppShapes.Full) {
                                Text("重新检查")
                            }
                            OutlinedButton(
                                onClick = { onOpenUrl(AppUpdateRepository.REPO_URL) },
                                shape = AppShapes.Full,
                            ) {
                                Text("查看仓库")
                            }
                        }
                    }
                }

                is AppUpdateState.UpdateAvailable -> {
                    val release = state.release
                    val dateLabel = release.publishedAt.takeIf { it.length >= 10 }?.substring(0, 10)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "发现新版本 ${release.tagName}",
                                    style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = AppTheme.status.success,
                                )
                                val subtitle = buildString {
                                    append(release.releaseName)
                                    if (dateLabel != null) append(" · $dateLabel")
                                    if (release.apkAsset != null && release.apkAsset.sizeBytes > 0L) {
                                        append(" · ${FileFormatters.formatBytes(release.apkAsset.sizeBytes)}")
                                    }
                                }
                                Text(
                                    text = subtitle,
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (release.body.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(92.dp)
                                    .clip(AppShapes.Md)
                                    .background(currentSurfaceColor(SurfaceLevel.CARD))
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (release.apkAsset != null) {
                                Button(
                                    onClick = { onDownloadUpdate(release) },
                                    shape = AppShapes.Full,
                                ) {
                                    Icon(Icons.Rounded.Download, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("下载并安装")
                                }
                            }
                            OutlinedButton(
                                onClick = { onOpenUrl(release.htmlUrl) },
                                shape = AppShapes.Full,
                            ) {
                                Text("前往 Releases")
                            }
                        }
                    }
                }

                is AppUpdateState.Downloading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "正在下载 ${state.release.tagName}",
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
                                Text("取消")
                            }
                        }
                    }
                }

                is AppUpdateState.ReadyToInstall -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "更新包已下载完成",
                                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = AppTheme.status.success,
                            )
                            Text(
                                text = state.release.tagName,
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = onCheckUpdate) {
                                Text("重新检查")
                            }
                            Button(
                                onClick = { onInstallUpdate(state.apkPath) },
                                shape = AppShapes.Full,
                            ) {
                                Icon(Icons.Rounded.InstallMobile, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("立即安装")
                            }
                        }
                    }
                }

                is AppUpdateState.Error -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = AppTheme.status.warning,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = state.message,
                                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onCheckUpdate, shape = AppShapes.Full) {
                                Text("重试")
                            }
                            OutlinedButton(
                                onClick = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                                shape = AppShapes.Full,
                            ) {
                                Text("前往 Releases")
                            }
                        }
                    }
                }
            }
        }
    }
}
