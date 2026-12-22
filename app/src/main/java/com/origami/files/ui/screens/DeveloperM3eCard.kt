package com.origami.files.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import com.origami.files.R
import com.origami.files.data.AppUpdateRepository
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private class MorphingPolygonShape(
    private val morph: Morph,
    private val progress: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val androidPath = android.graphics.Path()
        morph.toPath(progress = progress, path = androidPath)
        val matrix = android.graphics.Matrix()
        val s = min(size.width, size.height)
        matrix.setScale(s, s)
        matrix.postTranslate((size.width - s) * 0.5f, (size.height - s) * 0.5f)
        androidPath.transform(matrix)
        return Outline.Generic(androidPath.asComposePath())
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DeveloperM3eCard(
    onOpenGithub: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = AppTheme.colorScheme
    val haptic = LocalHapticFeedback.current

    var showPlayground by remember { mutableStateOf(false) }
    var tapCount by remember { mutableIntStateOf(0) }
    var sliderProgress by remember { mutableFloatStateOf(0.68f) }
    var wavyActive by remember { mutableStateOf(true) }

    val avatarShapes = remember {
        listOf(
            MaterialShapes.Circle,
            MaterialShapes.Cookie9Sided,
            MaterialShapes.Clover4Leaf,
            MaterialShapes.Cookie12Sided,
            MaterialShapes.Cookie6Sided,
        )
    }

    val prevShape = avatarShapes[((tapCount - 1).coerceAtLeast(0)) % avatarShapes.size]
    val currShape = avatarShapes[tapCount % avatarShapes.size]
    val avatarMorph = remember(prevShape, currShape) { Morph(prevShape, currShape) }
    val morphProgress = remember { Animatable(1f) }
    val burstProgress = remember { Animatable(0f) }
    val popScale = remember { Animatable(1f) }

    LaunchedEffect(tapCount) {
        if (tapCount == 0) return@LaunchedEffect
        morphProgress.snapTo(0f)
        burstProgress.snapTo(0f)
        popScale.snapTo(1.16f)
        morphProgress.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        )
    }
    LaunchedEffect(tapCount) {
        if (tapCount == 0) return@LaunchedEffect
        popScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        )
    }
    LaunchedEffect(tapCount) {
        if (tapCount == 0) return@LaunchedEffect
        burstProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 680, easing = LinearEasing),
        )
    }

    val accentPalette = listOf(scheme.primary, scheme.tertiary, scheme.secondary)
    val activeAccent = accentPalette[tapCount % accentPalette.size]

    DashboardCard(modifier = modifier, clipContent = true) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier.size(60.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // Radial burst of native M3E rounded polygons on each avatar tap
                    val burstColors = listOf(scheme.primary, scheme.tertiary, scheme.secondary, scheme.primaryContainer)
                    val burstPolygons = remember {
                        listOf(
                            MaterialShapes.Cookie6Sided,
                            MaterialShapes.Clover4Leaf,
                            MaterialShapes.Cookie9Sided,
                            MaterialShapes.Circle,
                        )
                    }
                    if (tapCount > 0 && burstProgress.value in 0.01f..0.99f) {
                        Canvas(modifier = Modifier.requiredSize(128.dp)) {
                            val p = burstProgress.value
                            val easeOut = 1f - (1f - p) * (1f - p)
                            val alpha = (1f - p).coerceIn(0f, 1f)
                            val center = Offset(size.width * 0.5f, size.height * 0.5f)
                            val count = 10
                            val path = android.graphics.Path()
                            for (i in 0 until count) {
                                val angle = (2.0 * PI * i / count) + tapCount * 0.45
                                val dist = (26.dp.toPx() + 34.dp.toPx() * easeOut) * if (i % 2 == 0) 1f else 0.82f
                                val dotSize = (10.dp.toPx() * (1f - p * 0.45f)).coerceAtLeast(3f)
                                val px = center.x + (cos(angle) * dist).toFloat()
                                val py = center.y + (sin(angle) * dist).toFloat()
                                val poly = burstPolygons[i % burstPolygons.size]
                                Morph(poly, poly).toPath(0f, path)
                                val cPath = path.asComposePath()
                                rotate(degrees = p * 140f + i * 32f, pivot = Offset(px, py)) {
                                    translate(left = px - dotSize * 0.5f, top = py - dotSize * 0.5f) {
                                        scale(dotSize, dotSize, pivot = Offset.Zero) {
                                            drawPath(cPath, color = burstColors[i % burstColors.size].copy(alpha = alpha))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Tappable morphing avatar
                    val clippedShape = MorphingPolygonShape(avatarMorph, morphProgress.value.coerceIn(0f, 1f))
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .graphicsLayer {
                                scaleX = popScale.value
                                scaleY = popScale.value
                            }
                            .clip(clippedShape)
                            .background(activeAccent.copy(alpha = 0.25f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showPlayground = true
                                tapCount++
                            }
                            .padding(2.5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(R.drawable.author_avatar),
                            contentDescription = AppStrings.get(R.string.about_avatar_cd, AppUpdateRepository.REPO_OWNER),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(clippedShape),
                        )
                    }
                }

                Text(
                    text = AppUpdateRepository.REPO_OWNER,
                    style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                FilledTonalButton(
                    onClick = onOpenGithub,
                    shape = AppShapes.Full,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = scheme.primaryContainer,
                        contentColor = scheme.onPrimaryContainer,
                    ),
                ) {
                    Text(
                        text = AppStrings.get(R.string.about_github_profile),
                        style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        maxLines = 1,
                        softWrap = false,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            // Expressive native M3E controls playground revealed by tapping the avatar
            AnimatedVisibility(
                visible = showPlayground,
                enter = expandVertically(
                    animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
                ) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(220)) + fadeOut(tween(160)),
            ) {
                val spinTransition = rememberInfiniteTransition(label = "m3eBadgeSpin")
                val badgeSpin by spinTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 12_000, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart,
                    ),
                    label = "badgeSpinDeg",
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp)
                        .clip(AppShapes.Lg)
                        .background(currentSurfaceColor(SurfaceLevel.INSET))
                        .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), AppShapes.Lg)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Row 1: Native M3E LoadingIndicator, ContainedLoadingIndicator, CircularWavyProgressIndicator, spinning MaterialShapes
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                LoadingIndicator(
                                    modifier = Modifier.size(34.dp),
                                    color = activeAccent,
                                )
                                ContainedLoadingIndicator(
                                    modifier = Modifier.size(36.dp),
                                    containerColor = scheme.primaryContainer,
                                    indicatorColor = scheme.onPrimaryContainer,
                                )
                                CircularWavyProgressIndicator(
                                    modifier = Modifier.size(32.dp),
                                    color = scheme.tertiary,
                                    trackColor = scheme.tertiaryContainer,
                                )
                                SpinShapeChip(
                                    polygon = MaterialShapes.Clover4Leaf,
                                    color = scheme.secondaryContainer,
                                    rotationDeg = badgeSpin,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        tapCount++
                                    },
                                )
                                SpinShapeChip(
                                    polygon = MaterialShapes.Cookie6Sided,
                                    color = activeAccent.copy(alpha = 0.24f),
                                    rotationDeg = -badgeSpin * 0.7f,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        tapCount++
                                    },
                                )
                            }
                            IconButton(
                                onClick = { showPlayground = false },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowUp,
                                    contentDescription = AppStrings.get(R.string.common_back),
                                    tint = scheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }

                        // Row 2: Live native M3E wavy progress meter (indeterminate / interactive)
                        if (wavyActive) {
                            LinearWavyProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = activeAccent,
                                trackColor = scheme.surfaceContainerHighest,
                            )
                        } else {
                            WavyMeter(
                                progress = sliderProgress,
                                color = activeAccent,
                                amplitudeFraction = 0.85f,
                            )
                        }

                        // Row 3: Interactive Slider + Switch driving the native M3E controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Slider(
                                value = sliderProgress,
                                onValueChange = {
                                    sliderProgress = it
                                    if (wavyActive) wavyActive = false
                                },
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = wavyActive,
                                onCheckedChange = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    wavyActive = it
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpinShapeChip(
    polygon: RoundedPolygon,
    color: Color,
    rotationDeg: Float,
    onClick: () -> Unit,
) {
    val morph = remember(polygon) { Morph(polygon, polygon) }
    val androidPath = remember { android.graphics.Path() }
    Box(
        modifier = Modifier
            .size(28.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .drawWithCache {
                val composePath = Path()
                onDrawBehind {
                    morph.toPath(progress = 0f, path = androidPath)
                    composePath.reset()
                    composePath.addPath(androidPath.asComposePath())
                    val s = min(size.width, size.height)
                    rotate(degrees = rotationDeg) {
                        translate(left = (size.width - s) * 0.5f, top = (size.height - s) * 0.5f) {
                            scale(s, s, pivot = Offset.Zero) {
                                drawPath(composePath, color = color)
                            }
                        }
                    }
                }
            },
    )
}
