// Adapted from NeriPlayer (cwuom and contributors), GPL-3.0. See docs/lyric-alignment.md.
package com.origami.files.media.alignment

import com.origami.files.data.LyricLine
import com.origami.files.data.LyricWord
import com.origami.files.data.ParsedLyrics
import kotlin.math.abs

/** 一行里每个字唱的时间，按音频的时间轴，单位毫秒；[unitEnds] 是各个字在原文里的终点 */
class AlignedLyricLine(
    val entryIndex: Int,
    val unitEnds: IntArray,
    val startMs: IntArray,
    val endMs: IntArray,
    /** 准到可以逐字显示 */
    val trusted: Boolean
)

class LyricAlignment(
    val lines: List<AlignedLyricLine>,
    /** 歌词自带的时间加上它才是唱的时间；没有自带时间或看不出规律时为空 */
    val offsetMs: Int?,
    /** 歌词原本有没有行时间 */
    val timed: Boolean
) {
    val trustedLines: Int get() = lines.count { it.trusted }

    /** 歌词是不是这首歌的，对齐时已经判断过；这里只排除零星几行碰巧对上的情况 */
    val usable: Boolean get() = trustedLines > 0 && trustedLines >= lines.size * MIN_TRUSTED_SHARE

    /** 知道什么时候唱的行。没有时间戳的歌词里，不够准到逐字显示的行，对齐的位置也比平均分布准得多 */
    internal val placedLines: Map<Int, AlignedLyricLine>
        get() = lines.filter { it.trusted || (!timed && it.startMs.first() >= 0) }.associateBy { it.entryIndex }

    private companion object {
        const val MIN_TRUSTED_SHARE = 0.1f
    }
}

private val AlignedLyricLine.onset: Long get() = startMs.first().toLong()
private val AlignedLyricLine.release: Long get() = endMs.last().toLong()

/**
 * 没对上的行按歌词自带的时间，加上整体偏移
 *
 * 只有行时间时，单独一行可能写错，附近几行都和整体偏移差得远，才说明这里是另一段
 */
private fun shiftOnsets(entries: List<LyricLine>, placed: Map<Int, AlignedLyricLine>, offsetMs: Int?): List<Long> {
    val known = placed.mapValues { (index, line) -> line.onset - requireNotNull(entries[index].timeMs) }
    val sortedKeys = known.keys.sorted().toIntArray()
    return entries.mapIndexed { index, entry ->
        placed[index]?.onset ?: (requireNotNull(entry.timeMs) + lineShift(sortedKeys, known, index, offsetMs))
    }
}

private fun lineShift(sortedKeys: IntArray, known: Map<Int, Long>, index: Int, offsetMs: Int?): Long {
    val song = (offsetMs ?: return 0L).toLong()
    if (sortedKeys.size < PASSAGE_LINES) return song
    val ins = sortedKeys.binarySearch(index).let { if (it >= 0) it else -it - 1 }
    var lo = (ins - 1).coerceAtLeast(0)
    var hi = ins.coerceAtMost(sortedKeys.lastIndex)
    val picked = LongArray(PASSAGE_LINES)
    var count = 0
    while (count < PASSAGE_LINES && (lo >= 0 || hi < sortedKeys.size)) {
        val pickLo = when {
            lo < 0 -> false
            hi >= sortedKeys.size -> true
            lo == hi -> true
            abs(sortedKeys[lo] - index) <= abs(sortedKeys[hi] - index) -> true
            else -> false
        }
        val key = if (pickLo) {
            sortedKeys[lo].also {
                if (lo == hi) hi++
                lo--
            }
        } else {
            sortedKeys[hi++]
        }
        picked[count++] = known.getValue(key)
    }
    if (count < PASSAGE_LINES) return song
    picked.sort()
    return picked[PASSAGE_LINES / 2].takeIf { abs(it - song) >= MIN_PASSAGE_GAP_MS } ?: song
}

private const val PASSAGE_LINES = 3

/** 和原生层判断音频剪过一段的门槛相同 */
private const val MIN_PASSAGE_GAP_MS = 2_000L

/** 没有时间戳、又没对上的行（作者、段落名之类），在前后两个对上的行之间均匀分布 */
private fun estimateOnsets(entries: List<LyricLine>, placed: Map<Int, AlignedLyricLine>): List<Long> {
    val onsets = LongArray(entries.size)
    val songEnd = entries.lastOrNull()?.endTimeMs ?: 0L
    var index = 0
    var from = 0L
    while (index < entries.size) {
        val known = placed[index]
        if (known != null) {
            onsets[index++] = known.onset
            from = known.release
            continue
        }
        val end = (index until entries.size).firstOrNull { it in placed } ?: entries.size
        val to = maxOf(from, placed[end]?.onset ?: songEnd)
        for (line in index until end) onsets[line] = from + (to - from) * (line - index) / (end - index)
        index = end
    }
    return onsets.asList()
}

/** 没对上的行夹在前后两个对上的行之间 */
private fun inOrder(onsets: List<Long>, placed: Map<Int, AlignedLyricLine>): List<Long> {
    val latest = LongArray(onsets.size)
    var nextKnown = Long.MAX_VALUE
    for (index in onsets.indices.reversed()) {
        nextKnown = placed[index]?.onset ?: nextKnown
        latest[index] = minOf(onsets[index], nextKnown)
    }
    var earliest = 0L
    return latest.mapIndexed { index, onset -> (placed[index]?.onset ?: maxOf(onset, earliest)).also { earliest = it } }
}

/** Only fill missing timing. The original lyrics remain available for instant restore. */
internal fun ParsedLyrics.withAlignment(result: LyricAlignment): ParsedLyrics? {
    if (hasWordTiming || !result.usable) return null
    val placed = result.placedLines
    val expected = if (result.timed) shiftOnsets(lines, placed, result.offsetMs) else estimateOnsets(lines, placed)
    val starts = inOrder(expected, placed)
    val translations = assignLineRoles(lines, result.timed).translationOf
    val retimed = lines.mapIndexed { index, line ->
        val start = starts[translations[index] ?: index]
        val match = placed[index]?.takeIf { it.trusted }
        var from = 0
        val words = match?.unitEnds?.mapIndexed { unit, end ->
            val onset = match.startMs[unit].toLong().coerceAtLeast(0L)
            val release = match.endMs[unit].toLong().coerceAtLeast(onset + 1)
            LyricWord(line.text.substring(from, end), onset, release).also { from = end }
        }.orEmpty()
        line.copy(timeMs = start, endTimeMs = words.lastOrNull()?.endMs, words = words)
    }
    return copy(lines = retimed.sortedBy { it.timeMs }, isSynced = true)
}
