package com.origami.files.ui.screens.preview

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LockReset
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.apk.ApkBatchReplacePreview
import com.origami.files.data.apk.ApkKeystoreManager
import com.origami.files.data.apk.ApkOptimizeOptions
import com.origami.files.data.apk.ApkResObfuscateOptions
import com.origami.files.data.apk.ApkResShrinkOptions
import com.origami.files.data.apk.ApkResourceProfile
import com.origami.files.data.apk.ApkResourceToolsEngine
import com.origami.files.data.apk.ApkSignOptions
import com.origami.files.data.apk.ApkSigningAndOptimizeEngine
import com.origami.files.data.apk.ApkSigningProfile
import com.origami.files.data.apk.ApkStringEntry
import com.origami.files.data.apk.ApkStringTableSnapshot
import com.origami.files.data.apk.ApkToolOutcome
import com.origami.files.data.apk.ApkXmlBatchReplaceOptions
import com.origami.files.data.apk.ApkXmlEditorEngine
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private enum class ApkToolkitTool {
    HUB,
    SIGN,
    OPTIMIZE,
    DEDUP,
    RES_SHRINK,
    RES_OBFUSCATE,
    RES_DEOBFUSCATE,
    XML_TRANSLATE,
    XML_BATCH_REPLACE,
}

@Composable
fun ApkToolkitScreen(
    item: FileItem,
    keystoreManager: ApkKeystoreManager,
    prepareLocalApk: suspend () -> Result<Pair<FileItem, File>>,
    onInstallOutput: (File) -> Unit,
    onAnalyzeOutput: (File) -> Unit,
    onLocateOutput: (File) -> Unit,
    onOutputCreated: (File) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val spacing = AppTheme.spacing
    val sideMargin = if (spacing.viewMode.isDesktop) AppSpace.space20 else spacing.mobileSideMargin
    val scope = rememberCoroutineScope()

    var loading by remember(item.path) { mutableStateOf(true) }
    var resolvedItem by remember(item.path) { mutableStateOf(item) }
    var outputDir by remember(item.path) { mutableStateOf<File?>(null) }
    var profile by remember(item.path) { mutableStateOf<ApkResourceProfile?>(null) }
    var loadError by remember(item.path) { mutableStateOf<String?>(null) }

    var activeTool by remember(item.path) { mutableStateOf(ApkToolkitTool.HUB) }
    var signingProfiles by remember { mutableStateOf<List<ApkSigningProfile>>(emptyList()) }
    var selectedProfileId by remember { mutableStateOf(ApkKeystoreManager.BUILTIN_DEBUG_ID) }
    var showKeystoreSheet by remember { mutableStateOf(false) }

    var running by remember { mutableStateOf(false) }
    var actionError by remember(item.path) { mutableStateOf<String?>(null) }
    var lastOutcome by remember(item.path) { mutableStateOf<Pair<ApkToolkitTool, ApkToolOutcome>?>(null) }

    LaunchedEffect(item.path) {
        loading = true
        loadError = null
        signingProfiles = runCatching { keystoreManager.listProfiles() }.getOrElse {
            loadError = it.message ?: "Cannot load signing keys"
            loading = false
            return@LaunchedEffect
        }
        prepareLocalApk()
            .onSuccess { (prepared, targetDir) ->
                resolvedItem = prepared
                outputDir = targetDir
                ApkResourceToolsEngine.inspectResourceProfile(File(prepared.path))
                    .onSuccess { profile = it }
                    .onFailure { loadError = it.message ?: "Failed to inspect APK" }
                loading = false
            }
            .onFailure { err ->
                loadError = err.message ?: "Failed to prepare APK"
                loading = false
            }
    }

    BackHandler(enabled = activeTool != ApkToolkitTool.HUB || running) {
        if (!running) {
            activeTool = ApkToolkitTool.HUB
            actionError = null
        }
    }

    val selectedProfile = signingProfiles.firstOrNull { it.id == selectedProfileId }

    fun executeTool(
        tool: ApkToolkitTool,
        suffix: String,
        block: suspend (inputApk: File, outApk: File, key: com.origami.files.data.apk.LoadedSigningKey) -> Result<ApkToolOutcome>,
    ) {
        if (running) return
        val dir = outputDir ?: return
        val inputApk = File(resolvedItem.path)
        running = true
        scope.launch {
            try {
                actionError = null
                lastOutcome = null
                val keyRes = keystoreManager.loadSigningKey(selectedProfileId)
                val signingKey = keyRes.getOrElse { err ->
                    actionError = err.message ?: "Failed to load signing key"
                    return@launch
                }
                val outApk = ApkSigningAndOptimizeEngine.buildOutputFile(dir, item.name, suffix)
                block(inputApk, outApk, signingKey)
                    .onSuccess { outcome ->
                        lastOutcome = tool to outcome
                        onOutputCreated(outcome.outputFile)
                    }
                    .onFailure { err ->
                        actionError = err.message ?: "Operation failed"
                    }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.message
            } finally {
                running = false
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE))
            .navigationBarsPadding(),
    ) {
        // Concise Top Bar (single title, never duplicated below)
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
                onClick = {
                    if (!running) {
                        if (activeTool != ApkToolkitTool.HUB) {
                            activeTool = ApkToolkitTool.HUB
                            actionError = null
                        } else {
                            onClose()
                        }
                    }
                },
            )
            Text(
                text = when (activeTool) {
                    ApkToolkitTool.HUB -> stringResource(R.string.apk_toolkit_title)
                    ApkToolkitTool.SIGN -> stringResource(R.string.apk_tool_sign)
                    ApkToolkitTool.OPTIMIZE -> stringResource(R.string.apk_tool_optimize)
                    ApkToolkitTool.DEDUP -> stringResource(R.string.apk_tool_dedup)
                    ApkToolkitTool.RES_SHRINK -> stringResource(R.string.apk_tool_res_shrink)
                    ApkToolkitTool.RES_OBFUSCATE -> stringResource(R.string.apk_tool_res_obf)
                    ApkToolkitTool.RES_DEOBFUSCATE -> stringResource(R.string.apk_tool_res_deobf)
                    ApkToolkitTool.XML_TRANSLATE -> stringResource(R.string.apk_tool_xml_translate)
                    ApkToolkitTool.XML_BATCH_REPLACE -> stringResource(R.string.apk_tool_xml_replace)
                },
                style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        val currentProfile = profile
        when {
            loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                    ) {
                        LoadingIndicator(modifier = Modifier.size(38.dp))
                        Text(
                            text = stringResource(R.string.apk_toolkit_loading),
                            style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            loadError != null || currentProfile == null -> {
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
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AppTheme.status.warning, modifier = Modifier.size(36.dp))
                            Text(
                                text = loadError ?: stringResource(R.string.common_unknown_error),
                                style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                            )
                        }
                    }
                }
            }
            else -> {
                Box(modifier = Modifier.weight(1f)) {
                    when (activeTool) {
                        ApkToolkitTool.HUB -> ToolkitHubContent(
                            item = resolvedItem,
                            displayFileName = item.name,
                            profile = currentProfile,
                            selectedProfile = selectedProfile,
                            sideMargin = sideMargin,
                            lastOutcome = lastOutcome,
                            onManageKeys = { showKeystoreSheet = true },
                            onSelectTool = { tool ->
                                actionError = null
                                lastOutcome = null
                                activeTool = tool
                            },
                            onInstallOutput = onInstallOutput,
                            onAnalyzeOutput = onAnalyzeOutput,
                            onLocateOutput = onLocateOutput,
                        )
                        ApkToolkitTool.SIGN -> SignToolPanel(
                            selectedProfile = selectedProfile,
                            sideMargin = sideMargin,
                            running = running,
                            error = actionError,
                            outcome = lastOutcome?.takeIf { it.first == ApkToolkitTool.SIGN }?.second,
                            onManageKeys = { showKeystoreSheet = true },
                            onExecute = { opts ->
                                executeTool(ApkToolkitTool.SIGN, "signed") { inp, out, key ->
                                    ApkSigningAndOptimizeEngine.signApk(inp, out, key, opts)
                                }
                            },
                            onInstallOutput = onInstallOutput,
                            onAnalyzeOutput = onAnalyzeOutput,
                            onLocateOutput = onLocateOutput,
                        )
                        ApkToolkitTool.OPTIMIZE -> OptimizeToolPanel(
                            profile = currentProfile,
                            selectedProfile = selectedProfile,
                            sideMargin = sideMargin,
                            running = running,
                            error = actionError,
                            outcome = lastOutcome?.takeIf { it.first == ApkToolkitTool.OPTIMIZE }?.second,
                            onManageKeys = { showKeystoreSheet = true },
                            onExecute = { opts ->
                                executeTool(ApkToolkitTool.OPTIMIZE, "optimized") { inp, out, key ->
                                    ApkSigningAndOptimizeEngine.optimizeApk(inp, out, key, opts)
                                }
                            },
                            onInstallOutput = onInstallOutput,
                            onAnalyzeOutput = onAnalyzeOutput,
                            onLocateOutput = onLocateOutput,
                        )
                        ApkToolkitTool.DEDUP -> DedupToolPanel(
                            profile = currentProfile,
                            selectedProfile = selectedProfile,
                            sideMargin = sideMargin,
                            running = running,
                            error = actionError,
                            outcome = lastOutcome?.takeIf { it.first == ApkToolkitTool.DEDUP }?.second,
                            onManageKeys = { showKeystoreSheet = true },
                            onExecute = {
                                executeTool(ApkToolkitTool.DEDUP, "dedup") { inp, out, key ->
                                    ApkResourceToolsEngine.deduplicateResources(inp, out, key)
                                }
                            },
                            onInstallOutput = onInstallOutput,
                            onAnalyzeOutput = onAnalyzeOutput,
                            onLocateOutput = onLocateOutput,
                        )
                        ApkToolkitTool.RES_SHRINK -> ResShrinkToolPanel(
                            profile = currentProfile,
                            selectedProfile = selectedProfile,
                            sideMargin = sideMargin,
                            running = running,
                            error = actionError,
                            outcome = lastOutcome?.takeIf { it.first == ApkToolkitTool.RES_SHRINK }?.second,
                            onManageKeys = { showKeystoreSheet = true },
                            onExecute = { opts ->
                                executeTool(ApkToolkitTool.RES_SHRINK, "shrunk") { inp, out, key ->
                                    ApkResourceToolsEngine.shrinkResources(inp, out, key, opts)
                                }
                            },
                            onInstallOutput = onInstallOutput,
                            onAnalyzeOutput = onAnalyzeOutput,
                            onLocateOutput = onLocateOutput,
                        )
                        ApkToolkitTool.RES_OBFUSCATE -> ResObfuscateToolPanel(
                            profile = currentProfile,
                            selectedProfile = selectedProfile,
                            sideMargin = sideMargin,
                            running = running,
                            error = actionError,
                            outcome = lastOutcome?.takeIf { it.first == ApkToolkitTool.RES_OBFUSCATE }?.second,
                            onManageKeys = { showKeystoreSheet = true },
                            onExecute = { opts ->
                                executeTool(ApkToolkitTool.RES_OBFUSCATE, "resobf") { inp, out, key ->
                                    ApkResourceToolsEngine.obfuscateResources(inp, out, key, opts)
                                }
                            },
                            onInstallOutput = onInstallOutput,
                            onAnalyzeOutput = onAnalyzeOutput,
                            onLocateOutput = onLocateOutput,
                        )
                        ApkToolkitTool.RES_DEOBFUSCATE -> ResDeobfuscateToolPanel(
                            profile = currentProfile,
                            selectedProfile = selectedProfile,
                            sideMargin = sideMargin,
                            running = running,
                            error = actionError,
                            outcome = lastOutcome?.takeIf { it.first == ApkToolkitTool.RES_DEOBFUSCATE }?.second,
                            onManageKeys = { showKeystoreSheet = true },
                            onExecute = {
                                executeTool(ApkToolkitTool.RES_DEOBFUSCATE, "resdeobf") { inp, out, key ->
                                    ApkResourceToolsEngine.deobfuscateResources(inp, out, key)
                                }
                            },
                            onInstallOutput = onInstallOutput,
                            onAnalyzeOutput = onAnalyzeOutput,
                            onLocateOutput = onLocateOutput,
                        )
                        ApkToolkitTool.XML_TRANSLATE -> XmlTranslateToolPanel(
                            apkFile = File(resolvedItem.path),
                            hasTableBlock = currentProfile.hasTableBlock,
                            selectedProfile = selectedProfile,
                            sideMargin = sideMargin,
                            running = running,
                            error = actionError,
                            outcome = lastOutcome?.takeIf { it.first == ApkToolkitTool.XML_TRANSLATE }?.second,
                            onManageKeys = { showKeystoreSheet = true },
                            onSave = { edits ->
                                executeTool(ApkToolkitTool.XML_TRANSLATE, "translated") { inp, out, key ->
                                    ApkXmlEditorEngine.applyTranslations(inp, out, key, edits)
                                }
                            },
                            onInstallOutput = onInstallOutput,
                            onAnalyzeOutput = onAnalyzeOutput,
                            onLocateOutput = onLocateOutput,
                        )
                        ApkToolkitTool.XML_BATCH_REPLACE -> XmlBatchReplaceToolPanel(
                            apkFile = File(resolvedItem.path),
                            selectedProfile = selectedProfile,
                            sideMargin = sideMargin,
                            running = running,
                            error = actionError,
                            outcome = lastOutcome?.takeIf { it.first == ApkToolkitTool.XML_BATCH_REPLACE }?.second,
                            onManageKeys = { showKeystoreSheet = true },
                            onExecute = { opts ->
                                executeTool(ApkToolkitTool.XML_BATCH_REPLACE, "xmlmod") { inp, out, key ->
                                    ApkXmlEditorEngine.applyBatchReplace(inp, out, key, opts)
                                }
                            },
                            onInstallOutput = onInstallOutput,
                            onAnalyzeOutput = onAnalyzeOutput,
                            onLocateOutput = onLocateOutput,
                        )
                    }

                    // Non-blocking translucent progress veil while executing
                    if (running) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(currentSurfaceColor(SurfaceLevel.PAGE).copy(alpha = 0.78f))
                                .clickable {},
                            contentAlignment = Alignment.Center,
                        ) {
                            DashboardCard(padding = PaddingValues(AppSpace.space20)) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                                ) {
                                    LoadingIndicator(modifier = Modifier.size(36.dp))
                                    Text(
                                        text = stringResource(R.string.apk_toolkit_processing),
                                        style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                        color = scheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showKeystoreSheet) {
        ApkKeystoreSheet(
            keystoreManager = keystoreManager,
            profiles = signingProfiles,
            selectedProfileId = selectedProfileId,
            onSelectProfile = {
                selectedProfileId = it
                showKeystoreSheet = false
            },
            onProfilesChanged = { updated, newSelected ->
                signingProfiles = updated
                if (newSelected != null) selectedProfileId = newSelected
            },
            onDismiss = { showKeystoreSheet = false },
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Hub View
// ═══════════════════════════════════════════════════════════════════════════════

@Composable
private fun ToolkitHubContent(
    item: FileItem,
    displayFileName: String,
    profile: ApkResourceProfile,
    selectedProfile: ApkSigningProfile?,
    sideMargin: androidx.compose.ui.unit.Dp,
    lastOutcome: Pair<ApkToolkitTool, ApkToolOutcome>?,
    onManageKeys: () -> Unit,
    onSelectTool: (ApkToolkitTool) -> Unit,
    onInstallOutput: (File) -> Unit,
    onAnalyzeOutput: (File) -> Unit,
    onLocateOutput: (File) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = sideMargin,
            end = sideMargin,
            top = AppSpace.space4,
            bottom = AppSpace.space28,
        ),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        // Target APK Compact Strip (shown once, zero repetition)
        item(key = "tk_target") {
            DashboardCard(padding = PaddingValues(AppSpace.space14)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                ) {
                    FileThumbnail(item = item, size = 48.dp, shape = AppShapes.Md)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = displayFileName,
                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val metaSummary = buildString {
                            append(FileFormatters.formatBytes(File(item.path).length()))
                            if (profile.hasTableBlock) {
                                append(" · ")
                                append(
                                    stringResource(
                                        R.string.apk_toolkit_profile_meta,
                                        profile.totalResFiles,
                                        profile.languages.size,
                                        profile.defaultStringCount,
                                    ),
                                )
                            }
                        }
                        Text(
                            text = metaSummary,
                            style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Signing Key Selector Bar
        item(key = "tk_signing_bar") {
            SigningKeyStrip(profile = selectedProfile, onManage = onManageKeys)
        }

        // Latest Outcome Card (if returning to Hub after running a tool)
        lastOutcome?.let { (tool, outcome) ->
            item(key = "tk_last_outcome") {
                ToolkitResultCard(
                    tool = tool,
                    outcome = outcome,
                    onInstall = { onInstallOutput(outcome.outputFile) },
                    onAnalyze = { onAnalyzeOutput(outcome.outputFile) },
                    onLocate = { onLocateOutput(outcome.outputFile) },
                )
            }
        }

        // Group 1: Signing & Optimization
        item(key = "tk_g1") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                Text(
                    text = stringResource(R.string.apk_toolkit_group_sign_opt),
                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = AppSpace.space4),
                )
                GroupedListSection(horizontalMargin = 0.dp) {
                    PrismListRow(
                        title = stringResource(R.string.apk_tool_sign),
                        subtitle = stringResource(R.string.apk_tool_sign_desc),
                        leadingIcon = Icons.Rounded.VerifiedUser,
                        leadingPlateColor = scheme.primary,
                        showChevron = true,
                        onClick = { onSelectTool(ApkToolkitTool.SIGN) },
                    )
                    ListRowDivider()
                    PrismListRow(
                        title = stringResource(R.string.apk_tool_optimize),
                        subtitle = stringResource(R.string.apk_tool_optimize_desc),
                        leadingIcon = Icons.Rounded.Speed,
                        leadingPlateColor = AppAccents.teal,
                        showChevron = true,
                        onClick = { onSelectTool(ApkToolkitTool.OPTIMIZE) },
                    )
                    ListRowDivider()
                    PrismListRow(
                        title = stringResource(R.string.apk_tool_dedup),
                        subtitle = stringResource(R.string.apk_tool_dedup_desc),
                        leadingIcon = Icons.Rounded.ContentCopy,
                        leadingPlateColor = AppAccents.blue,
                        value = if (profile.duplicateFileCount > 0) "${profile.duplicateFileCount}" else null,
                        showChevron = true,
                        onClick = { onSelectTool(ApkToolkitTool.DEDUP) },
                    )
                }
            }
        }

        // Group 2: Resource Tools
        item(key = "tk_g2") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                Text(
                    text = stringResource(R.string.apk_toolkit_group_res),
                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = AppSpace.space4),
                )
                GroupedListSection(horizontalMargin = 0.dp) {
                    PrismListRow(
                        title = stringResource(R.string.apk_tool_res_shrink),
                        subtitle = stringResource(R.string.apk_tool_res_shrink_desc),
                        leadingIcon = Icons.Rounded.Compress,
                        leadingPlateColor = AppAccents.orange,
                        showChevron = true,
                        onClick = { onSelectTool(ApkToolkitTool.RES_SHRINK) },
                    )
                    ListRowDivider()
                    PrismListRow(
                        title = stringResource(R.string.apk_tool_res_obf),
                        subtitle = stringResource(R.string.apk_tool_res_obf_desc),
                        leadingIcon = Icons.Rounded.Shield,
                        leadingPlateColor = AppAccents.purple,
                        showChevron = true,
                        onClick = { onSelectTool(ApkToolkitTool.RES_OBFUSCATE) },
                    )
                    ListRowDivider()
                    PrismListRow(
                        title = stringResource(R.string.apk_tool_res_deobf),
                        subtitle = stringResource(R.string.apk_tool_res_deobf_desc),
                        leadingIcon = Icons.Rounded.LockReset,
                        leadingPlateColor = AppAccents.indigo,
                        value = if (profile.obfuscatedResCount > 0) "${profile.obfuscatedResCount}" else null,
                        showChevron = true,
                        onClick = { onSelectTool(ApkToolkitTool.RES_DEOBFUSCATE) },
                    )
                }
            }
        }

        // Group 3: XML Editing
        item(key = "tk_g3") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                Text(
                    text = stringResource(R.string.apk_toolkit_group_xml),
                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = AppSpace.space4),
                )
                GroupedListSection(horizontalMargin = 0.dp) {
                    PrismListRow(
                        title = stringResource(R.string.apk_tool_xml_translate),
                        subtitle = stringResource(R.string.apk_tool_xml_translate_desc),
                        leadingIcon = Icons.Rounded.Translate,
                        leadingPlateColor = AppAccents.green,
                        showChevron = true,
                        onClick = { onSelectTool(ApkToolkitTool.XML_TRANSLATE) },
                    )
                    ListRowDivider()
                    PrismListRow(
                        title = stringResource(R.string.apk_tool_xml_replace),
                        subtitle = stringResource(R.string.apk_tool_xml_replace_desc),
                        leadingIcon = Icons.Rounded.FindReplace,
                        leadingPlateColor = AppAccents.orange,
                        showChevron = true,
                        onClick = { onSelectTool(ApkToolkitTool.XML_BATCH_REPLACE) },
                    )
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Tool 1: APK Signing
// ═══════════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignToolPanel(
    selectedProfile: ApkSigningProfile?,
    sideMargin: androidx.compose.ui.unit.Dp,
    running: Boolean,
    error: String?,
    outcome: ApkToolOutcome?,
    onManageKeys: () -> Unit,
    onExecute: (ApkSignOptions) -> Unit,
    onInstallOutput: (File) -> Unit,
    onAnalyzeOutput: (File) -> Unit,
    onLocateOutput: (File) -> Unit,
) {
    var v1 by remember { mutableStateOf(true) }
    var v2 by remember { mutableStateOf(true) }
    var v3 by remember { mutableStateOf(true) }
    var pageAlign by remember { mutableIntStateOf(16384) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = sideMargin, vertical = AppSpace.space8),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        item { SigningKeyStrip(profile = selectedProfile, onManage = onManageKeys) }
        item {
            DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                    Text(
                        text = stringResource(R.string.apk_toolkit_schemes_label),
                        style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = AppTheme.colorScheme.onSurface,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        ToggleChipPill("v1 (JAR)", v1) { v1 = !v1 }
                        ToggleChipPill("v2", v2) { v2 = !v2 }
                        ToggleChipPill("v3", v3) { v3 = !v3 }
                    }
                    Text(
                        text = stringResource(R.string.apk_toolkit_align_label),
                        style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = AppTheme.colorScheme.onSurface,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        ToggleChipPill(stringResource(R.string.apk_toolkit_align_4k), pageAlign == 4096) { pageAlign = 4096 }
                        ToggleChipPill(stringResource(R.string.apk_toolkit_align_16k), pageAlign == 16384) { pageAlign = 16384 }
                    }
                }
            }
        }
        error?.let { err -> item { ToolkitErrorBanner(err) } }
        outcome?.let { out ->
            item {
                ToolkitResultCard(
                    tool = ApkToolkitTool.SIGN,
                    outcome = out,
                    onInstall = { onInstallOutput(out.outputFile) },
                    onAnalyze = { onAnalyzeOutput(out.outputFile) },
                    onLocate = { onLocateOutput(out.outputFile) },
                )
            }
        }
        item {
            Button(
                enabled = !running && (v1 || v2 || v3),
                onClick = { onExecute(ApkSignOptions(v1, v2, v3, pageAlign)) },
                shape = AppShapes.Full,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppSpace.space52),
            ) {
                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(AppSpace.space6))
                Text(stringResource(R.string.apk_toolkit_run_sign))
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Tool 2: APK Optimization
// ═══════════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptimizeToolPanel(
    profile: ApkResourceProfile,
    selectedProfile: ApkSigningProfile?,
    sideMargin: androidx.compose.ui.unit.Dp,
    running: Boolean,
    error: String?,
    outcome: ApkToolOutcome?,
    onManageKeys: () -> Unit,
    onExecute: (ApkOptimizeOptions) -> Unit,
    onInstallOutput: (File) -> Unit,
    onAnalyzeOutput: (File) -> Unit,
    onLocateOutput: (File) -> Unit,
) {
    var selectedAbis by remember(profile.abis) { mutableStateOf(profile.abis.toSet()) }
    var recompress by remember { mutableStateOf(true) }
    var stripMeta by remember { mutableStateOf(true) }
    var pageAlign by remember { mutableIntStateOf(16384) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = sideMargin, vertical = AppSpace.space8),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        item { SigningKeyStrip(profile = selectedProfile, onManage = onManageKeys) }
        if (profile.abis.isNotEmpty()) {
            item {
                DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                        Text(
                            text = stringResource(R.string.apk_toolkit_keep_abis),
                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = AppTheme.colorScheme.onSurface,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        ) {
                            profile.abis.forEach { abi ->
                                val active = abi in selectedAbis
                                ToggleChipPill(abi, active) {
                                    selectedAbis = if (active && selectedAbis.size > 1) selectedAbis - abi else selectedAbis + abi
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                    ToggleSwitchRow(stringResource(R.string.apk_toolkit_recompress), recompress) { recompress = it }
                    ToggleSwitchRow(stringResource(R.string.apk_toolkit_strip_meta), stripMeta) { stripMeta = it }
                    Text(
                        text = stringResource(R.string.apk_toolkit_align_label),
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = AppTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        ToggleChipPill(stringResource(R.string.apk_toolkit_align_4k), pageAlign == 4096) { pageAlign = 4096 }
                        ToggleChipPill(stringResource(R.string.apk_toolkit_align_16k), pageAlign == 16384) { pageAlign = 16384 }
                    }
                }
            }
        }
        error?.let { err -> item { ToolkitErrorBanner(err) } }
        outcome?.let { out ->
            item {
                ToolkitResultCard(
                    tool = ApkToolkitTool.OPTIMIZE,
                    outcome = out,
                    onInstall = { onInstallOutput(out.outputFile) },
                    onAnalyze = { onAnalyzeOutput(out.outputFile) },
                    onLocate = { onLocateOutput(out.outputFile) },
                )
            }
        }
        item {
            Button(
                enabled = !running,
                onClick = {
                    val keep = if (selectedAbis.size == profile.abis.size) emptySet() else selectedAbis
                    onExecute(
                        ApkOptimizeOptions(
                            keepAbis = keep,
                            recompressEntries = recompress,
                            stripDebugMetadata = stripMeta,
                            pageAlignmentBytes = pageAlign,
                        ),
                    )
                },
                shape = AppShapes.Full,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppSpace.space52),
            ) {
                Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(AppSpace.space6))
                Text(stringResource(R.string.apk_toolkit_run_optimize))
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Tool 3: Data Deduplication Optimization
// ═══════════════════════════════════════════════════════════════════════════════

@Composable
private fun DedupToolPanel(
    profile: ApkResourceProfile,
    selectedProfile: ApkSigningProfile?,
    sideMargin: androidx.compose.ui.unit.Dp,
    running: Boolean,
    error: String?,
    outcome: ApkToolOutcome?,
    onManageKeys: () -> Unit,
    onExecute: () -> Unit,
    onInstallOutput: (File) -> Unit,
    onAnalyzeOutput: (File) -> Unit,
    onLocateOutput: (File) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = sideMargin, vertical = AppSpace.space8),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        item { SigningKeyStrip(profile = selectedProfile, onManage = onManageKeys) }
        item {
            DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                Text(
                    text = when {
                        !profile.hasTableBlock -> stringResource(R.string.apk_toolkit_no_arsc)
                        profile.duplicateFileCount > 0 -> stringResource(
                            R.string.apk_toolkit_dedup_summary,
                            profile.duplicateFileCount,
                            profile.duplicateGroupCount,
                            FileFormatters.formatBytes(profile.duplicateReclaimableBytes),
                        )
                        else -> stringResource(R.string.apk_toolkit_dedup_none)
                    },
                    style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                    color = AppTheme.colorScheme.onSurface,
                )
            }
        }
        error?.let { err -> item { ToolkitErrorBanner(err) } }
        outcome?.let { out ->
            item {
                ToolkitResultCard(
                    tool = ApkToolkitTool.DEDUP,
                    outcome = out,
                    onInstall = { onInstallOutput(out.outputFile) },
                    onAnalyze = { onAnalyzeOutput(out.outputFile) },
                    onLocate = { onLocateOutput(out.outputFile) },
                )
            }
        }
        item {
            Button(
                enabled = !running && profile.hasTableBlock && profile.duplicateFileCount > 0,
                onClick = onExecute,
                shape = AppShapes.Full,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppSpace.space52),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(AppSpace.space6))
                Text(stringResource(R.string.apk_toolkit_run_dedup))
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Tool 4: RES Resource Shrinking
// ═══════════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResShrinkToolPanel(
    profile: ApkResourceProfile,
    selectedProfile: ApkSigningProfile?,
    sideMargin: androidx.compose.ui.unit.Dp,
    running: Boolean,
    error: String?,
    outcome: ApkToolOutcome?,
    onManageKeys: () -> Unit,
    onExecute: (ApkResShrinkOptions) -> Unit,
    onInstallOutput: (File) -> Unit,
    onAnalyzeOutput: (File) -> Unit,
    onLocateOutput: (File) -> Unit,
) {
    var keepAllLangs by remember(profile.languages) { mutableStateOf(true) }
    var selectedLangs by remember(profile.languages) {
        mutableStateOf(
            profile.languages.map { it.code }.filter {
                it.startsWith("zh", ignoreCase = true) || it.startsWith("en", ignoreCase = true)
            }.toSet(),
        )
    }
    var keepAllDensities by remember(profile.densities) { mutableStateOf(true) }
    var selectedDensities by remember(profile.densities) {
        mutableStateOf(
            profile.densities.map { it.code }.filter { it in setOf("xhdpi", "xxhdpi", "xxxhdpi") }.toSet(),
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = sideMargin, vertical = AppSpace.space8),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        item { SigningKeyStrip(profile = selectedProfile, onManage = onManageKeys) }
        if (!profile.hasTableBlock) {
            item {
                DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                    Text(stringResource(R.string.apk_toolkit_no_arsc), color = AppTheme.colorScheme.onSurfaceVariant)
                }
            }
            return@LazyColumn
        }
        if (profile.languages.isNotEmpty()) {
            item {
                DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                        ToggleSwitchRow(
                            label = "${stringResource(R.string.apk_toolkit_shrink_langs)} (${stringResource(R.string.apk_toolkit_keep_all)})",
                            checked = keepAllLangs,
                            onCheckedChange = { keepAllLangs = it },
                        )
                        if (!keepAllLangs) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                            ) {
                                profile.languages.forEach { bucket ->
                                    val selected = bucket.code in selectedLangs
                                    ToggleChipPill("${bucket.code} (${bucket.entryCount})", selected) {
                                        selectedLangs = if (selected) selectedLangs - bucket.code else selectedLangs + bucket.code
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (profile.densities.isNotEmpty()) {
            item {
                DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                        ToggleSwitchRow(
                            label = "${stringResource(R.string.apk_toolkit_shrink_densities)} (${stringResource(R.string.apk_toolkit_keep_all)})",
                            checked = keepAllDensities,
                            onCheckedChange = { keepAllDensities = it },
                        )
                        if (!keepAllDensities) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                                verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                            ) {
                                profile.densities.forEach { bucket ->
                                    val selected = bucket.code in selectedDensities
                                    ToggleChipPill("${bucket.code} (${bucket.entryCount})", selected) {
                                        selectedDensities = if (selected) selectedDensities - bucket.code else selectedDensities + bucket.code
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            Text(
                text = stringResource(R.string.apk_toolkit_shrink_note),
                style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                color = AppTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = AppSpace.space4),
            )
        }
        error?.let { err -> item { ToolkitErrorBanner(err) } }
        outcome?.let { out ->
            item {
                ToolkitResultCard(
                    tool = ApkToolkitTool.RES_SHRINK,
                    outcome = out,
                    onInstall = { onInstallOutput(out.outputFile) },
                    onAnalyze = { onAnalyzeOutput(out.outputFile) },
                    onLocate = { onLocateOutput(out.outputFile) },
                )
            }
        }
        item {
            Button(
                enabled = !running && (!keepAllLangs || !keepAllDensities),
                onClick = {
                    onExecute(
                        ApkResShrinkOptions(
                            keepLanguages = if (keepAllLangs) null else selectedLangs,
                            keepDensities = if (keepAllDensities) null else selectedDensities,
                        ),
                    )
                },
                shape = AppShapes.Full,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppSpace.space52),
            ) {
                Icon(Icons.Rounded.Compress, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(AppSpace.space6))
                Text(stringResource(R.string.apk_toolkit_run_shrink))
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Tool 5 & 6: RES Resource Obfuscation & De-obfuscation
// ═══════════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResObfuscateToolPanel(
    profile: ApkResourceProfile,
    selectedProfile: ApkSigningProfile?,
    sideMargin: androidx.compose.ui.unit.Dp,
    running: Boolean,
    error: String?,
    outcome: ApkToolOutcome?,
    onManageKeys: () -> Unit,
    onExecute: (ApkResObfuscateOptions) -> Unit,
    onInstallOutput: (File) -> Unit,
    onAnalyzeOutput: (File) -> Unit,
    onLocateOutput: (File) -> Unit,
) {
    var rootDir by remember { mutableStateOf("r") }
    var keepTypes by remember { mutableStateOf(ApkResObfuscateOptions.DEFAULT_KEEP_TYPES) }
    var keepPrefixesText by remember {
        mutableStateOf(ApkResObfuscateOptions.DEFAULT_KEEP_PREFIXES.joinToString(", "))
    }
    val typeChoices = listOf("mipmap", "raw", "font", "xml", "drawable", "layout", "anim", "color")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = sideMargin, vertical = AppSpace.space8),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        item { SigningKeyStrip(profile = selectedProfile, onManage = onManageKeys) }
        item {
            DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                    OutlinedTextField(
                        value = rootDir,
                        onValueChange = { rootDir = it.filter { ch -> ch.isLetterOrDigit() || ch == '_' } },
                        label = { Text(stringResource(R.string.apk_toolkit_obf_root)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(R.string.apk_toolkit_obf_keep_types),
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = AppTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    ) {
                        typeChoices.forEach { t ->
                            val kept = t in keepTypes
                            ToggleChipPill(t, kept) {
                                keepTypes = if (kept) keepTypes - t else keepTypes + t
                            }
                        }
                    }
                    OutlinedTextField(
                        value = keepPrefixesText,
                        onValueChange = { keepPrefixesText = it },
                        label = { Text(stringResource(R.string.apk_toolkit_obf_keep_prefixes)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        error?.let { err -> item { ToolkitErrorBanner(err) } }
        outcome?.let { out ->
            item {
                ToolkitResultCard(
                    tool = ApkToolkitTool.RES_OBFUSCATE,
                    outcome = out,
                    onInstall = { onInstallOutput(out.outputFile) },
                    onAnalyze = { onAnalyzeOutput(out.outputFile) },
                    onLocate = { onLocateOutput(out.outputFile) },
                )
            }
        }
        item {
            Button(
                enabled = !running && profile.hasTableBlock && rootDir.isNotBlank(),
                onClick = {
                    val prefixes = keepPrefixesText.split(',', '，', ';')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    onExecute(
                        ApkResObfuscateOptions(
                            rootDir = rootDir.trim().ifBlank { "r" },
                            keepTypes = keepTypes,
                            keepNamePrefixes = prefixes,
                        ),
                    )
                },
                shape = AppShapes.Full,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppSpace.space52),
            ) {
                Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(AppSpace.space6))
                Text(stringResource(R.string.apk_toolkit_run_obf))
            }
        }
    }
}

@Composable
private fun ResDeobfuscateToolPanel(
    profile: ApkResourceProfile,
    selectedProfile: ApkSigningProfile?,
    sideMargin: androidx.compose.ui.unit.Dp,
    running: Boolean,
    error: String?,
    outcome: ApkToolOutcome?,
    onManageKeys: () -> Unit,
    onExecute: () -> Unit,
    onInstallOutput: (File) -> Unit,
    onAnalyzeOutput: (File) -> Unit,
    onLocateOutput: (File) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = sideMargin, vertical = AppSpace.space8),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        item { SigningKeyStrip(profile = selectedProfile, onManage = onManageKeys) }
        item {
            DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                Text(
                    text = if (!profile.hasTableBlock) {
                        stringResource(R.string.apk_toolkit_no_arsc)
                    } else {
                        stringResource(R.string.apk_toolkit_deobf_summary, profile.obfuscatedResCount, profile.totalResFiles)
                    },
                    style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                    color = AppTheme.colorScheme.onSurface,
                )
            }
        }
        error?.let { err -> item { ToolkitErrorBanner(err) } }
        outcome?.let { out ->
            item {
                ToolkitResultCard(
                    tool = ApkToolkitTool.RES_DEOBFUSCATE,
                    outcome = out,
                    onInstall = { onInstallOutput(out.outputFile) },
                    onAnalyze = { onAnalyzeOutput(out.outputFile) },
                    onLocate = { onLocateOutput(out.outputFile) },
                )
            }
        }
        item {
            Button(
                enabled = !running && profile.hasTableBlock,
                onClick = onExecute,
                shape = AppShapes.Full,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(AppSpace.space52),
            ) {
                Icon(Icons.Rounded.LockReset, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(AppSpace.space6))
                Text(stringResource(R.string.apk_toolkit_run_deobf))
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Tool 7: XML Translation Mode
// ═══════════════════════════════════════════════════════════════════════════════

@Composable
private fun XmlTranslateToolPanel(
    apkFile: File,
    hasTableBlock: Boolean,
    selectedProfile: ApkSigningProfile?,
    sideMargin: androidx.compose.ui.unit.Dp,
    running: Boolean,
    error: String?,
    outcome: ApkToolOutcome?,
    onManageKeys: () -> Unit,
    onSave: (edits: Map<String, Map<Int, String>>) -> Unit,
    onInstallOutput: (File) -> Unit,
    onAnalyzeOutput: (File) -> Unit,
    onLocateOutput: (File) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    var loadingStrings by remember(apkFile.path) { mutableStateOf(true) }
    var snapshot by remember(apkFile.path) { mutableStateOf<ApkStringTableSnapshot?>(null) }
    var loadErr by remember(apkFile.path) { mutableStateOf<String?>(null) }

    var qualifiers by remember(apkFile.path) { mutableStateOf<List<String>>(listOf("")) }
    var selectedQualifier by remember(apkFile.path) { mutableStateOf("") }
    var query by remember(apkFile.path) { mutableStateOf("") }
    var onlyModified by remember(apkFile.path) { mutableStateOf(false) }
    val editsByKey = remember(apkFile.path) { mutableStateMapOf<Pair<String, Int>, String>() }

    var editingEntry by remember { mutableStateOf<ApkStringEntry?>(null) }
    var showAddLocaleDialog by remember { mutableStateOf(false) }

    LaunchedEffect(apkFile.path) {
        if (!hasTableBlock) {
            loadingStrings = false
            return@LaunchedEffect
        }
        loadingStrings = true
        ApkXmlEditorEngine.loadStringTable(apkFile)
            .onSuccess { snap ->
                snapshot = snap
                qualifiers = snap.qualifiers
                selectedQualifier = snap.qualifiers.firstOrNull().orEmpty()
            }
            .onFailure { loadErr = it.message }
        loadingStrings = false
    }

    val currentLocaleEdits = remember(selectedQualifier, editsByKey.toMap()) {
        editsByKey.entries
            .filter { it.key.first == selectedQualifier }
            .associate { it.key.second to it.value }
    }

    val filteredEntries = remember(snapshot, selectedQualifier, query, onlyModified, currentLocaleEdits) {
        val list = snapshot?.entries.orEmpty()
        val q = query.trim()
        list.filter { entry ->
            val currentVal = currentLocaleEdits[entry.resourceId]
                ?: entry.valuesByQualifier[selectedQualifier]
                ?: ""
            (!onlyModified || entry.resourceId in currentLocaleEdits) &&
                (q.isEmpty() ||
                    entry.name.contains(q, ignoreCase = true) ||
                    entry.defaultValue.contains(q, ignoreCase = true) ||
                    currentVal.contains(q, ignoreCase = true))
        }
    }

    if (loadingStrings) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LoadingIndicator(modifier = Modifier.size(34.dp))
        }
        return
    }
    if (!hasTableBlock || loadErr != null || snapshot == null) {
        Box(modifier = Modifier.fillMaxSize().padding(sideMargin), contentAlignment = Alignment.Center) {
            DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                Text(loadErr ?: stringResource(R.string.apk_toolkit_no_arsc), color = scheme.onSurfaceVariant)
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = sideMargin, vertical = AppSpace.space8),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
        ) {
            item(key = "tr_key") { SigningKeyStrip(profile = selectedProfile, onManage = onManageKeys) }

            // Locale switcher bar
            item(key = "tr_locales") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    qualifiers.forEach { qual ->
                        val label = qual.ifBlank { stringResource(R.string.apk_toolkit_tr_default) }
                        val modCount = editsByKey.keys.count { it.first == qual }
                        val pillLabel = if (modCount > 0) "$label ($modCount)" else label
                        ToggleChipPill(pillLabel, selectedQualifier == qual) {
                            selectedQualifier = qual
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .border(AppSizes.hairline, scheme.primary.copy(alpha = 0.7f), AppShapes.Full)
                            .clickable { showAddLocaleDialog = true }
                            .padding(horizontal = AppSpace.space10, vertical = AppSpace.space6),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(14.dp))
                            Text(
                                text = stringResource(R.string.apk_toolkit_tr_add_locale),
                                style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.primary,
                            )
                        }
                    }
                }
            }

            // Search + Modified filter
            item(key = "tr_search") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.apk_toolkit_tr_search_hint)) },
                        singleLine = true,
                        shape = AppShapes.Full,
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        trailingIcon = if (query.isNotEmpty()) {
                            {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_clear))
                                }
                            }
                        } else null,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = currentSurfaceColor(SurfaceLevel.CARD),
                            unfocusedContainerColor = currentSurfaceColor(SurfaceLevel.CARD),
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    ToggleChipPill(
                        label = stringResource(R.string.apk_toolkit_tr_only_modified, currentLocaleEdits.size),
                        selected = onlyModified,
                        onClick = { onlyModified = !onlyModified },
                    )
                }
            }

            error?.let { err -> item(key = "tr_err") { ToolkitErrorBanner(err) } }
            outcome?.let { out ->
                item(key = "tr_out") {
                    ToolkitResultCard(
                        tool = ApkToolkitTool.XML_TRANSLATE,
                        outcome = out,
                        onInstall = { onInstallOutput(out.outputFile) },
                        onAnalyze = { onAnalyzeOutput(out.outputFile) },
                        onLocate = { onLocateOutput(out.outputFile) },
                    )
                }
            }

            items(filteredEntries, key = { it.resourceId }) { entry ->
                val isModified = entry.resourceId in currentLocaleEdits
                val displayVal = currentLocaleEdits[entry.resourceId]
                    ?: entry.valuesByQualifier[selectedQualifier]
                    ?: ""
                DashboardCard(
                    padding = PaddingValues(AppSpace.space12),
                    onClick = { editingEntry = entry },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = entry.name,
                                style = AppText.CAPTION2.style(emphasized = true, fontFamily = FontFamily.Monospace),
                                color = if (isModified) scheme.primary else scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (isModified) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(AppShapes.Full)
                                        .background(scheme.primary),
                                )
                            }
                        }
                        if (selectedQualifier.isNotEmpty() && entry.defaultValue.isNotEmpty() && entry.defaultValue != displayVal) {
                            Text(
                                text = entry.defaultValue,
                                style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = displayVal.ifEmpty { "—" },
                            style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                            color = if (displayVal.isEmpty()) scheme.onSurfaceVariant else scheme.onSurface,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (editsByKey.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(currentSurfaceColor(SurfaceLevel.PAGE))
                    .padding(horizontal = sideMargin, vertical = AppSpace.space10),
            ) {
                Button(
                    enabled = !running,
                    onClick = {
                        onSave(editsByKey.entries.groupBy { it.key.first }
                            .mapValues { (_, rows) -> rows.associate { it.key.second to it.value } })
                    },
                    shape = AppShapes.Full,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(AppSpace.space48),
                ) {
                    Icon(Icons.Rounded.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(AppSpace.space6))
                    Text(stringResource(R.string.apk_toolkit_tr_save, editsByKey.size))
                }
            }
        }
    }

    editingEntry?.let { entry ->
        val orig = entry.valuesByQualifier[selectedQualifier] ?: ""
        var draft by remember(entry.resourceId, selectedQualifier) {
            mutableStateOf(currentLocaleEdits[entry.resourceId] ?: orig)
        }
        AlertDialog(
            onDismissRequest = { editingEntry = null },
            title = {
                Text(
                    text = entry.name,
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = FontFamily.Monospace),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    if (selectedQualifier.isNotEmpty() && entry.defaultValue.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.apk_toolkit_tr_default_val, entry.defaultValue),
                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        minLines = 2,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val mapKey = selectedQualifier to entry.resourceId
                        if (draft == orig) editsByKey.remove(mapKey)
                        else editsByKey[mapKey] = draft
                        editingEntry = null
                    },
                ) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = {
                Row {
                    if ((selectedQualifier to entry.resourceId) in editsByKey) {
                        TextButton(
                            onClick = {
                                editsByKey.remove(selectedQualifier to entry.resourceId)
                                editingEntry = null
                            },
                        ) {
                            Text(stringResource(R.string.apk_toolkit_tr_revert))
                        }
                    }
                    TextButton(onClick = { editingEntry = null }) {
                        Text(stringResource(R.string.common_cancel))
                    }
                }
            },
        )
    }

    if (showAddLocaleDialog) {
        var newQual by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddLocaleDialog = false },
            title = { Text(stringResource(R.string.apk_toolkit_tr_add_locale)) },
            text = {
                OutlinedTextField(
                    value = newQual,
                    onValueChange = { newQual = it },
                    placeholder = { Text(stringResource(R.string.apk_toolkit_tr_add_locale_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newQual.trim().isNotEmpty() && runCatching { ApkXmlEditorEngine.parseTargetResConfig(newQual) }.isSuccess,
                    onClick = {
                        val cleaned = ApkXmlEditorEngine.normalizeResourceQualifier(newQual)
                        if (cleaned.isNotEmpty()) {
                            if (cleaned !in qualifiers) qualifiers = qualifiers + cleaned
                            selectedQualifier = cleaned
                        }
                        showAddLocaleDialog = false
                    },
                ) {
                    Text(stringResource(R.string.common_add))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddLocaleDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Tool 8: XML Batch Replace (with live preview)
// ═══════════════════════════════════════════════════════════════════════════════

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun XmlBatchReplaceToolPanel(
    apkFile: File,
    selectedProfile: ApkSigningProfile?,
    sideMargin: androidx.compose.ui.unit.Dp,
    running: Boolean,
    error: String?,
    outcome: ApkToolOutcome?,
    onManageKeys: () -> Unit,
    onExecute: (ApkXmlBatchReplaceOptions) -> Unit,
    onInstallOutput: (File) -> Unit,
    onAnalyzeOutput: (File) -> Unit,
    onLocateOutput: (File) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val scope = rememberCoroutineScope()

    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var useRegex by remember { mutableStateOf(false) }
    var ignoreCase by remember { mutableStateOf(false) }
    var includeArsc by remember { mutableStateOf(true) }
    var includeResXml by remember { mutableStateOf(true) }
    var includeManifest by remember { mutableStateOf(false) }

    var previewJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val previewLoading = previewJob != null
    var previewError by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<ApkBatchReplacePreview?>(null) }

    fun currentOpts() = ApkXmlBatchReplaceOptions(
        findText = findText,
        replaceText = replaceText,
        useRegex = useRegex,
        ignoreCase = ignoreCase,
        includeArscStrings = includeArsc,
        includeResXml = includeResXml,
        includeManifest = includeManifest,
    )

    val options = currentOpts()
    LaunchedEffect(apkFile.path, options) {
        previewJob?.cancel()
        previewJob = null
        preview = null
        previewError = null
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = sideMargin, vertical = AppSpace.space8),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        item(key = "rep_key") { SigningKeyStrip(profile = selectedProfile, onManage = onManageKeys) }

        item(key = "rep_form") {
            DashboardCard(padding = PaddingValues(AppSpace.space16)) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                    OutlinedTextField(
                        value = findText,
                        onValueChange = {
                            findText = it
                            preview = null
                        },
                        label = { Text(stringResource(R.string.apk_toolkit_rep_find)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = replaceText,
                        onValueChange = {
                            replaceText = it
                            preview = null
                        },
                        label = { Text(stringResource(R.string.apk_toolkit_rep_replace)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        ToggleChipPill(stringResource(R.string.apk_toolkit_rep_regex), useRegex) {
                            useRegex = !useRegex
                            preview = null
                        }
                        ToggleChipPill(stringResource(R.string.apk_toolkit_rep_ignore_case), ignoreCase) {
                            ignoreCase = !ignoreCase
                            preview = null
                        }
                    }
                    Text(
                        text = stringResource(R.string.apk_toolkit_rep_scope),
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        ToggleChipPill(stringResource(R.string.apk_toolkit_rep_scope_arsc), includeArsc) {
                            includeArsc = !includeArsc
                            preview = null
                        }
                        ToggleChipPill(stringResource(R.string.apk_toolkit_rep_scope_res), includeResXml) {
                            includeResXml = !includeResXml
                            preview = null
                        }
                        ToggleChipPill(stringResource(R.string.apk_toolkit_rep_scope_manifest), includeManifest) {
                            includeManifest = !includeManifest
                            preview = null
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        FilledTonalButton(
                            enabled = !running && !previewLoading && findText.isNotEmpty() && (includeArsc || includeResXml || includeManifest),
                            onClick = {
                                if (previewJob == null) {
                                    previewJob = scope.launch {
                                        previewError = null
                                        try {
                                            ApkXmlEditorEngine.previewBatchReplace(apkFile, options)
                                                .onSuccess { if (options == currentOpts()) preview = it }
                                                .onFailure { if (options == currentOpts()) previewError = it.message }
                                        } finally {
                                            if (previewJob === coroutineContext[kotlinx.coroutines.Job]) previewJob = null
                                        }
                                    }
                                }
                            },
                            shape = AppShapes.Full,
                            modifier = Modifier.weight(1f),
                        ) {
                            if (previewLoading) {
                                LoadingIndicator(modifier = Modifier.size(16.dp))
                            } else {
                                Text(stringResource(R.string.apk_toolkit_rep_preview), maxLines = 1)
                            }
                        }
                        Button(
                            enabled = !running && findText.isNotEmpty() && (includeArsc || includeResXml || includeManifest),
                            onClick = { onExecute(currentOpts()) },
                            shape = AppShapes.Full,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.apk_toolkit_rep_apply), maxLines = 1)
                        }
                    }
                }
            }
        }

        (previewError ?: error)?.let { err -> item(key = "rep_err") { ToolkitErrorBanner(err) } }

        outcome?.let { out ->
            item(key = "rep_out") {
                ToolkitResultCard(
                    tool = ApkToolkitTool.XML_BATCH_REPLACE,
                    outcome = out,
                    onInstall = { onInstallOutput(out.outputFile) },
                    onAnalyze = { onAnalyzeOutput(out.outputFile) },
                    onLocate = { onLocateOutput(out.outputFile) },
                )
            }
        }

        preview?.let { p ->
            item(key = "rep_prev_hdr") {
                Text(
                    text = if (p.totalReplacements > 0) {
                        stringResource(R.string.apk_toolkit_rep_preview_summary, p.totalReplacements, p.affectedSources)
                    } else {
                        stringResource(R.string.apk_toolkit_rep_no_matches)
                    },
                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = if (p.totalReplacements > 0) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = AppSpace.space4),
                )
            }
            items(p.hits.take(60)) { hit ->
                DashboardCard(padding = PaddingValues(AppSpace.space12)) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "${hit.source} · ${hit.key}",
                            style = AppText.CAPTION2.style(fontFamily = FontFamily.Monospace),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                        Text(
                            text = hit.before,
                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily).copy(
                                textDecoration = TextDecoration.LineThrough,
                            ),
                            color = AppTheme.status.destructive,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = hit.after,
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = AppTheme.status.success,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════════
//  Shared Toolkit UI Building Blocks
// ═══════════════════════════════════════════════════════════════════════════════

@Composable
private fun SigningKeyStrip(
    profile: ApkSigningProfile?,
    onManage: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.Lg)
            .background(currentSurfaceColor(SurfaceLevel.CARD))
            .clickable(onClick = onManage)
            .padding(horizontal = AppSpace.space14, vertical = AppSpace.space10),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        Icon(Icons.Rounded.Key, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
        Text(
            text = "${stringResource(R.string.apk_toolkit_signing_key)} · ${profile?.name ?: "—"}",
            style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.apk_toolkit_manage_keys),
            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.primary,
        )
    }
}

@Composable
private fun ToggleChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(AppShapes.Full)
            .background(if (selected) scheme.primary else currentSurfaceColor(SurfaceLevel.PAGE))
            .then(
                if (!selected) Modifier.border(AppSizes.hairline, scheme.outlineVariant.copy(alpha = 0.7f), AppShapes.Full)
                else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space6),
    ) {
        Text(
            text = label,
            style = AppText.CAPTION1.style(emphasized = selected, fontFamily = AppTheme.fontFamily),
            color = if (selected) scheme.onPrimary else scheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun ToggleSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
            color = AppTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ToolkitErrorBanner(message: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppShapes.Lg)
            .background(AppTheme.status.destructive.copy(alpha = 0.14f))
            .padding(AppSpace.space12),
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AppTheme.status.destructive, modifier = Modifier.size(18.dp))
        Text(
            text = message,
            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
            color = AppTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ToolkitResultCard(
    tool: ApkToolkitTool,
    outcome: ApkToolOutcome,
    onInstall: () -> Unit,
    onAnalyze: () -> Unit,
    onLocate: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val diff = outcome.outputBytes - outcome.originalBytes
    val pct = if (outcome.originalBytes > 0L) (diff * 100.0 / outcome.originalBytes) else 0.0
    val deltaText = when {
        diff < 0L -> "-${FileFormatters.formatBytes(-diff)}, ${String.format(Locale.ROOT, "%.1f%%", pct)}"
        diff > 0L -> "+${FileFormatters.formatBytes(diff)}"
        else -> "0 B"
    }
    val statLine = when (tool) {
        ApkToolkitTool.SIGN -> outcome.detailLines.joinToString(" · ")
        ApkToolkitTool.OPTIMIZE -> stringResource(R.string.apk_toolkit_stat_opt, outcome.primaryCount, outcome.secondaryCount)
        ApkToolkitTool.DEDUP -> stringResource(R.string.apk_toolkit_stat_dedup, outcome.primaryCount, outcome.secondaryCount)
        ApkToolkitTool.RES_SHRINK -> stringResource(R.string.apk_toolkit_stat_shrink, outcome.primaryCount, outcome.secondaryCount)
        ApkToolkitTool.RES_OBFUSCATE -> stringResource(R.string.apk_toolkit_stat_obf, outcome.primaryCount, outcome.secondaryCount)
        ApkToolkitTool.RES_DEOBFUSCATE -> stringResource(R.string.apk_toolkit_stat_deobf, outcome.primaryCount)
        ApkToolkitTool.XML_TRANSLATE -> stringResource(R.string.apk_toolkit_stat_tr, outcome.primaryCount)
        ApkToolkitTool.XML_BATCH_REPLACE -> stringResource(R.string.apk_toolkit_stat_rep, outcome.primaryCount, outcome.secondaryCount)
        ApkToolkitTool.HUB -> ""
    }

    DashboardCard(padding = PaddingValues(AppSpace.space16)) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = AppTheme.status.success, modifier = Modifier.size(20.dp))
                Text(
                    text = outcome.outputFile.name,
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = stringResource(
                    R.string.apk_toolkit_result_size_delta,
                    FileFormatters.formatBytes(outcome.originalBytes),
                    FileFormatters.formatBytes(outcome.outputBytes),
                    deltaText,
                ),
                style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = if (diff <= 0L) AppTheme.status.success else scheme.onSurfaceVariant,
            )
            if (statLine.isNotBlank()) {
                Text(
                    text = statLine,
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                Button(
                    onClick = onInstall,
                    shape = AppShapes.Full,
                    contentPadding = PaddingValues(horizontal = AppSpace.space10, vertical = AppSpace.space6),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.InstallMobile, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.apk_install_btn), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = onAnalyze,
                    shape = AppShapes.Full,
                    contentPadding = PaddingValues(horizontal = AppSpace.space10, vertical = AppSpace.space6),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Analytics, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.apk_analyze_btn), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onLocate,
                    shape = AppShapes.Full,
                    contentPadding = PaddingValues(horizontal = AppSpace.space10, vertical = AppSpace.space6),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.apk_toolkit_result_locate), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
