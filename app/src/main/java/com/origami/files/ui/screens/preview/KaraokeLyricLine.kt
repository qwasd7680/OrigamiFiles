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

/**
 * Monotonic phase-locked lyric clock that tracks live player playback at display refresh rate.
 *
 * Audio HAL / AudioTrack / Bluetooth timestamps on Android occasionally jump forward or backward
 * by 60–200 ms between polls. During continuous playback this clock gently adjusts its rate
 * (0.0x..2.4x) rather than ever rewinding, completely preventing syllables from flashing backwards
 * or dropping down mid-word. Explicit seeks, scrubbing, and track changes snap immediately.
 */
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
        val rate = when {
            error < 0.0 -> (1.0 + error / BACKWARD_DAMP_MS).coerceIn(0.0, 1.0)
            else -> (1.0 + error / FORWARD_CATCHUP_MS).coerceIn(1.0, MAX_CATCHUP_RATE)
        }
        val next = positionMs + clampedDt * rate
        positionMs = when {
            error >= 0.0 && next > target -> maxOf(positionMs + clampedDt, target)
            else -> maxOf(positionMs, next)
        }
        return positionMs.toLong()
    }

    companion object {
        const val SNAP_THRESHOLD_MS = 650.0
        private const val BACKWARD_DAMP_MS = 260.0
        private const val FORWARD_CATCHUP_MS = 160.0
        private const val MAX_CATCHUP_RATE = 2.4
    }
}

/** Only the drawing layer and derived line index observe the frame clock. */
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
    val latestLiveProvider by rememberUpdatedState(livePositionProvider)

    // Snap immediately on track change or explicit seek (timelineKey change)
    LaunchedEffect(timelineKey) {
        time.longValue = clock.snap(latestBaseMs)
    }

    // Keep position synchronized while paused, scrubbing, or when word timing is inactive
    LaunchedEffect(basePositionMs, running, enabled, snapWhenPaused) {
        if (!running) {
            val shouldSnap = !enabled || snapWhenPaused || abs(clock.currentMs - basePositionMs) > 350L
            if (shouldSnap) {
                time.longValue = clock.snap(basePositionMs)
            }
        }
    }

    // Single uninterrupted vsync PLL loop while actively playing word-timed lyrics
    LaunchedEffect(running, timelineKey) {
        if (!running) return@LaunchedEffect
        var lastFrameNanos = 0L
        while (true) {
            val frameNanos = withFrameNanos { it }
            val dtMs = if (lastFrameNanos == 0L) {
                0.0
            } else {
                (frameNanos - lastFrameNanos) / 1_000_000.0
            }
            lastFrameNanos = frameNanos
            val sampledTarget = latestLiveProvider?.invoke() ?: latestBaseMs
            time.longValue = clock.step(sampledTarget, dtMs)
        }
    }
    return time
}

private fun smoothStep(fraction: Float): Float {
    val t = fraction.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal val KaraokeSungLiftDp = 2.6.dp
internal val KaraokeCompactSungLiftDp = 1.2.dp

/**
 * Monotonic Apple Music / AMLL rise curve (0 -> 1): rises smoothly as a syllable is sung and
 * remains elevated at 1f once completed so already-played lyrics never drop back down.
 */
internal fun sungRiseAt(progress: Float): Float =
    smoothStep((progress * 1.15f).coerceIn(0f, 1f))

/** The transient bloom envelope is independent of the permanent sung lift. */
internal fun wordEmphasisAt(startMs: Long, endMs: Long, positionMs: Long): Float {
    val durationMs = (endMs - startMs).coerceAtLeast(1L)
    if (durationMs <= 400L || positionMs <= startMs || positionMs >= endMs + 260L) return 0f
    val strength = smoothStep((durationMs - 400L) / 480f)
    val attack = smoothStep((positionMs - startMs) / min(durationMs * 0.62f, 520f))
    val release = 1f - smoothStep((positionMs - endMs + 80L) / 340f)
    return strength * attack * release
}

internal fun LyricWord.emphasisAt(positionMs: Long): Float =
    wordEmphasisAt(startMs, endMs, positionMs)

internal data class WordCharSpan(
    val word: LyricWord,
    val charStart: Int,
    val charEnd: Int,
)

/**
 * Groups consecutive syllable-split non-CJK words (e.g. TTML `<span>c</span><span>ry</span>`
 * forming `"cry"`) into one cohesive visual word unit so lift, scale, and bloom never tear a single
 * English/Latin word vertically in half, while preserving exact per-syllable sweep timing across
 * its constituent spans. CJK syllables remain independent so each character animates individually.
 */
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
    for (slice in slices) {
        when {
            positionMs >= slice.endMs -> progress = maxOf(progress, slice.endFraction)
            positionMs <= slice.startMs -> break
            else -> {
                val dur = (slice.endMs - slice.startMs).coerceAtLeast(1L).toFloat()
                val frac = ((positionMs - slice.startMs).toFloat() / dur).coerceIn(0f, 1f)
                val mapped = slice.startFraction + (slice.endFraction - slice.startFraction) * frac
                progress = maxOf(progress, mapped)
            }
        }
    }
    return progress.coerceIn(0f, 1f)
}

private const val MAX_SYLLABLE_JOIN_GAP_MS = 120L

internal fun isLyricHyphen(c: Char): Boolean = c in "-‐‑﹣－"

private fun isJoinableSyllableChar(ch: Char): Boolean {
    if (!ch.isLetterOrDigit()) return false
    return when (Character.UnicodeScript.of(ch.code)) {
        Character.UnicodeScript.HAN,
        Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL,
        Character.UnicodeScript.BOPOMOFO -> false
        else -> true
    }
}

private fun canJoinSyllables(
    prevText: String,
    nextText: String,
    prevEndMs: Long,
    nextStartMs: Long,
): Boolean {
    if (prevText.isEmpty() || nextText.isEmpty()) return false
    if (nextStartMs - prevEndMs > MAX_SYLLABLE_JOIN_GAP_MS) return false
    val prevLast = prevText.last()
    val nextFirst = nextText.first()
    // Do not merge unspaced CamelCase word collisions (e.g. broken YRC "Cry"+"Cry")
    if (prevLast.isLowerCase() && nextFirst.isUpperCase()) return false
    if (isJoinableSyllableChar(prevLast) && isJoinableSyllableChar(nextFirst)) return true
    if (prevLast in "'’" && prevText.any(::isJoinableSyllableChar) && isJoinableSyllableChar(nextFirst)) return true
    if (isJoinableSyllableChar(prevLast) && nextFirst in "'’" && nextText.any(::isJoinableSyllableChar)) return true
    return false
}

internal fun groupVisualWords(lineText: String, words: List<LyricWord>): List<VisualWordGroup> {
    if (words.isEmpty() || lineText.isEmpty()) return emptyList()
    val spans = buildList<WordCharSpan> {
        var cursor = 0
        for (word in words) {
            val start = cursor
            cursor += word.text.length
            val firstIdx = word.text.indexOfFirst { !it.isWhitespace() }
            val lastIdx = word.text.indexOfLast { !it.isWhitespace() }
            if (firstIdx < 0 || lastIdx < firstIdx) continue
            val first = start + firstIdx
            val end = start + lastIdx + 1
            if (end > lineText.length) continue
            // A hyphen can be timed alone or attached to either syllable. Keep the original
            // time interval, splitting only the visual runs so it never inherits a transform.
            if (word.text.none(::isLyricHyphen)) {
                add(WordCharSpan(word, first, end))
                continue
            }
            fun boundary(offset: Int) = word.startMs + word.durationMs * (offset - first) / (end - first)
            var a = first
            while (a < end) {
                var b = a + 1
                if (!isLyricHyphen(lineText[a])) {
                    while (b < end && !isLyricHyphen(lineText[b])) b++
                }
                val part = LyricWord(lineText.substring(a, b), boundary(a), boundary(b))
                if (part.text.isNotBlank()) add(WordCharSpan(part, a, b))
                a = b
            }
        }
    }
    if (spans.isEmpty()) return emptyList()

    val groups = mutableListOf<VisualWordGroup>()
    var currentParts = mutableListOf(spans.first())
    for (i in 1 until spans.size) {
        val prev = currentParts.last()
        val next = spans[i]
        val directlyAdjacent = prev.charEnd == next.charStart
        val join = directlyAdjacent && canJoinSyllables(
            prevText = lineText.substring(prev.charStart, prev.charEnd),
            nextText = lineText.substring(next.charStart, next.charEnd),
            prevEndMs = prev.word.endMs,
            nextStartMs = next.word.startMs,
        )
        if (join) {
            currentParts.add(next)
        } else {
            groups.add(buildVisualWordGroup(lineText, currentParts))
            currentParts = mutableListOf(next)
        }
    }
    groups.add(buildVisualWordGroup(lineText, currentParts))
    return groups
}

private fun buildVisualWordGroup(text: String, parts: List<WordCharSpan>): VisualWordGroup =
    VisualWordGroup(
        charStart = parts.first().charStart,
        charEnd = parts.last().charEnd,
        startMs = parts.minOf { it.word.startMs },
        endMs = parts.maxOf { it.word.endMs },
        parts = parts.toList(),
        isHyphen = isLyricHyphen(text[parts.first().charStart]),
        touchesHyphen = text.getOrNull(parts.first().charStart - 1)?.let(::isLyricHyphen) == true ||
            text.getOrNull(parts.last().charEnd)?.let(::isLyricHyphen) == true,
    )

internal fun buildTimingSlicesForRange(
    group: VisualWordGroup,
    sliceCharStart: Int,
    sliceCharEnd: Int,
    layout: TextLayoutResult,
    rtl: Boolean,
): List<VisualTimingSlice> {
    val sliceLen = (sliceCharEnd - sliceCharStart).coerceAtLeast(1)
    val layoutW = layout.size.width.toFloat()
    val intersecting = mutableListOf<Pair<WordCharSpan, IntRange>>()
    for (part in group.parts) {
        val a = maxOf(sliceCharStart, part.charStart)
        val b = minOf(sliceCharEnd, part.charEnd)
        if (a < b) {
            intersecting.add(part to (a until b))
        }
    }
    if (intersecting.isEmpty()) return emptyList()

    var prevFrac = 0f
    return intersecting.mapIndexed { idx, (part, range) ->
        val partLen = (part.charEnd - part.charStart).coerceAtLeast(1).toFloat()
        val partDur = (part.word.endMs - part.word.startMs).coerceAtLeast(1L)
        val subStartMs = part.word.startMs + (partDur * ((range.first - part.charStart) / partLen)).toLong()
        val subEndMs = (part.word.startMs + (partDur * ((range.last + 1 - part.charStart) / partLen)).toLong())
            .coerceAtLeast(subStartMs + 1L)

        val endFrac = if (idx == intersecting.lastIndex) {
            1f
        } else {
            val localLastChar = (range.last - sliceCharStart).coerceIn(0, sliceLen - 1)
            val computed = if (layoutW > 0f) {
                runCatching {
                    val box = layout.getBoundingBox(localLastChar)
                    if (rtl) (layoutW - box.left) / layoutW else box.right / layoutW
                }.getOrNull()
            } else null
            (computed ?: ((range.last + 1 - sliceCharStart).toFloat() / sliceLen.toFloat()))
                .coerceIn(prevFrac, 1f)
        }
        val slice = VisualTimingSlice(
            startMs = subStartMs,
            endMs = subEndMs,
            startFraction = prevFrac,
            endFraction = endFrac,
        )
        prevFrac = endFrac
        slice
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
    fun progress(position: Long): Float =
        evaluatePiecewiseProgress(slices, sliceStartMs, sliceEndMs, position)
}

// Retain exact paragraph wrapping/bidi placement while pre-measuring each visual word once so
// glowing held words render WITHOUT clipRect (unclipped 360-degree Apple Music bloom) and split
// Latin syllables (e.g. `c` + `ry` -> `cry`) lift, scale, and glow seamlessly as one word.
private fun TextLayoutResult.fragments(
    line: LyricLine,
    style: TextStyle,
    measurer: TextMeasurer,
): List<Fragment> = buildList {
    val groups = groupVisualWords(line.text, line.words)
    for (group in groups) {
        val first = group.charStart
        val end = group.charEnd
        if (first < 0 || end <= first || end > line.text.length) continue
        val firstLine = getLineForOffset(first)
        val lastLine = getLineForOffset(end - 1)
        for (row in firstLine..lastLine) {
            val a = maxOf(first, getLineStart(row))
            val b = minOf(end, getLineEnd(row, visibleEnd = true))
            if (a >= b) continue
            val sliceText = line.text.substring(a, b)
            if (sliceText.isBlank()) continue
            val startBox = getBoundingBox(a)
            val endBox = getBoundingBox(b - 1)
            val left = minOf(startBox.left, endBox.left)
            val right = maxOf(startBox.right, endBox.right)
            val rect = Rect(left, getLineTop(row), right, getLineBottom(row))
            if (rect.width <= 0f) continue
            val measured = runCatching {
                measurer.measure(sliceText, style = style, maxLines = 1, softWrap = false)
            }.getOrNull() ?: continue
            val rtl = getBidiRunDirection(a) == ResolvedTextDirection.Rtl
            val slices = buildTimingSlicesForRange(group, a, b, measured, rtl)
            if (slices.isEmpty()) continue
            val drawY = getLineBaseline(row) - measured.firstBaseline
            add(
                Fragment(
                    group = group,
                    slices = slices,
                    sliceStartMs = slices.minOf { it.startMs },
                    sliceEndMs = slices.maxOf { it.endMs },
                    bounds = rect,
                    wordLayout = measured,
                    drawTopLeft = Offset(left, drawY),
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
            // Pure radiant white inner core + gently tinted wide outer halo (Apple Music / AMLL style)
            val innerGlowColor = Color.White
            val outerGlowColor = lerp(Color.White, glowColor, 0.20f)
            val sungLift = (if (compactScale) KaraokeCompactSungLiftDp else KaraokeSungLiftDp).toPx()
            val innerRadius = if (compactScale) 5.dp.toPx() else 8.dp.toPx()
            val outerRadius = if (compactScale) 11.dp.toPx() else 20.dp.toPx()
            val maxScaleCap = if (compactScale) 0.065f else 0.15f
            val minScaleCap = if (compactScale) 0.04f else 0.072f
            val edgeMax = 14.dp.toPx()

            onDrawWithContent {
                if (paragraph == null || runs.isEmpty()) {
                    drawContent()
                    return@onDrawWithContent
                }
                val now = positionMs.value
                completed.reset()
                started.reset()
                for (run in runs) {
                    val progress = run.progress(now)
                    if (progress <= 0f) continue
                    started.addRect(run.bounds)
                    if (!run.group.isHyphen && progress >= 1f && run.group.emphasisAt(now) == 0f) {
                        completed.addRect(run.bounds)
                    }
                }

                // Cut all started (active + completed) words out of the lower unsung base pass so
                // lifted white glyphs never leave dim ghosts below them.
                if (started.isEmpty) {
                    drawContent()
                } else {
                    clipPath(started, ClipOp.Difference) { this@onDrawWithContent.drawContent() }
                }
                // Crisp solid white for already-completed words — stays elevated at -sungLift!
                if (!completed.isEmpty) {
                    withTransform({ translate(top = -sungLift) }) {
                        clipPath(completed) { drawText(paragraph, color = activeColor) }
                    }
                }

                // Draw sweeping & held-note glowing words using isolated single-word layouts (ZERO clipRect!).
                // On the compact single line the ellipsis must stay outside the animated glyphs.
                val clipped = maxLines == 1 && paragraph.isLineEllipsized(0)
                withTransform({
                    if (clipped) {
                        val rtl = paragraph.getParagraphDirection(0) == ResolvedTextDirection.Rtl
                        val left = if (rtl) runs.minOf { it.bounds.left } else -outerRadius * 2
                        val right = if (rtl) size.width + outerRadius * 2 else runs.maxOf { it.bounds.right }
                        clipRect(left, -outerRadius, right, size.height + outerRadius)
                    }
                }) {
                    for (run in runs) {
                        val progress = run.progress(now)
                        if (progress <= 0f) continue
                        if (run.group.isHyphen) {
                            drawText(run.wordLayout, color = lerp(inactiveColor, activeColor, progress), topLeft = run.drawTopLeft)
                            continue
                        }
                        val emphasis = run.group.emphasisAt(now)
                        if (progress >= 1f && emphasis == 0f) continue

                        val box = run.bounds
                        val wordW = run.wordLayout.size.width.toFloat().coerceAtLeast(1f)
                        val aspect = (box.width / box.height.coerceAtLeast(1f)).coerceAtLeast(1f)
                        // Visible graceful enlargement on both single CJK chars (~1.15x) and English words (~1.08x)
                        val extraScale = if (emphasis > 0f && !run.group.touchesHyphen) {
                            (maxScaleCap / sqrt(aspect)).coerceIn(minScaleCap, maxScaleCap) * emphasis
                        } else {
                            0f
                        }
                        val scale = 1f + extraScale
                        val lift = sungLift * sungRiseAt(progress)

                        // Only bloom once white light is filling the word — never cast glow behind dim un-sung letters!
                        val litBloom = emphasis * smoothStep((progress - 0.08f) / 0.36f)
                        val edge = min(edgeMax, wordW * 0.34f).coerceAtLeast(1f)
                        val t = if (run.rtl) 1f - progress else progress
                        val sweepX = -edge + (wordW + 2f * edge) * t

                        withTransform({
                            translate(top = -lift)
                            if (scale > 1.0005f) {
                                scale(scale, scale, run.pivot)
                            }
                        }) {
                            // Layer 1 & 2: Unclipped dual-layer luminous bloom (outer dreamy halo + inner crisp radiance)
                            if (litBloom > 0.01f) {
                                val outerShadow = Shadow(
                                    color = outerGlowColor.copy(alpha = (litBloom * 0.64f).coerceIn(0f, 1f)),
                                    offset = Offset.Zero,
                                    blurRadius = outerRadius * (0.55f + 0.45f * litBloom),
                                )
                                val innerShadow = Shadow(
                                    color = innerGlowColor.copy(alpha = (litBloom * 0.95f).coerceIn(0f, 1f)),
                                    offset = Offset.Zero,
                                    blurRadius = innerRadius * (0.50f + 0.50f * litBloom),
                                )
                                if (progress >= 1f) {
                                    val bloomAlpha = (0.35f + 0.65f * litBloom).coerceIn(0f, 1f)
                                    drawText(
                                        textLayoutResult = run.wordLayout,
                                        color = activeColor.copy(alpha = bloomAlpha),
                                        topLeft = run.drawTopLeft,
                                        shadow = outerShadow,
                                    )
                                    drawText(
                                        textLayoutResult = run.wordLayout,
                                        color = activeColor.copy(alpha = bloomAlpha),
                                        topLeft = run.drawTopLeft,
                                        shadow = innerShadow,
                                    )
                                } else {
                                    // While sweeping mid-word, bloom strictly tracks the already-lit prefix so
                                    // un-sung letters remain crisp translucent grey with zero premature haze.
                                    val glowFill = activeColor.copy(alpha = (0.45f + 0.55f * litBloom).coerceIn(0f, 1f))
                                    val glowBrush = Brush.horizontalGradient(
                                        colors = if (run.rtl) listOf(Color.Transparent, glowFill) else listOf(glowFill, Color.Transparent),
                                        startX = sweepX - edge,
                                        endX = sweepX + edge,
                                    )
                                    drawText(
                                        textLayoutResult = run.wordLayout,
                                        brush = glowBrush,
                                        topLeft = run.drawTopLeft,
                                        shadow = outerShadow,
                                    )
                                    drawText(
                                        textLayoutResult = run.wordLayout,
                                        brush = glowBrush,
                                        topLeft = run.drawTopLeft,
                                        shadow = innerShadow,
                                    )
                                }
                            }

                            // Layer 3: Razor-sharp foreground text (solid white or smooth local horizontal sweep)
                            if (progress >= 1f) {
                                drawText(
                                    textLayoutResult = run.wordLayout,
                                    color = activeColor,
                                    topLeft = run.drawTopLeft,
                                )
                            } else {
                                val sweep = Brush.horizontalGradient(
                                    colors = if (run.rtl) listOf(inactiveColor, activeColor) else listOf(activeColor, inactiveColor),
                                    startX = sweepX - edge,
                                    endX = sweepX + edge,
                                )
                                drawText(
                                    textLayoutResult = run.wordLayout,
                                    brush = sweep,
                                    topLeft = run.drawTopLeft,
                                )
                            }
                        }
                    }
                }
            }
        },
    )
}
