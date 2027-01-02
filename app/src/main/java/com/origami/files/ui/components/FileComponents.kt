package com.origami.files.ui.components

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import coil3.BitmapImage
import coil3.compose.SubcomposeAsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.origami.files.R
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.MultiFormatThumbRequest
import com.origami.files.data.RemoteMediaThumbRequest
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.RootImageRequest
import com.origami.files.data.SmbImageRequest
import com.origami.files.data.SmbReadPriority
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.FileCategory
import com.origami.files.ui.theme.FileTypeStyle
import com.origami.files.ui.theme.ListIconStyle
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun FileTypeBadge(
    category: FileCategory,
    size: Dp = AppSpace.space40,
    modifier: Modifier = Modifier,
    styleOverride: ListIconStyle? = null,
    icon: ImageVector = FileTypeStyle.iconFor(category),
) {
    val iconStyle = styleOverride ?: AppTheme.settings.listIconStyle
    val colors = FileTypeStyle.badgeColorsFor(
        category = category,
        colorScheme = AppTheme.colorScheme,
        isDark = AppTheme.isDark,
        style = AppTheme.colors.colorStyle,
        iconStyle = iconStyle,
        surfaceColor = currentSurfaceColor(),
    )
    val bgMod = if (iconStyle != ListIconStyle.LINEAR) {
        Modifier.background(colors.plate, AppShapes.badge(size))
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .size(size)
            .then(bgMod),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = category.displayName,
            tint = colors.ink,
            modifier = Modifier.size(size * if (iconStyle != ListIconStyle.LINEAR) 0.56f else 0.62f),
        )
    }
}

private fun buildThumbRequest(
    context: Context,
    item: FileItem,
    data: Any,
    cacheKey: String? = null,
): ImageRequest = ImageRequest.Builder(context)
    .data(data)
    .crossfade(AppDurations.PRESS_MS)
    .apply {
        if (cacheKey != null) {
            memoryCacheKey(cacheKey)
            diskCachePolicy(CachePolicy.DISABLED)
            memoryCachePolicy(CachePolicy.ENABLED)
        }
    }
    .build()

private val LocalThumbCategories = setOf(
    FileCategory.IMAGE,
    FileCategory.VIDEO,
    FileCategory.AUDIO,
    FileCategory.PDF,
    FileCategory.APK,
)

/** A folded paper sleeve for missing artwork. Ordinary file rows keep their type badges. */
@Composable
private fun MediaArtworkPlaceholder(item: FileItem, modifier: Modifier) {
    val scheme = AppTheme.colorScheme
    val key = (item.mediaAlbum ?: item.path).hashCode()
    val tint = when (key and 3) {
        0 -> scheme.secondaryContainer
        1 -> scheme.tertiaryContainer
        else -> scheme.primaryContainer
    }
    val paper = currentSurfaceColor(SurfaceLevel.BLOCK)
    val shade = scheme.onSurface.copy(alpha = 0.06f)
    val sheen = Color.White.copy(alpha = if (AppTheme.isDark) 0.08f else 0.36f)
    Box(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val edge = if (key and 4 == 0) 0.32f else 0.68f
            val fold = Path().apply {
                moveTo(0f, h * edge)
                lineTo(w, h * (1f - edge))
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            val flap = Path().apply {
                moveTo(w * edge, 0f)
                lineTo(w, 0f)
                lineTo(0f, h)
                lineTo(0f, h * edge)
                close()
            }
            val wash = Brush.linearGradient(listOf(tint, paper))
            val light = Brush.linearGradient(listOf(sheen, Color.Transparent))
            val depth = Brush.verticalGradient(listOf(Color.Transparent, shade))
            onDrawBehind {
                drawRect(wash)
                drawPath(flap, light)
                drawPath(fold, depth)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        FileTypeBadge(category = item.category, size = AppTheme.spacing.categoryBadgeSize)
    }
}

@Composable
fun FileThumbnail(
    item: FileItem,
    size: Dp? = AppSpace.space40,
    shape: Shape = size?.let { AppShapes.badge(it) } ?: AppShapes.Md,
    modifier: Modifier = Modifier,
    artwork: Boolean = false,
    onBitmapReady: ((Bitmap) -> Unit)? = null,
) {
    val context = LocalContext.current
    val isSmbImage = item.isRemoteSmb &&
        !item.isDirectory &&
        item.category == FileCategory.IMAGE &&
        item.smbConnectionId != null &&
        item.smbRelativePath != null
    val isRemoteMedia = item.isRemoteSmb &&
        !item.isDirectory &&
        (item.category == FileCategory.VIDEO || item.category == FileCategory.AUDIO) &&
        item.smbConnectionId != null &&
        item.smbRelativePath != null
    val isRootImage = item.isRootProtected && !item.isDirectory && item.category == FileCategory.IMAGE
    val canLoadLocal = !item.isDirectory &&
        !item.isVirtualZipEntry &&
        !item.isRemoteSmb &&
        !item.isRootProtected &&
        item.category in LocalThumbCategories
    val sizeMod = if (size != null) modifier.size(size) else modifier
    val badgeSize = size ?: AppSpace.space48
    val fallback: @Composable () -> Unit = {
        if (artwork) {
            MediaArtworkPlaceholder(item, Modifier.fillMaxSize().clip(shape))
        } else {
            FileTypeBadge(
                category = item.category,
                size = badgeSize,
                icon = if (item.isIpaPackage) Icons.Rounded.PhoneIphone else FileTypeStyle.iconFor(item.category),
            )
        }
    }

    if (!isSmbImage && !isRemoteMedia && !isRootImage && !canLoadLocal) {
        Box(sizeMod, contentAlignment = Alignment.Center) { fallback() }
        return
    }
    val model = remember(item) {
        when {
            isSmbImage -> SmbImageRequest(
                connectionId = item.smbConnectionId,
                remotePath = item.smbRelativePath,
                maxDimensionPx = SmbImageRequest.THUMB_MAX_DIM_PX,
                lastModifiedMs = item.lastModifiedMs,
                isThumbnail = true,
                priority = SmbReadPriority.THUMBNAIL,
                protocol = item.remoteProtocol ?: RemoteProtocol.SMB,
                sizeBytes = item.sizeBytes,
                source = item.remoteSource,
            ).let { buildThumbRequest(context, item, it, it.cacheKey()) }
            isRemoteMedia -> RemoteMediaThumbRequest(
                connectionId = item.smbConnectionId,
                remotePath = item.smbRelativePath,
                category = item.category,
                sizeBytes = item.sizeBytes,
                lastModifiedMs = item.lastModifiedMs,
                protocol = item.remoteProtocol ?: RemoteProtocol.SMB,
                source = item.remoteSource,
            ).let { buildThumbRequest(context, item, it, it.cacheKey()) }
            isRootImage -> RootImageRequest(
                path = item.path,
                maxDimensionPx = SmbImageRequest.THUMB_MAX_DIM_PX,
                lastModifiedMs = item.lastModifiedMs,
                isThumbnail = true,
            ).let { buildThumbRequest(context, item, it, it.cacheKey()) }
            item.category == FileCategory.IMAGE -> buildThumbRequest(context, item, item.path)
            else -> buildThumbRequest(
                context = context,
                item = item,
                data = MultiFormatThumbRequest(
                    path = item.path,
                    category = item.category,
                    lastModifiedMs = item.lastModifiedMs,
                ),
            )
        }
    }
    Box(
        modifier = sizeMod
            .clip(shape)
            .then(
                if (item.category == FileCategory.PDF) {
                    Modifier.border(AppSizes.hairline, AppTheme.colorScheme.outlineVariant, shape)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        SubcomposeAsyncImage(
            model = model,
            contentDescription = item.name,
            modifier = Modifier.fillMaxSize(),
            contentScale = if (item.category == FileCategory.APK) ContentScale.Fit else ContentScale.Crop,
            onSuccess = onBitmapReady?.let { cb ->
                { s -> (s.result.image as? BitmapImage)?.bitmap?.let(cb) }
            },
            loading = { SkeletonBox(Modifier.fillMaxSize(), shape) },
            error = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { fallback() }
            },
        )
        if (item.category == FileCategory.VIDEO && item.durationMs != null && item.durationMs > 0L) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(AppSpace.space4)
                    .background(Color.Black.copy(alpha = 0.55f), AppShapes.Full)
                    .padding(horizontal = AppSpace.space5, vertical = AppSpace.space1),
            ) {
                Text(
                    text = FileFormatters.formatDuration(item.durationMs),
                    style = AppText.CAPTION2.style(fontFamily = AppTheme.fontFamily),
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
internal fun rememberFileNameHints(items: List<FileItem>): Map<String, String> {
    val hints = remember(items) { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(items) {
        hints.value = withContext(Dispatchers.Default) { FileFormatters.distinctNameHints(items) }
    }
    return hints.value
}

@Composable
fun FileRow(
    item: FileItem,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    moreLabel: String = stringResource(R.string.file_actions_for, item.name),
    nameHint: String? = null,
) {
    val spacing = AppTheme.spacing
    val scheme = AppTheme.colorScheme
    val bgColor by animateColorAsState(
        targetValue = if (selected) scheme.primary.copy(alpha = 0.08f) else Color.Transparent,
        animationSpec = tween(AppDurations.SHORT_MS),
        label = "fileRowBg",
    )
    val checkScale by animateFloatAsState(
        targetValue = if (selected) 1.06f else 0.94f,
        animationSpec = AppSprings.cardPress(),
        label = "fileRowCheckScale",
    )
    val meta = if (item.isDirectory) {
        val countPart = item.childCount?.let {
            stringResource(R.string.common_items_count, it)
        } ?: stringResource(R.string.common_folder)
        if (item.lastModifiedMs > 0L) {
            "$countPart · ${FileFormatters.formatRelativeDate(item.lastModifiedMs)}"
        } else {
            countPart
        }
    } else {
        "${item.sizeLabel} · ${FileFormatters.formatRelativeDate(item.lastModifiedMs)}"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = spacing.minTouchTarget)
            .background(bgColor)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = when {
                    selectionMode || onMoreClick == null -> null
                    item.isVirtualZipEntry -> moreLabel
                    else -> stringResource(R.string.browser_action_multiselect)
                },
            )
            .semantics {
                if (selectionMode) {
                    role = Role.Checkbox
                    toggleableState = ToggleableState(selected)
                }
            }
            .padding(
                horizontal = spacing.listInsets.leading,
                vertical = spacing.listRowTwoLineVerticalPadding,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(
            visible = selectionMode,
            enter = expandHorizontally(AppSprings.sortableMove()) + fadeIn(tween(AppDurations.SHORT_MS)),
            exit = shrinkHorizontally(tween(AppDurations.SHORT_MS)) + fadeOut(tween(AppDurations.FAST_FADE_MS)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = stringResource(
                        if (selected) R.string.common_selected else R.string.common_unselected,
                    ),
                    tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(AppSpace.space24)
                        .graphicsLayer {
                            scaleX = checkScale
                            scaleY = checkScale
                        },
                )
                Spacer(Modifier.width(AppSpace.space12))
            }
        }
        FileThumbnail(
            item = item,
            size = spacing.fileRowThumbSize,
            shape = AppShapes.badge(spacing.fileRowThumbSize),
        )
        Spacer(Modifier.width(spacing.listLeadingTitleGap))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpace.space2)) {
            Text(
                text = item.name,
                style = AppText.BODY.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            if (nameHint != null) {
                Text(
                    text = nameHint,
                    style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
            Text(
                text = meta,
                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (item.isDirectory && !selectionMode && onMoreClick == null) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(AppSpace.space18),
            )
        } else if (onMoreClick != null && !selectionMode) {
            Box(
                modifier = Modifier
                    .size(spacing.minTouchTarget)
                    .clip(AppShapes.Full)
                    .semantics { contentDescription = moreLabel }
                    .clickable(role = Role.Button, onClick = onMoreClick),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "•••",
                    style = AppText.CAPTION2.style(emphasized = true),
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun FileGridCell(
    item: FileItem,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    onMoreClick: (() -> Unit)? = null,
    nameHint: String? = null,
    moreLabel: String = stringResource(R.string.file_actions_for, item.name),
) {
    val scheme = AppTheme.colorScheme
    val shape = AppShapes.Md
    val bg by animateColorAsState(
        targetValue = if (selected) scheme.primary.copy(alpha = 0.12f) else Color.Transparent,
        animationSpec = tween(AppDurations.SHORT_MS),
        label = "gridCellBg",
    )
    val cellScale by animateFloatAsState(
        targetValue = if (selected) 0.96f else 1f,
        animationSpec = AppSprings.cardPress(),
        label = "gridCellScale",
    )
    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = cellScale
                scaleY = cellScale
            }
            .clip(shape)
            .background(bg)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = when {
                    selectionMode || onMoreClick == null -> null
                    item.isVirtualZipEntry -> moreLabel
                    else -> stringResource(R.string.browser_action_multiselect)
                },
            )
            .semantics {
                if (selectionMode) {
                    role = Role.Checkbox
                    toggleableState = ToggleableState(selected)
                }
            }
            .padding(bottom = AppSpace.space6),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            FileThumbnail(
                item = item, size = null, shape = shape,
                modifier = Modifier.fillMaxSize().padding(AppSpace.space6).clip(shape)
                    .background(currentSurfaceColor(SurfaceLevel.BLOCK)),
            )
            if (!selectionMode && onMoreClick != null) {
                Box(
                    Modifier.align(Alignment.TopEnd)
                        .size(AppTheme.spacing.minTouchTarget)
                        .clip(AppShapes.Full)
                        .clickable(role = Role.Button, onClick = onMoreClick)
                        .padding(AppSpace.space6),
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Icon(
                        Icons.Rounded.MoreHoriz,
                        contentDescription = moreLabel,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.background(currentSurfaceColor(SurfaceLevel.CARD), AppShapes.Full)
                            .padding(AppSpace.space4).size(AppSpace.space18),
                    )
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = selectionMode,
                enter = scaleIn(AppSprings.dialog()) + fadeIn(tween(AppDurations.PRESS_MS)),
                exit = scaleOut(tween(AppDurations.OVERLAY_EXIT_MS)) + fadeOut(tween(AppDurations.FAST_FADE_MS)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(AppSpace.space6),
            ) {
                Icon(
                    imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = stringResource(
                        if (selected) R.string.common_selected else R.string.common_unselected,
                    ),
                    tint = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                    modifier = Modifier
                        .background(if (selected) scheme.primary else currentSurfaceColor(SurfaceLevel.CARD), AppShapes.Full)
                        .padding(AppSpace.space2).size(AppSpace.space22),
                )
            }
        }
        GridFileName(item.name)
        if (nameHint != null) {
            Text(
                text = nameHint,
                style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                modifier = Modifier.padding(horizontal = AppSpace.space4),
            )
        }
    }
}

@Composable
private fun GridFileName(name: String) {
    val style = AppText.SUBHEADLINE.style(fontFamily = AppTheme.fontFamily)
    val measurer = rememberTextMeasurer()
    val color = AppTheme.colorScheme.onSurface
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = AppSpace.space6)) {
        // Android supports start/middle ellipsis only for a single line. Elide
        // the start of the second line so even narrow cells keep the extension.
        val split = remember(name, style, constraints.maxWidth, measurer) {
            val layout = measurer.measure(
                name, style = style, maxLines = 2,
                constraints = Constraints(maxWidth = constraints.maxWidth),
            )
            if (layout.lineCount < 2) return@remember 0
            val nextLine = layout.getLineStart(1)
            val extension = name.lastIndexOf('.')
            when {
                layout.hasVisualOverflow -> nextLine
                extension in 1 until nextLine -> extension
                else -> 0
            }
        }
        if (split > 0) {
            Column(
                Modifier.fillMaxWidth().clearAndSetSemantics { text = AnnotatedString(name) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(name.take(split).trimEnd(), style = style, color = color, maxLines = 1)
                Text(
                    name.drop(split), style = style, color = color, maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
        } else Text(
            name, style = style, color = color, modifier = Modifier.fillMaxWidth(), maxLines = 2,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
