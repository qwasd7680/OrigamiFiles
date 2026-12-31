package com.origami.files.ui.screens.preview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.SpeakerNotes
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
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
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.office.DocAlign
import com.origami.files.data.office.DocBlock
import com.origami.files.data.office.DocRun
import com.origami.files.data.office.DocxHtmlRenderer
import com.origami.files.data.office.OfficeDocumentParser
import com.origami.files.data.office.OfficeFormats
import com.origami.files.data.office.OfficeXmlUtils
import com.origami.files.data.office.ParsedDocument
import com.origami.files.data.office.SlideData
import com.origami.files.data.office.SlideElement
import com.origami.files.data.office.SpreadsheetLayout
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FilePreviewTopBar
import com.origami.files.ui.components.FloatingZoomPill
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.OrigamiSlider
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.TagBadge
import com.origami.files.ui.components.WebViewHtmlViewer
import com.origami.files.ui.components.ZoomMode
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun OfficePreviewScreen(
    item: FileItem,
    remoteLoader: (suspend () -> Result<FileItem>)? = null,
    onClose: () -> Unit,
    onOpenExternal: ((FileItem) -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    var resolvedItem by remember(item.path) { mutableStateOf(item) }
    var loading by remember(item.path) { mutableStateOf(true) }
    var parsed by remember(item.path) { mutableStateOf<ParsedDocument?>(null) }
    var errorMessage by remember(item.path) { mutableStateOf<String?>(null) }
    var wordFontScale by remember(item.path) { mutableFloatStateOf(1.0f) }
    var wordDarkPaper by remember(item.path) { mutableStateOf(false) }
    var showSearch by remember(item.path) { mutableStateOf(false) }
    var searchQuery by remember(item.path) { mutableStateOf("") }
    var showNotes by remember(item.path) { mutableStateOf(true) }

    LaunchedEffect(item.path) {
        loading = true
        errorMessage = null
        parsed = null
        val target = if (remoteLoader != null) {
            remoteLoader().getOrElse {
                errorMessage = it.message ?: AppStrings.get(R.string.office_err_remote)
                loading = false
                return@LaunchedEffect
            }
        } else {
            item
        }
        resolvedItem = target
        withContext(Dispatchers.IO) { OfficeDocumentParser.parse(File(target.path), target.extension) }
            .onSuccess { parsed = it }
            .onFailure { errorMessage = it.message ?: AppStrings.get(R.string.office_err_parse) }
        loading = false
    }

    val badge = remember(item.extension) { OfficeFormats.formatBadge(item.extension) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .semantics(mergeDescendants = false) { isTraversalGroup = true }
            .pointerInput(Unit) {}
            .background(currentSurfaceColor(SurfaceLevel.PAGE))
            .navigationBarsPadding(),
    ) {
        FilePreviewTopBar(
            title = item.name,
            onBack = onClose,
            subtitle = badge,
            typeBadge = true,
            actionCount = (if (parsed != null) 1 else 0) +
                (if (onOpenExternal != null && !resolvedItem.isRemoteSmb) 1 else 0),
            actions = {
                when (parsed) {
                    is ParsedDocument.Word -> GlassCircleButton(
                        icon = if (wordDarkPaper) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = stringResource(
                            if (wordDarkPaper) R.string.office_paper_light else R.string.office_paper_dark,
                        ),
                        onClick = { wordDarkPaper = !wordDarkPaper },
                        useLiveBlur = false,
                    )
                    is ParsedDocument.Spreadsheet -> GlassCircleButton(
                        icon = if (showSearch) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = stringResource(
                            if (showSearch) R.string.office_search_close else R.string.office_search_cells,
                        ),
                        onClick = {
                            showSearch = !showSearch
                            if (!showSearch) searchQuery = ""
                        },
                        useLiveBlur = false,
                    )
                    is ParsedDocument.Presentation -> GlassCircleButton(
                        icon = Icons.AutoMirrored.Rounded.SpeakerNotes,
                        contentDescription = stringResource(
                            if (showNotes) R.string.office_notes_hide else R.string.office_notes_show,
                        ),
                        onClick = { showNotes = !showNotes },
                        useLiveBlur = false,
                    )
                    null -> Unit
                }
                if (onOpenExternal != null && !resolvedItem.isRemoteSmb) {
                    GlassCircleButton(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = stringResource(R.string.office_open_external_cd),
                        onClick = { onOpenExternal(resolvedItem) },
                        useLiveBlur = false,
                    )
                }
            },
        )
        parsed?.takeIf { it.isLegacyFallback }?.let {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = AppSpace.space4),
                contentAlignment = Alignment.Center,
            ) {
                TagBadge(
                    text = stringResource(R.string.office_legacy_banner),
                    containerColor = AppTheme.status.warningContainer,
                    contentColor = AppTheme.status.onWarningContainer,
                )
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when {
                loading -> Column(
                    modifier = Modifier.align(Alignment.Center),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LoadingIndicator()
                    Text(
                        text = stringResource(
                            if (remoteLoader != null) R.string.office_loading_remote else R.string.office_loading_local,
                            badge,
                        ),
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
                errorMessage != null -> Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = AppSpace.space24),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space14),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    EmptyStateView(
                        icon = Icons.Rounded.Description,
                        title = stringResource(R.string.office_err_title),
                        description = errorMessage.orEmpty(),
                    )
                    if (onOpenExternal != null && !resolvedItem.isRemoteSmb) {
                        Button(onClick = { onOpenExternal(resolvedItem) }, shape = AppShapes.Full) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.office_open_external_btn))
                        }
                    }
                }
                parsed is ParsedDocument.Word -> WordDocumentContent(
                    doc = parsed as ParsedDocument.Word,
                    fontScale = wordFontScale,
                    onFontScaleChange = { wordFontScale = it },
                    darkPaper = wordDarkPaper,
                )
                parsed is ParsedDocument.Spreadsheet -> SpreadsheetContent(
                    doc = parsed as ParsedDocument.Spreadsheet,
                    showSearch = showSearch,
                    searchQuery = searchQuery,
                    onSearchQueryChange = { searchQuery = it },
                )
                parsed is ParsedDocument.Presentation -> PresentationContent(
                    doc = parsed as ParsedDocument.Presentation,
                    showNotes = showNotes,
                )
            }
        }
    }
}

@Composable
private fun WordDocumentContent(
    doc: ParsedDocument.Word,
    fontScale: Float,
    onFontScaleChange: (Float) -> Unit,
    darkPaper: Boolean,
) {
    val html by produceState<String?>(initialValue = null, doc, darkPaper) {
        value = withContext(Dispatchers.Default) {
            DocxHtmlRenderer.render(doc, darkMode = darkPaper, fontScale = 1.0f)
        }
    }
    val bgArgb = if (darkPaper) 0xFF121214.toInt() else 0xFFECEEF2.toInt()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(bgArgb)),
    ) {
        val docHtml = html
        if (docHtml == null) {
            LoadingIndicator(Modifier.align(Alignment.Center))
        } else {
            WebViewHtmlViewer(
                html = docHtml,
                surfaceArgb = bgArgb,
                fontScale = fontScale,
                onCreateClient = {
                    object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): WebResourceResponse? = if (request?.url?.toString() == "about:blank") {
                            null
                        } else {
                            WebResourceResponse(
                                "text/plain",
                                "UTF-8",
                                403,
                                "Blocked",
                                emptyMap(),
                                ByteArrayInputStream(ByteArray(0)),
                            )
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean = true
                    }
                },
                onLoadDocument = { webView, h ->
                    webView.loadDataWithBaseURL(null, h, "text/html", "UTF-8", null)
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
    val mergeLookup by produceState(SpreadsheetLayout.buildMergeLookup(emptyList()), sheet) {
        value = withContext(Dispatchers.Default) { SpreadsheetLayout.buildMergeLookup(sheet.mergedCells) }
    }
    var selectedCell by remember(sheetIndex) { mutableStateOf<Pair<Int, Int>?>(null) }
    var zoom by remember(sheetIndex) { mutableFloatStateOf(1.0f) }
    val hScroll = rememberScrollState()
    val headerBg = currentSurfaceColor(SurfaceLevel.INSET)
    val cellBg = currentSurfaceColor(SurfaceLevel.CARD)
    val gridLine = scheme.outlineVariant.copy(alpha = 0.6f)
    val query = searchQuery.trim()
    val rowNumW = (44f * zoom).coerceIn(28f, 88f).dp
    val headerH = (30f * zoom).coerceIn(22f, 52f).dp
    val rowH = (36f * zoom).coerceIn(22f, 68f).dp
    val cellFont = (13f * zoom).coerceIn(8f, 24f).sp
    val headerFont = (11f * zoom).coerceIn(7.5f, 18f).sp
    val cellPadH = (8f * zoom).coerceIn(3f, 16f).dp

    Column(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible = showSearch) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text(stringResource(R.string.office_sheet_search_ph)) },
                singleLine = true,
                shape = AppShapes.Full,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space16, vertical = 6.dp),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpace.space16, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.office_sheet_meta, sheet.name, sheet.rows.size, sheet.columnCount),
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (sheet.truncated) {
                Text(
                    text = stringResource(R.string.office_truncated_badge),
                    style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = AppTheme.status.warning,
                )
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(sheetIndex) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val e = awaitPointerEvent()
                            if (e.changes.count { it.pressed } >= 2) {
                                val z = e.calculateZoom()
                                if (z != 1f) {
                                    zoom = SpreadsheetLayout.clampZoom(zoom * z)
                                    e.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            }
                        } while (e.changes.any { it.pressed })
                    }
                },
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(headerBg)
                        .border(0.5.dp, gridLine),
                ) {
                    Box(
                        modifier = Modifier
                            .width(rowNumW)
                            .height(headerH)
                            .border(0.5.dp, gridLine),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("#", fontSize = headerFont, fontWeight = FontWeight.SemiBold, color = scheme.onSurfaceVariant)
                    }
                    Row(Modifier.horizontalScroll(hScroll)) {
                        for (c in 0 until sheet.columnCount) {
                            Box(
                                modifier = Modifier
                                    .width((sheet.colWidthsDp.getOrElse(c) { 96f } * zoom).dp)
                                    .height(headerH)
                                    .border(0.5.dp, gridLine),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = OfficeXmlUtils.columnLabel(c),
                                    fontSize = headerFont,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(cellBg),
                ) {
                    itemsIndexed(sheet.rows, key = { rIdx, _ -> rIdx }) { rIdx, rowCells ->
                        if (query.isNotEmpty() && rowCells.none { it.text.contains(query, ignoreCase = true) }) {
                            return@itemsIndexed
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (rIdx % 2 == 1) {
                                        scheme.surfaceContainerHighest.copy(alpha = 0.25f)
                                    } else {
                                        Color.Transparent
                                    },
                                ),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(rowNumW)
                                    .height(rowH)
                                    .background(headerBg.copy(alpha = 0.85f))
                                    .border(0.5.dp, gridLine),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("${rIdx + 1}", fontSize = headerFont, color = scheme.onSurfaceVariant)
                            }
                            Row(Modifier.horizontalScroll(hScroll)) {
                                for (c in 0 until sheet.columnCount) {
                                    if ((rIdx to c) in mergeLookup.hiddenCells) continue
                                    val merge = mergeLookup.spanAt[rIdx to c]
                                    val span = merge?.first ?: 1
                                    val rowSpan = merge?.second ?: 1
                                    var mergedW = 0f
                                    for (k in 0 until span) {
                                        if (c + k < sheet.columnCount) {
                                            mergedW += sheet.colWidthsDp.getOrElse(c + k) { 96f }
                                        }
                                    }
                                    val cell = rowCells.getOrNull(c) ?: continue
                                    val isSel = selectedCell == (rIdx to c)
                                    val isMatch = query.isNotEmpty() && cell.text.contains(query, ignoreCase = true)
                                    val bg = when {
                                        isMatch -> scheme.tertiaryContainer.copy(alpha = 0.65f)
                                        cell.backgroundArgb != null -> adaptColorForTheme(
                                            color = Color(cell.backgroundArgb),
                                            isDark = isDark,
                                            isBackground = true,
                                        )
                                        else -> Color.Transparent
                                    }
                                    val fg = when {
                                        isMatch -> scheme.onTertiaryContainer
                                        cell.textColorArgb != null -> adaptColorForTheme(
                                            color = Color(cell.textColorArgb),
                                            isDark = isDark,
                                            isBackground = false,
                                        )
                                        else -> scheme.onSurface
                                    }
                                    Box(
                                        modifier = Modifier
                                            .width((mergedW * zoom).dp)
                                            .height(rowH)
                                            .background(bg)
                                            .drawBehind {
                                                val st = (if (isSel) 2.dp else 0.5.dp).toPx()
                                                val col = if (isSel) scheme.primary else gridLine
                                                drawLine(col, Offset.Zero, Offset(0f, size.height), st)
                                                drawLine(col, Offset(size.width, 0f), Offset(size.width, size.height), st)
                                                if (rowSpan > 0) {
                                                    drawLine(col, Offset.Zero, Offset(size.width, 0f), st)
                                                }
                                                if (abs(rowSpan) == 1) {
                                                    drawLine(col, Offset(0f, size.height), Offset(size.width, size.height), st)
                                                }
                                            }
                                            .clickable { selectedCell = rIdx to c }
                                            .padding(horizontal = cellPadH),
                                        contentAlignment = if (cell.isNumeric) {
                                            Alignment.CenterEnd
                                        } else {
                                            Alignment.CenterStart
                                        },
                                    ) {
                                        Text(
                                            text = if (rowSpan < 0) "" else cell.text,
                                            fontSize = cellFont,
                                            fontWeight = if (cell.bold || rIdx == 0) {
                                                FontWeight.SemiBold
                                            } else {
                                                FontWeight.Normal
                                            },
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
            }
            FloatingZoomPill(
                scale = zoom,
                onScaleChange = { zoom = it },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp),
                mode = ZoomMode.SPREADSHEET,
            )
        }
        selectedCell?.let { (r, c) ->
            sheet.rows.getOrNull(r)?.getOrNull(c)
                ?.takeIf { it.text.isNotEmpty() || it.formula != null }
                ?.let { cell ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(cellBg)
                            .border(0.5.dp, scheme.outlineVariant)
                            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space8),
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TagBadge(
                            text = "${OfficeXmlUtils.columnLabel(c)}${r + 1}",
                            shape = AppShapes.Xs,
                            containerColor = scheme.primaryContainer,
                            contentColor = scheme.onPrimaryContainer,
                        )
                        Column(Modifier.weight(1f)) {
                            if (!cell.formula.isNullOrBlank()) {
                                Text(
                                    text = cell.formula,
                                    style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                                    color = scheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = cell.text.ifEmpty { stringResource(R.string.common_empty_parens) },
                                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                color = scheme.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { selectedCell = null }, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.office_close_detail),
                                modifier = Modifier.size(16.dp),
                                tint = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
        }
        if (doc.sheets.size > 1) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(headerBg)
                    .padding(horizontal = AppSpace.space12, vertical = AppSpace.space8),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(doc.sheets, key = { idx, s -> "${idx}_${s.name}" }) { idx, s ->
                    PillChip(
                        label = s.name,
                        selected = idx == sheetIndex,
                        onClick = { sheetIndex = idx },
                    )
                }
            }
        }
    }
}

@Composable
private fun PresentationContent(doc: ParsedDocument.Presentation, showNotes: Boolean) {
    val scheme = AppTheme.colorScheme
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState { doc.slides.size }
    val active = doc.slides.getOrNull(pager.currentPage)
    Column(Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
            ) { page ->
                var scale by remember(page) { mutableFloatStateOf(1f) }
                var offset by remember(page) { mutableStateOf(Offset.Zero) }
                val ts = rememberTransformableState { _, z, pan, _ ->
                    val next = (scale * z).coerceIn(1f, 3.5f)
                    scale = next
                    offset = if (next > 1.02f) offset + pan else Offset.Zero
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
                        .transformable(ts, canPan = { scale > 1.02f }),
                    contentAlignment = Alignment.Center,
                ) {
                    SlideCanvasCard(
                        slide = doc.slides[page],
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
        AnimatedVisibility(visible = showNotes && !active?.notes.isNullOrBlank()) {
            active?.notes?.let { notes ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space16, vertical = 6.dp)
                        .clip(AppShapes.Md)
                        .background(currentSurfaceColor(SurfaceLevel.CARD))
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = stringResource(R.string.office_speaker_notes),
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
        GlassSurface(
            shape = AppShapes.Full,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpace.space20, vertical = AppSpace.space12),
            preset = GlassPreset.PILL,
            useLiveBlur = false,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpace.space8, vertical = AppSpace.space4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) } },
                    enabled = pager.currentPage > 0,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.office_prev_page),
                    )
                }
                if (doc.slides.size > 1) {
                    OrigamiSlider(
                        value = pager.currentPage.toFloat(),
                        onValueChange = {
                            scope.launch { pager.scrollToPage(it.roundToInt().coerceIn(0, doc.slides.lastIndex)) }
                        },
                        modifier = Modifier.weight(1f),
                        valueRange = 0f..doc.slides.lastIndex.toFloat(),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Text(
                    text = "${pager.currentPage + 1} / ${doc.slides.size}",
                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.primary,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                IconButton(
                    onClick = {
                        scope.launch {
                            pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(doc.slides.lastIndex))
                        }
                    },
                    enabled = pager.currentPage < doc.slides.lastIndex,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.office_next_page),
                    )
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
    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(aspectRatio)
            .clip(AppShapes.Md)
            .background(slide.backgroundArgb?.let { Color(it) } ?: Color.White)
            .border(0.75.dp, Color.Black.copy(alpha = 0.14f), AppShapes.Md),
    ) {
        val sw = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val sh = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val ff = (maxWidth.value / 720f).coerceIn(0.42f, 1.35f)
        slide.backgroundImageKey?.let { imageBytes[it] }?.let {
            SlideBitmapImage(bytes = it, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        slide.elements.forEach { el ->
            val wDp = (maxWidth * el.w).coerceAtLeast(1.dp)
            val hDp = (maxHeight * el.h).coerceAtLeast(1.dp)
            val pos = Modifier
                .offset { IntOffset((el.x * sw).roundToInt(), (el.y * sh).roundToInt()) }
                .size(wDp, hDp)
            fun styledBox(shape: Shape, fill: Int?, stroke: Int?) = pos
                .clip(shape)
                .then(if (fill != null) Modifier.background(Color(fill)) else Modifier)
                .then(if (stroke != null) Modifier.border(1.dp, Color(stroke), shape) else Modifier)
            when (el) {
                is SlideElement.Shape -> {
                    val shape = if (el.isEllipse) {
                        CircleShape
                    } else {
                        AppShapes.of((minOf(wDp.value, hDp.value) * el.cornerRadiusFraction).dp)
                    }
                    Box(styledBox(shape, el.fillArgb, el.strokeArgb))
                }
                is SlideElement.Picture -> imageBytes[el.mediaKey]?.let {
                    SlideBitmapImage(bytes = it, contentScale = ContentScale.Fit, modifier = pos)
                }
                is SlideElement.TextBox -> Box(
                    modifier = styledBox(
                        shape = AppShapes.of((minOf(wDp.value, hDp.value) * el.cornerRadiusFraction).dp),
                        fill = el.fillArgb,
                        stroke = el.strokeArgb,
                    ).padding(horizontal = 4.dp, vertical = 2.dp),
                    contentAlignment = if (el.verticalAlignCenter) Alignment.CenterStart else Alignment.TopStart,
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        el.paragraphs.forEach { p ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                                if (p.listMarker != null) {
                                    Text(
                                        text = p.listMarker,
                                        fontSize = (14f * ff).sp,
                                        color = Color(0xFF222222),
                                        modifier = Modifier.padding(end = 4.dp),
                                    )
                                }
                                Text(
                                    text = buildStyledText(
                                        runs = p.runs,
                                        fontScale = ff,
                                        forceBold = false,
                                        defaultSp = 15f,
                                        defaultColor = Color(0xFF1A1A1A),
                                    ),
                                    textAlign = when (p.alignment) {
                                        DocAlign.LEFT -> TextAlign.Start
                                        DocAlign.CENTER -> TextAlign.Center
                                        DocAlign.RIGHT -> TextAlign.End
                                        DocAlign.JUSTIFY -> TextAlign.Justify
                                    },
                                    lineHeight = (16f * ff * 1.25f).sp,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                is SlideElement.Table -> Column(pos.border(0.5.dp, Color.Black.copy(alpha = 0.25f))) {
                    val rw = 1f / el.rows.size.coerceAtLeast(1)
                    el.rows.forEach { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(rw),
                        ) {
                            val cw = 1f / row.cells.size.coerceAtLeast(1)
                            row.cells.forEach { cell ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .weight(cw)
                                        .background(
                                            cell.backgroundArgb?.let { Color(it) }
                                                ?: if (row.isHeader) Color(0x18000000) else Color.Transparent,
                                        )
                                        .border(0.5.dp, Color.Black.copy(alpha = 0.2f))
                                        .padding(2.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    cell.blocks.filterIsInstance<DocBlock.Paragraph>().firstOrNull()?.let { p ->
                                        Text(
                                            text = buildStyledText(
                                                runs = p.runs,
                                                fontScale = ff,
                                                forceBold = row.isHeader,
                                                defaultSp = 12f,
                                                defaultColor = Color(0xFF1A1A1A),
                                            ),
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

@Composable
private fun SlideBitmapImage(bytes: ByteArray, contentScale: ContentScale, modifier: Modifier) {
    val bmp by produceState<Bitmap?>(initialValue = null, bytes) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                var s = 1
                while (opts.outWidth / s > 1280 || opts.outHeight / s > 1280) s *= 2
                BitmapFactory.decodeByteArray(
                    bytes,
                    0,
                    bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = s },
                )
            }.getOrNull()
        }
    }
    bmp?.let {
        Image(
            bitmap = remember(it) { it.asImageBitmap() },
            contentDescription = null,
            modifier = modifier,
            contentScale = contentScale,
        )
    }
}

private fun buildStyledText(
    runs: List<DocRun>,
    fontScale: Float,
    forceBold: Boolean,
    defaultSp: Float,
    defaultColor: Color,
): AnnotatedString = buildAnnotatedString {
    for (run in runs) {
        val start = length
        append(run.text)
        val decs = buildList {
            if (run.underline) add(TextDecoration.Underline)
            if (run.strikethrough) add(TextDecoration.LineThrough)
        }
        addStyle(
            style = SpanStyle(
                color = run.colorArgb?.let { Color(it) } ?: defaultColor,
                fontSize = ((run.fontSizeSp ?: defaultSp) * fontScale).coerceIn(7f, 44f).sp,
                fontWeight = if (forceBold || run.bold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (run.italic) FontStyle.Italic else FontStyle.Normal,
                textDecoration = if (decs.isNotEmpty()) TextDecoration.combine(decs) else null,
                background = run.highlightArgb?.let { Color(it) } ?: Color.Unspecified,
            ),
            start = start,
            end = length,
        )
    }
}

private fun adaptColorForTheme(color: Color, isDark: Boolean, isBackground: Boolean): Color =
    if (!isDark) {
        color
    } else {
        color.luminance().let { lum ->
            if (isBackground) {
                if (lum > 0.85f) Color.Transparent else color.copy(alpha = 0.55f)
            } else {
                if (lum < 0.12f) Color(0xFFEAEAEA) else color
            }
        }
    }
