package com.origami.files.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.AppReleaseInfo
import com.origami.files.data.AppUpdateRepository
import com.origami.files.data.AppUpdateState
import com.origami.files.data.FileFormatters
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.*

private val BtnPad = PaddingValues(horizontal = 12.dp, vertical = 10.dp)

internal fun formatReleaseNotes(raw: String, accentColor: Color): AnnotatedString = buildAnnotatedString {
    val lines = raw.replace("\r\n", "\n").replace('\r', '\n').trim().lines()
    lines.forEachIndexed { idx, orig ->
        val t = orig.trim()
        when {
            t.isEmpty() -> if (idx in 1 until lines.lastIndex) append('\n')
            t.startsWith("#") -> { withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accentColor)) { appendInlineMd(t.trimStart('#').trim()) }; if (idx < lines.lastIndex) append('\n') }
            t.startsWith("- ") || t.startsWith("* ") -> { append(if (orig.startsWith("  ")) "  ◦ " else "• "); appendInlineMd(t.drop(2).trim()); if (idx < lines.lastIndex) append('\n') }
            else -> { appendInlineMd(t); if (idx < lines.lastIndex) append('\n') }
        }
    }
}

private fun AnnotatedString.Builder.appendInlineMd(text: String) {
    var i = 0
    while (i < text.length) {
        val (delim, style) = when {
            text.startsWith("**", i) -> "**" to SpanStyle(fontWeight = FontWeight.SemiBold)
            text[i] == '`' -> "`" to SpanStyle(fontFamily = FontFamily.Monospace)
            else -> { append(text[i++]); continue }
        }
        val end = text.indexOf(delim, i + delim.length)
        if (end > i + delim.length) { withStyle(style) { append(text.substring(i + delim.length, end)) }; i = end + delim.length } else append(text[i++])
    }
}

@Composable
private fun AdaptiveUpdateButtonRow(
    secLabel: String, onSec: () -> Unit, secIcon: ImageVector? = null,
    priLabel: String? = null, priIcon: ImageVector? = null, priTonal: Boolean = false, onPri: (() -> Unit)? = null,
) {
    val style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val sec: @Composable (Modifier) -> Unit = { m ->
        OutlinedButton(onSec, m, shape = AppShapes.Full, contentPadding = BtnPad) {
            Text(secLabel, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            secIcon?.let { Spacer(Modifier.width(4.dp)); Icon(it, null, Modifier.size(14.dp)) }
        }
    }
    if (priLabel == null || onPri == null) { sec(Modifier.fillMaxWidth()); return }
    val pri: @Composable (Modifier) -> Unit = { m ->
        val body: @Composable RowScope.() -> Unit = {
            priIcon?.let { Icon(it, null, Modifier.size(15.dp)); Spacer(Modifier.width(5.dp)) }
            Text(priLabel, style = style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        if (priTonal) FilledTonalButton(onPri, m, shape = AppShapes.Full, contentPadding = BtnPad, content = body)
        else Button(onPri, m, shape = AppShapes.Full, contentPadding = BtnPad, content = body)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val pad = with(density) { 26.dp.toPx() }
        val sw = remember(secLabel, style) { measurer.measure(secLabel, style, maxLines = 1, softWrap = false).size.width.toFloat() } + pad + if (secIcon != null) with(density) { 18.dp.toPx() } else 0f
        val pw = remember(priLabel, style) { measurer.measure(priLabel, style, maxLines = 1, softWrap = false).size.width.toFloat() } + pad + if (priIcon != null) with(density) { 20.dp.toPx() } else 0f
        if (sw + with(density) { 8.dp.toPx() } + pw <= constraints.maxWidth.toFloat()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { sec(Modifier.weight(sw.coerceAtLeast(1f))); pri(Modifier.weight(pw.coerceAtLeast(1f))) }
        } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { pri(Modifier.fillMaxWidth()); sec(Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun PanelHeader(icon: ImageVector, tint: Color, bg: Color, title: String, subtitle: String, titleColor: Color = AppTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(40.dp).clip(AppShapes.Md).background(bg), contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = AppTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ReleaseNotesBox(body: String, maxH: Int = 148) {
    val scheme = AppTheme.colorScheme
    val text = remember(body, scheme.primary) { formatReleaseNotes(body, scheme.primary) }
    Box(Modifier.fillMaxWidth().heightIn(min = 68.dp, max = maxH.dp).clip(AppShapes.Md).background(currentSurfaceColor(SurfaceLevel.CARD)).border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.25f), AppShapes.Md).verticalScroll(rememberScrollState()).padding(12.dp)) {
        Text(text, style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
    }
}

private fun releaseSubtitle(r: AppReleaseInfo) = buildString {
    append(r.releaseName)
    r.publishedAt.takeIf { it.length >= 10 }?.let { append(" · ${it.substring(0, 10)}") }
    r.apkAsset?.takeIf { it.sizeBytes > 0L }?.let { append(" · ${FileFormatters.formatBytes(it.sizeBytes)}") }
}

@Composable
private fun DownloadProgress(s: AppUpdateState.Downloading, onCancel: () -> Unit, onBg: (() -> Unit)? = null) {
    val scheme = AppTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.about_downloading_tag, s.release.tagName), style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp)); Text("${(s.progress * 100).toInt()}%", style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.primary)
        }
        WavyMeter(s.progress)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (s.totalBytes > 0L) "${FileFormatters.formatBytes(s.downloadedBytes)} / ${FileFormatters.formatBytes(s.totalBytes)}" else FileFormatters.formatBytes(s.downloadedBytes), style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                onBg?.let { TextButton(it, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text(stringResource(R.string.update_download_background), maxLines = 1) } }
                TextButton(onCancel, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text(stringResource(R.string.common_cancel), color = if (onBg != null) scheme.onSurfaceVariant else scheme.primary, maxLines = 1) }
            }
        }
    }
}

@Composable
internal fun StartupUpdateDialog(
    release: AppReleaseInfo, updateState: AppUpdateState,
    onDownloadUpdate: (AppReleaseInfo) -> Unit, onCancelDownload: () -> Unit, onRunInBackground: () -> Unit,
    onInstallUpdate: (String) -> Unit, onOpenUrl: (String) -> Unit, onDismiss: () -> Unit,
) {
    val dl = updateState as? AppUpdateState.Downloading; val ready = updateState as? AppUpdateState.ReadyToInstall
    AlertDialog(
        onDismissRequest = { if (dl != null) onRunInBackground() else onDismiss() }, shape = AppShapes.Card,
        title = { PanelHeader(Icons.Rounded.NewReleases, AppTheme.status.success, AppTheme.status.success.copy(alpha = 0.14f), stringResource(R.string.about_new_version, release.tagName), releaseSubtitle(release), AppTheme.status.success) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (release.body.isNotBlank()) ReleaseNotesBox(release.body, 220)
                when {
                    dl != null -> DownloadProgress(dl, onCancelDownload, onRunInBackground)
                    ready != null -> AdaptiveUpdateButtonRow(stringResource(R.string.update_dialog_later), onDismiss, priLabel = stringResource(R.string.about_install_now), priIcon = Icons.Rounded.InstallMobile, onPri = { onInstallUpdate(ready.apkPath) })
                    else -> {
                        (updateState as? AppUpdateState.Error)?.let { Text(it.message, style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily), color = AppTheme.status.warning) }
                        AdaptiveUpdateButtonRow(stringResource(R.string.about_open_releases), { onOpenUrl(release.htmlUrl); onDismiss() }, priLabel = release.apkAsset?.let { stringResource(R.string.about_download_install) }, priIcon = Icons.Rounded.Download, onPri = release.apkAsset?.let { { onDownloadUpdate(release) } })
                    }
                }
            }
        },
        confirmButton = { if (dl == null && ready == null) TextButton(onDismiss) { Text(stringResource(R.string.update_dialog_later), color = AppTheme.colorScheme.onSurfaceVariant) } },
    )
}

@Composable
internal fun UpdateActionPanel(
    updateState: AppUpdateState, onCheckUpdate: () -> Unit, onDownloadUpdate: (AppReleaseInfo) -> Unit,
    onCancelDownload: () -> Unit, onInstallUpdate: (String) -> Unit, onOpenUrl: (String) -> Unit,
) {
    val scheme = AppTheme.colorScheme; val okBg = AppTheme.status.success.copy(alpha = 0.14f)
    Box(Modifier.fillMaxWidth().clip(AppShapes.Lg).background(currentSurfaceColor(SurfaceLevel.INSET)).border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), AppShapes.Lg).padding(14.dp)) {
        AnimatedContent(updateState, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "aboutUpdateState") { state ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (state) {
                    AppUpdateState.Idle -> {
                        PanelHeader(Icons.Rounded.SystemUpdate, scheme.primary, scheme.primaryContainer, stringResource(R.string.about_update_card_title), stringResource(R.string.about_update_card_idle_sub))
                        AdaptiveUpdateButtonRow("Releases", { onOpenUrl(AppUpdateRepository.RELEASES_URL) }, Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.settings_update_title), Icons.Rounded.Refresh, onPri = onCheckUpdate)
                    }
                    AppUpdateState.Checking -> Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(40.dp).clip(AppShapes.Md).background(scheme.primaryContainer), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(22.dp), color = scheme.primary) }
                        Text(stringResource(R.string.about_update_checking_msg), style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface)
                    }
                    is AppUpdateState.UpToDate -> {
                        PanelHeader(Icons.Rounded.CheckCircle, AppTheme.status.success, okBg, stringResource(R.string.about_update_uptodate_title), stringResource(R.string.about_update_uptodate_sub, state.currentVersion, state.latestTag?.let { stringResource(R.string.about_update_remote_tag, it) }.orEmpty()))
                        AdaptiveUpdateButtonRow("Releases", { onOpenUrl(AppUpdateRepository.RELEASES_URL) }, Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.about_recheck), Icons.Rounded.Refresh, priTonal = true, onPri = onCheckUpdate)
                    }
                    is AppUpdateState.NoReleaseYet -> {
                        PanelHeader(Icons.Rounded.Info, scheme.primary, scheme.primaryContainer, stringResource(R.string.settings_update_none), stringResource(R.string.about_no_release_sub))
                        AdaptiveUpdateButtonRow(stringResource(R.string.about_view_repo), { onOpenUrl(AppUpdateRepository.REPO_URL) }, priLabel = stringResource(R.string.about_recheck), onPri = onCheckUpdate)
                    }
                    is AppUpdateState.UpdateAvailable -> {
                        val r = state.release
                        PanelHeader(Icons.Rounded.NewReleases, AppTheme.status.success, okBg, stringResource(R.string.about_new_version, r.tagName), releaseSubtitle(r), AppTheme.status.success)
                        if (r.body.isNotBlank()) ReleaseNotesBox(r.body)
                        AdaptiveUpdateButtonRow(stringResource(R.string.about_open_releases), { onOpenUrl(r.htmlUrl) }, priLabel = r.apkAsset?.let { stringResource(R.string.about_download_install) }, priIcon = Icons.Rounded.Download, onPri = r.apkAsset?.let { { onDownloadUpdate(r) } })
                    }
                    is AppUpdateState.Downloading -> DownloadProgress(state, onCancelDownload)
                    is AppUpdateState.ReadyToInstall -> {
                        PanelHeader(Icons.Rounded.InstallMobile, AppTheme.status.success, okBg, stringResource(R.string.about_ready_title), state.release.tagName, AppTheme.status.success)
                        AdaptiveUpdateButtonRow(stringResource(R.string.about_recheck), onCheckUpdate, priLabel = stringResource(R.string.about_install_now), priIcon = Icons.Rounded.InstallMobile, onPri = { onInstallUpdate(state.apkPath) })
                    }
                    is AppUpdateState.Error -> {
                        PanelHeader(Icons.Rounded.ErrorOutline, AppTheme.status.warning, AppTheme.status.warning.copy(alpha = 0.14f), stringResource(R.string.about_update_card_title), state.message)
                        AdaptiveUpdateButtonRow(stringResource(R.string.about_open_releases), { onOpenUrl(AppUpdateRepository.RELEASES_URL) }, priLabel = stringResource(R.string.common_retry), onPri = onCheckUpdate)
                    }
                }
            }
        }
    }
}
