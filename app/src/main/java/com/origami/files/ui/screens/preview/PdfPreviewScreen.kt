package com.origami.files.ui.screens.preview

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.OrigamiSlider
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sqrt

private fun PdfRenderer.renderPage(index: Int): Bitmap = openPage(index).use { page ->
    val w = page.width.coerceAtLeast(1)
    val h = page.height.coerceAtLeast(1)
    // Keep the three ARGB pages within a quarter of the heap on smaller devices.
    val maxPixels = minOf(3_900_000f, Runtime.getRuntime().maxMemory() / 48f)
    val factor = minOf(
        (w * 2f).coerceIn(1200f, 1800f) / w,
        3000f / h,
        sqrt(maxPixels / w / h),
    )
    createBitmap(
        width = (w * factor).toInt().coerceAtLeast(1),
        height = (h * factor).toInt().coerceAtLeast(1),
        config = Bitmap.Config.ARGB_8888,
    ).also { bitmap ->
        bitmap.eraseColor(AndroidColor.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
    }
}

@Composable
private fun PdfMoreMenu(
    showDirection: Boolean,
    rightToLeft: Boolean,
    onSelectDirection: (Boolean) -> Unit,
    onOpenExternal: (() -> Unit)?,
) {
    if (!showDirection && onOpenExternal == null) return
    var expanded by remember { mutableStateOf(false) }
    Box {
        GlassCircleButton(
            icon = Icons.Rounded.MoreHoriz,
            contentDescription = stringResource(R.string.common_more),
            onClick = { expanded = true },
            active = expanded,
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, shape = AppShapes.Xl) {
            if (showDirection) {
                Text(
                    text = stringResource(R.string.pdf_reading_direction),
                    style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = AppTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = AppSpace.space16, vertical = AppSpace.space8),
                )
                listOf(false, true).forEach { rtl ->
                    DropdownMenuItem(
                        text = { Text(stringResource(if (rtl) R.string.pdf_next_right else R.string.pdf_next_left)) },
                        modifier = Modifier.semantics { selected = rightToLeft == rtl },
                        leadingIcon = {
                            if (rightToLeft == rtl) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = AppTheme.colorScheme.primary)
                            }
                        },
                        onClick = {
                            expanded = false
                            onSelectDirection(rtl)
                        },
                    )
                }
            }
            if (onOpenExternal != null) {
                if (showDirection) HorizontalDivider(color = AppTheme.colorScheme.outlineVariant)
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.office_open_external_btn)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null) },
                    onClick = {
                        expanded = false
                        onOpenExternal()
                    },
                )
            }
        }
    }
}

@Composable
private fun PdfPage(
    bitmap: Bitmap,
    index: Int,
    active: Boolean,
    controlsVisible: Boolean,
    onToggleControls: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
) {
    DocumentPageViewport(
        pageWidth = bitmap.width.toFloat(),
        pageHeight = bitmap.height.toFloat(),
        active = active,
        controlsVisible = controlsVisible,
        onToggleControls = onToggleControls,
        onZoomChanged = onZoomChanged,
    ) { scale, offset ->
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.pdf_page_cd, index + 1),
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        )
    }
}

@Composable
internal fun DocumentPageViewport(
    pageWidth: Float,
    pageHeight: Float,
    active: Boolean,
    controlsVisible: Boolean,
    onToggleControls: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
    content: @Composable (Float, Offset) -> Unit,
) {
    var scale by remember(active) { mutableFloatStateOf(1f) }
    var offset by remember(active) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }

    fun transform(focus: Offset, next: Float, pan: Offset) {
        if (!active || viewport == IntSize.Zero) return
        val center = Offset(viewport.width / 2f, viewport.height / 2f)
        val pivot = if (focus.isSpecified) focus - center else Offset.Zero
        val moved = pivot + (offset - pivot) * (next / scale) + pan
        val fit = minOf(viewport.width.toFloat() / pageWidth, viewport.height.toFloat() / pageHeight)
        val mx = ((pageWidth * fit * next - viewport.width) / 2f).coerceAtLeast(0f)
        val my = ((pageHeight * fit * next - viewport.height) / 2f).coerceAtLeast(0f)
        offset = if (next == 1f) Offset.Zero else Offset(moved.x.coerceIn(-mx, mx), moved.y.coerceIn(-my, my))
        scale = next
        onZoomChanged(next > 1f)
    }

    val transformState = rememberTransformableState { centroid, zoomChange, panChange, _ ->
        transform(centroid, (scale * zoomChange).coerceIn(1f, 4f), panChange)
    }
    val insets = if (controlsVisible) {
        Modifier.statusBarsPadding().navigationBarsPadding().padding(vertical = AppSpace.space72)
    } else Modifier
    Box(
        Modifier.fillMaxSize()
            .then(insets)
            .clipToBounds()
            .onSizeChanged {
                viewport = it
                if (scale > 1f) transform(Offset.Unspecified, scale, Offset.Zero)
            }
            .pointerInput(active, controlsVisible) {
                detectTapGestures(
                    onTap = { onToggleControls() },
                    onDoubleTap = { transform(it, if (scale > 1f) 1f else 2.2f, Offset.Zero) },
                )
            }
            .transformable(state = transformState, canPan = { scale > 1f }),
    ) {
        content(scale, offset)
    }
}

@Composable
fun PdfPreviewScreen(
    item: FileItem,
    remoteLoader: (suspend () -> Result<FileItem>)? = null,
    onClose: () -> Unit,
    onOpenExternal: ((FileItem) -> Unit)? = null,
) {
    key(item.path) {
        PdfReader(item, remoteLoader, onClose, onOpenExternal)
    }
}

@Composable
private fun PdfReader(
    item: FileItem,
    remoteLoader: (suspend () -> Result<FileItem>)?,
    onClose: () -> Unit,
    onOpenExternal: ((FileItem) -> Unit)?,
) {
    var resolvedItem by remember { mutableStateOf(item) }
    var pageCount by remember { mutableIntStateOf(0) }
    val pager = rememberPagerState { pageCount }
    val pageIndex = pager.currentPage
    val scope = rememberCoroutineScope()
    val pages = remember { mutableStateMapOf<Int, Bitmap>() }
    var error by remember { mutableStateOf<String?>(null) }
    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var rightToLeft by rememberSaveable { mutableStateOf(false) }
    val direction = if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr
    var zoomed by remember(pageIndex) { mutableStateOf(false) }

    LaunchedEffect(item.path) {
        try {
            val targetItem = if (remoteLoader != null) {
                remoteLoader().getOrElse {
                    error = it.message ?: AppStrings.get(R.string.pdf_err_remote)
                    return@LaunchedEffect
                }
            } else {
                item
            }
            resolvedItem = targetItem
            withContext(Dispatchers.IO) {
                val fd = ParcelFileDescriptor.open(File(targetItem.path), ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = try {
                    PdfRenderer(fd)
                } catch (e: Exception) {
                    fd.close()
                    throw e
                }
                renderer.use { pdf ->
                    check(pdf.pageCount > 0) { AppStrings.get(R.string.pdf_err_empty) }
                    val count = pdf.pageCount
                    withContext(Dispatchers.Main) {
                        pageCount = count
                        // PdfRenderer supports one open page at a time. Prioritize the visible page
                        // and discard obsolete prefetch work when the user jumps through the book.
                        snapshotFlow { pager.currentPage }.collectLatest { center ->
                            val window = listOf(center, center + 1, center - 1).filter { it in 0 until count }
                            pages.keys.toList().filterNot { it in window }.forEach { pages.remove(it) }
                            for (index in window) {
                                if (index in pages) continue
                                try {
                                    pages[index] = withContext(Dispatchers.IO) { pdf.renderPage(index) }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    if (index == center) throw e
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            error = AppStrings.get(R.string.pdf_err_encrypted)
        } catch (e: Exception) {
            error = e.message ?: AppStrings.get(R.string.pdf_err_open)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .semantics(mergeDescendants = false) { isTraversalGroup = true }
            .pointerInput(Unit) {}
            .background(currentSurfaceColor(SurfaceLevel.PAGE)),
    ) {
        val currentError = error
        val openExternal: (() -> Unit)? = if (onOpenExternal != null && !resolvedItem.isRemoteSmb) {
            { onOpenExternal(resolvedItem) }
        } else null
        val canTurnPages = pageCount > 1 && currentError == null
        when {
            currentError != null -> Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = AppSpace.space24),
                verticalArrangement = Arrangement.spacedBy(AppSpace.space14),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EmptyStateView(
                    icon = Icons.Rounded.PictureAsPdf,
                    title = stringResource(R.string.pdf_err_title),
                    description = currentError,
                )
                if (openExternal != null) {
                    Button(onClick = openExternal, shape = AppShapes.Full) {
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
            pageCount == 0 -> LoadingIndicator(Modifier.align(Alignment.Center))
            else -> CompositionLocalProvider(LocalLayoutDirection provides direction) {
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 1,
                    userScrollEnabled = !zoomed && pageCount > 1,
                ) { index ->
                    val bitmap = pages[index]
                    if (bitmap == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
                    } else {
                        PdfPage(
                            bitmap = bitmap,
                            index = index,
                            active = index == pageIndex,
                            controlsVisible = controlsVisible,
                            onToggleControls = { controlsVisible = !controlsVisible },
                            onZoomChanged = { if (index == pager.currentPage) zoomed = it },
                        )
                    }
                }
            }
        }

        if (!controlsVisible && currentError == null) return@Box
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = AppSpace.space16, vertical = AppSpace.space12),
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassCircleButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.common_back),
                onClick = onClose,
                useLiveBlur = false,
            )
            GlassSurface(
                shape = AppShapes.Full,
                modifier = Modifier.weight(1f),
                preset = GlassPreset.PILL,
                useLiveBlur = false,
            ) {
                Text(
                    text = item.name,
                    style = AppText.SUBHEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = AppTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                    modifier = Modifier.padding(horizontal = AppSpace.space14, vertical = AppSpace.space8),
                )
            }
            if (pageCount > 0) {
                GlassSurface(shape = AppShapes.Full, preset = GlassPreset.PILL, useLiveBlur = false) {
                    Text(
                        text = "${pageIndex + 1} / $pageCount",
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = AppTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = AppSpace.space12, vertical = AppSpace.space8),
                    )
                }
            }
            PdfMoreMenu(
                showDirection = canTurnPages,
                rightToLeft = rightToLeft,
                onSelectDirection = { rightToLeft = it },
                onOpenExternal = openExternal,
            )
        }

        if (canTurnPages) {
            GlassSurface(
                shape = AppShapes.Full,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = AppSpace.space20, vertical = AppSpace.space16)
                    .fillMaxWidth(),
                preset = GlassPreset.PILL,
                useLiveBlur = false,
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AppSpace.space8, vertical = AppSpace.space4),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { scope.launch { pager.animateScrollToPage(pageIndex - 1) } },
                            enabled = pageIndex > 0,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                contentDescription = stringResource(R.string.office_prev_page),
                            )
                        }
                        OrigamiSlider(
                            value = pageIndex.toFloat(),
                            onValueChange = { pager.requestScrollToPage(it.roundToInt().coerceIn(0, pageCount - 1)) },
                            modifier = Modifier.weight(1f),
                            valueRange = 0f..(pageCount - 1).toFloat(),
                        )
                        IconButton(
                            onClick = { scope.launch { pager.animateScrollToPage(pageIndex + 1) } },
                            enabled = pageIndex < pageCount - 1,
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
    }
}
