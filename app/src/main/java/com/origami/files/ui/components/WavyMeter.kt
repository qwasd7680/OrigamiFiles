package com.origami.files.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import com.origami.files.ui.theme.AppDurations
import com.origami.files.ui.theme.AppEasing
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

@Composable
fun WavyMeter(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = AppTheme.colorScheme.primary,
    trackColor: Color = currentSurfaceColor(SurfaceLevel.INSET),
    amplitudeFraction: Float = 1f,
) {
    val spacing = AppTheme.spacing
    val stroke = Stroke(
        width = with(LocalDensity.current) { spacing.wavyStrokeWidth.toPx() },
        cap = StrokeCap.Round,
    )
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(AppDurations.COMMON_MS, easing = AppEasing.standard),
        label = "wavyProgress",
    )
    LinearWavyProgressIndicator(
        progress = { animated },
        modifier = modifier.fillMaxWidth(),
        color = color,
        trackColor = trackColor,
        stroke = stroke,
        trackStroke = stroke,
        gapSize = spacing.wavyGap,
        stopSize = spacing.wavyStopSize,
        amplitude = { if (animated in 0.01f..0.99f) amplitudeFraction else 0f },
        wavelength = spacing.wavyWavelength,
    )
}

data class ProportionSegment(val value: Long, val color: Color)

@Composable
fun ProportionBar(segments: List<ProportionSegment>, modifier: Modifier = Modifier) {
    val spacing = AppTheme.spacing
    val total = segments.sumOf { it.value.coerceAtLeast(0L) }
    val nonZero = segments.filter { it.value > 0L }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(spacing.proportionBarHeight)
            .clip(AppShapes.Full)
            .background(currentSurfaceColor(SurfaceLevel.INSET)),
    ) {
        if (total > 0L && nonZero.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(spacing.proportionBarGap),
            ) {
                nonZero.forEach { seg ->
                    val w by animateFloatAsState(
                        targetValue = (seg.value.toFloat() / total).coerceAtLeast(0.01f),
                        animationSpec = AppSprings.sortableMove(),
                        label = "propWeight",
                    )
                    Box(
                        modifier = Modifier
                            .weight(w.coerceAtLeast(0.001f))
                            .fillMaxHeight()
                            .background(seg.color),
                    )
                }
            }
        }
    }
}
