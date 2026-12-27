package com.origami.files.ui.screens.preview

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.origami.files.data.LyricLine
import com.origami.files.data.LyricWord
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/** Monotonic phase-locked lyric clock that dampens AudioTrack/Bluetooth jitter without rewinding. */
internal class SmoothLyricClock(initialPositionMs: Long = 0L) {
    private var positionMs: Double = initialPositionMs.coerceAtLeast(0L).toDouble()
    val currentMs: Long get() = positionMs.toLong()

    fun snap(targetMs: Long): Long {
        positionMs = targetMs.coerceAtLeast(0L).toDouble()
        return positionMs.toLong()
    }

    fun step(targetMs: Long, deltaMs: Double): Long {
        if (!deltaMs.isFinite()) return positionMs.toLong()
        val clampedDt = deltaMs.coerceIn(0.0, 50.0)
        val target = targetMs.coerceAtLeast(0L).toDouble()
        val error = target - positionMs
        if (abs(error) > SNAP_THRESHOLD_MS) {
            positionMs = target
            return positionMs.toLong()
        }
        val rate = if (error < 0.0) {
            (1.0 + error / 260.0).coerceIn(0.0, 1.0)
        } else {
            (1.0 + error / 160.0).coerceIn(1.0, 2.4)
        }
        val next = positionMs + clampedDt * rate
        positionMs = if (error >= 0.0 && next > target) {
            maxOf(positionMs + clampedDt, target)
        } else {
            maxOf(positionMs, next)
        }
        return positionMs.toLong()
    }

    companion object {
        const val SNAP_THRESHOLD_MS = 650.0
    }
}

@Composable
internal fun rememberSmoothLyricPositionMs(
    basePositionMs: Long,
    isPlaying: Boolean,
    enabled: Boolean,
    livePositionProvider: (() -> Long)? = null,
    timelineKey: Any = Unit,
    snapWhenPaused: Boolean = true,
): State<Long> {
    val running = enabled && isPlaying
    val clock = remember { SmoothLyricClock(basePositionMs) }
    val time = remember { mutableLongStateOf(basePositionMs) }
    val latestBaseMs by rememberUpdatedState(basePositionMs)
    val latestLive by rememberUpdatedState(livePositionProvider)

    LaunchedEffect(timelineKey) {
        time.longValue = clock.snap(latestBaseMs)
    }
    LaunchedEffect(basePositionMs, running, enabled, snapWhenPaused) {
        if (!running && (!enabled || snapWhenPaused || abs(clock.currentMs - basePositionMs) > 350L)) {
            time.longValue = clock.snap(basePositionMs)
        }
    }
    LaunchedEffect(running, timelineKey) {
        if (!running) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            val nanos = withFrameNanos { it }
            val dtMs = if (lastNanos == 0L) 0.0 else (nanos - lastNanos) / 1_000_000.0
            lastNanos = nanos
            time.longValue = clock.step(latestLive?.invoke() ?: latestBaseMs, dtMs)
        }
    }
    return time
}

internal fun karaokeSmoothStep(fraction: Float): Float =
    fraction.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

internal val KaraokeSungLiftDp = 2.6.dp
internal val KaraokeCompactSungLiftDp = 1.2.dp

internal fun sungRiseAt(progress: Float): Float =
    karaokeSmoothStep((progress * 1.15f).coerceIn(0f, 1f))

internal fun wordEmphasisAt(startMs: Long, endMs: Long, positionMs: Long): Float {
    val dur = (endMs - startMs).coerceAtLeast(1L)
    if (dur <= 400L || positionMs <= startMs || positionMs >= endMs + 260L) return 0f
    return karaokeSmoothStep((dur - 400L) / 480f) *
        karaokeSmoothStep((positionMs - startMs) / min(dur * 0.62f, 520f)) *
        (1f - karaokeSmoothStep((positionMs - endMs + 80L) / 340f))
}

internal fun LyricWord.emphasisAt(positionMs: Long): Float =
    wordEmphasisAt(startMs, endMs, positionMs)

internal data class WordCharSpan(val word: LyricWord, val charStart: Int, val charEnd: Int)

internal data class VisualWordGroup(
    val charStart: Int,
    val charEnd: Int,
    val startMs: Long,
    val endMs: Long,
    val parts: List<WordCharSpan>,
    val isHyphen: Boolean,
    val touchesHyphen: Boolean,
) {
    fun emphasisAt(positionMs: Long): Float =
        if (isHyphen) 0f else wordEmphasisAt(startMs, endMs, positionMs)
}

internal data class VisualTimingSlice(
    val startMs: Long,
    val endMs: Long,
    val startFraction: Float,
    val endFraction: Float,
)

internal fun evaluatePiecewiseProgress(
    slices: List<VisualTimingSlice>,
    groupStartMs: Long,
    groupEndMs: Long,
    positionMs: Long,
): Float {
    if (slices.isEmpty() || positionMs <= groupStartMs) return 0f
    if (positionMs >= groupEndMs) return 1f
    var progress = 0f
    for (s in slices) {
        when {
            positionMs >= s.endMs -> progress = maxOf(progress, s.endFraction)
            positionMs <= s.startMs -> break
            else -> {
                val f = ((positionMs - s.startMs).toFloat() / (s.endMs - s.startMs).coerceAtLeast(1L))
                    .coerceIn(0f, 1f)
                progress = maxOf(progress, s.startFraction + (s.endFraction - s.startFraction) * f)
            }
        }
    }
    return progress.coerceIn(0f, 1f)
}

internal fun isLyricHyphen(c: Char): Boolean = c in "-‐‑﹣－"

private fun isJoinableChar(ch: Char): Boolean = ch.isLetterOrDigit() && Character.UnicodeScript.of(ch.code) !in setOf(
    Character.UnicodeScript.HAN,
    Character.UnicodeScript.HIRAGANA,
    Character.UnicodeScript.KATAKANA,
    Character.UnicodeScript.HANGUL,
    Character.UnicodeScript.BOPOMOFO,
)

private fun canJoinSyllables(prev: String, next: String, prevEndMs: Long, nextStartMs: Long): Boolean {
    if (prev.isEmpty() || next.isEmpty() || nextStartMs - prevEndMs > 120L) return false
    val a = prev.last()
    val b = next.first()
    if (a.isLowerCase() && b.isUpperCase()) return false
    return (isJoinableChar(a) && isJoinableChar(b)) ||
        (a in "'’" && prev.any(::isJoinableChar) && isJoinableChar(b)) ||
        (isJoinableChar(a) && b in "'’" && next.any(::isJoinableChar))
}

internal fun groupVisualWords(lineText: String, words: List<LyricWord>): List<VisualWordGroup> {
    if (words.isEmpty() || lineText.isEmpty()) return emptyList()
    val spans = buildList {
        var cursor = 0
        for (word in words) {
            val start = cursor
            cursor += word.text.length
            val fIdx = word.text.indexOfFirst { !it.isWhitespace() }
            val lIdx = word.text.indexOfLast { !it.isWhitespace() }
            if (fIdx < 0 || lIdx < fIdx) continue
            val first = start + fIdx
            val end = start + lIdx + 1
            if (end > lineText.length) continue
            if (word.text.none(::isLyricHyphen)) {
                add(WordCharSpan(word = word, charStart = first, charEnd = end))
                continue
            }
            fun bound(off: Int) = word.startMs + word.durationMs * (off - first) / (end - first)
            var a = first
            while (a < end) {
                var b = a + 1
                if (!isLyricHyphen(lineText[a])) {
                    while (b < end && !isLyricHyphen(lineText[b])) b++
                }
                val part = LyricWord(lineText.substring(a, b), bound(a), bound(b))
                if (part.text.isNotBlank()) {
                    add(WordCharSpan(word = part, charStart = a, charEnd = b))
                }
                a = b
            }
        }
    }
    if (spans.isEmpty()) return emptyList()
    fun buildGroup(parts: List<WordCharSpan>) = VisualWordGroup(
        charStart = parts.first().charStart,
        charEnd = parts.last().charEnd,
        startMs = parts.minOf { it.word.startMs },
        endMs = parts.maxOf { it.word.endMs },
        parts = parts.toList(),
        isHyphen = isLyricHyphen(lineText[parts.first().charStart]),
        touchesHyphen = lineText.getOrNull(parts.first().charStart - 1)?.let(::isLyricHyphen) == true ||
            lineText.getOrNull(parts.last().charEnd)?.let(::isLyricHyphen) == true,
    )
    val groups = mutableListOf<VisualWordGroup>()
    var cur = mutableListOf(spans.first())
    for (i in 1 until spans.size) {
        val prev = cur.last()
        val next = spans[i]
        val canJoin = prev.charEnd == next.charStart && canJoinSyllables(
            prev = lineText.substring(prev.charStart, prev.charEnd),
            next = lineText.substring(next.charStart, next.charEnd),
            prevEndMs = prev.word.endMs,
            nextStartMs = next.word.startMs,
        )
        if (canJoin) {
            cur.add(next)
        } else {
            groups.add(buildGroup(cur))
            cur = mutableListOf(next)
        }
    }
    groups.add(buildGroup(cur))
    return groups
}

internal fun buildTimingSlicesForRange(
    group: VisualWordGroup,
    sliceStart: Int,
    sliceEnd: Int,
    layout: TextLayoutResult,
    rtl: Boolean,
): List<VisualTimingSlice> {
    val sliceLen = (sliceEnd - sliceStart).coerceAtLeast(1)
    val layoutW = layout.size.width.toFloat()
    val intersecting = group.parts.mapNotNull { part ->
        val a = maxOf(sliceStart, part.charStart)
        val b = minOf(sliceEnd, part.charEnd)
        if (a < b) part to (a until b) else null
    }
    var prevFrac = 0f
    return intersecting.mapIndexed { idx, (part, range) ->
        val partLen = (part.charEnd - part.charStart).coerceAtLeast(1).toFloat()
        val partDur = (part.word.endMs - part.word.startMs).coerceAtLeast(1L)
        val subStart = part.word.startMs + (partDur * ((range.first - part.charStart) / partLen)).toLong()
        val subEnd = (part.word.startMs + (partDur * ((range.last + 1 - part.charStart) / partLen)).toLong())
            .coerceAtLeast(subStart + 1L)
        val endFrac = if (idx == intersecting.lastIndex) {
            1f
        } else {
            val localLast = (range.last - sliceStart).coerceIn(0, sliceLen - 1)
            val computed = if (layoutW > 0f) {
                runCatching {
                    val box = layout.getBoundingBox(localLast)
                    if (rtl) (layoutW - box.left) / layoutW else box.right / layoutW
                }.getOrNull()
            } else {
                null
            }
            (computed ?: ((range.last + 1 - sliceStart).toFloat() / sliceLen)).coerceIn(prevFrac, 1f)
        }
        VisualTimingSlice(
            startMs = subStart,
            endMs = subEnd,
            startFraction = prevFrac,
            endFraction = endFrac,
        ).also { prevFrac = endFrac }
    }
}

internal data class KaraokeMetrics(
    val sungLift: Float,
    val innerRadius: Float,
    val outerRadius: Float,
    val edgeMax: Float,
    val maxScaleCap: Float,
    val minScaleCap: Float,
    val outerGlowColor: Color,
)

/** Shared unclipped dual-layer luminous bloom, monotonic lift, and horizontal sweep drawer. */
internal fun DrawScope.drawKaraokeWord(
    wordLayout: TextLayoutResult,
    group: VisualWordGroup,
    progress: Float,
    now: Long,
    drawTopLeft: Offset,
    pivot: Offset,
    boxWidth: Float,
    boxHeight: Float,
    rtl: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    metrics: KaraokeMetrics,
) {
    val emphasis = group.emphasisAt(now)
    val aspect = (boxWidth / boxHeight.coerceAtLeast(1f)).coerceAtLeast(1f)
    val scale = 1f + if (emphasis > 0f && !group.touchesHyphen) {
        (metrics.maxScaleCap / sqrt(aspect)).coerceIn(metrics.minScaleCap, metrics.maxScaleCap) * emphasis
    } else {
        0f
    }
    val lift = metrics.sungLift * sungRiseAt(progress)
    val litBloom = emphasis * karaokeSmoothStep((progress - 0.08f) / 0.36f)
    val wordW = wordLayout.size.width.toFloat().coerceAtLeast(1f)
    val edge = min(metrics.edgeMax, wordW * 0.34f).coerceAtLeast(1f)
    val sweepX = -edge + (wordW + 2f * edge) * (if (rtl) 1f - progress else progress)

    withTransform({
        translate(top = -lift)
        if (scale > 1.0005f) scale(scale, scale, pivot)
    }) {
        if (litBloom > 0.01f) {
            val outer = Shadow(
                color = metrics.outerGlowColor.copy(alpha = (litBloom * 0.64f).coerceIn(0f, 1f)),
                offset = Offset.Zero,
                blurRadius = metrics.outerRadius * (0.55f + 0.45f * litBloom),
            )
            val inner = Shadow(
                color = Color.White.copy(alpha = (litBloom * 0.95f).coerceIn(0f, 1f)),
                offset = Offset.Zero,
                blurRadius = metrics.innerRadius * (0.50f + 0.50f * litBloom),
            )
            if (progress >= 1f) {
                val c = activeColor.copy(alpha = (0.35f + 0.65f * litBloom).coerceIn(0f, 1f))
                drawText(wordLayout, color = c, topLeft = drawTopLeft, shadow = outer)
                drawText(wordLayout, color = c, topLeft = drawTopLeft, shadow = inner)
            } else {
                val glowFill = activeColor.copy(alpha = (0.45f + 0.55f * litBloom).coerceIn(0f, 1f))
                val brush = Brush.horizontalGradient(
                    colors = if (rtl) listOf(Color.Transparent, glowFill) else listOf(glowFill, Color.Transparent),
                    startX = sweepX - edge,
                    endX = sweepX + edge,
                )
                drawText(wordLayout, brush = brush, topLeft = drawTopLeft, shadow = outer)
                drawText(wordLayout, brush = brush, topLeft = drawTopLeft, shadow = inner)
            }
        }
        if (progress >= 1f) {
            drawText(wordLayout, color = activeColor, topLeft = drawTopLeft)
        } else {
            drawText(
                textLayoutResult = wordLayout,
                brush = Brush.horizontalGradient(
                    colors = if (rtl) listOf(inactiveColor, activeColor) else listOf(activeColor, inactiveColor),
                    startX = sweepX - edge,
                    endX = sweepX + edge,
                ),
                topLeft = drawTopLeft,
            )
        }
    }
}

private data class Fragment(
    val group: VisualWordGroup,
    val slices: List<VisualTimingSlice>,
    val sliceStartMs: Long,
    val sliceEndMs: Long,
    val bounds: Rect,
    val wordLayout: TextLayoutResult,
    val drawTopLeft: Offset,
    val pivot: Offset,
    val rtl: Boolean,
) {
    fun progress(position: Long): Float = evaluatePiecewiseProgress(slices, sliceStartMs, sliceEndMs, position)
}

private fun TextLayoutResult.fragments(
    line: LyricLine,
    style: TextStyle,
    measurer: TextMeasurer,
): List<Fragment> = buildList {
    for (group in groupVisualWords(line.text, line.words)) {
        val first = group.charStart
        val end = group.charEnd
        if (first < 0 || end <= first || end > line.text.length) continue
        for (row in getLineForOffset(first)..getLineForOffset(end - 1)) {
            val a = maxOf(first, getLineStart(row))
            val b = minOf(end, getLineEnd(row, visibleEnd = true))
            if (a >= b) continue
            val sliceText = line.text.substring(a, b)
            if (sliceText.isBlank()) continue
            val sBox = getBoundingBox(a)
            val eBox = getBoundingBox(b - 1)
            val left = minOf(sBox.left, eBox.left)
            val right = maxOf(sBox.right, eBox.right)
            val rect = Rect(left, getLineTop(row), right, getLineBottom(row))
            if (rect.width <= 0f) continue
            val measured = runCatching {
                measurer.measure(sliceText, style, maxLines = 1, softWrap = false)
            }.getOrNull() ?: continue
            val rtl = getBidiRunDirection(a) == ResolvedTextDirection.Rtl
            val slices = buildTimingSlicesForRange(group, a, b, measured, rtl)
            if (slices.isEmpty()) continue
            add(
                Fragment(
                    group = group,
                    slices = slices,
                    sliceStartMs = slices.minOf { it.startMs },
                    sliceEndMs = slices.maxOf { it.endMs },
                    bounds = rect,
                    wordLayout = measured,
                    drawTopLeft = Offset(left, getLineBaseline(row) - measured.firstBaseline),
                    pivot = Offset((left + right) * 0.5f, rect.center.y),
                    rtl = rtl,
                ),
            )
        }
    }
}

@Composable
internal fun KaraokeLyricLineText(
    line: LyricLine,
    positionMs: State<Long>,
    activeColor: Color,
    inactiveColor: Color,
    glowColor: Color,
    style: TextStyle,
    textAlign: TextAlign,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    compactScale: Boolean = false,
) {
    var layout by remember(line.text, style, maxLines, textAlign) { mutableStateOf<TextLayoutResult?>(null) }
    val textMeasurer = rememberTextMeasurer()

    Text(
        text = line.text,
        style = style,
        color = inactiveColor,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = if (maxLines == 1) TextOverflow.Ellipsis else TextOverflow.Clip,
        onTextLayout = { layout = it },
        modifier = modifier.drawWithCache {
            val paragraph = layout
            val runs = paragraph?.fragments(line, style, textMeasurer).orEmpty()
            val completed = Path()
            val started = Path()
            val metrics = KaraokeMetrics(
                sungLift = (if (compactScale) KaraokeCompactSungLiftDp else KaraokeSungLiftDp).toPx(),
                innerRadius = (if (compactScale) 5.dp else 8.dp).toPx(),
                outerRadius = (if (compactScale) 11.dp else 20.dp).toPx(),
                edgeMax = 14.dp.toPx(),
                maxScaleCap = if (compactScale) 0.065f else 0.15f,
                minScaleCap = if (compactScale) 0.04f else 0.072f,
                outerGlowColor = lerp(Color.White, glowColor, 0.20f),
            )
            onDrawWithContent {
                if (paragraph == null || runs.isEmpty()) {
                    drawContent()
                    return@onDrawWithContent
                }
                val now = positionMs.value
                completed.reset()
                started.reset()
                for (run in runs) {
                    val p = run.progress(now)
                    if (p <= 0f) continue
                    started.addRect(run.bounds)
                    if (!run.group.isHyphen && p >= 1f && run.group.emphasisAt(now) == 0f) {
                        completed.addRect(run.bounds)
                    }
                }
                if (started.isEmpty) {
                    drawContent()
                } else {
                    clipPath(started, ClipOp.Difference) { this@onDrawWithContent.drawContent() }
                }
                if (!completed.isEmpty) {
                    withTransform({ translate(top = -metrics.sungLift) }) {
                        clipPath(completed) { drawText(paragraph, color = activeColor) }
                    }
                }
                val clipped = maxLines == 1 && paragraph.isLineEllipsized(0)
                withTransform({
                    if (clipped) {
                        val rtl = paragraph.getParagraphDirection(0) == ResolvedTextDirection.Rtl
                        val left = if (rtl) runs.minOf { it.bounds.left } else -metrics.outerRadius * 2
                        val right = if (rtl) {
                            size.width + metrics.outerRadius * 2
                        } else {
                            runs.maxOf { it.bounds.right }
                        }
                        clipRect(left, -metrics.outerRadius, right, size.height + metrics.outerRadius)
                    }
                }) {
                    for (run in runs) {
                        val p = run.progress(now)
                        if (p <= 0f) continue
                        if (run.group.isHyphen) {
                            drawText(
                                textLayoutResult = run.wordLayout,
                                color = lerp(inactiveColor, activeColor, p),
                                topLeft = run.drawTopLeft,
                            )
                            continue
                        }
                        if (p >= 1f && run.group.emphasisAt(now) == 0f) continue
                        drawKaraokeWord(
                            wordLayout = run.wordLayout,
                            group = run.group,
                            progress = p,
                            now = now,
                            drawTopLeft = run.drawTopLeft,
                            pivot = run.pivot,
                            boxWidth = run.bounds.width,
                            boxHeight = run.bounds.height,
                            rtl = run.rtl,
                            activeColor = activeColor,
                            inactiveColor = inactiveColor,
                            metrics = metrics,
                        )
                    }
                }
            }
        },
    )
}
