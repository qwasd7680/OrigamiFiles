package com.origami.files.data

import kotlin.math.abs

/**
 * A single displayable ruby unit mapping a contiguous slice of [LyricLine.text] to its aligned
 * romanization label (e.g. "君" -> "kimi", "っかる" -> "kkaru", or null for spaces/punctuation/Latin).
 */
data class RubySegment(
    val text: String,
    val ruby: String?,
    val charStart: Int,
    val charEnd: Int,
)

/**
 * Aligns line-level romanization (NetEase `romalrc` mora-spaced or AMLL/Apple Music TTML
 * word-spaced) onto individual Japanese kanji runs and kana units using Kana-anchored dynamic
 * programming, so multi-line Japanese lyrics display ruby directly above each corresponding
 * character instead of piling all romanization at the top.
 */
object RubyLyricsAligner {

    private enum class UnitKind { KANJI, KANA, LATIN, OTHER }

    private data class TextUnit(
        val text: String,
        val kind: UnitKind,
        val charStart: Int,
        val charEnd: Int,
    )

    private const val INF = 1_000_000

    private val SMALL_YOON = setOf(
        'ゃ', 'ゅ', 'ょ', 'ぁ', 'ぃ', 'ぅ', 'ぇ', 'ぉ', 'ゎ',
        'ャ', 'ュ', 'ョ', 'ァ', 'ィ', 'ゥ', 'ェ', 'ォ', 'ヮ',
    )

    private val KANA_ROMAJI: Map<String, List<String>> = mapOf(
        // Basic vowels
        "あ" to listOf("a"), "い" to listOf("i"), "う" to listOf("u", "o"), "え" to listOf("e"), "お" to listOf("o"),
        // K / G
        "か" to listOf("ka"), "き" to listOf("ki"), "く" to listOf("ku"), "け" to listOf("ke"), "こ" to listOf("ko"),
        "が" to listOf("ga"), "ぎ" to listOf("gi"), "ぐ" to listOf("gu"), "げ" to listOf("ge"), "ご" to listOf("go"),
        // S / Z
        "さ" to listOf("sa"), "し" to listOf("shi", "si"), "す" to listOf("su"), "せ" to listOf("se"), "そ" to listOf("so"),
        "ざ" to listOf("za"), "じ" to listOf("ji", "zi"), "ず" to listOf("zu"), "ぜ" to listOf("ze"), "ぞ" to listOf("zo"),
        // T / D
        "た" to listOf("ta"), "ち" to listOf("chi", "ti"), "つ" to listOf("tsu", "tu"), "て" to listOf("te"), "と" to listOf("to"),
        "だ" to listOf("da"), "ぢ" to listOf("ji", "di", "zi"), "づ" to listOf("zu", "du"), "で" to listOf("de"), "ど" to listOf("do"),
        // N
        "な" to listOf("na"), "に" to listOf("ni"), "ぬ" to listOf("nu"), "ね" to listOf("ne"), "の" to listOf("no"),
        // H / B / P (includes particle は->wa, へ->e)
        "は" to listOf("ha", "wa"), "ひ" to listOf("hi"), "ふ" to listOf("fu", "hu"), "へ" to listOf("he", "e"), "ほ" to listOf("ho"),
        "ば" to listOf("ba"), "び" to listOf("bi"), "ぶ" to listOf("bu"), "べ" to listOf("be"), "ぼ" to listOf("bo"),
        "ぱ" to listOf("pa"), "ぴ" to listOf("pi"), "ぷ" to listOf("pu"), "ぺ" to listOf("pe"), "ぽ" to listOf("po"),
        // M / Y / R / W / N
        "ま" to listOf("ma"), "み" to listOf("mi"), "む" to listOf("mu"), "め" to listOf("me"), "も" to listOf("mo"),
        "や" to listOf("ya"), "ゆ" to listOf("yu"), "よ" to listOf("yo"),
        "ら" to listOf("ra", "la"), "り" to listOf("ri", "li"), "る" to listOf("ru", "lu"), "れ" to listOf("re", "le"), "ろ" to listOf("ro", "lo"),
        "わ" to listOf("wa"), "ゐ" to listOf("wi", "i"), "ゑ" to listOf("we", "e"), "を" to listOf("o", "wo"),
        "ん" to listOf("n", "m", "nn"),
        "ゔ" to listOf("vu", "bu"),
        // Small vowels standalone fallback
        "ぁ" to listOf("a"), "ぃ" to listOf("i"), "ぅ" to listOf("u"), "ぇ" to listOf("e"), "ぉ" to listOf("o"),
        "ゃ" to listOf("ya"), "ゅ" to listOf("yu"), "ょ" to listOf("yo"), "ゎ" to listOf("wa"),
        "っ" to listOf("", "t"),
        "ー" to listOf("a", "i", "u", "e", "o", ""),
        // Standard yoon digraphs
        "きゃ" to listOf("kya"), "きゅ" to listOf("kyu"), "きょ" to listOf("kyo"), "きぇ" to listOf("kye"),
        "ぎゃ" to listOf("gya"), "ぎゅ" to listOf("gyu"), "ぎょ" to listOf("gyo"), "ぎぇ" to listOf("gye"),
        "しゃ" to listOf("sha", "sya"), "しゅ" to listOf("shu", "syu"), "しょ" to listOf("sho", "syo"), "しぇ" to listOf("she", "sye"),
        "じゃ" to listOf("ja", "jya", "zya"), "じゅ" to listOf("ju", "jyu", "zyu"), "じょ" to listOf("jo", "jyo", "zyo"), "じぇ" to listOf("je", "jye", "zye"),
        "ちゃ" to listOf("cha", "tya", "cya"), "ちゅ" to listOf("chu", "tyu", "cyu"), "ちょ" to listOf("cho", "tyo", "cyo"), "ちぇ" to listOf("che", "tye"),
        "ぢゃ" to listOf("ja", "dya", "jya"), "ぢゅ" to listOf("ju", "dyu", "jyu"), "ぢょ" to listOf("jo", "dyo", "jyo"),
        "にゃ" to listOf("nya"), "にゅ" to listOf("nyu"), "にょ" to listOf("nyo"), "にぇ" to listOf("nye"),
        "ひゃ" to listOf("hya"), "ひゅ" to listOf("hyu"), "ひょ" to listOf("hyo"), "ひぇ" to listOf("hye"),
        "びゃ" to listOf("bya"), "びゅ" to listOf("byu"), "びょ" to listOf("byo"), "びぇ" to listOf("bye"),
        "ぴゃ" to listOf("pya"), "ぴゅ" to listOf("pyu"), "ぴょ" to listOf("pyo"), "ぴぇ" to listOf("pye"),
        "みゃ" to listOf("mya"), "みゅ" to listOf("myu"), "みょ" to listOf("myo"), "みぇ" to listOf("mye"),
        "りゃ" to listOf("rya", "lya"), "りゅ" to listOf("ryu", "lyu"), "りょ" to listOf("ryo", "lyo"), "りぇ" to listOf("rye"),
        // Extended katakana loanword digraphs (normalized to hiragana)
        "ふぁ" to listOf("fa", "fua", "hua"), "ふぃ" to listOf("fi", "fui", "hui"), "ふぇ" to listOf("fe", "fue", "hue"), "ふぉ" to listOf("fo", "fuo", "huo"), "ふゅ" to listOf("fyu"),
        "ゔぁ" to listOf("va", "ba"), "ゔぃ" to listOf("vi", "bi"), "ゔぇ" to listOf("ve", "be"), "ゔぉ" to listOf("vo", "bo"), "ゔゅ" to listOf("vyu"),
        "てぃ" to listOf("ti", "tei"), "でぃ" to listOf("di", "dei"), "てゅ" to listOf("tyu"), "でゅ" to listOf("dyu"),
        "とぅ" to listOf("tu", "tou"), "どぅ" to listOf("du", "dou"),
        "うぃ" to listOf("wi", "ui"), "うぇ" to listOf("we", "ue"), "うぉ" to listOf("wo", "uo"),
        "つぁ" to listOf("tsa"), "つぃ" to listOf("tsi"), "つぇ" to listOf("tse"), "つぉ" to listOf("tso"),
        "すぃ" to listOf("si", "sui"), "ずぃ" to listOf("zi", "zui"),
        "くぁ" to listOf("kwa", "qa"), "くぃ" to listOf("kwi", "qi"), "くぇ" to listOf("kwe", "qe"), "くぉ" to listOf("kwo", "qo"),
        "ぐぁ" to listOf("gwa"),
        "いぇ" to listOf("ye", "ie"),
    )

    fun align(text: String, romanization: String?): List<RubySegment>? {
        val rawRoma = romanization?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (text.isBlank()) return null

        val hasKana = text.any(::isKana)
        val hasKanji = text.any(::isKanji)
        val hasHangul = text.any(::isHangul)
        if (!hasKana && !hasKanji && !hasHangul) return null

        // Non-Japanese CJK (Chinese pinyin) or Korean (Hangul romaja) 1-to-1 syllable alignment
        if (!hasKana) {
            return alignSyllableScript(text, rawRoma)
        }

        val units = tokenizeJapanese(text)
        if (units.isEmpty()) return null

        val normalized = flattenRomaji(rawRoma)
        if (normalized.chars.isEmpty()) return null

        return alignJapaneseDp(units, normalized)
    }

    private val WHITESPACE_REGEX = Regex("""\s+""")

    private fun alignSyllableScript(text: String, rawRoma: String): List<RubySegment>? {
        val tokens = rawRoma.split(WHITESPACE_REGEX).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null

        // Count CJK/Hangul characters (ignoring spaces, punctuation, and Latin words)
        val units = mutableListOf<TextUnit>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                isKanji(c) || isHangul(c) -> {
                    units.add(TextUnit(c.toString(), UnitKind.KANJI, i, i + 1))
                    i++
                }
                c.isLetterOrDigit() && c.code < 128 -> {
                    val start = i
                    while (i < text.length && (text[i].isLetterOrDigit() && text[i].code < 128 || text[i] == '\'' || text[i] == '-')) {
                        i++
                    }
                    units.add(TextUnit(text.substring(start, i), UnitKind.LATIN, start, i))
                }
                else -> {
                    val step = Character.charCount(text.codePointAt(i))
                    units.add(TextUnit(text.substring(i, (i + step).coerceAtMost(text.length)), UnitKind.OTHER, i, (i + step).coerceAtMost(text.length)))
                    i += step
                }
            }
        }
        val scriptCount = units.count { it.kind == UnitKind.KANJI }
        val nonOtherCount = units.count { it.kind == UnitKind.KANJI || it.kind == UnitKind.LATIN }
        if (scriptCount == 0) return null

        return when {
            tokens.size == nonOtherCount -> {
                var tIdx = 0
                units.map { u ->
                    when (u.kind) {
                        UnitKind.KANJI -> RubySegment(u.text, tokens[tIdx++], u.charStart, u.charEnd)
                        UnitKind.LATIN -> {
                            tIdx++ // consume echoed English token without printing redundant ruby
                            RubySegment(u.text, null, u.charStart, u.charEnd)
                        }
                        else -> RubySegment(u.text, null, u.charStart, u.charEnd)
                    }
                }
            }
            tokens.size == scriptCount -> {
                var tIdx = 0
                units.map { u ->
                    val ruby = if (u.kind == UnitKind.KANJI) tokens[tIdx++] else null
                    RubySegment(u.text, ruby, u.charStart, u.charEnd)
                }
            }
            // Short all-kanji Japanese phrase (e.g. "夢幻" + "mu ge n")
            scriptCount <= 6 && units.none { it.kind == UnitKind.LATIN } &&
                units.none { it.kind == UnitKind.KANJI && isHangul(it.text[0]) } &&
                tokens.size > scriptCount && tokens.size <= scriptCount * 3 -> {
                val joined = tokens.joinToString("")
                listOf(RubySegment(text, joined, 0, text.length))
            }
            else -> null
        }
    }

    private fun tokenizeJapanese(text: String): List<TextUnit> {
        val out = mutableListOf<TextUnit>()
        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]
            when {
                isKanji(c) -> {
                    val start = i
                    i++
                    while (i < n) {
                        val next = text[i]
                        if (isKanji(next) || next == '々') {
                            i++
                        } else if ((next == 'っ' || next == 'ッ') && i + 1 < n && isKanji(text[i + 1])) {
                            // Keep inter-kanji sokuon compounds intact (e.g. 真っ白 -> masshiro, 引っ越 -> hikko)
                            i++
                        } else {
                            break
                        }
                    }
                    out.add(TextUnit(text.substring(start, i), UnitKind.KANJI, start, i))
                }
                c == 'っ' || c == 'ッ' -> {
                    // Attach sokuon to following kana unit (e.g. っか -> kka, って -> tte, っしゃ -> ssha)
                    if (i + 1 < n && isKana(text[i + 1]) && text[i + 1] != 'ー' && text[i + 1] != 'っ' && text[i + 1] != 'ッ') {
                        val start = i
                        var end = i + 2
                        if (end < n && text[end] in SMALL_YOON) {
                            end++
                        }
                        out.add(TextUnit(text.substring(start, end), UnitKind.KANA, start, end))
                        i = end
                    } else {
                        out.add(TextUnit(c.toString(), UnitKind.KANA, i, i + 1))
                        i++
                    }
                }
                isKana(c) -> {
                    val start = i
                    var end = i + 1
                    if (c != 'ー' && end < n && text[end] in SMALL_YOON) {
                        end++
                    }
                    out.add(TextUnit(text.substring(start, end), UnitKind.KANA, start, end))
                    i = end
                }
                c.isLetterOrDigit() && c.code < 128 -> {
                    val start = i
                    i++
                    while (i < n && (text[i].isLetterOrDigit() && text[i].code < 128 || text[i] == '\'' || text[i] == '-')) {
                        i++
                    }
                    out.add(TextUnit(text.substring(start, i), UnitKind.LATIN, start, i))
                }
                else -> {
                    val step = Character.charCount(text.codePointAt(i))
                    out.add(TextUnit(text.substring(i, (i + step).coerceAtMost(n)), UnitKind.OTHER, i, (i + step).coerceAtMost(n)))
                    i += step
                }
            }
        }
        return out
    }

    private data class FlattenedRomaji(
        val chars: String,
        val isBoundary: BooleanArray,
    )

    private fun flattenRomaji(raw: String): FlattenedRomaji {
        val sb = StringBuilder(raw.length)
        val boundaries = mutableListOf(true)
        var pendingBoundary = true
        for (ch in raw) {
            val expanded = expandRomajiChar(ch)
            if (expanded != null) {
                if (pendingBoundary && sb.isNotEmpty()) {
                    boundaries[sb.length] = true
                }
                pendingBoundary = false
                for (ec in expanded) {
                    sb.append(ec)
                    boundaries.add(false)
                }
            } else {
                // Whitespace, apostrophe, hyphen, or punctuation marks a token boundary
                pendingBoundary = true
            }
        }
        boundaries[sb.length] = true
        return FlattenedRomaji(sb.toString(), boundaries.toBooleanArray())
    }

    private fun expandRomajiChar(c: Char): String? = when (c.lowercaseChar()) {
        in 'a'..'z', in '0'..'9' -> c.lowercaseChar().toString()
        'ā', 'â' -> "aa"
        'ī', 'î' -> "ii"
        'ū', 'û' -> "uu"
        'ē', 'ê' -> "ee"
        'ō', 'ô' -> "oo"
        else -> null
    }

    private fun kanaCandidates(rawKana: String): List<String> {
        val hira = toHiragana(rawKana)
        if (hira.length >= 2 && hira[0] == 'っ') {
            val rest = hira.substring(1)
            val base = KANA_ROMAJI[rest] ?: return listOf("")
            return buildList {
                for (cand in base) {
                    if (cand.isEmpty()) continue
                    add(cand[0] + cand)
                    if (cand.startsWith("ch")) {
                        add("t$cand")
                    }
                    // Fallback in case source romaji omitted the doubled consonant
                    add(cand)
                }
            }.distinct()
        }
        return KANA_ROMAJI[hira] ?: emptyList()
    }

    private fun alignJapaneseDp(units: List<TextUnit>, roma: FlattenedRomaji): List<RubySegment>? {
        val uCount = units.size
        val rLen = roma.chars.length
        val rStr = roma.chars
        val isBound = roma.isBoundary

        val dp = Array(uCount + 1) { IntArray(rLen + 1) { INF } }
        val prevR = Array(uCount + 1) { IntArray(rLen + 1) { -1 } }
        val mismatched = Array(uCount + 1) { IntArray(rLen + 1) }
        dp[0][0] = 0

        for (u in 0 until uCount) {
            val unit = units[u]
            val candidates = if (unit.kind == UnitKind.KANA) kanaCandidates(unit.text) else emptyList()
            val latinNorm = if (unit.kind == UnitKind.LATIN) {
                unit.text.filter { it.isLetterOrDigit() }.lowercase()
            } else ""

            for (r in 0..rLen) {
                val baseCost = dp[u][r]
                if (baseCost >= INF) continue
                val baseMiss = mismatched[u][r]

                fun relax(nextR: Int, addCost: Int, addMiss: Int = 0) {
                    val nc = baseCost + addCost
                    if (nc < dp[u + 1][nextR]) {
                        dp[u + 1][nextR] = nc
                        prevR[u + 1][nextR] = r
                        mismatched[u + 1][nextR] = baseMiss + addMiss
                    }
                }

                when (unit.kind) {
                    UnitKind.OTHER -> {
                        relax(r, 0)
                    }
                    UnitKind.KANA -> {
                        var matchedAny = false
                        val startPenalty = if (isBound[r]) 0 else 1
                        for (idx in candidates.indices) {
                            val cand = candidates[idx]
                            if (cand.isEmpty()) {
                                // Empty match allowed cleanly for ー or standalone っ
                                val emptyPen = if (unit.text == "ー" || unit.text == "っ" || unit.text == "ッ") 2 else 14
                                relax(r, emptyPen)
                                matchedAny = true
                                continue
                            }
                            if (r + cand.length <= rLen && rStr.regionMatches(r, cand, 0, cand.length)) {
                                val variantPen = if (idx == 0) 0 else 1
                                val endPen = if (isBound[r + cand.length]) 0 else 1
                                relax(r + cand.length, startPenalty + variantPen + endPen)
                                matchedAny = true
                            }
                        }
                        // Soft typo recovery fallback so one irregular kana in romalrc never derails the line
                        if (!matchedAny || unit.text == "ー") {
                            val maxSkip = minOf(4, rLen - r)
                            for (len in 0..maxSkip) {
                                val endPen = if (isBound[r + len]) 0 else 4
                                relax(r + len, 18 + len * 3 + endPen, addMiss = 1)
                            }
                        }
                    }
                    UnitKind.KANJI -> {
                        val kLen = unit.text.length
                        val maxSpan = minOf(rLen - r, maxOf(7, kLen * 6))
                        val startPen = if (isBound[r]) 0 else 8
                        val expected = (kLen * 2.6f)
                        for (len in 1..maxSpan) {
                            val endPen = if (isBound[r + len]) 0 else 10
                            val lenPen = (abs(len - expected) * 1.2f).toInt()
                            relax(r + len, startPen + endPen + lenPen)
                        }
                    }
                    UnitKind.LATIN -> {
                        if (latinNorm.isNotEmpty() && r + latinNorm.length <= rLen &&
                            rStr.regionMatches(r, latinNorm, 0, latinNorm.length)
                        ) {
                            val boundPen = (if (isBound[r]) 0 else 2) + (if (isBound[r + latinNorm.length]) 0 else 2)
                            relax(r + latinNorm.length, boundPen)
                        }
                        // Also allow romalrc to omit English words completely
                        relax(r, 4)
                    }
                }
            }
        }

        // Choose best end position (preferring full consumption of roma, allowing minor trailing slack)
        var bestEndR = rLen
        var bestScore = dp[uCount][rLen]
        val slack = minOf(4, rLen)
        for (r in (rLen - slack) until rLen) {
            val s = dp[uCount][r] + (rLen - r) * 12
            if (s < bestScore) {
                bestScore = s
                bestEndR = r
            }
        }
        if (bestScore >= INF) return null

        // Quality gate: reject severely mismatched lines so we fall back cleanly instead of showing drifted ruby
        val kanaCount = units.count { it.kind == UnitKind.KANA }
        val missCount = mismatched[uCount][bestEndR]
        if (kanaCount >= 3 && missCount.toFloat() / kanaCount.toFloat() > 0.30f) {
            return null
        }
        if (kanaCount > 0 && bestScore > kanaCount * 12 + units.count { it.kind == UnitKind.KANJI } * 20 + 25) {
            return null
        }

        // Backtrack matched romaji ranges
        val ranges = arrayOfNulls<IntRange>(uCount)
        var curR = bestEndR
        for (u in uCount downTo 1) {
            val p = prevR[u][curR]
            if (p < 0) return null
            ranges[u - 1] = p until curR
            curR = p
        }

        val segments = units.mapIndexed { idx, unit ->
            val range = ranges[idx]!!
            val slice = if (range.first < range.last + 1) rStr.substring(range.first, range.last + 1) else ""
            val ruby = when (unit.kind) {
                UnitKind.KANJI, UnitKind.KANA -> slice.takeIf { it.isNotEmpty() }
                UnitKind.LATIN, UnitKind.OTHER -> null
            }
            RubySegment(
                text = unit.text,
                ruby = ruby,
                charStart = unit.charStart,
                charEnd = unit.charEnd,
            )
        }

        // Ensure at least one segment actually received a ruby annotation
        return segments.takeIf { list -> list.any { it.ruby != null } }
    }

    private fun toHiragana(input: String): String = buildString(input.length) {
        for (c in input) {
            val code = c.code
            if (code in 0x30A1..0x30F6) {
                append((code - 0x60).toChar())
            } else {
                append(c)
            }
        }
    }

    private fun isKana(c: Char): Boolean {
        val code = c.code
        return code in 0x3041..0x3096 || code in 0x30A1..0x30FA || c == 'ー'
    }

    private fun isKanji(c: Char): Boolean {
        val code = c.code
        return code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || c == '々'
    }

    private fun isHangul(c: Char): Boolean {
        val code = c.code
        return code in 0xAC00..0xD7AF
    }
}
