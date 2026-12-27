package com.origami.files.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import com.origami.files.ui.theme.*

@Composable
fun WavyMeter(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = AppTheme.colorScheme.primary,
    trackColor: Color = currentSurfaceColor(SurfaceLevel.INSET),
    amplitudeFraction: Float = 1f,
) {
    val spacing = AppTheme.spacing
    val stroke = Stroke(width = with(LocalDensity.current) { spacing.wavyStrokeWidth.toPx() }, cap = StrokeCap.Round)
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), tween(AppDurations.COMMON_MS, easing = AppEasing.standard), label = "wavyProgress")
    LinearWavyProgressIndicator(
        progress = { animated }, modifier = modifier.fillMaxWidth(), color = color, trackColor = trackColor,
        stroke = stroke, trackStroke = stroke, gapSize = spacing.wavyGap, stopSize = spacing.wavyStopSize,
        amplitude = { if (animated in 0.01f..0.99f) amplitudeFraction else 0f }, wavelength = spacing.wavyWavelength,
    )
}

data class ProportionSegment(val value: Long, val color: Color)

@Composable
fun ProportionBar(segments: List<ProportionSegment>, modifier: Modifier = Modifier) {
    val spacing = AppTheme.spacing
    val total = segments.sumOf { it.value.coerceAtLeast(0L) }
    val nonZero = segments.filter { it.value > 0L }
    Box(modifier.fillMaxWidth().height(spacing.proportionBarHeight).clip(AppShapes.Full).background(currentSurfaceColor(SurfaceLevel.INSET))) {
        if (total > 0L && nonZero.isNotEmpty()) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(spacing.proportionBarGap)) {
                nonZero.forEach { seg ->
                    val w by animateFloatAsState((seg.value.toFloat() / total).coerceAtLeast(0.01f), AppSprings.sortableMove(), label = "propWeight")
                    Box(Modifier.weight(w.coerceAtLeast(0.001f)).fillMaxHeight().background(seg.color))
                }
            }
        }
    }
}
