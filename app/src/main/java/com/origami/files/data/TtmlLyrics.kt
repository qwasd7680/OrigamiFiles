package com.origami.files.data

import java.io.StringReader
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

internal object TtmlLyrics {
    private val paragraph = Regex("""<(?:[\w-]+:)?p\b""", RegexOption.IGNORE_CASE)
    private val timing = Regex("""\bbegin\s*=\s*["']""", RegexOption.IGNORE_CASE)
    private val translationTrack = Regex("""(?:role\s*=\s*["'](?:x-)?translation["']|<(?:[\w-]+:)?translation\b)""", RegexOption.IGNORE_CASE)
    private val romanTrack = Regex("""(?:role\s*=\s*["'](?:x-roman|x-romaji|x-phonetic|roman|romanization|transliteration)["']|<(?:[\w-]+:)?transliteration\b)""", RegexOption.IGNORE_CASE)

    fun hasTimedParagraph(raw: String) = paragraph.containsMatchIn(raw) && timing.containsMatchIn(raw)
    fun hasTranslationTrack(raw: String) = translationTrack.containsMatchIn(raw)
    fun hasRomanizationTrack(raw: String) = romanTrack.containsMatchIn(raw)

    private val translationRoles = setOf("translation", "x-translation")
    private val romanRoles = setOf("romanization", "transliteration", "x-roman", "x-romaji", "x-phonetic", "roman")
    private val ignoredRoles = setOf("x-bg", "background", "x-rt", "x-rt-before", "x-rt-after")
    private val spaces = Regex("""\s+""")
    private val forbidden = Regex("""<!\s*(DOCTYPE|ENTITY)\b""", RegexOption.IGNORE_CASE)

    private val Element.tag get() = tagName.substringAfter(':').lowercase()
    private fun Element.attr(vararg names: String): String? {
        for (i in 0 until attributes.length) {
            val a = attributes.item(i)
            if (a.nodeName.substringAfter(':').lowercase() in names) return a.nodeValue.trim().ifEmpty { null }
        }
        return null
    }

    private val Element.role get() = attr("role")?.lowercase().orEmpty()
    private fun Element.time(name: String) = LyricsParser.parseTtmlTimeMs(attr(name))
    private fun Element.end(start: Long) = time("end") ?: time("dur")?.let { start + it }

    private fun Element.language(): String {
        var el: Element? = this
        // The song language on <tt> describes the original, not an unlabelled translation.
        while (el != null && el.tag != "tt") {
            val lang = el.attr("lang", "language")
            if (lang != null) return Locale.forLanguageTag(lang.replace('_', '-')).toLanguageTag()
            el = el.parentNode as? Element
        }
        return "und"
    }

    private class Secondary {
        val translations = linkedMapOf<String, String>()
        var roman: String? = null

        fun add(el: Element, isRoman: Boolean) {
            val text = el.textContent.replace(spaces, " ").trim().ifEmpty { return }
            if (isRoman) {
                if (roman == null) roman = text
            } else {
                translations.putIfAbsent(el.language(), text)
            }
        }
    }

    private val builderFactory: ThreadLocal<javax.xml.parsers.DocumentBuilder> = ThreadLocal.withInitial {
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> InputSource(StringReader("")) }
            setErrorHandler(DefaultHandler())
        }
    }

    fun parse(raw: String, label: String): ParsedLyrics {
        val empty = ParsedLyrics(emptyList(), false, label)
        if (forbidden.containsMatchIn(raw)) return empty
        return try {
            // Some sidecars use ttm:role / itunes:key without declaring the prefix.
            val builder = requireNotNull(builderFactory.get())
            builder.reset()
            builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
            builder.setErrorHandler(DefaultHandler())
            val xml = if (raw.startsWith("<p ", true)) "<tt>$raw</tt>" else raw
            val document = builder.parse(InputSource(StringReader(xml)))
            val elements = document.getElementsByTagName("*")
            val paragraphs = mutableListOf<Element>()
            val people = linkedSetOf<String>()
            val groups = mutableSetOf("v1000")
            val linked = mutableMapOf<String, Secondary>()
            val timed = mutableMapOf<Long, Secondary>()
            for (i in 0 until elements.length) {
                val el = elements.item(i) as Element
                when (el.tag) {
                    "agent" -> {
                        val id = el.attr("id") ?: continue
                        if (el.attr("type") == "group") groups.add(id) else people.add(id)
                    }
                    "text" -> {
                        val key = el.attr("for")?.removePrefix("#") ?: continue
                        val parent = (el.parentNode as? Element)?.tag
                        if (parent == "translation" || parent == "transliteration") {
                            linked.getOrPut(key) { Secondary() }.add(el, parent == "transliteration")
                        }
                    }
                    "p" -> when (el.role) {
                        in ignoredRoles -> continue
                        in translationRoles, in romanRoles -> {
                            val key = el.attr("for")?.removePrefix("#")
                            val track = if (key != null) linked.getOrPut(key) { Secondary() }
                                else timed.getOrPut(el.time("begin") ?: continue) { Secondary() }
                            track.add(el, el.role in romanRoles)
                        }
                        else -> paragraphs.add(el)
                    }
                }
            }
            val agents = paragraphs.mapNotNull { it.attr("agent") }.toSet() - groups
            val order = (people + agents).filter { it in agents }
            val right = if ("v1" in agents && "v2" in agents) setOf("v2")
                else order.filterIndexed { i, _ -> i % 2 == 1 }.toSet()
            val lines = paragraphs.mapNotNull { p ->
                val key = p.attr("key") ?: p.attr("id")
                val alignment = if (p.attr("agent") in right) LyricAlignment.END else LyricAlignment.START
                parseLine(p, linked[key], timed[p.time("begin")], alignment)
            }.sortedBy { it.timeMs }
            ParsedLyrics(lines, lines.isNotEmpty(), label)
        } catch (_: Exception) {
            empty
        }
    }

    private data class Segment(val start: Long, val end: Long?, val text: StringBuilder = StringBuilder())

    private fun parseLine(p: Element, linked: Secondary?, timed: Secondary?, alignment: LyricAlignment): LyricLine? {
        val inline = Secondary()
        val segments = mutableListOf<Segment>()
        val prefix = StringBuilder()
        fun collect(node: Node, depth: Int) {
            if (depth > 48) return
            var child = node.firstChild
            while (child != null) {
                val current = child
                child = current.nextSibling
                val text = segments.lastOrNull()?.text ?: prefix
                if (current is Element) {
                    val role = current.role
                    when {
                        role in ignoredRoles -> Unit
                        role in translationRoles || role in romanRoles -> inline.add(current, role in romanRoles)
                        current.tag == "br" -> text.append('\n')
                        else -> {
                            val start = current.time("begin")
                            if (start != null) segments += Segment(start, current.end(start))
                            collect(current, depth + 1)
                        }
                    }
                } else if (current.nodeType == Node.TEXT_NODE || current.nodeType == Node.CDATA_SECTION_NODE) {
                    val value = current.nodeValue
                    if (!value.isBlank() || '\n' !in value) {
                        text.append(value.replace(spaces, " "))
                    } else if (segments.isNotEmpty() && text.isNotEmpty() && !text.last().isWhitespace()) {
                        text.append(' ')
                    }
                }
            }
        }
        collect(p, 0)
        val pBegin = p.time("begin")
        val start = pBegin ?: segments.firstOrNull()?.start ?: return null
        val pEnd = p.end(start)
        if (segments.isNotEmpty()) segments.first().text.insert(0, prefix)
        val parts = segments.filter { it.text.isNotEmpty() }
        val words = parts.mapIndexedNotNull { index, segment ->
            var text = segment.text.toString()
            if (index == 0) text = text.trimStart()
            if (index == parts.lastIndex) text = text.trimEnd()
            if (text.isEmpty()) return@mapIndexedNotNull null
            val stop = segment.end ?: parts.getOrNull(index + 1)?.start ?: pEnd ?: (segment.start + 600)
            LyricWord(text, segment.start, stop.coerceAtLeast(segment.start + 1))
        }
        val text = if (words.isEmpty()) prefix.toString().trim() else words.joinToString("") { it.text }
        if (text.isBlank()) return null
        val translations = buildMap {
            timed?.let { putAll(it.translations) }
            linked?.let { putAll(it.translations) }
            putAll(inline.translations)
        }
        // Align timed word-by-word lines to actual vocal span bounds so an early <p begin>
        // (common in AMLL / Apple Music duets) never hijacks and cuts off the previous line mid-sweep.
        val effectiveStart = words.minOfOrNull { it.startMs } ?: start
        val effectiveEnd = words.maxOfOrNull { it.endMs } ?: pEnd
        return LyricLine(
            timeMs = effectiveStart, text = text, endTimeMs = effectiveEnd,
            words = words, alignment = alignment, translations = translations,
            translation = translations.values.firstOrNull(),
            romanization = inline.roman ?: linked?.roman ?: timed?.roman,
        )
    }
}
