package com.origami.files.data

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class LyricLine(
    val timeMs: Long?,
    val text: String,
    val translation: String? = null,
)

data class ParsedLyrics(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val sourceLabel: String = "",
) {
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
    private val ENHANCED_WORD_TAG_REGEX = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")
    private val TRANSLATION_MERGE_WINDOW_MS = 20L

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

        val rawLines = cleaned.split('\n')
        var offsetMs = 0L
        for (line in rawLines) {
            val m = OFFSET_TAG_REGEX.find(line.trim())
            if (m != null) {
                offsetMs = m.groupValues[1].toLongOrNull() ?: 0L
                break
            }
        }

        val timedEntries = mutableListOf<Pair<Long, String>>()
        for (raw in rawLines) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            val matches = TIME_TAG_REGEX.findAll(trimmed).toList()
            if (matches.isEmpty()) continue
            val content = TIME_TAG_REGEX.replace(trimmed, "")
                .let { ENHANCED_WORD_TAG_REGEX.replace(it, "") }
                .trim()
            if (content.isEmpty()) continue
            for (m in matches) {
                val min = m.groupValues[1].toLongOrNull() ?: continue
                val sec = m.groupValues[2].toLongOrNull() ?: continue
                val fracStr = m.groupValues[3]
                val millis = when (fracStr.length) {
                    0 -> 0L
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    else -> fracStr.take(3).toLongOrNull() ?: 0L
                }
                val ts = (min * 60_000L + sec * 1_000L + millis - offsetMs).coerceAtLeast(0L)
                timedEntries.add(ts to content)
            }
        }

        if (timedEntries.isNotEmpty()) {
            val sorted = timedEntries.sortedBy { it.first }
            val merged = mutableListOf<LyricLine>()
            for ((ts, text) in sorted) {
                val prev = merged.lastOrNull()
                if (prev != null &&
                    prev.timeMs != null &&
                    kotlin.math.abs(ts - prev.timeMs) <= TRANSLATION_MERGE_WINDOW_MS &&
                    prev.translation == null &&
                    prev.text != text
                ) {
                    merged[merged.lastIndex] = prev.copy(translation = text)
                } else {
                    merged.add(LyricLine(timeMs = ts, text = text))
                }
            }
            return ParsedLyrics(lines = merged, isSynced = true, sourceLabel = sourceLabel)
        }

        // Unsynced plain-text lyrics fallback
        val staticLines = rawLines
            .map { it.trim() }
            .filter { it.isNotEmpty() && !META_TAG_REGEX.matches(it) }
            .map { LyricLine(timeMs = null, text = it) }
        return ParsedLyrics(lines = staticLines, isSynced = false, sourceLabel = sourceLabel)
    }
}
