package com.origami.files.data.office

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A layout pass produces density-independent pages. No screen geometry is consulted here. */
internal class WordPaginator(
    private val metrics: WordMetrics = standardWordMetrics,
    private val checkpoint: () -> Unit = {},
) {
    private class Page(val section: WordSection, val number: Int, val first: Boolean) {
        val ink = mutableListOf<PaperInk>()
    }
    private data class Frame(val start: Int, val end: Int, val top: Float, val height: Float, val column: Int)
    private data class Exclusion(val left: Float, val top: Float, val right: Float, val bottom: Float)

    private val pages = mutableListOf<Page>()
    private val frames = mutableListOf<Frame>()
    private val floats = mutableListOf<Exclusion>()
    private lateinit var section: WordSection
    private var column = 0
    private var y = 0f
    private var top = 0f
    private var after = 0f
    private var pending: DocBlock? = null
    private var hasPicture = false
    private val page get() = pages.last()
    private val paper get() = section.paper
    private val bottom get() = max(paper.marginTopPt + 12f, paper.heightPt - paper.marginBottomPt)
    private val colWidth get() = section.columns[column].width
    private fun colLeft(index: Int): Float {
        var left = paper.marginLeftPt
        for (i in 0 until index) left += section.columns[i].width + section.columns[i].gap
        return left
    }

    fun layout(doc: ParsedDocument.Word): List<WordSheet> {
        val parts = doc.sections.ifEmpty {
            val layout = doc.pageLayout
            val width = (layout.widthPt - layout.marginLeftPt - layout.marginRightPt).coerceAtLeast(24f)
            listOf(WordSection(layout, doc.blocks.map(::simpleParagraph), listOf(WordColumn(width))))
        }
        pages.clear()
        for ((index, next) in parts.withIndex()) {
            checkpoint()
            val continuous = pages.isNotEmpty() && next.start == "continuous" && pending == null &&
                next.paper == section.paper
            if (continuous) {
                y = finishColumns(balance = true)
                section = next
                top = y
                column = 0
                frames.clear()
                after = 0f
            } else {
                if (pages.isNotEmpty()) finishColumns(balance = false)
                section = next
                val parity = when (next.start) { "oddPage" -> 1; "evenPage" -> 0; else -> null }
                if (pages.isNotEmpty() && parity != null && (pages.size + 1) % 2 != parity) newPage()
                newPage(first = true)
            }
            for ((i, paragraph) in next.paragraphs.withIndex()) {
                checkpoint()
                if (paragraph.sectionEnd && paragraph.parts.isEmpty() &&
                    (pending != null || y + section.grid > bottom)
                ) continue
                if (pending != null) advance(pending == DocBlock.PageBreak)
                if (paragraph.pageBefore && (column > 0 || y > top)) advance(pageBreak = true)
                val table = paragraph.parts.singleOrNull() as? DocBlock.Table
                if (table != null) {
                    table(table)
                } else {
                    paragraph(paragraph, next.paragraphs.getOrNull(i + 1))
                }
            }
            // A continuous section below the columns needs a shared baseline.
            // On the final sheet Word fills each column before moving to the next.
            if (index == parts.lastIndex) finishColumns(balance = false)
        }
        return pages.mapIndexed { index, current ->
            checkpoint()
            val sec = current.section
            fun band(choices: Map<String, List<WordBandLine>>, header: Boolean) {
                val lines = when {
                    current.first && sec.titlePage -> choices["first"]
                    (index + 1) % 2 == 0 && choices.containsKey("even") -> choices["even"]
                    else -> choices["default"]
                } ?: return
                val lastRow = lines.maxOfOrNull { it.row } ?: return
                for (item in lines) {
                    val size = item.size
                    val runs = item.runs.map { run ->
                        val text = run.text.replace(WordSections.PAGE, formatPageNumber(current.number, sec.pageFormat))
                            .replace(WordSections.PAGES, pages.size.toString())
                        run.copy(text = text, fontSizeSp = (run.fontSizeSp ?: size).coerceIn(5f, 60f))
                    }
                    val align = when (item.alignment) {
                        "outside" -> if (index % 2 == 0) "right" else "left"
                        "inside" -> if (index % 2 == 0) "left" else "right"
                        else -> item.alignment
                    }
                    val label = WordParagraph(
                        parts = listOf(DocBlock.Paragraph(runs)), markSize = size,
                        alignment = parseWordAlignment(align) ?: DocAlign.LEFT,
                        line = size, lineRule = "exact", snap = false,
                    )
                    val layout = WordLineLayout(label, sec, metrics)
                    var lineY = if (header) sec.headerDistance + item.row * size * 1.2f
                        else sec.paper.heightPt - sec.footerDistance - size * (1.15f + (lastRow - item.row) * 1.2f)
                    var at = 0
                    while (at < layout.length && lineY < sec.paper.heightPt) {
                        val line = layout.line(at, sec.paper.marginLeftPt, lineY, sec.width)
                        current.ink.addAll(line.ink)
                        at = line.end
                        lineY += size * 1.2f
                    }
                }
            }
            band(sec.headers, true)
            band(sec.footers, false)
            WordSheet(sec.paper, current.ink)
        }
    }

    private fun newPage(first: Boolean = false) {
        checkpoint()
        check(pages.size < 5000) { AppStrings.get(R.string.err_office_too_large) }
        val number = if (first) section.pageNumber else null
        pages.add(Page(section, number ?: ((pages.lastOrNull()?.number ?: 0) + 1), first))
        frames.clear()
        floats.clear()
        column = 0
        top = paper.marginTopPt
        y = top
        after = 0f
        pending = null
        hasPicture = false
    }

    private fun advance(pageBreak: Boolean = false) {
        if (!pageBreak && column < section.columns.lastIndex) {
            column++
            y = top
            after = 0f
            pending = null
        } else {
            finishColumns(balance = false)
            newPage()
        }
    }

    private fun finishColumns(balance: Boolean): Float {
        if (section.columns.size == 1) return y
        val sameWidth = section.columns.all { kotlin.math.abs(it.width - section.columns[0].width) < 0.2f }
        val grid = section.grid.takeIf { it > 0f } ?: 1f
        var last = if (column == 0) y else top + floor((bottom - top) / grid) * grid
        if (balance && sameWidth && !hasPicture && frames.size > 1) {
            val target = ceil(frames.sumOf { it.height.toDouble() }.toFloat() / section.columns.size / grid - .001f) * grid
            var cursor = 0f
            var c = 0
            last = top
            for (frame in frames) {
                if (cursor > 0f && cursor + frame.height > target + .02f && c < section.columns.lastIndex) {
                    c++
                    cursor = 0f
                }
                val dx = colLeft(c) - colLeft(frame.column)
                for (j in frame.start until frame.end) {
                    page.ink[j] = page.ink[j].move(dx, top + cursor - frame.top)
                }
                cursor += frame.height
                last = max(last, top + cursor)
            }
        }
        if (section.separator && last > top) {
            for (i in 1..section.columns.lastIndex) {
                val x = colLeft(i) - section.columns[i - 1].gap * .5f
                page.ink.add(PaperInk.Box(x, top, .75f, last - top, 0xFF000000.toInt(), fill = true))
            }
        }
        return last
    }

    private fun interval(at: Float, height: Float): Pair<Float, Float> {
        var left = colLeft(column)
        var right = left + colWidth
        for (area in floats) {
            if (area.bottom <= at || area.top >= at + height || area.right <= left || area.left >= right) continue
            if (area.left - left > right - area.right) right = min(right, area.left) else left = max(left, area.right)
        }
        return left to right - left
    }

    private fun anchor(image: DocBlock.Image) {
        val a = image.anchor ?: return
        val w = image.widthPt ?: 100f
        val h = image.heightPt ?: 100f
        val xOrigin = when (a.horizontal) {
            "page" -> 0f
            "margin" -> paper.marginLeftPt
            else -> interval(y, max(section.grid, 1f)).first
        }
        val xRoom = when (a.horizontal) {
            "page" -> paper.widthPt
            "margin" -> section.width
            else -> colWidth
        }
        val yOrigin = when (a.vertical) {
            "page" -> 0f
            "margin" -> paper.marginTopPt
            else -> y
        }
        val yRoom = if (a.vertical == "page") paper.heightPt else section.height
        val x = xOrigin + when (a.alignX) {
            "center" -> (xRoom - w) / 2
            "right" -> xRoom - w
            else -> a.x
        }
        val pos = yOrigin + when (a.alignY) {
            "center" -> (yRoom - h) / 2
            "bottom" -> yRoom - h
            else -> a.y
        }
        val picture = PaperInk.Picture(x, pos, w, h, image)
        if (a.behind) page.ink.add(0, picture) else page.ink.add(picture)
        hasPicture = true
        if (a.wrap != "wrapNone") {
            val across = a.wrap == "wrapTopAndBottom"
            val effects = image.effects
            floats.add(Exclusion(
                if (across) 0f else x - a.left - effects.left, pos - a.top - effects.top,
                if (across) paper.widthPt else x + w + a.right + effects.right, pos + h + a.bottom + effects.bottom,
            ))
        }
    }

    private fun paragraph(p: WordParagraph, next: WordParagraph?) {
        val layout = WordLineLayout(p, section, metrics)
        if (y > top) y += max(after, p.before)
        else if (page.first && column == 0 && page.ink.isEmpty() &&
            y + p.before + max(p.markSize, section.grid) <= bottom
        ) y += p.before
        after = 0f
        if (y + max(1f, section.grid) > bottom && y > top) advance()
        for (image in layout.anchors) anchor(image)
        var from = 0
        while (from < layout.length) {
            checkpoint()
            if (pending != null) advance(pending == DocBlock.PageBreak)
            val lines = mutableListOf<PaperLine>()
            var at = y
            var allocated = y
            var i = from
            var overflowLast = false
            while (i < layout.length) {
                val skip = max(1f, section.grid.takeIf { it > 0f } ?: p.markSize * 1.2f)
                val (left, room) = interval(at, skip)
                if (room < min(colWidth, p.markSize * 2) && at < bottom) {
                    val clear = floats.filter {
                        it.bottom > at && it.top < at + skip &&
                            it.right > colLeft(column) && it.left < colLeft(column) + colWidth
                    }.minOfOrNull { it.bottom }
                    at = clear ?: (at + skip)
                    continue
                }
                val row = layout.line(i, left, at, room)
                // The bottom leading is allowed outside the text rectangle, the ink is not.
                val permitsLeading = (section.grid > 0f && at + (row.height + row.textHeight) / 2 <= bottom + .05f) ||
                    row.ink.any { it is PaperInk.Picture }
                val fits = at + row.height <= bottom + .05f || (permitsLeading && row.ink.isNotEmpty() && row.ink.all {
                    when (it) {
                        is PaperInk.Text -> it.y + it.size <= bottom + .05f
                        is PaperInk.Picture -> it.y + it.height <= bottom + .05f
                        is PaperInk.Box -> true
                    }
                })
                if (!fits && (lines.isNotEmpty() || y > top)) {
                    overflowLast = row.end == layout.length
                    break
                }
                at += row.height
                lines.add(row.copy(height = at - allocated))
                allocated = at
                i = row.end
                if (row.forceBreak != null) break
            }
            if (lines.isEmpty()) {
                advance()
                continue
            }
            if (i < layout.length && lines.last().forceBreak == null) {
                if (y > top && from == 0 && (p.keepLines ||
                    (p.widowControl && (lines.size == 1 || (lines.size == 2 && overflowLast))))
                ) {
                    advance()
                    continue
                }
                if (overflowLast && p.widowControl && lines.size > 2) lines.removeAt(lines.lastIndex)
            } else if (p.keepNext && next != null && y > top && from == 0 &&
                at + max(section.grid, next.markSize * 1.2f) > bottom
            ) {
                advance()
                continue
            }
            for (row in lines) {
                val start = page.ink.size
                page.ink.addAll(row.ink)
                if (row.ink.any { it is PaperInk.Picture }) hasPicture = true
                if (section.columns.size > 1) frames.add(Frame(start, page.ink.size, y, row.height, column))
                y += row.height
                from = row.end
                pending = row.forceBreak
            }
            if (from < layout.length) advance(pending == DocBlock.PageBreak)
        }
        after = p.after
    }

    private fun table(table: DocBlock.Table) {
        for (group in WordTableLayout.groups(table, colWidth, section, metrics, checkpoint)) {
            checkpoint()
            if (y + group.height > bottom && y > top) advance()
            hasPicture = true
            val left = colLeft(column)
            if (group.height <= bottom - y) {
                for (part in group.ink) page.ink.add(part.move(left, y))
                y += group.height
                continue
            }
            // A cell taller than one sheet must not lose its remaining lines.
            var offset = 0f
            while (offset < group.height) {
                checkpoint()
                var end = min(group.height, offset + bottom - y)
                for (part in group.ink) {
                    if (part is PaperInk.Text && part.y > offset && part.y < end && part.y + part.size > end) {
                        end = part.y
                    }
                }
                if (end <= offset) end = group.height
                for (part in group.ink) {
                    if (part is PaperInk.Box) {
                        val upper = max(part.y, offset)
                        val lower = min(part.y + part.height, end)
                        if (upper < lower) page.ink.add(part.copy(x = colLeft(column) + part.x,
                            y = y + upper - offset, height = lower - upper))
                    } else if (part.y >= offset && part.y < end) page.ink.add(part.move(colLeft(column), y - offset))
                }
                y += end - offset
                offset = end
                if (offset < group.height) {
                    advance()
                    hasPicture = true
                }
            }
        }
        after = 0f
    }
}

internal fun simpleParagraph(block: DocBlock): WordParagraph = when (block) {
    is DocBlock.Paragraph -> WordParagraph(listOf(block),
        alignment = block.alignment, left = block.leftIndentPt ?: 0f, first = block.firstLineIndentPt ?: 0f,
        before = block.spaceBeforePt ?: 0f, after = block.spaceAfterPt ?: 0f, line = block.lineHeightRatio ?: 1f)
    is DocBlock.Heading -> WordParagraph(listOf(block), alignment = block.alignment, keepNext = true)
    is DocBlock.Image -> WordParagraph(listOf(block), alignment = block.alignment)
    else -> WordParagraph(listOf(block))
}

internal fun formatPageNumber(value: Int, format: String): String {
    if (value !in 1..3999) return value.toString()
    if (format == "upperLetter" || format == "lowerLetter") {
        var v = value
        var result = ""
        while (v > 0) {
            result = ('A' + (v - 1) % 26) + result
            v = (v - 1) / 26
        }
        return if (format == "upperLetter") result else result.lowercase()
    }
    if (format != "lowerRoman" && format != "upperRoman") return value.toString()
    var n = value
    val result = buildString {
        for ((amount, numeral) in listOf(1000 to "M", 900 to "CM", 500 to "D", 400 to "CD",
            100 to "C", 90 to "XC", 50 to "L", 40 to "XL", 10 to "X", 9 to "IX",
            5 to "V", 4 to "IV", 1 to "I")) {
            while (n >= amount) {
                n -= amount
                append(numeral)
            }
        }
    }
    return if (format == "upperRoman") result else result.lowercase()
}
