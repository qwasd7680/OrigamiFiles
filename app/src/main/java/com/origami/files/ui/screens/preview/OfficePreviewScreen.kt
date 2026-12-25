package com.origami.files.ui.screens.preview

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.res.stringResource
import com.origami.files.R
import com.origami.files.i18n.AppStrings

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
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
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SpeakerNotes
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material3.Button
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
import androidx.compose.ui.input.pointer.positionChanged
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
import androidx.compose.ui.viewinterop.AndroidView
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
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun OfficePreviewScreen(
    item: FileItem,
    remoteLoader: (suspend () -> Result<FileItem>)? = null,
    onClose: () -> Unit,
    onOpenExternal: ((FileItem) -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    val pageBg = currentSurfaceColor(SurfaceLevel.PAGE)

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
        val targetItem = if (remoteLoader != null) {
            val loaded = remoteLoader()
            if (loaded.isFailure) {
                errorMessage = loaded.exceptionOrNull()?.message ?: AppStrings.get(R.string.office_err_remote)
                loading = false
                return@LaunchedEffect
            }
            loaded.getOrThrow()
        } else {
            item
        }
        resolvedItem = targetItem
        val result = withContext(Dispatchers.IO) {
            OfficeDocumentParser.parse(File(targetItem.path), targetItem.extension)
        }
        result.onSuccess { doc ->
            parsed = doc
        }.onFailure { err ->
            errorMessage = err.message ?: AppStrings.get(R.string.office_err_parse)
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
                    contentDescription = stringResource(R.string.common_back),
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
                            icon = if (wordDarkPaper) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = stringResource(if (wordDarkPaper) R.string.office_paper_light else R.string.office_paper_dark),
                            onClick = { wordDarkPaper = !wordDarkPaper },
                            useLiveBlur = false,
                        )
                        GlassCircleButton(
                            icon = Icons.Rounded.TextDecrease,
                            contentDescription = stringResource(R.string.office_font_smaller),
                            onClick = { wordFontScale = (wordFontScale - 0.1f).coerceAtLeast(0.75f) },
                            useLiveBlur = false,
                        )
                        GlassCircleButton(
                            icon = Icons.Rounded.TextIncrease,
                            contentDescription = stringResource(R.string.office_font_larger),
                            onClick = { wordFontScale = (wordFontScale + 0.1f).coerceAtMost(1.7f) },
                            useLiveBlur = false,
                        )
                    }
                    is ParsedDocument.Spreadsheet -> {
                        GlassCircleButton(
                            icon = if (showSearch) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = stringResource(if (showSearch) R.string.office_search_close else R.string.office_search_cells),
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
                            contentDescription = stringResource(if (showNotes) R.string.office_notes_hide else R.string.office_notes_show),
                            onClick = { showNotes = !showNotes },
                            useLiveBlur = false,
                        )
                    }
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
                            text = stringResource(R.string.office_legacy_banner),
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
                                text = stringResource(if (remoteLoader != null) R.string.office_loading_remote else R.string.office_loading_local, badgeLabel),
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
                                title = stringResource(R.string.office_err_title),
                                description = errorMessage.orEmpty(),
                            )
                            if (onOpenExternal != null && !resolvedItem.isRemoteSmb) {
                                Button(
                                    onClick = { onOpenExternal(resolvedItem) },
                                    shape = AppShapes.Full,
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.office_open_external_btn))
                                }
                            }
                        }
                    }
                    parsed is ParsedDocument.Word -> {
                        WordDocumentContent(
                            doc = parsed as ParsedDocument.Word,
                            fontScale = wordFontScale,
                            darkPaper = wordDarkPaper,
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

// ------------------------- Word Rendered A4 Page Viewer -------------------------

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WordDocumentContent(
    doc: ParsedDocument.Word,
    fontScale: Float,
    darkPaper: Boolean,
) {
    val html by produceState<String?>(initialValue = null, doc, darkPaper, fontScale) {
        value = withContext(Dispatchers.Default) {
            DocxHtmlRenderer.render(doc, darkMode = darkPaper, fontScale = fontScale)
        }
    }
    var lastLoadedHtml by remember { mutableStateOf<String?>(null) }
    val bgArgb = if (darkPaper) 0xFF121214.toInt() else 0xFFECEEF2.toInt()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(bgArgb)),
    ) {
        val currentHtml = html
        if (currentHtml == null) {
            LoadingIndicator(modifier = Modifier.align(Alignment.Center))
        } else {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        setBackgroundColor(bgArgb)
                        settings.apply {
                            javaScriptEnabled = false
                            allowFileAccess = false
                            allowContentAccess = false
                            @Suppress("DEPRECATION")
                            allowFileAccessFromFileURLs = false
                            @Suppress("DEPRECATION")
                            allowUniversalAccessFromFileURLs = false
                            blockNetworkLoads = true
                            blockNetworkImage = true
                            cacheMode = WebSettings.LOAD_NO_CACHE
                            setSupportZoom(true)
                            builtInZoomControls = true
                            displayZoomControls = false
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            defaultTextEncodingName = "UTF-8"
                        }
                    }
                },
                update = { webView ->
                    webView.setBackgroundColor(bgArgb)
                    if (lastLoadedHtml != currentHtml) {
                        lastLoadedHtml = currentHtml
                        webView.loadDataWithBaseURL(null, currentHtml, "text/html", "UTF-8", null)
                    }
                },
                onRelease = { webView ->
                    webView.stopLoading()
                    webView.loadUrl("about:blank")
                    webView.clearHistory()
                    webView.removeAllViews()
                    webView.destroy()
                },
                modifier = Modifier.fillMaxSize(),
            )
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
    val mergeLookup by produceState(SpreadsheetLayout.buildMergeLookup(emptyList()), sheet) {
        value = SpreadsheetLayout.buildMergeLookup(emptyList())
        value = withContext(Dispatchers.Default) { SpreadsheetLayout.buildMergeLookup(sheet.mergedCells) }
    }
    var selectedCell by remember(sheetIndex) { mutableStateOf<Pair<Int, Int>?>(null) }
    var zoom by remember(sheetIndex) { mutableFloatStateOf(1.0f) }
    val hScroll = rememberScrollState()
    val headerBg = currentSurfaceColor(SurfaceLevel.INSET)
    val cellBg = currentSurfaceColor(SurfaceLevel.CARD)
    val gridLine = scheme.outlineVariant.copy(alpha = 0.6f)
    val query = searchQuery.trim()

    val rowNumWidth = (44f * zoom).coerceIn(28f, 88f).dp
    val headerHeight = (30f * zoom).coerceIn(22f, 52f).dp
    val rowHeight = (36f * zoom).coerceIn(22f, 68f).dp
    val cellFontSp = (13f * zoom).coerceIn(8f, 24f).sp
    val headerFontSp = (11f * zoom).coerceIn(7.5f, 18f).sp
    val cellPadH = (8f * zoom).coerceIn(3f, 16f).dp

    Column(modifier = Modifier.fillMaxSize()) {
        // Optional search bar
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

        // Info & truncated notice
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

        // Zoomable grid area (2-finger pinch scales crisp vector text & cells without blocking 1-finger scroll)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(sheetIndex) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount >= 2) {
                                val zoomFactor = event.calculateZoom()
                                if (zoomFactor != 1f) {
                                    zoom = SpreadsheetLayout.clampZoom(zoom * zoomFactor)
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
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
                            .height(headerHeight)
                            .border(0.5.dp, gridLine),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "#",
                            fontSize = headerFontSp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    Row(modifier = Modifier.horizontalScroll(hScroll)) {
                        for (c in 0 until sheet.columnCount) {
                            val colW = (sheet.colWidthsDp.getOrElse(c) { 96f } * zoom).dp
                            Box(
                                modifier = Modifier
                                    .width(colW)
                                    .height(headerHeight)
                                    .border(0.5.dp, gridLine),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = OfficeXmlUtils.columnLabel(c),
                                    fontSize = headerFontSp,
                                    fontWeight = FontWeight.SemiBold,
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
                                    .height(rowHeight)
                                    .background(headerBg.copy(alpha = 0.85f))
                                    .border(0.5.dp, gridLine),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "${rIdx + 1}",
                                    fontSize = headerFontSp,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                            Row(modifier = Modifier.horizontalScroll(hScroll)) {
                                for (c in 0 until sheet.columnCount) {
                                    if ((rIdx to c) in mergeLookup.hiddenCells) continue
                                    val merge = mergeLookup.spanAt[rIdx to c]
                                    val span = merge?.first ?: 1
                                    val rowSpan = merge?.second ?: 1
                                    var mergedWidthDp = 0f
                                    for (k in 0 until span) {
                                        val colIdx = c + k
                                        if (colIdx < sheet.columnCount) {
                                            mergedWidthDp += sheet.colWidthsDp.getOrElse(colIdx) { 96f }
                                        }
                                    }
                                    val cell = rowCells.getOrNull(c) ?: continue
                                    val colW = (mergedWidthDp * zoom).dp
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
                                            .height(rowHeight)
                                            .background(bg)
                                            .drawBehind {
                                                val stroke = (if (isSelected) 2.dp else 0.5.dp).toPx()
                                                val color = if (isSelected) scheme.primary else gridLine
                                                val topRight = Offset(size.width, 0f)
                                                val bottomLeft = Offset(0f, size.height)
                                                val bottomRight = Offset(size.width, size.height)
                                                drawLine(color, Offset.Zero, bottomLeft, stroke)
                                                drawLine(color, topRight, bottomRight, stroke)
                                                if (rowSpan > 0) drawLine(color, Offset.Zero, topRight, stroke)
                                                if (kotlin.math.abs(rowSpan) == 1) drawLine(color, bottomLeft, bottomRight, stroke)
                                            }
                                            .clickable { selectedCell = rIdx to c }
                                            .padding(horizontal = cellPadH),
                                        contentAlignment = if (cell.isNumeric) Alignment.CenterEnd else Alignment.CenterStart,
                                    ) {
                                        Text(
                                            text = if (rowSpan < 0) "" else cell.text,
                                            fontSize = cellFontSp,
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
            }

            // Floating compact zoom pill (- / 100% / +)
            GlassSurface(
                shape = AppShapes.Full,
                preset = GlassPreset.PILL,
                useLiveBlur = false,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    IconButton(
                        onClick = { zoom = SpreadsheetLayout.clampZoom(zoom - 0.2f) },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(Icons.Rounded.Remove, stringResource(R.string.office_zoom_out), modifier = Modifier.size(16.dp), tint = scheme.onSurface)
                    }
                    Text(
                        text = "${(zoom * 100).roundToInt()}%",
                        style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = if (kotlin.math.abs(zoom - 1f) > 0.02f) scheme.primary else scheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(AppShapes.Full)
                            .clickable { zoom = 1f }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                    IconButton(
                        onClick = { zoom = SpreadsheetLayout.clampZoom(zoom + 0.2f) },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(Icons.Rounded.Add, stringResource(R.string.office_zoom_in), modifier = Modifier.size(16.dp), tint = scheme.onSurface)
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
                text = value.ifEmpty { stringResource(R.string.common_empty_parens) },
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onClear, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Rounded.Close, stringResource(R.string.office_close_detail), modifier = Modifier.size(16.dp), tint = scheme.onSurfaceVariant)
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
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.office_prev_page))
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
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.office_next_page))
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
