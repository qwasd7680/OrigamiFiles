// Adapted from NeriPlayer (cwuom and contributors), GPL-3.0. See docs/lyric-alignment.md.
package com.origami.files.media.alignment

import com.origami.files.data.LyricLine

internal class LyricLineRoles(val sung: List<Int>, val translationOf: Map<Int, Int>)

private enum class LineScript { HAN, KANA, LATIN, OTHER }

private const val SECTION_NAMES =
    "verse|pre-?chorus|post-?chorus|chorus|bridge|intro|outro|hook|refrain|interlude|instrumental|break|solo|" +
        "主歌|副歌|前奏|间奏|間奏|尾奏|サビ|[ABC]メロ"
private val SectionTagRegex = Regex(
    """[\[【](?:$SECTION_NAMES)(?:[\s\d:：].*)?[]】]|[(（](?:$SECTION_NAMES)[\s\d]*[)）]""",
    RegexOption.IGNORE_CASE,
)
private const val MIN_TRANSLATED_LINES = 4
private const val MOSTLY = 0.8
private const val LETTERS_PER_HAN = 2

internal fun assignLineRoles(entries: List<LyricLine>, timed: Boolean): LyricLineRoles {
    val counts = entries.map { ScriptCount(it.text) }
    val scripts = counts.map { c ->
        when {
            c.other * 2 > c.letters -> LineScript.OTHER
            c.kana > 0 -> LineScript.KANA
            c.han * LETTERS_PER_HAN >= c.word -> LineScript.HAN
            else -> LineScript.LATIN
        }
    }
    val lyrics = entries.indices.filter { i ->
        counts[i].letters > 0 &&
            !isLyricCreditOrNoticeLine(entries[i].text) &&
            !SectionTagRegex.matches(entries[i].text.trim())
    }
    val pairs = if (timed) LinkedHashMap<Int, Int>().also { map ->
        lyrics.zipNext { prev, line ->
            if (entries[prev].timeMs == entries[line].timeMs) map[line] = map[prev] ?: prev
        }
    } else emptyMap()
    val changed = pairs.filter { (line, orig) -> scripts[line] != scripts[orig] }
    val paired = if (changed.size * 2 >= pairs.size) pairs else changed
    val mostlyHan = paired.keys.count { scripts[it] == LineScript.HAN } >= paired.size * MOSTLY
    val strays = if (paired.size >= MIN_TRANSLATED_LINES && mostlyHan) {
        val settled = paired.keys + paired.values
        lyrics.zipWithNext()
            .filter { (o, l) ->
                o !in settled &&
                    l !in settled &&
                    scripts[l] == LineScript.HAN &&
                    scripts[o] != LineScript.HAN
            }
            .associate { (o, l) -> l to o }
    } else emptyMap()
    val translations = paired + strays
    return LyricLineRoles(lyrics.filter { it !in translations && counts[it].readable }, translations)
}

private inline fun List<Int>.zipNext(block: (Int, Int) -> Unit) {
    for (i in 0 until size - 1) block(this[i], this[i + 1])
}
