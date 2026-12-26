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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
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

@Composable
fun EmptyStateView(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
    val reducedMotion = AppTheme.reducedMotion
    val density = LocalDensity.current
    val slidePx = with(density) { AppSpace.space14.toPx() }
    val polygon = remember { MaterialShapes.Clover4Leaf }
    val composePath = remember { polygon.toPath().asComposePath() }

    // Staggered entrance (DESIGN.md §8.2: 60ms steps)
    var showIcon by remember(title) { mutableStateOf(reducedMotion) }
    var showTitle by remember(title) { mutableStateOf(reducedMotion) }
    var showDesc by remember(title) { mutableStateOf(reducedMotion) }
    var showAction by remember(title) { mutableStateOf(reducedMotion) }

    LaunchedEffect(title, reducedMotion) {
        if (reducedMotion) {
            showIcon = true
            showTitle = true
            showDesc = true
            showAction = true
            return@LaunchedEffect
        }
        showIcon = true
        delay(AppDurations.STAGGER_STEP_MS)
        showTitle = true
        delay(AppDurations.STAGGER_STEP_MS)
        showDesc = true
        delay(AppDurations.STAGGER_STEP_MS)
        showAction = true
    }

    val iconAlpha by animateFloatAsState(if (showIcon) 1f else 0f, tween(AppDurations.EMPTY_ICON_MS), label = "esIconA")
    val iconScale by animateFloatAsState(if (showIcon) 1f else 0.88f, AppSprings.dialog(), label = "esIconS")
    val titleAlpha by animateFloatAsState(if (showTitle) 1f else 0f, tween(AppDurations.EMPTY_CONTENT_MS), label = "esTitleA")
    val titleOffset by animateFloatAsState(if (showTitle) 0f else slidePx, AppSprings.dialog(), label = "esTitleY")
    val descAlpha by animateFloatAsState(if (showDesc) 1f else 0f, tween(AppDurations.EMPTY_CONTENT_MS), label = "esDescA")
    val descOffset by animateFloatAsState(if (showDesc) 0f else slidePx, AppSprings.dialog(), label = "esDescY")
    val actionAlpha by animateFloatAsState(if (showAction) 1f else 0f, tween(AppDurations.EMPTY_CONTENT_MS), label = "esActionA")
    val actionOffset by animateFloatAsState(if (showAction) 0f else slidePx, AppSprings.dialog(), label = "esActionY")

    // Gentle ambient breathing rotation on the Clover4Leaf backdrop (paused in reduced motion)
    val backdropRotation = if (reducedMotion) {
        null
    } else {
        val breathing = rememberInfiniteTransition(label = "cloverBreath")
        breathing.animateFloat(
            initialValue = -4f,
            targetValue = 4f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = AppDurations.EMPTY_ROTATION_MS, easing = AppEasing.easeInOut),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "cloverRot",
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpace.space32, vertical = AppSpace.space48),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(AppSizes.emptyBackdrop)
                .graphicsLayer {
                    alpha = iconAlpha
                    scaleX = iconScale
                    scaleY = iconScale
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(AppSizes.emptyBackdrop)
                    .graphicsLayer { rotationZ = backdropRotation?.value ?: 0f }
                    .drawWithCache {
                        val s = kotlin.math.min(size.width, size.height)
                        onDrawBehind {
                            translate(left = (size.width - s) / 2f, top = (size.height - s) / 2f) {
                                scale(s, s, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                                    drawPath(
                                        composePath,
                                        color = scheme.primary.copy(alpha = AppOpacity.OPACITY_10),
                                    )
                                }
                            }
                        }
                    },
            )
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(AppSpace.space44),
            )
        }
        Spacer(Modifier.height(AppSpace.space16))
        Text(
            text = title,
            style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
            color = scheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.graphicsLayer {
                alpha = titleAlpha
                translationY = titleOffset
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
                translationY = descOffset
            },
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(AppSpace.space20))
            Button(
                onClick = onAction,
                shape = AppShapes.Full,
                modifier = Modifier.graphicsLayer {
                    alpha = actionAlpha
                    translationY = actionOffset
                },
            ) {
                Text(actionLabel)
            }
        }
    }
}

/**
 * Error state following DESIGN.md v3 §11: SoftBurst backdrop, error-tinted icon,
 * primary Retry button, and optional expandable details text button.
 */
@Composable
fun ErrorStateView(
    title: String,
    description: String,
    retryLabel: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    details: String? = null,
    icon: ImageVector = Icons.Rounded.ErrorOutline,
) {
    val scheme = AppTheme.colorScheme
    val polygon = remember { MaterialShapes.SoftBurst }
    val composePath = remember { polygon.toPath().asComposePath() }
    var showDetails by remember(details) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpace.space32, vertical = AppSpace.space48),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(AppSizes.emptyBackdrop),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(AppSizes.emptyBackdrop)
                    .drawWithCache {
                        val s = kotlin.math.min(size.width, size.height)
                        onDrawBehind {
                            translate(left = (size.width - s) / 2f, top = (size.height - s) / 2f) {
                                scale(s, s, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                                    drawPath(
                                        composePath,
                                        color = scheme.error.copy(alpha = AppOpacity.OPACITY_10),
                                    )
                                }
                            }
                        }
                    },
            )
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = scheme.error,
                modifier = Modifier.size(AppSpace.space44),
            )
        }
        Spacer(Modifier.height(AppSpace.space16))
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
        Button(
            onClick = onRetry,
            shape = AppShapes.Full,
        ) {
            Text(retryLabel)
        }
        if (!details.isNullOrBlank()) {
            Spacer(Modifier.height(AppSpace.space4))
            TextButton(onClick = { showDetails = !showDetails }) {
                Text(stringResource(if (showDetails) R.string.state_hide_details else R.string.state_show_details))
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

/**
 * Full-page loading state following DESIGN.md v3 §11: ContainedLoadingIndicator,
 * optional slow hint after 3 seconds, and optional Cancel action after 10 seconds.
 */
@Composable
fun PageLoadingView(
    modifier: Modifier = Modifier,
    slowHint: String? = null,
    onCancel: (() -> Unit)? = null,
) {
    val scheme = AppTheme.colorScheme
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

    val effectiveHint = slowHint ?: stringResource(R.string.state_loading_slow)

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
                text = effectiveHint,
                style = AppText.FOOTNOTE.style(fontFamily = AppTheme.fontFamily),
                color = scheme.onSurfaceVariant,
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
