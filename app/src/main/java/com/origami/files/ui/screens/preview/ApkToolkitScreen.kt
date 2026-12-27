package com.origami.files.ui.screens.preview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.catchingUnlessCancelled
import com.origami.files.data.apk.*
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private enum class ApkToolkitTool(val titleRes: Int, val descRes: Int = 0, val icon: ImageVector? = null, val accent: Color? = null) {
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
    val tool: ApkToolkitTool, val selectedProfile: ApkSigningProfile?, val sideMargin: Dp, val running: Boolean,
    val error: String?, val outcome: ApkToolOutcome?, val onManageKeys: () -> Unit,
    val onInstall: (File) -> Unit, val onAnalyze: (File) -> Unit, val onLocate: (File) -> Unit,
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
    val context = LocalContext.current
    val sideMargin = if (AppTheme.spacing.viewMode.isDesktop) AppSpace.space20 else AppTheme.spacing.mobileSideMargin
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
            loadError = it.message ?: context.getString(R.string.apk_toolkit_err_load_keys)
            loading = false
            return@LaunchedEffect
        }
        prepareLocalApk().onSuccess { (prepared, targetDir) ->
            resolvedItem = prepared
            outputDir = targetDir
            ApkResourceToolsEngine.inspectResourceProfile(File(prepared.path))
                .onSuccess { profile = it }
                .onFailure { loadError = it.message ?: context.getString(R.string.apk_toolkit_err_inspect) }
        }.onFailure { loadError = it.message ?: context.getString(R.string.apk_toolkit_err_prepare) }
        loading = false
    }

    val navigateBack: () -> Unit = { if (!running) { if (activeTool != ApkToolkitTool.HUB) { activeTool = ApkToolkitTool.HUB; actionError = null } else onClose() } }
    BackHandler(enabled = activeTool != ApkToolkitTool.HUB || running) { if (!running) navigateBack() }

    fun execute(tool: ApkToolkitTool, suffix: String, block: suspend (File, File, LoadedSigningKey) -> Result<ApkToolOutcome>) {
        if (running) return
        val dir = outputDir ?: return
        val input = File(resolvedItem.path)
        running = true
        scope.launch {
            try {
                actionError = null; lastOutcome = null
                val key = keystoreManager.loadSigningKey(selectedProfileId).getOrElse {
                    actionError = it.message ?: context.getString(R.string.apk_toolkit_err_load_key)
                    return@launch
                }
                block(input, ApkSigningAndOptimizeEngine.buildOutputFile(dir, item.name, suffix), key)
                    .onSuccess {
                        lastOutcome = tool to it
                        onOutputCreated(it.outputFile)
                    }
                    .onFailure { actionError = it.message ?: context.getString(R.string.apk_toolkit_err_operation_failed) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { actionError = e.message }
            finally { running = false }
        }
    }

    val selectedProfile = signingProfiles.firstOrNull { it.id == selectedProfileId }
    Column(modifier.fillMaxSize().background(currentSurfaceColor(SurfaceLevel.PAGE)).navigationBarsPadding()) {
        SubPageTopBar(stringResource(activeTool.titleRes), navigateBack, sideMargin = sideMargin)
        val p = profile
        when {
            loading -> ApkStatusPanel(true, stringResource(R.string.apk_toolkit_loading))
            loadError != null || p == null -> ApkStatusPanel(false, loadError ?: stringResource(R.string.common_unknown_error))
            else -> {
                val env = ToolEnv(activeTool, selectedProfile, sideMargin, running, actionError, lastOutcome?.takeIf { it.first == activeTool }?.second, { showKeystoreSheet = true }, onInstallOutput, onAnalyzeOutput, onLocateOutput)
                val apkFile = File(resolvedItem.path)
                when (activeTool) {
                    ApkToolkitTool.HUB -> ToolkitHubContent(resolvedItem, item.name, p, selectedProfile, sideMargin, lastOutcome, { showKeystoreSheet = true }, { actionError = null; lastOutcome = null; activeTool = it }, onInstallOutput, onAnalyzeOutput, onLocateOutput)
                    ApkToolkitTool.SIGN -> SignToolPanel(env) { opts -> execute(ApkToolkitTool.SIGN, "signed") { i, o, k -> ApkSigningAndOptimizeEngine.signApk(i, o, k, opts) } }
                    ApkToolkitTool.OPTIMIZE -> OptimizeToolPanel(p, env) { opts -> execute(ApkToolkitTool.OPTIMIZE, "optimized") { i, o, k -> ApkSigningAndOptimizeEngine.optimizeApk(i, o, k, opts) } }
                    ApkToolkitTool.DEDUP -> SimpleToolPanel(
                        env, Icons.Rounded.ContentCopy, R.string.apk_toolkit_run_dedup, p.hasTableBlock && p.duplicateFileCount > 0,
                        when {
                            !p.hasTableBlock -> stringResource(R.string.apk_toolkit_no_arsc)
                            p.duplicateFileCount > 0 -> stringResource(R.string.apk_toolkit_dedup_summary, p.duplicateFileCount, p.duplicateGroupCount, FileFormatters.formatBytes(p.duplicateReclaimableBytes))
                            else -> stringResource(R.string.apk_toolkit_dedup_none)
                        },
                    ) { execute(ApkToolkitTool.DEDUP, "dedup") { i, o, k -> ApkResourceToolsEngine.deduplicateResources(i, o, k) } }
                    ApkToolkitTool.RES_SHRINK -> ResShrinkToolPanel(p, env) { opts -> execute(ApkToolkitTool.RES_SHRINK, "shrunk") { i, o, k -> ApkResourceToolsEngine.shrinkResources(i, o, k, opts) } }
                    ApkToolkitTool.RES_OBFUSCATE -> ResObfuscateToolPanel(p, env) { opts -> execute(ApkToolkitTool.RES_OBFUSCATE, "resobf") { i, o, k -> ApkResourceToolsEngine.obfuscateResources(i, o, k, opts) } }
                    ApkToolkitTool.RES_DEOBFUSCATE -> SimpleToolPanel(
                        env, Icons.Rounded.LockReset, R.string.apk_toolkit_run_deobf, p.hasTableBlock,
                        if (!p.hasTableBlock) stringResource(R.string.apk_toolkit_no_arsc) else stringResource(R.string.apk_toolkit_deobf_summary, p.obfuscatedResCount, p.totalResFiles),
                    ) { execute(ApkToolkitTool.RES_DEOBFUSCATE, "resdeobf") { i, o, k -> ApkResourceToolsEngine.deobfuscateResources(i, o, k) } }
                    ApkToolkitTool.XML_TRANSLATE -> XmlTranslateToolPanel(apkFile, p.hasTableBlock, env) { edits -> execute(ApkToolkitTool.XML_TRANSLATE, "translated") { i, o, k -> ApkXmlEditorEngine.applyTranslations(i, o, k, edits) } }
                    ApkToolkitTool.XML_BATCH_REPLACE -> XmlBatchReplaceToolPanel(apkFile, env) { opts -> execute(ApkToolkitTool.XML_BATCH_REPLACE, "xmlmod") { i, o, k -> ApkXmlEditorEngine.applyBatchReplace(i, o, k, opts) } }
                }
            }
        }
    }
    if (showKeystoreSheet) {
        ApkKeystoreSheet(keystoreManager, signingProfiles, selectedProfileId, { selectedProfileId = it; showKeystoreSheet = false }, { list, id -> signingProfiles = list; if (id != null) selectedProfileId = id }, { showKeystoreSheet = false })
    }
}

@Composable
private fun ToolkitHubContent(
    item: FileItem, displayName: String, profile: ApkResourceProfile, selectedProfile: ApkSigningProfile?,
    sideMargin: Dp, lastOutcome: Pair<ApkToolkitTool, ApkToolOutcome>?, onManageKeys: () -> Unit,
    onSelectTool: (ApkToolkitTool) -> Unit, onInstall: (File) -> Unit, onAnalyze: (File) -> Unit, onLocate: (File) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val groups = listOf(
        R.string.apk_toolkit_group_sign_opt to listOf(ApkToolkitTool.SIGN, ApkToolkitTool.OPTIMIZE, ApkToolkitTool.DEDUP),
        R.string.apk_toolkit_group_res to listOf(ApkToolkitTool.RES_SHRINK, ApkToolkitTool.RES_OBFUSCATE, ApkToolkitTool.RES_DEOBFUSCATE),
        R.string.apk_toolkit_group_xml to listOf(ApkToolkitTool.XML_TRANSLATE, ApkToolkitTool.XML_BATCH_REPLACE),
    )
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = sideMargin, end = sideMargin, top = AppSpace.space4, bottom = AppSpace.space28),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        item(key = "tk_target") {
            ApkCard(AppSpace.space14) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                    FileThumbnail(item = item, size = 48.dp, shape = AppShapes.Md)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
                        Text(displayName, style = apkStyle(AppText.SUBHEADLINE, true), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val meta = FileFormatters.formatBytes(File(item.path).length()) + if (profile.hasTableBlock) " · ${stringResource(R.string.apk_toolkit_profile_meta, profile.totalResFiles, profile.languages.size, profile.defaultStringCount)}" else ""
                        Text(meta, style = apkStyle(AppText.CAPTION2), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        item(key = "tk_signing_bar") { SigningKeyStrip(selectedProfile, onManageKeys) }
        lastOutcome?.let { (tool, out) -> item(key = "tk_last_outcome") { ToolkitResultCard(tool, out, { onInstall(out.outputFile) }, { onAnalyze(out.outputFile) }, { onLocate(out.outputFile) }) } }
        groups.forEach { (headerRes, tools) ->
            item(key = "tk_g_$headerRes") {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space6)) {
                    Text(stringResource(headerRes), style = apkStyle(AppText.CAPTION1, true), color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = AppSpace.space4))
                    GroupedListSection(horizontalMargin = 0.dp) {
                        tools.forEachIndexed { idx, tool ->
                            val value = when (tool) {
                                ApkToolkitTool.DEDUP -> profile.duplicateFileCount.takeIf { it > 0 }?.toString()
                                ApkToolkitTool.RES_DEOBFUSCATE -> profile.obfuscatedResCount.takeIf { it > 0 }?.toString()
                                else -> null
                            }
                            PrismListRow(stringResource(tool.titleRes), subtitle = stringResource(tool.descRes), leadingIcon = tool.icon, leadingPlateColor = tool.accent ?: scheme.primary, value = value, showChevron = true, onClick = { onSelectTool(tool) })
                            if (idx < tools.lastIndex) ListRowDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolkitToolScaffold(
    env: ToolEnv, errorOverride: String? = null, actionButton: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null, body: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        if (env.running) AsyncProgressBanner(stringResource(env.tool.titleRes), stringResource(R.string.apk_toolkit_processing), Modifier.padding(horizontal = env.sideMargin, vertical = AppSpace.space6))
        LazyColumn(
            modifier = if (bottomBar != null) Modifier.weight(1f) else Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = env.sideMargin, vertical = AppSpace.space8),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            item(key = "tk_key") { SigningKeyStrip(env.selectedProfile, env.onManageKeys) }
            body()
            (errorOverride ?: env.error)?.let { err -> item(key = "tk_err") { ToolkitErrorBanner(err) } }
            env.outcome?.let { out -> item(key = "tk_out") { ToolkitResultCard(env.tool, out, { env.onInstall(out.outputFile) }, { env.onAnalyze(out.outputFile) }, { env.onLocate(out.outputFile) }) } }
            if (actionButton != null) item(key = "tk_action") { actionButton() }
        }
        bottomBar?.invoke()
    }
}

@Composable
private fun RunToolButton(enabled: Boolean, icon: ImageVector, labelRes: Int, onClick: () -> Unit) =
    Button(enabled = enabled, onClick = onClick, shape = AppShapes.Full, modifier = Modifier.fillMaxWidth().height(AppSpace.space52)) {
        Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppSpace.space6)); Text(stringResource(labelRes))
    }

@Composable
private fun SimpleToolPanel(env: ToolEnv, icon: ImageVector, labelRes: Int, enabled: Boolean, summary: String, onRun: () -> Unit) =
    ToolkitToolScaffold(env, actionButton = { RunToolButton(!env.running && enabled, icon, labelRes, onRun) }) {
        item(key = "simple_info") { ApkCard { Text(summary, style = apkStyle(AppText.BODY), color = AppTheme.colorScheme.onSurface) } }
    }

@Composable
private fun SignToolPanel(env: ToolEnv, onExecute: (ApkSignOptions) -> Unit) {
    var v1 by remember { mutableStateOf(true) }
    var v2 by remember { mutableStateOf(true) }
    var v3 by remember { mutableStateOf(true) }
    var pageAlign by remember { mutableIntStateOf(16384) }
    ToolkitToolScaffold(env, actionButton = { RunToolButton(!env.running && (v1 || v2 || v3), Icons.Rounded.VerifiedUser, R.string.apk_toolkit_run_sign) { onExecute(ApkSignOptions(v1, v2, v3, pageAlign)) } }) {
        item(key = "sign_opts") {
            ApkCard {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                    Text(stringResource(R.string.apk_toolkit_schemes_label), style = apkStyle(AppText.SUBHEADLINE, true), color = AppTheme.colorScheme.onSurface)
                    ApkBadgeFlow(spacing = AppSpace.space8) { PillChip("v1 (JAR)", v1, { v1 = !v1 }); PillChip("v2", v2, { v2 = !v2 }); PillChip("v3", v3, { v3 = !v3 }) }
                    Text(stringResource(R.string.apk_toolkit_align_label), style = apkStyle(AppText.SUBHEADLINE, true), color = AppTheme.colorScheme.onSurface)
                    PageAlignChips(pageAlign) { pageAlign = it }
                }
            }
        }
    }
}

@Composable
private fun OptimizeToolPanel(profile: ApkResourceProfile, env: ToolEnv, onExecute: (ApkOptimizeOptions) -> Unit) {
    var selectedAbis by remember(profile.abis) { mutableStateOf(profile.abis.toSet()) }
    var recompress by remember { mutableStateOf(true) }
    var stripMeta by remember { mutableStateOf(true) }
    var pageAlign by remember { mutableIntStateOf(16384) }
    ToolkitToolScaffold(env, actionButton = {
        RunToolButton(!env.running, Icons.Rounded.Speed, R.string.apk_toolkit_run_optimize) {
            onExecute(ApkOptimizeOptions(if (selectedAbis.size == profile.abis.size) emptySet() else selectedAbis, recompress, stripMeta, pageAlign))
        }
    }) {
        if (profile.abis.isNotEmpty()) item(key = "opt_abis") {
            ApkCard {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                    Text(stringResource(R.string.apk_toolkit_keep_abis), style = apkStyle(AppText.SUBHEADLINE, true), color = AppTheme.colorScheme.onSurface)
                    ApkBadgeFlow(spacing = AppSpace.space8) {
                        profile.abis.forEach { abi ->
                            val active = abi in selectedAbis
                            PillChip(abi, active, { selectedAbis = if (active && selectedAbis.size > 1) selectedAbis - abi else selectedAbis + abi })
                        }
                    }
                }
            }
        }
        item(key = "opt_switches") {
            GroupedListSection(horizontalMargin = 0.dp) {
                PrismSwitchRow(stringResource(R.string.apk_toolkit_recompress), recompress, { recompress = it })
                ListRowDivider()
                PrismSwitchRow(stringResource(R.string.apk_toolkit_strip_meta), stripMeta, { stripMeta = it })
            }
        }
        item(key = "opt_align") {
            ApkCard {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    Text(stringResource(R.string.apk_toolkit_align_label), style = apkStyle(AppText.CAPTION1, true), color = AppTheme.colorScheme.onSurfaceVariant)
                    PageAlignChips(pageAlign) { pageAlign = it }
                }
            }
        }
    }
}

@Composable
private fun ResShrinkToolPanel(profile: ApkResourceProfile, env: ToolEnv, onExecute: (ApkResShrinkOptions) -> Unit) {
    var keepAllLangs by remember(profile.languages) { mutableStateOf(true) }
    var selectedLangs by remember(profile.languages) { mutableStateOf(profile.languages.map { it.code }.filter { it.startsWith("zh", true) || it.startsWith("en", true) }.toSet()) }
    var keepAllDensities by remember(profile.densities) { mutableStateOf(true) }
    var selectedDensities by remember(profile.densities) { mutableStateOf(profile.densities.map { it.code }.filter { it in setOf("xhdpi", "xxhdpi", "xxxhdpi") }.toSet()) }
    ToolkitToolScaffold(env, actionButton = if (profile.hasTableBlock) ({
        RunToolButton(!env.running && (!keepAllLangs || !keepAllDensities), Icons.Rounded.Compress, R.string.apk_toolkit_run_shrink) {
            onExecute(ApkResShrinkOptions(if (keepAllLangs) null else selectedLangs, if (keepAllDensities) null else selectedDensities))
        }
    }) else null) {
        if (!profile.hasTableBlock) { item(key = "sh_no") { ApkCard { Text(stringResource(R.string.apk_toolkit_no_arsc), color = AppTheme.colorScheme.onSurfaceVariant) } }; return@ToolkitToolScaffold }
        if (profile.languages.isNotEmpty()) item(key = "sh_lang") { ShrinkBucketSection(R.string.apk_toolkit_shrink_langs, profile.languages, keepAllLangs, selectedLangs, { keepAllLangs = it }, { selectedLangs = it }) }
        if (profile.densities.isNotEmpty()) item(key = "sh_dens") { ShrinkBucketSection(R.string.apk_toolkit_shrink_densities, profile.densities, keepAllDensities, selectedDensities, { keepAllDensities = it }, { selectedDensities = it }) }
        item(key = "sh_note") { Text(stringResource(R.string.apk_toolkit_shrink_note), style = apkStyle(AppText.CAPTION2), color = AppTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = AppSpace.space4)) }
    }
}

@Composable
private fun ShrinkBucketSection(labelRes: Int, buckets: List<ApkConfigBucket>, keepAll: Boolean, selected: Set<String>, onKeepAll: (Boolean) -> Unit, onSelected: (Set<String>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
        GroupedListSection(horizontalMargin = 0.dp) { PrismSwitchRow("${stringResource(labelRes)} (${stringResource(R.string.apk_toolkit_keep_all)})", keepAll, onKeepAll) }
        if (!keepAll) ApkCard(AppSpace.space12) {
            ApkBadgeFlow {
                buckets.forEach { b -> val sel = b.code in selected; PillChip("${b.code} (${b.entryCount})", sel, { onSelected(if (sel) selected - b.code else selected + b.code) }) }
            }
        }
    }
}

@Composable
private fun ResObfuscateToolPanel(profile: ApkResourceProfile, env: ToolEnv, onExecute: (ApkResObfuscateOptions) -> Unit) {
    var rootDir by remember { mutableStateOf("r") }
    var keepTypes by remember { mutableStateOf(ApkResObfuscateOptions.DEFAULT_KEEP_TYPES) }
    var keepPrefixes by remember { mutableStateOf(ApkResObfuscateOptions.DEFAULT_KEEP_PREFIXES.joinToString(", ")) }
    val typeChoices = listOf("mipmap", "raw", "font", "xml", "drawable", "layout", "anim", "color")
    ToolkitToolScaffold(env, actionButton = {
        RunToolButton(!env.running && profile.hasTableBlock && rootDir.isNotBlank(), Icons.Rounded.Shield, R.string.apk_toolkit_run_obf) {
            onExecute(ApkResObfuscateOptions(rootDir.trim().ifBlank { "r" }, keepTypes, keepPrefixes.split(',', '，', ';').map(String::trim).filter(String::isNotEmpty)))
        }
    }) {
        item(key = "obf_form") {
            ApkCard {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                    OutlinedTextField(rootDir, { rootDir = it.filter { c -> c.isLetterOrDigit() || c == '_' } }, label = { Text(stringResource(R.string.apk_toolkit_obf_root)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.apk_toolkit_obf_keep_types), style = apkStyle(AppText.CAPTION1, true), color = AppTheme.colorScheme.onSurfaceVariant)
                    ApkBadgeFlow { typeChoices.forEach { t -> val kept = t in keepTypes; PillChip(t, kept, { keepTypes = if (kept) keepTypes - t else keepTypes + t }) } }
                    OutlinedTextField(keepPrefixes, { keepPrefixes = it }, label = { Text(stringResource(R.string.apk_toolkit_obf_keep_prefixes)) }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun XmlTranslateToolPanel(apkFile: File, hasTableBlock: Boolean, env: ToolEnv, onSave: (Map<String, Map<Int, String>>) -> Unit) {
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
        if (!hasTableBlock) { loading = false; return@LaunchedEffect }
        loading = true
        ApkXmlEditorEngine.loadStringTable(apkFile)
            .onSuccess { snapshot = it; qualifiers = it.qualifiers; selectedQualifier = it.qualifiers.firstOrNull().orEmpty() }
            .onFailure { loadErr = it.message }
        loading = false
    }
    val localeEdits = remember(selectedQualifier, editsByKey.toMap()) { editsByKey.entries.filter { it.key.first == selectedQualifier }.associate { it.key.second to it.value } }
    val filtered = remember(snapshot, selectedQualifier, query, onlyModified, localeEdits) {
        val q = query.trim()
        snapshot?.entries.orEmpty().filter { e ->
            val v = localeEdits[e.resourceId] ?: e.valuesByQualifier[selectedQualifier] ?: ""
            (!onlyModified || e.resourceId in localeEdits) && (q.isEmpty() || e.name.contains(q, true) || e.defaultValue.contains(q, true) || v.contains(q, true))
        }
    }
    if (loading) { ApkStatusPanel(true, stringResource(R.string.apk_toolkit_loading)); return }
    if (!hasTableBlock || loadErr != null || snapshot == null) { ApkStatusPanel(false, loadErr ?: stringResource(R.string.apk_toolkit_no_arsc)); return }

    ToolkitToolScaffold(env, bottomBar = if (editsByKey.isNotEmpty()) ({
        Box(Modifier.fillMaxWidth().background(currentSurfaceColor(SurfaceLevel.PAGE)).padding(horizontal = env.sideMargin, vertical = AppSpace.space10)) {
            Button(enabled = !env.running, onClick = { onSave(editsByKey.entries.groupBy { it.key.first }.mapValues { (_, r) -> r.associate { it.key.second to it.value } }) }, shape = AppShapes.Full, modifier = Modifier.fillMaxWidth().height(AppSpace.space48)) {
                Icon(Icons.Rounded.Translate, null, Modifier.size(18.dp)); Spacer(Modifier.width(AppSpace.space6)); Text(stringResource(R.string.apk_toolkit_tr_save, editsByKey.size))
            }
        }
    }) else null) {
        item(key = "tr_locales") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AppSpace.space6), verticalAlignment = Alignment.CenterVertically) {
                qualifiers.forEach { qual ->
                    val modCount = editsByKey.keys.count { it.first == qual }
                    PillChip(qual.ifBlank { stringResource(R.string.apk_toolkit_tr_default) }, selectedQualifier == qual, { selectedQualifier = qual }, count = modCount.takeIf { it > 0 })
                }
                PillChip(stringResource(R.string.apk_toolkit_tr_add_locale), false, { showAddLocale = true }, icon = Icons.Rounded.Add)
            }
        }
        item(key = "tr_search") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8), verticalAlignment = Alignment.CenterVertically) {
                OrigamiSearchField(query, { query = it }, stringResource(R.string.apk_toolkit_tr_search_hint), Modifier.weight(1f))
                PillChip(stringResource(R.string.apk_toolkit_tr_only_modified, localeEdits.size), onlyModified, { onlyModified = !onlyModified })
            }
        }
        items(filtered, key = { it.resourceId }) { entry ->
            val modified = entry.resourceId in localeEdits
            val displayVal = localeEdits[entry.resourceId] ?: entry.valuesByQualifier[selectedQualifier] ?: ""
            ApkCard(AppSpace.space12, { editingEntry = entry }) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space3)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(entry.name, style = apkStyle(AppText.CAPTION2, true, mono = true), color = if (modified) scheme.primary else scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (modified) Box(Modifier.size(7.dp).clip(AppShapes.Full).background(scheme.primary))
                    }
                    if (selectedQualifier.isNotEmpty() && entry.defaultValue.isNotEmpty() && entry.defaultValue != displayVal) {
                        Text(entry.defaultValue, style = apkStyle(AppText.CAPTION2), color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(displayVal.ifEmpty { "—" }, style = apkStyle(AppText.SUBHEADLINE), color = if (displayVal.isEmpty()) scheme.onSurfaceVariant else scheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    editingEntry?.let { entry ->
        val orig = entry.valuesByQualifier[selectedQualifier] ?: ""
        var draft by remember(entry.resourceId, selectedQualifier) { mutableStateOf(localeEdits[entry.resourceId] ?: orig) }
        val key = selectedQualifier to entry.resourceId
        AlertDialog(
            onDismissRequest = { editingEntry = null },
            title = { Text(entry.name, style = apkStyle(AppText.SUBHEADLINE, true, mono = true), maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                    if (selectedQualifier.isNotEmpty() && entry.defaultValue.isNotEmpty()) Text(stringResource(R.string.apk_toolkit_tr_default_val, entry.defaultValue), style = apkStyle(AppText.CAPTION1), color = scheme.onSurfaceVariant)
                    OutlinedTextField(draft, { draft = it }, minLines = 2, maxLines = 6, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton({ if (draft == orig) editsByKey.remove(key) else editsByKey[key] = draft; editingEntry = null }) { Text(stringResource(R.string.common_save)) } },
            dismissButton = { Row { if (key in editsByKey) TextButton({ editsByKey.remove(key); editingEntry = null }) { Text(stringResource(R.string.apk_toolkit_tr_revert)) }; TextButton({ editingEntry = null }) { Text(stringResource(R.string.common_cancel)) } } },
        )
    }
    if (showAddLocale) {
        var newQual by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddLocale = false },
            title = { Text(stringResource(R.string.apk_toolkit_tr_add_locale)) },
            text = { OutlinedTextField(newQual, { newQual = it }, placeholder = { Text(stringResource(R.string.apk_toolkit_tr_add_locale_hint)) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(enabled = newQual.trim().isNotEmpty() && runCatching { ApkXmlEditorEngine.parseTargetResConfig(newQual) }.isSuccess, onClick = {
                    val cleaned = ApkXmlEditorEngine.normalizeResourceQualifier(newQual)
                    if (cleaned.isNotEmpty()) { if (cleaned !in qualifiers) qualifiers = qualifiers + cleaned; selectedQualifier = cleaned }
                    showAddLocale = false
                }) { Text(stringResource(R.string.common_add)) }
            },
            dismissButton = { TextButton({ showAddLocale = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun XmlBatchReplaceToolPanel(apkFile: File, env: ToolEnv, onExecute: (ApkXmlBatchReplaceOptions) -> Unit) {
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
    fun currentOpts() = ApkXmlBatchReplaceOptions(findText, replaceText, useRegex, ignoreCase, includeArsc, includeResXml, includeManifest)
    val options = currentOpts()
    LaunchedEffect(apkFile.path, options) { previewJob?.cancel(); previewJob = null; preview = null; previewError = null }
    val canRun = !env.running && findText.isNotEmpty() && (includeArsc || includeResXml || includeManifest)

    ToolkitToolScaffold(env, errorOverride = previewError ?: env.error) {
        item(key = "rep_form") {
            ApkCard {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
                    OutlinedTextField(findText, { findText = it; preview = null }, label = { Text(stringResource(R.string.apk_toolkit_rep_find)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(replaceText, { replaceText = it; preview = null }, label = { Text(stringResource(R.string.apk_toolkit_rep_replace)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    ApkBadgeFlow(spacing = AppSpace.space8) {
                        PillChip(stringResource(R.string.apk_toolkit_rep_regex), useRegex, { useRegex = !useRegex; preview = null })
                        PillChip(stringResource(R.string.apk_toolkit_rep_ignore_case), ignoreCase, { ignoreCase = !ignoreCase; preview = null })
                    }
                    Text(stringResource(R.string.apk_toolkit_rep_scope), style = apkStyle(AppText.CAPTION1, true), color = scheme.onSurfaceVariant)
                    ApkBadgeFlow(spacing = AppSpace.space8) {
                        PillChip(stringResource(R.string.apk_toolkit_rep_scope_arsc), includeArsc, { includeArsc = !includeArsc; preview = null })
                        PillChip(stringResource(R.string.apk_toolkit_rep_scope_res), includeResXml, { includeResXml = !includeResXml; preview = null })
                        PillChip(stringResource(R.string.apk_toolkit_rep_scope_manifest), includeManifest, { includeManifest = !includeManifest; preview = null })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        FilledTonalButton(enabled = canRun && previewJob == null, shape = AppShapes.Full, modifier = Modifier.weight(1f), onClick = {
                            if (previewJob == null) previewJob = scope.launch {
                                previewError = null
                                try {
                                    ApkXmlEditorEngine.previewBatchReplace(apkFile, options)
                                        .onSuccess { if (options == currentOpts()) preview = it }
                                        .onFailure { if (options == currentOpts()) previewError = it.message }
                                } finally { if (previewJob === coroutineContext[Job]) previewJob = null }
                            }
                        }) { if (previewJob != null) LoadingIndicator(Modifier.size(16.dp)) else Text(stringResource(R.string.apk_toolkit_rep_preview), maxLines = 1) }
                        Button(enabled = canRun, shape = AppShapes.Full, modifier = Modifier.weight(1f), onClick = { onExecute(currentOpts()) }) { Text(stringResource(R.string.apk_toolkit_rep_apply), maxLines = 1) }
                    }
                }
            }
        }
        preview?.let { p ->
            item(key = "rep_prev_hdr") {
                Text(
                    if (p.totalReplacements > 0) stringResource(R.string.apk_toolkit_rep_preview_summary, p.totalReplacements, p.affectedSources) else stringResource(R.string.apk_toolkit_rep_no_matches),
                    style = apkStyle(AppText.CAPTION1, true), color = if (p.totalReplacements > 0) scheme.primary else scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = AppSpace.space4),
                )
            }
            itemsIndexed(p.hits.take(60), key = { idx, hit -> "$idx:${hit.source}:${hit.key}" }) { _, hit ->
                ApkCard(AppSpace.space12) {
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space3)) {
                        Text("${hit.source} · ${hit.key}", style = apkStyle(AppText.CAPTION2, mono = true), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        Text(hit.before, style = apkStyle(AppText.CAPTION1).copy(textDecoration = TextDecoration.LineThrough), color = AppTheme.status.destructive, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(hit.after, style = apkStyle(AppText.CAPTION1, true), color = AppTheme.status.success, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun PageAlignChips(pageAlign: Int, onChange: (Int) -> Unit) = ApkBadgeFlow(spacing = AppSpace.space8) {
    PillChip(stringResource(R.string.apk_toolkit_align_4k), pageAlign == 4096, { onChange(4096) })
    PillChip(stringResource(R.string.apk_toolkit_align_16k), pageAlign == 16384, { onChange(16384) })
}

@Composable
private fun SigningKeyStrip(profile: ApkSigningProfile?, onManage: () -> Unit) {
    val scheme = AppTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(AppShapes.Lg).background(currentSurfaceColor(SurfaceLevel.CARD)).clickable(onClick = onManage).padding(horizontal = AppSpace.space14, vertical = AppSpace.space10),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        Icon(Icons.Rounded.Key, null, tint = scheme.primary, modifier = Modifier.size(18.dp))
        Text("${stringResource(R.string.apk_toolkit_signing_key)} · ${profile?.name ?: "—"}", style = apkStyle(AppText.FOOTNOTE, true), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.apk_toolkit_manage_keys), style = apkStyle(AppText.CAPTION1, true), color = scheme.primary)
    }
}

@Composable
private fun ToolkitErrorBanner(message: String) = Row(
    Modifier.fillMaxWidth().clip(AppShapes.Lg).background(AppTheme.status.destructive.copy(alpha = 0.14f)).padding(AppSpace.space12),
    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(Icons.Rounded.WarningAmber, null, tint = AppTheme.status.destructive, modifier = Modifier.size(18.dp))
    Text(message, style = apkStyle(AppText.CAPTION1), color = AppTheme.colorScheme.onSurface)
}

@Composable
private fun ToolkitResultCard(tool: ApkToolkitTool, outcome: ApkToolOutcome, onInstall: () -> Unit, onAnalyze: () -> Unit, onLocate: () -> Unit) {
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
        ApkToolkitTool.OPTIMIZE -> stringResource(R.string.apk_toolkit_stat_opt, outcome.primaryCount, outcome.secondaryCount)
        ApkToolkitTool.DEDUP -> stringResource(R.string.apk_toolkit_stat_dedup, outcome.primaryCount, outcome.secondaryCount)
        ApkToolkitTool.RES_SHRINK -> stringResource(R.string.apk_toolkit_stat_shrink, outcome.primaryCount, outcome.secondaryCount)
        ApkToolkitTool.RES_OBFUSCATE -> stringResource(R.string.apk_toolkit_stat_obf, outcome.primaryCount, outcome.secondaryCount)
        ApkToolkitTool.RES_DEOBFUSCATE -> stringResource(R.string.apk_toolkit_stat_deobf, outcome.primaryCount)
        ApkToolkitTool.XML_TRANSLATE -> stringResource(R.string.apk_toolkit_stat_tr, outcome.primaryCount)
        ApkToolkitTool.XML_BATCH_REPLACE -> stringResource(R.string.apk_toolkit_stat_rep, outcome.primaryCount, outcome.secondaryCount)
        ApkToolkitTool.HUB -> ""
    }
    ApkCard {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space10)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                Icon(Icons.Rounded.CheckCircle, null, tint = AppTheme.status.success, modifier = Modifier.size(20.dp))
                Text(outcome.outputFile.name, style = apkStyle(AppText.SUBHEADLINE, true), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.weight(1f))
            }
            Text(stringResource(R.string.apk_toolkit_result_size_delta, FileFormatters.formatBytes(outcome.originalBytes), FileFormatters.formatBytes(outcome.outputBytes), deltaText), style = apkStyle(AppText.CAPTION1, true), color = if (diff <= 0L) AppTheme.status.success else scheme.onSurfaceVariant)
            if (statLine.isNotBlank()) Text(statLine, style = apkStyle(AppText.CAPTION1), color = scheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                val cp = PaddingValues(horizontal = AppSpace.space10, vertical = AppSpace.space6)
                ApkResultAction(R.string.apk_install_btn, Icons.Rounded.InstallMobile, cp, Modifier.weight(1f), 0, onInstall)
                ApkResultAction(R.string.apk_analyze_btn, Icons.Rounded.Analytics, cp, Modifier.weight(1f), 1, onAnalyze)
                ApkResultAction(R.string.apk_toolkit_result_locate, Icons.Rounded.FolderOpen, cp, Modifier.weight(1f), 2, onLocate)
            }
        }
    }
}

@Composable
private fun ApkResultAction(labelRes: Int, icon: ImageVector, cp: PaddingValues, modifier: Modifier, style: Int, onClick: () -> Unit) {
    val body: @Composable RowScope.() -> Unit = { Icon(icon, null, Modifier.size(15.dp)); Spacer(Modifier.width(AppSpace.space4)); Text(stringResource(labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis) }
    when (style) { 0 -> Button(onClick, modifier, shape = AppShapes.Full, contentPadding = cp, content = body); 1 -> FilledTonalButton(onClick, modifier, shape = AppShapes.Full, contentPadding = cp, content = body); else -> OutlinedButton(onClick, modifier, shape = AppShapes.Full, contentPadding = cp, content = body) }
}
