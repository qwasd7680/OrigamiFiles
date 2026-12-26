package com.origami.files.ui.screens.preview

import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.origami.files.data.LyricLine
import com.origami.files.data.RubySegment
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sqrt

private data class TimedSubRun(
    val group: VisualWordGroup,
    val slices: List<VisualTimingSlice>,
    val sliceStartMs: Long,
    val sliceEndMs: Long,
    val layout: TextLayoutResult,
    val localX: Float,
    val width: Float,
    val height: Float,
) {
    fun progress(positionMs: Long): Float =
        evaluatePiecewiseProgress(slices, sliceStartMs, sliceEndMs, positionMs)
}

private data class MeasuredRubyItem(
    val segment: RubySegment,
    val mainLayout: TextLayoutResult,
    val rubyLayout: TextLayoutResult?,
    val slotWidth: Float,
    val mainOffsetX: Float,
    val rubyOffsetX: Float,
    val isWhitespace: Boolean,
    val timedRuns: List<TimedSubRun>,
    val combinedStartMs: Long?,
    val combinedEndMs: Long?,
) {
    fun rubyProgress(positionMs: Long): Float {
        val s = combinedStartMs ?: return 0f
        val e = combinedEndMs ?: return 0f
        return when {
            positionMs <= s -> 0f
            positionMs >= e -> 1f
            else -> ((positionMs - s).toFloat() / (e - s).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
        }
    }
}

private data class PlacedRubyItem(
    val item: MeasuredRubyItem,
    val slotX: Float,
    val mainTopY: Float,
    val rubyTopY: Float,
)

private data class RubyLayoutPlan(
    val placed: List<PlacedRubyItem>,
    val width: Int,
    val height: Int,
)

private fun measureRubyItems(
    line: LyricLine,
    segments: List<RubySegment>,
    mainStyle: TextStyle,
    rubyStyle: TextStyle,
    rubyMinGapPx: Float,
    measurer: TextMeasurer,
): List<MeasuredRubyItem> {
    // Group adjacent non-CJK split syllables (e.g. "c" + "ry" -> "cry") so English words inside
    // ruby-annotated lyrics animate as one cohesive unit with piecewise syllable sweep timing.
    val wordGroups = groupVisualWords(line.text, line.words)

    return segments.map { seg ->
        val mainLayout = measurer.measure(seg.text, style = mainStyle, maxLines = 1, softWrap = false)
        val rubyLayout = seg.ruby?.takeIf { it.isNotBlank() }?.let {
            measurer.measure(it, style = rubyStyle, maxLines = 1, softWrap = false)
        }
        val mainW = mainLayout.size.width.toFloat()
        val rubyW = rubyLayout?.size?.width?.toFloat() ?: 0f
        val slotW = maxOf(mainW, if (rubyW > 0f) rubyW + rubyMinGapPx else 0f)
        val mainOffsetX = (slotW - mainW) * 0.5f
        val rubyOffsetX = (slotW - rubyW) * 0.5f

        val intersecting = wordGroups.filter { it.charEnd > seg.charStart && it.charStart < seg.charEnd }
        val timedRuns = buildList {
            for (group in intersecting) {
                val a = maxOf(seg.charStart, group.charStart)
                val b = minOf(seg.charEnd, group.charEnd)
                if (a >= b) continue
                val localA = a - seg.charStart
                val localB = b - seg.charStart
                if (localA == 0 && localB == seg.text.length) {
                    val slices = buildTimingSlicesForRange(group, a, b, mainLayout, rtl = false)
                    if (slices.isEmpty()) continue
                    add(
                        TimedSubRun(
                            group = group,
                            slices = slices,
                            sliceStartMs = slices.minOf { it.startMs },
                            sliceEndMs = slices.maxOf { it.endMs },
                            layout = mainLayout,
                            localX = 0f,
                            width = mainW.coerceAtLeast(1f),
                            height = mainLayout.size.height.toFloat().coerceAtLeast(1f),
                        ),
                    )
                } else {
                    val subText = seg.text.substring(localA, localB)
                    if (subText.isBlank()) continue
                    val subLayout = measurer.measure(subText, style = mainStyle, maxLines = 1, softWrap = false)
                    val slices = buildTimingSlicesForRange(group, a, b, subLayout, rtl = false)
                    if (slices.isEmpty()) continue
                    val boxA = mainLayout.getBoundingBox(localA)
                    val boxB = mainLayout.getBoundingBox(localB - 1)
                    val localLeft = minOf(boxA.left, boxB.left)
                    add(
                        TimedSubRun(
                            group = group,
                            slices = slices,
                            sliceStartMs = slices.minOf { it.startMs },
                            sliceEndMs = slices.maxOf { it.endMs },
                            layout = subLayout,
                            localX = localLeft,
                            width = subLayout.size.width.toFloat().coerceAtLeast(1f),
                            height = subLayout.size.height.toFloat().coerceAtLeast(1f),
                        ),
                    )
                }
            }
        }

        MeasuredRubyItem(
            segment = seg,
            mainLayout = mainLayout,
            rubyLayout = rubyLayout,
            slotWidth = slotW,
            mainOffsetX = mainOffsetX,
            rubyOffsetX = rubyOffsetX,
            isWhitespace = seg.text.isBlank(),
            timedRuns = timedRuns,
            combinedStartMs = intersecting.minOfOrNull { it.startMs },
            combinedEndMs = intersecting.maxOfOrNull { it.endMs },
        )
    }
}

private fun layoutRubyRows(
    items: List<MeasuredRubyItem>,
    maxWidthPx: Int,
    textAlign: TextAlign,
    rubyToMainGapPx: Float,
    rowSpacingPx: Float,
    rubyBandHeightPx: Float,
    mainBandHeightPx: Float,
): RubyLayoutPlan {
    if (items.isEmpty() || maxWidthPx <= 0) return RubyLayoutPlan(emptyList(), 0, 0)
    val maxW = maxWidthPx.toFloat()

    // Group non-whitespace clauses separated by spaces so half-line pauses wrap cleanly at phrase boundaries
    val clauses = mutableListOf<List<MeasuredRubyItem>>()
    var currentClause = mutableListOf<MeasuredRubyItem>()
    for (item in items) {
        if (item.isWhitespace) {
            if (currentClause.isNotEmpty()) {
                clauses.add(currentClause)
                currentClause = mutableListOf()
            }
            clauses.add(listOf(item))
        } else {
            currentClause.add(item)
        }
    }
    if (currentClause.isNotEmpty()) clauses.add(currentClause)

    val rows = mutableListOf<MutableList<MeasuredRubyItem>>()
    var row = mutableListOf<MeasuredRubyItem>()
    var rowWidth = 0f

    fun flushRow() {
        while (row.isNotEmpty() && row.last().isWhitespace) {
            row.removeAt(row.lastIndex)
        }
        if (row.isNotEmpty()) {
            rows.add(row)
        }
        row = mutableListOf()
        rowWidth = 0f
    }

    for (clause in clauses) {
        if (clause.size == 1 && clause[0].isWhitespace) {
            if (clause[0].segment.text.contains('\n')) {
                flushRow()
            } else if (row.isNotEmpty()) {
                row.add(clause[0])
                rowWidth += clause[0].slotWidth
            }
            continue
        }
        val clauseWidth = clause.sumOf { it.slotWidth.toDouble() }.toFloat()
        if (row.isNotEmpty() && rowWidth + clauseWidth <= maxW) {
            row.addAll(clause)
            rowWidth += clauseWidth
        } else if (row.isNotEmpty() && clauseWidth <= maxW) {
            // Whole clause fits cleanly on the next row — break at the space instead of stranding 1 char!
            flushRow()
            row.addAll(clause)
            rowWidth = clauseWidth
        } else {
            // Clause itself is wider than maxWidth (or row is empty): wrap greedily at ruby-segment boundaries
            for (item in clause) {
                if (row.isNotEmpty() && rowWidth + item.slotWidth > maxW) {
                    flushRow()
                }
                row.add(item)
                rowWidth += item.slotWidth
            }
        }
    }
    flushRow()

    if (rows.isEmpty()) return RubyLayoutPlan(emptyList(), maxWidthPx, 0)

    val singleRowHeight = rubyBandHeightPx + rubyToMainGapPx + mainBandHeightPx
    val placed = mutableListOf<PlacedRubyItem>()
    var y = 0f
    for ((rowIdx, rItems) in rows.withIndex()) {
        val totalW = rItems.sumOf { it.slotWidth.toDouble() }.toFloat()
        var x = when (textAlign) {
            TextAlign.End, TextAlign.Right -> (maxW - totalW).coerceAtLeast(0f)
            TextAlign.Center -> ((maxW - totalW) * 0.5f).coerceAtLeast(0f)
            else -> 0f
        }
        val rubyBaseTop = y
        val mainBaseTop = y + rubyBandHeightPx + rubyToMainGapPx
        for (item in rItems) {
            val rH = item.rubyLayout?.size?.height?.toFloat() ?: rubyBandHeightPx
            val mH = item.mainLayout.size.height.toFloat()
            placed.add(
                PlacedRubyItem(
                    item = item,
                    slotX = x,
                    rubyTopY = rubyBaseTop + (rubyBandHeightPx - rH),
                    mainTopY = mainBaseTop + (mainBandHeightPx - mH) * 0.5f,
                ),
            )
            x += item.slotWidth
        }
        y += singleRowHeight
        if (rowIdx < rows.lastIndex) {
            y += rowSpacingPx
        }
    }

    return RubyLayoutPlan(
        placed = placed,
        width = maxWidthPx,
        height = ceil(y).toInt().coerceAtLeast(1),
    )
}

private fun rubySmoothStep(fraction: Float): Float {
    val t = fraction.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Multi-line ruby-annotated lyric renderer: places each romanization label directly centered
 * above its corresponding Japanese kanji/kana across wrapped visual rows, with identical layout
 * metrics for active and inactive lines plus full Apple Music word sweep, unclipped bloom,
 * and monotonic sung lift.
 */
@Composable
internal fun RubyLyricLineText(
    line: LyricLine,
    segments: List<RubySegment>,
    isActive: Boolean,
    positionMs: State<Long>,
    activeColor: Color,
    inactiveColor: Color,
    rubyActiveColor: Color,
    rubyInactiveColor: Color,
    glowColor: Color,
    mainStyle: TextStyle,
    rubyStyle: TextStyle,
    textAlign: TextAlign,
    pastLiftPx: Float = 0f,
    compactScale: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val rubyMinGapPx = with(density) { 3.dp.toPx() }
    val rubyToMainGapPx = with(density) { 2.5.dp.toPx() }
    val rowSpacingPx = with(density) { if (compactScale) 6.dp.toPx() else 9.dp.toPx() }

    val items = remember(line.text, line.words, segments, mainStyle, rubyStyle, rubyMinGapPx) {
        measureRubyItems(line, segments, mainStyle, rubyStyle, rubyMinGapPx, measurer)
    }
    val rubyBandHeightPx = remember(items, rubyStyle, measurer) {
        items.maxOfOrNull { it.rubyLayout?.size?.height?.toFloat() ?: 0f }?.takeIf { it > 0f }
            ?: measurer.measure("a", style = rubyStyle, maxLines = 1, softWrap = false).size.height.toFloat()
    }
    val mainBandHeightPx = remember(items, mainStyle, measurer) {
        items.maxOfOrNull { it.mainLayout.size.height.toFloat() }?.takeIf { it > 0f }
            ?: measurer.measure("漢", style = mainStyle, maxLines = 1, softWrap = false).size.height.toFloat()
    }

    val planHolder = remember { arrayOfNulls<RubyLayoutPlan>(1) }
    val sungLift = with(density) { (if (compactScale) KaraokeCompactSungLiftDp else KaraokeSungLiftDp).toPx() }
    val innerRadius = with(density) { if (compactScale) 5.dp.toPx() else 8.dp.toPx() }
    val outerRadius = with(density) { if (compactScale) 11.dp.toPx() else 20.dp.toPx() }
    val edgeMax = with(density) { 14.dp.toPx() }
    val maxScaleCap = if (compactScale) 0.065f else 0.15f
    val minScaleCap = if (compactScale) 0.04f else 0.072f
    val outerGlowColor = remember(glowColor) { lerp(Color.White, glowColor, 0.20f) }

    Layout(
        content = {},
        modifier = modifier
            .semantics { text = AnnotatedString(line.text) }
            .drawWithCache {
                val planMasks = HashMap<PlacedRubyItem, Path>()
                onDrawBehind {
                val plan = planHolder[0] ?: return@onDrawBehind
                val karaokeActive = isActive && line.hasWordTiming
                val now = if (karaokeActive) positionMs.value else 0L

                for (p in plan.placed) {
                    val item = p.item
                    if (item.isWhitespace) continue

                    if (!karaokeActive) {
                        val mainColor = if (isActive) activeColor else inactiveColor
                        val rubyColor = if (isActive) rubyActiveColor else rubyInactiveColor
                        val yShift = if (isActive) 0f else pastLiftPx
                        item.rubyLayout?.let { rLayout ->
                            drawText(
                                textLayoutResult = rLayout,
                                color = rubyColor,
                                topLeft = Offset(p.slotX + item.rubyOffsetX, p.rubyTopY + yShift),
                            )
                        }
                        drawText(
                            textLayoutResult = item.mainLayout,
                            color = mainColor,
                            topLeft = Offset(p.slotX + item.mainOffsetX, p.mainTopY + yShift),
                        )
                        continue
                    }

                    // Active word-timed karaoke rendering: ruby smoothly brightens & floats alongside its word
                    val rProgress = item.rubyProgress(now)
                    val rLift = sungLift * sungRiseAt(rProgress)
                    item.rubyLayout?.let { rLayout ->
                        val rTopLeft = Offset(p.slotX + item.rubyOffsetX, p.rubyTopY - rLift)
                        when {
                            rProgress <= 0f -> drawText(
                                textLayoutResult = rLayout,
                                color = rubyInactiveColor,
                                topLeft = rTopLeft,
                            )
                            rProgress >= 1f -> drawText(
                                textLayoutResult = rLayout,
                                color = rubyActiveColor,
                                topLeft = rTopLeft,
                            )
                            else -> {
                                val rw = rLayout.size.width.toFloat().coerceAtLeast(1f)
                                val edge = min(edgeMax * 0.6f, rw * 0.35f).coerceAtLeast(1f)
                                val sx = -edge + (rw + 2f * edge) * rProgress
                                val sweep = Brush.horizontalGradient(
                                    colors = listOf(rubyActiveColor, rubyInactiveColor),
                                    startX = sx - edge,
                                    endX = sx + edge,
                                )
                                drawText(
                                    textLayoutResult = rLayout,
                                    brush = sweep,
                                    topLeft = rTopLeft,
                                )
                            }
                        }
                    }

                    // Draw each timed word sub-run of the main lyric with unclipped Apple Music bloom & monotonic lift
                    if (item.timedRuns.isEmpty()) {
                        drawText(
                            textLayoutResult = item.mainLayout,
                            color = inactiveColor,
                            topLeft = Offset(p.slotX + item.mainOffsetX, p.mainTopY),
                        )
                    } else {
                    // Keep untimed punctuation and gaps visible underneath the animated runs.
                    val origin = Offset(p.slotX + item.mainOffsetX, p.mainTopY)
                    val mask = planMasks.getOrPut(p) {
                        Path().apply {
                            for (run in item.timedRuns) {
                                val left = origin.x + run.localX
                                addRect(Rect(left, origin.y, left + run.width, origin.y + run.height))
                            }
                        }
                    }
                    clipPath(mask, ClipOp.Difference) {
                        drawText(item.mainLayout, color = inactiveColor, topLeft = origin)
                    }
                    for (run in item.timedRuns) {
                            drawRubyTimedRun(
                                run = run,
                                drawTopLeft = Offset(p.slotX + item.mainOffsetX + run.localX, p.mainTopY),
                                now = now,
                                activeColor = activeColor,
                                inactiveColor = inactiveColor,
                                outerGlowColor = outerGlowColor,
                                sungLift = sungLift,
                                innerRadius = innerRadius,
                                outerRadius = outerRadius,
                                edgeMax = edgeMax,
                                maxScaleCap = maxScaleCap,
                                minScaleCap = minScaleCap,
                            )
                        }
                    }
                }
            }
            },
    ) { _, constraints ->
        val maxW = constraints.maxWidth.coerceAtLeast(1)
        val plan = layoutRubyRows(
            items = items,
            maxWidthPx = maxW,
            textAlign = textAlign,
            rubyToMainGapPx = rubyToMainGapPx,
            rowSpacingPx = rowSpacingPx,
            rubyBandHeightPx = rubyBandHeightPx,
            mainBandHeightPx = mainBandHeightPx,
        )
        planHolder[0] = plan
        layout(plan.width, plan.height) {}
    }
}

private fun DrawScope.drawRubyTimedRun(
    run: TimedSubRun,
    drawTopLeft: Offset,
    now: Long,
    activeColor: Color,
    inactiveColor: Color,
    outerGlowColor: Color,
    sungLift: Float,
    innerRadius: Float,
    outerRadius: Float,
    edgeMax: Float,
    maxScaleCap: Float,
    minScaleCap: Float,
) {
    val progress = run.progress(now)
    if (run.group.isHyphen) {
        drawText(run.layout, color = lerp(inactiveColor, activeColor, progress), topLeft = drawTopLeft)
        return
    }
    if (progress <= 0f) {
        drawText(
            textLayoutResult = run.layout,
            color = inactiveColor,
            topLeft = drawTopLeft,
        )
        return
    }
    val emphasis = run.group.emphasisAt(now)
    if (progress >= 1f && emphasis == 0f) {
        drawText(
            textLayoutResult = run.layout,
            color = activeColor,
            topLeft = Offset(drawTopLeft.x, drawTopLeft.y - sungLift),
        )
        return
    }

    val aspect = (run.width / run.height.coerceAtLeast(1f)).coerceAtLeast(1f)
    val extraScale = if (emphasis > 0f && !run.group.touchesHyphen) {
        (maxScaleCap / sqrt(aspect)).coerceIn(minScaleCap, maxScaleCap) * emphasis
    } else {
        0f
    }
    val scale = 1f + extraScale
    val lift = sungLift * sungRiseAt(progress)
    val litBloom = emphasis * rubySmoothStep((progress - 0.08f) / 0.36f)
    val edge = min(edgeMax, run.width * 0.34f).coerceAtLeast(1f)
    val sweepX = -edge + (run.width + 2f * edge) * progress
    val pivot = Offset(drawTopLeft.x + run.width * 0.5f, drawTopLeft.y + run.height * 0.5f)

    withTransform({
        translate(top = -lift)
        if (scale > 1.0005f) {
            scale(scale, scale, pivot)
        }
    }) {
        if (litBloom > 0.01f) {
            val outerShadow = Shadow(
                color = outerGlowColor.copy(alpha = (litBloom * 0.64f).coerceIn(0f, 1f)),
                offset = Offset.Zero,
                blurRadius = outerRadius * (0.55f + 0.45f * litBloom),
            )
            val innerShadow = Shadow(
                color = Color.White.copy(alpha = (litBloom * 0.95f).coerceIn(0f, 1f)),
                offset = Offset.Zero,
                blurRadius = innerRadius * (0.50f + 0.50f * litBloom),
            )
            if (progress >= 1f) {
                val bloomAlpha = (0.35f + 0.65f * litBloom).coerceIn(0f, 1f)
                drawText(
                    textLayoutResult = run.layout,
                    color = activeColor.copy(alpha = bloomAlpha),
                    topLeft = drawTopLeft,
                    shadow = outerShadow,
                )
                drawText(
                    textLayoutResult = run.layout,
                    color = activeColor.copy(alpha = bloomAlpha),
                    topLeft = drawTopLeft,
                    shadow = innerShadow,
                )
            } else {
                val glowFill = activeColor.copy(alpha = (0.45f + 0.55f * litBloom).coerceIn(0f, 1f))
                val glowBrush = Brush.horizontalGradient(
                    colors = listOf(glowFill, Color.Transparent),
                    startX = sweepX - edge,
                    endX = sweepX + edge,
                )
                drawText(
                    textLayoutResult = run.layout,
                    brush = glowBrush,
                    topLeft = drawTopLeft,
                    shadow = outerShadow,
                )
                drawText(
                    textLayoutResult = run.layout,
                    brush = glowBrush,
                    topLeft = drawTopLeft,
                    shadow = innerShadow,
                )
            }
        }

        if (progress >= 1f) {
            drawText(
                textLayoutResult = run.layout,
                color = activeColor,
                topLeft = drawTopLeft,
            )
        } else {
            val sweep = Brush.horizontalGradient(
                colors = listOf(activeColor, inactiveColor),
                startX = sweepX - edge,
                endX = sweepX + edge,
            )
            drawText(
                textLayoutResult = run.layout,
                brush = sweep,
                topLeft = drawTopLeft,
            )
        }
    }
}
