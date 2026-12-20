package com.origami.files.ui.screens.preview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SpeakerNotes
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.origami.files.data.FileItem
import com.origami.files.data.office.DocAlign
import com.origami.files.data.office.DocBlock
import com.origami.files.data.office.DocRun
import com.origami.files.data.office.DocTableRow
import com.origami.files.data.office.OfficeDocumentParser
import com.origami.files.data.office.OfficeFormats
import com.origami.files.data.office.OfficeXmlUtils
import com.origami.files.data.office.ParsedDocument
import com.origami.files.data.office.SheetData
import com.origami.files.data.office.SlideData
import com.origami.files.data.office.SlideElement
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@Composable
fun OfficePreviewScreen(
    item: FileItem,
    onClose: () -> Unit,
    onOpenExternal: ((FileItem) -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    val pageBg = currentSurfaceColor(SurfaceLevel.PAGE)

    var loading by remember(item.path) { mutableStateOf(true) }
    var parsed by remember(item.path) { mutableStateOf<ParsedDocument?>(null) }
    var errorMessage by remember(item.path) { mutableStateOf<String?>(null) }

    var wordFontScale by remember(item.path) { mutableFloatStateOf(1.0f) }
    var showSearch by remember(item.path) { mutableStateOf(false) }
    var searchQuery by remember(item.path) { mutableStateOf("") }
    var showNotes by remember(item.path) { mutableStateOf(true) }

    LaunchedEffect(item.path) {
        loading = true
        errorMessage = null
        parsed = null
        val result = withContext(Dispatchers.IO) {
            OfficeDocumentParser.parse(File(item.path), item.extension)
        }
        result.onSuccess { doc ->
            parsed = doc
        }.onFailure { err ->
            errorMessage = err.message ?: "无法解析此文档，建议用外部应用打开"
        }
        loading = false
    }

    val badgeLabel = remember(item.extension) { OfficeFormats.formatBadge(item.extension) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics(mergeDescendants = false) { isTraversalGroup = true }
            .pointerInput(Unit) {}
            .background(pageBg),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top bar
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
                    useLiveBlur = false,
                )
                GlassSurface(
                    shape = AppShapes.Full,
                    preset = GlassPreset.PILL,
                    useLiveBlur = false,
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = AppSpace.space12, vertical = AppSpace.space8),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    ) {
                        Box(
                            modifier = Modifier
                                .background(scheme.primaryContainer, AppShapes.Full)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = badgeLabel,
                                style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = scheme.onPrimaryContainer,
                            )
                        }
                        Text(
                            text = item.name,
                            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Mode-specific quick actions
                when (parsed) {
                    is ParsedDocument.Word -> {
                        GlassCircleButton(
                            icon = Icons.Rounded.TextDecrease,
                            contentDescription = "缩小字号",
                            onClick = { wordFontScale = (wordFontScale - 0.1f).coerceAtLeast(0.75f) },
                            useLiveBlur = false,
                        )
                        GlassCircleButton(
                            icon = Icons.Rounded.TextIncrease,
                            contentDescription = "放大字号",
                            onClick = { wordFontScale = (wordFontScale + 0.1f).coerceAtLeast(0.75f).coerceAtMost(1.7f) },
                            useLiveBlur = false,
                        )
                    }
                    is ParsedDocument.Spreadsheet -> {
                        GlassCircleButton(
                            icon = if (showSearch) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = if (showSearch) "关闭搜索" else "搜索单元格",
                            onClick = {
                                showSearch = !showSearch
                                if (!showSearch) searchQuery = ""
                            },
                            useLiveBlur = false,
                        )
                    }
                    is ParsedDocument.Presentation -> {
                        GlassCircleButton(
                            icon = Icons.Rounded.SpeakerNotes,
                            contentDescription = if (showNotes) "隐藏备注" else "显示备注",
                            onClick = { showNotes = !showNotes },
                            useLiveBlur = false,
                        )
                    }
                    null -> Unit
                }

                if (onOpenExternal != null) {
                    GlassCircleButton(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "外部应用打开",
                        onClick = { onOpenExternal(item) },
                        useLiveBlur = false,
                    )
                }
            }

            // Legacy binary notice pill
            parsed?.takeIf { it.isLegacyFallback }?.let {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space16, vertical = 2.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .background(AppTheme.status.warningContainer)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = "旧版二进制格式基础预览 · 复杂排版建议用外部应用打开",
                            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = AppTheme.status.onWarningContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }

            // Main content
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    loading -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                        ) {
                            LoadingIndicator()
                            Text(
                                text = "正在解析 $badgeLabel 文档…",
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    errorMessage != null -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = AppSpace.space24),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(AppSpace.space14),
                        ) {
                            EmptyStateView(
                                icon = Icons.Rounded.Description,
                                title = "无法内置预览此文档",
                                description = errorMessage.orEmpty(),
                            )
                            if (onOpenExternal != null) {
                                Button(
                                    onClick = { onOpenExternal(item) },
                                    shape = AppShapes.Full,
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("用外部应用打开")
                                }
                            }
                        }
                    }
                    parsed is ParsedDocument.Word -> {
                        WordDocumentContent(
                            doc = parsed as ParsedDocument.Word,
                            fontScale = wordFontScale,
                        )
                    }
                    parsed is ParsedDocument.Spreadsheet -> {
                        SpreadsheetContent(
                            doc = parsed as ParsedDocument.Spreadsheet,
                            showSearch = showSearch,
                            searchQuery = searchQuery,
                            onSearchQueryChange = { searchQuery = it },
                        )
                    }
                    parsed is ParsedDocument.Presentation -> {
                        PresentationContent(
                            doc = parsed as ParsedDocument.Presentation,
                            showNotes = showNotes,
                        )
                    }
                }
            }
        }
    }
}

// ------------------------- Word Reader -------------------------

@Composable
private fun WordDocumentContent(
    doc: ParsedDocument.Word,
    fontScale: Float,
) {
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    val paperBg = currentSurfaceColor(SurfaceLevel.CARD)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = AppSpace.space16,
            vertical = AppSpace.space12,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                text = doc.subtitle,
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
        itemsIndexed(doc.blocks) { _, block ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(paperBg)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                when (block) {
                    is DocBlock.Heading -> {
                        val baseSp = when (block.level) {
                            1 -> 22f
                            2 -> 19f
                            3 -> 17f
                            else -> 15.5f
                        }
                        Text(
                            text = buildStyledText(block.runs, isDark, fontScale, forceBold = true, defaultSp = baseSp),
                            textAlign = block.alignment.toTextAlign(),
                            lineHeight = (baseSp * fontScale * 1.38f).sp,
                            color = scheme.onSurface,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    is DocBlock.Paragraph -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = (block.indentLevel * 16).dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            if (block.listMarker != null) {
                                Text(
                                    text = block.listMarker,
                                    fontSize = (15f * fontScale).sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.primary,
                                    modifier = Modifier.padding(end = 8.dp),
                                )
                            }
                            Text(
                                text = buildStyledText(block.runs, isDark, fontScale, forceBold = false, defaultSp = 15f),
                                textAlign = block.alignment.toTextAlign(),
                                lineHeight = (15f * fontScale * 1.55f).sp,
                                color = scheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    is DocBlock.Table -> {
                        DocumentTableView(
                            rows = block.rows,
                            isDark = isDark,
                            fontScale = fontScale,
                        )
                    }
                    is DocBlock.Image -> {
                        val bytes = doc.imageBytes[block.mediaKey]
                        if (bytes != null) {
                            EmbeddedImageView(bytes = bytes, altText = block.altText)
                        }
                    }
                    DocBlock.PageBreak -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            HorizontalDivider(modifier = Modifier.weight(1f), color = scheme.outlineVariant)
                            Text(
                                text = "分页符",
                                style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurfaceVariant,
                            )
                            HorizontalDivider(modifier = Modifier.weight(1f), color = scheme.outlineVariant)
                        }
                    }
                    DocBlock.Divider -> {
                        HorizontalDivider(color = scheme.outlineVariant)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun DocumentTableView(
    rows: List<DocTableRow>,
    isDark: Boolean,
    fontScale: Float,
) {
    val scheme = AppTheme.colorScheme
    val maxCols = remember(rows) { rows.maxOfOrNull { r -> r.cells.sumOf { it.colSpan } }?.coerceAtLeast(1) ?: 1 }
    val scroll = rememberScrollState()
    val borderColor = scheme.outlineVariant.copy(alpha = 0.7f)
    val headerBg = scheme.primaryContainer.copy(alpha = if (isDark) 0.45f else 0.55f)
    val altBg = scheme.surfaceContainerHighest.copy(alpha = 0.35f)
    val cellWidth = (if (maxCols <= 3) 140 else 120).dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scroll)
            .border(0.75.dp, borderColor, RoundedCornerShape(6.dp))
            .clip(RoundedCornerShape(6.dp)),
    ) {
        rows.forEachIndexed { rIdx, row ->
            Row(modifier = Modifier.background(if (row.isHeader) headerBg else if (rIdx % 2 == 1) altBg else Color.Transparent)) {
                row.cells.forEach { cell ->
                    val bg = cell.backgroundArgb?.let { adaptColorForTheme(Color(it), isDark, isBackground = true) }
                        ?: Color.Transparent
                    Column(
                        modifier = Modifier
                            .width(cellWidth * cell.colSpan)
                            .background(bg)
                            .border(0.5.dp, borderColor)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        cell.blocks.forEach { cb ->
                            when (cb) {
                                is DocBlock.Paragraph -> Text(
                                    text = buildStyledText(cb.runs, isDark, fontScale * 0.9f, forceBold = row.isHeader, defaultSp = 13.5f),
                                    color = scheme.onSurface,
                                    lineHeight = (13.5f * fontScale * 1.3f).sp,
                                )
                                is DocBlock.Heading -> Text(
                                    text = buildStyledText(cb.runs, isDark, fontScale * 0.9f, forceBold = true, defaultSp = 14f),
                                    color = scheme.onSurface,
                                )
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------- Spreadsheet Viewer -------------------------

@Composable
private fun SpreadsheetContent(
    doc: ParsedDocument.Spreadsheet,
    showSearch: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val isDark = AppTheme.isDark
    var sheetIndex by remember(doc) { mutableIntStateOf(0) }
    val sheet = doc.sheets.getOrElse(sheetIndex) { doc.sheets.first() }
    var selectedCell by remember(sheetIndex) { mutableStateOf<Pair<Int, Int>?>(null) }
    val hScroll = rememberScrollState()
    val headerBg = currentSurfaceColor(SurfaceLevel.INSET)
    val cellBg = currentSurfaceColor(SurfaceLevel.CARD)
    val gridLine = scheme.outlineVariant.copy(alpha = 0.6f)
    val query = searchQuery.trim()
    val rowNumWidth = 44.dp

    Column(modifier = Modifier.fillMaxSize()) {
        // Optional search bar
        AnimatedVisibility(visible = showSearch) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("在当前工作表中搜索…") },
                singleLine = true,
                shape = AppShapes.Full,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space16, vertical = 6.dp),
            )
        }

        // Info & truncated notice
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpace.space16, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${sheet.name} · ${sheet.rows.size} 行 × ${sheet.columnCount} 列",
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
            )
            if (sheet.truncated) {
                Text(
                    text = "已截断显示前段",
                    style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = AppTheme.status.warning,
                )
            }
        }

        // Sticky Column Header (A, B, C...)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerBg)
                .border(0.5.dp, gridLine),
        ) {
            Box(
                modifier = Modifier
                    .width(rowNumWidth)
                    .height(30.dp)
                    .border(0.5.dp, gridLine),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "#",
                    style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                )
            }
            Row(modifier = Modifier.horizontalScroll(hScroll)) {
                for (c in 0 until sheet.columnCount) {
                    val colW = sheet.colWidthsDp.getOrElse(c) { 96f }.dp
                    Box(
                        modifier = Modifier
                            .width(colW)
                            .height(30.dp)
                            .border(0.5.dp, gridLine),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = OfficeXmlUtils.columnLabel(c),
                            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Rows
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(cellBg),
        ) {
            itemsIndexed(sheet.rows) { rIdx, rowCells ->
                val matchesRow = query.isEmpty() || rowCells.any { it.text.contains(query, ignoreCase = true) }
                if (!matchesRow) return@itemsIndexed
                val rowStripe = if (rIdx % 2 == 1) scheme.surfaceContainerHighest.copy(alpha = 0.25f) else Color.Transparent

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(rowStripe),
                ) {
                    // Sticky row number gutter
                    Box(
                        modifier = Modifier
                            .width(rowNumWidth)
                            .height(36.dp)
                            .background(headerBg.copy(alpha = 0.85f))
                            .border(0.5.dp, gridLine),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${rIdx + 1}",
                            style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    Row(modifier = Modifier.horizontalScroll(hScroll)) {
                        for (c in 0 until sheet.columnCount) {
                            val cell = rowCells.getOrNull(c) ?: continue
                            val colW = sheet.colWidthsDp.getOrElse(c) { 96f }.dp
                            val isSelected = selectedCell == (rIdx to c)
                            val isMatch = query.isNotEmpty() && cell.text.contains(query, ignoreCase = true)
                            val bg = when {
                                isMatch -> scheme.tertiaryContainer.copy(alpha = 0.65f)
                                cell.backgroundArgb != null -> adaptColorForTheme(Color(cell.backgroundArgb), isDark, isBackground = true)
                                else -> Color.Transparent
                            }
                            val fg = when {
                                isMatch -> scheme.onTertiaryContainer
                                cell.textColorArgb != null -> adaptColorForTheme(Color(cell.textColorArgb), isDark, isBackground = false)
                                else -> scheme.onSurface
                            }
                            Box(
                                modifier = Modifier
                                    .width(colW)
                                    .height(36.dp)
                                    .background(bg)
                                    .border(
                                        width = if (isSelected) 2.dp else 0.5.dp,
                                        color = if (isSelected) scheme.primary else gridLine,
                                    )
                                    .clickable { selectedCell = rIdx to c }
                                    .padding(horizontal = 8.dp),
                                contentAlignment = if (cell.isNumeric) Alignment.CenterEnd else Alignment.CenterStart,
                            ) {
                                Text(
                                    text = cell.text,
                                    fontSize = 13.sp,
                                    fontWeight = if (cell.bold || rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                    color = fg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Selected cell inspector (shows formula & full untruncated text)
        selectedCell?.let { (r, c) ->
            val cell = sheet.rows.getOrNull(r)?.getOrNull(c)
            if (cell != null && (cell.text.isNotEmpty() || cell.formula != null)) {
                SurfaceInspectorBar(
                    cellRef = "${OfficeXmlUtils.columnLabel(c)}${r + 1}",
                    value = cell.text,
                    formula = cell.formula,
                    onClear = { selectedCell = null },
                )
            }
        }

        // Bottom Sheet switcher tabs
        if (doc.sheets.size > 1) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(headerBg)
                    .padding(horizontal = AppSpace.space12, vertical = AppSpace.space8),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(doc.sheets) { idx, s ->
                    val selected = idx == sheetIndex
                    Box(
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .background(if (selected) scheme.primary else currentSurfaceColor(SurfaceLevel.CARD))
                            .clickable { sheetIndex = idx }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = s.name,
                            style = AppText.CAPTION1.style(emphasized = selected, fontFamily = AppTheme.fontFamily),
                            color = if (selected) scheme.onPrimary else scheme.onSurface,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SurfaceInspectorBar(
    cellRef: String,
    value: String,
    formula: String?,
    onClear: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(currentSurfaceColor(SurfaceLevel.CARD))
            .border(0.5.dp, scheme.outlineVariant)
            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
    ) {
        Box(
            modifier = Modifier
                .background(scheme.primaryContainer, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Text(
                text = cellRef,
                style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onPrimaryContainer,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            if (!formula.isNullOrBlank()) {
                Text(
                    text = formula,
                    style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = value.ifEmpty { "（空）" },
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onClear, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Rounded.Close, "关闭详情", modifier = Modifier.size(16.dp), tint = scheme.onSurfaceVariant)
        }
    }
}

// ------------------------- PowerPoint Viewer -------------------------

@Composable
private fun PresentationContent(
    doc: ParsedDocument.Presentation,
    showNotes: Boolean,
) {
    val scheme = AppTheme.colorScheme
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { doc.slides.size })
    val activeSlide = doc.slides.getOrNull(pagerState.currentPage)

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val slide = doc.slides[page]
                var scale by remember(page) { mutableFloatStateOf(1f) }
                var offset by remember(page) { mutableStateOf(Offset.Zero) }
                val transformState = rememberTransformableState { zoomChange, panChange, _ ->
                    val next = (scale * zoomChange).coerceIn(1f, 3.5f)
                    scale = next
                    offset = if (next > 1.02f) offset + panChange else Offset.Zero
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = AppSpace.space16, vertical = AppSpace.space12)
                        .pointerInput(page) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.1f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2f
                                    }
                                },
                            )
                        }
                        .transformable(
                            state = transformState,
                            canPan = { scale > 1.02f },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    SlideCanvasCard(
                        slide = slide,
                        aspectRatio = doc.aspectRatio,
                        imageBytes = doc.imageBytes,
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            },
                    )
                }
            }
        }

        // Speaker notes
        AnimatedVisibility(visible = showNotes && !activeSlide?.notes.isNullOrBlank()) {
            activeSlide?.notes?.let { notes ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space16, vertical = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(currentSurfaceColor(SurfaceLevel.CARD))
                        .padding(12.dp),
                ) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            text = "演讲者备注",
                            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.primary,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = notes,
                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                    }
                }
            }
        }

        // Bottom slide scrubber
        GlassSurface(
            shape = AppShapes.Full,
            preset = GlassPreset.PILL,
            useLiveBlur = false,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpace.space20, vertical = AppSpace.space12),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space8, vertical = AppSpace.space4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    enabled = pagerState.currentPage > 0,
                    onClick = { scope.launch { pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0)) } },
                ) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上一页")
                }
                if (doc.slides.size > 1) {
                    Slider(
                        value = pagerState.currentPage.toFloat(),
                        onValueChange = { scope.launch { pagerState.scrollToPage(it.roundToInt().coerceIn(0, doc.slides.lastIndex)) } },
                        valueRange = 0f..doc.slides.lastIndex.toFloat(),
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Text(
                    text = "${pagerState.currentPage + 1} / ${doc.slides.size}",
                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.primary,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                IconButton(
                    enabled = pagerState.currentPage < doc.slides.lastIndex,
                    onClick = { scope.launch { pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(doc.slides.lastIndex)) } },
                ) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下一页")
                }
            }
        }
    }
}

@Composable
private fun SlideCanvasCard(
    slide: SlideData,
    aspectRatio: Float,
    imageBytes: Map<String, ByteArray>,
    modifier: Modifier = Modifier,
) {
    val bgColor = slide.backgroundArgb?.let { Color(it) } ?: Color.White
    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(aspectRatio)
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(0.75.dp, Color.Black.copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
    ) {
        val slideW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val slideH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val fontFactor = (maxWidth.value / 720f).coerceIn(0.42f, 1.35f)

        // Optional slide background image
        slide.backgroundImageKey?.let { key ->
            imageBytes[key]?.let { bytes ->
                SlideBitmapImage(bytes = bytes, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }

        slide.elements.forEach { el ->
            val xPx = (el.x * slideW).roundToInt()
            val yPx = (el.y * slideH).roundToInt()
            val wDp = (maxWidth * el.w).coerceAtLeast(1.dp)
            val hDp = (maxHeight * el.h).coerceAtLeast(1.dp)

            val positioned = Modifier
                .offset { IntOffset(xPx, yPx) }
                .size(wDp, hDp)

            when (el) {
                is SlideElement.Shape -> {
                    val shape = if (el.isEllipse) CircleShape else RoundedCornerShape((minOf(wDp.value, hDp.value) * el.cornerRadiusFraction).dp)
                    Box(
                        modifier = positioned
                            .clip(shape)
                            .then(if (el.fillArgb != null) Modifier.background(Color(el.fillArgb)) else Modifier)
                            .then(if (el.strokeArgb != null) Modifier.border(1.dp, Color(el.strokeArgb), shape) else Modifier),
                    )
                }
                is SlideElement.Picture -> {
                    imageBytes[el.mediaKey]?.let { bytes ->
                        SlideBitmapImage(bytes = bytes, contentScale = ContentScale.Fit, modifier = positioned)
                    }
                }
                is SlideElement.TextBox -> {
                    val shape = RoundedCornerShape((minOf(wDp.value, hDp.value) * el.cornerRadiusFraction).dp)
                    Box(
                        modifier = positioned
                            .clip(shape)
                            .then(if (el.fillArgb != null) Modifier.background(Color(el.fillArgb)) else Modifier)
                            .then(if (el.strokeArgb != null) Modifier.border(1.dp, Color(el.strokeArgb), shape) else Modifier)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        contentAlignment = if (el.verticalAlignCenter) Alignment.CenterStart else Alignment.TopStart,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            el.paragraphs.forEach { p ->
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                                    if (p.listMarker != null) {
                                        Text(
                                            text = p.listMarker,
                                            fontSize = (14f * fontFactor).sp,
                                            color = Color(0xFF222222),
                                            modifier = Modifier.padding(end = 4.dp),
                                        )
                                    }
                                    Text(
                                        text = buildStyledText(
                                            runs = p.runs,
                                            isDark = false,
                                            fontScale = fontFactor,
                                            forceBold = false,
                                            defaultSp = 15f,
                                            defaultColor = Color(0xFF1A1A1A),
                                        ),
                                        textAlign = p.alignment.toTextAlign(),
                                        lineHeight = (16f * fontFactor * 1.25f).sp,
                                        overflow = TextOverflow.Clip,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
                is SlideElement.Table -> {
                    Column(
                        modifier = positioned
                            .border(0.5.dp, Color.Black.copy(alpha = 0.25f)),
                    ) {
                        val rowWeight = 1f / el.rows.size.coerceAtLeast(1)
                        el.rows.forEach { row ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(rowWeight),
                            ) {
                                val cellWeight = 1f / row.cells.size.coerceAtLeast(1)
                                row.cells.forEach { cell ->
                                    val cBg = cell.backgroundArgb?.let { Color(it) }
                                        ?: if (row.isHeader) Color(0x18000000) else Color.Transparent
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .weight(cellWeight)
                                            .background(cBg)
                                            .border(0.5.dp, Color.Black.copy(alpha = 0.2f))
                                            .padding(2.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        val firstP = cell.blocks.filterIsInstance<DocBlock.Paragraph>().firstOrNull()
                                        if (firstP != null) {
                                            Text(
                                                text = buildStyledText(firstP.runs, false, fontFactor, row.isHeader, 12f, Color(0xFF1A1A1A)),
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
            }
        }
    }
}

// ------------------------- Shared Helpers -------------------------

@Composable
private fun EmbeddedImageView(bytes: ByteArray, altText: String?) {
    val bmp by produceState<Bitmap?>(initialValue = null, bytes) {
        value = withContext(Dispatchers.IO) { decodeSampled(bytes, 1440) }
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val loaded = bmp
        if (loaded != null) {
            Image(
                bitmap = remember(loaded) { loaded.asImageBitmap() },
                contentDescription = altText ?: "文档图片",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp)),
            )
        }
        if (!altText.isNullOrBlank()) {
            Text(
                text = altText,
                style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                color = AppTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SlideBitmapImage(
    bytes: ByteArray,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
) {
    val bmp by produceState<Bitmap?>(initialValue = null, bytes) {
        value = withContext(Dispatchers.IO) { decodeSampled(bytes, 1280) }
    }
    bmp?.let { loaded ->
        Image(
            bitmap = remember(loaded) { loaded.asImageBitmap() },
            contentDescription = null,
            contentScale = contentScale,
            modifier = modifier,
        )
    }
}

private fun decodeSampled(bytes: ByteArray, maxDim: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
        sample *= 2
    }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}.getOrNull()

private fun buildStyledText(
    runs: List<DocRun>,
    isDark: Boolean,
    fontScale: Float,
    forceBold: Boolean,
    defaultSp: Float,
    defaultColor: Color? = null,
): AnnotatedString = buildAnnotatedString {
    for (run in runs) {
        val start = length
        append(run.text)
        val sizeSp = ((run.fontSizeSp ?: defaultSp) * fontScale).coerceIn(7f, 44f).sp
        val fg = run.colorArgb?.let { adaptColorForTheme(Color(it), isDark, isBackground = false) }
            ?: defaultColor
            ?: Color.Unspecified
        val bg = run.highlightArgb?.let { adaptColorForTheme(Color(it), isDark, isBackground = true) }
            ?: Color.Unspecified
        val decorations = buildList {
            if (run.underline) add(TextDecoration.Underline)
            if (run.strikethrough) add(TextDecoration.LineThrough)
        }
        addStyle(
            SpanStyle(
                fontWeight = if (forceBold || run.bold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (run.italic) FontStyle.Italic else FontStyle.Normal,
                textDecoration = if (decorations.isNotEmpty()) TextDecoration.combine(decorations) else null,
                color = fg,
                background = bg,
                fontSize = sizeSp,
            ),
            start = start,
            end = length,
        )
    }
}

private fun DocAlign.toTextAlign(): TextAlign = when (this) {
    DocAlign.LEFT -> TextAlign.Start
    DocAlign.CENTER -> TextAlign.Center
    DocAlign.RIGHT -> TextAlign.End
    DocAlign.JUSTIFY -> TextAlign.Justify
}

/** Keeps dark-mode Word/Excel text legible when documents declare pure black text or pure white backgrounds. */
private fun adaptColorForTheme(color: Color, isDark: Boolean, isBackground: Boolean): Color {
    if (!isDark) return color
    val lum = color.luminance()
    return if (isBackground) {
        if (lum > 0.85f) Color.Transparent else color.copy(alpha = 0.55f)
    } else {
        if (lum < 0.12f) Color(0xFFEAEAEA) else color
    }
}
