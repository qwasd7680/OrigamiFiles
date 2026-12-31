package com.origami.files.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppSprings
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import com.origami.files.ui.theme.SurfaceLevel
import com.origami.files.ui.theme.currentSurfaceColor

internal data class Segment<T>(val value: T, val label: String, val icon: ImageVector? = null)

/** Keep labels at their natural width on compact windows and slide the selection into view. */
@Composable
internal fun <T> SegmentedPicker(
    options: List<Segment<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    labelToken: AppText? = null,
) {
    val scheme = AppTheme.colorScheme
    val spacing = AppTheme.spacing
    val reducedMotion = AppTheme.reducedMotion
    val density = LocalDensity.current
    val textOnly = options.all { it.icon == null }
    val token = labelToken ?: if (textOnly) AppText.FOOTNOTE else AppText.CAPTION1
    val labelStyle = token.style(emphasized = true, fontFamily = AppTheme.fontFamily)
    val measurer = rememberTextMeasurer()
    val minWidths = remember(options, labelStyle, density, measurer) {
        with(density) {
            options.map { option ->
                val text = measurer.measure(option.label, labelStyle, softWrap = false).size.width.toDp()
                val icon = if (option.icon == null) AppSpace.space0 else AppSpace.space20
                maxOf(spacing.minTouchTarget, text + icon + AppSpace.space16)
            }
        }
    }
    val scroll = rememberScrollState()
    val index = options.indexOfFirst { it.value == selected }
    if (index < 0) return
    val gutter = AppSpace.space4
    val track = if (textOnly) SurfaceLevel.INSET else SurfaceLevel.CARD
    val chipColor = if (textOnly) currentSurfaceColor(SurfaceLevel.CARD) else scheme.primaryContainer
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(spacing.ap(spacing.minTouchTarget).coerceAtLeast(spacing.minTouchTarget))
            .clip(AppShapes.Full)
            .background(currentSurfaceColor(track)),
    ) {
        val available = maxWidth - gutter * 2
        val widths = remember(minWidths, available) {
            val equal = available / options.size
            val extra = (available - minWidths.reduce { a, b -> a + b }).coerceAtLeast(AppSpace.space0)
            if (minWidths.all { it <= equal }) List(options.size) { equal }
            else minWidths.map { it + extra / options.size }
        }
        val target = widths.take(index).fold(AppSpace.space0) { x, width -> x + width }
        val left by animateDpAsState(target, AppSprings.navLensTravel(), label = "segmentLeft")
        val width by animateDpAsState(widths[index], AppSprings.navLensTravel(), label = "segmentWidth")
        LaunchedEffect(index, widths, available, density) {
            val start = with(density) { target.roundToPx() }
            val end = with(density) { (target + widths[index] - available).roundToPx() }
            val desired = scroll.value.coerceIn(end, start.coerceAtLeast(end))
            if (desired != scroll.value) {
                if (reducedMotion) scroll.scrollTo(desired) else scroll.animateScrollTo(desired)
            }
        }
        Box(Modifier.horizontalScroll(scroll).padding(horizontal = gutter)) {
            Box(
                Modifier
                    .offset { IntOffset((if (reducedMotion) target else left).roundToPx(), 0) }
                    .width(if (reducedMotion) widths[index] else width)
                    .fillMaxHeight()
                    .padding(vertical = gutter)
                    .background(chipColor, AppShapes.Full),
            )
            Row(Modifier.selectableGroup()) {
                options.forEachIndexed { i, option ->
                    val active = i == index
                    val tint by animateColorAsState(
                        targetValue = when {
                            !active -> scheme.onSurfaceVariant
                            textOnly -> scheme.primary
                            else -> scheme.onPrimaryContainer
                        },
                        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                        label = "segmentTint",
                    )
                    Row(
                        modifier = Modifier
                            .width(widths[i])
                            .fillMaxHeight()
                            .clip(AppShapes.Full)
                            .selectable(selected = active, role = Role.Tab) {
                                if (!active) onSelect(option.value)
                            },
                        horizontalArrangement = Arrangement.spacedBy(AppSpace.space4, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        option.icon?.let { icon ->
                            val scale by animateFloatAsState(
                                if (active && !reducedMotion) 1.08f else 1f,
                                AppSprings.cardPress(),
                                label = "segmentIconScale",
                            )
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(AppSpace.space16).graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                },
                            )
                        }
                        Text(
                            text = option.label,
                            style = token.style(emphasized = active, fontFamily = AppTheme.fontFamily),
                            color = tint,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}
