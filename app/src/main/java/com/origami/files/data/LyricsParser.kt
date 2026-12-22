package com.origami.files.data

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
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
) {
    val hasWordTiming: Boolean get() = words.isNotEmpty()
}

data class ParsedLyrics(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val sourceLabel: String = "",
) {
    val hasWordTiming: Boolean get() = lines.any { it.hasWordTiming }
    val isDuet: Boolean get() = lines.any { it.alignment == LyricAlignment.END }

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
    private val YRC_WORD_REGEX = Regex("""\((\d+),(\d+),\d+\)([^(]*)""")
    private val TTML_P_REGEX = Regex("""<p\b([^>]*)>(.*?)</p>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val TTML_AGENT_REGEX = Regex("""<ttm:agent\b([^>]*)/?>""", RegexOption.IGNORE_CASE)
    private val ATTR_REGEX = Regex("""([a-zA-Z0-9:_-]+)\s*=\s*"([^"]*)"""")
    private val HTML_TAG_REGEX = Regex("""<(/?)([a-zA-Z0-9:_-]+)\b([^>]*)>""")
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
        if (cleaned.contains("<p", ignoreCase = true) &&
            (cleaned.contains("<tt", ignoreCase = true) || cleaned.contains("begin=\"", ignoreCase = true))
        ) {
            val ttml = parseTtml(cleaned, sourceLabel)
            if (ttml.lines.isNotEmpty()) return ttml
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
                val endMs = lineWords.lastOrNull()?.endMs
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
                    merged[merged.lastIndex] = prev.copy(translation = entry.text)
                } else {
                    merged.add(entry)
                }
            }
            // Clamp the last word's endMs of each ELRC line against the next line start if reasonable
            val normalized = merged.mapIndexed { idx, line ->
                if (!line.hasWordTiming) return@mapIndexed line
                val nextStart = merged.getOrNull(idx + 1)?.timeMs
                val last = line.words.last()
                val fixedEnd = if (nextStart != null && nextStart > last.startMs && last.endMs > nextStart) {
                    nextStart
                } else {
                    last.endMs
                }
                if (fixedEnd == last.endMs) line
                else line.copy(
                    endTimeMs = fixedEnd,
                    words = line.words.dropLast(1) + last.copy(endMs = fixedEnd),
                )
            }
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
            val fullText = words.joinToString("") { it.text }.trim()
            if (fullText.isEmpty()) continue
            val endMs = if (lineDur > 0L) lineStart + lineDur else words.lastOrNull()?.endMs
            lines.add(
                LyricLine(
                    timeMs = lineStart,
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
            if (segText.isEmpty()) continue
            rawSegments.add(ts to segText)
        }
        if (rawSegments.isEmpty()) return emptyList()
        val words = mutableListOf<LyricWord>()
        for (i in rawSegments.indices) {
            val (start, txt) = rawSegments[i]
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

    private fun parseTtml(xml: String, sourceLabel: String): ParsedLyrics {
        // Parse declared <ttm:agent type="person" xml:id="..."/> elements in order
        val declaredPersonAgents = mutableListOf<String>()
        val groupAgents = mutableSetOf<String>()
        for (am in TTML_AGENT_REGEX.findAll(xml)) {
            val attrs = parseAttributes(am.groupValues[1])
            val id = attrs["xml:id"] ?: attrs["id"] ?: continue
            val type = attrs["type"].orEmpty().lowercase()
            if (type == "group" || id.equals("v1000", ignoreCase = true)) {
                groupAgents.add(id)
            } else if (id !in declaredPersonAgents) {
                declaredPersonAgents.add(id)
            }
        }

        // First pass: collect raw paragraph matches and determine distinct agents used in <p>
        data class RawParagraph(val attrs: Map<String, String>, val begin: Long, val end: Long?, val body: String)
        val rawParagraphs = mutableListOf<RawParagraph>()
        val seenAgents = mutableListOf<String>()
        for (pm in TTML_P_REGEX.findAll(xml)) {
            val pAttrs = parseAttributes(pm.groupValues[1])
            val pBegin = parseTtmlTimeMs(pAttrs["begin"]) ?: continue
            val pEnd = parseTtmlTimeMs(pAttrs["end"])
            val agent = pAttrs["ttm:agent"]?.takeIf { it.isNotBlank() }
            if (agent != null && agent !in groupAgents && !agent.equals("v1000", ignoreCase = true) && agent !in seenAgents) {
                seenAgents.add(agent)
            }
            rawParagraphs.add(RawParagraph(pAttrs, pBegin, pEnd, pm.groupValues[2]))
        }

        // Resolve duet side mapping (Apple Music / AMLL convention: v1 = left, v2 = right)
        val orderedPersonAgents = (declaredPersonAgents + seenAgents).distinct()
            .filter { it in seenAgents }
        val agentSideMap: Map<String, LyricAlignment> = when {
            seenAgents.size < 2 -> emptyMap()
            seenAgents.any { it.equals("v1", ignoreCase = true) } && seenAgents.any { it.equals("v2", ignoreCase = true) } -> {
                orderedPersonAgents.associateWith { id ->
                    when {
                        id.equals("v2", ignoreCase = true) -> LyricAlignment.END
                        id.equals("v1", ignoreCase = true) -> LyricAlignment.START
                        else -> LyricAlignment.START
                    }
                }
            }
            else -> {
                orderedPersonAgents.mapIndexed { idx, id ->
                    id to if (idx % 2 == 1) LyricAlignment.END else LyricAlignment.START
                }.toMap()
            }
        }

        val lines = mutableListOf<LyricLine>()
        for (para in rawParagraphs) {
            val pAttrs = para.attrs
            val pBegin = para.begin
            val pEnd = para.end
            val body = para.body
            val agent = pAttrs["ttm:agent"]?.takeIf { it.isNotBlank() }
            val alignment = if (agent != null) agentSideMap[agent] ?: LyricAlignment.START else LyricAlignment.START

            val words = mutableListOf<LyricWord>()
            val plainText = StringBuilder()
            val translation = StringBuilder()
            val romanization = StringBuilder()

            var cursor = 0
            var depth = 0
            var skipBgDepth = -1
            var transDepth = -1
            var romanDepth = -1
            var activeWordStart: Long? = null
            var activeWordEnd: Long? = null
            val activeWordText = StringBuilder()

            fun appendBetweenText(raw: String) {
                if (raw.isEmpty()) return
                val decoded = unescapeXml(raw)
                when {
                    transDepth >= 0 -> translation.append(decoded)
                    romanDepth >= 0 -> romanization.append(decoded)
                    skipBgDepth >= 0 -> Unit
                    activeWordStart != null -> activeWordText.append(decoded)
                    else -> {
                        // Preserve inter-span whitespace so words don't glue together
                        if (words.isNotEmpty()) {
                            val last = words.last()
                            words[words.lastIndex] = last.copy(text = last.text + decoded)
                        }
                        plainText.append(decoded)
                    }
                }
            }

            for (tm in HTML_TAG_REGEX.findAll(body)) {
                appendBetweenText(body.substring(cursor, tm.range.first))
                cursor = tm.range.last + 1
                val isClosing = tm.groupValues[1] == "/"
                val tagName = tm.groupValues[2].lowercase()
                val rawAttrs = tm.groupValues[3]
                val isSelfClosing = rawAttrs.trimEnd().endsWith("/")

                if (tagName == "br" && transDepth < 0 && romanDepth < 0 && skipBgDepth < 0) {
                    continue
                }
                if (tagName != "span") continue

                if (isClosing) {
                    depth = (depth - 1).coerceAtLeast(0)
                    if (transDepth >= 0 && depth == transDepth) {
                        transDepth = -1
                    } else if (romanDepth >= 0 && depth == romanDepth) {
                        romanDepth = -1
                    } else if (skipBgDepth >= 0 && depth == skipBgDepth) {
                        skipBgDepth = -1
                    } else if (activeWordStart != null && transDepth < 0 && romanDepth < 0 && skipBgDepth < 0) {
                        val wText = activeWordText.toString()
                        if (wText.isNotEmpty()) {
                            val wStart = activeWordStart
                            val wEnd = (activeWordEnd ?: (wStart + DEFAULT_LAST_WORD_DURATION_MS)).coerceAtLeast(wStart + 1L)
                            words.add(LyricWord(text = wText, startMs = wStart, endMs = wEnd))
                            plainText.append(wText)
                        }
                        activeWordStart = null
                        activeWordEnd = null
                        activeWordText.clear()
                    }
                } else {
                    val attrs = parseAttributes(rawAttrs)
                    val role = attrs["ttm:role"].orEmpty().lowercase()
                    when {
                        transDepth < 0 && role == "x-translation" -> {
                            if (!isSelfClosing) transDepth = depth
                        }
                        romanDepth < 0 && (role == "x-roman" || role == "x-romaji" || role == "x-phonetic" || role == "roman") -> {
                            if (!isSelfClosing) romanDepth = depth
                        }
                        skipBgDepth < 0 && role == "x-bg" -> {
                            if (!isSelfClosing) skipBgDepth = depth
                        }
                        transDepth < 0 && romanDepth < 0 && skipBgDepth < 0 && !isSelfClosing -> {
                            val wBegin = parseTtmlTimeMs(attrs["begin"])
                            if (wBegin != null) {
                                activeWordStart = wBegin
                                activeWordEnd = parseTtmlTimeMs(attrs["end"])
                                activeWordText.clear()
                            }
                        }
                    }
                    if (!isSelfClosing) depth++
                }
            }
            if (cursor < body.length) {
                appendBetweenText(body.substring(cursor))
            }

            // Trim outer whitespace on word list
            if (words.isNotEmpty()) {
                val first = words.first()
                words[0] = first.copy(text = first.text.trimStart())
                val last = words.last()
                words[words.lastIndex] = last.copy(text = last.text.trimEnd())
            }
            val cleanWords = words.filter { it.text.isNotEmpty() }
            val lineText = if (cleanWords.isNotEmpty()) {
                cleanWords.joinToString("") { it.text }.trim()
            } else {
                plainText.toString().replace(Regex("""\s+"""), " ").trim()
            }
            if (lineText.isEmpty()) continue
            val transText = translation.toString().replace(Regex("""\s+"""), " ").trim().takeIf { it.isNotEmpty() }
            val romanText = romanization.toString().replace(Regex("""\s+"""), " ").trim().takeIf { it.isNotEmpty() }
            lines.add(
                LyricLine(
                    timeMs = pBegin,
                    text = lineText,
                    translation = transText,
                    endTimeMs = pEnd ?: cleanWords.lastOrNull()?.endMs,
                    words = cleanWords,
                    alignment = alignment,
                    romanization = romanText,
                ),
            )
        }
        return ParsedLyrics(
            lines = lines.sortedBy { it.timeMs ?: 0L },
            isSynced = lines.isNotEmpty(),
            sourceLabel = sourceLabel,
        )
    }

    private fun parseAttributes(raw: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (m in ATTR_REGEX.findAll(raw)) {
            map[m.groupValues[1].lowercase()] = m.groupValues[2]
        }
        return map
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

    private fun unescapeXml(raw: String): String {
        if (!raw.contains('&')) return raw
        return raw
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace(Regex("""&#x([0-9a-fA-F]+);""")) { m ->
                m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
            }
            .replace(Regex("""&#(\d+);""")) { m ->
                m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
            }
    }
}
