package com.origami.files.ui.screens.preview

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.font.FontDocument
import com.origami.files.data.font.FontInfo
import com.origami.files.data.font.FontPreview
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.FilePreviewTopBar
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.OrigamiSlider
import com.origami.files.ui.components.PillChip
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.components.Segment
import com.origami.files.ui.components.SegmentedPicker
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.FontSampleSize
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.toTabular
import java.io.FileNotFoundException
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

@Composable
internal fun FontPreviewScreen(
    item: FileItem,
    load: suspend () -> FileItem,
    onClose: () -> Unit,
    onOpenExternal: (FileItem) -> Unit,
    onCopy: (String, String) -> Unit,
) {
    var attempt by remember(item) { mutableIntStateOf(0) }
    var prepared by remember(item) { mutableStateOf<FileItem?>(null) }
    var font by remember(item) { mutableStateOf<FontPreview?>(null) }
    var names by remember(item) { mutableStateOf<List<String?>>(emptyList()) }
    var faceIndex by rememberSaveable(item.path) { mutableIntStateOf(0) }
    val context = LocalContext.current
    var error by remember(item) { mutableStateOf<Int?>(null) }
    LaunchedEffect(item, attempt) {
        val started = SystemClock.elapsedRealtime()
        error = null
        prepared = null
        names = emptyList()
        try {
            val local = load()
            prepared = local
            FontDocument.use(local, context.cacheDir) { document ->
                withContext(Dispatchers.Main.immediate) {
                    names = document.names
                    if (faceIndex !in names.indices) faceIndex = 0
                    snapshotFlow { faceIndex }.collectLatest { index ->
                        error = null
                        try {
                            val decoded = document.read(index)
                            delay(AppDurations.PREVIEW_LOADING_MIN_MS - (SystemClock.elapsedRealtime() - started))
                            font = decoded
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            font = null
                            error = R.string.font_preview_invalid
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = when {
                e is FileNotFoundException || e is SecurityException -> R.string.err_no_permission_or_missing
                prepared == null -> R.string.font_preview_read_error
                else -> R.string.font_preview_invalid
            }
        }
    }
    val subtitle = listOfNotNull(
        item.extension.uppercase(),
        item.sizeBytes.takeIf { it > 0 }?.let { FileFormatters.formatBytes(it) },
        item.remoteProtocol?.label,
    ).joinToString(" · ")
    Column(
        modifier = Modifier.fillMaxSize().background(currentSurfaceColor(SurfaceLevel.PAGE))
            .navigationBarsPadding().imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FilePreviewTopBar(
            title = item.name,
            subtitle = subtitle,
            onBack = onClose,
            actionCount = if (names.size > 1) 2 else 1,
        ) {
            if (names.size > 1 && faceIndex in names.indices) {
                FontFacePicker(names, faceIndex) { faceIndex = it }
            }
            GlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = stringResource(R.string.office_open_external_cd),
                onClick = { onOpenExternal(prepared ?: item) },
            )
        }
        val loaded = font
        val problem = error
        when {
            loaded != null -> FontBody(loaded, item, onCopy)
            problem != null -> EmptyStateView(
                icon = FileCategory.FONT.icon,
                title = stringResource(R.string.font_preview_failed),
                description = stringResource(problem),
                actionLabel = stringResource(R.string.common_retry),
                onAction = { attempt++ },
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            )
            else -> {
                var slow by remember(attempt) { mutableStateOf(false) }
                LaunchedEffect(attempt) {
                    delay(AppDurations.PREVIEW_SLOW_MS)
                    slow = true
                }
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space12, Alignment.CenterVertically),
                ) {
                    ContainedLoadingIndicator()
                    if (slow) Text(stringResource(R.string.state_loading_slow), color = AppTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun FontFacePicker(names: List<String?>, selected: Int, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    FilledTonalButton(
        shape = AppShapes.Full,
        onClick = {
            focus.clearFocus()
            open = true
        },
        contentPadding = PaddingValues(start = AppSpace.space12, end = AppSpace.space6),
    ) {
        Text(
            stringResource(R.string.font_preview_face_number, selected + 1, names.size),
            style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
        )
        Icon(Icons.Rounded.ArrowDropDown, null)
    }
    if (open) OrigamiBottomSheet(onDismissRequest = { open = false }) {
        Text(
            stringResource(R.string.font_preview_choose_face),
            style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = AppTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = AppTheme.spacing.listInsets.margin, vertical = AppSpace.space12),
        )
        LazyColumn(
            state = rememberLazyListState(initialFirstVisibleItemIndex = selected),
            contentPadding = PaddingValues(bottom = AppSpace.space24),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(names.size) { index ->
                PrismListRow(
                    title = names[index] ?: stringResource(R.string.font_preview_face_number, index + 1, names.size),
                    titleMaxLines = 4,
                    titleColor = if (index == selected) AppTheme.colorScheme.primary else AppTheme.colorScheme.onSurface,
                    trailing = {
                        if (index == selected) Icon(
                            Icons.Rounded.Check,
                            stringResource(R.string.common_selected),
                            tint = AppTheme.colorScheme.primary,
                        )
                    },
                    onClick = {
                        open = false
                        onSelect(index)
                    },
                )
                if (index < names.lastIndex) ListRowDivider()
            }
        }
    }
}

@Composable
private fun FontBody(font: FontPreview, item: FileItem, onCopy: (String, String) -> Unit) {
    val info = font.info
    val margin = AppTheme.spacing.listInsets.margin
    var grid by rememberSaveable(item.path) { mutableStateOf(false) }
    val holder = rememberSaveableStateHolder()
    val family = remember(font) { FontFamily(font.typeface) }
    val style = AppText.LARGE_TITLE.style(fontFamily = family).copy(
        fontWeight = FontWeight(font.typeface.weight),
        fontStyle = if (font.typeface.isItalic) FontStyle.Italic else FontStyle.Normal,
        fontSynthesis = FontSynthesis.None,
        color = AppTheme.colorScheme.onSurface,
    )
    Column(
        Modifier.widthIn(max = AppSizes.formMaxWidth).fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        if (info.characters.isNotEmpty()) {
            SegmentedPicker(
                options = listOf(
                    Segment(false, stringResource(R.string.font_preview_try)),
                    Segment(true, stringResource(R.string.font_preview_characters, info.characters.size)),
                ),
                selected = grid,
                onSelect = { grid = it },
                labelToken = AppText.SUBHEADLINE,
                modifier = Modifier.padding(horizontal = margin),
            )
        }
        holder.SaveableStateProvider(grid) {
            if (grid && info.characters.isNotEmpty()) {
                CharacterGrid(info, style, onCopy)
            } else {
                Specimen(font, item, style)
            }
        }
    }
}

private fun samples(info: FontInfo): List<Pair<String, String>> {
    val language = AppStrings.activeLocale().language
    val sentences = listOf(
        "en" to ("Aa" to "The quick brown fox jumps over the lazy dog."),
        "zh" to ("中文" to "风吹过竹林，月光落在纸上。"),
        "ja" to ("日本語" to "春の風に、花びらが舞う。"),
        "ar" to ("العربية" to "الخط العربي فن جميل"),
    ).sortedByDescending { it.first == language }.map { it.second }.filter { info.supports(it.second) }
    return buildList {
        if (sentences.isEmpty()) add(AppStrings.get(R.string.font_preview_sample) to info.sample())
        addAll(sentences)
        if (info.supports("0123456789")) add("123" to "0123456789")
    }
}

@Composable
private fun Specimen(font: FontPreview, item: FileItem, style: TextStyle) {
    val info = font.info
    val scheme = AppTheme.colorScheme
    val margin = AppTheme.spacing.listInsets.margin
    val options = remember(font) { samples(info) }
    val initial = options.first().second
    val text = rememberTextFieldState(initial, TextRange.Zero)
    var size by rememberSaveable { mutableFloatStateOf(FontSampleSize.initial) }
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val height = AppTheme.spacing.ap(AppSizes.fontSpecimenHeight)
    val lineHeight = (size * FontSampleSize.lineHeightScale).sp
    val lines = with(LocalDensity.current) {
        ((height - AppSpace.space16 * 2).toPx() / lineHeight.toPx()).toInt().coerceAtLeast(1)
    }
    val inputLabel = stringResource(R.string.font_preview_edit)
    val sizeLabel = stringResource(R.string.font_preview_size)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = AppSpace.space32),
    ) {
        DashboardCard(modifier = Modifier.fillMaxWidth().padding(horizontal = margin)) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space12)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        info.fullName ?: info.family ?: item.name.substringBeforeLast('.'),
                        style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = {
                        requester.requestFocus()
                        text.edit { selection = TextRange(0, length) }
                        keyboard?.show()
                    }) {
                        Icon(Icons.Rounded.Edit, inputLabel, tint = scheme.primary)
                    }
                    IconButton(onClick = {
                        focus.clearFocus()
                        text.setTextAndPlaceCursorAtEnd(initial)
                        size = FontSampleSize.initial
                    }) {
                        Icon(Icons.Rounded.RestartAlt, stringResource(R.string.font_preview_reset), tint = scheme.onSurfaceVariant)
                    }
                }
                // Keep the slider in place while resizing. Long samples scroll inside the field.
                BasicTextField(
                    state = text,
                    inputTransformation = InputTransformation.maxLengthTrim(2048),
                    textStyle = style.copy(fontSize = size.sp, lineHeight = lineHeight),
                    cursorBrush = SolidColor(scheme.primary),
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = lines),
                    modifier = Modifier.fillMaxWidth().focusRequester(requester)
                        .semantics { contentDescription = inputLabel },
                    decorator = { field ->
                        Box(
                            Modifier.fillMaxWidth().clip(AppShapes.Md)
                                .background(currentSurfaceColor(SurfaceLevel.BLOCK))
                                .height(height).padding(AppSpace.space16),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (text.text.isEmpty()) {
                                Text(inputLabel, color = scheme.onSurfaceVariant, style = AppText.BODY.style(fontFamily = AppTheme.fontFamily))
                            }
                            field()
                        }
                    },
                )
                if (!info.supports(text.text.toString())) {
                    Text(
                        stringResource(R.string.font_preview_fallback),
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (options.size > 1) FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
                ) {
                    options.forEach { (label, sample) ->
                        PillChip(
                            label = label,
                            selected = text.text.contentEquals(sample),
                            onClick = {
                                focus.clearFocus()
                                text.setTextAndPlaceCursorAtEnd(sample)
                            },
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
                ) {
                    Text(sizeLabel, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant)
                    OrigamiSlider(
                        value = size,
                        onValueChange = { size = it.roundToInt().toFloat() },
                        valueRange = FontSampleSize.range,
                        modifier = Modifier.weight(1f).semantics { contentDescription = sizeLabel },
                    )
                    Text(
                        stringResource(R.string.font_preview_sp, size.toInt()),
                        style = AppText.CALLOUT.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
                        color = scheme.primary,
                    )
                }
            }
        }
        ListSectionHeader(stringResource(R.string.font_preview_info), topPadding = AppSpace.space20)
        GroupedListSection {
            val rows = listOfNotNull(
                info.family?.let { R.string.font_preview_family to it },
                info.style?.let { R.string.font_preview_style to it },
                R.string.font_preview_weight to font.typeface.weight.toString(),
                info.glyphCount?.let { R.string.font_preview_glyphs to it.toString() },
                info.version?.let { R.string.font_preview_version to it },
            )
            rows.forEachIndexed { index, (key, value) ->
                if (index != 0) ListRowDivider()
                if (value.length > 24 || (value.length > 8 && AppTheme.spacing.compactLabels)) {
                    PrismListRow(title = stringResource(key), subtitle = value, subtitleMaxLines = 5)
                } else {
                    PrismListRow(title = stringResource(key), value = value)
                }
            }
        }
    }
}

@Composable
private fun CharacterGrid(info: FontInfo, style: TextStyle, onCopy: (String, String) -> Unit) {
    val scheme = AppTheme.colorScheme
    val spacing = AppTheme.spacing
    val state = rememberLazyGridState()
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(query, info) { info.findCharacters(query) }
    Column(
        Modifier.fillMaxSize().padding(horizontal = spacing.listInsets.margin),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it.take(128)
                state.requestScrollToItem(0)
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = AppShapes.Md,
            label = { Text(stringResource(R.string.font_preview_search)) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = if (query.isEmpty()) null else {
                { IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, stringResource(R.string.common_clear)) } }
            },
        )
        Text(
            stringResource(if (filtered.isEmpty()) R.string.font_preview_no_characters else R.string.font_preview_copy),
            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(AppSpace.space72 * spacing.fontScale.coerceAtLeast(1f)),
            state = state,
            verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
        ) {
            items(filtered.size, key = { filtered[it] }) { index ->
                val code = filtered[index]
                val glyph = remember(code) { String(Character.toChars(code)) }
                val unicode = remember(code) { "U+" + code.toString(16).uppercase().padStart(4, '0') }
                Column(
                    modifier = Modifier.clip(AppShapes.Md).background(currentSurfaceColor(SurfaceLevel.CARD))
                        .clickable(onClickLabel = stringResource(R.string.common_copy)) { onCopy(unicode, glyph) }
                        .padding(vertical = AppSpace.space12),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
                ) {
                    Text(glyph, style = style, maxLines = 1, overflow = TextOverflow.Clip)
                    Text(unicode, style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily).toTabular(), color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}
