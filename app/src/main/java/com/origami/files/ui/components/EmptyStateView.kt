package com.origami.files.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import com.origami.files.R
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppOpacity
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSizes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlinx.coroutines.delay
import kotlin.math.min

@Composable
private fun PolygonBackdropIcon(
    polygon: RoundedPolygon,
    color: Color,
    icon: ImageVector,
    rotation: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val composePath = remember(polygon) { polygon.toPath().asComposePath() }
    Box(modifier.size(AppSizes.emptyBackdrop), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(AppSizes.emptyBackdrop)
                .graphicsLayer { rotationZ = rotation }
                .drawWithCache {
                    val s = min(size.width, size.height)
                    onDrawBehind {
                        translate((size.width - s) / 2f, (size.height - s) / 2f) {
                            scale(s, s, Offset.Zero) {
                                drawPath(composePath, color = color.copy(alpha = AppOpacity.OPACITY_10))
                            }
                        }
                    }
                },
        )
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(AppSpace.space44),
        )
    }
}

@Composable
fun EmptyStateView(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    val scheme = AppTheme.colorScheme
    val reduced = AppTheme.reducedMotion
    val slidePx = with(LocalDensity.current) { AppSpace.space14.toPx() }
    var stage by remember(title, reduced) { mutableIntStateOf(if (reduced) 4 else 0) }
    LaunchedEffect(title, reduced) {
        if (!reduced) {
            for (s in 1..4) {
                stage = s
                if (s < 4) delay(AppDurations.STAGGER_STEP_MS)
            }
        }
    }
    val iconAlpha by animateFloatAsState(
        targetValue = if (stage >= 1) 1f else 0f,
        animationSpec = tween(AppDurations.EMPTY_ICON_MS),
        label = "esIconA",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (stage >= 1) 1f else 0.88f,
        animationSpec = AppSprings.dialog(),
        label = "esIconS",
    )
    val titleAlpha by animateFloatAsState(
        targetValue = if (stage >= 2) 1f else 0f,
        animationSpec = tween(AppDurations.EMPTY_CONTENT_MS),
        label = "esTitleA",
    )
    val titleY by animateFloatAsState(
        targetValue = if (stage >= 2) 0f else slidePx,
        animationSpec = AppSprings.dialog(),
        label = "esTitleY",
    )
    val descAlpha by animateFloatAsState(
        targetValue = if (stage >= 3) 1f else 0f,
        animationSpec = tween(AppDurations.EMPTY_CONTENT_MS),
        label = "esDescA",
    )
    val descY by animateFloatAsState(
        targetValue = if (stage >= 3) 0f else slidePx,
        animationSpec = AppSprings.dialog(),
        label = "esDescY",
    )
    val actionAlpha by animateFloatAsState(
        targetValue = if (stage >= 4) 1f else 0f,
        animationSpec = tween(AppDurations.EMPTY_CONTENT_MS),
        label = "esActionA",
    )
    val actionY by animateFloatAsState(
        targetValue = if (stage >= 4) 0f else slidePx,
        animationSpec = AppSprings.dialog(),
        label = "esActionY",
    )
    val rotation = if (reduced || compact) {
        null
    } else {
        rememberInfiniteTransition(label = "cloverBreath").animateFloat(
            initialValue = -4f,
            targetValue = 4f,
            animationSpec = infiniteRepeatable(
                animation = tween(AppDurations.EMPTY_ROTATION_MS, easing = AppEasing.easeInOut),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "cloverRot",
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpace.space32, vertical = if (compact) AppSpace.space8 else AppSpace.space48),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (!compact) {
            PolygonBackdropIcon(
                polygon = MaterialShapes.Clover4Leaf,
                color = scheme.primary,
                icon = icon,
                rotation = rotation?.value ?: 0f,
                modifier = Modifier.graphicsLayer {
                    alpha = iconAlpha
                    scaleX = iconScale
                    scaleY = iconScale
                },
            )
            Spacer(Modifier.height(AppSpace.space16))
        }
        Text(
            text = title,
            style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.graphicsLayer {
                alpha = titleAlpha
                translationY = titleY
            },
        )
        Spacer(Modifier.height(AppSpace.space6))
        Text(
            text = description,
            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.graphicsLayer {
                alpha = descAlpha
                translationY = descY
            },
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(AppSpace.space20))
            Button(
                onClick = onAction,
                shape = AppShapes.Full,
                modifier = Modifier.graphicsLayer {
                    alpha = actionAlpha
                    translationY = actionY
                },
            ) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
fun ErrorStateView(
    title: String,
    description: String,
    retryLabel: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    details: String? = null,
    icon: ImageVector = Icons.Rounded.ErrorOutline,
    compact: Boolean = false,
    onEdit: (() -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    var showDetails by remember(details) { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpace.space32, vertical = if (compact) AppSpace.space8 else AppSpace.space48),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (!compact) {
            PolygonBackdropIcon(
                polygon = MaterialShapes.SoftBurst,
                color = scheme.error,
                icon = icon,
            )
            Spacer(Modifier.height(AppSpace.space16))
        }
        Text(
            text = title,
            style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(AppSpace.space6))
        Text(
            text = description,
            style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(AppSpace.space20))
        Button(onClick = onRetry, shape = AppShapes.Full) {
            Text(retryLabel)
        }
        if (onEdit != null) {
            TextButton(onClick = onEdit) { Text(stringResource(R.string.remote_title_edit)) }
        }
        if (!details.isNullOrBlank()) {
            Spacer(Modifier.height(AppSpace.space4))
            TextButton(onClick = { showDetails = !showDetails }) {
                Text(
                    stringResource(
                        if (showDetails) R.string.state_hide_details else R.string.state_show_details,
                    ),
                )
            }
            AnimatedVisibility(
                visible = showDetails,
                enter = expandVertically() + fadeIn(tween(AppDurations.SHORT_MS)),
                exit = shrinkVertically() + fadeOut(tween(AppDurations.FAST_FADE_MS)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = AppSpace.space6)
                        .background(currentSurfaceColor(SurfaceLevel.INSET), AppShapes.Md)
                        .padding(AppSpace.space12),
                ) {
                    Text(
                        text = details,
                        style = AppText.CAPTION1.style(fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
fun PageLoadingView(
    modifier: Modifier = Modifier,
    slowHint: String? = null,
    onCancel: (() -> Unit)? = null,
) {
    var showHint by remember { mutableStateOf(false) }
    var showCancel by remember { mutableStateOf(false) }
    LaunchedEffect(slowHint, onCancel) {
        delay(3_000L)
        showHint = true
        if (onCancel != null) {
            delay(7_000L)
            showCancel = true
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(AppSpace.space32),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ContainedLoadingIndicator()
        AnimatedVisibility(
            visible = showHint,
            enter = fadeIn(tween(AppDurations.MID_MS)) + expandVertically(),
        ) {
            Text(
                text = slowHint ?: stringResource(R.string.state_loading_slow),
                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                color = AppTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = AppSpace.space12),
            )
        }
        if (onCancel != null) {
            AnimatedVisibility(
                visible = showCancel,
                enter = fadeIn(tween(AppDurations.MID_MS)) + expandVertically(),
            ) {
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.padding(top = AppSpace.space8),
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        }
    }
}
