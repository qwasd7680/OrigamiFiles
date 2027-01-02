package com.origami.files.ui.screens.preview

import android.content.Intent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.core.net.toUri
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.MarkdownHtmlRenderer
import com.origami.files.data.MarkdownThemeColors
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.RootRepository
import com.origami.files.data.TextPreview
import com.origami.files.data.readForcedTextPreview
import com.origami.files.data.readTextPreview
import com.origami.files.data.saveLocalText
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.components.FilePreviewTopBar
import com.origami.files.ui.components.FloatingZoomPill
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.WebViewHtmlViewer
import com.origami.files.ui.theme.AppAccents
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.CompactText
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    var confirmExit by remember(item) { mutableStateOf(false) }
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
                val connId = checkNotNull(item.smbConnectionId)
                val relPath = checkNotNull(item.smbRelativePath)
                val repo = remoteFiles[item.remoteProtocol ?: RemoteProtocol.SMB]
                val strict = repo.readTextInMemory(connId, relPath)
                if (strict.isSuccess || !forcePreview) {
                    strict
                } else {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val buf = ByteArray(64 * 1024)
                            var filled = 0
                            repo.openRandomAccessProbe(connId, relPath, item.sizeBytes).use { h ->
                                while (filled < buf.size) {
                                    val n = h.readAt(filled.toLong(), buf, filled, buf.size - filled)
                                    if (n <= 0) break
                                    filled += n
                                }
                            }
                            val suffix = if (item.sizeBytes > filled) {
                                AppStrings.get(R.string.text_forced_truncated)
                            } else {
                                AppStrings.get(R.string.text_forced_readonly)
                            }
                            TextPreview(String(buf, 0, filled, Charsets.UTF_8) + suffix, editable = false)
                        }
                    }
                }
            }
            item.isRootProtected -> rootRepository.readTextFile(item.path).let { strict ->
                if (strict.isSuccess || !forcePreview) {
                    strict
                } else {
                    rootRepository.readFileBytes(item.path, 512 * 1024).mapCatching { b ->
                        b.inputStream().use { it.readForcedTextPreview() }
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
        }.onFailure {
            content = AppStrings.get(
                R.string.text_read_failed,
                it.message ?: AppStrings.get(R.string.text_read_failed_short),
            )
        }
    }

    fun requestClose() {
        if (saving) return
        if (editing && editedText != content) confirmExit = true else onClose()
    }

    fun save(closeAfterSave: Boolean) {
        val original = content ?: return
        if (!editing || !editable || saving) return
        val draft = editedText
        confirmExit = false
        saving = true
        scope.launch {
            try {
                val result = when {
                    item.isRemoteSmb && item.smbConnectionId != null && item.smbRelativePath != null ->
                        remoteFiles[item.remoteProtocol ?: RemoteProtocol.SMB]
                            .writeTextRemote(item.smbConnectionId, item.smbRelativePath, draft)
                    item.isRootProtected -> rootRepository.writeTextFile(item.path, draft)
                    else -> withContext(Dispatchers.IO) {
                        runCatching { saveLocalText(File(item.path), original, draft) }
                    }
                }
                result.onSuccess {
                    content = draft
                    editing = false
                    onSaved()
                    if (closeAfterSave) onClose()
                }.onFailure {
                    onError(AppStrings.get(R.string.text_save_failed, it.message ?: AppStrings.get(R.string.common_unknown_error)))
                }
            } finally {
                saving = false
            }
        }
    }

    BackHandler(enabled = editing, onBack = ::requestClose)
    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            shape = AppShapes.Card,
            title = { Text(stringResource(R.string.editor_unsaved)) },
            text = {
                Text(
                    stringResource(R.string.editor_unsaved_body, item.name),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                Button(onClick = { save(closeAfterSave = true) }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirmExit = false
                    onClose()
                }) {
                    Text(stringResource(R.string.editor_discard), color = AppTheme.status.destructive)
                }
                TextButton(onClick = { confirmExit = false }) { Text(stringResource(R.string.editor_continue)) }
            },
        )
    }

    val lines = remember(content) { content?.lines().orEmpty() }
    val rows = remember(lines) {
        buildList {
            lines.forEachIndexed { i, l ->
                if (l.length <= 2048) {
                    add((i + 1) to l)
                } else {
                    l.chunked(2048).forEachIndexed { p, chunk ->
                        add((if (p == 0) i + 1 else null) to chunk)
                    }
                }
            }
        }
    }
    val kwColor = if (isDark) AppAccents.darkKeyword else AppAccents.lightKeyword
    val strColor = if (isDark) AppAccents.darkString else AppAccents.lightString
    val cmtColor = if (isDark) AppAccents.darkComment else AppAccents.lightComment
    val numColor = if (isDark) AppAccents.darkNumber else AppAccents.lightNumber

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(currentSurfaceColor(SurfaceLevel.PAGE))
            .navigationBarsPadding()
            .imePadding(),
    ) {
        FilePreviewTopBar(
            title = item.name,
            onBack = ::requestClose,
            subtitle = if (isMarkdown && renderMarkdown && !editing) {
                stringResource(R.string.md_subtitle_rendered, lines.size)
            } else {
                stringResource(R.string.text_lines_fmt, lines.size, item.extension.uppercase().ifBlank { "TXT" })
            },
            actionCount = when {
                editing -> 1
                isMarkdown && !renderMarkdown -> 4
                else -> 3
            },
            actions = {
                if (isMarkdown && !editing) {
                    GlassCircleButton(
                        icon = if (renderMarkdown) Icons.Rounded.Code else Icons.AutoMirrored.Rounded.Article,
                        contentDescription = stringResource(
                            if (renderMarkdown) R.string.md_mode_source_cd else R.string.md_mode_render_cd,
                        ),
                        onClick = { renderMarkdown = !renderMarkdown },
                        active = renderMarkdown,
                    )
                }
                if (!editing) {
                    GlassCircleButton(
                        icon = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.text_find_cd),
                        onClick = {
                            searchOpen = !searchOpen
                            if (!searchOpen) query = ""
                        },
                        active = searchOpen,
                    )
                }
                if (!editing && !(isMarkdown && renderMarkdown)) {
                    GlassCircleButton(
                        icon = Icons.AutoMirrored.Rounded.WrapText,
                        contentDescription = stringResource(R.string.text_wrap_cd),
                        onClick = { wrapText = !wrapText },
                        active = wrapText,
                    )
                }
                GlassCircleButton(
                    icon = if (editing) Icons.Rounded.Save else Icons.Rounded.Edit,
                    contentDescription = stringResource(
                        when {
                            !editable -> R.string.text_readonly_cd
                            editing -> R.string.common_save
                            else -> R.string.common_edit
                        },
                    ),
                    onClick = {
                        if (!editable || saving) return@GlassCircleButton
                        if (!editing) {
                            editedText = content.orEmpty()
                            editing = true
                            return@GlassCircleButton
                        }
                        save(closeAfterSave = false)
                    },
                    active = editing,
                    enabled = editable && !saving,
                )
            },
        )
        if (searchOpen && !editing) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.text_find_placeholder)) },
                singleLine = true,
                shape = AppShapes.Md,
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        Row {
                            IconButton(onClick = { searchNextTick++ }) {
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.editor_next_match))
                            }
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.common_clear),
                                )
                            }
                        }
                    }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { searchNextTick++ }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space16, vertical = AppSpace.space6),
            )
        }

        when {
            content == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingIndicator()
            }
            editing -> OutlinedTextField(
                value = editedText,
                onValueChange = { editedText = it },
                readOnly = saving,
                shape = AppShapes.Lg,
                textStyle = AppText.FOOTNOTE.style(fontFamily = FontFamily.Monospace).copy(
                    fontSize = CompactText.code,
                    lineHeight = CompactText.codeLineHeight,
                    color = scheme.onSurface,
                ),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(AppSpace.space16),
            )
            isMarkdown && renderMarkdown -> MarkdownRenderedContent(
                markdown = content.orEmpty(),
                fontScale = mdFontScale,
                onFontScaleChange = { mdFontScale = it },
                searchQuery = if (searchOpen) query else "",
                searchNextTick = searchNextTick,
                baseDirectory = remember(item) {
                    if (
                        !item.isRemoteSmb &&
                        !item.isRootProtected &&
                        item.zipContainerPath == null &&
                        !item.isVirtualZipEntry
                    ) {
                        File(item.path).parentFile
                    } else {
                        null
                    }
                },
                keywordColor = kwColor,
                stringColor = strColor,
                commentColor = cmtColor,
                numberColor = numColor,
            )
            else -> {
                val hScroll = rememberScrollState()
                val listState = rememberLazyListState()
                val matches = remember(query, rows) {
                    if (query.isBlank()) {
                        emptyList()
                    } else {
                        rows.indices.filter { rows[it].second.contains(query, ignoreCase = true) }
                    }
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
                    modifier = Modifier
                        .fillMaxSize()
                        .background(currentSurfaceColor(SurfaceLevel.CARD))
                        .then(if (!wrapText) Modifier.horizontalScroll(hScroll) else Modifier)
                        .padding(vertical = AppSpace.space10),
                    state = listState,
                ) {
                    itemsIndexed(rows, key = { idx, _ -> idx }) { _, (lineNum, rawLine) ->
                        val highlighted = remember(rawLine, isDark, item.extension) {
                            highlightLine(rawLine, item.extension, kwColor, strColor, cmtColor, numColor)
                        }
                        val isMatch = query.isNotBlank() && rawLine.contains(query, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isMatch) scheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent,
                                )
                                .padding(horizontal = AppSpace.space12, vertical = AppSpace.space1),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = (lineNum?.toString() ?: "").padStart(3, ' '),
                                fontFamily = FontFamily.Monospace,
                                fontSize = CompactText.lineNumber,
                                lineHeight = CompactText.codeLineHeight,
                                color = scheme.onSurfaceVariant.copy(alpha = 0.55f),
                            )
                            Spacer(Modifier.width(AppSpace.space12))
                            Text(
                                text = highlighted,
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

private val codeKeywords = Regex("\\b(package|import|class|data|object|interface|enum|fun|val|var|return|if|else|when|for|while|true|false|null|private|public|override|suspend|const|def|function|let|async|await|struct|impl)\\b")
private val stringLiteral = Regex("\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*'")
private val numberLiteral = Regex("\\b\\d+(\\.\\d+)?\\b")
private val slashCommentExts = setOf("kt", "kts", "java", "js", "ts", "c", "cpp", "rs", "go", "dart")
private val hashCommentExts = setOf("py", "sh", "yaml", "yml", "toml", "properties")

private fun highlightLine(
    line: String,
    ext: String,
    kw: Color,
    str: Color,
    cmt: Color,
    num: Color,
): AnnotatedString = buildAnnotatedString {
    append(line)
    if (line.length > 1024) return@buildAnnotatedString
    val t = line.trimStart()
    if ((ext in slashCommentExts && t.startsWith("//")) || (ext in hashCommentExts && t.startsWith("#"))) {
        addStyle(SpanStyle(color = cmt), 0, line.length)
        return@buildAnnotatedString
    }
    codeKeywords.findAll(line).forEach {
        addStyle(SpanStyle(color = kw, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
    }
    numberLiteral.findAll(line).forEach {
        addStyle(SpanStyle(color = num), it.range.first, it.range.last + 1)
    }
    stringLiteral.findAll(line).forEach {
        addStyle(SpanStyle(color = str), it.range.first, it.range.last + 1)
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
    val rendered by produceState<MarkdownHtmlRenderer.RenderedMarkdown?>(
        initialValue = null,
        markdown,
        themeColors,
        baseDirectory,
    ) {
        value = withContext(Dispatchers.IO) {
            MarkdownHtmlRenderer.renderDocument(markdown, themeColors, 1.0f, baseDirectory)
        }
    }
    val imagesRef = remember { AtomicReference<Map<String, MarkdownHtmlRenderer.LocalImageResource>>(emptyMap()) }
    val htmlRef = remember { AtomicReference("") }
    val versionRef = remember { AtomicInteger(0) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(surfaceBg),
    ) {
        val doc = rendered
        if (doc == null) {
            LoadingIndicator(Modifier.align(Alignment.Center))
        } else {
            imagesRef.set(doc.localImages)
            WebViewHtmlViewer(
                html = doc.html,
                surfaceArgb = surfaceBg.toArgb(),
                fontScale = fontScale,
                searchQuery = searchQuery,
                searchNextTick = searchNextTick,
                onCreateClient = { ctx ->
                    object : WebViewClient() {
                        private fun block(code: Int = 403, msg: String = "Blocked") = WebResourceResponse(
                            "text/plain",
                            "UTF-8",
                            code,
                            msg,
                            emptyMap(),
                            ByteArrayInputStream(ByteArray(0)),
                        )

                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): WebResourceResponse? {
                            val uri = request?.url ?: return block()
                            val url = uri.toString()
                            val s = uri.scheme?.lowercase()
                            if (url == "about:blank" || s == "data") return null
                            if (uri.host == MarkdownHtmlRenderer.VIRTUAL_HOST && uri.path?.startsWith("/doc/") == true) {
                                return WebResourceResponse(
                                    "text/html",
                                    "UTF-8",
                                    200,
                                    "OK",
                                    mapOf("Cache-Control" to "no-store"),
                                    ByteArrayInputStream(htmlRef.get().toByteArray(Charsets.UTF_8)),
                                )
                            }
                            if (url.startsWith(MarkdownHtmlRenderer.VIRTUAL_IMAGE_PREFIX)) {
                                val id = url
                                    .removePrefix(MarkdownHtmlRenderer.VIRTUAL_IMAGE_PREFIX)
                                    .substringBefore('?')
                                    .substringBefore('#')
                                val res = imagesRef.get()[id]
                                if (res != null && res.file.isFile && res.file.canRead()) {
                                    runCatching { FileInputStream(res.file) }.getOrNull()?.let {
                                        return WebResourceResponse(
                                            res.mimeType,
                                            null,
                                            200,
                                            "OK",
                                            mapOf("Cache-Control" to "no-store"),
                                            it,
                                        )
                                    }
                                }
                                return block(404, "Not Found")
                            }
                            return block()
                        }

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val uri = request?.url ?: return true
                            val url = uri.toString()
                            val isLocalAnchor = uri.host == MarkdownHtmlRenderer.VIRTUAL_HOST &&
                                uri.path?.startsWith("/doc/") == true &&
                                !uri.fragment.isNullOrEmpty()
                            if (isLocalAnchor || url.startsWith("#")) return false
                            if (uri.scheme?.lowercase() in setOf("http", "https", "mailto")) {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Intent.ACTION_VIEW, url.toUri())
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }
                            return true
                        }
                    }
                },
                onLoadDocument = { webView, h ->
                    htmlRef.set(h)
                    webView.loadUrl("${MarkdownHtmlRenderer.VIRTUAL_BASE_URL}doc/${versionRef.incrementAndGet()}")
                },
                onReleaseExtras = {
                    imagesRef.set(emptyMap())
                    htmlRef.set("")
                },
            )
            FloatingZoomPill(
                scale = fontScale,
                onScaleChange = onFontScaleChange,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(AppSpace.space16),
            )
        }
    }
}

private fun Color.toCssHex(): String = String.format(Locale.US, "#%06X", toArgb() and 0x00FFFFFF)
