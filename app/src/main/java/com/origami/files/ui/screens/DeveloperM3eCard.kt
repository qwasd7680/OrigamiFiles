package com.origami.files.ui.screens

import android.graphics.Matrix
import android.graphics.Path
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.TextAutoSize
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import com.origami.files.R
import com.origami.files.data.AppUpdateRepository
import com.origami.files.ui.components.DashboardCard
import com.origami.files.ui.components.OrigamiSlider
import com.origami.files.ui.components.WavyMeter
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.launch

private class MorphingPolygonShape(
    private val morph: Morph,
    private val progress: Float,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = Path().also { morph.toPath(progress, it) }
        val scale = min(size.width, size.height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate((size.width - scale) * 0.5f, (size.height - scale) * 0.5f)
        }
        path.transform(matrix)
        return Outline.Generic(path.asComposePath())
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
    var showPlayground by rememberSaveable { mutableStateOf(false) }
    var sliderProgress by rememberSaveable { mutableFloatStateOf(0.68f) }
    var wavyActive by rememberSaveable { mutableStateOf(true) }
    var taps by remember { mutableIntStateOf(0) }
    val reducedMotion = AppTheme.reducedMotion
    val onAvatarTap = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        showPlayground = true
        taps += 1
    }
    val shapes = remember {
        listOf(
            MaterialShapes.Circle,
            MaterialShapes.Cookie9Sided,
            MaterialShapes.Clover4Leaf,
            MaterialShapes.Cookie12Sided,
            MaterialShapes.Cookie6Sided,
        )
    }
    val morph = remember(taps) {
        val prev = shapes[((taps - 1).coerceAtLeast(0)) % shapes.size]
        val next = shapes[taps % shapes.size]
        Morph(prev, next)
    }
    val progress = remember { Animatable(1f) }
    val scale = remember { Animatable(1f) }
    val burst = remember { Animatable(1f) }
    LaunchedEffect(taps, reducedMotion) {
        if (taps == 0 || reducedMotion) {
            progress.snapTo(1f)
            scale.snapTo(1f)
            burst.snapTo(1f)
            return@LaunchedEffect
        }
        launch {
            burst.snapTo(0f)
            burst.animateTo(1f, tween(680, easing = LinearEasing))
        }
        progress.snapTo(0f)
        scale.snapTo(1.16f)
        launch {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
            )
        }
        launch {
            scale.animateTo(
                targetValue = 1f,
                animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
            )
        }
    }
    val avatarShape = MorphingPolygonShape(morph, progress.value.coerceIn(0f, 1f))
    val accent = listOf(scheme.primary, scheme.tertiary, scheme.secondary)[taps % 3]

    DashboardCard(modifier = modifier, clipContent = true) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(modifier = Modifier.size(60.dp), contentAlignment = Alignment.Center) {
                    if (taps > 0 && !reducedMotion) AvatarBurst(taps) { burst.value }
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .graphicsLayer {
                                scaleX = scale.value
                                scaleY = scale.value
                            }
                            .clip(avatarShape)
                            .background(accent.copy(alpha = 0.25f))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onAvatarTap,
                            )
                            .padding(2.5.dp),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.author_avatar),
                            contentDescription = stringResource(R.string.about_avatar_cd, AppUpdateRepository.REPO_OWNER),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(avatarShape),
                        )
                    }
                }
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(AppSpace.space4),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = AppUpdateRepository.REPO_OWNER,
                        style = AppText.HEADLINE.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                        color = scheme.onSurface,
                        maxLines = 1,
                        autoSize = TextAutoSize.StepBased(AppText.FOOTNOTE.size, AppText.HEADLINE.size),
                    )
                    FilledTonalButton(
                        onClick = onOpenGithub,
                        shape = AppShapes.Full,
                        contentPadding = PaddingValues(horizontal = AppSpace.space14, vertical = AppSpace.space8),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = scheme.primaryContainer,
                            contentColor = scheme.onPrimaryContainer,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.about_github_profile),
                            style = AppText.CAPTION1.style(emphasized = true, fontFamily = AppTheme.fontFamily),
                            modifier = Modifier.weight(1f, fill = false),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.width(AppSpace.space4))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(AppSpace.space14),
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = showPlayground,
                enter = expandVertically(
                    animationSpec = spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow),
                ) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(220)) + fadeOut(tween(160)),
            ) {
                ControlsPlayground(
                    activeAccent = accent,
                    sliderProgress = sliderProgress,
                    wavyActive = wavyActive,
                    onSliderChange = {
                        sliderProgress = it
                        wavyActive = false
                    },
                    onWaveChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        wavyActive = it
                    },
                    onShapeTap = onAvatarTap,
                    onCollapse = { showPlayground = false },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AvatarBurst(taps: Int, progress: () -> Float) {
    val scheme = AppTheme.colorScheme
    val colors = listOf(scheme.primary, scheme.tertiary, scheme.secondary, scheme.primaryContainer)
    val shapes = remember {
        listOf(
            MaterialShapes.Cookie6Sided,
            MaterialShapes.Clover4Leaf,
            MaterialShapes.Cookie9Sided,
            MaterialShapes.Circle,
        ).map { it.toPath().asComposePath() }
    }
    Canvas(Modifier.requiredSize(128.dp)) {
        val p = progress()
        if (p >= 1f) return@Canvas
        val travel = 1f - (1f - p) * (1f - p)
        val radius = 26.dp.toPx() + 34.dp.toPx() * travel
        val side = 10.dp.toPx() * (1f - p * 0.45f)
        repeat(10) { i ->
            val angle = 2.0 * PI * i / 10 + taps * 0.45
            val distance = if (i % 2 == 0) radius else radius * 0.82f
            val point = center + Offset((cos(angle) * distance).toFloat(), (sin(angle) * distance).toFloat())
            rotate(p * 140f + i * 32f, pivot = point) {
                translate(point.x - side / 2, point.y - side / 2) {
                    scale(side, side, pivot = Offset.Zero) {
                        drawPath(shapes[i % shapes.size], colors[i % colors.size].copy(alpha = 1f - p))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ControlsPlayground(
    activeAccent: Color,
    sliderProgress: Float,
    wavyActive: Boolean,
    onSliderChange: (Float) -> Unit,
    onWaveChange: (Boolean) -> Unit,
    onShapeTap: () -> Unit,
    onCollapse: () -> Unit,
) {
    val scheme = AppTheme.colorScheme
    val badgeSpin = if (AppTheme.reducedMotion) {
        null
    } else {
        rememberInfiniteTransition(label = "m3eBadgeSpin").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "badgeSpinDeg",
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp)
            .clip(AppShapes.Lg)
            .background(currentSurfaceColor(SurfaceLevel.INSET))
            .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.35f), AppShapes.Lg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        val gap = if (maxWidth < 232.dp) 4.dp else 10.dp
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(gap),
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
                        rotation = { badgeSpin?.value ?: 0f },
                        onClick = onShapeTap,
                    )
                    SpinShapeChip(
                        polygon = MaterialShapes.Cookie6Sided,
                        color = activeAccent.copy(alpha = 0.24f),
                        rotation = { (badgeSpin?.value ?: 0f) * -0.7f },
                        onClick = onShapeTap,
                    )
                }
                IconButton(
                    onClick = onCollapse,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = stringResource(R.string.state_hide_details),
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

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

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OrigamiSlider(
                    value = sliderProgress,
                    onValueChange = onSliderChange,
                    modifier = Modifier.weight(1f),
                )
                val waveLabel = stringResource(R.string.about_wave_animation)
                Switch(
                    modifier = Modifier.semantics { contentDescription = waveLabel },
                    checked = wavyActive,
                    onCheckedChange = onWaveChange,
                )
            }
        }
    }
}

@Composable
private fun SpinShapeChip(
    polygon: RoundedPolygon,
    color: Color,
    rotation: () -> Float,
    onClick: () -> Unit,
) {
    val path = remember(polygon) { polygon.toPath().asComposePath() }
    Canvas(
        Modifier
            .size(28.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .graphicsLayer { rotationZ = rotation() },
    ) {
        scale(size.width, size.height, pivot = Offset.Zero) { drawPath(path, color) }
    }
}
