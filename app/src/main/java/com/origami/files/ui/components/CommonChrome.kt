package com.origami.files.ui.components

import android.content.Context
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.office.SpreadsheetLayout
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppOpacity
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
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
    containerColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    content: @Composable ColumnScope.() -> Unit,
) {
    ElevatedSurfaceTheme {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            shape = shape,
            containerColor = containerColor.takeOrElse { currentSurfaceColor(SurfaceLevel.PAGE) },
            contentColor = contentColor.takeOrElse { AppTheme.colorScheme.onSurface },
            dragHandle = dragHandle,
            modifier = modifier,
            content = content,
        )
    }
}

@Composable
fun PillChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    icon: ImageVector? = null,
    count: Int? = null,
    prominent: Boolean = false,
    emphasized: Boolean = selected == true,
    horizontalPadding: Dp = AppSpace.space14,
) {
    val scheme = AppTheme.colorScheme
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Color>()
    val background by animateColorAsState(
        targetValue = when {
            prominent && emphasized -> scheme.primary
            prominent -> currentSurfaceColor(SurfaceLevel.CARD)
            emphasized -> scheme.secondaryContainer
            else -> currentSurfaceColor(SurfaceLevel.INSET)
        },
        animationSpec = effects,
        label = "chipBackground",
    )
    val foreground by animateColorAsState(
        targetValue = when {
            prominent && emphasized -> scheme.onPrimary
            prominent -> scheme.onSurface
            emphasized -> scheme.onSecondaryContainer
            else -> scheme.onSurfaceVariant
        },
        animationSpec = effects,
        label = "chipLabel",
    )
    Row(
        modifier = modifier
            .clip(AppShapes.Full)
            .background(background)
            .then(
                if (selected == null) Modifier.clickable(role = Role.Button, onClick = onClick)
                else Modifier.selectable(selected = selected, onClick = onClick),
            )
            .padding(horizontal = horizontalPadding, vertical = AppSpace.space7),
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
                emphasized = emphasized,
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
    shape: Shape = AppShapes.Full,
    textStyle: TextStyle = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily).toTabular(),
    padding: PaddingValues = PaddingValues(horizontal = AppSpace.space8, vertical = AppSpace.space3),
) {
    Row(
        modifier = modifier
            .clip(shape)
            .background(containerColor)
            .padding(padding),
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
            style = textStyle,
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
    shape: Shape = AppShapes.Md,
    surface: SurfaceLevel = SurfaceLevel.INSET,
) {
    val scheme = AppTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        shape = shape,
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
        keyboardActions = KeyboardActions(onSearch = {
            onSearch?.invoke()
            keyboard?.hide()
        }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = scheme.primary,
            unfocusedBorderColor = if (surface == SurfaceLevel.CARD) {
                scheme.outlineVariant.copy(alpha = 0.6f)
            } else {
                scheme.outlineVariant
            },
            focusedContainerColor = currentSurfaceColor(surface),
            unfocusedContainerColor = currentSurfaceColor(surface),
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
    leadingPlateColor: Color? = null,
    enabled: Boolean = true,
) {
    PrismListRow(
        title = title,
        subtitle = subtitle,
        leadingIcon = leadingIcon,
        leadingPlateColor = leadingPlateColor,
        titleMaxLines = 2,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                // Keep the thumb draggable. TalkBack can toggle the entire row.
                modifier = Modifier.clearAndSetSemantics {},
            )
        },
        modifier = modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = onCheckedChange,
        ),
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
    targets: List<FileItem> = emptyList(),
    remoteLabel: String? = null,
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
            val scheme = AppTheme.colorScheme
            val groups = remember(targets, remoteLabel) {
                targets.groupBy { item ->
                    if (item.isRemoteSmb && remoteLabel != null) {
                        val relative = item.smbRelativePath.orEmpty().substringBeforeLast('/', "")
                        "$remoteLabel/${relative.trim('/')}"
                    } else {
                        item.path.substringBeforeLast('/').ifBlank { "/" }
                    }
                }
            }
            // Keep the decision buttons in view even for a long path or thousands of files.
            LazyColumn(verticalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                item {
                    Text(
                        text = message,
                        style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
                groups.forEach { (parent, entries) ->
                    item {
                        Text(
                            parent,
                            style = AppText.FOOTNOTE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = AppSpace.space6),
                        )
                    }
                    items(entries) { file ->
                        Text(
                            file.name + if (file.isDirectory) "/" else "",
                            style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                            color = scheme.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {
            val colors = if (destructive) {
                ButtonDefaults.buttonColors(
                    containerColor = AppTheme.status.errorFill,
                    contentColor = AppTheme.status.onErrorFill,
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
    backDescription: String = stringResource(R.string.common_back),
    singleLineTitle: Boolean = false,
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
            contentDescription = backDescription,
            onClick = onBack,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppText.PAGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = if (singleLineTitle) 1 else 2,
                autoSize = if (singleLineTitle) {
                    TextAutoSize.StepBased(AppText.HEADLINE.size, AppText.PAGE_TITLE.size)
                } else {
                    null
                },
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = if (AppTheme.spacing.compactLabels) 4 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        actions()
    }
}

/** Prefer a second action row to crowding a long filename down to a few characters. */
@Composable
internal fun FilePreviewTopBar(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    actionCount: Int,
    typeBadge: Boolean = false,
    actions: @Composable RowScope.() -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val spacing = AppTheme.spacing
    BoxWithConstraints(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = AppSpace.space16, vertical = AppSpace.space8),
    ) {
        val buttonSpace = spacing.minTouchTarget + AppSpace.space4
        val stacked = actionCount > 0 && maxWidth < buttonSpace * (actionCount + 1) + spacing.ap(AppSizes.filenameWidth)
        Column(verticalArrangement = Arrangement.spacedBy(AppSpace.space4)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                GlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    onClick = onBack,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space2),
                ) {
                    Text(
                        text = title,
                        style = AppText.HEADLINE.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                    if (typeBadge) {
                        TagBadge(subtitle, containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer)
                    } else {
                        Text(
                            text = subtitle,
                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily).toTabular(),
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!stacked) actions()
            }
            if (stacked) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space8, Alignment.End),
                    content = actions,
                )
            }
        }
    }
}

@Composable
internal fun AsyncProgressBanner(
    title: String,
    subtitle: String,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    DashboardCard(
        modifier = modifier,
        padding = PaddingValues(horizontal = AppSpace.space16, vertical = AppSpace.space12),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space12),
        ) {
            LoadingIndicator(modifier = Modifier.size(AppSpace.space24), color = scheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
                Text(
                    text = title,
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                Text(
                    text = subtitle,
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily).toTabular(),
                    color = scheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onStop, shape = AppShapes.Full) {
                Text(stringResource(R.string.player_stop_scan))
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
internal fun BoxScope.EditModeCardOverlay(
    visible: Boolean,
    hidden: Boolean,
    cardTitle: String,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onToggleVisibility: () -> Unit,
) {
    if (visible) {
        // Only the editor should handle taps, while vertical drags still reach the list.
        Box(Modifier.matchParentSize().pointerInput(Unit) {})
    }
    AnimatedVisibility(
        visible = visible,
        enter = scaleIn(AppSprings.dialog()) + fadeIn(tween(AppDurations.SHORT_MS)),
        exit = scaleOut(tween(AppDurations.OVERLAY_EXIT_MS)) + fadeOut(tween(AppDurations.FAST_FADE_MS)),
        modifier = Modifier.align(Alignment.TopEnd).padding(top = AppSpace.space8, end = AppSpace.space12),
    ) {
        val scheme = AppTheme.colorScheme
        Box(Modifier.semantics { isTraversalGroup = true }) {
            Box(
                Modifier.matchParentSize()
                    .padding(vertical = AppSpace.space4)
                    .background(currentSurfaceColor(SurfaceLevel.INSET), AppShapes.Full),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                EditButton(Icons.Rounded.ArrowUpward, stringResource(R.string.common_move_up), cardTitle, onMoveUp)
                EditButton(Icons.Rounded.ArrowDownward, stringResource(R.string.common_move_down), cardTitle, onMoveDown)
                EditButton(
                    icon = if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    action = stringResource(if (hidden) R.string.common_show else R.string.common_hide),
                    cardTitle = cardTitle,
                    onClick = onToggleVisibility,
                    tint = if (hidden) scheme.onSurfaceVariant else scheme.onPrimaryContainer,
                    container = if (hidden) Color.Transparent else scheme.primaryContainer,
                )
            }
        }
    }
}

@Composable
private fun EditButton(
    icon: ImageVector,
    action: String,
    cardTitle: String,
    onClick: (() -> Unit)?,
    tint: Color = AppTheme.colorScheme.onSurface,
    container: Color = Color.Transparent,
) {
    IconButton(
        onClick = { onClick?.invoke() },
        enabled = onClick != null,
        modifier = Modifier.size(AppTheme.spacing.minTouchTarget),
    ) {
        Box(Modifier.size(AppSpace.space36).background(container, AppShapes.Full), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = "$action · $cardTitle",
                tint = if (onClick != null) tint else tint.copy(alpha = AppOpacity.DISABLED),
                modifier = Modifier.size(AppSpace.space20),
            )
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

/** The header, banners and filters scroll with the library, including when the IME is open. */
@Composable
internal fun PlayerLibraryScreenShell(
    title: String,
    subtitle: String,
    listState: LazyListState,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    headerActions: @Composable RowScope.() -> Unit,
    topBanner: @Composable ColumnScope.() -> Unit,
    filterRow: @Composable ColumnScope.() -> Unit,
    content: LazyListScope.() -> Unit,
) {
    val scheme = AppTheme.colorScheme
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().imePadding(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(AppSpace.space12),
    ) {
        item(key = "library_header") {
            Row(
                modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(top = AppSpace.space8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = AppText.LARGE_TITLE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        autoSize = TextAutoSize.StepBased(AppText.PAGE_TITLE.size, AppText.LARGE_TITLE.size),
                    )
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily).toTabular(),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
                headerActions()
            }
        }
        item(key = "library_controls") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space10),
            ) {
                topBanner()
                filterRow()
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
