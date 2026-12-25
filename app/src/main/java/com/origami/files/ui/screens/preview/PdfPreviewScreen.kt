package com.origami.files.ui.screens.preview

import kotlin.math.roundToInt
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import com.origami.files.R
import com.origami.files.i18n.AppStrings

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.data.FileItem
import com.origami.files.ui.components.EmptyStateView
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun PdfPreviewScreen(
    item: FileItem,
    remoteLoader: (suspend () -> Result<FileItem>)? = null,
    onClose: () -> Unit,
    onOpenExternal: ((FileItem) -> Unit)? = null,
) {
    var resolvedItem by remember(item.path) { mutableStateOf(item) }
    var pageCount by remember(item.path) { mutableIntStateOf(0) }
    var pageIndex by remember(item.path) { mutableIntStateOf(0) }
    var pageBitmap by remember(item.path) { mutableStateOf<Bitmap?>(null) }
    var error by remember(item.path) { mutableStateOf<String?>(null) }

    var scale by remember(pageIndex) { mutableFloatStateOf(1f) }
    var offset by remember(pageIndex) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (scale * zoomChange).coerceIn(1f, 4f)
        scale = next
        val bmp = pageBitmap
        if (bmp != null) {
            val fit = minOf(viewport.width.toFloat() / bmp.width, viewport.height.toFloat() / bmp.height)
            val x = ((bmp.width * fit * next - viewport.width) / 2f).coerceAtLeast(0f)
            val y = ((bmp.height * fit * next - viewport.height) / 2f).coerceAtLeast(0f)
            offset = Offset((offset.x + panChange.x).coerceIn(-x, x), (offset.y + panChange.y).coerceIn(-y, y))
        }
    }

    // A single worker owns the renderer and closes pages before rendering the next request.
    LaunchedEffect(item.path) {
        try {
            val targetItem = if (remoteLoader != null) {
                val loaded = remoteLoader()
                if (loaded.isFailure) {
                    error = loaded.exceptionOrNull()?.message ?: AppStrings.get(R.string.pdf_err_remote)
                    return@LaunchedEffect
                }
                loaded.getOrThrow()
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
                    val cache = object : android.util.LruCache<Int, Bitmap>(16 * 1024 * 1024) {
                        override fun sizeOf(key: Int, value: Bitmap): Int = value.allocationByteCount
                    }
                    withContext(Dispatchers.Main) { pageCount = pdf.pageCount }
                    snapshotFlow { pageIndex }.collect { index ->
                        val bitmap = cache.get(index) ?: pdf.openPage(index).use { page ->
                            val width = page.width.coerceAtLeast(1)
                            val height = page.height.coerceAtLeast(1)
                            val scaleFactor = minOf(
                            (width * 2f).coerceIn(720f, 1800f) / width, 3000f / height,
                            kotlin.math.sqrt(3_900_000f / width / height),
                        )
                            val bmp = createBitmap(
                                (width * scaleFactor).toInt().coerceAtLeast(1),
                                (height * scaleFactor).toInt().coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888,
                            )
                            bmp.eraseColor(AndroidColor.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            cache.put(index, bmp)
                            bmp
                        }
                        withContext(Dispatchers.Main) { if (pageIndex == index) pageBitmap = bitmap }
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
        when {
            error != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = AppSpace.space24),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space14),
                ) {
                    EmptyStateView(
                        icon = Icons.Rounded.PictureAsPdf,
                        title = stringResource(R.string.pdf_err_title),
                        description = error!!,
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
            pageBitmap == null -> {
                LoadingIndicator(modifier = Modifier.align(Alignment.Center))
            }
            else -> {
                Image(
                    bitmap = pageBitmap!!.asImageBitmap(),
                    contentDescription = stringResource(R.string.pdf_page_cd, pageIndex + 1),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = AppSpace.space72, horizontal = AppSpace.space12)
                        .onSizeChanged { viewport = it; offset = Offset.Zero }
                        .pointerInput(pageIndex) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.15f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.2f
                                    }
                                },
                            )
                        }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                        .transformable(transformState),
                )
            }
        }

        // Top floating header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = AppSpace.space16, vertical = AppSpace.space12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpace.space10),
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
            if (onOpenExternal != null && !resolvedItem.isRemoteSmb) {
                GlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = stringResource(R.string.office_open_external_cd),
                    onClick = { onOpenExternal(resolvedItem) },
                    useLiveBlur = false,
                )
            }
        }

        // Bottom page scrubber
        if (pageCount > 1) {
            GlassSurface(
                shape = AppShapes.Full,
                preset = GlassPreset.PILL,
                useLiveBlur = false,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = AppSpace.space20, vertical = AppSpace.space16)
                    .fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppSpace.space8, vertical = AppSpace.space4),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        enabled = pageIndex > 0,
                        onClick = { pageIndex = (pageIndex - 1).coerceAtLeast(0) },
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.office_prev_page))
                    }
                    Slider(
                        value = pageIndex.toFloat(),
                        onValueChange = { pageIndex = it.roundToInt().coerceIn(0, pageCount - 1) },
                        valueRange = 0f..(pageCount - 1).toFloat(),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        enabled = pageIndex < pageCount - 1,
                        onClick = { pageIndex = (pageIndex + 1).coerceAtMost(pageCount - 1) },
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.office_next_page))
                    }
                }
            }
        }
    }
}
