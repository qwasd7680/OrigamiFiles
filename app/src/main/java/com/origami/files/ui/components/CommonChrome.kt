package com.origami.files.ui.components

import android.content.Context
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import com.origami.files.R
import com.origami.files.data.office.SpreadsheetLayout
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.ElevatedSurfaceTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import com.origami.files.ui.theme.toTabular
import kotlin.math.roundToInt

/**
 * Shared DESIGN.md v3 modal bottom sheet that applies [ElevatedSurfaceTheme] before evaluating
 * `containerColor` (fixing dark/OLED sheet elevation) and enforces [AppShapes.SheetTop].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrigamiBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberBottomSheetState(
        SheetValue.Hidden,
        setOf(SheetValue.Hidden, SheetValue.Expanded),
    ),
    shape: Shape = AppShapes.SheetTop,
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable ColumnScope.() -> Unit,
) {
    ElevatedSurfaceTheme {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            shape = shape,
            containerColor = currentSurfaceColor(SurfaceLevel.PAGE),
            contentColor = AppTheme.colorScheme.onSurface,
            dragHandle = dragHandle,
            modifier = modifier,
            content = content,
        )
    }
}

@Composable
fun PillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    count: Int? = null,
) {
    val scheme = AppTheme.colorScheme
    val background = if (selected) scheme.secondaryContainer else currentSurfaceColor(SurfaceLevel.INSET)
    val foreground = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant
    Row(
        modifier = modifier
            .clip(AppShapes.Full)
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space7),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = foreground,
                modifier = Modifier.size(AppSpace.space16),
            )
        }
        Text(
            text = if (count != null) "$label $count" else label,
            style = AppText.CAPTION1.style(
                emphasized = selected,
                fontFamily = AppTheme.fontFamily,
            ).toTabular(),
            color = foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun TagBadge(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = AppTheme.colorScheme.secondaryContainer,
    contentColor: Color = AppTheme.colorScheme.onSecondaryContainer,
    icon: ImageVector? = null,
) {
    Row(
        modifier = modifier
            .clip(AppShapes.Full)
            .background(containerColor)
            .padding(horizontal = AppSpace.space8, vertical = AppSpace.space3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space4),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(AppSpace.space12),
            )
        }
        Text(
            text = text,
            style = AppText.CAPTION2.style(
                emphasized = true,
                fontFamily = AppTheme.fontFamily,
            ).toTabular(),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun OrigamiSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        shape = AppShapes.Md,
        placeholder = { Text(text = placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                modifier = Modifier.size(AppSpace.space20),
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.common_clear),
                        modifier = Modifier.size(AppSpace.space18),
                    )
                }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = scheme.primary,
            unfocusedBorderColor = scheme.outlineVariant,
            focusedContainerColor = currentSurfaceColor(SurfaceLevel.INSET),
            unfocusedContainerColor = currentSurfaceColor(SurfaceLevel.INSET),
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun PrismSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
) {
    PrismListRow(
        title = title,
        subtitle = subtitle,
        leadingIcon = leadingIcon,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
            )
        },
        onClick = if (enabled) ({ onCheckedChange(!checked) }) else null,
        modifier = modifier,
    )
}

@Composable
fun ConfirmDeleteDialog(
    title: String,
    message: String,
    confirmLabel: String = stringResource(R.string.common_delete),
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = AppShapes.Card,
        title = {
            Text(
                text = title,
                style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            )
        },
        text = {
            Text(
                text = message,
                style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                color = AppTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            val colors = if (destructive) {
                ButtonDefaults.buttonColors(
                    containerColor = AppTheme.status.destructive,
                    contentColor = Color.White,
                )
            } else {
                ButtonDefaults.buttonColors()
            }
            Button(onClick = onConfirm, colors = colors) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
fun TextInputDialog(
    title: String,
    initialValue: String = "",
    placeholder: String = "",
    confirmLabel: String = stringResource(R.string.common_done),
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember(title, initialValue) { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = AppShapes.Card,
        title = {
            Text(
                text = title,
                style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            )
        },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                placeholder = if (placeholder.isNotEmpty()) ({ Text(placeholder) }) else null,
                singleLine = true,
                shape = AppShapes.Md,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(value.trim()) },
                enabled = value.isNotBlank(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
fun SubPageTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    sideMargin: Dp = AppTheme.spacing.mobileSideMargin,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = sideMargin, vertical = AppSpace.space10),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        GlassCircleButton(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = stringResource(R.string.common_back),
            onClick = onBack,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        actions()
    }
}

@Composable
fun AsyncProgressBanner(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onStop: (() -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(AppShapes.Md)
            .background(scheme.secondaryContainer.copy(alpha = 0.7f))
            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space10),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
    ) {
        LoadingIndicator(modifier = Modifier.size(AppSpace.space24))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily).toTabular(),
                color = scheme.onSecondaryContainer.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onStop != null) {
            IconButton(onClick = onStop, modifier = Modifier.size(AppSpace.space32)) {
                Icon(
                    imageVector = Icons.Rounded.Stop,
                    contentDescription = stringResource(R.string.common_cancel),
                    tint = scheme.onSecondaryContainer,
                    modifier = Modifier.size(AppSpace.space18),
                )
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun WebSettings.configurePreviewDefaults(fontScale: Float) {
    javaScriptEnabled = false
    allowFileAccess = false
    allowContentAccess = false
    allowFileAccessFromFileURLs = false
    allowUniversalAccessFromFileURLs = false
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

private class WebViewLoadState {
    var lastHtml: String? = null
    var lastQuery: String = ""
    var lastNextTick: Int = 0
}

@Composable
fun WebViewHtmlViewer(
    html: String,
    surfaceArgb: Int,
    fontScale: Float,
    searchQuery: String = "",
    searchNextTick: Int = 0,
    onCreateClient: (Context) -> WebViewClient,
    onLoadDocument: (WebView, String) -> Unit,
    onReleaseExtras: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val loadState = remember { WebViewLoadState() }
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(surfaceArgb)
                settings.configurePreviewDefaults(fontScale)
                webViewClient = onCreateClient(context)
            }
        },
        update = { webView ->
            webView.setBackgroundColor(surfaceArgb)
            val targetZoom = (fontScale * 100f).toInt().coerceIn(75, 175)
            if (webView.settings.textZoom != targetZoom) {
                webView.settings.textZoom = targetZoom
            }
            if (loadState.lastHtml != html) {
                loadState.lastHtml = html
                onLoadDocument(webView, html)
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
            onReleaseExtras()
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.clearHistory()
            webView.removeAllViews()
            webView.destroy()
        },
        modifier = modifier.fillMaxSize(),
    )
}

@Composable
fun MediaCoverCard(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    aspectRatio: Float = 1f,
    badgeText: String? = null,
    artwork: @Composable BoxScope.() -> Unit,
) {
    val scheme = AppTheme.colorScheme
    Column(
        modifier = modifier
            .clip(AppShapes.Md)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(AppSpace.space6),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .clip(AppShapes.Md)
                .background(currentSurfaceColor(SurfaceLevel.INSET)),
        ) {
            artwork()
            if (!badgeText.isNullOrBlank()) {
                TagBadge(
                    text = badgeText,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(AppSpace.space6),
                    containerColor = Color.Black.copy(alpha = 0.58f),
                    contentColor = Color.White,
                )
            }
        }
        Text(
            text = title,
            style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun EditModeCardOverlay(
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onRemove: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(AppShapes.Full)
            .background(AppTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f))
            .padding(horizontal = AppSpace.space4, vertical = AppSpace.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onMoveUp != null) {
            IconButton(onClick = onMoveUp, modifier = Modifier.size(AppSpace.space32)) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = null,
                    modifier = Modifier.size(AppSpace.space16),
                )
            }
        }
        if (onMoveDown != null) {
            IconButton(onClick = onMoveDown, modifier = Modifier.size(AppSpace.space32)) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = null,
                    modifier = Modifier.size(AppSpace.space16),
                )
            }
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove, modifier = Modifier.size(AppSpace.space32)) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.common_remove),
                    tint = AppTheme.status.destructive,
                    modifier = Modifier.size(AppSpace.space16),
                )
            }
        }
    }
}

internal enum class ZoomMode {
    TEXT,
    SPREADSHEET,
    ;

    fun adjust(scale: Float, increase: Boolean): Float {
        val direction = if (increase) 1 else -1
        return when (this) {
            TEXT -> (scale + direction * 0.1f).coerceIn(0.75f, 1.7f)
            SPREADSHEET -> SpreadsheetLayout.clampZoom(scale + direction * 0.2f)
        }
    }
}

@Composable
internal fun FloatingZoomPill(
    scale: Float,
    onScaleChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    mode: ZoomMode = ZoomMode.TEXT,
) {
    val scheme = AppTheme.colorScheme
    val isSpreadsheet = mode == ZoomMode.SPREADSHEET
    GlassSurface(modifier = modifier, shape = AppShapes.Full, preset = GlassPreset.PILL) {
        Row(
            modifier = Modifier.padding(horizontal = AppSpace.space4, vertical = AppSpace.space2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space2),
        ) {
            IconButton(
                onClick = { onScaleChange(mode.adjust(scale, increase = false)) },
                modifier = Modifier.size(AppSpace.space34),
            ) {
                Icon(
                    imageVector = if (isSpreadsheet) Icons.Rounded.Remove else Icons.Rounded.TextDecrease,
                    contentDescription = stringResource(
                        if (isSpreadsheet) R.string.office_zoom_out else R.string.office_font_smaller,
                    ),
                    tint = scheme.onSurface,
                    modifier = Modifier.size(AppSpace.space18),
                )
            }
            Text(
                text = "${(scale * 100).roundToInt()}%",
                style = AppText.CAPTION2.style(
                    emphasized = true,
                    fontFamily = AppTheme.fontFamily,
                ).toTabular(),
                color = scheme.onSurfaceVariant,
                modifier = Modifier
                    .clickable { onScaleChange(1.0f) }
                    .padding(AppSpace.space4),
            )
            IconButton(
                onClick = { onScaleChange(mode.adjust(scale, increase = true)) },
                modifier = Modifier.size(AppSpace.space34),
            ) {
                Icon(
                    imageVector = if (isSpreadsheet) Icons.Rounded.Add else Icons.Rounded.TextIncrease,
                    contentDescription = stringResource(
                        if (isSpreadsheet) R.string.office_zoom_in else R.string.office_font_larger,
                    ),
                    tint = scheme.onSurface,
                    modifier = Modifier.size(AppSpace.space18),
                )
            }
        }
    }
}

@Composable
fun PlayerLibraryScreenShell(
    title: String,
    subtitle: String,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    searchPlaceholder: String,
    modifier: Modifier = Modifier,
    headerActions: @Composable RowScope.() -> Unit = {},
    topBanner: @Composable ColumnScope.() -> Unit = {},
    filterRow: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val sideMargin = if (AppTheme.spacing.viewMode.isDesktop) {
        AppSpace.space20
    } else {
        AppTheme.spacing.mobileSideMargin
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = sideMargin, vertical = AppSpace.space10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = AppText.LARGE_TITLE.style(
                        emphasized = true,
                        fontFamily = AppTheme.fontFamily,
                    ),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily).toTabular(),
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            headerActions()
        }
        Column(
            modifier = Modifier.padding(horizontal = sideMargin),
            verticalArrangement = Arrangement.spacedBy(AppSpace.space8),
        ) {
            topBanner()
            filterRow()
        }
        if (searchQuery.isNotEmpty()) {
            Box(modifier = Modifier.padding(horizontal = sideMargin, vertical = AppSpace.space6)) {
                OrigamiSearchField(
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    placeholder = searchPlaceholder,
                )
            }
        }
        content()
    }
}

@Composable
internal fun OrigamiSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    colors: SliderColors = SliderDefaults.colors(),
) {
    val clampedValue = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)
    val sliderState = remember(steps, valueRange) {
        SliderState(
            value = clampedValue,
            steps = steps,
            trackRange = valueRange,
        )
    }
    LaunchedEffect(clampedValue, sliderState) {
        if (sliderState.value != clampedValue) {
            sliderState.value = clampedValue
        }
    }
    Slider(
        state = sliderState,
        // Only the caller's accepted value should move the thumb (e.g. a whole page).
        onValueChange = { next -> latestOnValueChange(next) },
        modifier = modifier,
        enabled = enabled,
        onValueChangeFinished = if (onValueChangeFinished != null) {
            { latestOnValueChangeFinished?.invoke() }
        } else {
            null
        },
        colors = colors,
    )
}

@Composable
internal fun rememberSyncedTextFieldState(
    value: String,
    onValueChange: (String) -> Unit,
): TextFieldState {
    val state = rememberTextFieldState(initialText = value)
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    // A parent can normalize an edit back to the previous value (e.g. pasting a server URI).
    // Reconcile that edit too, but never overwrite newer input that hasn't been submitted.
    var lastEdit by remember(state) { mutableStateOf(state.text.toString()) }
    val submitted = lastEdit
    LaunchedEffect(value, submitted) {
        if (submitted != value && state.text.toString() == submitted) {
            state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { current ->
            lastEdit = current
            if (current != latestValue) {
                latestOnValueChange(current)
            }
        }
    }
    return state
}
