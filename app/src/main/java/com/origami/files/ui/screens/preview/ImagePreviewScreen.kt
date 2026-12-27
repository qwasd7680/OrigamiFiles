package com.origami.files.ui.screens.preview

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.view.WindowCompat
import coil3.SingletonImageLoader
import coil3.compose.SubcomposeAsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.origami.files.R
import com.origami.files.data.FileItem
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.RootImageRequest
import com.origami.files.data.SmbImageRequest
import com.origami.files.data.SmbReadPriority
import com.origami.files.ui.components.GlassCircleButton
import com.origami.files.ui.components.GlassPreset
import com.origami.files.ui.components.GlassSurface
import com.origami.files.ui.components.TagBadge
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private fun buildImageModel(context: Context, item: FileItem, priority: SmbReadPriority): Any = when {
    item.isRemoteSmb && item.smbConnectionId != null && item.smbRelativePath != null -> {
        val req = SmbImageRequest(
            connectionId = item.smbConnectionId,
            remotePath = item.smbRelativePath,
            maxDimensionPx = SmbImageRequest.PREVIEW_MAX_DIM_PX,
            lastModifiedMs = item.lastModifiedMs,
            isThumbnail = false,
            priority = priority,
            protocol = item.remoteProtocol ?: RemoteProtocol.SMB,
            sizeBytes = item.sizeBytes,
            source = item.remoteSource,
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
    val activity = LocalActivity.current
    DisposableEffect(activity) {
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val prevLight = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = false
        onDispose { if (prevLight != null) controller.isAppearanceLightStatusBars = prevLight }
    }
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))) { items.size }
    val pageScales = remember { mutableStateMapOf<Int, Float>() }
    val pageRotations = remember { mutableStateMapOf<Int, Float>() }
    val pageResetTokens = remember { mutableStateMapOf<Int, Int>() }
    val currentScale = pageScales[pagerState.currentPage] ?: 1f
    var hudVisible by remember { mutableStateOf(true) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val currentItem = items.getOrNull(pagerState.currentPage)

    LaunchedEffect(pagerState.currentPage, items) {
        val loader = SingletonImageLoader.get(context)
        val cur = pagerState.currentPage
        listOf(cur + 2, cur - 2).filter { it in items.indices }.forEach { idx ->
            val neighbor = items[idx]
            if (neighbor.isRemoteSmb && neighbor.smbConnectionId != null && neighbor.smbRelativePath != null) {
                launch {
                    loader.execute(buildImageModel(context, neighbor, SmbReadPriority.PREFETCH) as ImageRequest)
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = (1f - abs(dragOffsetY) / 900f).coerceIn(0.2f, 1f))),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(0, dragOffsetY.roundToInt()) },
            beyondViewportPageCount = 1,
            userScrollEnabled = currentScale <= 1.02f,
        ) { page ->
            val item = items[page]
            val scaleAnim = remember(page) { Animatable(1f) }
            var scale by remember(page) { mutableFloatStateOf(1f) }
            var offset by remember(page) { mutableStateOf(Offset.Zero) }
            var containerSize by remember { mutableStateOf(IntSize.Zero) }
            val rotation = pageRotations[page] ?: 0f
            val resetToken = pageResetTokens[page] ?: 0
            LaunchedEffect(scale) { pageScales[page] = scale }
            LaunchedEffect(resetToken) {
                if (resetToken > 0) {
                    offset = Offset.Zero
                    scaleAnim.snapTo(scale)
                    scaleAnim.animateTo(1f, AppSprings.imageZoom()) { scale = value }
                }
            }
            fun clampOffset(c: Offset, z: Float): Offset = if (z <= 1f || containerSize == IntSize.Zero) {
                Offset.Zero
            } else {
                Offset(
                    x = c.x.coerceIn(-(containerSize.width * (z - 1f)) / 2f, (containerSize.width * (z - 1f)) / 2f),
                    y = c.y.coerceIn(-(containerSize.height * (z - 1f)) / 2f, (containerSize.height * (z - 1f)) / 2f),
                )
            }
            val priority = if (page == pagerState.currentPage) SmbReadPriority.HIGH else SmbReadPriority.PREFETCH
            val model = remember(item, priority) { buildImageModel(context, item, priority) }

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
                                    if (target == 1f) offset = Offset.Zero
                                    scaleAnim.snapTo(scale)
                                    scaleAnim.animateTo(target, AppSprings.imageZoom()) { scale = value }
                                }
                            },
                        )
                    }
                    .pointerInput(page) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var dismissing = false
                            var acc = Offset.Zero
                            var pinched = false
                            try {
                                do {
                                    val event = awaitPointerEvent()
                                    val count = event.changes.count { it.pressed }
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    if (count >= 2) {
                                        pinched = true
                                        dismissing = false
                                        dragOffsetY = 0f
                                        scale = (scale * zoom).coerceIn(1f, 5f)
                                        offset = clampOffset(offset + pan, scale)
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    } else if (scale > 1.02f) {
                                        offset = clampOffset(offset + pan, scale)
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    } else if (count == 1 && !pinched) {
                                        acc += pan
                                        if (!dismissing &&
                                            abs(acc.y) > viewConfiguration.touchSlop &&
                                            abs(acc.y) > abs(acc.x) * 1.4f
                                        ) {
                                            dismissing = true
                                        }
                                        if (dismissing) {
                                            dragOffsetY = acc.y
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                                if (dismissing && abs(dragOffsetY) > 180f) onClose()
                            } finally {
                                dragOffsetY = 0f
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
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                LoadingIndicator()
                                if (item.isRemoteSmb) {
                                    Spacer(Modifier.height(AppSpace.space10))
                                    Text(
                                        text = stringResource(
                                            R.string.img_loading_direct,
                                            (item.remoteProtocol ?: RemoteProtocol.SMB).label,
                                        ),
                                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                                        color = Color.White.copy(alpha = 0.8f),
                                    )
                                }
                            }
                        }
                    },
                    error = {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Rounded.BrokenImage,
                                    contentDescription = stringResource(R.string.img_load_fail_cd),
                                    tint = Color.White.copy(alpha = 0.65f),
                                    modifier = Modifier.size(AppSpace.space48),
                                )
                                Spacer(Modifier.height(AppSpace.space8))
                                Text(
                                    text = stringResource(R.string.img_load_fail_text),
                                    style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily),
                                    color = Color.White.copy(alpha = 0.75f),
                                )
                            }
                        }
                    },
                )
            }
        }

        AnimatedVisibility(
            visible = hudVisible,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = AppSpace.space16, vertical = AppSpace.space12),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassCircleButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    onClick = onClose,
                    useLiveBlur = false,
                )
                if (currentItem != null) {
                    GlassSurface(
                        shape = AppShapes.Full,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(horizontal = AppSpace.space10),
                        preset = GlassPreset.PILL,
                        useLiveBlur = false,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = AppSpace.space14, vertical = AppSpace.space8),
                            horizontalArrangement = Arrangement.spacedBy(AppSpace.space8),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${pagerState.currentPage + 1}/${items.size} · ${currentItem.name}",
                                style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                                color = AppTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.MiddleEllipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            when {
                                currentItem.isRemoteSmb -> TagBadge(
                                    text = stringResource(
                                        R.string.img_direct_badge,
                                        (currentItem.remoteProtocol ?: RemoteProtocol.SMB).label,
                                    ),
                                    containerColor = AppTheme.colorScheme.primaryContainer,
                                    contentColor = AppTheme.colorScheme.onPrimaryContainer,
                                )
                                currentItem.isRootProtected -> TagBadge(
                                    text = "ROOT",
                                    containerColor = AppTheme.status.warningContainer,
                                    contentColor = AppTheme.status.onWarningContainer,
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpace.space8)) {
                        if (!currentItem.isRemoteSmb && !currentItem.isRootProtected) {
                            GlassCircleButton(
                                icon = Icons.Rounded.Share,
                                contentDescription = stringResource(R.string.common_share),
                                onClick = { onShare(currentItem) },
                                useLiveBlur = false,
                            )
                        } else if (currentItem.isRemoteSmb && onDownloadSmb != null) {
                            GlassCircleButton(
                                icon = Icons.Rounded.Download,
                                contentDescription = stringResource(R.string.common_download),
                                onClick = { onDownloadSmb(currentItem) },
                                useLiveBlur = false,
                            )
                        }
                        GlassCircleButton(
                            icon = Icons.Rounded.Info,
                            contentDescription = stringResource(R.string.common_details),
                            onClick = { onShowDetails(currentItem) },
                            useLiveBlur = false,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = hudVisible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = AppSpace.space20),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            GlassSurface(shape = AppShapes.Full, preset = GlassPreset.PILL, useLiveBlur = false) {
                Row(
                    modifier = Modifier.padding(horizontal = AppSpace.space12, vertical = AppSpace.space4),
                    horizontalArrangement = Arrangement.spacedBy(AppSpace.space6),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            val p = pagerState.currentPage
                            pageRotations[p] = ((pageRotations[p] ?: 0f) + 90f) % 360f
                        },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.RotateRight,
                            contentDescription = stringResource(R.string.img_rotate_cd),
                            tint = AppTheme.colorScheme.onSurface,
                        )
                    }
                    if (currentScale > 1.05f) {
                        Text(
                            text = String.format(Locale.US, "%.1f×", currentScale),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            color = AppTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = AppSpace.space4),
                        )
                        IconButton(
                            onClick = {
                                val p = pagerState.currentPage
                                pageResetTokens[p] = (pageResetTokens[p] ?: 0) + 1
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FitScreen,
                                contentDescription = stringResource(R.string.img_reset_zoom_cd),
                                tint = AppTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}
