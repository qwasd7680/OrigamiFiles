package com.origami.files.ui.screens.preview

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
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
import coil3.compose.SubcomposeAsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.origami.files.data.FileItem
import com.origami.files.data.RootImageRequest
import com.origami.files.data.SmbImageRequest
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ImagePreviewScreen(
    items: List<FileItem>,
    initialIndex: Int,
    onClose: () -> Unit,
    onShare: (FileItem) -> Unit,
    onShowDetails: (FileItem) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
        pageCount = { items.size },
    )
    val pageScales = remember { mutableStateMapOf<Int, Float>() }
    val currentScale = pageScales[pagerState.currentPage] ?: 1f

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

            LaunchedEffect(scale) {
                pageScales[page] = scale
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

            val model: Any = remember(item.path, item.isRemoteSmb, item.isRootProtected) {
                when {
                    item.isRemoteSmb && item.smbConnectionId != null && item.smbRelativePath != null -> {
                        ImageRequest.Builder(context)
                            .data(SmbImageRequest(item.smbConnectionId, item.smbRelativePath, maxDimensionPx = 2560))
                            .diskCachePolicy(CachePolicy.DISABLED)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .build()
                    }
                    item.isRootProtected -> {
                        ImageRequest.Builder(context)
                            .data(RootImageRequest(item.path, maxDimensionPx = 2560))
                            .diskCachePolicy(CachePolicy.DISABLED)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .build()
                    }
                    else -> item.path
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { containerSize = it }
                    .pointerInput(page) {
                        detectTapGestures(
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
                                    // Two-finger pinch zoom & pan: consume immediately
                                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                    scale = nextScale
                                    offset = clampOffset(offset + pan, nextScale)
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                } else if (scale > 1.02f) {
                                    // Panning while zoomed in: consume so pager does not hijack
                                    val nextOffset = clampOffset(offset + pan, scale)
                                    offset = nextOffset
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                } else if (pressedCount == 1) {
                                    // Unzoomed 1-finger gesture: let horizontal swipes pass to HorizontalPager,
                                    // only intercept strong vertical drag for pull-to-dismiss.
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
                            translationX = offset.x
                            translationY = offset.y
                        },
                    loading = {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                LoadingIndicator()
                                if (item.isRemoteSmb) {
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = "SMB 内存直连加载中…",
                                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                        color = Color.White.copy(alpha = 0.8f),
                                    )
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

        // Top floating glass bar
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
            )
            if (currentItem != null) {
                GlassSurface(
                    shape = AppShapes.Full,
                    preset = GlassPreset.PILL,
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
                                    text = "SMB 直连",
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
                        )
                    }
                    GlassCircleButton(
                        icon = Icons.Rounded.Info,
                        contentDescription = "详情",
                        onClick = { onShowDetails(currentItem) },
                    )
                }
            }
        }
    }
}
