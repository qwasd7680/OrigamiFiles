package com.origami.files.data

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import kotlin.math.abs

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(1L)

    fun progressAt(positionMs: Long): Float = when {
        positionMs <= startMs -> 0f
        positionMs >= endMs -> 1f
        else -> ((positionMs - startMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }
}

enum class LyricAlignment {
    START,
    END,
}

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

    /**
     * Whether this word-timed line is actively singing (including its brief held-note bloom tail),
     * enabling Apple Music-style concurrent highlighting when duet lines overlap in time.
     */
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
        val selected = when {
            preference == "off" -> null
            preference in translationLanguages -> preference
            else -> translationLanguages.firstOrNull { it == locale.toLanguageTag() }
                ?: translationLanguages.firstOrNull {
                    val language = Locale.forLanguageTag(it)
                    language.language == locale.language && language.script.isNotEmpty() &&
                        language.script == script
                }
                ?: translationLanguages.firstOrNull { Locale.forLanguageTag(it).language == locale.language }
                ?: translationLanguages.first()
        }
        return copy(lines = lines.map { line ->
            // A missing translation stays blank rather than switching languages mid-song.
            line.copy(translation = selected?.let { line.translations[it] })
        })
    }

    fun activeIndexAt(positionMs: Long): Int {
        if (!isSynced || lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.lastIndex
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val t = lines[mid].timeMs ?: Long.MAX_VALUE
            if (t <= positionMs) {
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
    private val TRANSLATION_MERGE_WINDOW_MS = 20L
    private const val DEFAULT_LAST_WORD_DURATION_MS = 600L

    fun decodeLyricsBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        // Check BOM first
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        // Try strict UTF-8
        val utf8 = runCatching {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        if (utf8 != null) return utf8

        // Fallback to GB18030 / GBK for Chinese LRC files
        val gb = runCatching {
            String(bytes, Charset.forName("GB18030"))
        }.getOrNull()
        return gb ?: String(bytes, Charsets.UTF_8)
    }

    fun parse(rawText: String, sourceLabel: String = ""): ParsedLyrics {
        val cleaned = rawText.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (cleaned.isEmpty()) {
            return ParsedLyrics(emptyList(), isSynced = false, sourceLabel = sourceLabel)
        }

        // 1. AMLL / Apple Music TTML word-by-word XML
        if (cleaned.startsWith('<') && TTML_ROOT.containsMatchIn(cleaned)) {
            return TtmlLyrics.parse(cleaned, sourceLabel)
        }

        // 2. NetEase YRC word-by-word karaoke format
        val rawLines = cleaned.split('\n')
        if (rawLines.any { isYrcLine(it.trim()) }) {
            val yrc = parseYrc(rawLines, sourceLabel)
            if (yrc.lines.isNotEmpty()) return yrc
        }

        // 3. Standard LRC & Enhanced LRC (<mm:ss.xx>word)
        var offsetMs = 0L
        for (line in rawLines) {
            val m = OFFSET_TAG_REGEX.find(line.trim())
            if (m != null) {
                offsetMs = m.groupValues[1].toLongOrNull() ?: 0L
                break
            }
        }

        val timedEntries = mutableListOf<LyricLine>()
        for (raw in rawLines) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val matches = TIME_TAG_REGEX.findAll(trimmed).toList()
            if (matches.isEmpty()) continue
            val bodyWithoutLineTags = TIME_TAG_REGEX.replace(trimmed, "")
            val strippedContent = ENHANCED_WORD_TAG_REGEX.replace(bodyWithoutLineTags, "").trim()
            if (strippedContent.isEmpty()) continue
            for (m in matches) {
                val ts = parseMinuteSecondMillis(m.groupValues[1], m.groupValues[2], m.groupValues[3], offsetMs)
                    ?: continue
                val lineWords = if (matches.size == 1) {
                    parseEnhancedWords(bodyWithoutLineTags, lineStartMs = ts, offsetMs = offsetMs)
                } else {
                    emptyList()
                }
                val content = if (lineWords.isNotEmpty()) {
                    lineWords.joinToString("") { it.text }.trim().ifEmpty { strippedContent }
                } else {
                    strippedContent
                }
                val endMs = lineWords.maxOfOrNull { it.endMs }
                timedEntries.add(
                    LyricLine(
                        timeMs = ts,
                        text = content,
                        endTimeMs = endMs,
                        words = lineWords,
                    ),
                )
            }
        }

        if (timedEntries.isNotEmpty()) {
            val sorted = timedEntries.sortedBy { it.timeMs ?: 0L }
            val merged = mutableListOf<LyricLine>()
            for (entry in sorted) {
                val ts = entry.timeMs ?: 0L
                val prev = merged.lastOrNull()
                if (prev != null &&
                    prev.timeMs != null &&
                    abs(ts - prev.timeMs) <= TRANSLATION_MERGE_WINDOW_MS &&
                    prev.translation == null &&
                    prev.text != entry.text
                ) {
                    merged[merged.lastIndex] = if (prev.words.isEmpty() && entry.words.isNotEmpty()) {
                        entry.copy(translation = prev.text)
                    } else {
                        prev.copy(translation = entry.text)
                    }
                } else {
                    merged.add(entry)
                }
            }
            // Align ELRC line starts to actual first-word timing (after translation pairing at line tag ts)
            // and clamp the last word's endMs against the next line start if reasonable.
            val normalized = merged.mapIndexed { idx, line ->
                if (!line.hasWordTiming) return@mapIndexed line
                val firstWordStart = line.words.minOf { it.startMs }
                val nextStart = merged.getOrNull(idx + 1)?.let { next ->
                    next.words.minOfOrNull { it.startMs } ?: next.timeMs
                }
                val last = line.words.last()
                val fixedEnd = if (nextStart != null && nextStart > last.startMs && last.endMs > nextStart) {
                    nextStart
                } else {
                    last.endMs
                }
                val updatedWords = if (fixedEnd == last.endMs) line.words else line.words.dropLast(1) + last.copy(endMs = fixedEnd)
                if (firstWordStart == line.timeMs && fixedEnd == last.endMs) line
                else line.copy(
                    timeMs = firstWordStart,
                    endTimeMs = fixedEnd,
                    words = updatedWords,
                )
            }.sortedBy { it.timeMs ?: 0L }
            return ParsedLyrics(lines = normalized, isSynced = true, sourceLabel = sourceLabel)
        }

        // 4. Unsynced plain-text lyrics fallback
        val staticLines = rawLines
            .map { it.trim() }
            .filter { it.isNotEmpty() && !META_TAG_REGEX.matches(it) }
            .map { LyricLine(timeMs = null, text = it) }
        return ParsedLyrics(lines = staticLines, isSynced = false, sourceLabel = sourceLabel)
    }

    private fun isYrcLine(trimmed: String): Boolean {
        val m = YRC_LINE_REGEX.matchEntire(trimmed) ?: return false
        return YRC_WORD_REGEX.containsMatchIn(m.groupValues[3])
    }

    private fun parseYrc(rawLines: List<String>, sourceLabel: String): ParsedLyrics {
        val lines = mutableListOf<LyricLine>()
        for (raw in rawLines) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("{")) continue
            val m = YRC_LINE_REGEX.matchEntire(trimmed) ?: continue
            val lineStart = m.groupValues[1].toLongOrNull() ?: continue
            val lineDur = m.groupValues[2].toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val body = m.groupValues[3]
            val words = mutableListOf<LyricWord>()
            for (wm in YRC_WORD_REGEX.findAll(body)) {
                val wStart = wm.groupValues[1].toLongOrNull() ?: continue
                val wDur = wm.groupValues[2].toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                val wText = wm.groupValues[3]
                if (wText.isEmpty()) continue
                words.add(LyricWord(text = wText, startMs = wStart, endMs = wStart + wDur))
            }
            if (words.isNotEmpty()) {
                words[0] = words.first().copy(text = words.first().text.trimStart())
                words[words.lastIndex] = words.last().copy(text = words.last().text.trimEnd())
                words.removeAll { it.text.isEmpty() }
            }
            val fullText = words.joinToString("") { it.text }.trim()
            if (fullText.isEmpty()) continue
            val effectiveStart = words.minOfOrNull { it.startMs } ?: lineStart
            val wordsEnd = words.maxOfOrNull { it.endMs }
            val endMs = wordsEnd ?: if (lineDur > 0L) lineStart + lineDur else null
            lines.add(
                LyricLine(
                    timeMs = effectiveStart,
                    text = fullText,
                    endTimeMs = endMs,
                    words = words,
                ),
            )
        }
        return ParsedLyrics(
            lines = lines.sortedBy { it.timeMs ?: 0L },
            isSynced = lines.isNotEmpty(),
            sourceLabel = sourceLabel,
        )
    }

    private fun parseEnhancedWords(body: String, lineStartMs: Long, offsetMs: Long): List<LyricWord> {
        val tags = ENHANCED_WORD_TAG_REGEX.findAll(body).toList()
        if (tags.isEmpty()) return emptyList()
        val rawSegments = mutableListOf<Pair<Long, String>>()
        // Preserve leading word text before the first inline <mm:ss.xx> tag using lineStartMs
        if (tags.first().range.first > 0) {
            val lead = body.substring(0, tags.first().range.first)
            if (lead.isNotEmpty()) {
                rawSegments.add(lineStartMs to lead)
            }
        }
        for (i in tags.indices) {
            val tag = tags[i]
            val ts = parseMinuteSecondMillis(tag.groupValues[1], tag.groupValues[2], tag.groupValues[3], offsetMs)
                ?: continue
            val textStart = tag.range.last + 1
            val textEnd = if (i + 1 < tags.size) tags[i + 1].range.first else body.length
            val segText = body.substring(textStart, textEnd)
            rawSegments.add(ts to segText)
        }
        if (rawSegments.isEmpty()) return emptyList()
        val words = mutableListOf<LyricWord>()
        for (i in rawSegments.indices) {
            val (start, txt) = rawSegments[i]
            if (txt.isEmpty()) continue
            val end = rawSegments.getOrNull(i + 1)?.first?.takeIf { it > start }
                ?: (start + DEFAULT_LAST_WORD_DURATION_MS)
            words.add(LyricWord(text = txt, startMs = start, endMs = end))
        }
        // Trim leading whitespace from first word and trailing whitespace from last word
        if (words.isNotEmpty()) {
            val first = words.first()
            words[0] = first.copy(text = first.text.trimStart())
            val last = words.last()
            words[words.lastIndex] = last.copy(text = last.text.trimEnd())
        }
        return words.filter { it.text.isNotEmpty() }
    }

    internal fun parseTtmlTimeMs(raw: String?): Long? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (s.endsWith("ms", ignoreCase = true)) {
            return s.dropLast(2).toDoubleOrNull()?.toLong()?.coerceAtLeast(0L)
        }
        if (s.endsWith("s", ignoreCase = true)) {
            return s.dropLast(1).toDoubleOrNull()?.let { (it * 1000.0).toLong() }?.coerceAtLeast(0L)
        }
        val parts = s.split(':')
        return when (parts.size) {
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val sec = parts[2].toDoubleOrNull() ?: return null
                ((h * 3600L + m * 60L) * 1000L + (sec * 1000.0).toLong()).coerceAtLeast(0L)
            }
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val sec = parts[1].toDoubleOrNull() ?: return null
                (m * 60_000L + (sec * 1000.0).toLong()).coerceAtLeast(0L)
            }
            1 -> parts[0].toDoubleOrNull()?.let { (it * 1000.0).toLong() }?.coerceAtLeast(0L)
            else -> null
        }
    }

    private fun parseMinuteSecondMillis(minStr: String, secStr: String, fracStr: String, offsetMs: Long): Long? {
        val min = minStr.toLongOrNull() ?: return null
        val sec = secStr.toLongOrNull() ?: return null
        val millis = when (fracStr.length) {
            0 -> 0L
            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
            else -> fracStr.take(3).toLongOrNull() ?: 0L
        }
        return (min * 60_000L + sec * 1_000L + millis - offsetMs).coerceAtLeast(0L)
    }
}
