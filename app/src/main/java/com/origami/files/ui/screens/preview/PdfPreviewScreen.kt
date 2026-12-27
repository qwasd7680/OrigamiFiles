package com.origami.files.ui.screens.preview

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.graphics.createBitmap
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.components.*
import com.origami.files.ui.theme.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.*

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
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (scale * zoomChange).coerceIn(1f, 4f); scale = next
        pageBitmap?.let { bmp ->
            val fit = minOf(viewport.width.toFloat() / bmp.width, viewport.height.toFloat() / bmp.height)
            val mx = ((bmp.width * fit * next - viewport.width) / 2f).coerceAtLeast(0f)
            val my = ((bmp.height * fit * next - viewport.height) / 2f).coerceAtLeast(0f)
            offset = Offset((offset.x + panChange.x).coerceIn(-mx, mx), (offset.y + panChange.y).coerceIn(-my, my))
        }
    }

    LaunchedEffect(item.path) {
        try {
            val targetItem = if (remoteLoader != null) {
                remoteLoader().getOrElse { error = it.message ?: AppStrings.get(R.string.pdf_err_remote); return@LaunchedEffect }
            } else item
            resolvedItem = targetItem
            withContext(Dispatchers.IO) {
                val fd = ParcelFileDescriptor.open(File(targetItem.path), ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = try { PdfRenderer(fd) } catch (e: Exception) { fd.close(); throw e }
                renderer.use { pdf ->
                    check(pdf.pageCount > 0) { AppStrings.get(R.string.pdf_err_empty) }
                    val cache = object : LruCache<Int, Bitmap>(16 * 1024 * 1024) {
                        override fun sizeOf(key: Int, value: Bitmap): Int = value.allocationByteCount
                    }
                    withContext(Dispatchers.Main) { pageCount = pdf.pageCount }
                    snapshotFlow { pageIndex }.collect { index ->
                        val bitmap = cache.get(index) ?: pdf.openPage(index).use { page ->
                            val w = page.width.coerceAtLeast(1); val h = page.height.coerceAtLeast(1)
                            val f = minOf((w * 2f).coerceIn(720f, 1800f) / w, 3000f / h, sqrt(3_900_000f / w / h))
                            createBitmap((w * f).toInt().coerceAtLeast(1), (h * f).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { bmp ->
                                bmp.eraseColor(AndroidColor.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                cache.put(index, bmp)
                            }
                        }
                        withContext(Dispatchers.Main) { if (pageIndex == index) pageBitmap = bitmap }
                    }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: SecurityException) { error = AppStrings.get(R.string.pdf_err_encrypted) }
        catch (e: Exception) { error = e.message ?: AppStrings.get(R.string.pdf_err_open) }
    }

    Box(Modifier.fillMaxSize().semantics(false) { isTraversalGroup = true }.pointerInput(Unit) {}.background(currentSurfaceColor(SurfaceLevel.PAGE))) {
        val currentError = error
        val currentBitmap = pageBitmap
        when {
            currentError != null -> Column(Modifier.align(Alignment.Center).padding(horizontal = AppSpace.space24),
                Arrangement.spacedBy(AppSpace.space14), Alignment.CenterHorizontally) {
                EmptyStateView(Icons.Rounded.PictureAsPdf, stringResource(R.string.pdf_err_title), currentError)
                if (onOpenExternal != null && !resolvedItem.isRemoteSmb) Button({ onOpenExternal(resolvedItem) }, shape = AppShapes.Full) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.office_open_external_btn))
                }
            }
            currentBitmap == null -> LoadingIndicator(Modifier.align(Alignment.Center))
            else -> Image(currentBitmap.asImageBitmap(), stringResource(R.string.pdf_page_cd, pageIndex + 1),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(vertical = AppSpace.space72, horizontal = AppSpace.space12)
                    .onSizeChanged { viewport = it; offset = Offset.Zero }
                    .pointerInput(pageIndex) { detectTapGestures(onDoubleTap = { if (scale > 1.15f) { scale = 1f; offset = Offset.Zero } else scale = 2.2f }) }
                    .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y }
                    .transformable(transformState))
        }

        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = AppSpace.space16, vertical = AppSpace.space12),
            Arrangement.spacedBy(AppSpace.space10), Alignment.CenterVertically) {
            GlassCircleButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back), onClose, useLiveBlur = false)
            GlassSurface(AppShapes.Full, Modifier.weight(1f), GlassPreset.PILL, useLiveBlur = false) {
                Text(item.name, style = AppText.SUBHEADLINE.style(true, AppTheme.fontFamily), color = AppTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.padding(horizontal = AppSpace.space14, vertical = AppSpace.space8))
            }
            if (pageCount > 0) GlassSurface(AppShapes.Full, preset = GlassPreset.PILL, useLiveBlur = false) {
                Text("${pageIndex + 1} / $pageCount", style = AppText.CAPTION1.style(true, AppTheme.fontFamily),
                    color = AppTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = AppSpace.space12, vertical = AppSpace.space8))
            }
            if (onOpenExternal != null && !resolvedItem.isRemoteSmb) GlassCircleButton(
                Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.office_open_external_cd), { onOpenExternal(resolvedItem) }, useLiveBlur = false)
        }

        if (pageCount > 1) GlassSurface(AppShapes.Full, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
            .padding(horizontal = AppSpace.space20, vertical = AppSpace.space16).fillMaxWidth(), GlassPreset.PILL, useLiveBlur = false) {
            Row(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space8, vertical = AppSpace.space4), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ pageIndex = (pageIndex - 1).coerceAtLeast(0) }, enabled = pageIndex > 0) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.office_prev_page))
                }
                Slider(pageIndex.toFloat(), { pageIndex = it.roundToInt().coerceIn(0, pageCount - 1) }, Modifier.weight(1f), valueRange = 0f..(pageCount - 1).toFloat())
                IconButton({ pageIndex = (pageIndex + 1).coerceAtMost(pageCount - 1) }, enabled = pageIndex < pageCount - 1) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.office_next_page))
                }
            }
        }
    }
}
