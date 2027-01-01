package com.origami.files.data.office

import java.text.Normalizer
import java.util.Locale

/** Font advances in em units. The Android implementation can shape runs for device-specific faces. */
internal fun interface WordMetrics {
    fun advance(code: Int, style: DocRun): Float
    fun advances(style: DocRun): FloatArray? = null
    fun lineHeight(style: DocRun): Float = WordFontMetrics.lineHeight(style)
}

internal fun wordFontId(name: String?): String {
    val id = name?.trim()?.removePrefix("@")?.lowercase(Locale.ROOT)?.replace(" ", "").orEmpty()
    return when (id) {
        "宋体", "新宋体", "nsimsun", "宋体-简", "simsun-extb", "宋体-extb" -> "simsun"
        "仿宋", "仿宋_gb2312", "fangsong_gb2312" -> "fangsong"
        "楷体", "楷体_gb2312", "kaiti_gb2312" -> "kaiti"
        "华文宋体" -> "stsong"
        "华文中宋" -> "stzhongsong"
        "华文仿宋" -> "stfangsong"
        "华文楷体" -> "stkaiti"
        "华文细黑" -> "stxihei"
        "幼圆" -> "youyuan"
        "隶书" -> "lisu"
        "黑体" -> "simhei"
        "微软雅黑", "微軟雅黑" -> "microsoftyahei"
        "微软雅黑light", "微軟雅黑light" -> "microsoftyaheilight"
        "微軟正黑體", "微软正黑体", "microsoftjhengheiui" -> "microsoftjhenghei"
        "微軟正黑體light", "微软正黑体light" -> "microsoftjhengheilight"
        "等线" -> "dengxian"
        "等线light" -> "dengxianlight"
        "ｍｓ明朝", "ms明朝" -> "msmincho"
        "ｍｓｐ明朝" -> "mspmincho"
        "ｍｓゴシック" -> "msgothic"
        "ｍｓｐゴシック" -> "mspgothic"
        "游ゴシック" -> "yugothic"
        "游明朝" -> "yumincho"
        "맑은고딕" -> "malgungothic"
        "timesnewromanpsmt" -> "timesnewroman"
        "arialmt" -> "arial"
        else -> id
    }
}

// Match layout metrics more broadly than the identity of a physical embedded font.
internal fun wordMetricId(id: String): String = when (id) {
    "microsoftyaheiui" -> "microsoftyahei"
    "msmincho", "mspmincho", "mspgothic" -> "msgothic"
    "yumincho" -> "yugothic"
    "times", "tinos", "liberationserif" -> "timesnewroman"
    "helvetica", "arimo", "liberationsans" -> "arial"
    "courier", "cousine", "liberationmono" -> "couriernew"
    "carlito" -> "calibri"
    "caladea" -> "cambria"
    else -> id
}

internal fun DocRun.faceStyle(): Int = (if (bold) 1 else 0) or (if (italic) 2 else 0)

internal fun DocRun.kernEnabled(): Boolean =
    kernFromPt != null && kernFromPt > 0f && (fontSizeSp ?: 12f) >= kernFromPt

/** Desktop measurements of letter pairs, used only for runs with pair positioning enabled. */
private object WordPairs {
    private val families = mutableMapOf<String, Array<ShortArray?>>()
    private const val BASE = 32
    private const val RANGE = 95

    init {
        // Each entry is two printable ASCII characters ('_' represents space) and a
        // signed difference in 1/4096 em. No glyph outlines are needed for layout.
        javaClass.getResourceAsStream("/word/pairs.txt")?.bufferedReader()?.useLines { lines ->
            for (line in lines) {
                val items = line.split(' ')
                val values = ShortArray(RANGE * RANGE)
                for (i in 2 until items.size) {
                    val item = items[i]
                    val a = if (item[0] == '_') ' ' else item[0]
                    val b = if (item[1] == '_') ' ' else item[1]
                    values[(a.code - BASE) * RANGE + b.code - BASE] = item.substring(2).toShort()
                }
                families.getOrPut(items[0]) { arrayOfNulls(4) }[items[1].toInt()] = values
            }
        }
    }

    fun apply(run: DocRun, widths: FloatArray) {
        val table = families[wordMetricId(wordFontId(run.fontFamily))]?.get(run.faceStyle()) ?: return
        for (i in 1 until run.text.length) {
            val a = run.text[i - 1].code - BASE
            val b = run.text[i].code - BASE
            if (a in 0 until RANGE && b in 0 until RANGE) {
                widths[i - 1] += table[a * RANGE + b] / 4096f
            }
        }
    }
}

internal object WordFontMetrics : WordMetrics {
    private class Face(val line: Float, val average: Float, val advances: IntArray)
    private val indexes = HashMap<Int, Int>()
    private val families = mutableMapOf<String, Array<Face?>>()

    init {
        // In 1/4096 em. First line: Unicode scalars. Rows: family, style, line pitch,
        // average character width (OS/2 xAvgCharWidth), then the individual advances.
        javaClass.getResourceAsStream("/word/advances.txt")?.bufferedReader()?.use { input ->
            input.readLine().split(' ').forEachIndexed { i, code -> indexes[code.toInt()] = i }
            input.forEachLine { line ->
                val parts = line.split(' ')
                val entries = families.getOrPut(parts[0]) { arrayOfNulls(4) }
                entries[parts[1].toInt()] = Face(parts[2].toFloat() / 4096f, parts[3].toFloat() / 4096f,
                    IntArray(indexes.size) { parts[it + 4].toInt() })
            }
        }
    }

    fun known(id: String) = wordMetricId(id) in families

    /** Other scripts and shaping-dependent runs should use the device shaper. */
    fun covers(text: String): Boolean = text.all { c ->
        c.code < 0x250 || c.code in 0x300..0x36f || c.code in 0x2e80..0x9fff ||
            c.code in 0xac00..0xd7af || c.code in 0xf900..0xfaff ||
            c.code in 0xff01..0xff60 || c.code in 0x2000..0x206f || indexes.containsKey(c.code)
    }

    private fun face(run: DocRun): Face? {
        val variants = families[wordMetricId(wordFontId(run.fontFamily))] ?: return null
        return variants[run.faceStyle()] ?: variants[0]
    }

    override fun lineHeight(style: DocRun): Float = face(style)?.line ?: when {
        (style.fontSizeSp ?: 0f) >= 32f -> 1.5f
        else -> 1.2f
    }

    fun halfAverage(style: DocRun): Float? = face(style)?.average?.times(.5f)

    private fun width(face: Face?, code: Int): Float {
        when (code) {
            0x2000, 0x2002, 0x2007 -> return .5f
            0x2001, 0x2003 -> return 1f
            0x2004 -> return 1f / 3f
            0x2005, 0x2008 -> return .25f
            0x2006 -> return 1f / 6f
            0x2009, 0x202f -> return .2f
            0x200a -> return .1f
        }
        if (face != null) {
            val index = indexes[code]
            if (index != null) {
                val width = face.advances[index]
                if (width > 0) return width / 4096f
            }
            if (code in 0x100..0x24f) {
                val base = Normalizer.normalize(code.toChar().toString(), Normalizer.Form.NFD)[0].code
                if (base in 32..126) return width(face, base)
            }
        }
        return when {
            code >= 0x2e80 || code in 0x2000..0x20ff -> 1f
            code.toChar() in '0'..'9' -> .507f
            code.toChar() in " !'.,:;ilI|" -> .25f
            code.toChar() in "mMW@" -> .85f
            code.toChar() in "frt()[]" -> .35f
            code.toChar().isUpperCase() -> .62f
            else -> .5f
        }
    }

    override fun advance(code: Int, style: DocRun): Float = width(face(style), code)

    override fun advances(style: DocRun): FloatArray {
        val values = FloatArray(style.text.length)
        val profile = face(style)
        var i = 0
        while (i < style.text.length) {
            val code = style.text.codePointAt(i)
            values[i] = width(profile, code)
            i += Character.charCount(code)
        }
        if (style.kernEnabled() && style.text.length > 1 && style.text.any { it in 'A'..'Z' || it in 'a'..'z' }) {
            WordPairs.apply(style, values)
        }
        return values
    }
}

internal val standardWordMetrics: WordMetrics = WordFontMetrics
