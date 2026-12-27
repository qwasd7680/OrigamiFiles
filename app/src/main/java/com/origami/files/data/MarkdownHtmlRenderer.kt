package com.origami.files.data

import java.io.File
import java.net.URLDecoder
import java.util.Base64
import java.util.Locale

/** Color palette for [MarkdownHtmlRenderer], populated from the active Material 3 theme. */
data class MarkdownThemeColors(
    val isDark: Boolean,
    val surfaceBg: String,
    val cardBg: String,
    val textPrimary: String,
    val textMuted: String,
    val accent: String,
    val border: String,
    val codeBg: String,
    val codeText: String,
    val blockquoteBg: String,
    val tableHeaderBg: String,
    val tableStripeBg: String,
    val keywordColor: String,
    val stringColor: String,
    val commentColor: String,
    val numberColor: String,
) {
    companion object {
        fun defaults(isDark: Boolean): MarkdownThemeColors = if (isDark) {
            MarkdownThemeColors(
                isDark = true,
                surfaceBg = "#141418",
                cardBg = "#1C1C22",
                textPrimary = "#ECECEF",
                textMuted = "#9E9EAA",
                accent = "#8AB4F8",
                border = "#32323D",
                codeBg = "#23232B",
                codeText = "#E6E6EE",
                blockquoteBg = "#1F222C",
                tableHeaderBg = "#252734",
                tableStripeBg = "#191A21",
                keywordColor = "#C586C0",
                stringColor = "#CE9178",
                commentColor = "#6A9955",
                numberColor = "#B5CEA8",
            )
        } else {
            MarkdownThemeColors(
                isDark = false,
                surfaceBg = "#F8F9FB",
                cardBg = "#FFFFFF",
                textPrimary = "#1F2329",
                textMuted = "#5F6672",
                accent = "#1A56DB",
                border = "#D8DEE6",
                codeBg = "#F2F4F8",
                codeText = "#24292F",
                blockquoteBg = "#F4F6FA",
                tableHeaderBg = "#EEF2F7",
                tableStripeBg = "#F9FAFC",
                keywordColor = "#7C3AED",
                stringColor = "#047857",
                commentColor = "#6B7280",
                numberColor = "#B45309",
            )
        }
    }
}

/** Pure-Kotlin GFM parser and self-contained zero-JS, zero-network HTML/CSS renderer. */
object MarkdownHtmlRenderer {
    private val MARKDOWN_EXTENSIONS = setOf("md", "markdown", "mkd", "mdown", "mdx")
    private const val MAX_INLINE_IMAGE_BYTES = 4 * 1024 * 1024
    private const val MAX_SVG_IMAGE_BYTES = 256 * 1024
    private const val MAX_TOTAL_IMAGE_BYTES = 16 * 1024 * 1024
    private const val MAX_DATA_URI_CHARS = 2 * 1024 * 1024
    private const val MAX_RECURSION_DEPTH = 64
    const val VIRTUAL_HOST = "local.origami.invalid"
    const val VIRTUAL_BASE_URL = "https://$VIRTUAL_HOST/"
    const val VIRTUAL_IMAGE_PREFIX = "${VIRTUAL_BASE_URL}img/"

    private val BASE64_PAYLOAD_REGEX = Regex("^[A-Za-z0-9+/=]+$")
    private val REF_DEF_REGEX = Regex("^ {0,3}\\[([^\\]]+)]:\\s*<?([^\\s>]+)>?(?:\\s+(?:\"([^\"]*)\"|'([^']*)'|\\(([^)]*)\\)))?\\s*$")
    private val ATX_HEADING_REGEX = Regex("^ {0,3}(#{1,6})(?:[ \\t]+(.*?))?(?:[ \\t]+#+)?[ \\t]*$")
    private val SETEXT_H1_REGEX = Regex("^ {0,3}=+\\s*$")
    private val SETEXT_H2_REGEX = Regex("^ {0,3}-+\\s*$")
    private val ORDERED_LIST_REGEX = Regex("^(\\s*)(\\d{1,9})([.)])\\s+(.*)$")
    private val UNORDERED_LIST_REGEX = Regex("^(\\s*)([-*+])\\s+(.*)$")
    private val TASK_PREFIX_REGEX = Regex("^\\[([ xX])]\\s+(.*)$")
    private val CALLOUT_REGEX = Regex("^\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)]\\s*$", RegexOption.IGNORE_CASE)
    private val HEADING_STRIP_REGEX = Regex("[^\\p{L}\\p{N}\\s-]")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val TABLE_DELIM_REGEX = Regex("^:?-{1,}:?$")
    private val EMAIL_AUTOLINK_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
    private val SLASH_COMMENT_LANGS = setOf(
        "kt", "kotlin", "kts", "java", "js", "javascript", "ts", "typescript",
        "jsx", "tsx", "c", "cpp", "cc", "h", "rs", "rust", "go", "dart", "swift", "css", "scss",
    )
    private val HASH_COMMENT_LANGS = setOf(
        "py", "python", "sh", "bash", "zsh", "shell", "yaml", "yml", "toml", "properties", "rb", "ruby",
    )
    private val URL_STOP_CHARS = charArrayOf('<', '>', '"', '\'')
    private val URL_TRAIL_CHARS = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']')
    private val ESCAPABLE_CHARS = setOf(
        '\\', '`', '*', '_', '{', '}', '[', ']', '(', ')', '#', '+', '-', '.', '!', '~', '|', '<', '>',
    )
    private val CODE_KEYWORDS = setOf(
        "fun", "val", "var", "class", "object", "interface", "enum", "data", "sealed", "when", "if", "else",
        "for", "while", "do", "return", "break", "continue", "import", "package", "private", "public",
        "internal", "protected", "override", "suspend", "inline", "null", "true", "false", "this", "super",
        "try", "catch", "finally", "throw", "in", "is", "as", "by", "def", "from", "lambda", "async", "await",
        "function", "const", "let", "export", "default", "new", "void", "int", "long", "float", "double",
        "bool", "boolean", "string", "String", "Int", "Long", "Boolean", "Unit", "struct", "impl", "fn",
        "mut", "pub", "use", "match", "static", "final", "SELECT", "FROM", "WHERE", "INSERT", "UPDATE",
        "DELETE", "JOIN", "CREATE", "TABLE", "AND", "OR", "NOT", "NULL", "None", "True", "False", "self",
    )

    data class LocalImageResource(
        val file: File,
        val mimeType: String,
    )

    data class RenderedMarkdown(
        val html: String,
        val localImages: Map<String, LocalImageResource>,
    )

    private data class RefDef(
        val url: String,
        val title: String?,
    )

    private data class ListItemInfo(
        val indent: Int,
        val ordered: Boolean,
        val startNumber: Int,
        val content: String,
    )

    private data class ParsedLink(
        val label: String,
        val url: String,
        val title: String?,
        val nextIndex: Int,
    )

    private class RenderContext(
        val theme: MarkdownThemeColors,
        val baseDirectory: File?,
        val referenceDefinitions: Map<String, RefDef>,
        val useVirtualImageUrls: Boolean,
    ) {
        private val usedSlugs = mutableMapOf<String, Int>()
        private val pathToImageId = mutableMapOf<String, String>()
        val localImages = linkedMapOf<String, LocalImageResource>()
        var totalInlinedImageBytes: Int = 0

        fun registerLocalImage(file: File, mimeType: String): String {
            pathToImageId[file.path]?.let { return "$VIRTUAL_IMAGE_PREFIX$it" }
            val id = "${localImages.size}"
            pathToImageId[file.path] = id
            localImages[id] = LocalImageResource(file = file, mimeType = mimeType)
            return "$VIRTUAL_IMAGE_PREFIX$id"
        }

        fun nextHeadingId(rawText: String): String {
            val base = rawText.lowercase(Locale.ROOT)
                .replace(HEADING_STRIP_REGEX, "")
                .trim()
                .replace(WHITESPACE_REGEX, "-")
                .ifEmpty { "section" }
            val count = usedSlugs.getOrDefault(base, 0)
            usedSlugs[base] = count + 1
            return if (count == 0) base else "$base-$count"
        }
    }

    fun isMarkdownExtension(extension: String): Boolean = extension.lowercase(Locale.ROOT) in MARKDOWN_EXTENSIONS

    /** Renders Markdown to a self-contained HTML string, inlining local images as Base64 data URIs. */
    fun render(
        markdown: String,
        theme: MarkdownThemeColors = MarkdownThemeColors.defaults(isDark = false),
        fontScale: Float = 1.0f,
        baseDirectory: File? = null,
    ): String = renderInternal(
        markdown = markdown,
        theme = theme,
        fontScale = fontScale,
        baseDirectory = baseDirectory,
        useVirtualImageUrls = false,
    ).html

    /** Renders Markdown with virtual local image URLs ([VIRTUAL_IMAGE_PREFIX]) for WebView interception. */
    fun renderDocument(
        markdown: String,
        theme: MarkdownThemeColors = MarkdownThemeColors.defaults(isDark = false),
        fontScale: Float = 1.0f,
        baseDirectory: File? = null,
    ): RenderedMarkdown = renderInternal(
        markdown = markdown,
        theme = theme,
        fontScale = fontScale,
        baseDirectory = baseDirectory,
        useVirtualImageUrls = true,
    )

    private fun renderInternal(
        markdown: String,
        theme: MarkdownThemeColors,
        fontScale: Float,
        baseDirectory: File?,
        useVirtualImageUrls: Boolean,
    ): RenderedMarkdown {
        val normalizedLines = markdown.replace("\r\n", "\n").replace("\r", "\n").split('\n')
        val (frontMatter, afterFm) = extractFrontMatter(normalizedLines)
        val (refDefs, contentLines) = extractReferenceDefinitions(afterFm)
        val ctx = RenderContext(
            theme = theme,
            baseDirectory = baseDirectory?.let { runCatching { it.canonicalFile }.getOrNull() },
            referenceDefinitions = refDefs,
            useVirtualImageUrls = useVirtualImageUrls,
        )
        val bodyHtml = buildString(maxOf(1024, markdown.length * 2)) {
            if (!frontMatter.isNullOrEmpty()) {
                append("<div class=\"front-matter\"><table>")
                frontMatter.forEach { (k, v) ->
                    append("<tr><th>${escapeHtml(k)}</th><td>${escapeHtml(v)}</td></tr>")
                }
                append("</table></div>")
            }
            renderBlocks(contentLines, ctx, this)
        }
        return RenderedMarkdown(
            html = buildDocumentHtml(bodyHtml, theme, fontScale.coerceIn(0.75f, 1.8f)),
            localImages = ctx.localImages.toMap(),
        )
    }

    private fun extractFrontMatter(lines: List<String>): Pair<List<Pair<String, String>>?, List<String>> {
        if (lines.size < 3 || lines[0].trim() != "---") return null to lines
        val end = (1..minOf(lines.lastIndex, 60))
            .firstOrNull { lines[it].trim().let { t -> t == "---" || t == "..." } }
            ?: -1
        if (end <= 1) return null to lines
        val entries = mutableListOf<Pair<String, String>>()
        for (i in 1 until end) {
            val line = lines[i].trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val colon = line.indexOf(':')
            if (colon <= 0) return null to lines
            val key = line.substring(0, colon).trim()
            if (key.isNotEmpty()) entries.add(key to line.substring(colon + 1).trim().trim('"', '\''))
        }
        return if (entries.isEmpty()) null to lines else entries to lines.subList(end + 1, lines.size)
    }

    private fun parseFenceOpen(line: String): Triple<Char, Int, String>? {
        val t = line.trimStart()
        if (line.length - t.length > 3 || t.length < 3) return null
        val ch = t[0]
        if (ch != '`' && ch != '~') return null
        val len = t.takeWhile { it == ch }.length
        if (len < 3) return null
        val info = t.substring(len).trim()
        if (ch == '`' && info.contains('`')) return null
        return Triple(ch, len, info.split(WHITESPACE_REGEX).firstOrNull().orEmpty())
    }

    private fun isFenceClose(line: String, ch: Char, len: Int): Boolean {
        val t = line.trimStart()
        if (line.length - t.length > 3 || t.length < len) return false
        val end = t.trimEnd()
        return end.length >= len && end.all { it == ch }
    }

    private fun extractReferenceDefinitions(lines: List<String>): Pair<Map<String, RefDef>, List<String>> {
        val defs = mutableMapOf<String, RefDef>()
        val kept = ArrayList<String>(lines.size)
        var fence: Pair<Char, Int>? = null
        for (line in lines) {
            val activeFence = fence
            if (activeFence == null) {
                parseFenceOpen(line)?.let {
                    fence = it.first to it.second
                    kept.add(line)
                    continue
                }
            } else {
                if (isFenceClose(line, activeFence.first, activeFence.second)) {
                    fence = null
                }
                kept.add(line)
                continue
            }
            val m = REF_DEF_REGEX.matchEntire(line)
            if (m != null) {
                val label = m.groupValues[1].trim().lowercase(Locale.ROOT)
                val title = m.groupValues[3]
                    .ifEmpty { m.groupValues[4].ifEmpty { m.groupValues[5] } }
                    .ifEmpty { null }
                defs.putIfAbsent(label, RefDef(url = m.groupValues[2].trim(), title = title))
            } else {
                kept.add(line)
            }
        }
        return defs to kept
    }

    private fun isThematicBreak(line: String): Boolean {
        var i = 0
        var leading = 0
        while (i < line.length && line[i] == ' ') {
            leading++
            i++
        }
        if (leading > 3 || i >= line.length) return false
        val ch = line[i]
        if (ch != '*' && ch != '-' && ch != '_') return false
        var count = 0
        while (i < line.length) {
            when (line[i++]) {
                ch -> count++
                ' ', '\t' -> Unit
                else -> return false
            }
        }
        return count >= 3
    }

    private fun appendHeading(level: Int, raw: String, ctx: RenderContext, out: StringBuilder) {
        out.append("<h$level id=\"${escapeHtml(ctx.nextHeadingId(raw))}\">${renderInline(raw, ctx)}</h$level>")
    }

    private fun renderBlocks(lines: List<String>, ctx: RenderContext, out: StringBuilder, depth: Int = 0) {
        if (depth >= MAX_RECURSION_DEPTH) {
            lines.filter(String::isNotBlank).forEach { out.append("<p>${escapeHtml(it)}</p>") }
            return
        }
        var i = 0
        val n = lines.size
        while (i < n) {
            val line = lines[i]
            if (line.isBlank()) {
                i++
                continue
            }
            parseFenceOpen(line)?.let { (ch, len, lang) ->
                val codeLines = mutableListOf<String>()
                i++
                while (i < n) {
                    if (isFenceClose(lines[i], ch, len)) {
                        i++
                        break
                    }
                    codeLines.add(lines[i++])
                }
                appendCodeBlock(codeLines, lang, out)
                continue
            }
            ATX_HEADING_REGEX.matchEntire(line)?.let {
                appendHeading(it.groupValues[1].length, it.groupValues[2].trim(), ctx, out)
                i++
                continue
            }
            if (isThematicBreak(line)) {
                out.append("<hr/>")
                i++
                continue
            }
            val lineTrim = line.trimStart()
            if (lineTrim.startsWith(">") && line.length - lineTrim.length <= 3) {
                val quoteLines = mutableListOf<String>()
                while (i < n) {
                    val cur = lines[i]
                    val t = cur.trimStart()
                    if (t.startsWith(">") && cur.length - t.length <= 3) {
                        quoteLines.add(t.substring(1).removePrefix(" "))
                        i++
                    } else if (cur.isBlank() || isBlockStart(cur)) {
                        break
                    } else {
                        quoteLines.add(cur)
                        i++
                    }
                }
                val callout = quoteLines.firstOrNull()?.trim()?.let(CALLOUT_REGEX::matchEntire)
                if (callout != null) {
                    val cssKind = callout.groupValues[1].lowercase(Locale.ROOT)
                    val title = cssKind.replaceFirstChar(Char::titlecase)
                    out.append("<div class=\"callout callout-$cssKind\"><div class=\"callout-title\">$title</div>")
                    renderBlocks(quoteLines.drop(1), ctx, out, depth + 1)
                    out.append("</div>")
                } else {
                    out.append("<blockquote>")
                    renderBlocks(quoteLines, ctx, out, depth + 1)
                    out.append("</blockquote>")
                }
                continue
            }
            if (i + 1 < n && line.contains('|') && isTableDelimiterRow(lines[i + 1])) {
                val delimLine = lines[i + 1]
                val alignments = parseTableAlignments(delimLine)
                val headers = splitTableRow(line)
                if (alignments.isNotEmpty() &&
                    headers.size == alignments.size &&
                    (alignments.size > 1 || delimLine.contains('|'))
                ) {
                    val bodyRows = mutableListOf<List<String>>()
                    i += 2
                    while (i < n && lines[i].isNotBlank() && lines[i].contains('|')) {
                        bodyRows.add(splitTableRow(lines[i++]))
                    }
                    appendTable(headers, alignments, bodyRows, ctx, out)
                    continue
                }
            }
            if (isListStart(line)) {
                i = renderList(lines, i, ctx, out, depth)
                continue
            }
            if (line.startsWith("    ") || line.startsWith("\t")) {
                val codeLines = mutableListOf<String>()
                while (i < n) {
                    val cur = lines[i]
                    when {
                        cur.startsWith("    ") -> {
                            codeLines.add(cur.substring(4))
                            i++
                        }
                        cur.startsWith("\t") -> {
                            codeLines.add(cur.substring(1))
                            i++
                        }
                        cur.isBlank() -> {
                            codeLines.add("")
                            i++
                        }
                        else -> break
                    }
                }
                while (codeLines.isNotEmpty() && codeLines.last().isEmpty()) {
                    codeLines.removeAt(codeLines.lastIndex)
                }
                appendCodeBlock(codeLines, "", out)
                continue
            }
            val paraLines = mutableListOf(line)
            i++
            var setext = 0
            while (i < n) {
                val next = lines[i]
                if (next.isBlank()) break
                if (paraLines.size == 1 && SETEXT_H1_REGEX.matches(next)) {
                    setext = 1
                    i++
                    break
                }
                if (paraLines.size == 1 && SETEXT_H2_REGEX.matches(next)) {
                    setext = 2
                    i++
                    break
                }
                if (isBlockStart(next) || (i + 1 < n && next.contains('|') && isTableDelimiterRow(lines[i + 1]))) break
                paraLines.add(next)
                i++
            }
            if (setext > 0) {
                appendHeading(setext, paraLines[0].trim(), ctx, out)
            } else {
                out.append("<p>${renderParagraphLines(paraLines, ctx)}</p>")
            }
        }
    }

    private fun isBlockStart(line: String): Boolean {
        val t = line.trimStart()
        return parseFenceOpen(line) != null ||
            ATX_HEADING_REGEX.matches(line) ||
            isThematicBreak(line) ||
            isListStart(line) ||
            (t.startsWith(">") && line.length - t.length <= 3)
    }

    private fun isListStart(line: String): Boolean =
        UNORDERED_LIST_REGEX.matches(line) || ORDERED_LIST_REGEX.matches(line)

    private fun indentWidth(ws: String): Int = ws.sumOf { if (it == '\t') 4 else 1 }

    private fun matchListItem(line: String): ListItemInfo? =
        UNORDERED_LIST_REGEX.matchEntire(line)?.let {
            ListItemInfo(
                indent = indentWidth(it.groupValues[1]),
                ordered = false,
                startNumber = 1,
                content = it.groupValues[3],
            )
        } ?: ORDERED_LIST_REGEX.matchEntire(line)?.let {
            ListItemInfo(
                indent = indentWidth(it.groupValues[1]),
                ordered = true,
                startNumber = it.groupValues[2].toIntOrNull() ?: 1,
                content = it.groupValues[4],
            )
        }

    private fun renderList(
        lines: List<String>,
        startIndex: Int,
        ctx: RenderContext,
        out: StringBuilder,
        depth: Int,
    ): Int {
        val first = matchListItem(lines[startIndex]) ?: return startIndex + 1
        val (baseIndent, ordered) = first.indent to first.ordered
        val tag = if (ordered) "ol" else "ul"
        out.append(if (ordered && first.startNumber != 1) "<ol start=\"${first.startNumber}\">" else "<$tag>")
        var i = startIndex
        val n = lines.size
        while (i < n) {
            if (lines[i].isBlank()) {
                var peek = i + 1
                while (peek < n && lines[peek].isBlank()) peek++
                val nextItem = if (peek < n) matchListItem(lines[peek]) else null
                if (nextItem != null && nextItem.indent == baseIndent && nextItem.ordered == ordered) {
                    i = peek
                    continue
                }
                break
            }
            val item = matchListItem(lines[i]) ?: break
            if (item.indent != baseIndent || item.ordered != ordered) break
            val task = if (!ordered) TASK_PREFIX_REGEX.matchEntire(item.content) else null
            val itemLines = mutableListOf(task?.groupValues?.get(2) ?: item.content)
            val nested = mutableListOf<String>()
            i++
            while (i < n) {
                val next = lines[i]
                if (next.isBlank()) {
                    var peek = i + 1
                    while (peek < n && lines[peek].isBlank()) peek++
                    if (peek >= n) break
                    val pi = matchListItem(lines[peek])
                    if (pi != null && pi.indent <= baseIndent) break
                    if (indentWidth(lines[peek].takeWhile { it == ' ' || it == '\t' }) > baseIndent) {
                        nested.add("")
                        i++
                        continue
                    }
                    break
                }
                val ni = matchListItem(next)
                if (ni != null && ni.indent <= baseIndent) break
                val nextIndent = indentWidth(next.takeWhile { it == ' ' || it == '\t' })
                when {
                    ni != null && ni.indent > baseIndent -> {
                        nested.add(next)
                        i++
                    }
                    nextIndent > baseIndent -> {
                        if (nested.isNotEmpty() || parseFenceOpen(next) != null || next.trimStart().startsWith(">")) {
                            nested.add(next)
                        } else {
                            itemLines.add(next.trim())
                        }
                        i++
                    }
                    isBlockStart(next) -> break
                    else -> {
                        itemLines.add(next.trim())
                        i++
                    }
                }
            }
            val dedented = dedentBlock(nested)
            if (task != null) {
                val checked = task.groupValues[1].equals("x", true)
                val boxClass = if (checked) " checked\">&#10003;" else "\">"
                out.append("<li class=\"task-item\"><span class=\"task-box$boxClass</span><div class=\"task-body\">")
                    .append(renderParagraphLines(itemLines, ctx))
                if (dedented.isNotEmpty()) renderBlocks(dedented, ctx, out, depth + 1)
                out.append("</div></li>")
            } else {
                out.append("<li>").append(renderParagraphLines(itemLines, ctx))
                if (dedented.isNotEmpty()) renderBlocks(dedented, ctx, out, depth + 1)
                out.append("</li>")
            }
        }
        out.append("</$tag>")
        return i
    }

    private fun dedentBlock(lines: List<String>): List<String> {
        val min = lines.filter(String::isNotBlank)
            .minOfOrNull { indentWidth(it.takeWhile { c -> c == ' ' || c == '\t' }) }
            ?: return lines
        if (min <= 0) return lines
        return lines.map { line ->
            if (line.isBlank()) {
                ""
            } else {
                var rem = 0
                var idx = 0
                while (idx < line.length && rem < min) {
                    when (line[idx]) {
                        ' ' -> {
                            rem++
                            idx++
                        }
                        '\t' -> {
                            rem += 4
                            idx++
                        }
                        else -> break
                    }
                }
                line.substring(idx)
            }
        }
    }

    private fun renderParagraphLines(lines: List<String>, ctx: RenderContext): String = buildString {
        lines.forEachIndexed { idx, raw ->
            val slash = raw.endsWith("\\") && !raw.endsWith("\\\\")
            val space = raw.endsWith("  ")
            val cleaned = when {
                space -> raw.trimEnd()
                slash -> raw.dropLast(1)
                else -> raw
            }
            append(renderInline(cleaned.trimStart(), ctx))
            if (idx < lines.lastIndex) append(if (space || slash) "<br/>" else "\n")
        }
    }

    private fun isTableDelimiterRow(line: String): Boolean {
        val t = line.trim()
        if (!t.contains('-')) return false
        val cells = splitTableRow(t)
        return cells.isNotEmpty() && cells.all {
            it.trim().let { c -> c.isNotEmpty() && TABLE_DELIM_REGEX.matches(c) }
        }
    }

    private fun parseTableAlignments(line: String): List<String> = splitTableRow(line.trim()).map {
        val c = it.trim()
        when {
            c.startsWith(":") && c.endsWith(":") -> "center"
            c.endsWith(":") -> "right"
            else -> "left"
        }
    }

    private fun splitTableRow(line: String): List<String> {
        var s = line.trim().removePrefix("|")
        if (s.endsWith("|") && !s.endsWith("\\|")) s = s.dropLast(1)
        val cells = mutableListOf<String>()
        val cur = StringBuilder()
        var inCode = false
        var idx = 0
        while (idx < s.length) {
            val ch = s[idx]
            when {
                ch == '\\' && idx + 1 < s.length && s[idx + 1] == '|' -> {
                    cur.append('|')
                    idx += 2
                }
                ch == '`' -> {
                    inCode = !inCode
                    cur.append(ch)
                    idx++
                }
                ch == '|' && !inCode -> {
                    cells.add(cur.toString().trim())
                    cur.clear()
                    idx++
                }
                else -> {
                    cur.append(ch)
                    idx++
                }
            }
        }
        cells.add(cur.toString().trim())
        return cells
    }

    private fun appendTable(
        headers: List<String>,
        aligns: List<String>,
        rows: List<List<String>>,
        ctx: RenderContext,
        out: StringBuilder,
    ) {
        val cols = maxOf(headers.size, aligns.size)
        fun row(tag: String, cells: List<String>) {
            out.append("<tr>")
            for (c in 0 until cols) {
                val align = aligns.getOrElse(c) { "left" }
                val cellHtml = renderInline(cells.getOrElse(c) { "" }, ctx)
                out.append("<$tag style=\"text-align:$align\">$cellHtml</$tag>")
            }
            out.append("</tr>")
        }
        out.append("<div class=\"table-wrap\"><table><thead>")
        row("th", headers)
        out.append("</thead><tbody>")
        rows.forEach { row("td", it) }
        out.append("</tbody></table></div>")
    }

    private fun appendCodeBlock(lines: List<String>, lang: String, out: StringBuilder) {
        val clean = lang.lowercase(Locale.ROOT)
        out.append("<div class=\"code-block\">")
        if (clean.isNotEmpty()) out.append("<div class=\"code-lang\">${escapeHtml(clean)}</div>")
        out.append("<pre><code>")
        lines.forEachIndexed { idx, l ->
            out.append(highlightCodeLine(l, clean))
            if (idx < lines.lastIndex) out.append('\n')
        }
        out.append("</code></pre></div>")
    }

    private fun highlightCodeLine(line: String, lang: String): String {
        if (line.length > 1024 || lang.isEmpty()) return escapeHtml(line)
        val t = line.trimStart()
        val isComment = (lang in SLASH_COMMENT_LANGS && t.startsWith("//")) ||
            (lang in HASH_COMMENT_LANGS && t.startsWith("#")) ||
            (lang == "sql" && t.startsWith("--"))
        if (isComment) return "<span class=\"tok-com\">${escapeHtml(line)}</span>"
        val n = line.length
        val sb = StringBuilder(n + 32)
        var i = 0
        while (i < n) {
            val ch = line[i]
            when {
                ch == '"' || ch == '\'' -> {
                    var j = i + 1
                    while (j < n) {
                        if (line[j] == '\\' && j + 1 < n) {
                            j += 2
                            continue
                        }
                        if (line[j] == ch) {
                            j++
                            break
                        }
                        j++
                    }
                    sb.append("<span class=\"tok-str\">")
                    for (k in i until j) sb.append(escapeHtmlChar(line[k]))
                    sb.append("</span>")
                    i = j
                }
                ch.isLetter() || ch == '_' -> {
                    var j = i + 1
                    while (j < n && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                    val w = line.substring(i, j)
                    sb.append(if (w in CODE_KEYWORDS) "<span class=\"tok-kw\">$w</span>" else w)
                    i = j
                }
                ch.isDigit() -> {
                    var j = i + 1
                    while (j < n && line[j].isDigit()) j++
                    if (j + 1 < n && line[j] == '.' && line[j + 1].isDigit()) {
                        j++
                        while (j < n && line[j].isDigit()) j++
                    }
                    sb.append("<span class=\"tok-num\">").append(line, i, j).append("</span>")
                    i = j
                }
                else -> {
                    sb.append(escapeHtmlChar(ch))
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun renderInline(text: String, ctx: RenderContext, depth: Int = 0): String {
        if (depth >= MAX_RECURSION_DEPTH) return escapeHtml(text)
        val n = text.length
        val sb = StringBuilder(n + 32)
        var i = 0
        // High-water marks: [0]=`, [1..3]=*..***, [4..6]=_..___, [7]=~~, [8]=[
        val no = IntArray(9) { n + 1 }
        while (i < n) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < n && text[i + 1] in ESCAPABLE_CHARS) {
                sb.append(escapeHtmlChar(text[i + 1]))
                i += 2
                continue
            }
            if (ch == '`') {
                var ticks = 0
                while (i + ticks < n && text[i + ticks] == '`') ticks++
                val close = if (ticks == 1 && i + ticks >= no[0]) -1 else findClosingTicks(text, i + ticks, ticks)
                if (close >= 0) {
                    var code = text.substring(i + ticks, close)
                    if (code.length >= 2 && code.startsWith(" ") && code.endsWith(" ") && code.any { it != ' ' }) {
                        code = code.substring(1, code.length - 1)
                    }
                    sb.append("<code>${escapeHtml(code)}</code>")
                    i = close + ticks
                } else {
                    if (ticks == 1 && i < no[0]) no[0] = i
                    repeat(ticks) { sb.append('`') }
                    i += ticks
                }
                continue
            }
            if (ch == '<') {
                val close = text.indexOf('>', i + 1)
                if (close > i + 1) {
                    val inside = text.substring(i + 1, close).trim()
                    when {
                        inside.equals("br", true) || inside.equals("br/", true) || inside.equals("br /", true) -> {
                            sb.append("<br/>")
                            i = close + 1
                            continue
                        }
                        inside.startsWith("http://", true) || inside.startsWith("https://", true) -> {
                            sb.append("<a href=\"${escapeHtmlAttr(inside)}\">${escapeHtml(inside)}</a>")
                            i = close + 1
                            continue
                        }
                        EMAIL_AUTOLINK_REGEX.matches(inside) -> {
                            sb.append("<a href=\"${escapeHtmlAttr("mailto:$inside")}\">${escapeHtml(inside)}</a>")
                            i = close + 1
                            continue
                        }
                    }
                }
            }
            if (ch == '!' && i + 1 < n && text[i + 1] == '[' && i + 1 < no[8]) {
                parseLinkOrImage(text, i + 1, ctx)?.let {
                    sb.append(renderImageHtml(it.label, it.url, it.title, ctx))
                    i = it.nextIndex
                    continue
                }
            }
            if (ch == '[' && i < no[8]) {
                val p = parseLinkOrImage(text, i, ctx)
                if (p != null) {
                    val href = sanitizeHref(p.url)
                    val inner = renderInline(p.label, ctx, depth + 1)
                    if (href != null) {
                        val titleAttr = if (!p.title.isNullOrEmpty()) " title=\"${escapeHtmlAttr(p.title)}\"" else ""
                        sb.append("<a href=\"${escapeHtmlAttr(href)}\"$titleAttr>$inner</a>")
                    } else {
                        sb.append(inner)
                    }
                    i = p.nextIndex
                    continue
                } else if (text.indexOf(']', i + 1) < 0) {
                    no[8] = i
                }
            }
            if ((ch == '*' || ch == '_') && (ch == '*' || isWordBoundaryLeft(text, i))) {
                val base = if (ch == '*') 1 else 4
                var matched = false
                for (len in 3 downTo 1) {
                    val idx = base + len - 1
                    if (i + len - 1 < n && i < no[idx] && (0 until len).all { text[i + it] == ch }) {
                        val close = if (len == 1) {
                            findSingleItalicClose(text, i + 1, ch)
                        } else {
                            findClosingDelimiter(text, i + len, ch.toString().repeat(len), ch == '_')
                        }
                        if (close > i + len) {
                            val (openTag, closeTag) = when (len) {
                                3 -> "<strong><em>" to "</em></strong>"
                                2 -> "<strong>" to "</strong>"
                                else -> "<em>" to "</em>"
                            }
                            sb.append(openTag)
                                .append(renderInline(text.substring(i + len, close), ctx, depth + 1))
                                .append(closeTag)
                            i = close + len
                            matched = true
                            break
                        } else if (close < 0) {
                            no[idx] = i
                        }
                    }
                }
                if (matched) continue
            }
            if (ch == '~' && i + 1 < n && text[i + 1] == '~' && i < no[7]) {
                val close = findClosingDelimiter(text, i + 2, "~~", false)
                if (close > i + 2) {
                    sb.append("<del>${renderInline(text.substring(i + 2, close), ctx, depth + 1)}</del>")
                    i = close + 2
                    continue
                } else if (close < 0) {
                    no[7] = i
                }
            }
            if ((ch == 'h' || ch == 'H') &&
                (i == 0 || !text[i - 1].isLetterOrDigit()) &&
                (text.regionMatches(i, "https://", 0, 8, true) || text.regionMatches(i, "http://", 0, 7, true))
            ) {
                var end = i
                var openP = 0
                var closeP = 0
                while (end < n && !text[end].isWhitespace() && text[end] !in URL_STOP_CHARS) {
                    if (text[end] == '(') {
                        openP++
                    } else if (text[end] == ')') {
                        closeP++
                    }
                    end++
                }
                while (end > i && text[end - 1] in URL_TRAIL_CHARS) {
                    if (text[end - 1] == ')') {
                        if (openP >= closeP) break
                        closeP--
                    }
                    end--
                }
                val url = text.substring(i, end)
                sb.append("<a href=\"${escapeHtmlAttr(url)}\">${escapeHtml(url)}</a>")
                i = end
                continue
            }
            sb.append(escapeHtmlChar(ch))
            i++
        }
        return sb.toString()
    }

    private fun isWordBoundaryLeft(t: String, pos: Int): Boolean = pos == 0 || !t[pos - 1].isLetterOrDigit()

    private fun isWordBoundaryRight(t: String, posAfter: Int): Boolean =
        posAfter >= t.length || !t[posAfter].isLetterOrDigit()

    private fun findClosingTicks(text: String, start: Int, count: Int): Int {
        var i = start
        val n = text.length
        while (i < n) {
            if (text[i] == '`') {
                var run = 0
                while (i + run < n && text[i + run] == '`') run++
                if (run == count) return i
                i += run
            } else {
                i++
            }
        }
        return -1
    }

    private fun skipCodeSpan(text: String, i: Int): Int {
        var ticks = 0
        while (i + ticks < text.length && text[i + ticks] == '`') ticks++
        val close = findClosingTicks(text, i + ticks, ticks)
        return (if (close >= 0) close else i) + ticks
    }

    private fun findClosingDelimiter(text: String, start: Int, delim: String, requireWb: Boolean): Int {
        var i = start
        val limit = text.length - delim.length
        while (i <= limit) {
            when (text[i]) {
                '\\' -> i += 2
                '`' -> i = skipCodeSpan(text, i)
                else -> {
                    val matchesBoundary = !requireWb || isWordBoundaryRight(text, i + delim.length)
                    if (text.startsWith(delim, i) && !text[i - 1].isWhitespace() && matchesBoundary) return i
                    i++
                }
            }
        }
        return -1
    }

    private fun findSingleItalicClose(text: String, start: Int, marker: Char): Int {
        if (start >= text.length || text[start].isWhitespace()) return -1
        var i = start
        val n = text.length
        while (i < n) {
            when (text[i]) {
                '\\' -> i += 2
                '`' -> i = skipCodeSpan(text, i)
                marker -> if (i + 1 < n && text[i + 1] == marker) {
                    i += 2
                } else if (!text[i - 1].isWhitespace() && (marker == '*' || isWordBoundaryRight(text, i + 1))) {
                    return i
                } else {
                    i++
                }
                else -> i++
            }
        }
        return -1
    }

    private fun parseLinkOrImage(text: String, openIdx: Int, ctx: RenderContext): ParsedLink? {
        val n = text.length
        var depth = 0
        var i = openIdx
        var closeBracket = -1
        while (i < n) {
            when (text[i]) {
                '\\' -> i += 2
                '`' -> i = skipCodeSpan(text, i)
                '[' -> {
                    depth++
                    i++
                }
                ']' -> {
                    if (--depth == 0) {
                        closeBracket = i
                        break
                    }
                    i++
                }
                else -> i++
            }
        }
        if (closeBracket < 0) return null
        val label = text.substring(openIdx + 1, closeBracket)
        val after = closeBracket + 1
        if (text.getOrNull(after) == '(') {
            var p = after + 1
            while (p < n && text[p].isWhitespace()) p++
            val urlStart = p
            var urlEnd = -1
            var parenDepth = 0
            var title: String? = null
            var closeParen = -1
            if (p < n && text[p] == '<') {
                urlEnd = text.indexOf('>', p + 1).takeIf { it >= 0 } ?: return null
                p = urlEnd + 1
            } else {
                while (p < n) {
                    when {
                        text[p] == '\\' && p + 1 < n -> p += 2
                        text[p] == '(' -> {
                            parenDepth++
                            p++
                        }
                        text[p] == ')' -> if (parenDepth == 0) {
                            urlEnd = p
                            closeParen = p
                            break
                        } else {
                            parenDepth--
                            p++
                        }
                        text[p].isWhitespace() && parenDepth == 0 -> {
                            urlEnd = p
                            break
                        }
                        else -> p++
                    }
                }
            }
            if (urlEnd < 0) return null
            val rawUrl = text.substring(if (text[urlStart] == '<') urlStart + 1 else urlStart, urlEnd).trim()
            if (closeParen < 0) {
                while (p < n && text[p].isWhitespace()) p++
                if (p < n && (text[p] == '"' || text[p] == '\'')) {
                    val qChar = text[p]
                    val tStart = p + 1
                    var q = tStart
                    while (q < n && text[q] != qChar) {
                        q += if (text[q] == '\\' && q + 1 < n) 2 else 1
                    }
                    if (q >= n) return null
                    title = text.substring(tStart, q)
                    p = q + 1
                    while (p < n && text[p].isWhitespace()) p++
                }
                closeParen = if (p < n && text[p] == ')') p else return null
            }
            return ParsedLink(label = label, url = rawUrl, title = title, nextIndex = closeParen + 1)
        }
        if (text.getOrNull(after) == '[') {
            val closeRef = text.indexOf(']', after + 1)
            if (closeRef > after) {
                val key = text.substring(after + 1, closeRef).ifBlank { label }.trim().lowercase(Locale.ROOT)
                return ctx.referenceDefinitions[key]?.let {
                    ParsedLink(label = label, url = it.url, title = it.title, nextIndex = closeRef + 1)
                } ?: return null
            }
        }
        return ctx.referenceDefinitions[label.trim().lowercase(Locale.ROOT)]?.let {
            ParsedLink(label = label, url = it.url, title = it.title, nextIndex = after)
        }
    }

    private fun sanitizeHref(url: String): String? = url.trim().takeIf { t ->
        val l = t.lowercase(Locale.ROOT)
        t.isNotEmpty() &&
            (t.startsWith("#") || l.startsWith("http://") || l.startsWith("https://") || l.startsWith("mailto:"))
    }

    private fun renderImageHtml(alt: String, src: String, title: String?, ctx: RenderContext): String {
        val trimmed = src.trim()
        resolveLocalImageUrl(trimmed, ctx)?.let { resolved ->
            val tAttr = if (!title.isNullOrEmpty()) " title=\"${escapeHtmlAttr(title)}\"" else ""
            return "<img src=\"${escapeHtmlAttr(resolved)}\" alt=\"${escapeHtmlAttr(alt)}\"$tAttr/>"
        }
        val fallbackLabel = escapeHtml(alt.ifBlank { trimmed.substringAfterLast('/').ifBlank { "Image" } })
        return "<span class=\"img-fallback\">&#128444; $fallbackLabel</span>"
    }

    private fun sanitizeRasterDataUri(src: String): String? {
        if (src.length > MAX_DATA_URI_CHARS) return null
        val commaIdx = src.indexOf(',').takeIf { it > 0 } ?: return null
        val header = when (src.substring(0, commaIdx + 1).lowercase(Locale.ROOT)) {
            "data:image/png;base64," -> "data:image/png;base64,"
            "data:image/jpeg;base64,", "data:image/jpg;base64," -> "data:image/jpeg;base64,"
            "data:image/gif;base64," -> "data:image/gif;base64,"
            "data:image/webp;base64," -> "data:image/webp;base64,"
            else -> return null
        }
        val payload = src.substring(commaIdx + 1).filterNot(Char::isWhitespace)
        return if (payload.isNotEmpty() && BASE64_PAYLOAD_REGEX.matches(payload)) header + payload else null
    }

    private fun resolveLocalImageUrl(src: String, ctx: RenderContext): String? {
        val lower = src.lowercase(Locale.ROOT)
        if (lower.startsWith("data:")) return sanitizeRasterDataUri(src)
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.contains("://")) return null
        val baseDir = ctx.baseDirectory ?: return null
        val clean = src.substringBefore('#').substringBefore('?')
        val decoded = runCatching { URLDecoder.decode(clean.replace("+", "%2B"), "UTF-8") }.getOrDefault(clean)
        val candidate = runCatching { File(baseDir, decoded).canonicalFile }.getOrNull() ?: return null
        val basePath = if (baseDir.path.endsWith(File.separator)) baseDir.path else baseDir.path + File.separator
        if ((!candidate.path.startsWith(basePath) && candidate.path != baseDir.path) ||
            !candidate.isFile ||
            !candidate.canRead()
        ) {
            return null
        }
        val mime = when (candidate.extension.lowercase(Locale.ROOT)) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "ico" -> "image/x-icon"
            "avif" -> "image/avif"
            "svg" -> "image/svg+xml"
            else -> return null
        }
        val len = candidate.length()
        val maxLen = if (mime == "image/svg+xml") MAX_SVG_IMAGE_BYTES else MAX_INLINE_IMAGE_BYTES
        if (len <= 0L || len > maxLen) return null
        if (ctx.useVirtualImageUrls) return ctx.registerLocalImage(candidate, mime)
        if (ctx.totalInlinedImageBytes >= MAX_TOTAL_IMAGE_BYTES ||
            ctx.totalInlinedImageBytes + len > MAX_TOTAL_IMAGE_BYTES
        ) {
            return null
        }
        val bytes = runCatching { candidate.readBytes() }.getOrNull() ?: return null
        ctx.totalInlinedImageBytes += bytes.size
        return "data:$mime;base64,${Base64.getEncoder().encodeToString(bytes)}"
    }

    private fun buildDocumentHtml(bodyHtml: String, t: MarkdownThemeColors, scale: Float): String {
        val basePt = String.format(Locale.US, "%.1f", 15f * scale)
        val codePt = String.format(Locale.US, "%.1f", 13.2f * scale)
        val tipC = if (t.isDark) "#4ADE80" else "#15803D"
        val impC = if (t.isDark) "#C084FC" else "#7E22CE"
        val warnC = if (t.isDark) "#FBBF24" else "#B45309"
        val cautC = if (t.isDark) "#F87171" else "#B91C1C"
        val css = "*{box-sizing:border-box}html,body{margin:0;padding:0;background:${t.surfaceBg};color:${t.textPrimary};font-family:\"Noto Sans SC\",\"PingFang SC\",\"Microsoft YaHei\",-apple-system,Roboto,sans-serif;font-size:${basePt}px;line-height:1.72;-webkit-text-size-adjust:100%;word-wrap:break-word;overflow-wrap:break-word}" +
            "article.md-body{max-width:820px;margin:0 auto;padding:18px 18px 40px 18px}article.md-body>:first-child{margin-top:0}h1,h2,h3,h4,h5,h6{margin:1.35em 0 0.55em 0;font-weight:700;line-height:1.32;color:${t.textPrimary}}h1{font-size:1.75em;padding-bottom:0.28em;border-bottom:1px solid ${t.border}}h2{font-size:1.42em;padding-bottom:0.22em;border-bottom:1px solid ${t.border}}h3{font-size:1.2em}h4{font-size:1.05em}h5{font-size:0.95em}h6{font-size:0.9em;color:${t.textMuted}}p{margin:0 0 0.85em 0}a{color:${t.accent};text-decoration:none}a:active{text-decoration:underline}strong{font-weight:700}del{color:${t.textMuted}}hr{border:none;border-top:1px solid ${t.border};margin:1.4em 0}ul,ol{margin:0 0 0.9em 0;padding-left:1.55em}li{margin:0.25em 0}li>ul,li>ol{margin-top:0.25em;margin-bottom:0.25em}" +
            "li.task-item{list-style:none;margin-left:-1.35em;display:flex;align-items:flex-start;gap:0.5em}.task-box{flex:0 0 auto;display:inline-flex;align-items:center;justify-content:center;width:1.05em;height:1.05em;margin-top:0.34em;border-radius:4px;border:1.5px solid ${t.border};font-size:0.78em;line-height:1}.task-box.checked{background:${t.accent};border-color:${t.accent};color:#FFFFFF;font-weight:700}.task-body{flex:1 1 auto;min-width:0}blockquote{margin:0 0 0.95em 0;padding:0.65em 1em;border-left:3.5px solid ${t.accent};background:${t.blockquoteBg};border-radius:0 10px 10px 0;color:${t.textMuted}}blockquote>:last-child,.callout>:last-child{margin-bottom:0}.callout{margin:0 0 0.95em 0;padding:0.7em 1em;border-left:4px solid ${t.accent};background:${t.blockquoteBg};border-radius:0 10px 10px 0}.callout-title{font-weight:700;font-size:0.88em;letter-spacing:0.02em;margin-bottom:0.35em;color:${t.accent}}.callout-tip{border-left-color:#16A34A}.callout-tip .callout-title{color:$tipC}.callout-important{border-left-color:#9333EA}.callout-important .callout-title{color:$impC}.callout-warning{border-left-color:#D97706}.callout-warning .callout-title{color:$warnC}.callout-caution{border-left-color:#DC2626}.callout-caution .callout-title{color:$cautC}" +
            "code{font-family:\"JetBrains Mono\",\"Fira Code\",ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;font-size:0.88em;background:${t.codeBg};color:${t.codeText};padding:0.14em 0.38em;border-radius:5px}.code-block{margin:0 0 1em 0;background:${t.codeBg};border:1px solid ${t.border};border-radius:12px;overflow:hidden}.code-lang{padding:5px 12px;font-size:0.75em;font-weight:600;text-transform:uppercase;letter-spacing:0.04em;color:${t.textMuted};border-bottom:1px solid ${t.border}}.code-block pre{margin:0;padding:12px 14px;overflow-x:auto;-webkit-overflow-scrolling:touch}.code-block pre code{background:transparent;padding:0;border-radius:0;font-size:${codePt}px;line-height:1.55;white-space:pre}.tok-kw{color:${t.keywordColor};font-weight:600}.tok-str{color:${t.stringColor}}.tok-com{color:${t.commentColor};font-style:italic}.tok-num{color:${t.numberColor}}" +
            ".table-wrap{width:100%;overflow-x:auto;-webkit-overflow-scrolling:touch;margin:0 0 1em 0;border:1px solid ${t.border};border-radius:10px}table{width:100%;border-collapse:collapse;font-size:0.92em}th,td{padding:8px 11px;border-bottom:1px solid ${t.border};border-right:1px solid ${t.border};vertical-align:top}th:last-child,td:last-child{border-right:none}tr:last-child td{border-bottom:none}thead th{background:${t.tableHeaderBg};font-weight:700}tbody tr:nth-child(even){background:${t.tableStripeBg}}img{max-width:100%;height:auto;border-radius:8px;display:inline-block;vertical-align:middle;margin:0.35em 0}.img-fallback{display:inline-block;padding:4px 10px;border-radius:8px;background:${t.codeBg};border:1px solid ${t.border};color:${t.textMuted};font-size:0.85em}.front-matter{margin:0 0 1.2em 0;border:1px solid ${t.border};border-radius:10px;overflow:hidden;background:${t.cardBg}}.front-matter table{font-size:0.86em}.front-matter th{width:30%;text-align:left;color:${t.textMuted};background:${t.tableHeaderBg};font-weight:600}"
        return "<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, minimum-scale=0.5, maximum-scale=3.0, user-scalable=yes\"><style>$css</style></head><body><article class=\"md-body\">$bodyHtml</article></body></html>"
    }

    private fun escapeHtml(text: String): String = buildString(text.length) {
        for (c in text) append(escapeHtmlChar(c))
    }

    private fun escapeHtmlAttr(text: String): String =
        escapeHtml(text).replace("\"", "&quot;").replace("'", "&#39;")

    private fun escapeHtmlChar(c: Char): String = when (c) {
        '&' -> "&amp;"
        '<' -> "&lt;"
        '>' -> "&gt;"
        else -> c.toString()
    }
}
