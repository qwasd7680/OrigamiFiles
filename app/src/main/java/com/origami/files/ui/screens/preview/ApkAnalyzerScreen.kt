package com.origami.files.ui.screens.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.ApkAnalysisReport
import com.origami.files.data.ApkArchiveInspector
import com.origami.files.data.ApkCertificateInfo
import com.origami.files.data.ApkComponentInfo
import com.origami.files.data.ApkComponentKind
import com.origami.files.data.ApkInstallRelation
import com.origami.files.data.ApkNativeLibInfo
import com.origami.files.data.ApkPermissionInfo
import com.origami.files.data.ApkPermissionRisk
import com.origami.files.data.ApkSizeBreakdown
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ApkAnalyzerTab {
    OVERVIEW,
    SIGNING,
    COMPONENTS,
    PERMISSIONS,
    LIBS,
}

@Composable
fun ApkAnalyzerScreen(
    item: FileItem,
    analyzeLocal: suspend (FileItem) -> Result<Pair<FileItem, ApkAnalysisReport>>,
    onInstall: (FileItem) -> Unit,
    onOpenToolkit: (FileItem) -> Unit = {},
    onBrowseArchive: (FileItem) -> Unit,
    onCopyText: (label: String, text: String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val spacing = AppTheme.spacing
    val sideMargin = if (spacing.viewMode.isDesktop) AppSpace.space20 else spacing.mobileSideMargin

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
                loading = false
            }
            .onFailure { err ->
                errorMessage = err.message ?: "Failed to analyze APK"
                loading = false
            }
    }

    val currentReport = report
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE))
            .navigationBarsPadding(),
    ) {
        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = sideMargin, vertical = AppSpace.space10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
        ) {
            GlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.common_back),
                onClick = onClose,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (activeTab == ApkAnalyzerTab.OVERVIEW || currentReport == null) {
                        stringResource(R.string.apk_analyzer_title)
                    } else {
                        currentReport.appName
                    },
                    style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!loading && currentReport != null) {
                GlassCircleButton(
                    icon = Icons.Rounded.Build,
                    contentDescription = stringResource(R.string.apk_toolkit_btn),
                    onClick = { onOpenToolkit(resolvedItem) },
                )
                GlassCircleButton(
                    icon = Icons.Rounded.FolderZip,
                    contentDescription = stringResource(R.string.apk_browse_contents_btn),
                    onClick = { onBrowseArchive(resolvedItem) },
                )
                Button(
                    onClick = { onInstall(resolvedItem) },
                    shape = AppShapes.Full,
                    contentPadding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space6),
                ) {
                    Icon(Icons.Rounded.InstallMobile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(AppSpace.space4))
                    Text(
                        text = stringResource(R.string.apk_install_btn),
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        maxLines = 1,
                    )
                }
            }
        }

        when {
            loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                    ) {
                        LoadingIndicator(modifier = Modifier.size(38.dp))
                        Text(
                            text = stringResource(R.string.apk_analyzing),
                            style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            errorMessage != null || currentReport == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(AppSpace.space24),
                    contentAlignment = Alignment.Center,
                ) {
                    DashboardCard(padding = PaddingValues(AppSpace.space20)) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = AppTheme.status.warning,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = errorMessage ?: stringResource(R.string.common_unknown_error),
                                style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                            )
                        }
                    }
                }
            }
            else -> {
                val r = currentReport
                // Scrollable Tab Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = sideMargin, vertical = AppSpace.space6),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    AnalyzerTabPill(
                        label = stringResource(R.string.apk_tab_overview),
                        selected = activeTab == ApkAnalyzerTab.OVERVIEW,
                        onClick = { activeTab = ApkAnalyzerTab.OVERVIEW },
                    )
                    AnalyzerTabPill(
                        label = stringResource(R.string.apk_tab_signing),
                        selected = activeTab == ApkAnalyzerTab.SIGNING,
                        onClick = { activeTab = ApkAnalyzerTab.SIGNING },
                    )
                    AnalyzerTabPill(
                        label = "${stringResource(R.string.apk_tab_components)} (${r.components.size})",
                        selected = activeTab == ApkAnalyzerTab.COMPONENTS,
                        onClick = { activeTab = ApkAnalyzerTab.COMPONENTS },
                    )
                    AnalyzerTabPill(
                        label = "${stringResource(R.string.apk_tab_permissions)} (${r.permissions.size})",
                        selected = activeTab == ApkAnalyzerTab.PERMISSIONS,
                        onClick = { activeTab = ApkAnalyzerTab.PERMISSIONS },
                    )
                    val libsTotal = r.archive.nativeLibs.size + r.archive.libraryVersions.size
                    AnalyzerTabPill(
                        label = "${stringResource(R.string.apk_tab_libs)} ($libsTotal)",
                        selected = activeTab == ApkAnalyzerTab.LIBS,
                        onClick = { activeTab = ApkAnalyzerTab.LIBS },
                    )
                }

                when (activeTab) {
                    ApkAnalyzerTab.OVERVIEW -> ApkOverviewTab(
                        item = resolvedItem,
                        report = r,
                        sideMargin = sideMargin,
                        onCopyText = onCopyText,
                    )
                    ApkAnalyzerTab.SIGNING -> ApkSigningTab(
                        report = r,
                        sideMargin = sideMargin,
                        onCopyText = onCopyText,
                    )
                    ApkAnalyzerTab.COMPONENTS -> ApkComponentsTab(
                        components = r.components,
                        sideMargin = sideMargin,
                        onCopyText = onCopyText,
                    )
                    ApkAnalyzerTab.PERMISSIONS -> ApkPermissionsTab(
                        permissions = r.permissions,
                        sideMargin = sideMargin,
                        onCopyText = onCopyText,
                    )
                    ApkAnalyzerTab.LIBS -> ApkLibsTab(
                        report = r,
                        sideMargin = sideMargin,
                        onCopyText = onCopyText,
                    )
                }
            }
        }
    }
}

@Composable
private fun AnalyzerTabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(if (selected) scheme.primary else currentSurfaceColor(SurfaceLevel.CARD))
            .then(
                if (!selected) Modifier.border(AppSizes.hairline, scheme.outlineVariant.copy(alpha = 0.7f), AppShapes.Full)
                else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpace.space14, vertical = AppSpace.space7),
    ) {
        Text(
            text = label,
            style = AppText.FOOTNOTE.style(emphasized = selected, fontFamily = AppTheme.fontFamily),
            color = if (selected) scheme.onPrimary else scheme.onSurface,
            maxLines = 1,
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Tab 1: Overview (Identity, Installed Diff, Tech/Packers, SDK/Flags, Size Bar)
// ═══════════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApkOverviewTab(
    item: FileItem,
    report: ApkAnalysisReport,
    sideMargin: androidx.compose.ui.unit.Dp,
    onCopyText: (String, String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = sideMargin,
            end = sideMargin,
            top = AppSpace.space8,
            bottom = AppSpace.space28,
        ),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        // Parse warning banner if any
        report.parseWarning?.let { warning ->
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
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AppTheme.status.warning, modifier = Modifier.size(18.dp))
                    Text(
                        text = warning,
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                    )
                }
            }
        }

        // Hero Identity Card
        item(key = "apk_hero") {
            DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space14),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FileThumbnail(
                            item = item,
                            size = 64.dp,
                            shape = AppShapes.Lg,
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = report.appName,
                                style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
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
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = report.packageName,
                                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                        color = scheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(12.dp))
                                }
                            }
                            Text(
                                text = "v${report.versionName} (${report.versionCode})",
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Installed Version & Signature Comparison Badges
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    ) {
                        val cmp = report.installedCompare
                        val (relLabel, relColor) = when (cmp.relation) {
                            ApkInstallRelation.UPGRADE -> stringResource(
                                R.string.apk_install_upgrade,
                                cmp.installedVersionName.orEmpty(),
                                cmp.installedVersionCode ?: 0L,
                            ) to AppTheme.status.success
                            ApkInstallRelation.SAME_VERSION -> stringResource(R.string.apk_install_same) to AppAccents.blue
                            ApkInstallRelation.DOWNGRADE -> stringResource(
                                R.string.apk_install_downgrade,
                                cmp.installedVersionName.orEmpty(),
                                cmp.installedVersionCode ?: 0L,
                            ) to AppTheme.status.warning
                            ApkInstallRelation.UNKNOWN -> stringResource(R.string.apk_visibility_unknown) to scheme.onSurfaceVariant
                            ApkInstallRelation.NOT_INSTALLED -> stringResource(R.string.apk_install_not_installed) to scheme.onSurfaceVariant
                        }
                        SmallTagPill(text = relLabel, tint = relColor)

                        cmp.signatureMatches?.let { match ->
                            SmallTagPill(
                                text = stringResource(if (match) R.string.apk_sig_match else R.string.apk_sig_mismatch),
                                tint = if (match) AppTheme.status.success else AppTheme.status.destructive,
                            )
                        }
                    }
                }
            }
        }

        // Tech Stack & Packer Detection
        if (report.archive.techTags.isNotEmpty() || report.archive.packers.isNotEmpty()) {
            item(key = "apk_tech_packers") {
                DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                        Text(
                            text = stringResource(R.string.apk_section_tech_packer),
                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                        ) {
                            report.archive.packers.forEach { packer ->
                                SmallTagPill(
                                    text = stringResource(R.string.apk_packer_badge, packer.name),
                                    tint = AppTheme.status.warning,
                                )
                            }
                            report.archive.techTags.forEach { tag ->
                                SmallTagPill(text = tag, tint = scheme.primary)
                            }
                        }
                        report.archive.packers.forEach { packer ->
                            Text(
                                text = packer.evidence,
                                style = AppText.CAPTION2.style(fontFamily = FontFamily.Monospace),
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // SDK & Security Flags
        item(key = "apk_sdk_flags") {
            DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                    Text(
                        text = stringResource(R.string.apk_section_sdk_flags),
                        style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                    )
                    KeyValueLine(stringResource(R.string.apk_min_sdk), ApkArchiveInspector.formatApiLabel(report.minSdk))
                    KeyValueLine(stringResource(R.string.apk_target_sdk), ApkArchiveInspector.formatApiLabel(report.targetSdk))
                    if (report.compileSdk > 0) {
                        KeyValueLine(stringResource(R.string.apk_compile_sdk), ApkArchiveInspector.formatApiLabel(report.compileSdk))
                    }
                    KeyValueLine(
                        stringResource(R.string.apk_abi_label),
                        if (report.archive.abis.isEmpty()) stringResource(R.string.apk_abi_pure_java)
                        else report.archive.abis.joinToString(" · "),
                    )
                    report.sharedUserId?.let { uid ->
                        KeyValueLine(stringResource(R.string.apk_shared_uid), uid)
                    }

                    val flags = report.securityFlags
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    ) {
                        if (flags.debuggable) SmallTagPill(stringResource(R.string.apk_flag_debuggable), AppTheme.status.destructive)
                        if (flags.testOnly) SmallTagPill(stringResource(R.string.apk_flag_test_only), AppTheme.status.warning)
                        if (flags.usesCleartextTraffic) SmallTagPill(stringResource(R.string.apk_flag_cleartext), AppTheme.status.warning)
                        if (flags.allowBackup) SmallTagPill(stringResource(R.string.apk_flag_backup), AppAccents.indigo)
                        if (flags.largeHeap) SmallTagPill(stringResource(R.string.apk_flag_large_heap), AppAccents.teal)
                    }
                }
            }
        }

        // Package Composition Breakdown Bar
        item(key = "apk_size_breakdown") {
            ApkSizeBreakdownCard(breakdown = report.archive.sizeBreakdown)
        }

        // Top 15 Largest Internal Files
        if (report.archive.largestEntries.isNotEmpty()) {
            item(key = "apk_largest") {
                DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        Text(
                            text = stringResource(R.string.apk_section_largest),
                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                        report.archive.largestEntries.take(15).forEach { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = entry.path,
                                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.MiddleEllipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(AppSpace.space8))
                                Text(
                                    text = FileFormatters.formatBytes(entry.compressedBytes),
                                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Hardware / Software Features
        if (report.features.isNotEmpty()) {
            item(key = "apk_features") {
                DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        Text(
                            text = stringResource(R.string.apk_section_features, report.features.size),
                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                        ) {
                            report.features.forEach { feat ->
                                SmallTagPill(text = feat.removePrefix("android.hardware.").removePrefix("android.software."), tint = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApkSizeBreakdownCard(breakdown: ApkSizeBreakdown) {
    val scheme = AppTheme.colorScheme
    data class Slice(val label: String, val compressed: Long, val uncompressed: Long, val color: Color)

    val slices = listOf(
        Slice(stringResource(R.string.apk_cat_dex, breakdown.dexCount), breakdown.dexCompressedBytes, breakdown.dexUncompressedBytes, AppAccents.blue),
        Slice(stringResource(R.string.apk_cat_native, breakdown.nativeCount), breakdown.nativeCompressedBytes, breakdown.nativeUncompressedBytes, AppAccents.purple),
        Slice(stringResource(R.string.apk_cat_res), breakdown.resCompressedBytes, breakdown.resUncompressedBytes, AppAccents.teal),
        Slice(stringResource(R.string.apk_cat_assets), breakdown.assetsCompressedBytes, breakdown.assetsUncompressedBytes, AppAccents.orange),
        Slice(stringResource(R.string.apk_cat_other), breakdown.otherCompressedBytes, breakdown.otherUncompressedBytes, AppAccents.gray),
    ).filter { it.compressed > 0L || it.uncompressed > 0L }

    val totalComp = slices.sumOf { it.compressed }.coerceAtLeast(1L)

    DashboardCard(padding = PaddingValues(AppSpace.space16)) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
            Text(
                text = stringResource(R.string.apk_section_size_breakdown),
                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
            )
            Text(
                text = stringResource(
                    R.string.apk_size_summary,
                    FileFormatters.formatBytes(breakdown.fileSizeBytes),
                    FileFormatters.formatBytes(breakdown.totalUncompressedBytes),
                    breakdown.totalEntries,
                ),
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
            )

            // Stacked Composition Bar
            if (slices.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(AppShapes.Full)
                        .background(scheme.surfaceVariant),
                    horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                ) {
                    slices.forEach { s ->
                        val weight = (s.compressed.toFloat() / totalComp.toFloat()).coerceAtLeast(0.02f)
                        Box(
                            modifier = Modifier
                                .weight(weight)
                                .fillMaxHeight()
                                .background(s.color),
                        )
                    }
                }
            }

            slices.forEach { s ->
                val pct = (s.compressed * 100.0 / totalComp).toInt()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(AppShapes.Full)
                            .background(s.color),
                    )
                    Text(
                        text = s.label,
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${FileFormatters.formatBytes(s.compressed)} ($pct%)",
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Tab 2: Signing Schemes, File SHA-256 & X.509 Certificates
// ═══════════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApkSigningTab(
    report: ApkAnalysisReport,
    sideMargin: androidx.compose.ui.unit.Dp,
    onCopyText: (String, String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val schemes = report.archive.signingSchemes
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = sideMargin,
            end = sideMargin,
            top = AppSpace.space8,
            bottom = AppSpace.space28,
        ),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        item(key = "apk_schemes") {
            DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.apk_section_schemes),
                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                    }
                    if (schemes.activeLabels.isEmpty()) {
                        Text(
                            text = stringResource(R.string.apk_scheme_none),
                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                            color = AppTheme.status.warning,
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        ) {
                            schemes.activeLabels.forEach { name ->
                                SmallTagPill(text = name, tint = AppTheme.status.success)
                            }
                        }
                    }
                }
            }
        }

        if (report.archive.fileSha256.isNotBlank()) {
            item(key = "apk_file_sha256") {
                DashboardCard(
                    padding = PaddingValues(AppSpace.space16),
                    onClick = { onCopyText("APK SHA-256", report.archive.fileSha256) },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${stringResource(R.string.apk_section_file_hash)} · SHA-256",
                                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                            )
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(16.dp))
                        }
                        Text(
                            text = report.archive.fileSha256,
                            style = AppText.CAPTION1.style(fontFamily = FontFamily.Monospace),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item(key = "apk_certs_header") {
            Text(
                text = stringResource(R.string.apk_section_certificates, report.certificates.size),
                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                modifier = Modifier.padding(top = AppSpace.space4, start = AppSpace.space4),
            )
        }

        if (report.certificates.isEmpty()) {
            item(key = "apk_certs_empty") {
                DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                    Text(
                        text = stringResource(R.string.apk_cert_none),
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(report.certificates, key = { it.sha256 }) { cert ->
                ApkCertificateCard(
                    cert = cert,
                    dateFmt = dateFmt,
                    onCopyText = onCopyText,
                )
            }
        }
    }
}

@Composable
private fun ApkCertificateCard(
    cert: ApkCertificateInfo,
    dateFmt: SimpleDateFormat,
    onCopyText: (String, String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    DashboardCard(padding = PaddingValues(AppSpace.space16)) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = cert.sigAlgName.ifBlank { "X.509" },
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.primary,
                )
                if (cert.isExpired) {
                    SmallTagPill(text = stringResource(R.string.apk_cert_expired), tint = AppTheme.status.destructive)
                }
            }
            KeyValueLine(stringResource(R.string.apk_cert_subject), cert.subject)
            if (cert.issuer.isNotBlank() && cert.issuer != cert.subject) {
                KeyValueLine(stringResource(R.string.apk_cert_issuer), cert.issuer)
            }
            if (cert.notBeforeMs > 0L && cert.notAfterMs > 0L) {
                val range = "${dateFmt.format(Date(cert.notBeforeMs))} ~ ${dateFmt.format(Date(cert.notAfterMs))}"
                KeyValueLine(stringResource(R.string.apk_cert_validity), range)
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

@Composable
private fun CopyableHashBlock(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.Md)
            .background(currentSurfaceColor(SurfaceLevel.PAGE))
            .clickable(onClick = onClick)
            .padding(AppSpace.space10),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.primary,
            )
            Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(13.dp))
        }
        Text(
            text = value,
            style = AppText.CAPTION2.style(fontFamily = FontFamily.Monospace),
            color = scheme.onSurface,
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Tab 3: Components (Activities / Services / Receivers / Providers)
// ═══════════════════════════════════════════════════════════════════════════════

@Composable
private fun ApkComponentsTab(
    components: List<ApkComponentInfo>,
    sideMargin: androidx.compose.ui.unit.Dp,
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
        components.filter { c ->
            c.kind == selectedKind && (q.isEmpty() || c.name.contains(q, ignoreCase = true) || c.simpleName.contains(q, ignoreCase = true))
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = sideMargin,
            end = sideMargin,
            top = AppSpace.space8,
            bottom = AppSpace.space28,
        ),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        item(key = "comp_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                ) {
                    ApkComponentKind.entries.forEach { kind ->
                        val label = when (kind) {
                            ApkComponentKind.ACTIVITY -> stringResource(R.string.apk_comp_activity)
                            ApkComponentKind.SERVICE -> stringResource(R.string.apk_comp_service)
                            ApkComponentKind.RECEIVER -> stringResource(R.string.apk_comp_receiver)
                            ApkComponentKind.PROVIDER -> stringResource(R.string.apk_comp_provider)
                        }
                        AnalyzerTabPill(
                            label = "$label (${counts[kind] ?: 0})",
                            selected = selectedKind == kind,
                            onClick = { selectedKind = kind },
                        )
                    }
                }
                AnalyzerSearchInput(
                    query = query,
                    placeholder = stringResource(R.string.apk_comp_search_hint),
                    onQueryChange = { query = it },
                )
            }
        }

        if (filtered.isEmpty()) {
            item(key = "comp_empty") {
                DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                    Text(
                        text = stringResource(R.string.apk_comp_empty),
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(filtered, key = { "${it.kind.name}_${it.name}" }) { comp ->
                DashboardCard(
                    padding = PaddingValues(AppSpace.space12),
                    onClick = { onCopyText(comp.kind.name, comp.name) },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = comp.simpleName,
                                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = FontFamily.Monospace),
                                color = scheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (comp.exported) {
                                    SmallTagPill(
                                        text = stringResource(R.string.apk_comp_exported),
                                        tint = if (comp.permission == null) AppTheme.status.warning else scheme.primary,
                                    )
                                }
                                if (!comp.enabled) {
                                    SmallTagPill(
                                        text = stringResource(R.string.apk_comp_disabled),
                                        tint = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        val extras = buildList {
                            comp.processName?.let { add("process: $it") }
                            comp.permission?.let { add("perm: ${it.substringAfterLast('.')}") }
                        }
                        if (extras.isNotEmpty()) {
                            Text(
                                text = extras.joinToString(" · "),
                                style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Tab 4: Permissions (Risk Classification + Localized Descriptions)
// ═══════════════════════════════════════════════════════════════════════════════

@Composable
private fun ApkPermissionsTab(
    permissions: List<ApkPermissionInfo>,
    sideMargin: androidx.compose.ui.unit.Dp,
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
        permissions.filter { p ->
            (selectedRisk == null || p.risk == selectedRisk) &&
                (q.isEmpty() || p.name.contains(q, ignoreCase = true) || p.shortName.contains(q, ignoreCase = true))
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = sideMargin,
            end = sideMargin,
            top = AppSpace.space8,
            bottom = AppSpace.space28,
        ),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        item(key = "perm_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                ) {
                    AnalyzerTabPill(
                        label = "${stringResource(R.string.apk_perm_all)} (${permissions.size})",
                        selected = selectedRisk == null,
                        onClick = { selectedRisk = null },
                    )
                    ApkPermissionRisk.entries.forEach { risk ->
                        val count = riskCounts[risk] ?: 0
                        if (count > 0) {
                            AnalyzerTabPill(
                                label = "${permissionRiskLabel(risk)} ($count)",
                                selected = selectedRisk == risk,
                                onClick = { selectedRisk = risk },
                            )
                        }
                    }
                }
                AnalyzerSearchInput(
                    query = query,
                    placeholder = stringResource(R.string.apk_perm_search_hint),
                    onQueryChange = { query = it },
                )
            }
        }

        if (filtered.isEmpty()) {
            item(key = "perm_empty") {
                DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                    Text(
                        text = stringResource(R.string.apk_perm_empty),
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(filtered, key = { it.name }) { perm ->
                val riskTint = when (perm.risk) {
                    ApkPermissionRisk.DANGEROUS -> AppTheme.status.destructive
                    ApkPermissionRisk.SPECIAL -> AppTheme.status.warning
                    ApkPermissionRisk.NORMAL -> AppAccents.blue
                    ApkPermissionRisk.CUSTOM -> scheme.onSurfaceVariant
                }
                val descRes = permissionDescriptionRes(perm.descriptionKey)
                DashboardCard(
                    padding = PaddingValues(AppSpace.space12),
                    onClick = { onCopyText("Permission", perm.name) },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                            ) {
                                Icon(
                                    imageVector = when (perm.risk) {
                                        ApkPermissionRisk.DANGEROUS, ApkPermissionRisk.SPECIAL -> Icons.Rounded.Security
                                        else -> Icons.Rounded.Shield
                                    },
                                    contentDescription = null,
                                    tint = riskTint,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = if (descRes != null) stringResource(descRes) else perm.name,
                                    style = if (descRes != null) {
                                        AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily)
                                    } else {
                                        AppText.CAPTION1.style(emphasized = true, fontFamily = FontFamily.Monospace)
                                    },
                                    color = scheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(AppSpace.space6))
                            SmallTagPill(text = permissionRiskLabel(perm.risk), tint = riskTint)
                        }
                        if (descRes != null) {
                            Text(
                                text = perm.name,
                                style = AppText.CAPTION2.style(fontFamily = FontFamily.Monospace),
                                color = scheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Tab 5: Native Libraries (.so) & Detected Jetpack / SDK Versions
// ═══════════════════════════════════════════════════════════════════════════════

@Composable
private fun ApkLibsTab(
    report: ApkAnalysisReport,
    sideMargin: androidx.compose.ui.unit.Dp,
    onCopyText: (String, String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    var selectedAbi by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }

    val filteredLibs = remember(report.archive.nativeLibs, selectedAbi, query) {
        val q = query.trim()
        report.archive.nativeLibs.filter { lib ->
            (selectedAbi == null || lib.abi == selectedAbi) &&
                (q.isEmpty() ||
                    lib.name.contains(q, ignoreCase = true) ||
                    lib.knownLabel?.contains(q, ignoreCase = true) == true ||
                    lib.knownCategory?.contains(q, ignoreCase = true) == true)
        }
    }
    val filteredVersions = remember(report.archive.libraryVersions, query) {
        val q = query.trim()
        if (q.isEmpty()) report.archive.libraryVersions
        else report.archive.libraryVersions.filter {
            it.artifact.contains(q, ignoreCase = true) || it.version.contains(q, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = sideMargin,
            end = sideMargin,
            top = AppSpace.space8,
            bottom = AppSpace.space28,
        ),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        item(key = "libs_filters") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                if (report.archive.abis.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    ) {
                        AnalyzerTabPill(
                            label = stringResource(R.string.apk_perm_all),
                            selected = selectedAbi == null,
                            onClick = { selectedAbi = null },
                        )
                        report.archive.abis.forEach { abi ->
                            AnalyzerTabPill(
                                label = abi,
                                selected = selectedAbi == abi,
                                onClick = { selectedAbi = abi },
                            )
                        }
                    }
                }
                AnalyzerSearchInput(
                    query = query,
                    placeholder = stringResource(R.string.apk_libs_search_hint),
                    onQueryChange = { query = it },
                )
            }
        }

        val showPerCardAbi = selectedAbi == null && report.archive.abis.size > 1
        val singleAbiSuffix = when {
            selectedAbi != null -> " · $selectedAbi"
            report.archive.abis.size == 1 -> " · ${report.archive.abis.first()}"
            else -> ""
        }

        item(key = "libs_native_header") {
            Text(
                text = stringResource(R.string.apk_libs_native_section, filteredLibs.size) + singleAbiSuffix,
                style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                modifier = Modifier.padding(top = AppSpace.space4, start = AppSpace.space4),
            )
        }

        if (filteredLibs.isEmpty()) {
            item(key = "libs_empty") {
                DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                    Text(
                        text = stringResource(R.string.apk_libs_empty),
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(filteredLibs.distinctBy { it.path }, key = { it.path }) { lib ->
                NativeLibCard(
                    lib = lib,
                    showAbiPill = showPerCardAbi,
                    onClick = { onCopyText("Native Lib", lib.path) },
                )
            }
        }

        if (filteredVersions.isNotEmpty()) {
            item(key = "libs_versions_header") {
                Text(
                    text = stringResource(R.string.apk_libs_versions_section, filteredVersions.size),
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    modifier = Modifier.padding(top = AppSpace.space8, start = AppSpace.space4),
                )
            }
            items(filteredVersions.distinctBy { it.artifact to it.version }, key = { "${it.artifact.length}:${it.artifact}${it.version}" }) { ver ->
                DashboardCard(
                    padding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space10),
                    onClick = { onCopyText("Library", "${ver.artifact}:${ver.version}") },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = ver.artifact,
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = FontFamily.Monospace),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(AppSpace.space8))
                        SmallTagPill(text = ver.version, tint = scheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun NativeLibCard(
    lib: ApkNativeLibInfo,
    showAbiPill: Boolean,
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    DashboardCard(
        padding = PaddingValues(AppSpace.space12),
        onClick = onClick,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                ) {
                    Icon(Icons.Rounded.Memory, contentDescription = null, tint = AppAccents.purple, modifier = Modifier.size(16.dp))
                    Text(
                        text = lib.name,
                        style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (showAbiPill) {
                    Spacer(Modifier.width(AppSpace.space6))
                    SmallTagPill(text = lib.abi, tint = AppAccents.indigo)
                }
            }
            if (lib.knownLabel != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SmallTagPill(text = lib.knownLabel, tint = scheme.primary)
                    lib.knownCategory?.let { cat ->
                        Text(
                            text = cat,
                            style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Text(
                text = "${FileFormatters.formatBytes(lib.compressedBytes)} / ${FileFormatters.formatBytes(lib.uncompressedBytes)}",
                style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Shared Helper Composables
// ═══════════════════════════════════════════════════════════════════════════════

@Composable
private fun KeyValueLine(label: String, value: String) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(AppSpace.space12))
        Text(
            text = value,
            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
private fun SmallTagPill(
    text: String,
    tint: Color,
) {
    Box(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AnalyzerSearchInput(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(placeholder) },
        singleLine = true,
        shape = AppShapes.Full,
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_clear))
                }
            }
        } else null,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = currentSurfaceColor(SurfaceLevel.CARD),
            unfocusedContainerColor = currentSurfaceColor(SurfaceLevel.CARD),
            focusedBorderColor = scheme.primary,
            unfocusedBorderColor = scheme.outlineVariant.copy(alpha = 0.6f),
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun permissionRiskLabel(risk: ApkPermissionRisk): String = when (risk) {
    ApkPermissionRisk.DANGEROUS -> stringResource(R.string.apk_perm_dangerous)
    ApkPermissionRisk.SPECIAL -> stringResource(R.string.apk_perm_special)
    ApkPermissionRisk.NORMAL -> stringResource(R.string.apk_perm_normal)
    ApkPermissionRisk.CUSTOM -> stringResource(R.string.apk_perm_custom)
}

internal fun permissionDescriptionRes(key: String?): Int? = when (key) {
    "camera" -> R.string.apk_perm_desc_camera
    "microphone" -> R.string.apk_perm_desc_microphone
    "fine_location" -> R.string.apk_perm_desc_fine_location
    "coarse_location" -> R.string.apk_perm_desc_coarse_location
    "bg_location" -> R.string.apk_perm_desc_bg_location
    "read_storage" -> R.string.apk_perm_desc_read_storage
    "write_storage" -> R.string.apk_perm_desc_write_storage
    "read_images" -> R.string.apk_perm_desc_read_images
    "read_video" -> R.string.apk_perm_desc_read_video
    "read_audio" -> R.string.apk_perm_desc_read_audio
    "read_contacts" -> R.string.apk_perm_desc_read_contacts
    "write_contacts" -> R.string.apk_perm_desc_write_contacts
    "accounts" -> R.string.apk_perm_desc_accounts
    "call_log" -> R.string.apk_perm_desc_call_log
    "call_phone" -> R.string.apk_perm_desc_call_phone
    "phone_state" -> R.string.apk_perm_desc_phone_state
    "sms" -> R.string.apk_perm_desc_sms
    "calendar" -> R.string.apk_perm_desc_calendar
    "sensors" -> R.string.apk_perm_desc_sensors
    "activity" -> R.string.apk_perm_desc_activity
    "notifications" -> R.string.apk_perm_desc_notifications
    "bluetooth" -> R.string.apk_perm_desc_bluetooth
    "nearby_wifi" -> R.string.apk_perm_desc_nearby_wifi
    "all_files" -> R.string.apk_perm_desc_all_files
    "install_packages" -> R.string.apk_perm_desc_install_packages
    "overlay" -> R.string.apk_perm_desc_overlay
    "write_settings" -> R.string.apk_perm_desc_write_settings
    "usage_stats" -> R.string.apk_perm_desc_usage_stats
    "query_packages" -> R.string.apk_perm_desc_query_packages
    "battery_opt" -> R.string.apk_perm_desc_battery_opt
    "exact_alarm" -> R.string.apk_perm_desc_exact_alarm
    "accessibility" -> R.string.apk_perm_desc_accessibility
    "device_admin" -> R.string.apk_perm_desc_device_admin
    "vpn" -> R.string.apk_perm_desc_vpn
    "notification_listener" -> R.string.apk_perm_desc_notification_listener
    "internet" -> R.string.apk_perm_desc_internet
    "network_state" -> R.string.apk_perm_desc_network_state
    "wifi_state" -> R.string.apk_perm_desc_wifi_state
    "foreground_service" -> R.string.apk_perm_desc_foreground_service
    "wake_lock" -> R.string.apk_perm_desc_wake_lock
    "boot_completed" -> R.string.apk_perm_desc_boot_completed
    "vibrate" -> R.string.apk_perm_desc_vibrate
    "nfc" -> R.string.apk_perm_desc_nfc
    "biometric" -> R.string.apk_perm_desc_biometric
    else -> null
}
