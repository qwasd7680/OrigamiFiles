package com.origami.files.data

import java.io.File
import java.net.URLDecoder
import java.util.Base64
import java.util.Locale

/**
 * Color palette for [MarkdownHtmlRenderer], populated from the active Material 3 theme
 * so rendered Markdown blends natively with Origami Files' dynamic colors.
 */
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

/**
 * Pure-Kotlin GitHub-Flavored Markdown (GFM) parser and HTML/CSS renderer.
 *
 * Produces a self-contained, zero-JS, zero-network HTML document suitable for a sandboxed
 * offline WebView. Raw HTML is strictly escaped to prevent script injection, and relative
 * local image paths are resolved strictly within [baseDirectory] and inlined as data URIs.
 */
object MarkdownHtmlRenderer {

    private val MARKDOWN_EXTENSIONS = setOf("md", "markdown", "mkd", "mdown", "mdx")
    private const val MAX_INLINE_IMAGE_BYTES = 4 * 1024 * 1024
    private const val MAX_SVG_IMAGE_BYTES = 256 * 1024
    private const val MAX_TOTAL_IMAGE_BYTES = 16 * 1024 * 1024
    private const val MAX_DATA_URI_CHARS = 2 * 1024 * 1024
    private val BASE64_PAYLOAD_REGEX = Regex("^[A-Za-z0-9+/=]+$")

    const val VIRTUAL_HOST = "local.origami.invalid"
    const val VIRTUAL_BASE_URL = "https://$VIRTUAL_HOST/"
    const val VIRTUAL_IMAGE_PREFIX = "${VIRTUAL_BASE_URL}img/"

    data class LocalImageResource(
        val file: File,
        val mimeType: String,
    )

    data class RenderedMarkdown(
        val html: String,
        val localImages: Map<String, LocalImageResource>,
    )

    fun isMarkdownExtension(extension: String): Boolean =
        extension.lowercase(Locale.ROOT) in MARKDOWN_EXTENSIONS

    /**
     * Renders Markdown to a self-contained HTML string, inlining local images as Base64 data URIs.
     */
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

    /**
     * Renders Markdown for Android WebView with zero-copy virtual local image URLs
     * ([VIRTUAL_IMAGE_PREFIX]) to be streamed via `WebViewClient.shouldInterceptRequest`.
     * Avoids Base64 memory bloat and keeps all image access strictly confined to [baseDirectory].
     */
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
        val scale = fontScale.coerceIn(0.75f, 1.8f)
        val normalized = markdown.replace("\r\n", "\n").replace("\r", "\n")
        val rawLines = normalized.split('\n')

        val (frontMatter, afterFrontMatter) = extractFrontMatter(rawLines)
        val (refDefs, contentLines) = extractReferenceDefinitions(afterFrontMatter)

        val ctx = RenderContext(
            theme = theme,
            baseDirectory = baseDirectory?.let { runCatching { it.canonicalFile }.getOrNull() },
            referenceDefinitions = refDefs,
            useVirtualImageUrls = useVirtualImageUrls,
        )

        val bodyHtml = buildString(maxOf(1024, markdown.length * 2)) {
            if (frontMatter != null && frontMatter.isNotEmpty()) {
                appendFrontMatter(frontMatter)
            }
            renderBlocks(contentLines, ctx, this)
        }

        return RenderedMarkdown(
            html = buildDocumentHtml(bodyHtml, theme, scale),
            localImages = ctx.localImages.toMap(),
        )
    }

    // ------------------------- Front Matter & Reference Definitions -------------------------

    private fun extractFrontMatter(lines: List<String>): Pair<List<Pair<String, String>>?, List<String>> {
        if (lines.size < 3 || lines[0].trim() != "---") return null to lines
        val maxEnd = minOf(lines.size - 1, 60)
        var closingIdx = -1
        for (i in 1..maxEnd) {
            val trimmed = lines[i].trim()
            if (trimmed == "---" || trimmed == "...") {
                closingIdx = i
                break
            }
        }
        if (closingIdx <= 1) return null to lines

        val entries = mutableListOf<Pair<String, String>>()
        for (i in 1 until closingIdx) {
            val line = lines[i].trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val colon = line.indexOf(':')
            if (colon <= 0) return null to lines
            val key = line.substring(0, colon).trim()
            val value = line.substring(colon + 1).trim().trim('"', '\'')
            if (key.isNotEmpty()) {
                entries.add(key to value)
            }
        }
        if (entries.isEmpty()) return null to lines
        return entries to lines.subList(closingIdx + 1, lines.size)
    }

    private fun StringBuilder.appendFrontMatter(entries: List<Pair<String, String>>) {
        append("<div class=\"front-matter\"><table>")
        for ((k, v) in entries) {
            append("<tr><th>")
            append(escapeHtml(k))
            append("</th><td>")
            append(escapeHtml(v))
            append("</td></tr>")
        }
        append("</table></div>")
    }

    private data class RefDef(val url: String, val title: String?)

    private val refDefRegex = Regex("^ {0,3}\\[([^\\]]+)]:\\s*<?([^\\s>]+)>?(?:\\s+(?:\"([^\"]*)\"|'([^']*)'|\\(([^)]*)\\)))?\\s*$")

    private fun extractReferenceDefinitions(lines: List<String>): Pair<Map<String, RefDef>, List<String>> {
        val defs = mutableMapOf<String, RefDef>()
        val kept = ArrayList<String>(lines.size)
        var inFence = false
        var fenceChar = ' '
        var fenceLen = 0

        for (line in lines) {
            val trimmedStart = line.trimStart()
            val leadingSpaces = line.length - trimmedStart.length
            if (!inFence && leadingSpaces <= 3 && (trimmedStart.startsWith("```") || trimmedStart.startsWith("~~~"))) {
                val ch = trimmedStart[0]
                val count = trimmedStart.takeWhile { it == ch }.length
                if (count >= 3) {
                    inFence = true
                    fenceChar = ch
                    fenceLen = count
                }
                kept.add(line)
                continue
            } else if (inFence) {
                if (leadingSpaces <= 3 && trimmedStart.startsWith(fenceChar.toString().repeat(fenceLen)) &&
                    trimmedStart.trim().all { it == fenceChar }
                ) {
                    inFence = false
                }
                kept.add(line)
                continue
            }

            val m = refDefRegex.matchEntire(line)
            if (m != null) {
                val label = m.groupValues[1].trim().lowercase(Locale.ROOT)
                val url = m.groupValues[2].trim()
                val title = m.groupValues[3].ifEmpty { m.groupValues[4].ifEmpty { m.groupValues[5] } }.ifEmpty { null }
                defs.putIfAbsent(label, RefDef(url, title))
            } else {
                kept.add(line)
            }
        }
        return defs to kept
    }

    // ------------------------- Block Parser -------------------------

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
            val existingId = pathToImageId[file.path]
            if (existingId != null) return "$VIRTUAL_IMAGE_PREFIX$existingId"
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

    private val atxHeadingRegex = Regex("^ {0,3}(#{1,6})(?:[ \\t]+(.*?))?(?:[ \\t]+#+)?[ \\t]*$")
    private val setextH1Regex = Regex("^ {0,3}=+\\s*$")
    private val setextH2Regex = Regex("^ {0,3}-+\\s*$")
    private fun isThematicBreak(line: String): Boolean {
        var i = 0
        var leading = 0
        while (i < line.length && line[i] == ' ') { leading++; i++ }
        if (leading > 3 || i >= line.length) return false
        val ch = line[i]
        if (ch != '*' && ch != '-' && ch != '_') return false
        var count = 0
        while (i < line.length) {
            when (line[i]) {
                ch -> count++
                ' ', '\t' -> Unit
                else -> return false
            }
            i++
        }
        return count >= 3
    }
    private val orderedListRegex = Regex("^(\\s*)(\\d{1,9})([.)])\\s+(.*)$")
    private val unorderedListRegex = Regex("^(\\s*)([-*+])\\s+(.*)$")
    private val taskPrefixRegex = Regex("^\\[([ xX])]\\s+(.*)$")
    private val calloutRegex = Regex("^\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)]\\s*$", RegexOption.IGNORE_CASE)

    private fun renderBlocks(lines: List<String>, ctx: RenderContext, out: StringBuilder, depth: Int = 0) {
        if (depth > MAX_RECURSION_DEPTH) {
            for (l in lines) out.append("<p>").append(escapeHtml(l)).append("</p>")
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

            // 1. Fenced code block (``` or ~~~)
            val fence = parseFenceOpen(line)
            if (fence != null) {
                val (fenceChar, fenceLen, lang) = fence
                val codeLines = mutableListOf<String>()
                i++
                while (i < n) {
                    val current = lines[i]
                    val trimmed = current.trimStart()
                    val leading = current.length - trimmed.length
                    if (leading <= 3 && trimmed.length >= fenceLen &&
                        trimmed.all { it == fenceChar || it == ' ' || it == '\t' } &&
                        trimmed.trimEnd().all { it == fenceChar } &&
                        trimmed.trimEnd().length >= fenceLen
                    ) {
                        i++
                        break
                    }
                    codeLines.add(current)
                    i++
                }
                appendCodeBlock(codeLines, lang, ctx.theme, out)
                continue
            }

            // 2. ATX Heading
            val atx = atxHeadingRegex.matchEntire(line)
            if (atx != null) {
                val level = atx.groupValues[1].length
                val headingRaw = atx.groupValues[2].trim()
                val id = ctx.nextHeadingId(headingRaw)
                out.append("<h").append(level).append(" id=\"").append(escapeHtml(id)).append("\">")
                out.append(renderInline(headingRaw, ctx))
                out.append("</h").append(level).append(">")
                i++
                continue
            }

            // 3. Thematic break (--- / *** / ___)
            if (isThematicBreak(line)) {
                out.append("<hr/>")
                i++
                continue
            }

            // 4. Blockquote / GitHub Callout
            if (line.trimStart().startsWith(">") && (line.length - line.trimStart().length) <= 3) {
                val quoteLines = mutableListOf<String>()
                while (i < n) {
                    val cur = lines[i]
                    val trimmed = cur.trimStart()
                    if (trimmed.startsWith(">") && (cur.length - trimmed.length) <= 3) {
                        val after = trimmed.substring(1)
                        quoteLines.add(if (after.startsWith(" ")) after.substring(1) else after)
                        i++
                    } else if (cur.isBlank()) {
                        break
                    } else {
                        // Lazy continuation inside blockquote
                        if (isBlockStart(cur)) break
                        quoteLines.add(cur)
                        i++
                    }
                }
                val firstCallout = quoteLines.firstOrNull()?.trim()?.let { calloutRegex.matchEntire(it) }
                if (firstCallout != null) {
                    val kind = firstCallout.groupValues[1].uppercase(Locale.ROOT)
                    val cssKind = kind.lowercase(Locale.ROOT)
                    val title = when (kind) {
                        "NOTE" -> "Note"
                        "TIP" -> "Tip"
                        "IMPORTANT" -> "Important"
                        "WARNING" -> "Warning"
                        "CAUTION" -> "Caution"
                        else -> kind
                    }
                    out.append("<div class=\"callout callout-").append(cssKind).append("\">")
                    out.append("<div class=\"callout-title\">").append(title).append("</div>")
                    renderBlocks(quoteLines.drop(1), ctx, out, depth + 1)
                    out.append("</div>")
                } else {
                    out.append("<blockquote>")
                    renderBlocks(quoteLines, ctx, out, depth + 1)
                    out.append("</blockquote>")
                }
                continue
            }

            // 5. GFM Table (header row + matching delimiter row; single-column tables must contain '|')
            if (i + 1 < n && line.contains('|') && isTableDelimiterRow(lines[i + 1])) {
                val delimLine = lines[i + 1]
                val alignments = parseTableAlignments(delimLine)
                val headerCells = splitTableRow(line)
                val validColumnMatch = alignments.isNotEmpty() &&
                    headerCells.size == alignments.size &&
                    (alignments.size > 1 || delimLine.contains('|'))
                if (validColumnMatch) {
                    val bodyRows = mutableListOf<List<String>>()
                    i += 2
                    while (i < n) {
                        val rowLine = lines[i]
                        if (rowLine.isBlank() || !rowLine.contains('|')) break
                        bodyRows.add(splitTableRow(rowLine))
                        i++
                    }
                    appendTable(headerCells, alignments, bodyRows, ctx, out)
                    continue
                }
            }

            // 6. Lists (unordered / ordered / task lists, with nesting)
            if (isListStart(line)) {
                i = renderList(lines, i, ctx, out)
                continue
            }

            // 7. Indented code block (4+ spaces or tab)
            if (line.startsWith("    ") || line.startsWith("\t")) {
                val codeLines = mutableListOf<String>()
                while (i < n) {
                    val cur = lines[i]
                    if (cur.startsWith("    ")) {
                        codeLines.add(cur.substring(4))
                        i++
                    } else if (cur.startsWith("\t")) {
                        codeLines.add(cur.substring(1))
                        i++
                    } else if (cur.isBlank()) {
                        codeLines.add("")
                        i++
                    } else {
                        break
                    }
                }
                while (codeLines.isNotEmpty() && codeLines.last().isEmpty()) {
                    codeLines.removeAt(codeLines.lastIndex)
                }
                appendCodeBlock(codeLines, "", ctx.theme, out)
                continue
            }

            // 8. Paragraph (or Setext heading if next line is === / ---)
            val paraLines = mutableListOf<String>()
            paraLines.add(line)
            i++
            var setextLevel = 0
            while (i < n) {
                val next = lines[i]
                if (next.isBlank()) break
                if (paraLines.size == 1 && setextH1Regex.matches(next)) {
                    setextLevel = 1
                    i++
                    break
                }
                if (paraLines.size == 1 && setextH2Regex.matches(next)) {
                    setextLevel = 2
                    i++
                    break
                }
                if (isBlockStart(next)) break
                if (i + 1 < n && next.contains('|') && isTableDelimiterRow(lines[i + 1])) break
                paraLines.add(next)
                i++
            }

            if (setextLevel > 0) {
                val headingRaw = paraLines[0].trim()
                val id = ctx.nextHeadingId(headingRaw)
                out.append("<h").append(setextLevel).append(" id=\"").append(escapeHtml(id)).append("\">")
                out.append(renderInline(headingRaw, ctx))
                out.append("</h").append(setextLevel).append(">")
            } else {
                out.append("<p>")
                out.append(renderParagraphLines(paraLines, ctx))
                out.append("</p>")
            }
        }
    }

    private fun parseFenceOpen(line: String): Triple<Char, Int, String>? {
        val trimmed = line.trimStart()
        val leading = line.length - trimmed.length
        if (leading > 3) return null
        if (trimmed.length < 3) return null
        val ch = trimmed[0]
        if (ch != '`' && ch != '~') return null
        val len = trimmed.takeWhile { it == ch }.length
        if (len < 3) return null
        val info = trimmed.substring(len).trim()
        // Backtick info strings cannot contain backticks per CommonMark
        if (ch == '`' && info.contains('`')) return null
        val lang = info.split(WHITESPACE_REGEX).firstOrNull().orEmpty()
        return Triple(ch, len, lang)
    }

    private fun isBlockStart(line: String): Boolean {
        if (parseFenceOpen(line) != null) return true
        if (atxHeadingRegex.matches(line)) return true
        if (isThematicBreak(line)) return true
        val trimmed = line.trimStart()
        if (trimmed.startsWith(">") && (line.length - trimmed.length) <= 3) return true
        if (isListStart(line)) return true
        return false
    }

    private fun isListStart(line: String): Boolean =
        unorderedListRegex.matches(line) || orderedListRegex.matches(line)

    private fun indentWidth(whitespace: String): Int {
        var w = 0
        for (c in whitespace) {
            w += if (c == '\t') 4 else 1
        }
        return w
    }

    private data class ListItemInfo(
        val indent: Int,
        val ordered: Boolean,
        val startNumber: Int,
        val content: String,
    )

    private fun matchListItem(line: String): ListItemInfo? {
        unorderedListRegex.matchEntire(line)?.let { m ->
            return ListItemInfo(
                indent = indentWidth(m.groupValues[1]),
                ordered = false,
                startNumber = 1,
                content = m.groupValues[3],
            )
        }
        orderedListRegex.matchEntire(line)?.let { m ->
            return ListItemInfo(
                indent = indentWidth(m.groupValues[1]),
                ordered = true,
                startNumber = m.groupValues[2].toIntOrNull() ?: 1,
                content = m.groupValues[4],
            )
        }
        return null
    }

    private fun renderList(lines: List<String>, startIndex: Int, ctx: RenderContext, out: StringBuilder): Int {
        val first = matchListItem(lines[startIndex]) ?: return startIndex + 1
        val baseIndent = first.indent
        val ordered = first.ordered
        val tag = if (ordered) "ol" else "ul"
        if (ordered && first.startNumber != 1) {
            out.append("<ol start=\"").append(first.startNumber).append("\">")
        } else {
            out.append("<").append(tag).append(">")
        }

        var i = startIndex
        val n = lines.size
        while (i < n) {
            val curLine = lines[i]
            if (curLine.isBlank()) {
                // Check if list continues after blank line at same indent and type
                var peek = i + 1
                while (peek < n && lines[peek].isBlank()) peek++
                val nextItem = if (peek < n) matchListItem(lines[peek]) else null
                if (nextItem != null && nextItem.indent == baseIndent && nextItem.ordered == ordered) {
                    i = peek
                    continue
                }
                break
            }

            val item = matchListItem(curLine)
            if (item == null || item.indent != baseIndent || item.ordered != ordered) {
                break
            }

            // Collect item body + any nested sub-list or continuation lines
            val itemLines = mutableListOf<String>()
            val taskMatch = taskPrefixRegex.matchEntire(item.content)
            val isTask = !ordered && taskMatch != null
            val taskChecked = taskMatch?.groupValues?.get(1)?.equals("x", ignoreCase = true) == true
            val firstLineText = taskMatch?.groupValues?.get(2) ?: item.content
            itemLines.add(firstLineText)
            i++

            val nestedLines = mutableListOf<String>()
            while (i < n) {
                val next = lines[i]
                if (next.isBlank()) {
                    var peek = i + 1
                    while (peek < n && lines[peek].isBlank()) peek++
                    if (peek >= n) break
                    val peekIndent = indentWidth(lines[peek].takeWhile { it == ' ' || it == '\t' })
                    val peekItem = matchListItem(lines[peek])
                    if (peekItem != null && peekItem.indent <= baseIndent) break
                    if (peekIndent > baseIndent) {
                        nestedLines.add("")
                        i++
                        continue
                    }
                    break
                }
                val nextItem = matchListItem(next)
                if (nextItem != null && nextItem.indent <= baseIndent) {
                    break
                }
                val nextIndent = indentWidth(next.takeWhile { it == ' ' || it == '\t' })
                if (nextItem != null && nextItem.indent > baseIndent) {
                    nestedLines.add(next)
                    i++
                } else if (nextIndent > baseIndent) {
                    if (nestedLines.isNotEmpty() || parseFenceOpen(next) != null || next.trimStart().startsWith(">")) {
                        nestedLines.add(next)
                    } else {
                        itemLines.add(next.trim())
                    }
                    i++
                } else {
                    if (isBlockStart(next)) break
                    itemLines.add(next.trim())
                    i++
                }
            }

            // Dedent nestedLines uniformly by their shared minimum indent so 4-space nested lists
            // and continuations never degrade into accidental indented code blocks.
            val dedentedNested = dedentBlock(nestedLines)

            if (isTask) {
                out.append("<li class=\"task-item\">")
                out.append(
                    if (taskChecked) "<span class=\"task-box checked\">&#10003;</span>"
                    else "<span class=\"task-box\"></span>",
                )
                out.append("<div class=\"task-body\">")
                out.append(renderParagraphLines(itemLines, ctx))
                if (dedentedNested.isNotEmpty()) {
                    renderBlocks(dedentedNested, ctx, out)
                }
                out.append("</div></li>")
            } else {
                out.append("<li>")
                out.append(renderParagraphLines(itemLines, ctx))
                if (dedentedNested.isNotEmpty()) {
                    renderBlocks(dedentedNested, ctx, out)
                }
                out.append("</li>")
            }
        }

        out.append("</").append(tag).append(">")
        return i
    }

    private fun dedentBlock(lines: List<String>): List<String> {
        if (lines.isEmpty()) return lines
        val minIndent = lines
            .filter { it.isNotBlank() }
            .minOfOrNull { line -> indentWidth(line.takeWhile { it == ' ' || it == '\t' }) }
            ?: 0
        if (minIndent <= 0) return lines
        return lines.map { line ->
            if (line.isBlank()) "" else stripLeadingIndent(line, minIndent)
        }
    }

    private fun stripLeadingIndent(line: String, spaces: Int): String {
        var removed = 0
        var idx = 0
        while (idx < line.length && removed < spaces) {
            when (line[idx]) {
                ' ' -> {
                    removed++
                    idx++
                }
                '\t' -> {
                    removed += 4
                    idx++
                }
                else -> break
            }
        }
        return line.substring(idx)
    }

    private fun renderParagraphLines(lines: List<String>, ctx: RenderContext): String {
        val sb = StringBuilder()
        for (idx in lines.indices) {
            val raw = lines[idx]
            val hardBreak = raw.endsWith("  ") || (raw.endsWith("\\") && !raw.endsWith("\\\\"))
            val cleaned = when {
                raw.endsWith("  ") -> raw.trimEnd()
                raw.endsWith("\\") && !raw.endsWith("\\\\") -> raw.dropLast(1)
                else -> raw
            }
            sb.append(renderInline(cleaned.trimStart(), ctx))
            if (idx < lines.lastIndex) {
                sb.append(if (hardBreak) "<br/>" else "\n")
            }
        }
        return sb.toString()
    }

    // ------------------------- GFM Tables -------------------------

    private fun isTableDelimiterRow(line: String): Boolean {
        val trimmed = line.trim()
        if (!trimmed.contains('-')) return false
        val cells = splitTableRow(trimmed)
        if (cells.isEmpty()) return false
        return cells.all { cell ->
            val c = cell.trim()
            c.isNotEmpty() && TABLE_DELIM_REGEX.matches(c)
        }
    }

    private fun parseTableAlignments(line: String): List<String> =
        splitTableRow(line.trim()).map { cell ->
            val c = cell.trim()
            val left = c.startsWith(":")
            val right = c.endsWith(":")
            when {
                left && right -> "center"
                right -> "right"
                else -> "left"
            }
        }

    private fun splitTableRow(line: String): List<String> {
        var s = line.trim()
        if (s.startsWith("|")) s = s.substring(1)
        if (s.endsWith("|") && !s.endsWith("\\|")) s = s.dropLast(1)
        val cells = mutableListOf<String>()
        val cur = StringBuilder()
        var inCode = false
        var idx = 0
        while (idx < s.length) {
            val ch = s[idx]
            if (ch == '\\' && idx + 1 < s.length && s[idx + 1] == '|') {
                cur.append('|')
                idx += 2
                continue
            }
            if (ch == '`') {
                inCode = !inCode
                cur.append(ch)
                idx++
                continue
            }
            if (ch == '|' && !inCode) {
                cells.add(cur.toString().trim())
                cur.clear()
                idx++
                continue
            }
            cur.append(ch)
            idx++
        }
        cells.add(cur.toString().trim())
        return cells
    }

    private fun appendTable(
        headerCells: List<String>,
        alignments: List<String>,
        bodyRows: List<List<String>>,
        ctx: RenderContext,
        out: StringBuilder,
    ) {
        val colCount = maxOf(headerCells.size, alignments.size)
        out.append("<div class=\"table-wrap\"><table><thead><tr>")
        for (c in 0 until colCount) {
            val align = alignments.getOrElse(c) { "left" }
            val text = headerCells.getOrElse(c) { "" }
            out.append("<th style=\"text-align:").append(align).append("\">")
            out.append(renderInline(text, ctx))
            out.append("</th>")
        }
        out.append("</tr></thead><tbody>")
        for (row in bodyRows) {
            out.append("<tr>")
            for (c in 0 until colCount) {
                val align = alignments.getOrElse(c) { "left" }
                val text = row.getOrElse(c) { "" }
                out.append("<td style=\"text-align:").append(align).append("\">")
                out.append(renderInline(text, ctx))
                out.append("</td>")
            }
            out.append("</tr>")
        }
        out.append("</tbody></table></div>")
    }

    // ------------------------- Code Blocks & Syntax Highlighting -------------------------

    private val codeKeywordRegex = Regex(
        "\\b(package|import|class|data|object|interface|enum|fun|val|var|return|if|else|when|for|while|do|try|catch|finally|throw|true|false|null|private|public|protected|internal|override|suspend|const|def|function|let|async|await|struct|impl|fn|pub|use|mod|match|type|export|from|extends|implements|new|this|super|static|final|void|int|long|float|double|boolean|string|SELECT|FROM|WHERE|INSERT|UPDATE|DELETE|JOIN|ORDER|BY|GROUP|LIMIT)\\b",
    )
    private val codeStringRegex = Regex("\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*'")
    private val codeNumberRegex = Regex("\\b\\d+(\\.\\d+)?\\b")

    private fun appendCodeBlock(
        lines: List<String>,
        lang: String,
        theme: MarkdownThemeColors,
        out: StringBuilder,
    ) {
        val cleanLang = lang.lowercase(Locale.ROOT)
        out.append("<div class=\"code-block\">")
        if (cleanLang.isNotEmpty()) {
            out.append("<div class=\"code-lang\">").append(escapeHtml(cleanLang)).append("</div>")
        }
        out.append("<pre><code>")
        lines.forEachIndexed { idx, line ->
            out.append(highlightCodeLine(line, cleanLang))
            if (idx < lines.lastIndex) out.append('\n')
        }
        out.append("</code></pre></div>")
    }

    private fun highlightCodeLine(line: String, lang: String): String {
        if (line.length > 1024 || lang.isEmpty()) return escapeHtml(line)
        val trimmed = line.trimStart()
        if (lang in SLASH_COMMENT_LANGS && trimmed.startsWith("//")) {
            return "<span class=\"tok-com\">${escapeHtml(line)}</span>"
        }
        if (lang in HASH_COMMENT_LANGS && trimmed.startsWith("#")) {
            return "<span class=\"tok-com\">${escapeHtml(line)}</span>"
        }
        if (lang == "sql" && trimmed.startsWith("--")) {
            return "<span class=\"tok-com\">${escapeHtml(line)}</span>"
        }

        // Single-pass zero-regex tokenizer (strings -> keywords -> numbers)
        val n = line.length
        val sb = StringBuilder(n + 32)
        var i = 0
        while (i < n) {
            val ch = line[i]
            if (ch == '"' || ch == '\'') {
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
                appendEscaped(sb, line, i, j)
                sb.append("</span>")
                i = j
            } else if (ch.isLetter() || ch == '_') {
                var j = i + 1
                while (j < n && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                val word = line.substring(i, j)
                if (word in CODE_KEYWORDS) {
                    sb.append("<span class=\"tok-kw\">").append(word).append("</span>")
                } else {
                    sb.append(word)
                }
                i = j
            } else if (ch.isDigit()) {
                var j = i + 1
                while (j < n && line[j].isDigit()) j++
                if (j + 1 < n && line[j] == '.' && line[j + 1].isDigit()) {
                    j++
                    while (j < n && line[j].isDigit()) j++
                }
                sb.append("<span class=\"tok-num\">").append(line, i, j).append("</span>")
                i = j
            } else {
                sb.append(escapeHtmlChar(ch))
                i++
            }
        }
        return sb.toString()
    }

    private fun appendEscaped(sb: StringBuilder, s: String, start: Int, end: Int) {
        for (k in start until end) sb.append(escapeHtmlChar(s[k]))
    }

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

    // ------------------------- Inline Parser -------------------------

    private const val MAX_RECURSION_DEPTH = 64
    private val HEADING_STRIP_REGEX = Regex("[^\\p{L}\\p{N}\\s-]")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val TABLE_DELIM_REGEX = Regex("^:?-{1,}:?$")
    private val EMAIL_AUTOLINK_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
    private val SLASH_COMMENT_LANGS = setOf("kt", "kotlin", "kts", "java", "js", "javascript", "ts", "typescript", "jsx", "tsx", "c", "cpp", "cc", "h", "rs", "rust", "go", "dart", "swift", "css", "scss")
    private val HASH_COMMENT_LANGS = setOf("py", "python", "sh", "bash", "zsh", "shell", "yaml", "yml", "toml", "properties", "rb", "ruby")
    private val URL_STOP_CHARS = charArrayOf('<', '>', '"', '\'')
    private val URL_TRAIL_CHARS = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']')
    private val escapableChars = setOf('\\', '`', '*', '_', '{', '}', '[', ']', '(', ')', '#', '+', '-', '.', '!', '~', '|', '<', '>')

    private fun renderInline(text: String, ctx: RenderContext, depth: Int = 0): String {
        if (depth > MAX_RECURSION_DEPTH) return escapeHtml(text)
        val sb = StringBuilder(text.length + 32)
        var i = 0
        val n = text.length
        // Failed-scan high-water marks prevent O(N^2) rescanning on unmatched delimiters.
        var noTickAtOrAfter = n + 1
        var noStarAtOrAfter = n + 1
        var noStar2AtOrAfter = n + 1
        var noStar3AtOrAfter = n + 1
        var noUnderAtOrAfter = n + 1
        var noUnder2AtOrAfter = n + 1
        var noUnder3AtOrAfter = n + 1
        var noTilde2AtOrAfter = n + 1
        var noBracketAtOrAfter = n + 1

        while (i < n) {
            val ch = text[i]

            // 1. Backslash escape
            if (ch == '\\' && i + 1 < n && text[i + 1] in escapableChars) {
                sb.append(escapeHtmlChar(text[i + 1]))
                i += 2
                continue
            }

            // 2. Inline code span (`...` or ``...``)
            if (ch == '`') {
                var tickCount = 0
                while (i + tickCount < n && text[i + tickCount] == '`') tickCount++
                val closing = if (i + tickCount >= noTickAtOrAfter && tickCount == 1) -1
                else findClosingTicks(text, i + tickCount, tickCount)
                if (closing >= 0) {
                    var code = text.substring(i + tickCount, closing)
                    if (code.length >= 2 && code.startsWith(" ") && code.endsWith(" ") && code.any { it != ' ' }) {
                        code = code.substring(1, code.length - 1)
                    }
                    sb.append("<code>").append(escapeHtml(code)).append("</code>")
                    i = closing + tickCount
                    continue
                } else {
                    if (tickCount == 1 && i < noTickAtOrAfter) noTickAtOrAfter = i
                    repeat(tickCount) { sb.append('`') }
                    i += tickCount
                    continue
                }
            }

            // 3. Safe <br> / <br/> or Autolink <https://...> / <email@...>
            if (ch == '<') {
                val close = text.indexOf('>', i + 1)
                if (close > i + 1) {
                    val inside = text.substring(i + 1, close).trim()
                    if (inside.equals("br", ignoreCase = true) || inside.equals("br/", ignoreCase = true) || inside.equals("br /", ignoreCase = true)) {
                        sb.append("<br/>")
                        i = close + 1
                        continue
                    }
                    if (inside.startsWith("http://", ignoreCase = true) || inside.startsWith("https://", ignoreCase = true)) {
                        val safe = escapeHtmlAttr(inside)
                        sb.append("<a href=\"").append(safe).append("\">").append(escapeHtml(inside)).append("</a>")
                        i = close + 1
                        continue
                    }
                    if (EMAIL_AUTOLINK_REGEX.matches(inside)) {
                        val safe = escapeHtmlAttr("mailto:$inside")
                        sb.append("<a href=\"").append(safe).append("\">").append(escapeHtml(inside)).append("</a>")
                        i = close + 1
                        continue
                    }
                }
            }

            // 4. Image ![alt](url "title") or ![alt][ref]
            if (ch == '!' && i + 1 < n && text[i + 1] == '[' && i + 1 < noBracketAtOrAfter) {
                val parsed = parseLinkOrImage(text, i + 1, ctx)
                if (parsed != null) {
                    sb.append(renderImageHtml(parsed.label, parsed.url, parsed.title, ctx))
                    i = parsed.nextIndex
                    continue
                }
            }

            // 5. Link [text](url "title") or [text][ref]
            if (ch == '[' && i < noBracketAtOrAfter) {
                val parsed = parseLinkOrImage(text, i, ctx)
                if (parsed != null) {
                    val safeHref = sanitizeHref(parsed.url)
                    if (safeHref != null) {
                        sb.append("<a href=\"").append(escapeHtmlAttr(safeHref)).append("\"")
                        if (!parsed.title.isNullOrEmpty()) {
                            sb.append(" title=\"").append(escapeHtmlAttr(parsed.title)).append("\"")
                        }
                        sb.append(">").append(renderInline(parsed.label, ctx, depth + 1)).append("</a>")
                    } else {
                        sb.append(renderInline(parsed.label, ctx, depth + 1))
                    }
                    i = parsed.nextIndex
                    continue
                } else if (text.indexOf(']', i + 1) < 0 && i < noBracketAtOrAfter) {
                    noBracketAtOrAfter = i
                }
            }

            // 6. Bold + Italic (*** or ___)
            if ((ch == '*' || ch == '_') && i + 2 < n && text[i + 1] == ch && text[i + 2] == ch) {
                val limit = if (ch == '*') noStar3AtOrAfter else noUnder3AtOrAfter
                if (i < limit && (ch == '*' || isWordBoundaryLeft(text, i))) {
                    val delim = if (ch == '*') "***" else "___"
                    val close = findClosingDelimiter(text, i + 3, delim, requireWordBoundary = ch == '_')
                    if (close > i + 3) {
                        sb.append("<strong><em>").append(renderInline(text.substring(i + 3, close), ctx, depth + 1)).append("</em></strong>")
                        i = close + 3
                        continue
                    } else if (close < 0) {
                        if (ch == '*') noStar3AtOrAfter = i else noUnder3AtOrAfter = i
                    }
                }
            }

            // 7. Bold (** or __)
            if ((ch == '*' || ch == '_') && i + 1 < n && text[i + 1] == ch) {
                val limit = if (ch == '*') noStar2AtOrAfter else noUnder2AtOrAfter
                if (i < limit && (ch == '*' || isWordBoundaryLeft(text, i))) {
                    val delim = if (ch == '*') "**" else "__"
                    val close = findClosingDelimiter(text, i + 2, delim, requireWordBoundary = ch == '_')
                    if (close > i + 2) {
                        sb.append("<strong>").append(renderInline(text.substring(i + 2, close), ctx, depth + 1)).append("</strong>")
                        i = close + 2
                        continue
                    } else if (close < 0) {
                        if (ch == '*') noStar2AtOrAfter = i else noUnder2AtOrAfter = i
                    }
                }
            }

            // 8. Strikethrough (~~)
            if (ch == '~' && i + 1 < n && text[i + 1] == '~' && i < noTilde2AtOrAfter) {
                val close = findClosingDelimiter(text, i + 2, "~~", requireWordBoundary = false)
                if (close > i + 2) {
                    sb.append("<del>").append(renderInline(text.substring(i + 2, close), ctx, depth + 1)).append("</del>")
                    i = close + 2
                    continue
                } else if (close < 0) {
                    noTilde2AtOrAfter = i
                }
            }

            // 9. Italic (* or _)
            if (ch == '*' || ch == '_') {
                val limit = if (ch == '*') noStarAtOrAfter else noUnderAtOrAfter
                if (i < limit && (ch == '*' || isWordBoundaryLeft(text, i))) {
                    val close = findSingleItalicClose(text, i + 1, ch)
                    if (close > i + 1) {
                        sb.append("<em>").append(renderInline(text.substring(i + 1, close), ctx, depth + 1)).append("</em>")
                        i = close + 1
                        continue
                    } else if (close < 0) {
                        if (ch == '*') noStarAtOrAfter = i else noUnderAtOrAfter = i
                    }
                }
            }

            // 10. Bare URL autolink (https://... or http://...)
            if ((ch == 'h' || ch == 'H') &&
                (text.regionMatches(i, "https://", 0, 8, ignoreCase = true) ||
                    text.regionMatches(i, "http://", 0, 7, ignoreCase = true)) &&
                (i == 0 || !text[i - 1].isLetterOrDigit())
            ) {
                var end = i
                var openParens = 0
                var closeParens = 0
                while (end < n && !text[end].isWhitespace() && text[end] !in URL_STOP_CHARS) {
                    if (text[end] == '(') openParens++
                    else if (text[end] == ')') closeParens++
                    end++
                }
                while (end > i && text[end - 1] in URL_TRAIL_CHARS) {
                    if (text[end - 1] == ')') {
                        if (openParens >= closeParens) break
                        closeParens--
                    }
                    end--
                }
                val url = text.substring(i, end)
                sb.append("<a href=\"").append(escapeHtmlAttr(url)).append("\">").append(escapeHtml(url)).append("</a>")
                i = end
                continue
            }

            sb.append(escapeHtmlChar(ch))
            i++
        }
        return sb.toString()
    }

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

    private fun isWordBoundaryLeft(text: String, pos: Int): Boolean =
        pos == 0 || !text[pos - 1].isLetterOrDigit()

    private fun isWordBoundaryRight(text: String, posAfter: Int): Boolean =
        posAfter >= text.length || !text[posAfter].isLetterOrDigit()

    private fun findClosingDelimiter(
        text: String,
        start: Int,
        delim: String,
        requireWordBoundary: Boolean,
    ): Int {
        var i = start
        val n = text.length
        while (i <= n - delim.length) {
            if (text[i] == '\\') {
                i += 2
                continue
            }
            if (text[i] == '`') {
                var ticks = 0
                while (i + ticks < n && text[i + ticks] == '`') ticks++
                val close = findClosingTicks(text, i + ticks, ticks)
                i = if (close >= 0) close + ticks else i + ticks
                continue
            }
            if (text.startsWith(delim, i) && !text[i - 1].isWhitespace()) {
                if (!requireWordBoundary || isWordBoundaryRight(text, i + delim.length)) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun findSingleItalicClose(text: String, start: Int, marker: Char): Int {
        if (start >= text.length || text[start].isWhitespace()) return -1
        var i = start
        val n = text.length
        while (i < n) {
            if (text[i] == '\\') {
                i += 2
                continue
            }
            if (text[i] == '`') {
                var ticks = 0
                while (i + ticks < n && text[i + ticks] == '`') ticks++
                val close = findClosingTicks(text, i + ticks, ticks)
                i = if (close >= 0) close + ticks else i + ticks
                continue
            }
            if (text[i] == marker) {
                // Skip double markers like ** inside *...*
                if (i + 1 < n && text[i + 1] == marker) {
                    i += 2
                    continue
                }
                if (!text[i - 1].isWhitespace() && (marker == '*' || isWordBoundaryRight(text, i + 1))) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private data class ParsedLink(val label: String, val url: String, val title: String?, val nextIndex: Int)

    private fun parseLinkOrImage(text: String, openBracketIdx: Int, ctx: RenderContext): ParsedLink? {
        val n = text.length
        // Find matching ']', respecting nested [...] and inline code
        var depth = 0
        var i = openBracketIdx
        var closeBracket = -1
        while (i < n) {
            val ch = text[i]
            if (ch == '\\') {
                i += 2
                continue
            }
            if (ch == '`') {
                var ticks = 0
                while (i + ticks < n && text[i + ticks] == '`') ticks++
                val close = findClosingTicks(text, i + ticks, ticks)
                i = if (close >= 0) close + ticks else i + ticks
                continue
            }
            if (ch == '[') depth++
            else if (ch == ']') {
                depth--
                if (depth == 0) {
                    closeBracket = i
                    break
                }
            }
            i++
        }
        if (closeBracket < 0) return null
        val label = text.substring(openBracketIdx + 1, closeBracket)
        val after = closeBracket + 1

        // Inline link: [label](url "title")
        if (text.getOrNull(after) == '(') {
            var p = after + 1
            while (p < n && text[p].isWhitespace()) p++
            var parenDepth = 0
            val urlStart = p
            var urlEnd = -1
            var title: String? = null
            var closeParen = -1

            if (p < n && text[p] == '<') {
                val closeAngle = text.indexOf('>', p + 1)
                if (closeAngle < 0) return null
                urlEnd = closeAngle
                p = closeAngle + 1
            } else {
                while (p < n) {
                    val c = text[p]
                    if (c == '\\' && p + 1 < n) {
                        p += 2
                        continue
                    }
                    if (c == '(') {
                        parenDepth++
                        p++
                    } else if (c == ')') {
                        if (parenDepth == 0) {
                            urlEnd = p
                            closeParen = p
                            break
                        }
                        parenDepth--
                        p++
                    } else if (c.isWhitespace() && parenDepth == 0) {
                        urlEnd = p
                        break
                    } else {
                        p++
                    }
                }
            }
            if (urlEnd < 0) return null
            val rawUrl = text.substring(if (text[urlStart] == '<') urlStart + 1 else urlStart, urlEnd).trim()

            if (closeParen < 0) {
                while (p < n && text[p].isWhitespace()) p++
                if (p < n && (text[p] == '"' || text[p] == '\'')) {
                    val quote = text[p]
                    val titleStart = p + 1
                    var q = titleStart
                    while (q < n && text[q] != quote) {
                        if (text[q] == '\\' && q + 1 < n) q += 2 else q++
                    }
                    if (q >= n) return null
                    title = text.substring(titleStart, q)
                    p = q + 1
                    while (p < n && text[p].isWhitespace()) p++
                }
                if (p < n && text[p] == ')') {
                    closeParen = p
                } else {
                    return null
                }
            }
            return ParsedLink(label, rawUrl, title, closeParen + 1)
        }

        // Reference link: [label][ref] or [label][]
        if (text.getOrNull(after) == '[') {
            val closeRef = text.indexOf(']', after + 1)
            if (closeRef > after) {
                val refKey = text.substring(after + 1, closeRef).ifBlank { label }.trim().lowercase(Locale.ROOT)
                val def = ctx.referenceDefinitions[refKey] ?: return null
                return ParsedLink(label, def.url, def.title, closeRef + 1)
            }
        }

        // Shortcut reference link: [label]
        val shortcut = ctx.referenceDefinitions[label.trim().lowercase(Locale.ROOT)]
        if (shortcut != null) {
            return ParsedLink(label, shortcut.url, shortcut.title, after)
        }
        return null
    }

    private fun sanitizeHref(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("#")) return trimmed
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:")) {
            return trimmed
        }
        return null
    }

    private fun renderImageHtml(alt: String, src: String, title: String?, ctx: RenderContext): String {
        val trimmed = src.trim()
        val resolvedSrc = resolveLocalImageUrl(trimmed, ctx)
        if (resolvedSrc != null) {
            val titleAttr = if (!title.isNullOrEmpty()) " title=\"${escapeHtmlAttr(title)}\"" else ""
            return "<img src=\"${escapeHtmlAttr(resolvedSrc)}\" alt=\"${escapeHtmlAttr(alt)}\"$titleAttr/>"
        }
        val label = alt.ifBlank { trimmed.substringAfterLast('/').ifBlank { "Image" } }
        return "<span class=\"img-fallback\">&#128444; ${escapeHtml(label)}</span>"
    }

    private fun sanitizeRasterDataUri(src: String): String? {
        if (src.length > MAX_DATA_URI_CHARS) return null
        val commaIdx = src.indexOf(',')
        if (commaIdx <= 0) return null
        val header = src.substring(0, commaIdx + 1).lowercase(Locale.ROOT)
        val safeHeader = when (header) {
            "data:image/png;base64," -> "data:image/png;base64,"
            "data:image/jpeg;base64,", "data:image/jpg;base64," -> "data:image/jpeg;base64,"
            "data:image/gif;base64," -> "data:image/gif;base64,"
            "data:image/webp;base64," -> "data:image/webp;base64,"
            else -> return null
        }
        val payload = src.substring(commaIdx + 1).filterNot { it.isWhitespace() }
        if (payload.isEmpty() || !BASE64_PAYLOAD_REGEX.matches(payload)) return null
        return safeHeader + payload
    }

    private fun resolveLocalImageUrl(src: String, ctx: RenderContext): String? {
        val lower = src.lowercase(Locale.ROOT)
        // Allow strictly validated raster Base64 data URIs (never pass unvalidated/unescaped data URIs)
        if (lower.startsWith("data:")) {
            return sanitizeRasterDataUri(src)
        }
        // Reject remote URLs and non-relative schemes in offline mode
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.contains("://")) {
            return null
        }
        val baseDir = ctx.baseDirectory ?: return null

        val cleanPath = src.substringBefore('#').substringBefore('?')
        val decodedPath = runCatching { URLDecoder.decode(cleanPath.replace("+", "%2B"), "UTF-8") }.getOrDefault(cleanPath)
        val candidate = runCatching { File(baseDir, decodedPath).canonicalFile }.getOrNull() ?: return null

        // Strictly confine image resolution to baseDirectory subtree to prevent path traversal
        val basePath = baseDir.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
        if (!candidate.path.startsWith(basePath) && candidate.path != baseDir.path) {
            return null
        }
        if (!candidate.isFile || !candidate.canRead()) return null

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
        val maxForType = if (mime == "image/svg+xml") MAX_SVG_IMAGE_BYTES else MAX_INLINE_IMAGE_BYTES
        val len = candidate.length()
        if (len <= 0L || len > maxForType) return null

        if (ctx.useVirtualImageUrls) {
            return ctx.registerLocalImage(candidate, mime)
        }

        if (ctx.totalInlinedImageBytes >= MAX_TOTAL_IMAGE_BYTES || ctx.totalInlinedImageBytes + len > MAX_TOTAL_IMAGE_BYTES) {
            return null
        }
        val bytes = runCatching { candidate.readBytes() }.getOrNull() ?: return null
        ctx.totalInlinedImageBytes += bytes.size
        val b64 = Base64.getEncoder().encodeToString(bytes)
        return "data:$mime;base64,$b64"
    }

    // ------------------------- HTML Document & CSS -------------------------

    private fun buildDocumentHtml(bodyHtml: String, theme: MarkdownThemeColors, scale: Float): String {
        val basePt = formatNum(15f * scale)
        val codePt = formatNum(13.2f * scale)
        return buildString(bodyHtml.length + 4096) {
            append("<!DOCTYPE html><html><head><meta charset=\"UTF-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, minimum-scale=0.5, maximum-scale=3.0, user-scalable=yes\">")
            append("<style>")
            append(
                """
                * { box-sizing: border-box; }
                html, body {
                    margin: 0;
                    padding: 0;
                    background: ${theme.surfaceBg};
                    color: ${theme.textPrimary};
                    font-family: "Noto Sans SC", "PingFang SC", "Microsoft YaHei", -apple-system, Roboto, sans-serif;
                    font-size: ${basePt}px;
                    line-height: 1.72;
                    -webkit-text-size-adjust: 100%;
                    word-wrap: break-word;
                    overflow-wrap: break-word;
                }
                article.md-body {
                    max-width: 820px;
                    margin: 0 auto;
                    padding: 18px 18px 40px 18px;
                }
                h1, h2, h3, h4, h5, h6 {
                    margin: 1.35em 0 0.55em 0;
                    font-weight: 700;
                    line-height: 1.32;
                    color: ${theme.textPrimary};
                }
                article.md-body > :first-child { margin-top: 0; }
                h1 { font-size: 1.75em; padding-bottom: 0.28em; border-bottom: 1px solid ${theme.border}; }
                h2 { font-size: 1.42em; padding-bottom: 0.22em; border-bottom: 1px solid ${theme.border}; }
                h3 { font-size: 1.2em; }
                h4 { font-size: 1.05em; }
                h5 { font-size: 0.95em; }
                h6 { font-size: 0.9em; color: ${theme.textMuted}; }
                p { margin: 0 0 0.85em 0; }
                a { color: ${theme.accent}; text-decoration: none; }
                a:active { text-decoration: underline; }
                strong { font-weight: 700; }
                del { color: ${theme.textMuted}; }
                hr {
                    border: none;
                    border-top: 1px solid ${theme.border};
                    margin: 1.4em 0;
                }
                ul, ol {
                    margin: 0 0 0.9em 0;
                    padding-left: 1.55em;
                }
                li { margin: 0.25em 0; }
                li > ul, li > ol { margin-top: 0.25em; margin-bottom: 0.25em; }
                li.task-item {
                    list-style: none;
                    margin-left: -1.35em;
                    display: flex;
                    align-items: flex-start;
                    gap: 0.5em;
                }
                .task-box {
                    flex: 0 0 auto;
                    display: inline-flex;
                    align-items: center;
                    justify-content: center;
                    width: 1.05em;
                    height: 1.05em;
                    margin-top: 0.34em;
                    border-radius: 4px;
                    border: 1.5px solid ${theme.border};
                    font-size: 0.78em;
                    line-height: 1;
                }
                .task-box.checked {
                    background: ${theme.accent};
                    border-color: ${theme.accent};
                    color: #FFFFFF;
                    font-weight: 700;
                }
                .task-body { flex: 1 1 auto; min-width: 0; }
                blockquote {
                    margin: 0 0 0.95em 0;
                    padding: 0.65em 1em;
                    border-left: 3.5px solid ${theme.accent};
                    background: ${theme.blockquoteBg};
                    border-radius: 0 10px 10px 0;
                    color: ${theme.textMuted};
                }
                blockquote > :last-child { margin-bottom: 0; }
                .callout {
                    margin: 0 0 0.95em 0;
                    padding: 0.7em 1em;
                    border-left: 4px solid ${theme.accent};
                    background: ${theme.blockquoteBg};
                    border-radius: 0 10px 10px 0;
                }
                .callout > :last-child { margin-bottom: 0; }
                .callout-title {
                    font-weight: 700;
                    font-size: 0.88em;
                    letter-spacing: 0.02em;
                    margin-bottom: 0.35em;
                    color: ${theme.accent};
                }
                .callout-tip { border-left-color: #16A34A; }
                .callout-tip .callout-title { color: ${if (theme.isDark) "#4ADE80" else "#15803D"}; }
                .callout-important { border-left-color: #9333EA; }
                .callout-important .callout-title { color: ${if (theme.isDark) "#C084FC" else "#7E22CE"}; }
                .callout-warning { border-left-color: #D97706; }
                .callout-warning .callout-title { color: ${if (theme.isDark) "#FBBF24" else "#B45309"}; }
                .callout-caution { border-left-color: #DC2626; }
                .callout-caution .callout-title { color: ${if (theme.isDark) "#F87171" else "#B91C1C"}; }
                code {
                    font-family: "JetBrains Mono", "Fira Code", ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
                    font-size: 0.88em;
                    background: ${theme.codeBg};
                    color: ${theme.codeText};
                    padding: 0.14em 0.38em;
                    border-radius: 5px;
                }
                .code-block {
                    margin: 0 0 1em 0;
                    background: ${theme.codeBg};
                    border: 1px solid ${theme.border};
                    border-radius: 12px;
                    overflow: hidden;
                }
                .code-lang {
                    padding: 5px 12px;
                    font-size: 0.75em;
                    font-weight: 600;
                    text-transform: uppercase;
                    letter-spacing: 0.04em;
                    color: ${theme.textMuted};
                    border-bottom: 1px solid ${theme.border};
                }
                .code-block pre {
                    margin: 0;
                    padding: 12px 14px;
                    overflow-x: auto;
                    -webkit-overflow-scrolling: touch;
                }
                .code-block pre code {
                    background: transparent;
                    padding: 0;
                    border-radius: 0;
                    font-size: ${codePt}px;
                    line-height: 1.55;
                    white-space: pre;
                }
                .tok-kw { color: ${theme.keywordColor}; font-weight: 600; }
                .tok-str { color: ${theme.stringColor}; }
                .tok-com { color: ${theme.commentColor}; font-style: italic; }
                .tok-num { color: ${theme.numberColor}; }
                .table-wrap {
                    width: 100%;
                    overflow-x: auto;
                    -webkit-overflow-scrolling: touch;
                    margin: 0 0 1em 0;
                    border: 1px solid ${theme.border};
                    border-radius: 10px;
                }
                table {
                    width: 100%;
                    border-collapse: collapse;
                    font-size: 0.92em;
                }
                th, td {
                    padding: 8px 11px;
                    border-bottom: 1px solid ${theme.border};
                    border-right: 1px solid ${theme.border};
                    vertical-align: top;
                }
                th:last-child, td:last-child { border-right: none; }
                tr:last-child td { border-bottom: none; }
                thead th {
                    background: ${theme.tableHeaderBg};
                    font-weight: 700;
                }
                tbody tr:nth-child(even) {
                    background: ${theme.tableStripeBg};
                }
                img {
                    max-width: 100%;
                    height: auto;
                    border-radius: 8px;
                    display: inline-block;
                    vertical-align: middle;
                    margin: 0.35em 0;
                }
                .img-fallback {
                    display: inline-block;
                    padding: 4px 10px;
                    border-radius: 8px;
                    background: ${theme.codeBg};
                    border: 1px solid ${theme.border};
                    color: ${theme.textMuted};
                    font-size: 0.85em;
                }
                .front-matter {
                    margin: 0 0 1.2em 0;
                    border: 1px solid ${theme.border};
                    border-radius: 10px;
                    overflow: hidden;
                    background: ${theme.cardBg};
                }
                .front-matter table {
                    font-size: 0.86em;
                }
                .front-matter th {
                    width: 30%;
                    text-align: left;
                    color: ${theme.textMuted};
                    background: ${theme.tableHeaderBg};
                    font-weight: 600;
                }
                """.trimIndent(),
            )
            append("</style></head><body><article class=\"md-body\">")
            append(bodyHtml)
            append("</article></body></html>")
        }
    }

    private fun escapeHtml(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) sb.append(escapeHtmlChar(c))
        return sb.toString()
    }

    private fun escapeHtmlAttr(text: String): String =
        escapeHtml(text).replace("\"", "&quot;").replace("'", "&#39;")

    private fun escapeHtmlChar(c: Char): String = when (c) {
        '&' -> "&amp;"
        '<' -> "&lt;"
        '>' -> "&gt;"
        else -> c.toString()
    }

    private fun formatNum(value: Float): String = String.format(Locale.US, "%.1f", value)
}
