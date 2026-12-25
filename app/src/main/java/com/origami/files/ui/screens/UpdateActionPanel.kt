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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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

private val CompactButtonPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)

/**
 * Formats GitHub Release Markdown into clean, readable rich text (headings, bold, inline code,
 * and bullets) so release notes never show raw `###` / `**` syntax inside cards or dialogs.
 */
internal fun formatReleaseNotes(raw: String, accentColor: Color): AnnotatedString = buildAnnotatedString {
    val lines = raw.replace("\r\n", "\n").replace('\r', '\n').trim().lines()
    lines.forEachIndexed { idx, original ->
        val trimmed = original.trim()
        when {
            trimmed.isEmpty() -> {
                if (idx > 0 && idx < lines.lastIndex) append('\n')
            }
            trimmed.startsWith("#") -> {
                val heading = trimmed.trimStart('#').trim()
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accentColor)) {
                    appendInlineMarkdown(heading)
                }
                if (idx < lines.lastIndex) append('\n')
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                val indent = if (original.startsWith("  ")) "  ◦ " else "• "
                append(indent)
                appendInlineMarkdown(trimmed.drop(2).trim())
                if (idx < lines.lastIndex) append('\n')
            }
            else -> {
                appendInlineMarkdown(trimmed)
                if (idx < lines.lastIndex) append('\n')
            }
        }
    }
}

private fun AnnotatedString.Builder.appendInlineMarkdown(text: String) {
    var i = 0
    val n = text.length
    while (i < n) {
        if (i + 1 < n && text[i] == '*' && text[i + 1] == '*') {
            val end = text.indexOf("**", i + 2)
            if (end > i + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                    append(text.substring(i + 2, end))
                }
                i = end + 2
                continue
            }
        }
        if (text[i] == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                    append(text.substring(i + 1, end))
                }
                i = end + 1
                continue
            }
        }
        append(text[i])
        i++
    }
}

@Composable
private fun AdaptiveUpdateButtonRow(
    secondaryLabel: String,
    onSecondary: () -> Unit,
    secondaryTrailingIcon: ImageVector? = null,
    primaryLabel: String? = null,
    primaryIcon: ImageVector? = null,
    primaryTonal: Boolean = false,
    onPrimary: (() -> Unit)? = null,
) {
    val labelStyle = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    if (primaryLabel == null || onPrimary == null) {
        OutlinedButton(
            onClick = onSecondary,
            shape = AppShapes.Full,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = CompactButtonPadding,
        ) {
            Text(
                text = secondaryLabel,
                style = labelStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (secondaryTrailingIcon != null) {
                Spacer(Modifier.width(4.dp))
                Icon(secondaryTrailingIcon, null, modifier = Modifier.size(14.dp))
            }
        }
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val gapPx = with(density) { 8.dp.toPx() }
        val horizPadPx = with(density) { 26.dp.toPx() }
        val secIconPx = if (secondaryTrailingIcon != null) with(density) { 18.dp.toPx() } else 0f
        val priIconPx = if (primaryIcon != null) with(density) { 20.dp.toPx() } else 0f

        val secNeededPx = remember(secondaryLabel, labelStyle) {
            measurer.measure(secondaryLabel, style = labelStyle, maxLines = 1, softWrap = false).size.width.toFloat()
        } + horizPadPx + secIconPx
        val priNeededPx = remember(primaryLabel, labelStyle) {
            measurer.measure(primaryLabel, style = labelStyle, maxLines = 1, softWrap = false).size.width.toFloat()
        } + horizPadPx + priIconPx

        val availPx = constraints.maxWidth.toFloat()
        val fitsSideBySide = secNeededPx + gapPx + priNeededPx <= availPx

        if (fitsSideBySide) {
            // Allocate proportional weights directly from measured need so neither label clips
            val secWeight = secNeededPx.coerceAtLeast(1f)
            val priWeight = priNeededPx.coerceAtLeast(1f)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onSecondary,
                    shape = AppShapes.Full,
                    modifier = Modifier.weight(secWeight),
                    contentPadding = CompactButtonPadding,
                ) {
                    Text(
                        text = secondaryLabel,
                        style = labelStyle,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (secondaryTrailingIcon != null) {
                        Spacer(Modifier.width(4.dp))
                        Icon(secondaryTrailingIcon, null, modifier = Modifier.size(14.dp))
                    }
                }
                if (primaryTonal) {
                    FilledTonalButton(
                        onClick = onPrimary,
                        shape = AppShapes.Full,
                        modifier = Modifier.weight(priWeight),
                        contentPadding = CompactButtonPadding,
                    ) {
                        if (primaryIcon != null) {
                            Icon(primaryIcon, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text = primaryLabel,
                            style = labelStyle,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Button(
                        onClick = onPrimary,
                        shape = AppShapes.Full,
                        modifier = Modifier.weight(priWeight),
                        contentPadding = CompactButtonPadding,
                    ) {
                        if (primaryIcon != null) {
                            Icon(primaryIcon, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text = primaryLabel,
                            style = labelStyle,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else {
            // Stack cleanly on narrow screens / large font scales / longer localized labels
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (primaryTonal) {
                    FilledTonalButton(
                        onClick = onPrimary,
                        shape = AppShapes.Full,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = CompactButtonPadding,
                    ) {
                        if (primaryIcon != null) {
                            Icon(primaryIcon, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text = primaryLabel,
                            style = labelStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Button(
                        onClick = onPrimary,
                        shape = AppShapes.Full,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = CompactButtonPadding,
                    ) {
                        if (primaryIcon != null) {
                            Icon(primaryIcon, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text = primaryLabel,
                            style = labelStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                OutlinedButton(
                    onClick = onSecondary,
                    shape = AppShapes.Full,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = CompactButtonPadding,
                ) {
                    Text(
                        text = secondaryLabel,
                        style = labelStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (secondaryTrailingIcon != null) {
                        Spacer(Modifier.width(4.dp))
                        Icon(secondaryTrailingIcon, null, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
    }
}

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
private fun ReleaseNotesScrollBox(body: String, maxHeightDp: Int = 148) {
    val scheme = AppTheme.colorScheme
    val formatted = remember(body, scheme.primary) {
        formatReleaseNotes(body, scheme.primary)
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp, max = maxHeightDp.dp)
            .clip(AppShapes.Md)
            .background(currentSurfaceColor(SurfaceLevel.CARD))
            .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.25f), AppShapes.Md)
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
    ) {
        Text(
            text = formatted,
            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
            color = scheme.onSurface,
        )
    }
}

@Composable
private fun UpdateDownloadProgressSection(
    state: AppUpdateState.Downloading,
    onCancelDownload: () -> Unit,
    onRunInBackground: (() -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (onRunInBackground != null) {
                    TextButton(
                        onClick = onRunInBackground,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = AppStrings.get(R.string.update_download_background),
                            maxLines = 1,
                        )
                    }
                }
                TextButton(
                    onClick = onCancelDownload,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = AppStrings.get(R.string.common_cancel),
                        color = if (onRunInBackground != null) scheme.onSurfaceVariant else scheme.primary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun StartupUpdateDialog(
    release: AppReleaseInfo,
    updateState: AppUpdateState,
    onDownloadUpdate: (AppReleaseInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onRunInBackground: () -> Unit,
    onInstallUpdate: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val dateLabel = release.publishedAt.takeIf { it.length >= 10 }?.substring(0, 10)
    val subtitle = buildString {
        append(release.releaseName)
        if (dateLabel != null) append(" · $dateLabel")
        if (release.apkAsset != null && release.apkAsset.sizeBytes > 0L) {
            append(" · ${FileFormatters.formatBytes(release.apkAsset.sizeBytes)}")
        }
    }
    val downloading = updateState as? AppUpdateState.Downloading
    val ready = updateState as? AppUpdateState.ReadyToInstall

    AlertDialog(
        onDismissRequest = {
            if (downloading != null) onRunInBackground() else onDismiss()
        },
        shape = AppShapes.Alert,
        title = {
            UpdatePanelHeader(
                icon = Icons.Rounded.NewReleases,
                iconTint = AppTheme.status.success,
                iconBg = AppTheme.status.success.copy(alpha = 0.14f),
                title = AppStrings.get(R.string.about_new_version, release.tagName),
                subtitle = subtitle,
                titleColor = AppTheme.status.success,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (release.body.isNotBlank()) {
                    ReleaseNotesScrollBox(body = release.body, maxHeightDp = 220)
                }
                when {
                    downloading != null -> {
                        UpdateDownloadProgressSection(
                            state = downloading,
                            onCancelDownload = onCancelDownload,
                            onRunInBackground = onRunInBackground,
                        )
                    }
                    ready != null -> {
                        AdaptiveUpdateButtonRow(
                            secondaryLabel = AppStrings.get(R.string.update_dialog_later),
                            onSecondary = onDismiss,
                            primaryLabel = AppStrings.get(R.string.about_install_now),
                            primaryIcon = Icons.Rounded.InstallMobile,
                            onPrimary = { onInstallUpdate(ready.apkPath) },
                        )
                    }
                    else -> {
                        val errorState = updateState as? AppUpdateState.Error
                        if (errorState != null) {
                            Text(
                                text = errorState.message,
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = AppTheme.status.warning,
                            )
                        }
                        AdaptiveUpdateButtonRow(
                            secondaryLabel = AppStrings.get(R.string.about_open_releases),
                            onSecondary = {
                                onOpenUrl(release.htmlUrl)
                                onDismiss()
                            },
                            primaryLabel = if (release.apkAsset != null) AppStrings.get(R.string.about_download_install) else null,
                            primaryIcon = Icons.Rounded.Download,
                            onPrimary = if (release.apkAsset != null) {
                                { onDownloadUpdate(release) }
                            } else null,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (downloading == null && ready == null) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = AppStrings.get(R.string.update_dialog_later),
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        },
    )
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
                        AdaptiveUpdateButtonRow(
                            secondaryLabel = "Releases",
                            secondaryTrailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                            onSecondary = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                            primaryLabel = AppStrings.get(R.string.settings_update_title),
                            primaryIcon = Icons.Rounded.Refresh,
                            onPrimary = onCheckUpdate,
                        )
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
                        AdaptiveUpdateButtonRow(
                            secondaryLabel = "Releases",
                            secondaryTrailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                            onSecondary = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                            primaryLabel = AppStrings.get(R.string.about_recheck),
                            primaryIcon = Icons.Rounded.Refresh,
                            primaryTonal = true,
                            onPrimary = onCheckUpdate,
                        )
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
                        AdaptiveUpdateButtonRow(
                            secondaryLabel = AppStrings.get(R.string.about_view_repo),
                            onSecondary = { onOpenUrl(AppUpdateRepository.REPO_URL) },
                            primaryLabel = AppStrings.get(R.string.about_recheck),
                            onPrimary = onCheckUpdate,
                        )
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
                            ReleaseNotesScrollBox(body = release.body, maxHeightDp = 148)
                        }
                        AdaptiveUpdateButtonRow(
                            secondaryLabel = AppStrings.get(R.string.about_open_releases),
                            onSecondary = { onOpenUrl(release.htmlUrl) },
                            primaryLabel = if (release.apkAsset != null) AppStrings.get(R.string.about_download_install) else null,
                            primaryIcon = Icons.Rounded.Download,
                            onPrimary = if (release.apkAsset != null) {
                                { onDownloadUpdate(release) }
                            } else null,
                        )
                    }
                }

                is AppUpdateState.Downloading -> {
                    UpdateDownloadProgressSection(
                        state = state,
                        onCancelDownload = onCancelDownload,
                    )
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
                        AdaptiveUpdateButtonRow(
                            secondaryLabel = AppStrings.get(R.string.about_recheck),
                            onSecondary = onCheckUpdate,
                            primaryLabel = AppStrings.get(R.string.about_install_now),
                            primaryIcon = Icons.Rounded.InstallMobile,
                            onPrimary = { onInstallUpdate(state.apkPath) },
                        )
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
                        AdaptiveUpdateButtonRow(
                            secondaryLabel = AppStrings.get(R.string.about_open_releases),
                            onSecondary = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                            primaryLabel = AppStrings.get(R.string.common_retry),
                            onPrimary = onCheckUpdate,
                        )
                    }
                }
            }
        }
    }
}
