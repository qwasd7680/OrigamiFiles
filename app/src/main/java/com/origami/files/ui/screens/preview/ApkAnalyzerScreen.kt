package com.origami.files.ui.screens.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.ApkAnalysisReport
import com.origami.files.data.ApkArchiveInspector
import com.origami.files.data.ApkComponentInfo
import com.origami.files.data.ApkComponentKind
import com.origami.files.data.ApkPermissionInfo
import com.origami.files.data.ApkPermissionRisk
import com.origami.files.data.ApkSizeBreakdown
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.OrigamiSearchField
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.SubPageTopBar
import com.origami.files.ui.screens.ApkExtraAction
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ApkAnalyzerTab { OVERVIEW, SIGNING, COMPONENTS, PERMISSIONS, LIBS }

@Composable
fun ApkAnalyzerScreen(
    item: FileItem,
    analyzeLocal: suspend (FileItem) -> Result<Pair<FileItem, ApkAnalysisReport>>,
    onInstall: (FileItem) -> Unit,
    apkExtraAction: ApkExtraAction? = null,
    onBrowseArchive: (FileItem) -> Unit,
    onCopyText: (label: String, text: String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sideMargin = if (AppTheme.spacing.viewMode.isDesktop) {
        AppSpace.space20
    } else {
        AppTheme.spacing.mobileSideMargin
    }
    var loading by remember(item.path) { mutableStateOf(true) }
    var resolvedItem by remember(item.path) { mutableStateOf(item) }
    var report by remember(item.path) { mutableStateOf<ApkAnalysisReport?>(null) }
    var errorMessage by remember(item.path) { mutableStateOf<String?>(null) }
    var activeTab by remember(item.path) { mutableStateOf(ApkAnalyzerTab.OVERVIEW) }

    LaunchedEffect(item.path) {
        loading = true
        errorMessage = null
        analyzeLocal(item)
            .onSuccess { (prepared, analyzed) ->
                resolvedItem = prepared
                report = analyzed
            }
            .onFailure { errorMessage = it.message ?: "Failed to analyze APK" }
        loading = false
    }

    val r = report
    val spacing = AppTheme.spacing
    val compactInstall = spacing.screenWidth < spacing.ap(if (apkExtraAction == null) 360.dp else 416.dp)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE))
            .navigationBarsPadding(),
    ) {
        SubPageTopBar(
            title = if (activeTab == ApkAnalyzerTab.OVERVIEW || r == null) {
                stringResource(R.string.apk_analyzer_title)
            } else {
                r.appName
            },
            onBack = onClose,
            sideMargin = sideMargin,
            singleLineTitle = activeTab == ApkAnalyzerTab.OVERVIEW,
            actions = {
                if (!loading && r != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                    ) {
                        apkExtraAction?.let { action ->
                            GlassCircleButton(
                                icon = Icons.Rounded.Build,
                                contentDescription = stringResource(action.label),
                                onClick = { action.open(resolvedItem) },
                            )
                        }
                        GlassCircleButton(
                            icon = Icons.Rounded.FolderZip,
                            contentDescription = stringResource(R.string.apk_browse_contents_btn),
                            onClick = { onBrowseArchive(resolvedItem) },
                        )
                        if (compactInstall) {
                            FilledIconButton(
                                onClick = { onInstall(resolvedItem) },
                                modifier = Modifier.size(AppSpace.space44),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.InstallMobile,
                                    contentDescription = stringResource(R.string.apk_install_btn),
                                )
                            }
                        } else {
                            Button(
                                onClick = { onInstall(resolvedItem) },
                                shape = AppShapes.Full,
                                contentPadding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space6),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.InstallMobile,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(AppSpace.space4))
                                Text(
                                    text = stringResource(R.string.apk_install_btn),
                                    style = apkStyle(AppText.CAPTION1, emphasized = true),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            },
        )
        when {
            loading -> ApkStatusPanel(loading = true, message = stringResource(R.string.apk_analyzing))
            errorMessage != null || r == null -> ApkStatusPanel(
                loading = false,
                message = errorMessage ?: stringResource(R.string.common_unknown_error),
            )
            else -> {
                val tabs = listOf(
                    Triple(ApkAnalyzerTab.OVERVIEW, R.string.apk_tab_overview, null),
                    Triple(ApkAnalyzerTab.SIGNING, R.string.apk_tab_signing, null),
                    Triple(ApkAnalyzerTab.COMPONENTS, R.string.apk_tab_components, r.components.size),
                    Triple(ApkAnalyzerTab.PERMISSIONS, R.string.apk_tab_permissions, r.permissions.size),
                    Triple(
                        ApkAnalyzerTab.LIBS,
                        R.string.apk_tab_libs,
                        r.archive.nativeLibs.size + r.archive.libraryVersions.size,
                    ),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = sideMargin, vertical = AppSpace.space6),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    tabs.forEach { (tab, labelRes, count) ->
                        PillChip(
                            label = stringResource(labelRes),
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            count = count,
                        )
                    }
                }
                when (activeTab) {
                    ApkAnalyzerTab.OVERVIEW -> ApkOverviewTab(resolvedItem, r, sideMargin, onCopyText)
                    ApkAnalyzerTab.SIGNING -> ApkSigningTab(r, sideMargin, onCopyText)
                    ApkAnalyzerTab.COMPONENTS -> ApkComponentsTab(r.components, sideMargin, onCopyText)
                    ApkAnalyzerTab.PERMISSIONS -> ApkPermissionsTab(r.permissions, sideMargin, onCopyText)
                    ApkAnalyzerTab.LIBS -> ApkLibsTab(r, sideMargin, onCopyText)
                }
            }
        }
    }
}

@Composable
private fun ApkLazyTab(
    sideMargin: Dp,
    spacing: Dp = AppSpace.space12,
    content: LazyListScope.() -> Unit,
) = LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(
        start = sideMargin,
        end = sideMargin,
        top = AppSpace.space8,
        bottom = AppSpace.space28,
    ),
    verticalArrangement = Arrangement.spacedBy(spacing),
    content = content,
)

@Composable
private fun ApkOverviewTab(
    item: FileItem,
    report: ApkAnalysisReport,
    sideMargin: Dp,
    onCopyText: (String, String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    ApkLazyTab(sideMargin) {
        report.parseWarning?.let { w ->
            item(key = "apk_warn") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppShapes.Lg)
                        .background(AppTheme.status.warning.copy(alpha = 0.14f))
                        .padding(AppSpace.space12),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = AppTheme.status.warning,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(text = w, style = apkStyle(AppText.CAPTION1), color = scheme.onSurface)
                }
            }
        }
        item(key = "apk_hero") {
            ApkCard {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space14),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FileThumbnail(item = item, size = 64.dp, shape = AppShapes.Lg)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space3),
                        ) {
                            Text(
                                text = report.appName,
                                style = apkStyle(AppText.TITLE3, emphasized = true),
                                color = scheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (report.packageName.isNotBlank()) {
                                Row(
                                    modifier = Modifier
                                        .clip(AppShapes.Sm)
                                        .clickable { onCopyText("Package", report.packageName) },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
                                ) {
                                    Text(
                                        text = report.packageName,
                                        style = apkStyle(AppText.CAPTION1),
                                        color = scheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = null,
                                        tint = scheme.primary,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                            }
                            Text(
                                text = "v${report.versionName} (${report.versionCode})",
                                style = apkStyle(AppText.CAPTION1),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    ApkInstallCompareBadges(report.installedCompare)
                }
            }
        }
        if (report.archive.techTags.isNotEmpty() || report.archive.packers.isNotEmpty()) {
            item(key = "apk_tech_packers") {
                SectionCard(stringResource(R.string.apk_section_tech_packer)) {
                    ApkBadgeFlow {
                        report.archive.packers.forEach {
                            ApkTintedBadge(
                                text = stringResource(R.string.apk_packer_badge, it.name),
                                tint = AppTheme.status.warning,
                            )
                        }
                        report.archive.techTags.forEach {
                            ApkTintedBadge(text = it, tint = scheme.primary)
                        }
                    }
                    report.archive.packers.forEach {
                        Text(
                            text = it.evidence,
                            style = apkStyle(AppText.CAPTION2, mono = true),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        item(key = "apk_sdk_flags") {
            SectionCard(stringResource(R.string.apk_section_sdk_flags)) {
                KeyValueLine(
                    label = stringResource(R.string.apk_min_sdk),
                    value = ApkArchiveInspector.formatApiLabel(report.minSdk),
                )
                KeyValueLine(
                    label = stringResource(R.string.apk_target_sdk),
                    value = ApkArchiveInspector.formatApiLabel(report.targetSdk),
                )
                if (report.compileSdk > 0) {
                    KeyValueLine(
                        label = stringResource(R.string.apk_compile_sdk),
                        value = ApkArchiveInspector.formatApiLabel(report.compileSdk),
                    )
                }
                KeyValueLine(
                    label = stringResource(R.string.apk_abi_label),
                    value = report.archive.abis
                        .ifEmpty { listOf(stringResource(R.string.apk_abi_pure_java)) }
                        .joinToString(" · "),
                )
                report.sharedUserId?.let {
                    KeyValueLine(label = stringResource(R.string.apk_shared_uid), value = it)
                }
                val f = report.securityFlags
                val flags = listOfNotNull(
                    (R.string.apk_flag_debuggable to AppTheme.status.destructive).takeIf { f.debuggable },
                    (R.string.apk_flag_test_only to AppTheme.status.warning).takeIf { f.testOnly },
                    (R.string.apk_flag_cleartext to AppTheme.status.warning).takeIf { f.usesCleartextTraffic },
                    (R.string.apk_flag_backup to AppAccents.indigo).takeIf { f.allowBackup },
                    (R.string.apk_flag_large_heap to AppAccents.teal).takeIf { f.largeHeap },
                )
                if (flags.isNotEmpty()) {
                    ApkBadgeFlow {
                        flags.forEach { (res, tint) -> ApkTintedBadge(stringResource(res), tint) }
                    }
                }
            }
        }
        item(key = "apk_size_breakdown") { ApkSizeBreakdownCard(report.archive.sizeBreakdown) }
        if (report.archive.largestEntries.isNotEmpty()) {
            item(key = "apk_largest") {
                SectionCard(stringResource(R.string.apk_section_largest), AppSpace.space8) {
                    report.archive.largestEntries.take(15).forEach { e ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = e.path,
                                style = apkStyle(AppText.CAPTION1),
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.MiddleEllipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(AppSpace.space8))
                            Text(
                                text = FileFormatters.formatBytes(e.compressedBytes),
                                style = apkStyle(AppText.CAPTION1, emphasized = true),
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        if (report.features.isNotEmpty()) {
            item(key = "apk_features") {
                SectionCard(stringResource(R.string.apk_section_features, report.features.size), AppSpace.space8) {
                    ApkBadgeFlow {
                        report.features.forEach {
                            ApkTintedBadge(
                                text = it.removePrefix("android.hardware.").removePrefix("android.software."),
                                tint = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApkSizeBreakdownCard(b: ApkSizeBreakdown) {
    val scheme = AppTheme.colorScheme
    val slices = listOf(
        Triple(
            stringResource(R.string.apk_cat_dex, b.dexCount),
            b.dexCompressedBytes to b.dexUncompressedBytes,
            AppAccents.blue,
        ),
        Triple(
            stringResource(R.string.apk_cat_native, b.nativeCount),
            b.nativeCompressedBytes to b.nativeUncompressedBytes,
            AppAccents.purple,
        ),
        Triple(
            stringResource(R.string.apk_cat_res),
            b.resCompressedBytes to b.resUncompressedBytes,
            AppAccents.teal,
        ),
        Triple(
            stringResource(R.string.apk_cat_assets),
            b.assetsCompressedBytes to b.assetsUncompressedBytes,
            AppAccents.orange,
        ),
        Triple(
            stringResource(R.string.apk_cat_other),
            b.otherCompressedBytes to b.otherUncompressedBytes,
            AppAccents.gray,
        ),
    ).filter { it.second.first > 0L || it.second.second > 0L }
    val total = slices.sumOf { it.second.first }.coerceAtLeast(1L)
    SectionCard(stringResource(R.string.apk_section_size_breakdown)) {
        Text(
            text = stringResource(
                R.string.apk_size_summary,
                FileFormatters.formatBytes(b.fileSizeBytes),
                FileFormatters.formatBytes(b.totalUncompressedBytes),
                b.totalEntries,
            ),
            style = apkStyle(AppText.CAPTION1),
            color = scheme.onSurfaceVariant,
        )
        if (slices.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
                    .clip(AppShapes.Full)
                    .background(scheme.surfaceVariant),
                horizontalArrangement = Arrangement.spacedBy(1.5.dp),
            ) {
                slices.forEach { (_, s, c) ->
                    Box(
                        modifier = Modifier
                            .weight((s.first.toFloat() / total).coerceAtLeast(0.02f))
                            .fillMaxHeight()
                            .background(c),
                    )
                }
            }
        }
        slices.forEach { (label, s, c) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(AppShapes.Full)
                        .background(c),
                )
                Text(
                    text = label,
                    style = apkStyle(AppText.CAPTION1, emphasized = true),
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${FileFormatters.formatBytes(s.first)} (${(s.first * 100.0 / total).toInt()}%)",
                    style = apkStyle(AppText.CAPTION1),
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ApkSigningTab(
    report: ApkAnalysisReport,
    sideMargin: Dp,
    onCopyText: (String, String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val labels = report.archive.signingSchemes.activeLabels
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
    ApkLazyTab(sideMargin) {
        item(key = "apk_schemes") {
            ApkCard {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = scheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.apk_section_schemes),
                            style = apkStyle(AppText.SUBHEADLINE, emphasized = true),
                            color = scheme.onSurface,
                        )
                    }
                    if (labels.isEmpty()) {
                        Text(
                            text = stringResource(R.string.apk_scheme_none),
                            style = apkStyle(AppText.CAPTION1),
                            color = AppTheme.status.warning,
                        )
                    } else {
                        ApkBadgeFlow(spacing = AppSpace.space8) {
                            labels.forEach { ApkTintedBadge(it, AppTheme.status.success) }
                        }
                    }
                }
            }
        }
        if (report.archive.fileSha256.isNotBlank()) {
            item(key = "apk_file_sha256") {
                ApkCard(onClick = { onCopyText("APK SHA-256", report.archive.fileSha256) }) {
                    CopyableHashBlock(
                        label = "${stringResource(R.string.apk_section_file_hash)} · SHA-256",
                        value = report.archive.fileSha256,
                        onClick = { onCopyText("APK SHA-256", report.archive.fileSha256) },
                        inset = false,
                    )
                }
            }
        }
        item(key = "apk_certs_header") {
            SectionHeader(stringResource(R.string.apk_section_certificates, report.certificates.size))
        }
        if (report.certificates.isEmpty()) {
            item(key = "apk_certs_empty") {
                ApkCard {
                    Text(
                        text = stringResource(R.string.apk_cert_none),
                        style = apkStyle(AppText.FOOTNOTE),
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(report.certificates, key = { it.sha256 }) { cert ->
                ApkCard {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = cert.sigAlgName.ifBlank { "X.509" },
                                style = apkStyle(AppText.SUBHEADLINE, emphasized = true),
                                color = scheme.primary,
                            )
                            if (cert.isExpired) {
                                ApkTintedBadge(
                                    text = stringResource(R.string.apk_cert_expired),
                                    tint = AppTheme.status.destructive,
                                )
                            }
                        }
                        KeyValueLine(stringResource(R.string.apk_cert_subject), cert.subject)
                        if (cert.issuer.isNotBlank() && cert.issuer != cert.subject) {
                            KeyValueLine(stringResource(R.string.apk_cert_issuer), cert.issuer)
                        }
                        if (cert.notBeforeMs > 0L && cert.notAfterMs > 0L) {
                            KeyValueLine(
                                label = stringResource(R.string.apk_cert_validity),
                                value = "${dateFmt.format(Date(cert.notBeforeMs))} ~ ${dateFmt.format(Date(cert.notAfterMs))}",
                            )
                        }
                        KeyValueLine(stringResource(R.string.apk_cert_serial), cert.serialNumber)
                        CopyableHashBlock(
                            label = "SHA-256",
                            value = cert.sha256,
                            onClick = { onCopyText("Cert SHA-256", cert.sha256) },
                        )
                        CopyableHashBlock(
                            label = "SHA-1",
                            value = cert.sha1,
                            onClick = { onCopyText("Cert SHA-1", cert.sha1) },
                        )
                    }
                }
            }
        }
    }
}

private val COMPONENT_LABELS = mapOf(
    ApkComponentKind.ACTIVITY to R.string.apk_comp_activity,
    ApkComponentKind.SERVICE to R.string.apk_comp_service,
    ApkComponentKind.RECEIVER to R.string.apk_comp_receiver,
    ApkComponentKind.PROVIDER to R.string.apk_comp_provider,
)

@Composable
private fun ApkComponentsTab(
    components: List<ApkComponentInfo>,
    sideMargin: Dp,
    onCopyText: (String, String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    var selectedKind by remember { mutableStateOf(ApkComponentKind.ACTIVITY) }
    var query by remember { mutableStateOf("") }
    val counts = remember(components) {
        ApkComponentKind.entries.associateWith { k -> components.count { it.kind == k } }
    }
    val filtered = remember(components, selectedKind, query) {
        val q = query.trim()
        components.filter {
            it.kind == selectedKind &&
                (q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.simpleName.contains(q, ignoreCase = true))
        }
    }
    FilterableTabList(
        sideMargin = sideMargin,
        query = query,
        onQueryChange = { query = it },
        searchRes = R.string.apk_comp_search_hint,
        emptyRes = R.string.apk_comp_empty,
        items = filtered,
        itemKey = { "${it.kind.name}_${it.name}" },
        filters = {
            ApkComponentKind.entries.forEach { k ->
                PillChip(
                    label = stringResource(COMPONENT_LABELS.getValue(k)),
                    selected = selectedKind == k,
                    onClick = { selectedKind = k },
                    count = counts[k] ?: 0,
                )
            }
        },
    ) { comp ->
        ApkCard(padding = AppSpace.space12, onClick = { onCopyText(comp.kind.name, comp.name) }) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = comp.simpleName,
                        style = apkStyle(AppText.SUBHEADLINE, emphasized = true, mono = true),
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
                        if (comp.exported) {
                            ApkTintedBadge(
                                text = stringResource(R.string.apk_comp_exported),
                                tint = if (comp.permission == null) AppTheme.status.warning else scheme.primary,
                            )
                        }
                        if (!comp.enabled) {
                            ApkTintedBadge(
                                text = stringResource(R.string.apk_comp_disabled),
                                tint = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                val extras = listOfNotNull(
                    comp.processName?.let { "process: $it" },
                    comp.permission?.let { "perm: ${it.substringAfterLast('.')}" },
                )
                if (extras.isNotEmpty()) {
                    Text(
                        text = extras.joinToString(" · "),
                        style = apkStyle(AppText.CAPTION2),
                        color = scheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ApkPermissionsTab(
    permissions: List<ApkPermissionInfo>,
    sideMargin: Dp,
    onCopyText: (String, String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    var selectedRisk by remember { mutableStateOf<ApkPermissionRisk?>(null) }
    var query by remember { mutableStateOf("") }
    val riskCounts = remember(permissions) {
        ApkPermissionRisk.entries.associateWith { r -> permissions.count { it.risk == r } }
    }
    val filtered = remember(permissions, selectedRisk, query) {
        val q = query.trim()
        permissions.filter {
            (selectedRisk == null || it.risk == selectedRisk) &&
                (q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.shortName.contains(q, ignoreCase = true))
        }
    }
    FilterableTabList(
        sideMargin = sideMargin,
        query = query,
        onQueryChange = { query = it },
        searchRes = R.string.apk_perm_search_hint,
        emptyRes = R.string.apk_perm_empty,
        items = filtered,
        itemKey = { it.name },
        filters = {
            PillChip(
                label = stringResource(R.string.apk_perm_all),
                selected = selectedRisk == null,
                onClick = { selectedRisk = null },
                count = permissions.size,
            )
            ApkPermissionRisk.entries.forEach { risk ->
                riskCounts[risk]?.takeIf { it > 0 }?.let {
                    PillChip(
                        label = permissionRiskLabel(risk),
                        selected = selectedRisk == risk,
                        onClick = { selectedRisk = risk },
                        count = it,
                    )
                }
            }
        },
    ) { perm ->
        val riskTint = when (perm.risk) {
            ApkPermissionRisk.DANGEROUS -> AppTheme.status.destructive
            ApkPermissionRisk.SPECIAL -> AppTheme.status.warning
            ApkPermissionRisk.NORMAL -> AppAccents.blue
            ApkPermissionRisk.CUSTOM -> scheme.onSurfaceVariant
        }
        val descRes = permissionDescriptionRes(perm.descriptionKey)
        ApkCard(padding = AppSpace.space12, onClick = { onCopyText("Permission", perm.name) }) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    ) {
                        Icon(
                            imageVector = if (
                                perm.risk == ApkPermissionRisk.DANGEROUS || perm.risk == ApkPermissionRisk.SPECIAL
                            ) {
                                Icons.Rounded.Security
                            } else {
                                Icons.Rounded.Shield
                            },
                            contentDescription = null,
                            tint = riskTint,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = descRes?.let { stringResource(it) } ?: perm.name,
                            style = apkStyle(
                                token = if (descRes != null) AppText.SUBHEADLINE else AppText.CAPTION1,
                                emphasized = true,
                                mono = descRes == null,
                            ),
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(AppSpace.space6))
                    ApkTintedBadge(text = permissionRiskLabel(perm.risk), tint = riskTint)
                }
                if (descRes != null) {
                    Text(
                        text = perm.name,
                        style = apkStyle(AppText.CAPTION2, mono = true),
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ApkLibsTab(
    report: ApkAnalysisReport,
    sideMargin: Dp,
    onCopyText: (String, String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    var selectedAbi by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    val libs = remember(report.archive.nativeLibs, selectedAbi, query) {
        val q = query.trim()
        report.archive.nativeLibs.filter {
            (selectedAbi == null || it.abi == selectedAbi) &&
                (
                    q.isEmpty() ||
                        it.name.contains(q, ignoreCase = true) ||
                        it.knownLabel?.contains(q, ignoreCase = true) == true ||
                        it.knownCategory?.contains(q, ignoreCase = true) == true
                    )
        }.distinctBy { it.path }
    }
    val versions = remember(report.archive.libraryVersions, query) {
        val q = query.trim()
        report.archive.libraryVersions.filter {
            q.isEmpty() || it.artifact.contains(q, ignoreCase = true) || it.version.contains(q, ignoreCase = true)
        }.distinctBy { it.artifact to it.version }
    }
    val showPerCardAbi = selectedAbi == null && report.archive.abis.size > 1
    val suffix = selectedAbi?.let { " · $it" } ?: report.archive.abis.singleOrNull()?.let { " · $it" }.orEmpty()
    FilterableTabList(
        sideMargin = sideMargin,
        query = query,
        onQueryChange = { query = it },
        searchRes = R.string.apk_libs_search_hint,
        emptyRes = R.string.apk_libs_empty,
        items = libs,
        itemKey = { it.path },
        headerText = stringResource(R.string.apk_libs_native_section, libs.size) + suffix,
        filters = if (report.archive.abis.size > 1) {
            {
                PillChip(
                    label = stringResource(R.string.apk_perm_all),
                    selected = selectedAbi == null,
                    onClick = { selectedAbi = null },
                )
                report.archive.abis.forEach { abi ->
                    PillChip(
                        label = abi,
                        selected = selectedAbi == abi,
                        onClick = { selectedAbi = abi },
                    )
                }
            }
        } else {
            null
        },
        footer = {
            if (versions.isNotEmpty()) {
                item(key = "libs_versions_header") {
                    SectionHeader(
                        text = stringResource(R.string.apk_libs_versions_section, versions.size),
                        top = AppSpace.space8,
                    )
                }
                items(versions, key = { "${it.artifact.length}:${it.artifact}${it.version}" }) { ver ->
                    DashboardCard(
                        padding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space10),
                        onClick = { onCopyText("Library", "${ver.artifact}:${ver.version}") },
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = ver.artifact,
                                style = apkStyle(AppText.CAPTION1, emphasized = true, mono = true),
                                color = scheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.MiddleEllipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(AppSpace.space8))
                            ApkTintedBadge(text = ver.version, tint = scheme.primary)
                        }
                    }
                }
            }
        },
    ) { lib ->
        ApkCard(padding = AppSpace.space12, onClick = { onCopyText("Native Lib", lib.path) }) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Memory,
                            contentDescription = null,
                            tint = AppAccents.purple,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = lib.name,
                            style = apkStyle(AppText.SUBHEADLINE, emphasized = true),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (showPerCardAbi) {
                        Spacer(Modifier.width(AppSpace.space6))
                        ApkTintedBadge(text = lib.abi, tint = AppAccents.indigo)
                    }
                }
                lib.knownLabel?.let { label ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ApkTintedBadge(text = label, tint = scheme.primary)
                        lib.knownCategory?.let {
                            Text(text = it, style = apkStyle(AppText.CAPTION2), color = scheme.onSurfaceVariant)
                        }
                    }
                }
                Text(
                    text = "${FileFormatters.formatBytes(lib.compressedBytes)} / " +
                        FileFormatters.formatBytes(lib.uncompressedBytes),
                    style = apkStyle(AppText.CAPTION2),
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun <T> FilterableTabList(
    sideMargin: Dp,
    query: String,
    onQueryChange: (String) -> Unit,
    searchRes: Int,
    emptyRes: Int,
    items: List<T>,
    itemKey: (T) -> Any,
    headerText: String? = null,
    filters: (@Composable RowScope.() -> Unit)? = null,
    footer: LazyListScope.() -> Unit = {},
    itemContent: @Composable (T) -> Unit,
) = ApkLazyTab(sideMargin, AppSpace.space10) {
    item(key = "tab_filters") {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
            if (filters != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    content = filters,
                )
            }
            OrigamiSearchField(
                query = query,
                onQueryChange = onQueryChange,
                placeholder = stringResource(searchRes),
            )
        }
    }
    if (headerText != null) item(key = "tab_header") { SectionHeader(headerText) }
    if (items.isEmpty()) {
        item(key = "tab_empty") {
            ApkCard {
                Text(
                    text = stringResource(emptyRes),
                    style = apkStyle(AppText.FOOTNOTE),
                    color = AppTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    } else {
        items(items, key = itemKey) { itemContent(it) }
    }
    footer()
}

@Composable
private fun SectionCard(
    title: String,
    spacing: Dp = AppSpace.space10,
    content: @Composable ColumnScope.() -> Unit,
) = ApkCard {
    Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
        Text(
            text = title,
            style = apkStyle(AppText.SUBHEADLINE, emphasized = true),
            color = AppTheme.colorScheme.onSurface,
        )
        content()
    }
}

@Composable
private fun SectionHeader(text: String, top: Dp = AppSpace.space4) = Text(
    text = text,
    style = apkStyle(AppText.SUBHEADLINE, emphasized = true),
    color = AppTheme.colorScheme.onSurface,
    modifier = Modifier.padding(top = top, start = AppSpace.space4),
)

@Composable
private fun CopyableHashBlock(
    label: String,
    value: String,
    onClick: () -> Unit,
    inset: Boolean = true,
) = Column(
    modifier = Modifier
        .fillMaxWidth()
        .let {
            if (inset) {
                it
                    .clip(AppShapes.Md)
                    .background(currentSurfaceColor(SurfaceLevel.PAGE))
                    .clickable(onClick = onClick)
                    .padding(AppSpace.space10)
            } else {
                it
            }
        },
    verticalArrangement = Arrangement.spacedBy(AppSpace.space3),
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = apkStyle(if (inset) AppText.CAPTION2 else AppText.SUBHEADLINE, emphasized = true),
            color = if (inset) scheme.primary else scheme.onSurface,
        )
        Icon(
            imageVector = Icons.Rounded.ContentCopy,
            contentDescription = null,
            tint = scheme.primary,
            modifier = Modifier.size(if (inset) 13.dp else 16.dp),
        )
    }
    Text(
        text = value,
        style = apkStyle(if (inset) AppText.CAPTION2 else AppText.CAPTION1, mono = true),
        color = if (inset) scheme.onSurface else scheme.onSurfaceVariant,
    )
}

@Composable
private fun KeyValueLine(label: String, value: String) = Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.Top,
) {
    Text(
        text = label,
        style = apkStyle(AppText.CAPTION1),
        color = AppTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.width(AppSpace.space12))
    Text(
        text = value,
        style = apkStyle(AppText.CAPTION1, emphasized = true),
        color = AppTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f, fill = false),
    )
}

private val RISK_LABELS = mapOf(
    ApkPermissionRisk.DANGEROUS to R.string.apk_perm_dangerous,
    ApkPermissionRisk.SPECIAL to R.string.apk_perm_special,
    ApkPermissionRisk.NORMAL to R.string.apk_perm_normal,
    ApkPermissionRisk.CUSTOM to R.string.apk_perm_custom,
)

@Composable
private fun permissionRiskLabel(risk: ApkPermissionRisk) = stringResource(RISK_LABELS.getValue(risk))

private val PERMISSION_DESC_RES = mapOf(
    "camera" to R.string.apk_perm_desc_camera,
    "microphone" to R.string.apk_perm_desc_microphone,
    "fine_location" to R.string.apk_perm_desc_fine_location,
    "coarse_location" to R.string.apk_perm_desc_coarse_location,
    "bg_location" to R.string.apk_perm_desc_bg_location,
    "read_storage" to R.string.apk_perm_desc_read_storage,
    "write_storage" to R.string.apk_perm_desc_write_storage,
    "read_images" to R.string.apk_perm_desc_read_images,
    "read_video" to R.string.apk_perm_desc_read_video,
    "read_audio" to R.string.apk_perm_desc_read_audio,
    "read_contacts" to R.string.apk_perm_desc_read_contacts,
    "write_contacts" to R.string.apk_perm_desc_write_contacts,
    "accounts" to R.string.apk_perm_desc_accounts,
    "call_log" to R.string.apk_perm_desc_call_log,
    "call_phone" to R.string.apk_perm_desc_call_phone,
    "phone_state" to R.string.apk_perm_desc_phone_state,
    "sms" to R.string.apk_perm_desc_sms,
    "calendar" to R.string.apk_perm_desc_calendar,
    "sensors" to R.string.apk_perm_desc_sensors,
    "activity" to R.string.apk_perm_desc_activity,
    "notifications" to R.string.apk_perm_desc_notifications,
    "bluetooth" to R.string.apk_perm_desc_bluetooth,
    "nearby_wifi" to R.string.apk_perm_desc_nearby_wifi,
    "all_files" to R.string.apk_perm_desc_all_files,
    "install_packages" to R.string.apk_perm_desc_install_packages,
    "overlay" to R.string.apk_perm_desc_overlay,
    "write_settings" to R.string.apk_perm_desc_write_settings,
    "usage_stats" to R.string.apk_perm_desc_usage_stats,
    "query_packages" to R.string.apk_perm_desc_query_packages,
    "battery_opt" to R.string.apk_perm_desc_battery_opt,
    "exact_alarm" to R.string.apk_perm_desc_exact_alarm,
    "accessibility" to R.string.apk_perm_desc_accessibility,
    "device_admin" to R.string.apk_perm_desc_device_admin,
    "vpn" to R.string.apk_perm_desc_vpn,
    "notification_listener" to R.string.apk_perm_desc_notification_listener,
    "internet" to R.string.apk_perm_desc_internet,
    "network_state" to R.string.apk_perm_desc_network_state,
    "wifi_state" to R.string.apk_perm_desc_wifi_state,
    "foreground_service" to R.string.apk_perm_desc_foreground_service,
    "wake_lock" to R.string.apk_perm_desc_wake_lock,
    "boot_completed" to R.string.apk_perm_desc_boot_completed,
    "vibrate" to R.string.apk_perm_desc_vibrate,
    "nfc" to R.string.apk_perm_desc_nfc,
    "biometric" to R.string.apk_perm_desc_biometric,
)

internal fun permissionDescriptionRes(key: String?): Int? = PERMISSION_DESC_RES[key]
