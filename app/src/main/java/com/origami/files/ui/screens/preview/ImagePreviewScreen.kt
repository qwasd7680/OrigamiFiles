package com.origami.files.ui.screens.preview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.SubcomposeAsyncImage
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.toBitmap
import com.origami.files.data.FileItem
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.RootImageRequest
import com.origami.files.data.SmbImageRequest
import com.origami.files.data.SmbReadPriority
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ImagePreviewScreen(
    items: List<FileItem>,
    initialIndex: Int,
    onClose: () -> Unit,
    onShare: (FileItem) -> Unit,
    onDownloadSmb: ((FileItem) -> Unit)? = null,
    onShowDetails: (FileItem) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
        pageCount = { items.size },
    )
    val pageScales = remember { mutableStateMapOf<Int, Float>() }
    val pageRotations = remember { mutableStateMapOf<Int, Float>() }
    val pageResetTokens = remember { mutableStateMapOf<Int, Int>() }
    val currentScale = pageScales[pagerState.currentPage] ?: 1f

    var hudVisible by remember { mutableStateOf(true) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val bgAlpha = (1f - abs(dragOffsetY) / 900f).coerceIn(0.2f, 1f)
    val currentItem = items.getOrNull(pagerState.currentPage)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = bgAlpha)),
    ) {
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            userScrollEnabled = currentScale <= 1.02f,
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(0, dragOffsetY.roundToInt()) },
        ) { page ->
            val item = items[page]
            val scaleAnim = remember(page) { Animatable(1f) }
            var scale by remember(page) { mutableFloatStateOf(1f) }
            var offset by remember(page) { mutableStateOf(Offset.Zero) }
            var containerSize by remember { mutableStateOf(IntSize.Zero) }
            val rotation = pageRotations[page] ?: 0f
            val resetToken = pageResetTokens[page] ?: 0

            LaunchedEffect(scale) {
                pageScales[page] = scale
            }
            LaunchedEffect(resetToken) {
                if (resetToken > 0) {
                    offset = Offset.Zero
                    scaleAnim.snapTo(scale)
                    scaleAnim.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 380f)) {
                        scale = value
                    }
                }
            }

            fun clampOffset(candidate: Offset, currentZoom: Float): Offset {
                if (currentZoom <= 1f || containerSize == IntSize.Zero) return Offset.Zero
                val maxX = (containerSize.width * (currentZoom - 1f)) / 2f
                val maxY = (containerSize.height * (currentZoom - 1f)) / 2f
                return Offset(
                    x = candidate.x.coerceIn(-maxX, maxX),
                    y = candidate.y.coerceIn(-maxY, maxY),
                )
            }

            val isCurrentPage = page == pagerState.currentPage
            val priority = if (isCurrentPage) SmbReadPriority.HIGH else SmbReadPriority.PREFETCH
            val model: Any = remember(item.path, item.lastModifiedMs, item.isRemoteSmb, item.isRootProtected, priority) {
                when {
                    item.isRemoteSmb && item.smbConnectionId != null && item.smbRelativePath != null -> {
                        val req = SmbImageRequest(
                            connectionId = item.smbConnectionId,
                            remotePath = item.smbRelativePath,
                            maxDimensionPx = SmbImageRequest.PREVIEW_MAX_DIM_PX,
                            lastModifiedMs = item.lastModifiedMs,
                            isThumbnail = false,
                            priority = priority,
                            protocol = item.remoteProtocol ?: RemoteProtocol.SMB,
                        )
                        ImageRequest.Builder(context)
                            .data(req)
                            .memoryCacheKey(req.cacheKey())
                            .diskCachePolicy(CachePolicy.DISABLED)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .build()
                    }
                    item.isRootProtected -> {
                        val req = RootImageRequest(
                            path = item.path,
                            maxDimensionPx = SmbImageRequest.PREVIEW_MAX_DIM_PX,
                            lastModifiedMs = item.lastModifiedMs,
                            isThumbnail = false,
                        )
                        ImageRequest.Builder(context)
                            .data(req)
                            .memoryCacheKey(req.cacheKey())
                            .diskCachePolicy(CachePolicy.DISABLED)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .build()
                    }
                    else -> item.path
                }
            }
            val cachedThumbBitmap = remember(item.path, item.lastModifiedMs, item.isRemoteSmb, item.isRootProtected) {
                val thumbKey = when {
                    item.isRemoteSmb && item.smbConnectionId != null && item.smbRelativePath != null ->
                        SmbImageRequest.thumbCacheKey(
                            connectionId = item.smbConnectionId,
                            remotePath = item.smbRelativePath,
                            lastModifiedMs = item.lastModifiedMs,
                            protocol = item.remoteProtocol ?: RemoteProtocol.SMB,
                        )
                    item.isRootProtected ->
                        RootImageRequest(
                            path = item.path,
                            maxDimensionPx = SmbImageRequest.THUMB_MAX_DIM_PX,
                            lastModifiedMs = item.lastModifiedMs,
                            isThumbnail = true,
                        ).cacheKey()
                    else -> null
                }
                if (thumbKey != null) {
                    runCatching {
                        SingletonImageLoader.get(context).memoryCache
                            ?.get(MemoryCache.Key(thumbKey))
                            ?.image
                            ?.toBitmap()
                    }.getOrNull()
                } else {
                    null
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { containerSize = it }
                    .pointerInput(page) {
                        detectTapGestures(
                            onTap = { hudVisible = !hudVisible },
                            onDoubleTap = {
                                scope.launch {
                                    val target = if (scale > 1.2f) 1f else 2.5f
                                    if (target == 1f) {
                                        offset = Offset.Zero
                                    }
                                    scaleAnim.snapTo(scale)
                                    scaleAnim.animateTo(
                                        targetValue = target,
                                        animationSpec = spring(dampingRatio = 0.8f, stiffness = 380f),
                                    ) {
                                        scale = value
                                    }
                                }
                            },
                        )
                    }
                    .pointerInput(page) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var verticalDismissActive = false
                            do {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()

                                if (pressedCount >= 2) {
                                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                    scale = nextScale
                                    offset = clampOffset(offset + pan, nextScale)
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                } else if (scale > 1.02f) {
                                    val nextOffset = clampOffset(offset + pan, scale)
                                    offset = nextOffset
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                } else if (pressedCount == 1) {
                                    if (!verticalDismissActive && abs(pan.y) > 10f && abs(pan.y) > abs(pan.x) * 1.4f) {
                                        verticalDismissActive = true
                                    }
                                    if (verticalDismissActive) {
                                        dragOffsetY += pan.y
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })

                            if (verticalDismissActive) {
                                if (abs(dragOffsetY) > 180f) {
                                    onClose()
                                } else {
                                    dragOffsetY = 0f
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                SubcomposeAsyncImage(
                    model = model,
                    contentDescription = item.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            rotationZ = rotation
                            translationX = offset.x
                            translationY = offset.y
                        },
                    loading = {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (cachedThumbBitmap != null) {
                                Image(
                                    bitmap = cachedThumbBitmap.asImageBitmap(),
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .navigationBarsPadding()
                                        .padding(bottom = 84.dp)
                                        .background(Color.Black.copy(alpha = 0.55f), AppShapes.Full)
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    LoadingIndicator(
                                        modifier = Modifier.size(14.dp),
                                        color = Color.White,
                                    )
                                    Text(
                                        text = "正在加载高清图…",
                                        style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                                        color = Color.White.copy(alpha = 0.9f),
                                    )
                                }
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    LoadingIndicator()
                                    if (item.isRemoteSmb) {
                                        val protoLabel = (item.remoteProtocol ?: RemoteProtocol.SMB).label
                                        Spacer(Modifier.height(10.dp))
                                        Text(
                                            text = "$protoLabel 内存直连加载中…",
                                            style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                            color = Color.White.copy(alpha = 0.8f),
                                        )
                                    }
                                }
                            }
                        }
                    },
                    error = {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Rounded.BrokenImage,
                                    contentDescription = "加载失败",
                                    tint = Color.White.copy(alpha = 0.65f),
                                    modifier = Modifier.size(48.dp),
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "图片加载失败",
                                    style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                    color = Color.White.copy(alpha = 0.75f),
                                )
                            }
                        }
                    },
                )
            }
        }

        // Top floating bar (tap image to toggle immersive mode)
        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                GlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    onClick = onClose,
                    useLiveBlur = false,
                )
                if (currentItem != null) {
                    GlassSurface(
                        shape = AppShapes.Full,
                        preset = GlassPreset.PILL,
                        useLiveBlur = false,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(horizontal = 10.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "${pagerState.currentPage + 1}/${items.size} · ${currentItem.name}",
                                style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = AppTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.MiddleEllipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (currentItem.isRemoteSmb) {
                                Box(
                                    modifier = Modifier
                                        .background(AppTheme.colorScheme.primaryContainer, AppShapes.Full)
                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = "${(currentItem.remoteProtocol ?: RemoteProtocol.SMB).label} 直连",
                                        style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = AppTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            } else if (currentItem.isRootProtected) {
                                Box(
                                    modifier = Modifier
                                        .background(AppTheme.status.warningContainer, AppShapes.Full)
                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = "ROOT",
                                        style = AppText.CAPTION2.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                        color = AppTheme.status.onWarningContainer,
                                    )
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!currentItem.isRemoteSmb && !currentItem.isRootProtected) {
                            GlassCircleButton(
                                icon = Icons.Rounded.Share,
                                contentDescription = "分享",
                                onClick = { onShare(currentItem) },
                                useLiveBlur = false,
                            )
                        } else if (currentItem.isRemoteSmb && onDownloadSmb != null) {
                            GlassCircleButton(
                                icon = Icons.Rounded.Download,
                                contentDescription = "下载到本地",
                                onClick = { onDownloadSmb(currentItem) },
                                useLiveBlur = false,
                            )
                        }
                        GlassCircleButton(
                            icon = Icons.Rounded.Info,
                            contentDescription = "详情",
                            onClick = { onShowDetails(currentItem) },
                            useLiveBlur = false,
                        )
                    }
                }
            }
        }

        // Bottom quick controls pill (rotate 90°, reset zoom, zoom readout)
        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
        ) {
            GlassSurface(
                shape = AppShapes.Full,
                preset = GlassPreset.PILL,
                useLiveBlur = false,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconButton(onClick = {
                        val page = pagerState.currentPage
                        pageRotations[page] = ((pageRotations[page] ?: 0f) + 90f) % 360f
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.RotateRight,
                            contentDescription = "旋转 90°",
                            tint = AppTheme.colorScheme.onSurface,
                        )
                    }
                    if (currentScale > 1.05f) {
                        Text(
                            text = String.format(Locale.US, "%.1f×", currentScale),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = AppTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        IconButton(onClick = {
                            val page = pagerState.currentPage
                            pageResetTokens[page] = (pageResetTokens[page] ?: 0) + 1
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.FitScreen,
                                contentDescription = "还原缩放",
                                tint = AppTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}
