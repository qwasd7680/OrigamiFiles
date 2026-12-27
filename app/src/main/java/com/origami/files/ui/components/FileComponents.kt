package com.origami.files.ui.components

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.Dp
import coil3.BitmapImage
import coil3.compose.SubcomposeAsyncImage
import coil3.request.*
import com.origami.files.R
import com.origami.files.data.*
import com.origami.files.ui.theme.*

@Composable
fun FileTypeBadge(category: FileCategory, size: Dp = AppSpace.space40, modifier: Modifier = Modifier, styleOverride: ListIconStyle? = null) {
    val iconStyle = styleOverride ?: AppTheme.settings.listIconStyle
    val colors = FileTypeStyle.badgeColorsFor(category, AppTheme.colorScheme, AppTheme.isDark, AppTheme.colors.colorStyle, iconStyle, currentSurfaceColor())
    val bgMod = if (iconStyle != ListIconStyle.LINEAR) Modifier.background(colors.plate, AppShapes.badge(size)) else Modifier
    Box(modifier.size(size).then(bgMod), contentAlignment = Alignment.Center) {
        Icon(FileTypeStyle.iconFor(category), contentDescription = category.displayName, tint = colors.ink,
            modifier = Modifier.size(size * if (iconStyle != ListIconStyle.LINEAR) 0.56f else 0.62f))
    }
}

private fun buildThumbRequest(context: Context, item: FileItem, data: Any, cacheKey: String? = null): ImageRequest =
    ImageRequest.Builder(context).data(data).crossfade(AppDurations.PRESS_MS).apply {
        if (cacheKey != null) { memoryCacheKey(cacheKey); diskCachePolicy(CachePolicy.DISABLED); memoryCachePolicy(CachePolicy.ENABLED) }
    }.build()

private val LocalThumbCategories = setOf(FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO, FileCategory.PDF, FileCategory.APK)

@Composable
fun FileThumbnail(
    item: FileItem,
    size: Dp? = AppSpace.space40,
    shape: Shape = size?.let { AppShapes.badge(it) } ?: AppShapes.Md,
    modifier: Modifier = Modifier,
    onBitmapReady: ((Bitmap) -> Unit)? = null,
) {
    val context = LocalContext.current
    val isSmbImage = item.isRemoteSmb && !item.isDirectory && item.category == FileCategory.IMAGE && item.smbConnectionId != null && item.smbRelativePath != null
    val isRemoteMedia = item.isRemoteSmb && !item.isDirectory && (item.category == FileCategory.VIDEO || item.category == FileCategory.AUDIO) && item.smbConnectionId != null && item.smbRelativePath != null
    val isRootImage = item.isRootProtected && !item.isDirectory && item.category == FileCategory.IMAGE
    val canLoadLocal = !item.isDirectory && !item.isVirtualZipEntry && !item.isRemoteSmb && !item.isRootProtected && item.category in LocalThumbCategories
    val sizeMod = if (size != null) modifier.size(size) else modifier
    val badgeSize = size ?: AppSpace.space48

    if (!isSmbImage && !isRemoteMedia && !isRootImage && !canLoadLocal) {
        Box(sizeMod, contentAlignment = Alignment.Center) { FileTypeBadge(item.category, badgeSize) }; return
    }
    val model = remember(item) {
        when {
            isSmbImage -> SmbImageRequest(item.smbConnectionId, item.smbRelativePath, SmbImageRequest.THUMB_MAX_DIM_PX, item.lastModifiedMs, true, SmbReadPriority.THUMBNAIL, item.remoteProtocol ?: RemoteProtocol.SMB, item.sizeBytes, item.remoteSource)
                .let { buildThumbRequest(context, item, it, it.cacheKey()) }
            isRemoteMedia -> RemoteMediaThumbRequest(item.smbConnectionId, item.smbRelativePath, item.category, item.sizeBytes, item.lastModifiedMs, item.remoteProtocol ?: RemoteProtocol.SMB, item.remoteSource)
                .let { buildThumbRequest(context, item, it, it.cacheKey()) }
            isRootImage -> RootImageRequest(item.path, SmbImageRequest.THUMB_MAX_DIM_PX, item.lastModifiedMs, true)
                .let { buildThumbRequest(context, item, it, it.cacheKey()) }
            item.category == FileCategory.IMAGE -> buildThumbRequest(context, item, item.path)
            else -> buildThumbRequest(context, item, MultiFormatThumbRequest(item.path, item.category, item.lastModifiedMs))
        }
    }
    Box(sizeMod.clip(shape).then(if (item.category == FileCategory.PDF) Modifier.border(AppSizes.hairline, AppTheme.colorScheme.outlineVariant, shape) else Modifier), contentAlignment = Alignment.Center) {
        SubcomposeAsyncImage(
            model = model, contentDescription = item.name, modifier = Modifier.fillMaxSize(),
            contentScale = if (item.category == FileCategory.APK) ContentScale.Fit else ContentScale.Crop,
            onSuccess = onBitmapReady?.let { cb -> { s -> (s.result.image as? BitmapImage)?.bitmap?.let(cb) } },
            loading = { SkeletonBox(Modifier.fillMaxSize(), shape) },
            error = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { FileTypeBadge(item.category, badgeSize) } },
        )
        if (item.category == FileCategory.VIDEO && item.durationMs != null && item.durationMs > 0L) {
            Box(Modifier.align(Alignment.BottomEnd).padding(AppSpace.space4).background(Color.Black.copy(alpha = 0.55f), AppShapes.Full).padding(horizontal = AppSpace.space5, vertical = AppSpace.space1)) {
                Text(FileFormatters.formatDuration(item.durationMs), style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily), color = Color.White)
            }
        }
    }
}

@Composable
fun FileRow(item: FileItem, selectionMode: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onMoreClick: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    val spacing = AppTheme.spacing; val scheme = AppTheme.colorScheme
    val bgColor by animateColorAsState(if (selected) scheme.primary.copy(alpha = 0.08f) else Color.Transparent, tween(AppDurations.SHORT_MS), label = "fileRowBg")
    val checkScale by animateFloatAsState(if (selected) 1.06f else 0.94f, AppSprings.cardPress(), label = "fileRowCheckScale")
    val meta = if (item.isDirectory) {
        val countPart = item.childCount?.let { stringResource(R.string.common_items_count, it) } ?: stringResource(R.string.common_folder)
        if (item.lastModifiedMs > 0L) "$countPart · ${FileFormatters.formatRelativeDate(item.lastModifiedMs)}" else countPart
    } else "${FileFormatters.formatBytes(item.sizeBytes)} · ${FileFormatters.formatRelativeDate(item.lastModifiedMs)}"

    Row(modifier.fillMaxWidth().heightIn(min = spacing.minTouchTarget).background(bgColor).combinedClickable(onClick = onClick, onLongClick = onLongClick)
        .padding(horizontal = spacing.listInsets.leading, vertical = spacing.listRowTwoLineVerticalPadding), verticalAlignment = Alignment.CenterVertically) {
        AnimatedVisibility(selectionMode, enter = expandHorizontally(AppSprings.sortableMove()) + fadeIn(tween(AppDurations.SHORT_MS)), exit = shrinkHorizontally(tween(AppDurations.SHORT_MS)) + fadeOut(tween(AppDurations.FAST_FADE_MS))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = stringResource(if (selected) R.string.common_selected else R.string.common_unselected),
                    tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier.size(AppSpace.space24).graphicsLayer { scaleX = checkScale; scaleY = checkScale })
                Spacer(Modifier.width(AppSpace.space12))
            }
        }
        FileThumbnail(item, spacing.fileRowThumbSize, AppShapes.badge(spacing.fileRowThumbSize))
        Spacer(Modifier.width(spacing.listLeadingTitleGap))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
            Text(item.name, style = AppText.BODY.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Text(meta, style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (item.isDirectory && !selectionMode) Icon(Icons.Rounded.ChevronRight, null, tint = scheme.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.size(AppSpace.space18))
        else if (onMoreClick != null && !selectionMode) Box(Modifier.size(spacing.minTouchTarget).clip(AppShapes.Full).combinedClickable(onClick = onMoreClick), contentAlignment = Alignment.Center) {
            Text("•••", style = AppText.CAPTION2.style(emphasized = true), color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
fun FileGridCell(item: FileItem, selectionMode: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = AppTheme.colorScheme; val shape = AppShapes.Md
    val bg by animateColorAsState(if (selected) scheme.primary.copy(alpha = 0.12f) else Color.Transparent, tween(AppDurations.SHORT_MS), label = "gridCellBg")
    val cellScale by animateFloatAsState(if (selected) 0.96f else 1f, AppSprings.cardPress(), label = "gridCellScale")
    Column(modifier.graphicsLayer { scaleX = cellScale; scaleY = cellScale }.clip(shape).background(bg).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(AppSpace.space6), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).background(currentSurfaceColor(SurfaceLevel.BLOCK)), contentAlignment = Alignment.Center) {
            FileThumbnail(item, null, shape, Modifier.fillMaxSize())
            androidx.compose.animation.AnimatedVisibility(selectionMode, enter = scaleIn(AppSprings.dialog()) + fadeIn(tween(AppDurations.PRESS_MS)), exit = scaleOut(tween(AppDurations.OVERLAY_EXIT_MS)) + fadeOut(tween(AppDurations.FAST_FADE_MS)),
                modifier = Modifier.align(Alignment.TopEnd).padding(AppSpace.space6)) {
                Icon(if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = stringResource(if (selected) R.string.common_selected else R.string.common_unselected),
                    tint = if (selected) scheme.primary else Color.White, modifier = Modifier.size(AppSpace.space22))
            }
        }
        Spacer(Modifier.height(AppSpace.space6))
        Text(FileFormatters.middleEllipsis(item.name, 20), style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily), color = scheme.onSurface, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
    }
}
