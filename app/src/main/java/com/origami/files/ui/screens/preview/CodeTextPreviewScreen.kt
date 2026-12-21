package com.origami.files.ui.screens.preview

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.origami.files.data.FileItem
import com.origami.files.data.TextPreview
import com.origami.files.data.readForcedTextPreview
import com.origami.files.data.readTextPreview
import com.origami.files.data.saveLocalText
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.RootRepository
import com.origami.files.ui.components.GlassCircleButton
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
import java.io.File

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

    var editable by remember(item) { mutableStateOf(false) }
    var saving by remember(item) { mutableStateOf(false) }
    var content by remember(item) { mutableStateOf<String?>(null) }
    var editedText by remember(item) { mutableStateOf("") }
    var editing by remember(item) { mutableStateOf(false) }
    var wrapText by remember { mutableStateOf(true) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(item, forcePreview) {
        val result = when {
            item.isRemoteSmb && (item.smbConnectionId == null || item.smbRelativePath == null) ->
                Result.failure(IllegalStateException("远程连接已失效"))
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
                                    if (item.sizeBytes > filled) "\n\n…（强制文本预览，含非文本或超长内容，仅只读显示前段）"
                                    else "\n\n…（强制文本预览，只读模式）",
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
        }.onFailure { content = "无法读取文件：${it.message ?: "读取失败"}" }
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
                contentDescription = "返回",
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
                    text = "${lines.size} 行 · ${item.extension.uppercase().ifBlank { "TXT" }}",
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
            }
            GlassCircleButton(
                icon = Icons.Rounded.Search,
                contentDescription = "查找",
                active = searchOpen,
                onClick = { searchOpen = !searchOpen },
            )
            GlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.WrapText,
                contentDescription = "自动换行",
                active = wrapText,
                onClick = { wrapText = !wrapText },
            )
            GlassCircleButton(
                icon = if (editing) Icons.Rounded.Save else Icons.Rounded.Edit,
                contentDescription = if (!editable) "只读预览" else if (editing) "保存" else "编辑",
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
                                onError("保存失败：${err.message ?: "未知错误"}")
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
                placeholder = { Text("查找文本…") },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, "清除")
                        }
                    }
                },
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
            else -> {
                val hScroll = rememberScrollState()
                LazyColumn(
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
