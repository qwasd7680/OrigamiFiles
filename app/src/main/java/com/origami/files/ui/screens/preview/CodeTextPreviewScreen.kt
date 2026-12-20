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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.origami.files.data.FileItem
import com.origami.files.data.FtpSftpRepository
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.RootRepository
import com.origami.files.data.SmbRepository
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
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
    smbRepository: SmbRepository,
    ftpSftpRepository: FtpSftpRepository,
    rootRepository: RootRepository,
    onSaved: (String) -> Unit,
    onClose: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val scope = rememberCoroutineScope()

    var content by remember { mutableStateOf<String?>(null) }
    var editedText by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var wrapText by remember { mutableStateOf(true) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(item.path) {
        val loaded = when {
            item.isRemoteSmb && item.smbConnectionId != null && item.smbRelativePath != null -> {
                val res = if ((item.remoteProtocol ?: RemoteProtocol.SMB) == RemoteProtocol.SMB) {
                    smbRepository.readTextInMemory(item.smbConnectionId, item.smbRelativePath)
                } else {
                    ftpSftpRepository.readTextInMemory(item.smbConnectionId, item.smbRelativePath)
                }
                res.getOrElse { "无法读取远程文件：${it.message}" }
            }
            item.isRootProtected -> {
                rootRepository.readTextFile(item.path)
                    .getOrElse { "无法读取受保护文件：${it.message}" }
            }
            else -> withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(item.path)
                    val maxRead = 512 * 1024
                    if (f.length() > maxRead) {
                        f.inputStream().use { it.readNBytes(maxRead).toString(Charsets.UTF_8) } + "\n\n…（文件超过 512KB，仅预览前段）"
                    } else {
                        f.readText()
                    }
                }.getOrElse { "无法读取文件：${it.message}" }
            }
        }
        content = loaded
        editedText = loaded
    }

    val lines = remember(content) { content?.lines().orEmpty() }
    val keywordColor = if (isDark) Color(0xFFFF7AB2) else Color(0xFF9B2393)
    val stringColor = if (isDark) Color(0xFFFF8170) else Color(0xFFC41A16)
    val commentColor = if (isDark) Color(0xFF7F8C98) else Color(0xFF5D6C79)
    val numberColor = if (isDark) Color(0xFFD9C97C) else Color(0xFF1C00CF)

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
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                contentDescription = if (editing) "保存" else "编辑",
                active = editing,
                onClick = {
                    if (editing) {
                        scope.launch {
                            val saveResult = when {
                                item.isRemoteSmb && item.smbConnectionId != null && item.smbRelativePath != null -> {
                                    if ((item.remoteProtocol ?: RemoteProtocol.SMB) == RemoteProtocol.SMB) {
                                        smbRepository.writeTextRemote(item.smbConnectionId, item.smbRelativePath, editedText)
                                    } else {
                                        ftpSftpRepository.writeTextRemote(item.smbConnectionId, item.smbRelativePath, editedText)
                                    }
                                }
                                item.isRootProtected -> {
                                    rootRepository.writeTextFile(item.path, editedText)
                                }
                                else -> withContext(Dispatchers.IO) {
                                    runCatching { File(item.path).writeText(editedText) }
                                }
                            }
                            saveResult.onSuccess {
                                content = editedText
                                editing = false
                                onSaved("已保存：${item.name}")
                            }.onFailure { err ->
                                onSaved("保存失败：${err.message ?: "未知错误"}")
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
                    .padding(horizontal = 16.dp, vertical = 6.dp),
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
                    onValueChange = { editedText = it },
                    textStyle = AppText.FOOTNOTE.style(fontFamily = FontFamily.Monospace).copy(
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = scheme.onSurface,
                    ),
                    shape = AppShapes.Lg,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                )
            }
            else -> {
                val hScroll = rememberScrollState()
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(currentSurfaceColor(SurfaceLevel.CARD))
                        .then(if (!wrapText) Modifier.horizontalScroll(hScroll) else Modifier)
                        .padding(vertical = 10.dp),
                ) {
                    itemsIndexed(lines) { index, rawLine ->
                        val isMatch = query.isNotBlank() && rawLine.contains(query, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (isMatch) scheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
                                .padding(horizontal = 12.dp, vertical = 1.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = (index + 1).toString().padStart(3, ' '),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                lineHeight = 20.sp,
                                color = scheme.onSurfaceVariant.copy(alpha = 0.55f),
                            )
                            Spacer(Modifier.width(12.dp))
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
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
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
