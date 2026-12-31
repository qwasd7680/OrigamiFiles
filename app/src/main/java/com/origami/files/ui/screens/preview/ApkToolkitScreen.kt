package com.origami.files.ui.screens.preview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LockReset
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.apk.ApkBatchReplacePreview
import com.origami.files.data.apk.ApkConfigBucket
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
import com.origami.files.data.apk.LoadedSigningKey
import com.origami.files.data.catchingUnlessCancelled
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.OrigamiSearchField
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.PrismSwitchRow
import com.origami.files.ui.components.SubPageTopBar
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ElevatedSurfaceTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class ApkToolkitTool(
    val titleRes: Int,
    val descRes: Int = 0,
    val icon: ImageVector? = null,
    val accent: Color? = null,
) {
    HUB(R.string.apk_toolkit_title),
    SIGN(R.string.apk_tool_sign, R.string.apk_tool_sign_desc, Icons.Rounded.VerifiedUser),
    OPTIMIZE(R.string.apk_tool_optimize, R.string.apk_tool_optimize_desc, Icons.Rounded.Speed, AppAccents.teal),
    DEDUP(R.string.apk_tool_dedup, R.string.apk_tool_dedup_desc, Icons.Rounded.ContentCopy, AppAccents.blue),
    RES_SHRINK(R.string.apk_tool_res_shrink, R.string.apk_tool_res_shrink_desc, Icons.Rounded.Compress, AppAccents.orange),
    RES_OBFUSCATE(R.string.apk_tool_res_obf, R.string.apk_tool_res_obf_desc, Icons.Rounded.Shield, AppAccents.purple),
    RES_DEOBFUSCATE(R.string.apk_tool_res_deobf, R.string.apk_tool_res_deobf_desc, Icons.Rounded.LockReset, AppAccents.indigo),
    XML_TRANSLATE(R.string.apk_tool_xml_translate, R.string.apk_tool_xml_translate_desc, Icons.Rounded.Translate, AppAccents.green),
    XML_BATCH_REPLACE(R.string.apk_tool_xml_replace, R.string.apk_tool_xml_replace_desc, Icons.Rounded.FindReplace, AppAccents.orange),
}

private data class ToolEnv(
    val tool: ApkToolkitTool,
    val selectedProfile: ApkSigningProfile?,
    val sideMargin: Dp,
    val running: Boolean,
    val error: String?,
    val outcome: ApkToolOutcome?,
    val onManageKeys: () -> Unit,
    val onInstall: (File) -> Unit,
    val onAnalyze: (File) -> Unit,
    val onLocate: (File) -> Unit,
)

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
    val resources = LocalResources.current
    val sideMargin = if (AppTheme.spacing.viewMode.isDesktop) {
        AppSpace.space20
    } else {
        AppTheme.spacing.mobileSideMargin
    }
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
        signingProfiles = catchingUnlessCancelled { keystoreManager.listProfiles() }.getOrElse {
            loadError = it.message ?: resources.getString(R.string.apk_toolkit_err_load_keys)
            loading = false
            return@LaunchedEffect
        }
        prepareLocalApk().onSuccess { (prepared, targetDir) ->
            resolvedItem = prepared
            outputDir = targetDir
            ApkResourceToolsEngine.inspectResourceProfile(File(prepared.path))
                .onSuccess { profile = it }
                .onFailure { loadError = it.message ?: resources.getString(R.string.apk_toolkit_err_inspect) }
        }.onFailure {
            loadError = it.message ?: resources.getString(R.string.apk_toolkit_err_prepare)
        }
        loading = false
    }

    val navigateBack: () -> Unit = {
        if (!running) {
            if (activeTool != ApkToolkitTool.HUB) {
                activeTool = ApkToolkitTool.HUB
                actionError = null
            } else {
                onClose()
            }
        }
    }
    BackHandler(enabled = activeTool != ApkToolkitTool.HUB || running) {
        if (!running) navigateBack()
    }

    fun execute(
        tool: ApkToolkitTool,
        suffix: String,
        block: suspend (File, File, LoadedSigningKey) -> Result<ApkToolOutcome>,
    ) {
        if (running) return
        val dir = outputDir ?: return
        val input = File(resolvedItem.path)
        running = true
        scope.launch {
            try {
                actionError = null
                lastOutcome = null
                val key = keystoreManager.loadSigningKey(selectedProfileId).getOrElse {
                    actionError = it.message ?: resources.getString(R.string.apk_toolkit_err_load_key)
                    return@launch
                }
                block(input, ApkSigningAndOptimizeEngine.buildOutputFile(dir, item.name, suffix), key)
                    .onSuccess {
                        lastOutcome = tool to it
                        onOutputCreated(it.outputFile)
                    }
                    .onFailure {
                        actionError = it.message ?: resources.getString(R.string.apk_toolkit_err_operation_failed)
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                actionError = e.message
            } finally {
                running = false
            }
        }
    }

    val selectedProfile = signingProfiles.firstOrNull { it.id == selectedProfileId }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE))
            .navigationBarsPadding(),
    ) {
        SubPageTopBar(
            title = stringResource(activeTool.titleRes),
            onBack = navigateBack,
            sideMargin = sideMargin,
        )
        val p = profile
        when {
            loading -> ApkStatusPanel(loading = true, message = stringResource(R.string.apk_toolkit_loading))
            loadError != null || p == null -> ApkStatusPanel(
                loading = false,
                message = loadError ?: stringResource(R.string.common_unknown_error),
            )
            else -> {
                val env = ToolEnv(
                    tool = activeTool,
                    selectedProfile = selectedProfile,
                    sideMargin = sideMargin,
                    running = running,
                    error = actionError,
                    outcome = lastOutcome?.takeIf { it.first == activeTool }?.second,
                    onManageKeys = { showKeystoreSheet = true },
                    onInstall = onInstallOutput,
                    onAnalyze = onAnalyzeOutput,
                    onLocate = onLocateOutput,
                )
                val apkFile = File(resolvedItem.path)
                when (activeTool) {
                    ApkToolkitTool.HUB -> ToolkitHubContent(
                        item = resolvedItem,
                        displayName = item.name,
                        profile = p,
                        selectedProfile = selectedProfile,
                        sideMargin = sideMargin,
                        lastOutcome = lastOutcome,
                        onManageKeys = { showKeystoreSheet = true },
                        onSelectTool = {
                            actionError = null
                            lastOutcome = null
                            activeTool = it
                        },
                        onInstall = onInstallOutput,
                        onAnalyze = onAnalyzeOutput,
                        onLocate = onLocateOutput,
                    )
                    ApkToolkitTool.SIGN -> SignToolPanel(env) { opts ->
                        execute(ApkToolkitTool.SIGN, "signed") { i, o, k ->
                            ApkSigningAndOptimizeEngine.signApk(i, o, k, opts)
                        }
                    }
                    ApkToolkitTool.OPTIMIZE -> OptimizeToolPanel(p, env) { opts ->
                        execute(ApkToolkitTool.OPTIMIZE, "optimized") { i, o, k ->
                            ApkSigningAndOptimizeEngine.optimizeApk(i, o, k, opts)
                        }
                    }
                    ApkToolkitTool.DEDUP -> SimpleToolPanel(
                        env = env,
                        icon = Icons.Rounded.ContentCopy,
                        labelRes = R.string.apk_toolkit_run_dedup,
                        enabled = p.hasTableBlock && p.duplicateFileCount > 0,
                        summary = when {
                            !p.hasTableBlock -> stringResource(R.string.apk_toolkit_no_arsc)
                            p.duplicateFileCount > 0 -> stringResource(
                                R.string.apk_toolkit_dedup_summary,
                                p.duplicateFileCount,
                                p.duplicateGroupCount,
                                FileFormatters.formatBytes(p.duplicateReclaimableBytes),
                            )
                            else -> stringResource(R.string.apk_toolkit_dedup_none)
                        },
                    ) {
                        execute(ApkToolkitTool.DEDUP, "dedup") { i, o, k ->
                            ApkResourceToolsEngine.deduplicateResources(i, o, k)
                        }
                    }
                    ApkToolkitTool.RES_SHRINK -> ResShrinkToolPanel(p, env) { opts ->
                        execute(ApkToolkitTool.RES_SHRINK, "shrunk") { i, o, k ->
                            ApkResourceToolsEngine.shrinkResources(i, o, k, opts)
                        }
                    }
                    ApkToolkitTool.RES_OBFUSCATE -> ResObfuscateToolPanel(p, env) { opts ->
                        execute(ApkToolkitTool.RES_OBFUSCATE, "resobf") { i, o, k ->
                            ApkResourceToolsEngine.obfuscateResources(i, o, k, opts)
                        }
                    }
                    ApkToolkitTool.RES_DEOBFUSCATE -> SimpleToolPanel(
                        env = env,
                        icon = Icons.Rounded.LockReset,
                        labelRes = R.string.apk_toolkit_run_deobf,
                        enabled = p.hasTableBlock,
                        summary = if (!p.hasTableBlock) {
                            stringResource(R.string.apk_toolkit_no_arsc)
                        } else {
                            stringResource(
                                R.string.apk_toolkit_deobf_summary,
                                p.obfuscatedResCount,
                                p.totalResFiles,
                            )
                        },
                    ) {
                        execute(ApkToolkitTool.RES_DEOBFUSCATE, "resdeobf") { i, o, k ->
                            ApkResourceToolsEngine.deobfuscateResources(i, o, k)
                        }
                    }
                    ApkToolkitTool.XML_TRANSLATE -> XmlTranslateToolPanel(apkFile, p.hasTableBlock, env) { edits ->
                        execute(ApkToolkitTool.XML_TRANSLATE, "translated") { i, o, k ->
                            ApkXmlEditorEngine.applyTranslations(i, o, k, edits)
                        }
                    }
                    ApkToolkitTool.XML_BATCH_REPLACE -> XmlBatchReplaceToolPanel(apkFile, env) { opts ->
                        execute(ApkToolkitTool.XML_BATCH_REPLACE, "xmlmod") { i, o, k ->
                            ApkXmlEditorEngine.applyBatchReplace(i, o, k, opts)
                        }
                    }
                }
            }
        }
    }
    if (running) ApkProcessingDialog(stringResource(activeTool.titleRes))
    if (showKeystoreSheet) {
        ApkKeystoreSheet(
            keystoreManager = keystoreManager,
            profiles = signingProfiles,
            selectedProfileId = selectedProfileId,
            onSelectProfile = {
                selectedProfileId = it
                showKeystoreSheet = false
            },
            onProfilesChanged = { list, id ->
                signingProfiles = list
                if (id != null) selectedProfileId = id
            },
            onDismiss = { showKeystoreSheet = false },
        )
    }
}

@Composable
private fun ToolkitHubContent(
    item: FileItem,
    displayName: String,
    profile: ApkResourceProfile,
    selectedProfile: ApkSigningProfile?,
    sideMargin: Dp,
    lastOutcome: Pair<ApkToolkitTool, ApkToolOutcome>?,
    onManageKeys: () -> Unit,
    onSelectTool: (ApkToolkitTool) -> Unit,
    onInstall: (File) -> Unit,
    onAnalyze: (File) -> Unit,
    onLocate: (File) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val groups = listOf(
        R.string.apk_toolkit_group_sign_opt to listOf(
            ApkToolkitTool.SIGN,
            ApkToolkitTool.OPTIMIZE,
            ApkToolkitTool.DEDUP,
        ),
        R.string.apk_toolkit_group_res to listOf(
            ApkToolkitTool.RES_SHRINK,
            ApkToolkitTool.RES_OBFUSCATE,
            ApkToolkitTool.RES_DEOBFUSCATE,
        ),
        R.string.apk_toolkit_group_xml to listOf(
            ApkToolkitTool.XML_TRANSLATE,
            ApkToolkitTool.XML_BATCH_REPLACE,
        ),
    )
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
        item(key = "tk_target") {
            ApkCard(AppSpace.space14) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                ) {
                    FileThumbnail(item = item, size = 48.dp, shape = AppShapes.Md)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
                    ) {
                        Text(
                            text = displayName,
                            style = apkStyle(AppText.SUBHEADLINE, emphasized = true),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val meta = FileFormatters.formatBytes(File(item.path).length()) +
                            if (profile.hasTableBlock) {
                                " · " + stringResource(
                                    R.string.apk_toolkit_profile_meta,
                                    profile.totalResFiles,
                                    profile.languages.size,
                                    profile.defaultStringCount,
                                )
                            } else {
                                ""
                            }
                        Text(
                            text = meta,
                            style = apkStyle(AppText.CAPTION2),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        item(key = "tk_signing_bar") { SigningKeyStrip(selectedProfile, onManageKeys) }
        lastOutcome?.let { (tool, out) ->
            item(key = "tk_last_outcome") {
                ToolkitResultCard(
                    tool = tool,
                    outcome = out,
                    onInstall = { onInstall(out.outputFile) },
                    onAnalyze = { onAnalyze(out.outputFile) },
                    onLocate = { onLocate(out.outputFile) },
                )
            }
        }
        groups.forEach { (headerRes, tools) ->
            item(key = "tk_g_$headerRes") {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                    Text(
                        text = stringResource(headerRes),
                        style = apkStyle(AppText.CAPTION1, emphasized = true),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = AppSpace.space4),
                    )
                    GroupedListSection(horizontalMargin = 0.dp) {
                        tools.forEachIndexed { idx, tool ->
                            val value = when (tool) {
                                ApkToolkitTool.DEDUP -> profile.duplicateFileCount.takeIf { it > 0 }?.toString()
                                ApkToolkitTool.RES_DEOBFUSCATE -> profile.obfuscatedResCount.takeIf { it > 0 }?.toString()
                                else -> null
                            }
                            PrismListRow(
                                title = stringResource(tool.titleRes),
                                subtitle = stringResource(tool.descRes),
                                value = value,
                                leadingIcon = tool.icon,
                                leadingPlateColor = tool.accent ?: scheme.primary,
                                showChevron = true,
                                onClick = { onSelectTool(tool) },
                            )
                            if (idx < tools.lastIndex) ListRowDivider(hasLeadingIcon = true)
                        }
                    }
                }
            }
        }
    }
}

/** Modal so pointer, keyboard and accessibility actions cannot change an in-flight operation. */
@Composable
internal fun ApkProcessingDialog(title: String) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        ElevatedSurfaceTheme {
            DashboardCard(modifier = Modifier.widthIn(max = AppTheme.spacing.bannerMaxWidth)) {
                Column(
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
                ) {
                    ContainedLoadingIndicator(modifier = Modifier.size(AppSpace.space48))
                    Text(
                        text = title,
                        style = apkStyle(AppText.HEADLINE, emphasized = true),
                        color = AppTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.apk_toolkit_processing),
                        style = apkStyle(AppText.SUBHEADLINE),
                        color = AppTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolkitToolScaffold(
    env: ToolEnv,
    errorOverride: String? = null,
    actionButton: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    body: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = if (bottomBar != null) Modifier.weight(1f) else Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = env.sideMargin, vertical = AppSpace.space8),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            item(key = "tk_key") { SigningKeyStrip(env.selectedProfile, env.onManageKeys) }
            body()
            (errorOverride ?: env.error)?.let { err ->
                item(key = "tk_err") { ToolkitErrorBanner(err) }
            }
            env.outcome?.let { out ->
                item(key = "tk_out") {
                    ToolkitResultCard(
                        tool = env.tool,
                        outcome = out,
                        onInstall = { env.onInstall(out.outputFile) },
                        onAnalyze = { env.onAnalyze(out.outputFile) },
                        onLocate = { env.onLocate(out.outputFile) },
                    )
                }
            }
            if (actionButton != null) item(key = "tk_action") { actionButton() }
        }
        bottomBar?.invoke()
    }
}

@Composable
private fun RunToolButton(enabled: Boolean, icon: ImageVector, labelRes: Int, onClick: () -> Unit) =
    Button(
        enabled = enabled,
        onClick = onClick,
        shape = AppShapes.Full,
        modifier = Modifier
            .fillMaxWidth()
            .height(AppSpace.space52),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(AppSpace.space6))
        Text(stringResource(labelRes))
    }

@Composable
private fun SimpleToolPanel(
    env: ToolEnv,
    icon: ImageVector,
    labelRes: Int,
    enabled: Boolean,
    summary: String,
    onRun: () -> Unit,
) = ToolkitToolScaffold(
    env = env,
    actionButton = { RunToolButton(enabled = !env.running && enabled, icon = icon, labelRes = labelRes, onClick = onRun) },
) {
    item(key = "simple_info") {
        ApkCard { Text(summary, style = apkStyle(AppText.BODY), color = AppTheme.colorScheme.onSurface) }
    }
}

@Composable
private fun SignToolPanel(env: ToolEnv, onExecute: (ApkSignOptions) -> Unit) {
    var v1 by remember { mutableStateOf(true) }
    var v2 by remember { mutableStateOf(true) }
    var v3 by remember { mutableStateOf(true) }
    var pageAlign by remember { mutableIntStateOf(16384) }
    ToolkitToolScaffold(
        env = env,
        actionButton = {
            RunToolButton(
                enabled = !env.running && (v1 || v2 || v3),
                icon = Icons.Rounded.VerifiedUser,
                labelRes = R.string.apk_toolkit_run_sign,
            ) {
                onExecute(
                    ApkSignOptions(
                        enableV1 = v1,
                        enableV2 = v2,
                        enableV3 = v3,
                        pageAlignmentBytes = pageAlign,
                    ),
                )
            }
        },
    ) {
        item(key = "sign_opts") {
            ApkCard {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                    Text(
                        text = stringResource(R.string.apk_toolkit_schemes_label),
                        style = apkStyle(AppText.SUBHEADLINE, emphasized = true),
                        color = AppTheme.colorScheme.onSurface,
                    )
                    ApkBadgeFlow(spacing = AppSpace.space8) {
                        PillChip(label = "v1 (JAR)", selected = v1, onClick = { v1 = !v1 })
                        PillChip(label = "v2", selected = v2, onClick = { v2 = !v2 })
                        PillChip(label = "v3", selected = v3, onClick = { v3 = !v3 })
                    }
                    Text(
                        text = stringResource(R.string.apk_toolkit_align_label),
                        style = apkStyle(AppText.SUBHEADLINE, emphasized = true),
                        color = AppTheme.colorScheme.onSurface,
                    )
                    PageAlignChips(pageAlign) { pageAlign = it }
                }
            }
        }
    }
}

@Composable
private fun OptimizeToolPanel(
    profile: ApkResourceProfile,
    env: ToolEnv,
    onExecute: (ApkOptimizeOptions) -> Unit,
) {
    var selectedAbis by remember(profile.abis) { mutableStateOf(profile.abis.toSet()) }
    var recompress by remember { mutableStateOf(true) }
    var stripMeta by remember { mutableStateOf(true) }
    var pageAlign by remember { mutableIntStateOf(16384) }
    ToolkitToolScaffold(
        env = env,
        actionButton = {
            RunToolButton(
                enabled = !env.running,
                icon = Icons.Rounded.Speed,
                labelRes = R.string.apk_toolkit_run_optimize,
            ) {
                onExecute(
                    ApkOptimizeOptions(
                        keepAbis = if (selectedAbis.size == profile.abis.size) emptySet() else selectedAbis,
                        recompressEntries = recompress,
                        stripDebugMetadata = stripMeta,
                        pageAlignmentBytes = pageAlign,
                    ),
                )
            }
        },
    ) {
        if (profile.abis.isNotEmpty()) {
            item(key = "opt_abis") {
                ApkCard {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                        Text(
                            text = stringResource(R.string.apk_toolkit_keep_abis),
                            style = apkStyle(AppText.SUBHEADLINE, emphasized = true),
                            color = AppTheme.colorScheme.onSurface,
                        )
                        ApkBadgeFlow(spacing = AppSpace.space8) {
                            profile.abis.forEach { abi ->
                                val active = abi in selectedAbis
                                PillChip(
                                    label = abi,
                                    selected = active,
                                    onClick = {
                                        selectedAbis = if (active && selectedAbis.size > 1) {
                                            selectedAbis - abi
                                        } else {
                                            selectedAbis + abi
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
        item(key = "opt_switches") {
            GroupedListSection(horizontalMargin = 0.dp) {
                PrismSwitchRow(
                    title = stringResource(R.string.apk_toolkit_recompress),
                    checked = recompress,
                    onCheckedChange = { recompress = it },
                )
                ListRowDivider()
                PrismSwitchRow(
                    title = stringResource(R.string.apk_toolkit_strip_meta),
                    checked = stripMeta,
                    onCheckedChange = { stripMeta = it },
                )
            }
        }
        item(key = "opt_align") {
            ApkCard {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    Text(
                        text = stringResource(R.string.apk_toolkit_align_label),
                        style = apkStyle(AppText.CAPTION1, emphasized = true),
                        color = AppTheme.colorScheme.onSurfaceVariant,
                    )
                    PageAlignChips(pageAlign) { pageAlign = it }
                }
            }
        }
    }
}

@Composable
private fun ResShrinkToolPanel(
    profile: ApkResourceProfile,
    env: ToolEnv,
    onExecute: (ApkResShrinkOptions) -> Unit,
) {
    var keepAllLangs by remember(profile.languages) { mutableStateOf(true) }
    var selectedLangs by remember(profile.languages) {
        mutableStateOf(
            profile.languages
                .map { it.code }
                .filter { it.startsWith("zh", ignoreCase = true) || it.startsWith("en", ignoreCase = true) }
                .toSet(),
        )
    }
    var keepAllDensities by remember(profile.densities) { mutableStateOf(true) }
    var selectedDensities by remember(profile.densities) {
        mutableStateOf(
            profile.densities
                .map { it.code }
                .filter { it in setOf("xhdpi", "xxhdpi", "xxxhdpi") }
                .toSet(),
        )
    }
    ToolkitToolScaffold(
        env = env,
        actionButton = if (profile.hasTableBlock) {
            {
                RunToolButton(
                    enabled = !env.running && (!keepAllLangs || !keepAllDensities),
                    icon = Icons.Rounded.Compress,
                    labelRes = R.string.apk_toolkit_run_shrink,
                ) {
                    onExecute(
                        ApkResShrinkOptions(
                            keepLanguages = if (keepAllLangs) null else selectedLangs,
                            keepDensities = if (keepAllDensities) null else selectedDensities,
                        ),
                    )
                }
            }
        } else {
            null
        },
    ) {
        if (!profile.hasTableBlock) {
            item(key = "sh_no") {
                ApkCard {
                    Text(
                        text = stringResource(R.string.apk_toolkit_no_arsc),
                        color = AppTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@ToolkitToolScaffold
        }
        if (profile.languages.isNotEmpty()) {
            item(key = "sh_lang") {
                ShrinkBucketSection(
                    labelRes = R.string.apk_toolkit_shrink_langs,
                    buckets = profile.languages,
                    keepAll = keepAllLangs,
                    selected = selectedLangs,
                    onKeepAll = { keepAllLangs = it },
                    onSelected = { selectedLangs = it },
                )
            }
        }
        if (profile.densities.isNotEmpty()) {
            item(key = "sh_dens") {
                ShrinkBucketSection(
                    labelRes = R.string.apk_toolkit_shrink_densities,
                    buckets = profile.densities,
                    keepAll = keepAllDensities,
                    selected = selectedDensities,
                    onKeepAll = { keepAllDensities = it },
                    onSelected = { selectedDensities = it },
                )
            }
        }
        item(key = "sh_note") {
            Text(
                text = stringResource(R.string.apk_toolkit_shrink_note),
                style = apkStyle(AppText.CAPTION2),
                color = AppTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = AppSpace.space4),
            )
        }
    }
}

@Composable
private fun ShrinkBucketSection(
    labelRes: Int,
    buckets: List<ApkConfigBucket>,
    keepAll: Boolean,
    selected: Set<String>,
    onKeepAll: (Boolean) -> Unit,
    onSelected: (Set<String>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
        GroupedListSection(horizontalMargin = 0.dp) {
            PrismSwitchRow(
                title = "${stringResource(labelRes)} (${stringResource(R.string.apk_toolkit_keep_all)})",
                checked = keepAll,
                onCheckedChange = onKeepAll,
            )
        }
        if (!keepAll) {
            ApkCard(AppSpace.space12) {
                ApkBadgeFlow {
                    buckets.forEach { b ->
                        val sel = b.code in selected
                        PillChip(
                            label = "${b.code} (${b.entryCount})",
                            selected = sel,
                            onClick = { onSelected(if (sel) selected - b.code else selected + b.code) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ResObfuscateToolPanel(
    profile: ApkResourceProfile,
    env: ToolEnv,
    onExecute: (ApkResObfuscateOptions) -> Unit,
) {
    var rootDir by remember { mutableStateOf("r") }
    var keepTypes by remember { mutableStateOf(ApkResObfuscateOptions.DEFAULT_KEEP_TYPES) }
    var keepPrefixes by remember {
        mutableStateOf(ApkResObfuscateOptions.DEFAULT_KEEP_PREFIXES.joinToString(", "))
    }
    val typeChoices = listOf("mipmap", "raw", "font", "xml", "drawable", "layout", "anim", "color")
    ToolkitToolScaffold(
        env = env,
        actionButton = {
            RunToolButton(
                enabled = !env.running && profile.hasTableBlock && rootDir.isNotBlank(),
                icon = Icons.Rounded.Shield,
                labelRes = R.string.apk_toolkit_run_obf,
            ) {
                onExecute(
                    ApkResObfuscateOptions(
                        rootDir = rootDir.trim().ifBlank { "r" },
                        keepTypes = keepTypes,
                        keepNamePrefixes = keepPrefixes
                            .split(',', '，', ';')
                            .map(String::trim)
                            .filter(String::isNotEmpty),
                    ),
                )
            }
        },
    ) {
        item(key = "obf_form") {
            ApkCard {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                    OutlinedTextField(
                        value = rootDir,
                        onValueChange = { rootDir = it.filter { c -> c.isLetterOrDigit() || c == '_' } },
                        label = { Text(stringResource(R.string.apk_toolkit_obf_root)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(R.string.apk_toolkit_obf_keep_types),
                        style = apkStyle(AppText.CAPTION1, emphasized = true),
                        color = AppTheme.colorScheme.onSurfaceVariant,
                    )
                    ApkBadgeFlow {
                        typeChoices.forEach { t ->
                            val kept = t in keepTypes
                            PillChip(
                                label = t,
                                selected = kept,
                                onClick = { keepTypes = if (kept) keepTypes - t else keepTypes + t },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = keepPrefixes,
                        onValueChange = { keepPrefixes = it },
                        label = { Text(stringResource(R.string.apk_toolkit_obf_keep_prefixes)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun XmlTranslateToolPanel(
    apkFile: File,
    hasTableBlock: Boolean,
    env: ToolEnv,
    onSave: (Map<String, Map<Int, String>>) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    var loading by remember(apkFile.path) { mutableStateOf(true) }
    var snapshot by remember(apkFile.path) { mutableStateOf<ApkStringTableSnapshot?>(null) }
    var loadErr by remember(apkFile.path) { mutableStateOf<String?>(null) }
    var qualifiers by remember(apkFile.path) { mutableStateOf(listOf("")) }
    var selectedQualifier by remember(apkFile.path) { mutableStateOf("") }
    var query by remember(apkFile.path) { mutableStateOf("") }
    var onlyModified by remember(apkFile.path) { mutableStateOf(false) }
    val editsByKey = remember(apkFile.path) { mutableStateMapOf<Pair<String, Int>, String>() }
    var editingEntry by remember { mutableStateOf<ApkStringEntry?>(null) }
    var showAddLocale by remember { mutableStateOf(false) }

    LaunchedEffect(apkFile.path) {
        if (!hasTableBlock) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        ApkXmlEditorEngine.loadStringTable(apkFile)
            .onSuccess {
                snapshot = it
                qualifiers = it.qualifiers
                selectedQualifier = it.qualifiers.firstOrNull().orEmpty()
            }
            .onFailure { loadErr = it.message }
        loading = false
    }
    val localeEdits = remember(selectedQualifier, editsByKey.toMap()) {
        editsByKey.entries
            .filter { it.key.first == selectedQualifier }
            .associate { it.key.second to it.value }
    }
    val filtered = remember(snapshot, selectedQualifier, query, onlyModified, localeEdits) {
        val q = query.trim()
        snapshot?.entries.orEmpty().filter { e ->
            val v = localeEdits[e.resourceId] ?: e.valuesByQualifier[selectedQualifier] ?: ""
            (!onlyModified || e.resourceId in localeEdits) &&
                (
                    q.isEmpty() ||
                        e.name.contains(q, ignoreCase = true) ||
                        e.defaultValue.contains(q, ignoreCase = true) ||
                        v.contains(q, ignoreCase = true)
                    )
        }
    }
    if (loading) {
        ApkStatusPanel(loading = true, message = stringResource(R.string.apk_toolkit_loading))
        return
    }
    if (!hasTableBlock || loadErr != null || snapshot == null) {
        ApkStatusPanel(loading = false, message = loadErr ?: stringResource(R.string.apk_toolkit_no_arsc))
        return
    }

    ToolkitToolScaffold(
        env = env,
        bottomBar = if (editsByKey.isNotEmpty()) {
            {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(currentSurfaceColor(SurfaceLevel.PAGE))
                        .padding(horizontal = env.sideMargin, vertical = AppSpace.space10),
                ) {
                    Button(
                        enabled = !env.running,
                        onClick = {
                            onSave(
                                editsByKey.entries
                                    .groupBy { it.key.first }
                                    .mapValues { (_, r) -> r.associate { it.key.second to it.value } },
                            )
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
        } else {
            null
        },
    ) {
        item(key = "tr_locales") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                qualifiers.forEach { qual ->
                    val modCount = editsByKey.keys.count { it.first == qual }
                    PillChip(
                        label = qual.ifBlank { stringResource(R.string.apk_toolkit_tr_default) },
                        selected = selectedQualifier == qual,
                        onClick = { selectedQualifier = qual },
                        count = modCount.takeIf { it > 0 },
                    )
                }
                PillChip(
                    label = stringResource(R.string.apk_toolkit_tr_add_locale),
                    onClick = { showAddLocale = true },
                    icon = Icons.Rounded.Add,
                )
            }
        }
        item(key = "tr_search") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OrigamiSearchField(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = stringResource(R.string.apk_toolkit_tr_search_hint),
                    modifier = Modifier.weight(1f),
                )
                PillChip(
                    label = stringResource(R.string.apk_toolkit_tr_only_modified, localeEdits.size),
                    selected = onlyModified,
                    onClick = { onlyModified = !onlyModified },
                )
            }
        }
        items(filtered, key = { it.resourceId }) { entry ->
            val modified = entry.resourceId in localeEdits
            val displayVal = localeEdits[entry.resourceId] ?: entry.valuesByQualifier[selectedQualifier] ?: ""
            ApkCard(padding = AppSpace.space12, onClick = { editingEntry = entry }) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space3)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = entry.name,
                            style = apkStyle(AppText.CAPTION2, emphasized = true, mono = true),
                            color = if (modified) scheme.primary else scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (modified) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(AppShapes.Full)
                                    .background(scheme.primary),
                            )
                        }
                    }
                    if (selectedQualifier.isNotEmpty() &&
                        entry.defaultValue.isNotEmpty() &&
                        entry.defaultValue != displayVal
                    ) {
                        Text(
                            text = entry.defaultValue,
                            style = apkStyle(AppText.CAPTION2),
                            color = scheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = displayVal.ifEmpty { "—" },
                        style = apkStyle(AppText.SUBHEADLINE),
                        color = if (displayVal.isEmpty()) scheme.onSurfaceVariant else scheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    editingEntry?.let { entry ->
        val orig = entry.valuesByQualifier[selectedQualifier] ?: ""
        var draft by remember(entry.resourceId, selectedQualifier) {
            mutableStateOf(localeEdits[entry.resourceId] ?: orig)
        }
        val key = selectedQualifier to entry.resourceId
        AlertDialog(
            onDismissRequest = { editingEntry = null },
            title = {
                Text(
                    text = entry.name,
                    style = apkStyle(AppText.SUBHEADLINE, emphasized = true, mono = true),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    if (selectedQualifier.isNotEmpty() && entry.defaultValue.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.apk_toolkit_tr_default_val, entry.defaultValue),
                            style = apkStyle(AppText.CAPTION1),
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
                        if (draft == orig) editsByKey.remove(key) else editsByKey[key] = draft
                        editingEntry = null
                    },
                ) {
                    Text(stringResource(R.string.common_save))
                }
            },
            dismissButton = {
                Row {
                    if (key in editsByKey) {
                        TextButton(
                            onClick = {
                                editsByKey.remove(key)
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
    if (showAddLocale) {
        var newQual by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddLocale = false },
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
                    enabled = newQual.trim().isNotEmpty() &&
                        runCatching { ApkXmlEditorEngine.parseTargetResConfig(newQual) }.isSuccess,
                    onClick = {
                        val cleaned = ApkXmlEditorEngine.normalizeResourceQualifier(newQual)
                        if (cleaned.isNotEmpty()) {
                            if (cleaned !in qualifiers) qualifiers = qualifiers + cleaned
                            selectedQualifier = cleaned
                        }
                        showAddLocale = false
                    },
                ) {
                    Text(stringResource(R.string.common_add))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddLocale = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun XmlBatchReplaceToolPanel(
    apkFile: File,
    env: ToolEnv,
    onExecute: (ApkXmlBatchReplaceOptions) -> Unit,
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
    var previewJob by remember { mutableStateOf<Job?>(null) }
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
    val canRun = !env.running && findText.isNotEmpty() && (includeArsc || includeResXml || includeManifest)

    ToolkitToolScaffold(env = env, errorOverride = previewError ?: env.error) {
        item(key = "rep_form") {
            ApkCard {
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
                    ApkBadgeFlow(spacing = AppSpace.space8) {
                        PillChip(
                            label = stringResource(R.string.apk_toolkit_rep_regex),
                            selected = useRegex,
                            onClick = {
                                useRegex = !useRegex
                                preview = null
                            },
                        )
                        PillChip(
                            label = stringResource(R.string.apk_toolkit_rep_ignore_case),
                            selected = ignoreCase,
                            onClick = {
                                ignoreCase = !ignoreCase
                                preview = null
                            },
                        )
                    }
                    Text(
                        text = stringResource(R.string.apk_toolkit_rep_scope),
                        style = apkStyle(AppText.CAPTION1, emphasized = true),
                        color = scheme.onSurfaceVariant,
                    )
                    ApkBadgeFlow(spacing = AppSpace.space8) {
                        PillChip(
                            label = stringResource(R.string.apk_toolkit_rep_scope_arsc),
                            selected = includeArsc,
                            onClick = {
                                includeArsc = !includeArsc
                                preview = null
                            },
                        )
                        PillChip(
                            label = stringResource(R.string.apk_toolkit_rep_scope_res),
                            selected = includeResXml,
                            onClick = {
                                includeResXml = !includeResXml
                                preview = null
                            },
                        )
                        PillChip(
                            label = stringResource(R.string.apk_toolkit_rep_scope_manifest),
                            selected = includeManifest,
                            onClick = {
                                includeManifest = !includeManifest
                                preview = null
                            },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        FilledTonalButton(
                            enabled = canRun && previewJob == null,
                            shape = AppShapes.Full,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (previewJob == null) {
                                    previewJob = scope.launch {
                                        previewError = null
                                        try {
                                            ApkXmlEditorEngine.previewBatchReplace(apkFile, options)
                                                .onSuccess { if (options == currentOpts()) preview = it }
                                                .onFailure {
                                                    if (options == currentOpts()) previewError = it.message
                                                }
                                        } finally {
                                            if (previewJob === coroutineContext[Job]) previewJob = null
                                        }
                                    }
                                }
                            },
                        ) {
                            if (previewJob != null) {
                                LoadingIndicator(Modifier.size(16.dp))
                            } else {
                                Text(stringResource(R.string.apk_toolkit_rep_preview), maxLines = 1)
                            }
                        }
                        Button(
                            enabled = canRun,
                            shape = AppShapes.Full,
                            modifier = Modifier.weight(1f),
                            onClick = { onExecute(currentOpts()) },
                        ) {
                            Text(stringResource(R.string.apk_toolkit_rep_apply), maxLines = 1)
                        }
                    }
                }
            }
        }
        preview?.let { p ->
            item(key = "rep_prev_hdr") {
                Text(
                    text = if (p.totalReplacements > 0) {
                        stringResource(
                            R.string.apk_toolkit_rep_preview_summary,
                            p.totalReplacements,
                            p.affectedSources,
                        )
                    } else {
                        stringResource(R.string.apk_toolkit_rep_no_matches)
                    },
                    style = apkStyle(AppText.CAPTION1, emphasized = true),
                    color = if (p.totalReplacements > 0) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = AppSpace.space4),
                )
            }
            itemsIndexed(p.hits.take(60), key = { idx, hit -> "$idx:${hit.source}:${hit.key}" }) { _, hit ->
                ApkCard(AppSpace.space12) {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space3)) {
                        Text(
                            text = "${hit.source} · ${hit.key}",
                            style = apkStyle(AppText.CAPTION2, mono = true),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                        )
                        Text(
                            text = hit.before,
                            style = apkStyle(AppText.CAPTION1).copy(textDecoration = TextDecoration.LineThrough),
                            color = AppTheme.status.destructive,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = hit.after,
                            style = apkStyle(AppText.CAPTION1, emphasized = true),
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

@Composable
private fun PageAlignChips(pageAlign: Int, onChange: (Int) -> Unit) = ApkBadgeFlow(spacing = AppSpace.space8) {
    PillChip(
        label = stringResource(R.string.apk_toolkit_align_4k),
        selected = pageAlign == 4096,
        onClick = { onChange(4096) },
    )
    PillChip(
        label = stringResource(R.string.apk_toolkit_align_16k),
        selected = pageAlign == 16384,
        onClick = { onChange(16384) },
    )
}

@Composable
private fun SigningKeyStrip(profile: ApkSigningProfile?, onManage: () -> Unit) {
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
        Icon(
            imageVector = Icons.Rounded.Key,
            contentDescription = null,
            tint = scheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = "${stringResource(R.string.apk_toolkit_signing_key)} · ${profile?.name ?: "—"}",
            style = apkStyle(AppText.FOOTNOTE, emphasized = true),
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = stringResource(R.string.apk_toolkit_manage_keys),
            style = apkStyle(AppText.CAPTION1, emphasized = true),
            color = scheme.primary,
        )
    }
}

@Composable
private fun ToolkitErrorBanner(message: String) = Row(
    modifier = Modifier
        .fillMaxWidth()
        .clip(AppShapes.Lg)
        .background(AppTheme.status.destructive.copy(alpha = 0.14f))
        .padding(AppSpace.space12),
    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(
        imageVector = Icons.Rounded.WarningAmber,
        contentDescription = null,
        tint = AppTheme.status.destructive,
        modifier = Modifier.size(18.dp),
    )
    Text(message, style = apkStyle(AppText.CAPTION1), color = AppTheme.colorScheme.onSurface)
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
    val pct = if (outcome.originalBytes > 0L) diff * 100.0 / outcome.originalBytes else 0.0
    val deltaText = when {
        diff < 0L -> "-${FileFormatters.formatBytes(-diff)}, ${String.format(Locale.ROOT, "%.1f%%", pct)}"
        diff > 0L -> "+${FileFormatters.formatBytes(diff)}"
        else -> "0 B"
    }
    val statLine = when (tool) {
        ApkToolkitTool.SIGN -> outcome.detailLines.joinToString(" · ")
        ApkToolkitTool.OPTIMIZE -> stringResource(
            R.string.apk_toolkit_stat_opt,
            outcome.primaryCount,
            outcome.secondaryCount,
        )
        ApkToolkitTool.DEDUP -> stringResource(
            R.string.apk_toolkit_stat_dedup,
            outcome.primaryCount,
            outcome.secondaryCount,
        )
        ApkToolkitTool.RES_SHRINK -> stringResource(
            R.string.apk_toolkit_stat_shrink,
            outcome.primaryCount,
            outcome.secondaryCount,
        )
        ApkToolkitTool.RES_OBFUSCATE -> stringResource(
            R.string.apk_toolkit_stat_obf,
            outcome.primaryCount,
            outcome.secondaryCount,
        )
        ApkToolkitTool.RES_DEOBFUSCATE -> stringResource(
            R.string.apk_toolkit_stat_deobf,
            outcome.primaryCount,
        )
        ApkToolkitTool.XML_TRANSLATE -> stringResource(
            R.string.apk_toolkit_stat_tr,
            outcome.primaryCount,
        )
        ApkToolkitTool.XML_BATCH_REPLACE -> stringResource(
            R.string.apk_toolkit_stat_rep,
            outcome.primaryCount,
            outcome.secondaryCount,
        )
        ApkToolkitTool.HUB -> ""
    }
    ApkCard {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = AppTheme.status.success,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = outcome.outputFile.name,
                    style = apkStyle(AppText.SUBHEADLINE, emphasized = true),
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
                style = apkStyle(AppText.CAPTION1, emphasized = true),
                color = if (diff <= 0L) AppTheme.status.success else scheme.onSurfaceVariant,
            )
            if (statLine.isNotBlank()) {
                Text(statLine, style = apkStyle(AppText.CAPTION1), color = scheme.onSurfaceVariant)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                val cp = PaddingValues(horizontal = AppSpace.space10, vertical = AppSpace.space6)
                ApkResultAction(
                    labelRes = R.string.apk_install_btn,
                    icon = Icons.Rounded.InstallMobile,
                    cp = cp,
                    modifier = Modifier.weight(1f),
                    style = 0,
                    onClick = onInstall,
                )
                ApkResultAction(
                    labelRes = R.string.apk_analyze_btn,
                    icon = Icons.Rounded.Analytics,
                    cp = cp,
                    modifier = Modifier.weight(1f),
                    style = 1,
                    onClick = onAnalyze,
                )
                ApkResultAction(
                    labelRes = R.string.apk_toolkit_result_locate,
                    icon = Icons.Rounded.FolderOpen,
                    cp = cp,
                    modifier = Modifier.weight(1f),
                    style = 2,
                    onClick = onLocate,
                )
            }
        }
    }
}

@Composable
private fun ApkResultAction(
    labelRes: Int,
    icon: ImageVector,
    cp: PaddingValues,
    modifier: Modifier,
    style: Int,
    onClick: () -> Unit,
) {
    val body: @Composable RowScope.() -> Unit = {
        Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(AppSpace.space4))
        Text(stringResource(labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    when (style) {
        0 -> Button(onClick = onClick, modifier = modifier, shape = AppShapes.Full, contentPadding = cp, content = body)
        1 -> FilledTonalButton(
            onClick = onClick,
            modifier = modifier,
            shape = AppShapes.Full,
            contentPadding = cp,
            content = body,
        )
        else -> OutlinedButton(
            onClick = onClick,
            modifier = modifier,
            shape = AppShapes.Full,
            contentPadding = cp,
            content = body,
        )
    }
}
