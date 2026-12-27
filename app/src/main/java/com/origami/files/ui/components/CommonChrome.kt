package com.origami.files.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.origami.files.R
import com.origami.files.ui.theme.*

/**
 * Shared DESIGN.md v3 modal bottom sheet that applies [ElevatedSurfaceTheme] BEFORE evaluating
 * `containerColor` (fixing dark/OLED sheet elevation) and enforces `AppShapes.SheetTop`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrigamiBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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

/** Shared selectable pill chip / filter tab replacing 10 duplicate local chip implementations. */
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
    val bg = if (selected) scheme.secondaryContainer else currentSurfaceColor(SurfaceLevel.INSET)
    val fg = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant
    Row(
        modifier = modifier
            .clip(AppShapes.Full)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = AppSpace.space12, vertical = AppSpace.space7),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(AppSpace.space16))
        }
        Text(
            text = if (count != null) "$label $count" else label,
            style = AppText.CAPTION1.style(emphasized = selected, fontFamily = AppTheme.fontFamily).toTabular(),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Compact colored badge pill for tags, sources, status labels, and version chips. */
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
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(AppSpace.space12))
        }
        Text(
            text = text,
            style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Shared search input field with clear button. */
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
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(AppSpace.space20)) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_clear), modifier = Modifier.size(AppSpace.space18))
                }
            }
        } else null,
        singleLine = true,
        shape = AppShapes.Md,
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

/** Grouped-list row with trailing Material 3 Switch. */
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
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        },
        onClick = if (enabled) ({ onCheckedChange(!checked) }) else null,
        modifier = modifier,
    )
}

/** Shared destructive confirmation dialog. */
@Composable
fun ConfirmDeleteDialog(
    title: String,
    message: String,
    confirmLabel: String = stringResource(R.string.common_delete),
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = true,
) {
    val scheme = AppTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = AppShapes.Card,
        title = { Text(title, style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily)) },
        text = { Text(message, style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = if (destructive) {
                    ButtonDefaults.buttonColors(containerColor = AppTheme.status.destructive, contentColor = Color.White)
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

/** Shared single-field text input dialog (rename / create folder / playlist name). */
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
        title = { Text(title, style = AppText.TITLE3.style(emphasized = true, fontFamily = AppTheme.fontFamily)) },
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
            Button(onClick = { onConfirm(value.trim()) }, enabled = value.isNotBlank()) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

/** Shared top bar for Settings sub-pages, APK screens, and preview screens. */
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

/** Shared compact progress banner for library scans and metadata scraping. */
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
            Text(title, style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily).toTabular(), color = scheme.onSecondaryContainer.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onStop != null) {
            IconButton(onClick = onStop, modifier = Modifier.size(AppSpace.space32)) {
                Icon(Icons.Rounded.Stop, contentDescription = stringResource(R.string.common_cancel), tint = scheme.onSecondaryContainer, modifier = Modifier.size(AppSpace.space18))
            }
        }
    }
}

/** Shared WebView HTML viewer wrapper used by Markdown and DOCX previews. */
@Composable
fun WebViewHtmlViewer(
    html: String,
    surfaceArgb: Int,
    fontScale: Float,
    searchQuery: String = "",
    searchNextTick: Int = 0,
    onCreateClient: (android.content.Context) -> android.webkit.WebViewClient,
    onLoadDocument: (android.webkit.WebView, String) -> Unit,
    onReleaseExtras: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val loadState = remember {
        object {
            var lastHtml: String? = null
            var lastQuery = ""
            var lastNextTick = 0
        }
    }
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { ctx ->
            android.webkit.WebView(ctx).apply {
                layoutParams = android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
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
                    blockNetworkLoads = false
                    blockNetworkImage = false
                    cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    textZoom = (fontScale * 100f).toInt().coerceIn(75, 175)
                    defaultTextEncodingName = "UTF-8"
                }
                webViewClient = onCreateClient(ctx)
            }
        },
        update = { webView ->
            webView.setBackgroundColor(surfaceArgb)
            val targetZoom = (fontScale * 100f).toInt().coerceIn(75, 175)
            if (webView.settings.textZoom != targetZoom) webView.settings.textZoom = targetZoom
            if (loadState.lastHtml != html) {
                loadState.lastHtml = html
                onLoadDocument(webView, html)
            }
            if (loadState.lastQuery != searchQuery) {
                loadState.lastQuery = searchQuery
                if (searchQuery.isBlank()) webView.clearMatches() else webView.findAllAsync(searchQuery)
            }
            if (loadState.lastNextTick != searchNextTick) {
                loadState.lastNextTick = searchNextTick
                if (searchQuery.isNotBlank()) webView.findNext(true)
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

/** Shared horizontal/grid media cover card for Player Home, Video, and Music screens. */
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
        modifier = modifier.clip(AppShapes.Md).clickable(onClick = onClick),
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
                    containerColor = Color.Black.copy(alpha = 0.58f),
                    contentColor = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(AppSpace.space6),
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

/** Shared edit-mode card overlay for reordering/removing bento cards on Home & Player Home. */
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
                Icon(Icons.Rounded.ArrowUpward, contentDescription = null, modifier = Modifier.size(AppSpace.space16))
            }
        }
        if (onMoveDown != null) {
            IconButton(onClick = onMoveDown, modifier = Modifier.size(AppSpace.space32)) {
                Icon(Icons.Rounded.ArrowDownward, contentDescription = null, modifier = Modifier.size(AppSpace.space16))
            }
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove, modifier = Modifier.size(AppSpace.space32)) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_remove), tint = AppTheme.status.destructive, modifier = Modifier.size(AppSpace.space16))
            }
        }
    }
}

/** Shared floating zoom control pill for WebView document viewers (Markdown & Office). */
@Composable
fun FloatingZoomPill(
    fontScale: Float,
    onFontScaleChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    GlassSurface(shape = AppShapes.Full, preset = GlassPreset.PILL, modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space2),
            modifier = Modifier.padding(horizontal = AppSpace.space4, vertical = AppSpace.space2),
        ) {
            IconButton(onClick = { onFontScaleChange((fontScale - 0.1f).coerceAtLeast(0.75f)) }, modifier = Modifier.size(AppSpace.space34)) {
                Icon(Icons.Rounded.TextDecrease, contentDescription = stringResource(R.string.office_font_smaller), tint = scheme.onSurface, modifier = Modifier.size(AppSpace.space18))
            }
            Text(
                text = "${(fontScale * 100).toInt()}%",
                style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
                color = scheme.onSurfaceVariant,
                modifier = Modifier.clickable { onFontScaleChange(1.0f) }.padding(horizontal = AppSpace.space4, vertical = AppSpace.space4),
            )
            IconButton(onClick = { onFontScaleChange((fontScale + 0.1f).coerceAtMost(1.7f)) }, modifier = Modifier.size(AppSpace.space34)) {
                Icon(Icons.Rounded.TextIncrease, contentDescription = stringResource(R.string.office_font_larger), tint = scheme.onSurface, modifier = Modifier.size(AppSpace.space18))
            }
        }
    }
}

/** Shared library screen shell for PlayerMusicScreen & PlayerVideoScreen (header + search + banner + body). */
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
    val sideMargin = if (AppTheme.spacing.viewMode.isDesktop) AppSpace.space20 else AppTheme.spacing.mobileSideMargin
    Column(modifier = modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = sideMargin, vertical = AppSpace.space10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily).toTabular(), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            headerActions()
        }
        Column(modifier = Modifier.padding(horizontal = sideMargin), verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
            topBanner()
            filterRow()
        }
        if (searchQuery.isNotEmpty()) {
            Box(modifier = Modifier.padding(horizontal = sideMargin, vertical = AppSpace.space6)) {
                OrigamiSearchField(query = searchQuery, onQueryChange = onSearchQueryChange, placeholder = searchPlaceholder)
            }
        }
        content()
    }
}
