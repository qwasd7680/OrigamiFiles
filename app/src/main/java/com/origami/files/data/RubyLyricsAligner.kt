package com.origami.files.data

import kotlin.math.abs

data class RubySegment(
    val text: String,
    val ruby: String?,
    val charStart: Int,
    val charEnd: Int,
)

object RubyLyricsAligner {
    private enum class UnitKind { KANJI, KANA, LATIN, OTHER }
    private data class TextUnit(val text: String, val kind: UnitKind, val charStart: Int, val charEnd: Int)
    private data class FlattenedRomaji(val chars: String, val isBoundary: BooleanArray)

    private const val INF = 1_000_000
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val SMALL_YOON = setOf('ゃ', 'ゅ', 'ょ', 'ぁ', 'ぃ', 'ぅ', 'ぇ', 'ぉ', 'ゎ', 'ャ', 'ュ', 'ョ', 'ァ', 'ィ', 'ゥ', 'ェ', 'ォ', 'ヮ')

    private val KANA_ROMAJI: Map<String, List<String>> = buildMap {
        val table =
            "あ=a;い=i;う=u,o;え=e;お=o;か=ka;き=ki;く=ku;け=ke;こ=ko;が=ga;ぎ=gi;ぐ=gu;げ=ge;ご=go;" +
                "さ=sa;し=shi,si;す=su;せ=se;そ=so;ざ=za;じ=ji,zi;ず=zu;ぜ=ze;ぞ=zo;" +
                "た=ta;ち=chi,ti;つ=tsu,tu;て=te;と=to;だ=da;ぢ=ji,di,zi;づ=zu,du;で=de;ど=do;" +
                "な=na;に=ni;ぬ=nu;ね=ne;の=no;は=ha,wa;ひ=hi;ふ=fu,hu;へ=he,e;ほ=ho;" +
                "ば=ba;び=bi;ぶ=bu;べ=be;ぼ=bo;ぱ=pa;ぴ=pi;ぷ=pu;ぺ=pe;ぽ=po;" +
                "ま=ma;み=mi;む=mu;め=me;も=mo;や=ya;ゆ=yu;よ=yo;" +
                "ら=ra,la;り=ri,li;る=ru,lu;れ=re,le;ろ=ro,lo;わ=wa;ゐ=wi,i;ゑ=we,e;を=o,wo;" +
                "ん=n,m,nn;ゔ=vu,bu;ぁ=a;ぃ=i;ぅ=u;ぇ=e;ぉ=o;ゃ=ya;ゅ=yu;ょ=yo;ゎ=wa;っ=,t;ー=a,i,u,e,o,;" +
                "きゃ=kya;きゅ=kyu;きょ=kyo;きぇ=kye;ぎゃ=gya;ぎゅ=gyu;ぎょ=gyo;ぎぇ=gye;" +
                "しゃ=sha,sya;しゅ=shu,syu;しょ=sho,syo;しぇ=she,sye;" +
                "じゃ=ja,jya,zya;じゅ=ju,jyu,zyu;じょ=jo,jyo,zyo;じぇ=je,jye,zye;" +
                "ちゃ=cha,tya,cya;ちゅ=chu,tyu,cyu;ちょ=cho,tyo,cyo;ちぇ=che,tye;" +
                "ぢゃ=ja,dya,jya;ぢゅ=ju,dyu,jyu;ぢょ=jo,dyo,jyo;" +
                "にゃ=nya;にゅ=nyu;にょ=nyo;にぇ=nye;ひゃ=hya;ひゅ=hyu;ひょ=hyo;ひぇ=hye;" +
                "びゃ=bya;びゅ=byu;びょ=byo;びぇ=bye;ぴゃ=pya;ぴゅ=pyu;ぴょ=pyo;ぴぇ=pye;" +
                "みゃ=mya;みゅ=myu;みょ=myo;みぇ=mye;りゃ=rya,lya;りゅ=ryu,lyu;りょ=ryo,lyo;りぇ=rye;" +
                "ふぁ=fa,fua,hua;ふぃ=fi,fui,hui;ふぇ=fe,fue,hue;ふぉ=fo,fuo,huo;ふゅ=fyu;" +
                "ゔぁ=va,ba;ゔぃ=vi,bi;ゔぇ=ve,be;ゔぉ=vo,bo;ゔゅ=vyu;" +
                "てぃ=ti,tei;でぃ=di,dei;てゅ=tyu;でゅ=dyu;とぅ=tu,tou;どぅ=du,dou;" +
                "うぃ=wi,ui;うぇ=we,ue;うぉ=wo,uo;つぁ=tsa;つぃ=tsi;つぇ=tse;つぉ=tso;" +
                "すぃ=si,sui;ずぃ=zi,zui;くぁ=kwa,qa;くぃ=kwi,qi;くぇ=kwe,qe;くぉ=kwo,qo;ぐぁ=gwa;いぇ=ye,ie"
        for (entry in table.split(';')) {
            val eq = entry.indexOf('=')
            put(entry.substring(0, eq), entry.substring(eq + 1).split(','))
        }
    }

    fun align(text: String, romanization: String?): List<RubySegment>? {
        val rawRoma = romanization?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (text.isBlank()) return null
        val hasKana = text.any(::isKana)
        if (!hasKana && !text.any(::isKanji) && !text.any(::isHangul)) return null
        if (!hasKana) return alignSyllableScript(text, rawRoma)
        val units = tokenizeJapanese(text).ifEmpty { return null }
        val normalized = flattenRomaji(rawRoma).takeIf { it.chars.isNotEmpty() } ?: return null
        return alignJapaneseDp(units, normalized)
    }

    private fun alignSyllableScript(text: String, rawRoma: String): List<RubySegment>? {
        val tokens = rawRoma.split(WHITESPACE_REGEX).filter { it.isNotBlank() }.ifEmpty { return null }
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
                    while (
                        i < text.length &&
                        ((text[i].isLetterOrDigit() && text[i].code < 128) || text[i] == '\'' || text[i] == '-')
                    ) {
                        i++
                    }
                    units.add(TextUnit(text.substring(start, i), UnitKind.LATIN, start, i))
                }
                else -> {
                    val step = Character.charCount(text.codePointAt(i))
                    val end = (i + step).coerceAtMost(text.length)
                    units.add(TextUnit(text.substring(i, end), UnitKind.OTHER, i, end))
                    i = end
                }
            }
        }
        val scriptCount = units.count { it.kind == UnitKind.KANJI }
        val nonOtherCount = units.count { it.kind == UnitKind.KANJI || it.kind == UnitKind.LATIN }
        if (scriptCount == 0) return null
        var tIdx = 0
        return when {
            tokens.size == nonOtherCount -> units.map { u ->
                val ruby = when (u.kind) {
                    UnitKind.KANJI -> tokens[tIdx++]
                    UnitKind.LATIN -> {
                        tIdx++
                        null
                    }
                    else -> null
                }
                RubySegment(u.text, ruby, u.charStart, u.charEnd)
            }
            tokens.size == scriptCount -> units.map { u ->
                RubySegment(u.text, if (u.kind == UnitKind.KANJI) tokens[tIdx++] else null, u.charStart, u.charEnd)
            }
            scriptCount <= 6 &&
                units.none { it.kind == UnitKind.LATIN } &&
                units.none { it.kind == UnitKind.KANJI && isHangul(it.text[0]) } &&
                tokens.size in (scriptCount + 1)..(scriptCount * 3) -> {
                listOf(RubySegment(text, tokens.joinToString(""), 0, text.length))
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
                    val start = i++
                    while (i < n) {
                        val next = text[i]
                        val isIteration = isKanji(next) ||
                            next == '々' ||
                            ((next == 'っ' || next == 'ッ') && i + 1 < n && isKanji(text[i + 1]))
                        if (isIteration) i++ else break
                    }
                    out.add(TextUnit(text.substring(start, i), UnitKind.KANJI, start, i))
                }
                c == 'っ' || c == 'ッ' -> {
                    val end = if (i + 1 < n && isKana(text[i + 1]) && text[i + 1] !in charArrayOf('ー', 'っ', 'ッ')) {
                        i + 2 + if (i + 2 < n && text[i + 2] in SMALL_YOON) 1 else 0
                    } else {
                        i + 1
                    }
                    out.add(TextUnit(text.substring(i, end), UnitKind.KANA, i, end))
                    i = end
                }
                isKana(c) -> {
                    val end = i + 1 + if (c != 'ー' && i + 1 < n && text[i + 1] in SMALL_YOON) 1 else 0
                    out.add(TextUnit(text.substring(i, end), UnitKind.KANA, i, end))
                    i = end
                }
                c.isLetterOrDigit() && c.code < 128 -> {
                    val start = i++
                    while (
                        i < n &&
                        ((text[i].isLetterOrDigit() && text[i].code < 128) || text[i] == '\'' || text[i] == '-')
                    ) {
                        i++
                    }
                    out.add(TextUnit(text.substring(start, i), UnitKind.LATIN, start, i))
                }
                else -> {
                    val end = (i + Character.charCount(text.codePointAt(i))).coerceAtMost(n)
                    out.add(TextUnit(text.substring(i, end), UnitKind.OTHER, i, end))
                    i = end
                }
            }
        }
        return out
    }

    private fun flattenRomaji(raw: String): FlattenedRomaji {
        val sb = StringBuilder(raw.length)
        val bounds = mutableListOf(true)
        var pending = true
        for (ch in raw) {
            val exp = when (ch.lowercaseChar()) {
                in 'a'..'z', in '0'..'9' -> ch.lowercaseChar().toString()
                'ā', 'â' -> "aa"
                'ī', 'î' -> "ii"
                'ū', 'û' -> "uu"
                'ē', 'ê' -> "ee"
                'ō', 'ô' -> "oo"
                else -> null
            }
            if (exp != null) {
                if (pending && sb.isNotEmpty()) bounds[sb.length] = true
                pending = false
                for (ec in exp) {
                    sb.append(ec)
                    bounds.add(false)
                }
            } else {
                pending = true
            }
        }
        bounds[sb.length] = true
        return FlattenedRomaji(sb.toString(), bounds.toBooleanArray())
    }

    private fun kanaCandidates(rawKana: String): List<String> {
        val hira = buildString(rawKana.length) {
            for (c in rawKana) append(if (c.code in 0x30A1..0x30F6) (c.code - 0x60).toChar() else c)
        }
        if (hira.length >= 2 && hira[0] == 'っ') {
            val base = KANA_ROMAJI[hira.substring(1)] ?: return listOf("")
            return buildList {
                for (cand in base) if (cand.isNotEmpty()) {
                    add(cand[0] + cand)
                    if (cand.startsWith("ch")) add("t$cand")
                    add(cand)
                }
            }.distinct()
        }
        return KANA_ROMAJI[hira].orEmpty()
    }

    private fun alignJapaneseDp(units: List<TextUnit>, roma: FlattenedRomaji): List<RubySegment>? {
        val uCount = units.size
        val rLen = roma.chars.length
        val rStr = roma.chars
        val isBound = roma.isBoundary
        val dp = Array(uCount + 1) { IntArray(rLen + 1) { INF } }
        val prevR = Array(uCount + 1) { IntArray(rLen + 1) { -1 } }
        val miss = Array(uCount + 1) { IntArray(rLen + 1) }
        dp[0][0] = 0

        for (u in 0 until uCount) {
            val unit = units[u]
            val candidates = if (unit.kind == UnitKind.KANA) kanaCandidates(unit.text) else emptyList()
            val latinNorm = if (unit.kind == UnitKind.LATIN) unit.text.filter { it.isLetterOrDigit() }.lowercase() else ""
            for (r in 0..rLen) {
                val baseCost = dp[u][r]
                if (baseCost >= INF) continue
                val baseMiss = miss[u][r]
                fun relax(nextR: Int, addCost: Int, addMiss: Int = 0) {
                    val nc = baseCost + addCost
                    if (nc < dp[u + 1][nextR]) {
                        dp[u + 1][nextR] = nc
                        prevR[u + 1][nextR] = r
                        miss[u + 1][nextR] = baseMiss + addMiss
                    }
                }
                when (unit.kind) {
                    UnitKind.OTHER -> relax(r, 0)
                    UnitKind.KANA -> {
                        var matched = false
                        val startPen = if (isBound[r]) 0 else 1
                        for ((idx, cand) in candidates.withIndex()) {
                            if (cand.isEmpty()) {
                                val cost = if (unit.text == "ー" || unit.text == "っ" || unit.text == "ッ") 2 else 14
                                relax(r, cost)
                                matched = true
                            } else if (r + cand.length <= rLen && rStr.regionMatches(r, cand, 0, cand.length)) {
                                val endPen = if (isBound[r + cand.length]) 0 else 1
                                relax(r + cand.length, startPen + (if (idx == 0) 0 else 1) + endPen)
                                matched = true
                            }
                        }
                        if (!matched || unit.text == "ー") {
                            for (len in 0..minOf(4, rLen - r)) {
                                relax(r + len, 18 + len * 3 + if (isBound[r + len]) 0 else 4, 1)
                            }
                        }
                    }
                    UnitKind.KANJI -> {
                        val kLen = unit.text.length
                        val startPen = if (isBound[r]) 0 else 8
                        val expected = kLen * 2.6f
                        for (len in 1..minOf(rLen - r, maxOf(7, kLen * 6))) {
                            val endPen = if (isBound[r + len]) 0 else 10
                            relax(r + len, startPen + endPen + (abs(len - expected) * 1.2f).toInt())
                        }
                    }
                    UnitKind.LATIN -> {
                        val matches = latinNorm.isNotEmpty() &&
                            r + latinNorm.length <= rLen &&
                            rStr.regionMatches(r, latinNorm, 0, latinNorm.length)
                        if (matches) {
                            val startPen = if (isBound[r]) 0 else 2
                            val endPen = if (isBound[r + latinNorm.length]) 0 else 2
                            relax(r + latinNorm.length, startPen + endPen)
                        }
                        relax(r, 4)
                    }
                }
            }
        }

        var bestEndR = rLen
        var bestScore = dp[uCount][rLen]
        for (r in (rLen - minOf(4, rLen)) until rLen) {
            val s = dp[uCount][r] + (rLen - r) * 12
            if (s < bestScore) {
                bestScore = s
                bestEndR = r
            }
        }
        val kanaCount = units.count { it.kind == UnitKind.KANA }
        val maxAllowedScore = kanaCount * 12 + units.count { it.kind == UnitKind.KANJI } * 20 + 25
        if (
            bestScore >= INF ||
            (kanaCount >= 3 && miss[uCount][bestEndR].toFloat() / kanaCount > 0.30f) ||
            (kanaCount > 0 && bestScore > maxAllowedScore)
        ) {
            return null
        }

        val ranges = arrayOfNulls<IntRange>(uCount)
        var curR = bestEndR
        for (u in uCount downTo 1) {
            val p = prevR[u][curR]
            if (p < 0) return null
            ranges[u - 1] = p until curR
            curR = p
        }
        return units.mapIndexed { idx, unit ->
            val range = ranges[idx] ?: return null
            val slice = if (range.first <= range.last) rStr.substring(range.first, range.last + 1) else ""
            val ruby = if (unit.kind == UnitKind.KANJI || unit.kind == UnitKind.KANA) {
                slice.takeIf { it.isNotEmpty() }
            } else {
                null
            }
            RubySegment(
                text = unit.text,
                ruby = ruby,
                charStart = unit.charStart,
                charEnd = unit.charEnd,
            )
        }.takeIf { list -> list.any { it.ruby != null } }
    }

    private fun isKana(c: Char) = c.code in 0x3041..0x3096 || c.code in 0x30A1..0x30FA || c == 'ー'
    private fun isKanji(c: Char) = c.code in 0x4E00..0x9FFF || c.code in 0x3400..0x4DBF || c == '々'
    private fun isHangul(c: Char) = c.code in 0xAC00..0xD7AF
}
