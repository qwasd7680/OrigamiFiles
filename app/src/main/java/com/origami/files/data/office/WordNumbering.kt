package com.origami.files.data.office

import com.origami.files.data.office.OfficeXmlUtils.attr
import com.origami.files.data.office.OfficeXmlUtils.childElements
import com.origami.files.data.office.OfficeXmlUtils.firstChildElement
import org.w3c.dom.Element

/** Numbering definitions and counters are scoped to a document part, not the whole application. */
internal class WordNumbering(root: Element?) {
    private data class Level(val start: Int, val format: String, val pattern: String)
    private val levels = mutableMapOf<String, Map<Int, Level>>()

    init {
        val definitions = mutableMapOf<String, Map<Int, Level>>()
        for (definition in root?.childElements("abstractNum").orEmpty()) {
            val id = definition.attr("abstractNumId") ?: continue
            definitions[id] = definition.childElements("lvl").associate { level ->
                val index = level.attr("ilvl")?.toIntOrNull()?.coerceIn(0, 8) ?: 0
                index to Level(
                    level.firstChildElement("start")?.attr("val")?.toIntOrNull() ?: 1,
                    level.firstChildElement("numFmt")?.attr("val") ?: "bullet",
                    level.firstChildElement("lvlText")?.attr("val")?.take(128) ?: "%${index + 1}.",
                )
            }
        }
        for (num in root?.childElements("num").orEmpty()) {
            val id = num.attr("numId") ?: continue
            val spec = definitions[num.firstChildElement("abstractNumId")?.attr("val")]?.toMutableMap() ?: continue
            for (change in num.childElements("lvlOverride")) {
                val index = change.attr("ilvl")?.toIntOrNull() ?: continue
                val start = change.firstChildElement("startOverride")?.attr("val")?.toIntOrNull() ?: continue
                spec[index] = spec[index]?.copy(start = start) ?: continue
            }
            levels[id] = spec
        }
    }

    fun next(id: String, depth: Int, counts: MutableMap<String, Int>): String? {
        val level = levels[id]?.get(depth)
        if (level?.format == "none") return null
        if (level == null || level.format == "bullet") return listOf("•", "◦", "▪")[depth.coerceAtLeast(0) % 3]
        val key = "$id:$depth"
        counts[key] = counts[key]?.plus(1) ?: level.start
        for (i in depth + 1..8) counts.remove("$id:$i")
        var marker = level.pattern
        for ((i, spec) in levels[id].orEmpty()) {
            val value = counts["$id:$i"] ?: spec.start
            val text = when (spec.format) {
                "chineseCounting", "chineseCountingThousand", "ideographTraditional" -> chineseNumber(value)
                "decimalZero" -> value.toString().padStart(2, '0')
                else -> formatPageNumber(value, spec.format)
            }
            marker = marker.replace("%${i + 1}", text)
        }
        return marker
    }

    private fun chineseNumber(n: Int): String {
        if (n !in 1..9999) return n.toString()
        val digits = "零一二三四五六七八九"
        var zero = false
        return buildString {
            for ((i, divisor) in listOf(1000, 100, 10, 1).withIndex()) {
                val digit = (n / divisor) % 10
                if (digit == 0) {
                    zero = isNotEmpty()
                } else {
                    if (zero) append('零')
                    if (digit != 1 || divisor != 10 || isNotEmpty()) append(digits[digit])
                    if (divisor > 1) append("千百十"[i])
                    zero = false
                }
            }
        }
    }
}
