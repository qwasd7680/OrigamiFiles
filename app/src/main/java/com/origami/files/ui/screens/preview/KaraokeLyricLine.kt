package com.origami.files.ui.screens.preview

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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

/** Only the drawing layer and derived line index observe the frame clock. */
@Composable
internal fun rememberSmoothLyricPositionMs(
    basePositionMs: Long,
    isPlaying: Boolean,
    enabled: Boolean,
): State<Long> {
    val running = enabled && isPlaying
    val time = remember(running) { mutableLongStateOf(basePositionMs) }
    LaunchedEffect(basePositionMs, running) {
        val previous = time.longValue
        val correction = if (running && abs(previous - basePositionMs) < 65) previous - basePositionMs else 0L
        time.longValue = basePositionMs + correction
        if (!running) return@LaunchedEffect
        val anchor = System.nanoTime()
        // Bridge the player's 150 ms samples, but never run far ahead during a stall.
        do {
            val elapsed = withFrameNanos { (System.nanoTime() - anchor) / 1_000_000L }
            val drift = (correction * (1f - elapsed / 125f).coerceAtLeast(0f)).toLong()
            time.longValue = basePositionMs + elapsed.coerceAtMost(350L) + drift
        } while (elapsed < 350L)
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

/** Short syllables only sweep & stay lifted. A held note blooms higher and eases back onto the lifted baseline. */
internal fun LyricWord.emphasisAt(positionMs: Long): Float {
    if (durationMs <= 400 || positionMs <= startMs || positionMs >= endMs + 260) return 0f
    val strength = smoothStep((durationMs - 400) / 480f)
    val attack = smoothStep((positionMs - startMs) / min(durationMs * 0.62f, 520f))
    val release = 1f - smoothStep((positionMs - endMs + 80) / 340f)
    return strength * attack * release
}

private data class Fragment(
    val word: LyricWord,
    val bounds: Rect,
    val wordLayout: TextLayoutResult,
    val drawTopLeft: Offset,
    val pivot: Offset,
    val rtl: Boolean,
    val from: Float,
    val until: Float,
) {
    fun progress(position: Long): Float =
        ((word.progressAt(position) - from) / (until - from)).coerceIn(0f, 1f)
}

// Retain exact paragraph wrapping/bidi placement while pre-measuring each single-word visual slice
// once so glowing held words render WITHOUT clipRect (unclipped 360-degree Apple Music bloom).
private fun TextLayoutResult.fragments(
    line: LyricLine,
    style: TextStyle,
    measurer: TextMeasurer,
): List<Fragment> = buildList {
    var cursor = 0
    for (word in line.words) {
        val start = cursor
        cursor += word.text.length
        val first = start + word.text.indexOfFirst { !it.isWhitespace() }
        val end = start + word.text.indexOfLast { !it.isWhitespace() } + 1
        if (first < start || end <= first || end > line.text.length) continue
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
            val drawY = getLineBaseline(row) - measured.firstBaseline
            add(
                Fragment(
                    word = word,
                    bounds = rect,
                    wordLayout = measured,
                    drawTopLeft = Offset(left, drawY),
                    pivot = Offset((left + right) * 0.5f, rect.center.y),
                    rtl = getBidiRunDirection(a) == ResolvedTextDirection.Rtl,
                    from = (a - first).toFloat() / (end - first),
                    until = (b - first).toFloat() / (end - first),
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
            // Already-sung words stay lifted at sungLift; held notes float heldExtraLift higher and
            // settle cleanly back onto sungLift (never dropping down to the unsung resting baseline).
            val sungLift = (if (compactScale) KaraokeCompactSungLiftDp else KaraokeSungLiftDp).toPx()
            val heldExtraLift = if (compactScale) 0.35.dp.toPx() else 0.75.dp.toPx()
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
                    if (progress >= 1f && run.word.emphasisAt(now) == 0f) {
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
                for (run in runs) {
                    val progress = run.progress(now)
                    if (progress <= 0f) continue
                    val emphasis = run.word.emphasisAt(now)
                    if (progress >= 1f && emphasis == 0f) continue

                    val box = run.bounds
                    val wordW = run.wordLayout.size.width.toFloat().coerceAtLeast(1f)
                    val aspect = (box.width / box.height.coerceAtLeast(1f)).coerceAtLeast(1f)
                    // Visible graceful enlargement on both single CJK chars (~1.15x) and English words (~1.08x)
                    val extraScale = if (emphasis > 0f) {
                        (maxScaleCap / sqrt(aspect)).coerceIn(minScaleCap, maxScaleCap) * emphasis
                    } else {
                        0f
                    }
                    val scale = 1f + extraScale
                    // Monotonic rise 0 -> sungLift (stays up once sung!), plus extra float for held words
                    // that eases gently back onto sungLift instead of dropping to 0.
                    val lift = sungLift * sungRiseAt(progress) + heldExtraLift * emphasis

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
        },
    )
}
