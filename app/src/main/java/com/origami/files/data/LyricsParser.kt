package com.origami.files.data

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import kotlin.math.abs

data class LyricWord(val text: String, val startMs: Long, val endMs: Long) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(1L)
    fun progressAt(positionMs: Long): Float = when {
        positionMs <= startMs -> 0f
        positionMs >= endMs -> 1f
        else -> ((positionMs - startMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }
}

enum class LyricAlignment { START, END }

data class LyricLine(
    val timeMs: Long?,
    val text: String,
    val translation: String? = null,
    val endTimeMs: Long? = null,
    val words: List<LyricWord> = emptyList(),
    val alignment: LyricAlignment = LyricAlignment.START,
    val romanization: String? = null,
    val translations: Map<String, String> = emptyMap(),
) {
    val hasWordTiming: Boolean get() = words.isNotEmpty()

    fun isSingingAt(positionMs: Long, bloomTailMs: Long = 260L): Boolean {
        if (words.isEmpty()) return false
        val start = words.minOf { it.startMs }
        val end = maxOf(endTimeMs ?: 0L, words.maxOf { it.endMs })
        return positionMs in start until (end + bloomTailMs)
    }
}

data class ParsedLyrics(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val sourceLabel: String = "",
) {
    val hasWordTiming = lines.any { it.hasWordTiming }
    val isDuet = lines.any { it.alignment == LyricAlignment.END }
    val translationLanguages = lines.flatMap { it.translations.keys }.distinct()

    fun withTranslation(preference: String, locale: Locale): ParsedLyrics {
        if (preference == "off") return copy(lines = lines.map { it.copy(translation = null) })
        if (translationLanguages.isEmpty()) return this
        val script = locale.script.ifEmpty {
            if (locale.language == "zh") when (locale.country) {
                "TW", "HK", "MO" -> "Hant"
                "CN", "SG" -> "Hans"
                else -> ""
            } else ""
        }
        val selected = if (preference in translationLanguages) preference else
            translationLanguages.firstOrNull { it == locale.toLanguageTag() }
                ?: translationLanguages.firstOrNull {
                    val l = Locale.forLanguageTag(it)
                    l.language == locale.language && l.script.isNotEmpty() && l.script == script
                }
                ?: translationLanguages.firstOrNull { Locale.forLanguageTag(it).language == locale.language }
                ?: translationLanguages.first()
        return copy(lines = lines.map { it.copy(translation = it.translations[selected]) })
    }

    fun activeIndexAt(positionMs: Long): Int {
        if (!isSynced || lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.lastIndex
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if ((lines[mid].timeMs ?: Long.MAX_VALUE) <= positionMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }
}

object LyricsParser {
    private val TIME_TAG_REGEX = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val OFFSET_TAG_REGEX = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val META_TAG_REGEX = Regex("""^\[(ti|ar|al|by|au|re|ve|length|tool|offset):.*]$""", RegexOption.IGNORE_CASE)
    private val ENHANCED_WORD_TAG_REGEX = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")
    private val YRC_LINE_REGEX = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val YRC_WORD_REGEX = Regex("""\((\d+),(\d+),\d+\)(.*?)(?=\(\d+,\d+,\d+\)|$)""")
    private val TTML_ROOT = Regex("""<(?:[\w-]+:)?(?:tt|p)\b""", RegexOption.IGNORE_CASE)
    private const val TRANSLATION_MERGE_WINDOW_MS = 20L
    private const val DEFAULT_LAST_WORD_DURATION_MS = 600L

    fun decodeLyricsBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        }.getOrNull()?.let { return it }
        return runCatching { String(bytes, Charset.forName("GB18030")) }.getOrNull() ?: String(bytes, Charsets.UTF_8)
    }

    fun parse(rawText: String, sourceLabel: String = ""): ParsedLyrics {
        val cleaned = rawText.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (cleaned.isEmpty()) return ParsedLyrics(emptyList(), false, sourceLabel)
        if (cleaned.startsWith('<') && TTML_ROOT.containsMatchIn(cleaned)) return TtmlLyrics.parse(cleaned, sourceLabel)

        val rawLines = cleaned.split('\n')
        val hasYrc = rawLines.any {
            val m = YRC_LINE_REGEX.matchEntire(it.trim())
            m != null && YRC_WORD_REGEX.containsMatchIn(m.groupValues[3])
        }
        if (hasYrc) {
            val yrc = parseYrc(rawLines, sourceLabel)
            if (yrc.lines.isNotEmpty()) return yrc
        }

        val offsetMs = rawLines.firstNotNullOfOrNull {
            OFFSET_TAG_REGEX.find(it.trim())?.groupValues?.get(1)?.toLongOrNull()
        } ?: 0L
        val timedEntries = mutableListOf<LyricLine>()
        for (raw in rawLines) {
            val trimmed = raw.trim().ifEmpty { continue }
            val matches = TIME_TAG_REGEX.findAll(trimmed).toList().ifEmpty { continue }
            val body = TIME_TAG_REGEX.replace(trimmed, "")
            val stripped = ENHANCED_WORD_TAG_REGEX.replace(body, "").trim().ifEmpty { continue }
            for (m in matches) {
                val ts = parseMinSecMs(m.groupValues[1], m.groupValues[2], m.groupValues[3], offsetMs) ?: continue
                val words = if (matches.size == 1) parseEnhancedWords(body, ts, offsetMs) else emptyList()
                val text = if (words.isNotEmpty()) {
                    words.joinToString("") { it.text }.trim().ifEmpty { stripped }
                } else {
                    stripped
                }
                timedEntries.add(LyricLine(ts, text, endTimeMs = words.maxOfOrNull { it.endMs }, words = words))
            }
        }

        if (timedEntries.isNotEmpty()) {
            val merged = mutableListOf<LyricLine>()
            for (entry in timedEntries.sortedBy { it.timeMs ?: 0L }) {
                val ts = entry.timeMs ?: 0L
                val prev = merged.lastOrNull()
                val isTranslation = prev?.timeMs != null &&
                    abs(ts - prev.timeMs) <= TRANSLATION_MERGE_WINDOW_MS &&
                    prev.translation == null &&
                    prev.text != entry.text
                if (isTranslation) {
                    merged[merged.lastIndex] = if (prev.words.isEmpty() && entry.words.isNotEmpty()) {
                        entry.copy(translation = prev.text)
                    } else {
                        prev.copy(translation = entry.text)
                    }
                } else {
                    merged.add(entry)
                }
            }
            val normalized = merged.mapIndexed { idx, line ->
                if (!line.hasWordTiming) return@mapIndexed line
                val firstStart = line.words.minOf { it.startMs }
                val nextStart = merged.getOrNull(idx + 1)?.let { n ->
                    n.words.minOfOrNull { it.startMs } ?: n.timeMs
                }
                val last = line.words.last()
                val fixedEnd = if (nextStart != null && nextStart > last.startMs && last.endMs > nextStart) {
                    nextStart
                } else {
                    last.endMs
                }
                val updated = if (fixedEnd == last.endMs) line.words else line.words.dropLast(1) + last.copy(endMs = fixedEnd)
                if (firstStart == line.timeMs && fixedEnd == last.endMs) {
                    line
                } else {
                    line.copy(timeMs = firstStart, endTimeMs = fixedEnd, words = updated)
                }
            }.sortedBy { it.timeMs ?: 0L }
            return ParsedLyrics(normalized, true, sourceLabel)
        }

        return ParsedLyrics(
            lines = rawLines
                .map { it.trim() }
                .filter { it.isNotEmpty() && !META_TAG_REGEX.matches(it) }
                .map { LyricLine(null, it) },
            isSynced = false,
            sourceLabel = sourceLabel,
        )
    }

    private fun parseYrc(rawLines: List<String>, sourceLabel: String): ParsedLyrics {
        val lines = mutableListOf<LyricLine>()
        for (raw in rawLines) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith('{')) continue
            val m = YRC_LINE_REGEX.matchEntire(trimmed) ?: continue
            val lineStart = m.groupValues[1].toLongOrNull() ?: continue
            val lineDur = m.groupValues[2].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val words = YRC_WORD_REGEX.findAll(m.groupValues[3]).mapNotNull { wm ->
                val ws = wm.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                val wd = wm.groupValues[2].toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                wm.groupValues[3].takeIf { it.isNotEmpty() }?.let { LyricWord(it, ws, ws + wd) }
            }.toMutableList()
            if (words.isNotEmpty()) {
                words[0] = words.first().copy(text = words.first().text.trimStart())
                words[words.lastIndex] = words.last().copy(text = words.last().text.trimEnd())
                words.removeAll { it.text.isEmpty() }
            }
            val fullText = words.joinToString("") { it.text }.trim().ifEmpty { continue }
            lines.add(LyricLine(
                timeMs = words.minOfOrNull { it.startMs } ?: lineStart,
                text = fullText,
                endTimeMs = words.maxOfOrNull { it.endMs } ?: if (lineDur > 0L) lineStart + lineDur else null,
                words = words,
            ))
        }
        return ParsedLyrics(lines.sortedBy { it.timeMs ?: 0L }, lines.isNotEmpty(), sourceLabel)
    }

    private fun parseEnhancedWords(body: String, lineStartMs: Long, offsetMs: Long): List<LyricWord> {
        val tags = ENHANCED_WORD_TAG_REGEX.findAll(body).toList().ifEmpty { return emptyList() }
        val segs = mutableListOf<Pair<Long, String>>()
        if (tags.first().range.first > 0) {
            body.substring(0, tags.first().range.first)
                .takeIf { it.isNotEmpty() }
                ?.let { segs.add(lineStartMs to it) }
        }
        for (i in tags.indices) {
            val tag = tags[i]
            val ts = parseMinSecMs(tag.groupValues[1], tag.groupValues[2], tag.groupValues[3], offsetMs) ?: continue
            val end = if (i + 1 < tags.size) tags[i + 1].range.first else body.length
            segs.add(ts to body.substring(tag.range.last + 1, end))
        }
        val words = segs.mapIndexedNotNull { i, (start, txt) ->
            if (txt.isEmpty()) {
                null
            } else {
                val end = segs.getOrNull(i + 1)?.first?.takeIf { it > start }
                    ?: (start + DEFAULT_LAST_WORD_DURATION_MS)
                LyricWord(txt, start, end)
            }
        }.toMutableList()
        if (words.isNotEmpty()) {
            words[0] = words.first().copy(text = words.first().text.trimStart())
            words[words.lastIndex] = words.last().copy(text = words.last().text.trimEnd())
        }
        return words.filter { it.text.isNotEmpty() }
    }

    internal fun parseTtmlTimeMs(raw: String?): Long? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (s.endsWith("ms", true)) return s.dropLast(2).toDoubleOrNull()?.toLong()?.coerceAtLeast(0L)
        if (s.endsWith("s", true)) {
            return s.dropLast(1).toDoubleOrNull()?.let { (it * 1000.0).toLong() }?.coerceAtLeast(0L)
        }
        val p = s.split(':')
        return when (p.size) {
            3 -> {
                val hours = p[0].toLongOrNull() ?: return null
                val mins = p[1].toLongOrNull() ?: return null
                val secs = p[2].toDoubleOrNull() ?: return null
                (hours * 3600L * 1000L + mins * 60_000L + (secs * 1000.0).toLong()).coerceAtLeast(0L)
            }
            2 -> {
                val mins = p[0].toLongOrNull() ?: return null
                val secs = p[1].toDoubleOrNull() ?: return null
                (mins * 60_000L + (secs * 1000.0).toLong()).coerceAtLeast(0L)
            }
            1 -> p[0].toDoubleOrNull()?.let { (it * 1000.0).toLong() }?.coerceAtLeast(0L)
            else -> null
        }
    }

    private fun parseMinSecMs(minStr: String, secStr: String, fracStr: String, offsetMs: Long): Long? {
        val min = minStr.toLongOrNull() ?: return null
        val sec = secStr.toLongOrNull() ?: return null
        val ms = when (fracStr.length) {
            0 -> 0L
            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
            else -> fracStr.take(3).toLongOrNull() ?: 0L
        }
        return (min * 60_000L + sec * 1_000L + ms - offsetMs).coerceAtLeast(0L)
    }
}
