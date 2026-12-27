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
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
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
import androidx.compose.ui.res.stringResource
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
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

private val BtnPad = PaddingValues(horizontal = 12.dp, vertical = 10.dp)

internal fun formatReleaseNotes(raw: String, accentColor: Color): AnnotatedString = buildAnnotatedString {
    val lines = raw.replace("\r\n", "\n").replace('\r', '\n').trim().lines()
    lines.forEachIndexed { idx, orig ->
        val t = orig.trim()
        when {
            t.isEmpty() -> if (idx in 1 until lines.lastIndex) append('\n')
            t.startsWith("#") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accentColor)) {
                    appendInlineMd(t.trimStart('#').trim())
                }
                if (idx < lines.lastIndex) append('\n')
            }
            t.startsWith("- ") || t.startsWith("* ") -> {
                append(if (orig.startsWith("  ")) "  ◦ " else "• ")
                appendInlineMd(t.drop(2).trim())
                if (idx < lines.lastIndex) append('\n')
            }
            else -> {
                appendInlineMd(t)
                if (idx < lines.lastIndex) append('\n')
            }
        }
    }
}

private fun AnnotatedString.Builder.appendInlineMd(text: String) {
    var i = 0
    while (i < text.length) {
        val (delim, style) = when {
            text.startsWith("**", i) -> "**" to SpanStyle(fontWeight = FontWeight.SemiBold)
            text[i] == '`' -> "`" to SpanStyle(fontFamily = FontFamily.Monospace)
            else -> {
                append(text[i++])
                continue
            }
        }
        val end = text.indexOf(delim, i + delim.length)
        if (end > i + delim.length) {
            withStyle(style) {
                append(text.substring(i + delim.length, end))
            }
            i = end + delim.length
        } else {
            append(text[i++])
        }
    }
}

@Composable
private fun AdaptiveUpdateButtonRow(
    secLabel: String,
    onSec: () -> Unit,
    secIcon: ImageVector? = null,
    priLabel: String? = null,
    priIcon: ImageVector? = null,
    priTonal: Boolean = false,
    onPri: (() -> Unit)? = null,
) {
    val style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val sec: @Composable (Modifier) -> Unit = { m ->
        OutlinedButton(onClick = onSec, modifier = m, shape = AppShapes.Full, contentPadding = BtnPad) {
            Text(secLabel, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            secIcon?.let {
                Spacer(Modifier.width(4.dp))
                Icon(it, contentDescription = null, modifier = Modifier.size(14.dp))
            }
        }
    }
    if (priLabel == null || onPri == null) {
        sec(Modifier.fillMaxWidth())
        return
    }
    val pri: @Composable (Modifier) -> Unit = { m ->
        val body: @Composable RowScope.() -> Unit = {
            priIcon?.let {
                Icon(it, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
            }
            Text(priLabel, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        if (priTonal) {
            FilledTonalButton(
                onClick = onPri,
                modifier = m,
                shape = AppShapes.Full,
                contentPadding = BtnPad,
                content = body,
            )
        } else {
            Button(
                onClick = onPri,
                modifier = m,
                shape = AppShapes.Full,
                contentPadding = BtnPad,
                content = body,
            )
        }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val pad = with(density) { 26.dp.toPx() }
        val secIconExtra = if (secIcon != null) with(density) { 18.dp.toPx() } else 0f
        val priIconExtra = if (priIcon != null) with(density) { 20.dp.toPx() } else 0f
        val sw = remember(secLabel, style) {
            measurer.measure(secLabel, style, maxLines = 1, softWrap = false).size.width.toFloat()
        } + pad + secIconExtra
        val pw = remember(priLabel, style) {
            measurer.measure(priLabel, style, maxLines = 1, softWrap = false).size.width.toFloat()
        } + pad + priIconExtra
        if (sw + with(density) { 8.dp.toPx() } + pw <= constraints.maxWidth.toFloat()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                sec(Modifier.weight(sw.coerceAtLeast(1f)))
                pri(Modifier.weight(pw.coerceAtLeast(1f)))
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pri(Modifier.fillMaxWidth())
                sec(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun PanelHeader(
    icon: ImageVector,
    tint: Color,
    bg: Color,
    title: String,
    subtitle: String,
    titleColor: Color = AppTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(AppShapes.Md)
                .background(bg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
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
                color = AppTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ReleaseNotesBox(body: String, maxH: Int = 148) {
    val scheme = AppTheme.colorScheme
    val text = remember(body, scheme.primary) { formatReleaseNotes(body, scheme.primary) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp, max = maxH.dp)
            .clip(AppShapes.Md)
            .background(currentSurfaceColor(SurfaceLevel.CARD))
            .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.25f), AppShapes.Md)
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
    ) {
        Text(
            text = text,
            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
            color = scheme.onSurface,
        )
    }
}

private fun releaseSubtitle(r: AppReleaseInfo) = buildString {
    append(r.releaseName)
    r.publishedAt.takeIf { it.length >= 10 }?.let { append(" · ${it.substring(0, 10)}") }
    r.apkAsset?.takeIf { it.sizeBytes > 0L }?.let { append(" · ${FileFormatters.formatBytes(it.sizeBytes)}") }
}

@Composable
private fun DownloadProgress(
    s: AppUpdateState.Downloading,
    onCancel: () -> Unit,
    onBg: (() -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.about_downloading_tag, s.release.tagName),
                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${(s.progress * 100).toInt()}%",
                style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.primary,
            )
        }
        WavyMeter(progress = s.progress)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val sizeLabel = if (s.totalBytes > 0L) {
                "${FileFormatters.formatBytes(s.downloadedBytes)} / ${FileFormatters.formatBytes(s.totalBytes)}"
            } else {
                FileFormatters.formatBytes(s.downloadedBytes)
            }
            Text(
                text = sizeLabel,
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
                onBg?.let {
                    TextButton(
                        onClick = it,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(stringResource(R.string.update_download_background), maxLines = 1)
                    }
                }
                TextButton(
                    onClick = onCancel,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.common_cancel),
                        color = if (onBg != null) scheme.onSurfaceVariant else scheme.primary,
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
    val dl = updateState as? AppUpdateState.Downloading
    val ready = updateState as? AppUpdateState.ReadyToInstall
    AlertDialog(
        onDismissRequest = { if (dl != null) onRunInBackground() else onDismiss() },
        shape = AppShapes.Card,
        title = {
            PanelHeader(
                icon = Icons.Rounded.NewReleases,
                tint = AppTheme.status.success,
                bg = AppTheme.status.success.copy(alpha = 0.14f),
                title = stringResource(R.string.about_new_version, release.tagName),
                subtitle = releaseSubtitle(release),
                titleColor = AppTheme.status.success,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (release.body.isNotBlank()) ReleaseNotesBox(release.body, maxH = 220)
                when {
                    dl != null -> DownloadProgress(dl, onCancelDownload, onRunInBackground)
                    ready != null -> AdaptiveUpdateButtonRow(
                        secLabel = stringResource(R.string.update_dialog_later),
                        onSec = onDismiss,
                        priLabel = stringResource(R.string.about_install_now),
                        priIcon = Icons.Rounded.InstallMobile,
                        onPri = { onInstallUpdate(ready.apkPath) },
                    )
                    else -> {
                        (updateState as? AppUpdateState.Error)?.let {
                            Text(
                                text = it.message,
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = AppTheme.status.warning,
                            )
                        }
                        AdaptiveUpdateButtonRow(
                            secLabel = stringResource(R.string.about_open_releases),
                            onSec = {
                                onOpenUrl(release.htmlUrl)
                                onDismiss()
                            },
                            priLabel = release.apkAsset?.let { stringResource(R.string.about_download_install) },
                            priIcon = Icons.Rounded.Download,
                            onPri = release.apkAsset?.let { { onDownloadUpdate(release) } },
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (dl == null && ready == null) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.update_dialog_later),
                        color = AppTheme.colorScheme.onSurfaceVariant,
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
    val okBg = AppTheme.status.success.copy(alpha = 0.14f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.Lg)
            .background(currentSurfaceColor(SurfaceLevel.INSET))
            .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), AppShapes.Lg)
            .padding(14.dp),
    ) {
        AnimatedContent(
            targetState = updateState,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
            label = "aboutUpdateState",
        ) { state ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (state) {
                    AppUpdateState.Idle -> {
                        PanelHeader(
                            icon = Icons.Rounded.SystemUpdate,
                            tint = scheme.primary,
                            bg = scheme.primaryContainer,
                            title = stringResource(R.string.about_update_card_title),
                            subtitle = stringResource(R.string.about_update_card_idle_sub),
                        )
                        AdaptiveUpdateButtonRow(
                            secLabel = "Releases",
                            onSec = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                            secIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                            priLabel = stringResource(R.string.settings_update_title),
                            priIcon = Icons.Rounded.Refresh,
                            onPri = onCheckUpdate,
                        )
                    }
                    AppUpdateState.Checking -> Row(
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
                            LoadingIndicator(modifier = Modifier.size(22.dp), color = scheme.primary)
                        }
                        Text(
                            text = stringResource(R.string.about_update_checking_msg),
                            style = AppText.SUBHEADLINE.style(
                                emphasized = true,
                                fontFamily = AppTheme.fontFamily,
                            ),
                            color = scheme.onSurface,
                        )
                    }
                    is AppUpdateState.UpToDate -> {
                        val remoteSuffix = state.latestTag?.let {
                            stringResource(R.string.about_update_remote_tag, it)
                        }.orEmpty()
                        PanelHeader(
                            icon = Icons.Rounded.CheckCircle,
                            tint = AppTheme.status.success,
                            bg = okBg,
                            title = stringResource(R.string.about_update_uptodate_title),
                            subtitle = stringResource(
                                R.string.about_update_uptodate_sub,
                                state.currentVersion,
                                remoteSuffix,
                            ),
                        )
                        AdaptiveUpdateButtonRow(
                            secLabel = "Releases",
                            onSec = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                            secIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                            priLabel = stringResource(R.string.about_recheck),
                            priIcon = Icons.Rounded.Refresh,
                            priTonal = true,
                            onPri = onCheckUpdate,
                        )
                    }
                    is AppUpdateState.NoReleaseYet -> {
                        PanelHeader(
                            icon = Icons.Rounded.Info,
                            tint = scheme.primary,
                            bg = scheme.primaryContainer,
                            title = stringResource(R.string.settings_update_none),
                            subtitle = stringResource(R.string.about_no_release_sub),
                        )
                        AdaptiveUpdateButtonRow(
                            secLabel = stringResource(R.string.about_view_repo),
                            onSec = { onOpenUrl(AppUpdateRepository.REPO_URL) },
                            priLabel = stringResource(R.string.about_recheck),
                            onPri = onCheckUpdate,
                        )
                    }
                    is AppUpdateState.UpdateAvailable -> {
                        val r = state.release
                        PanelHeader(
                            icon = Icons.Rounded.NewReleases,
                            tint = AppTheme.status.success,
                            bg = okBg,
                            title = stringResource(R.string.about_new_version, r.tagName),
                            subtitle = releaseSubtitle(r),
                            titleColor = AppTheme.status.success,
                        )
                        if (r.body.isNotBlank()) ReleaseNotesBox(r.body)
                        AdaptiveUpdateButtonRow(
                            secLabel = stringResource(R.string.about_open_releases),
                            onSec = { onOpenUrl(r.htmlUrl) },
                            priLabel = r.apkAsset?.let { stringResource(R.string.about_download_install) },
                            priIcon = Icons.Rounded.Download,
                            onPri = r.apkAsset?.let { { onDownloadUpdate(r) } },
                        )
                    }
                    is AppUpdateState.Downloading -> DownloadProgress(state, onCancelDownload)
                    is AppUpdateState.ReadyToInstall -> {
                        PanelHeader(
                            icon = Icons.Rounded.InstallMobile,
                            tint = AppTheme.status.success,
                            bg = okBg,
                            title = stringResource(R.string.about_ready_title),
                            subtitle = state.release.tagName,
                            titleColor = AppTheme.status.success,
                        )
                        AdaptiveUpdateButtonRow(
                            secLabel = stringResource(R.string.about_recheck),
                            onSec = onCheckUpdate,
                            priLabel = stringResource(R.string.about_install_now),
                            priIcon = Icons.Rounded.InstallMobile,
                            onPri = { onInstallUpdate(state.apkPath) },
                        )
                    }
                    is AppUpdateState.Error -> {
                        PanelHeader(
                            icon = Icons.Rounded.ErrorOutline,
                            tint = AppTheme.status.warning,
                            bg = AppTheme.status.warning.copy(alpha = 0.14f),
                            title = stringResource(R.string.about_update_card_title),
                            subtitle = state.message,
                        )
                        AdaptiveUpdateButtonRow(
                            secLabel = stringResource(R.string.about_open_releases),
                            onSec = { onOpenUrl(AppUpdateRepository.RELEASES_URL) },
                            priLabel = stringResource(R.string.common_retry),
                            onPri = onCheckUpdate,
                        )
                    }
                }
            }
        }
    }
}
