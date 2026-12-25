package com.origami.files.ui.screens.preview

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.res.stringResource
import com.origami.files.R
import com.origami.files.i18n.AppStrings

import android.content.Intent
import androidx.core.net.toUri
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.origami.files.data.FileItem
import com.origami.files.data.MarkdownHtmlRenderer
import com.origami.files.data.MarkdownThemeColors
import com.origami.files.data.TextPreview
import com.origami.files.data.readForcedTextPreview
import com.origami.files.data.readTextPreview
import com.origami.files.data.saveLocalText
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.RootRepository
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.CompactText
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicReference

@Composable
fun CodeTextPreviewScreen(
    item: FileItem,
    remoteFiles: RemoteFiles,
    rootRepository: RootRepository,
    forcePreview: Boolean = false,
    onSaved: () -> Unit,
    onError: (String) -> Unit,
    onClose: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val scope = rememberCoroutineScope()

    val isMarkdown = remember(item.extension) { MarkdownHtmlRenderer.isMarkdownExtension(item.extension) }

    var editable by remember(item) { mutableStateOf(false) }
    var saving by remember(item) { mutableStateOf(false) }
    var content by remember(item) { mutableStateOf<String?>(null) }
    var editedText by remember(item) { mutableStateOf("") }
    var editing by remember(item) { mutableStateOf(false) }
    var renderMarkdown by remember(item, forcePreview) { mutableStateOf(isMarkdown && !forcePreview) }
    var mdFontScale by remember(item) { mutableFloatStateOf(1.0f) }
    var wrapText by remember { mutableStateOf(true) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var searchNextTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(item, forcePreview) {
        val result = when {
            item.isRemoteSmb && (item.smbConnectionId == null || item.smbRelativePath == null) ->
                Result.failure(IllegalStateException(AppStrings.get(R.string.text_err_remote_expired)))
            item.isRemoteSmb -> {
                val id = requireNotNull(item.smbConnectionId)
                val path = requireNotNull(item.smbRelativePath)
                val repo = remoteFiles[item.remoteProtocol ?: RemoteProtocol.SMB]
                val strict = repo.readTextInMemory(id, path)
                if (strict.isSuccess || !forcePreview) {
                    strict
                } else {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val maxRead = 64 * 1024
                            val buf = ByteArray(maxRead)
                            var filled = 0
                            repo.openRandomAccessProbe(id, path, item.sizeBytes).use { handle ->
                                while (filled < maxRead) {
                                    val n = handle.readAt(filled.toLong(), buf, filled, maxRead - filled)
                                    if (n <= 0) break
                                    filled += n
                                }
                            }
                            TextPreview(
                                text = String(buf, 0, filled, Charsets.UTF_8) +
                                    if (item.sizeBytes > filled) AppStrings.get(R.string.text_forced_truncated)
                                    else AppStrings.get(R.string.text_forced_readonly),
                                editable = false,
                            )
                        }
                    }
                }
            }
            item.isRootProtected -> {
                val strict = rootRepository.readTextFile(item.path)
                if (strict.isSuccess || !forcePreview) {
                    strict
                } else {
                    rootRepository.readFileBytes(item.path, maxBytes = 512 * 1024).mapCatching { bytes ->
                        bytes.inputStream().use { it.readForcedTextPreview() }
                    }
                }
            }
            else -> withContext(Dispatchers.IO) {
                runCatching {
                    File(item.path).inputStream().use {
                        if (forcePreview) it.readForcedTextPreview() else it.readTextPreview()
                    }
                }
            }
        }
        result.onSuccess {
            content = it.text
            editable = it.editable && item.zipContainerPath == null && !item.isVirtualZipEntry
        }.onFailure { content = AppStrings.get(R.string.text_read_failed, it.message ?: AppStrings.get(R.string.text_read_failed_short)) }
    }

    // Bound the work of each lazy row even for minified files with a single huge line.
    val lines = remember(content) { content?.lines().orEmpty() }
    val rows = remember(lines) {
        buildList {
            lines.forEachIndexed { index, line ->
                if (line.length <= 2048) add((index + 1) to line)
                else line.chunked(2048).forEachIndexed { part, chunk ->
                    add((if (part == 0) index + 1 else null) to chunk)
                }
            }
        }
    }
    val keywordColor = if (isDark) AppAccents.darkKeyword else AppAccents.lightKeyword
    val stringColor = if (isDark) AppAccents.darkString else AppAccents.lightString
    val commentColor = if (isDark) AppAccents.darkComment else AppAccents.lightComment
    val numberColor = if (isDark) AppAccents.darkNumber else AppAccents.lightNumber

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpace.space16, vertical = AppSpace.space10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
        ) {
            GlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.common_back),
                onClick = onClose,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = AppText.HEADLINE.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                Text(
                    text = if (isMarkdown && renderMarkdown && !editing) {
                        stringResource(R.string.md_subtitle_rendered, lines.size)
                    } else {
                        stringResource(R.string.text_lines_fmt, lines.size, item.extension.uppercase().ifBlank { "TXT" })
                    },
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isMarkdown && !editing) {
                GlassCircleButton(
                    icon = if (renderMarkdown) Icons.Rounded.Code else Icons.AutoMirrored.Rounded.Article,
                    contentDescription = stringResource(if (renderMarkdown) R.string.md_mode_source_cd else R.string.md_mode_render_cd),
                    active = renderMarkdown,
                    onClick = { renderMarkdown = !renderMarkdown },
                )
            }
            if (!editing) {
                GlassCircleButton(
                    icon = Icons.Rounded.Search,
                    contentDescription = stringResource(R.string.text_find_cd),
                    active = searchOpen,
                    onClick = {
                        searchOpen = !searchOpen
                        if (!searchOpen) query = ""
                    },
                )
            }
            if (!editing && !(isMarkdown && renderMarkdown)) {
                GlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.WrapText,
                    contentDescription = stringResource(R.string.text_wrap_cd),
                    active = wrapText,
                    onClick = { wrapText = !wrapText },
                )
            }
            GlassCircleButton(
                icon = if (editing) Icons.Rounded.Save else Icons.Rounded.Edit,
                contentDescription = stringResource(if (!editable) R.string.text_readonly_cd else if (editing) R.string.common_save else R.string.common_edit),
                enabled = editable && !saving,
                active = editing,
                onClick = {
                    if (!editable || saving) return@GlassCircleButton
                    if (editing) {
                        val original = content ?: return@GlassCircleButton
                        val snapshot = editedText
                        saving = true
                        scope.launch {
                            val saveResult = when {
                                item.isRemoteSmb && item.smbConnectionId != null && item.smbRelativePath != null -> {
                                    remoteFiles[item.remoteProtocol ?: RemoteProtocol.SMB].writeTextRemote(item.smbConnectionId, item.smbRelativePath, snapshot)
                                }
                                item.isRootProtected -> {
                                    rootRepository.writeTextFile(item.path, snapshot)
                                }
                                else -> withContext(Dispatchers.IO) {
                                    runCatching { saveLocalText(File(item.path), original, snapshot) }
                                }
                            }
                            saving = false
                            saveResult.onSuccess {
                                content = snapshot
                                editing = false
                                onSaved()
                            }.onFailure { err ->
                                onError(AppStrings.get(R.string.text_save_failed, err.message ?: AppStrings.get(R.string.common_unknown_error)))
                            }
                        }
                    } else {
                        editedText = content.orEmpty()
                        editing = true
                    }
                },
            )
        }

        if (searchOpen && !editing) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.text_find_placeholder)) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { searchNextTick++ }) {
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null)
                            }
                        }
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Rounded.Close, stringResource(R.string.common_clear))
                            }
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { searchNextTick++ }),
                singleLine = true,
                shape = AppShapes.Md,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space16, vertical = AppSpace.space6),
            )
        }

        when {
            content == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingIndicator()
                }
            }
            editing -> {
                OutlinedTextField(
                    value = editedText,
                    readOnly = saving,
                    onValueChange = { editedText = it },
                    textStyle = AppText.FOOTNOTE.style(fontFamily = FontFamily.Monospace).copy(
                        fontSize = CompactText.code,
                        lineHeight = CompactText.codeLineHeight,
                        color = scheme.onSurface,
                    ),
                    shape = AppShapes.Lg,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(AppSpace.space16),
                )
            }
            isMarkdown && renderMarkdown -> {
                val baseDir = remember(item) {
                    if (!item.isRemoteSmb && !item.isRootProtected && item.zipContainerPath == null && !item.isVirtualZipEntry) {
                        File(item.path).parentFile
                    } else {
                        null
                    }
                }
                MarkdownRenderedContent(
                    markdown = content.orEmpty(),
                    fontScale = mdFontScale,
                    onFontScaleChange = { mdFontScale = it },
                    searchQuery = if (searchOpen) query else "",
                    searchNextTick = searchNextTick,
                    baseDirectory = baseDir,
                    keywordColor = keywordColor,
                    stringColor = stringColor,
                    commentColor = commentColor,
                    numberColor = numberColor,
                )
            }
            else -> {
                val hScroll = rememberScrollState()
                val listState = rememberLazyListState()
                val matches = remember(query, rows) {
                    if (query.isBlank()) emptyList() else rows.indices.filter { rows[it].second.contains(query, true) }
                }
                var selected by remember(query, rows) { mutableIntStateOf(-1) }
                LaunchedEffect(matches, searchNextTick) {
                    if (matches.isNotEmpty()) {
                        selected = (selected + 1) % matches.size
                        listState.scrollToItem(matches[selected])
                        hScroll.scrollTo(0)
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(currentSurfaceColor(SurfaceLevel.CARD))
                        .then(if (!wrapText) Modifier.horizontalScroll(hScroll) else Modifier)
                        .padding(vertical = AppSpace.space10),
                ) {
                    itemsIndexed(rows) { _, (lineNumber, rawLine) ->
                        val isMatch = query.isNotBlank() && rawLine.contains(query, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isMatch) scheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
                                .padding(horizontal = AppSpace.space12, vertical = AppSpace.space1),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = (lineNumber?.toString() ?: "").padStart(3, ' '),
                                fontFamily = FontFamily.Monospace,
                                fontSize = CompactText.lineNumber,
                                lineHeight = CompactText.codeLineHeight,
                                color = scheme.onSurfaceVariant.copy(alpha = 0.55f),
                            )
                            Spacer(Modifier.width(AppSpace.space12))
                            Text(
                                text = highlightLine(
                                    line = rawLine,
                                    ext = item.extension,
                                    keywordColor = keywordColor,
                                    stringColor = stringColor,
                                    commentColor = commentColor,
                                    numberColor = numberColor,
                                ),
                                fontFamily = FontFamily.Monospace,
                                fontSize = CompactText.code,
                                lineHeight = CompactText.codeLineHeight,
                                color = scheme.onSurface,
                                softWrap = wrapText,
                            )
                        }
                    }
                }
            }
        }
    }
}

private val codeKeywords = Regex(
    "\\b(package|import|class|data|object|interface|enum|fun|val|var|return|if|else|when|for|while|true|false|null|private|public|override|suspend|const|def|function|let|const|async|await|struct|impl)\\b",
)
private val stringLiteral = Regex("\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*'")
private val numberLiteral = Regex("\\b\\d+(\\.\\d+)?\\b")

private fun highlightLine(
    line: String,
    ext: String,
    keywordColor: Color,
    stringColor: Color,
    commentColor: Color,
    numberColor: Color,
): AnnotatedString = buildAnnotatedString {
    append(line)
    if (line.length > 1024) return@buildAnnotatedString
    val trimmed = line.trimStart()
    if (ext in setOf("kt", "kts", "java", "js", "ts", "c", "cpp", "rs", "go", "dart") && trimmed.startsWith("//")) {
        addStyle(SpanStyle(color = commentColor), 0, line.length)
        return@buildAnnotatedString
    }
    if (ext in setOf("py", "sh", "yaml", "yml", "toml", "properties") && trimmed.startsWith("#")) {
        addStyle(SpanStyle(color = commentColor), 0, line.length)
        return@buildAnnotatedString
    }
    codeKeywords.findAll(line).forEach { m ->
        addStyle(SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold), m.range.first, m.range.last + 1)
    }
    numberLiteral.findAll(line).forEach { m ->
        addStyle(SpanStyle(color = numberColor), m.range.first, m.range.last + 1)
    }
    stringLiteral.findAll(line).forEach { m ->
        addStyle(SpanStyle(color = stringColor), m.range.first, m.range.last + 1)
    }
}

@Composable
private fun MarkdownRenderedContent(
    markdown: String,
    fontScale: Float,
    onFontScaleChange: (Float) -> Unit,
    searchQuery: String,
    searchNextTick: Int,
    baseDirectory: File?,
    keywordColor: Color,
    stringColor: Color,
    commentColor: Color,
    numberColor: Color,
) {
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val surfaceBg = currentSurfaceColor(SurfaceLevel.CARD)
    val surfaceArgb = surfaceBg.toArgb()

    val themeColors = remember(scheme, isDark, surfaceBg, keywordColor, stringColor, commentColor, numberColor) {
        MarkdownThemeColors(
            isDark = isDark,
            surfaceBg = surfaceBg.toCssHex(),
            cardBg = scheme.surfaceContainerLow.toCssHex(),
            textPrimary = scheme.onSurface.toCssHex(),
            textMuted = scheme.onSurfaceVariant.toCssHex(),
            accent = scheme.primary.toCssHex(),
            border = scheme.outlineVariant.toCssHex(),
            codeBg = scheme.surfaceContainerHigh.toCssHex(),
            codeText = scheme.onSurface.toCssHex(),
            blockquoteBg = scheme.surfaceContainer.toCssHex(),
            tableHeaderBg = scheme.surfaceContainerHighest.toCssHex(),
            tableStripeBg = scheme.surfaceContainerLowest.toCssHex(),
            keywordColor = keywordColor.toCssHex(),
            stringColor = stringColor.toCssHex(),
            commentColor = commentColor.toCssHex(),
            numberColor = numberColor.toCssHex(),
        )
    }

    // Parse & resolve local image files on Dispatchers.IO; fontScale changes apply via WebView textZoom
    // without re-parsing Markdown, re-reading images, or losing the user's scroll position.
    val rendered by produceState<MarkdownHtmlRenderer.RenderedMarkdown?>(
        initialValue = null,
        markdown,
        themeColors,
        baseDirectory,
    ) {
        value = withContext(Dispatchers.IO) {
            MarkdownHtmlRenderer.renderDocument(
                markdown = markdown,
                theme = themeColors,
                fontScale = 1.0f,
                baseDirectory = baseDirectory,
            )
        }
    }
    val localImagesRef = remember { AtomicReference<Map<String, MarkdownHtmlRenderer.LocalImageResource>>(emptyMap()) }
    val currentHtmlRef = remember { AtomicReference<String>("") }
    val loadState = remember {
        object {
            var lastLoadedHtml: String? = null
            var docVersion: Int = 0
            var lastQuery: String = ""
            var lastNextTick: Int = 0
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(surfaceBg),
    ) {
        val currentDoc = rendered
        if (currentDoc == null) {
            LoadingIndicator(modifier = Modifier.align(Alignment.Center))
        } else {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        setBackgroundColor(surfaceArgb)
                        settings.apply {
                            javaScriptEnabled = false
                            allowFileAccess = false
                            allowContentAccess = false
                            @Suppress("DEPRECATION")
                            allowFileAccessFromFileURLs = false
                            @Suppress("DEPRECATION")
                            allowUniversalAccessFromFileURLs = false
                            // Network isolation is enforced unconditionally by shouldInterceptRequest below
                            // so our virtual origin document & local images stream zero-copy without Base64 bloat.
                            blockNetworkLoads = false
                            blockNetworkImage = false
                            cacheMode = WebSettings.LOAD_NO_CACHE
                            setSupportZoom(true)
                            builtInZoomControls = true
                            displayZoomControls = false
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            textZoom = (fontScale * 100f).toInt().coerceIn(75, 175)
                            defaultTextEncodingName = "UTF-8"
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): WebResourceResponse? {
                                val uri = request?.url ?: return blockedResponse()
                                val schemeStr = uri.scheme?.lowercase()
                                val url = uri.toString()

                                // Allow about:blank (onRelease cleanup) and sanitized inline data:image/* URIs
                                if (url == "about:blank" || schemeStr == "data") {
                                    return null
                                }

                                // Serve the rendered Markdown HTML directly from RAM (avoids data: URL size limits)
                                if (uri.host == MarkdownHtmlRenderer.VIRTUAL_HOST &&
                                    uri.path?.startsWith("/doc/") == true
                                ) {
                                    val htmlBytes = currentHtmlRef.get().toByteArray(Charsets.UTF_8)
                                    return WebResourceResponse(
                                        "text/html",
                                        "UTF-8",
                                        200,
                                        "OK",
                                        mapOf("Cache-Control" to "no-store"),
                                        ByteArrayInputStream(htmlBytes),
                                    )
                                }

                                // Stream whitelisted local images directly from disk within baseDirectory
                                if (url.startsWith(MarkdownHtmlRenderer.VIRTUAL_IMAGE_PREFIX)) {
                                    val id = url.removePrefix(MarkdownHtmlRenderer.VIRTUAL_IMAGE_PREFIX)
                                        .substringBefore('?')
                                        .substringBefore('#')
                                    val resource = localImagesRef.get()[id]
                                    if (resource != null && resource.file.isFile && resource.file.canRead()) {
                                        val stream = runCatching { FileInputStream(resource.file) }.getOrNull()
                                        if (stream != null) {
                                            return WebResourceResponse(
                                                resource.mimeType,
                                                null,
                                                200,
                                                "OK",
                                                mapOf("Cache-Control" to "no-store"),
                                                stream,
                                            )
                                        }
                                    }
                                    return blockedResponse(404, "Not Found")
                                }

                                // Block every non-whitelisted request offline so zero external traffic occurs
                                return blockedResponse()
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val uri = request?.url ?: return true
                                val urlStr = uri.toString()
                                // Allow in-document heading anchor jumps on our virtual origin
                                if (uri.host == MarkdownHtmlRenderer.VIRTUAL_HOST &&
                                    uri.path?.startsWith("/doc/") == true &&
                                    !uri.fragment.isNullOrEmpty()
                                ) {
                                    return false
                                }
                                if (urlStr.startsWith("#")) {
                                    return false
                                }
                                val schemeStr = uri.scheme?.lowercase()
                                if (schemeStr == "http" || schemeStr == "https" || schemeStr == "mailto") {
                                    runCatching {
                                        val intent = Intent(Intent.ACTION_VIEW, urlStr.toUri()).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        ctx.startActivity(intent)
                                    }
                                }
                                return true
                            }

                            private fun blockedResponse(code: Int = 403, reason: String = "Blocked"): WebResourceResponse =
                                WebResourceResponse(
                                    "text/plain",
                                    "UTF-8",
                                    code,
                                    reason,
                                    emptyMap(),
                                    ByteArrayInputStream(ByteArray(0)),
                                )
                        }
                    }
                },
                update = { webView ->
                    webView.setBackgroundColor(surfaceArgb)
                    val targetZoom = (fontScale * 100f).toInt().coerceIn(75, 175)
                    if (webView.settings.textZoom != targetZoom) {
                        webView.settings.textZoom = targetZoom
                    }
                    localImagesRef.set(currentDoc.localImages)
                    if (loadState.lastLoadedHtml != currentDoc.html) {
                        loadState.lastLoadedHtml = currentDoc.html
                        currentHtmlRef.set(currentDoc.html)
                        loadState.docVersion++
                        webView.loadUrl("${MarkdownHtmlRenderer.VIRTUAL_BASE_URL}doc/${loadState.docVersion}")
                    }
                    if (loadState.lastQuery != searchQuery) {
                        loadState.lastQuery = searchQuery
                        if (searchQuery.isBlank()) {
                            webView.clearMatches()
                        } else {
                            webView.findAllAsync(searchQuery)
                        }
                    }
                    if (loadState.lastNextTick != searchNextTick) {
                        loadState.lastNextTick = searchNextTick
                        if (searchQuery.isNotBlank()) {
                            webView.findNext(true)
                        }
                    }
                },
                onRelease = { webView ->
                    localImagesRef.set(emptyMap())
                    currentHtmlRef.set("")
                    webView.stopLoading()
                    webView.loadUrl("about:blank")
                    webView.clearHistory()
                    webView.removeAllViews()
                    webView.destroy()
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Compact floating font-size control pill (keeps top bar spacious and adjusts textZoom live)
            GlassSurface(
                shape = AppShapes.Full,
                preset = GlassPreset.PILL,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(AppSpace.space16),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    IconButton(
                        onClick = { onFontScaleChange((fontScale - 0.1f).coerceAtLeast(0.75f)) },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TextDecrease,
                            contentDescription = stringResource(R.string.office_font_smaller),
                            tint = scheme.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = "${(fontScale * 100).toInt()}%",
                        style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier
                            .clickable { onFontScaleChange(1.0f) }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                    IconButton(
                        onClick = { onFontScaleChange((fontScale + 0.1f).coerceAtMost(1.7f)) },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TextIncrease,
                            contentDescription = stringResource(R.string.office_font_larger),
                            tint = scheme.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun Color.toCssHex(): String {
    val rgb = toArgb() and 0x00FFFFFF
    return String.format(java.util.Locale.US, "#%06X", rgb)
}
