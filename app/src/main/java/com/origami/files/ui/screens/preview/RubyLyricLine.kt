package com.origami.files.ui.screens.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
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
    fun rubyProgress(pos: Long): Float {
        val s = combinedStartMs ?: return 0f
        val e = combinedEndMs ?: return 0f
        return when {
            pos <= s -> 0f
            pos >= e -> 1f
            else -> ((pos - s).toFloat() / (e - s).coerceAtLeast(1L)).coerceIn(0f, 1f)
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
    val wordGroups = groupVisualWords(line.text, line.words)
    return segments.map { seg ->
        val mainLayout = measurer.measure(seg.text, mainStyle, maxLines = 1, softWrap = false)
        val rubyLayout = seg.ruby?.takeIf { it.isNotBlank() }?.let {
            measurer.measure(it, rubyStyle, maxLines = 1, softWrap = false)
        }
        val mainW = mainLayout.size.width.toFloat()
        val rubyW = rubyLayout?.size?.width?.toFloat() ?: 0f
        val slotW = maxOf(mainW, if (rubyW > 0f) rubyW + rubyMinGapPx else 0f)
        val intersecting = wordGroups.filter { it.charEnd > seg.charStart && it.charStart < seg.charEnd }
        val timedRuns = buildList {
            for (group in intersecting) {
                val a = maxOf(seg.charStart, group.charStart)
                val b = minOf(seg.charEnd, group.charEnd)
                if (a >= b) continue
                val localA = a - seg.charStart
                val localB = b - seg.charStart
                val fullSeg = localA == 0 && localB == seg.text.length
                val subText = if (fullSeg) seg.text else seg.text.substring(localA, localB)
                if (!fullSeg && subText.isBlank()) continue
                val subLayout = if (fullSeg) {
                    mainLayout
                } else {
                    measurer.measure(subText, mainStyle, maxLines = 1, softWrap = false)
                }
                val slices = buildTimingSlicesForRange(group, a, b, subLayout, rtl = false)
                if (slices.isEmpty()) continue
                val localLeft = if (fullSeg) {
                    0f
                } else {
                    minOf(
                        mainLayout.getBoundingBox(localA).left,
                        mainLayout.getBoundingBox(localB - 1).left,
                    )
                }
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
        MeasuredRubyItem(
            segment = seg,
            mainLayout = mainLayout,
            rubyLayout = rubyLayout,
            slotWidth = slotW,
            mainOffsetX = (slotW - mainW) * 0.5f,
            rubyOffsetX = (slotW - rubyW) * 0.5f,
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
    val clauses = mutableListOf<List<MeasuredRubyItem>>()
    var curClause = mutableListOf<MeasuredRubyItem>()
    for (item in items) {
        if (item.isWhitespace) {
            if (curClause.isNotEmpty()) {
                clauses.add(curClause)
                curClause = mutableListOf()
            }
            clauses.add(listOf(item))
        } else {
            curClause.add(item)
        }
    }
    if (curClause.isNotEmpty()) clauses.add(curClause)

    val rows = mutableListOf<MutableList<MeasuredRubyItem>>()
    var row = mutableListOf<MeasuredRubyItem>()
    var rowWidth = 0f
    fun flushRow() {
        while (row.isNotEmpty() && row.last().isWhitespace) row.removeAt(row.lastIndex)
        if (row.isNotEmpty()) rows.add(row)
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
        val cw = clause.sumOf { it.slotWidth.toDouble() }.toFloat()
        if (row.isNotEmpty() && rowWidth + cw <= maxW) {
            row.addAll(clause)
            rowWidth += cw
        } else if (row.isNotEmpty() && cw <= maxW) {
            flushRow()
            row.addAll(clause)
            rowWidth = cw
        } else {
            for (item in clause) {
                if (row.isNotEmpty() && rowWidth + item.slotWidth > maxW) flushRow()
                row.add(item)
                rowWidth += item.slotWidth
            }
        }
    }
    flushRow()
    if (rows.isEmpty()) return RubyLayoutPlan(emptyList(), maxWidthPx, 0)

    val rowH = rubyBandHeightPx + rubyToMainGapPx + mainBandHeightPx
    val placed = mutableListOf<PlacedRubyItem>()
    var y = 0f
    rows.forEachIndexed { rIdx, rItems ->
        val totalW = rItems.sumOf { it.slotWidth.toDouble() }.toFloat()
        var x = when (textAlign) {
            TextAlign.End, TextAlign.Right -> (maxW - totalW).coerceAtLeast(0f)
            TextAlign.Center -> ((maxW - totalW) * 0.5f).coerceAtLeast(0f)
            else -> 0f
        }
        for (item in rItems) {
            val rH = item.rubyLayout?.size?.height?.toFloat() ?: rubyBandHeightPx
            val mH = item.mainLayout.size.height.toFloat()
            placed.add(
                PlacedRubyItem(
                    item = item,
                    slotX = x,
                    mainTopY = y + rubyBandHeightPx + rubyToMainGapPx + (mainBandHeightPx - mH) * 0.5f,
                    rubyTopY = y + (rubyBandHeightPx - rH),
                ),
            )
            x += item.slotWidth
        }
        y += rowH + if (rIdx < rows.lastIndex) rowSpacingPx else 0f
    }
    return RubyLayoutPlan(placed = placed, width = maxWidthPx, height = ceil(y).toInt().coerceAtLeast(1))
}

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
    val rowSpacingPx = with(density) { (if (compactScale) 6.dp else 9.dp).toPx() }
    val items = remember(line.text, line.words, segments, mainStyle, rubyStyle, rubyMinGapPx) {
        measureRubyItems(line, segments, mainStyle, rubyStyle, rubyMinGapPx, measurer)
    }
    val rubyBandH = remember(items, rubyStyle, measurer) {
        items.maxOfOrNull { it.rubyLayout?.size?.height?.toFloat() ?: 0f }?.takeIf { it > 0f }
            ?: measurer.measure("a", rubyStyle, maxLines = 1, softWrap = false).size.height.toFloat()
    }
    val mainBandH = remember(items, mainStyle, measurer) {
        items.maxOfOrNull { it.mainLayout.size.height.toFloat() }?.takeIf { it > 0f }
            ?: measurer.measure("漢", mainStyle, maxLines = 1, softWrap = false).size.height.toFloat()
    }
    val planHolder = remember { arrayOfNulls<RubyLayoutPlan>(1) }
    val metrics = remember(glowColor, compactScale, density) {
        with(density) {
            KaraokeMetrics(
                sungLift = (if (compactScale) KaraokeCompactSungLiftDp else KaraokeSungLiftDp).toPx(),
                innerRadius = (if (compactScale) 5.dp else 8.dp).toPx(),
                outerRadius = (if (compactScale) 11.dp else 20.dp).toPx(),
                edgeMax = 14.dp.toPx(),
                maxScaleCap = if (compactScale) 0.065f else 0.15f,
                minScaleCap = if (compactScale) 0.04f else 0.072f,
                outerGlowColor = lerp(Color.White, glowColor, 0.20f),
            )
        }
    }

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
                        val origin = Offset(p.slotX + item.mainOffsetX, p.mainTopY)
                        if (!karaokeActive) {
                            val yShift = if (isActive) 0f else pastLiftPx
                            item.rubyLayout?.let {
                                drawText(
                                    textLayoutResult = it,
                                    color = if (isActive) rubyActiveColor else rubyInactiveColor,
                                    topLeft = Offset(p.slotX + item.rubyOffsetX, p.rubyTopY + yShift),
                                )
                            }
                            drawText(
                                textLayoutResult = item.mainLayout,
                                color = if (isActive) activeColor else inactiveColor,
                                topLeft = Offset(origin.x, origin.y + yShift),
                            )
                            continue
                        }
                        val rp = item.rubyProgress(now)
                        item.rubyLayout?.let { rLayout ->
                            val rPos = Offset(
                                x = p.slotX + item.rubyOffsetX,
                                y = p.rubyTopY - metrics.sungLift * sungRiseAt(rp),
                            )
                            when {
                                rp <= 0f -> drawText(rLayout, color = rubyInactiveColor, topLeft = rPos)
                                rp >= 1f -> drawText(rLayout, color = rubyActiveColor, topLeft = rPos)
                                else -> {
                                    val rw = rLayout.size.width.toFloat().coerceAtLeast(1f)
                                    val edge = min(metrics.edgeMax * 0.6f, rw * 0.35f).coerceAtLeast(1f)
                                    val sx = -edge + (rw + 2f * edge) * rp
                                    drawText(
                                        textLayoutResult = rLayout,
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(rubyActiveColor, rubyInactiveColor),
                                            startX = sx - edge,
                                            endX = sx + edge,
                                        ),
                                        topLeft = rPos,
                                    )
                                }
                            }
                        }
                        if (item.timedRuns.isEmpty()) {
                            drawText(item.mainLayout, color = inactiveColor, topLeft = origin)
                            continue
                        }
                        val mask = planMasks.getOrPut(p) {
                            Path().apply {
                                for (run in item.timedRuns) {
                                    addRect(
                                        Rect(
                                            left = origin.x + run.localX,
                                            top = origin.y,
                                            right = origin.x + run.localX + run.width,
                                            bottom = origin.y + run.height,
                                        ),
                                    )
                                }
                            }
                        }
                        clipPath(mask, ClipOp.Difference) {
                            drawText(item.mainLayout, color = inactiveColor, topLeft = origin)
                        }
                        for (run in item.timedRuns) {
                            val pos = Offset(origin.x + run.localX, origin.y)
                            val progress = run.progress(now)
                            when {
                                run.group.isHyphen -> drawText(
                                    textLayoutResult = run.layout,
                                    color = lerp(inactiveColor, activeColor, progress),
                                    topLeft = pos,
                                )
                                progress <= 0f -> drawText(run.layout, color = inactiveColor, topLeft = pos)
                                progress >= 1f && run.group.emphasisAt(now) == 0f -> drawText(
                                    textLayoutResult = run.layout,
                                    color = activeColor,
                                    topLeft = Offset(pos.x, pos.y - metrics.sungLift),
                                )
                                else -> drawKaraokeWord(
                                    wordLayout = run.layout,
                                    group = run.group,
                                    progress = progress,
                                    now = now,
                                    drawTopLeft = pos,
                                    pivot = Offset(pos.x + run.width * 0.5f, pos.y + run.height * 0.5f),
                                    boxWidth = run.width,
                                    boxHeight = run.height,
                                    rtl = false,
                                    activeColor = activeColor,
                                    inactiveColor = inactiveColor,
                                    metrics = metrics,
                                )
                            }
                        }
                    }
                }
            },
    ) { _, constraints ->
        val plan = layoutRubyRows(
            items = items,
            maxWidthPx = constraints.maxWidth.coerceAtLeast(1),
            textAlign = textAlign,
            rubyToMainGapPx = rubyToMainGapPx,
            rowSpacingPx = rowSpacingPx,
            rubyBandHeightPx = rubyBandH,
            mainBandHeightPx = mainBandH,
        )
        planHolder[0] = plan
        layout(plan.width, plan.height) {}
    }
}
