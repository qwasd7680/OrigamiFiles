package com.origami.files.data.office

import kotlin.math.ceil
import kotlin.math.max

/** Sizes and positions stay in points, independent of density, phone width, or zoom. */
internal sealed interface PaperInk {
    val x: Float
    val y: Float

    data class Text(
        override val x: Float,
        override val y: Float,
        val width: Float,
        val size: Float,
        val run: DocRun,
        val trimStart: Float = 0f,
        val trimEnd: Float = 0f,
    ) : PaperInk

    data class Picture(
        override val x: Float,
        override val y: Float,
        val width: Float,
        val height: Float,
        val image: DocBlock.Image,
    ) : PaperInk

    data class Box(
        override val x: Float,
        override val y: Float,
        val width: Float,
        val height: Float,
        val color: Int,
        val fill: Boolean = false,
    ) : PaperInk
}

internal fun PaperInk.move(dx: Float, dy: Float): PaperInk = when (this) {
    is PaperInk.Text -> copy(x = x + dx, y = y + dy)
    is PaperInk.Picture -> copy(x = x + dx, y = y + dy)
    is PaperInk.Box -> copy(x = x + dx, y = y + dy)
}

internal data class WordSheet(val paper: DocPageLayout, val ink: List<PaperInk>)

private const val CLOSING = "、。，；：？！）》】〉」』〕’”％］｝．"
private const val OPENING = "（《【〈「『〔‘“［｛"
private const val PUNCTUATION = "、。，；：！）》】〉」』〕’”］｝．·" + OPENING
private const val LATIN_MIDDLE = "'’.,:-‐/"

/** Hanging punctuation is language-sensitive in Word (MS-OI29500 §2.1.52). */
private fun canHang(c: Char, lang: String?): Boolean = when (lang?.substringBefore('-')) {
    "ja" -> c in ",.’”、。」』）］｝，．｡､"
    "ko" -> c in "!%),.:;?]}’”〉》」』！％），．：；？］｝"
    "zh" -> c in CLOSING || c in "!),.:;?]}．］｝" || (lang == "zh-cn" && c in "%>℃‰")
    else -> c in CLOSING
}

internal data class PaperLine(
    val end: Int,
    val height: Float,
    val ink: List<PaperInk>,
    val forceBreak: DocBlock? = null,
    val textHeight: Float = 0f,
)

private class Atom(
    val text: String,
    val run: DocRun?,
    val size: Float,
    val advance: Float,
    val image: DocBlock.Image? = null,
    val control: DocBlock? = null,
    val lineRatio: Float = 1.2f,
    val stretch: Float = 0f,
    val eastGap: Float = .25f,
) {
    val char = text.firstOrNull() ?: '\u0000'
    val ideograph = char.isLetter() && char.code >= 0x2e80 || (text.length > 1 && text.codePointAt(0) in 0x20000..0x323af)
    val latin = !ideograph && (char.isLetterOrDigit() || char == '_') &&
        !(isChinesePhonetic(char.code) && run?.latinPunctuation == false && run.eastAsianLanguage?.startsWith("zh") == true)
    val glue = char == '\u00a0' || char == '\u2011' || char == '\u202f' || char == '\u2060' || char == '\ufeff'
    val soft = char == '\u00ad' || char == '\u200b'
    val punctuation = char in PUNCTUATION && advance >= size * .9f * (run?.widthScale ?: 1f)
    var pairTrim = 0f
        private set
    val width get() = advance - pairTrim
    val markSpace get() = if (punctuation && pairTrim == 0f) advance * .5f else 0f
    val east = ideograph || punctuation
    val eastSide get() = east || (char.code >= 0xa0 && !latin && advance >= size * .9f)
    val breakAfter = char == '\n' || control != null
    val onGrid get() = run?.snapToGrid == true && !breakAfter && char != '\t'
    val ownCell get() = east || char.code in 0x3000..0x303f || char.code in 0xff01..0xff60

    fun kernWith(next: Atom) {
        if (punctuation && next.punctuation && (char !in OPENING || next.char in OPENING) &&
            run?.kernEnabled() == true && next.run?.kernEnabled() == true
        ) pairTrim = minOf(advance, next.advance) * .5f
    }
}

/** A paragraph is tokenized once. Rebreak only the unfinished tail when the available width changes. */
internal class WordLineLayout(
    private val p: WordParagraph,
    private val section: WordSection,
    private val metrics: WordMetrics,
) {
    private val atoms = mutableListOf<Atom>()
    private val modernJustify = section.modernSpacing && p.alignment == DocAlign.JUSTIFY
    private val pitch = section.cellPitchPt
    private val compress = section.compressPunctuation && pitch == 0f && (!section.modernSpacing || modernJustify)
    val length get() = atoms.size
    val anchors = mutableListOf<DocBlock.Image>()

    init {
        for (part in p.parts) when (part) {
            is DocBlock.Paragraph -> {
                part.listMarker?.let { append(DocRun("$it ", fontSizeSp = part.runs.firstOrNull()?.fontSizeSp)) }
                part.runs.forEach(::append)
            }
            is DocBlock.Heading -> part.runs.forEach(::append)
            is DocBlock.Image -> if (part.anchor != null) {
                anchors.add(part)
            } else {
                atoms.add(Atom("", null, 0f, (part.widthPt ?: 96f) + part.effects.left + part.effects.right, image = part))
            }
            DocBlock.PageBreak, DocBlock.ColumnBreak -> atoms.add(Atom("", null, 0f, 0f, control = part))
            DocBlock.Divider, is DocBlock.Table -> Unit
        }
        if (atoms.isEmpty() && anchors.isEmpty()) atoms.add(Atom("", null, p.markSize, 0f))
        if (section.balanceCharacterWidths) balanceSpaces()
        if (section.kernPunctuation && pitch == 0f) {
            for (i in 1 until atoms.size) atoms[i - 1].kernWith(atoms[i])
        }
    }

    /** In balanced documents a sequence of spaces touching East Asian text
     * uses half-width cells, even if the spaces are in a separate Latin run. */
    private fun balanceSpaces() {
        var i = 0
        while (i < atoms.size) {
            if (atoms[i].char != ' ') {
                i++
                continue
            }
            val start = i
            while (i < atoms.size && atoms[i].char == ' ') i++
            if (atoms.getOrNull(start - 1)?.eastSide != true && atoms.getOrNull(i)?.eastSide != true) continue
            for (j in start until i) {
                val a = atoms[j]
                val run = a.run ?: continue
                val width = max(0f, a.size * run.widthScale * .5f + run.spacingPt)
                val stretch = when {
                    modernJustify && pitch == 0f -> width * .25f
                    compress -> width * .5f
                    else -> 0f
                }
                atoms[j] = Atom(" ", run, a.size, width, lineRatio = a.lineRatio, stretch = stretch)
            }
        }
    }

    private fun append(source: DocRun) {
        val run = if (source.snapToGrid && section.characterSpacingPt != 0f) {
            source.copy(spacingPt = source.spacingPt + section.characterSpacingPt)
        } else source
        // With single/double-byte balancing enabled, Word applies tracking twice
        // to full-width East Asian characters, but the grid increment only once.
        val wideRun = if (section.balanceCharacterWidths && source.spacingPt != 0f) {
            run.copy(spacingPt = run.spacingPt + source.spacingPt)
        } else run
        val size = (run.fontSizeSp ?: p.markSize).coerceIn(1f, 400f)
        val em = metrics.advances(run)
        val height = metrics.lineHeight(run)
        val scale = run.widthScale * if (run.isSubscript || run.isSuperscript) .67f else 1f
        val halfAverage = WordFontMetrics.halfAverage(run)
        val floor = if (compress && halfAverage != null) {
            halfAverage * size * scale + run.spacingPt / 2f
        } else Float.POSITIVE_INFINITY
        var index = 0
        while (index < run.text.length) {
            val code = run.text.codePointAt(index)
            val next = wordClusterEnd(run.text, index)
            var advance = 0f
            var i = index
            while (i < next) {
                val c = run.text.codePointAt(i)
                if (!isWordControl(c)) {
                    advance += em?.get(i) ?: metrics.advance(c, run)
                }
                i += Character.charCount(c)
            }
            if (next > index + Character.charCount(code) && code >= 0x1f000) advance = advance.coerceAtMost(1.2f)
            // Word positions scaled type on a twip grid.
            val width = advance * size * scale
            val measured = if (run.widthScale == 1f) width else kotlin.math.round(width * 20f) / 20f
            val style = if (advance >= .9f && (code in 0x2e80..0xd7af || code in 0xf900..0xfaff ||
                code in 0xff01..0xff60 || code in 0x20000..0x323af || code in 0x2010..0x2026)
            ) wideRun else run
            val w = if (isWordControl(code)) 0f else max(0f, measured + style.spacingPt)
            val stretch = when {
                code != 32 -> 0f
                modernJustify && pitch == 0f -> w * .25f
                else -> (w - floor).coerceIn(0f, w)
            }
            if (code != 13) atoms.add(Atom(run.text.substring(index, next), style, size, w, lineRatio = height,
                stretch = stretch, eastGap = if (section.balanceCharacterWidths) .25f else halfAverage ?: .25f))
            index = next
        }
    }

    /** Tab stops are measured from the column edge, not from the previous word or the first-line indent. */
    private fun span(index: Int, current: Float): Float {
        val atom = atoms[index]
        if (atom.char != '\t') return atom.width
        for (tab in p.tabs) {
            if (tab.position <= current + .01f) continue
            var advance = tab.position - current
            if (tab.alignment in listOf("center", "right", "end", "decimal")) {
                var following = 0f
                for (j in index + 1 until atoms.size) {
                    val next = atoms[j]
                    if (next.breakAfter || next.char == '\t' || tab.alignment == "decimal" && next.char == '.') break
                    following += next.width + gap(j, index + 1)
                }
                advance -= if (tab.alignment == "center") following / 2f else following
            }
            if (advance > 0f) return advance
        }
        val step = p.defaultTab.coerceAtLeast(1f)
        return step - current % step
    }

    private fun joined(index: Int): Boolean {
        val a = atoms[index - 1]
        val b = atoms[index]
        if (a.glue || b.glue) return true
        if (!p.wrapWords || a.soft || b.soft) return false
        if (a.latin && b.latin) return true
        if (a.latin && b.char in LATIN_MIDDLE && atoms.getOrNull(index + 1)?.latin == true) return true
        if (b.latin && a.char in LATIN_MIDDLE && atoms.getOrNull(index - 2)?.latin == true) return true
        return b.char in ".,:;!?%" && a.latin
    }

    private fun gap(i: Int, from: Int): Float {
        if (i <= from) return 0f
        val a = atoms[i - 1]
        val b = atoms[i]
        if (pitch > 0f && a.onGrid && b.onGrid) return 0f
        val western = when {
            a.ideograph && b.latin -> b.char
            a.latin && b.ideograph -> a.char
            else -> return 0f
        }
        val enabled = if (western.isDigit()) p.autoSpaceNumbers else p.autoSpaceLetters
        if (!enabled) return 0f
        val spacing = if (a.onGrid && b.onGrid) section.characterSpacingPt else 0f
        val size = max(0f, minOf(a.size * (a.run?.widthScale ?: 1f), b.size * (b.run?.widthScale ?: 1f)) + spacing)
        return size * if (a.latin) a.eastGap else .25f
    }

    private fun gridWidth(width: Float): Float = ceil(width / pitch - .0001f).coerceAtLeast(0f) * pitch

    // In snap-to-character mode a CJK character occupies a whole number of cells.
    // A continuous western span shares its cells and keeps its internal spacing.
    private fun gridPadding(from: Int, limit: Int): FloatArray? {
        if (pitch <= 0f) return null
        val edges = FloatArray(limit - from + 1)
        var start = from
        while (start < limit) {
            val first = atoms[start]
            var end = start + 1
            if (first.onGrid) {
                var width = first.width
                if (!first.ownCell) {
                    while (end < limit && atoms[end].onGrid && !atoms[end].ownCell) width += atoms[end++].width
                }
                val side = max(0f, gridWidth(width) - width) * .5f
                edges[start - from] += side
                edges[end - from] += side
            }
            start = end
        }
        return edges
    }

    /**
     * Adjacent closing marks belong to the preceding text. Only the last mark
     * can hang. For example a pair of ellipses needs two full advances, while
     * a closing quote after a full stop can use the stop's empty half.
     */
    private fun closingGroup(
        from: Int,
        split: Int,
        room: Float,
        precedingCompression: Float,
    ): Int? {
        fun mark(i: Int): Boolean = atoms[i].char in CLOSING || atoms[i].char == '…' || atoms[i].char == '.'
        if (!p.kinsoku || !mark(split)) return null
        var start = split
        while (start > from && mark(start - 1)) start--
        var end = split + 1
        while (end < atoms.size && end - start < 32 && mark(end)) end++
        if (start == from || (end - start == 1 && atoms[split].char != '…')) return null
        val last = atoms[end - 1]
        val hanging = p.overflowPunctuation && canHang(last.char, last.run?.eastAsianLanguage)
        var needed = 0f
        var before = precedingCompression
        for (i in start until end) {
            val item = atoms[i]
            val reduction = if (compress) item.markSpace else 0f
            if (i < split) before -= reduction else needed += item.width
            needed -= if (hanging && i == end - 1) item.width else reduction
        }
        if (needed <= room + max(0f, before) + .01f) return end
        var keep = start - 1
        while (keep > from && joined(keep)) keep--
        return keep.takeIf { it > from }
    }

    private fun endOfLine(from: Int, width: Float): Int {
        val indent = p.left + if (from == 0) p.first else 0f
        var end = from
        var natural = 0f
        var compression = 0f
        var allPunctuation = 0f
        var mixedSpaces = 0f
        var wordTail = 0f
        var startsAfterEast = false
        var flexible = 0f
        var westernWidth = 0f
        var hasWordSpace = false
        while (end < atoms.size) {
            val a = atoms[end]
            if (a.breakAfter) return end + 1
            // An already compressed word ends the line at the next inter-word space.
            if (a.char == ' ' && natural > width + .01f) break
            val spacing = gap(end, from)
            val step = if (pitch > 0f && a.onGrid) {
                val prior = if (a.ownCell) 0f else westernWidth
                westernWidth = if (a.ownCell) 0f else prior + a.width
                gridWidth(prior + a.width) - gridWidth(prior)
            } else {
                westernWidth = 0f
                span(end, indent + natural)
            }
            val next = natural + spacing + step
            val shrink = if (compress) a.markSpace else 0f
            // At a normal CJK break only a half-em is available. If we have already
            // started an indivisible word, use the other punctuation to keep it intact.
            val withinWord = end > from && joined(end)
            val afterOpening = end > from && p.kinsoku && atoms[end - 1].char in OPENING
            val halfEm = a.size * (a.run?.widthScale ?: 1f) * .5f
            if (withinWord) {
                wordTail += a.width
            } else {
                startsAfterEast = spacing > 0 && a.latin
                wordTail = if (section.modernSpacing) a.width else 0f
            }
            val auto = mixedSpaces + if (compress) spacing * .5f else 0f
            val available = flexible + allPunctuation + shrink + auto
            val reserve = when {
                afterOpening -> available
                startsAfterEast -> minOf(available, max(halfEm, wordTail))
                modernJustify && a.ideograph && allPunctuation > 0f && halfEm > 0f &&
                    !hasWordSpace && mixedSpaces == 0f && (end + 1 == atoms.size || atoms[end + 1].char !in CLOSING) -> {
                    // Estimate the cost of expanding the shorter line versus distributing
                    // compression among several marks. Longer lines have more expansion
                    // opportunities. The 1/32 em weight is measured, not an OOXML unit.
                    val expand = (end - from) * halfEm / 32f
                    minOf(available, a.width * allPunctuation / (allPunctuation + expand))
                }
                a.ideograph -> minOf(available, halfEm)
                withinWord || a.latin && end > from && atoms[end - 1].char == ' ' -> available
                else -> flexible + max(compression, shrink)
            }
            if (end > from && next - reserve > width + 0.01f) break
            mixedSpaces = auto
            if (a.char == ' ') hasWordSpace = true
            natural = next
            compression = max(compression, shrink)
            allPunctuation += shrink
            if (a.char == '\t') {
                flexible = 0f
                compression = 0f
                allPunctuation = 0f
                mixedSpaces = 0f
            } else flexible += a.stretch
            end++
        }
        if (end < atoms.size && end > from) {
            val next = atoms[end]
            val group = closingGroup(from, end, width - natural + flexible + mixedSpaces, allPunctuation)
            if (group != null) {
                end = group
            } else if (p.overflowPunctuation && canHang(next.char, next.run?.eastAsianLanguage) &&
                (end + 1 < atoms.size || next.char.code > 127) &&
                !(next.char in LATIN_MIDDLE && atoms.getOrNull(end + 1)?.latin == true) &&
                natural - allPunctuation - flexible - mixedSpaces <= width + .01f
            ) {
                end++
            } else {
                if (atoms[end - 1].char == atoms[end].char && atoms[end].char in ".…") {
                    val mark = atoms[end].char
                    while (end > from + 1 && atoms[end - 1].char == mark) end--
                } else if (joined(end)) {
                    var split = end
                    while (split > from && joined(split)) split--
                    if (split > from) end = split
                }
                if (p.kinsoku) {
                    while (end > from + 1 && (atoms[end - 1].char in OPENING ||
                            (!p.overflowPunctuation && atoms[end].char in CLOSING))) end--
                }
            }
        }
        // Spaces at a wrap opportunity stay attached to the line they follow.
        while (end < atoms.size && atoms[end].char == ' ') end++
        // If the word exactly filled the column, its trailing space may not fit.
        // Consume the following break with that line, or it can advance twice.
        if (end > from && end < atoms.size && atoms[end].breakAfter) end++
        return end.coerceAtLeast(from + 1)
    }

    // Extra spacing belongs between ideographs or at word spaces. Stretching the
    // whole line instead changes the shape of every letter in justified text.
    private fun expandable(index: Int, limit: Int): Boolean {
        val a = atoms[index]
        if (a.char == ' ') return true
        if (index + 1 >= limit || !a.east) return false
        return atoms[index + 1].east
    }

    private fun rowHeight(base: Float): Float {
        val grid = section.grid
        // Snap the font box before applying automatic leading. A 1.15 line
        // paragraph on a 15.6 pt grid normally occupies 17.94 pt.
        val multiple = p.line.coerceIn(1f, 8f)
        return when {
            p.lineRule == "exact" -> p.line.coerceAtLeast(1f)
            grid > 0 && p.snap -> {
                val box = ceil(base / grid - .001f).coerceAtLeast(1f) * grid
                max(box, if (p.lineRule == "atLeast") p.line else grid * multiple)
            }
            p.lineRule == "atLeast" -> max(p.line, base)
            else -> base * multiple
        }
    }

    fun line(from: Int, left: Float, top: Float, measure: Float): PaperLine {
        val first = if (from == 0) p.first else 0f
        val width = max(1f, measure - first - p.left - p.right)
        val end = endOfLine(from, width)
        val last = atoms[end - 1]
        var limit = if (last.breakAfter) end - 1 else end
        while (limit > from && atoms[limit - 1].char == ' ') limit--
        if (from == limit && last.control != null) return PaperLine(end, 0f, emptyList(), last.control)
        val hyphen = if (last.char == '\u00ad' && last.run != null && end < atoms.size) {
            metrics.advance('-'.code, last.run) * last.size * last.run.widthScale
        } else 0f
        val padding = gridPadding(from, limit)
        fun pad(i: Int) = padding?.get(i - from) ?: 0f
        var natural = 0f
        var tall = 0f
        var type = 0f
        var height = 0f
        var adjustFrom = from
        var marks = 0f
        var spaces = 0f
        var gaps = 0f
        var opportunities = 0
        for (i in from until limit) {
            val a = atoms[i]
            val distance = gap(i, from)
            natural += pad(i) + distance + span(i, p.left + first + natural)
            if (a.image != null) {
                tall = max(tall, (a.image.heightPt ?: 72f) + a.image.effects.top + a.image.effects.bottom)
            } else {
                type = max(type, a.size)
                height = max(height, a.size * a.lineRatio)
            }
            if (a.char == '\t') {
                // Text before a tab is already anchored and must not move the tab stop.
                adjustFrom = i + 1
                opportunities = 0
                spaces = 0f
                marks = 0f
                gaps = 0f
            } else {
                if (expandable(i, limit)) opportunities++
                spaces += a.stretch
                if (compress) marks += a.markSpace
                if (compress) gaps += distance * .5f
            }
        }
        natural += hyphen + pad(limit)
        if (type == 0f) type = p.markSize
        val row = rowHeight(max(tall, height).takeIf { it > 0f } ?: type * 1.2f)
        val justify = p.alignment == DocAlign.JUSTIFY && pitch == 0f && end < atoms.size && !last.breakAfter
        val extra = if (justify && tall == 0f && opportunities > 0) max(0f, width - natural) / opportunities else 0f
        // Shorten white space only. If a mark hangs beyond the margin, leave the
        // visible part at its normal size and allow its empty side bearing outside.
        val over = max(0f, natural - width)
        val trimMarks = minOf(over, marks)
        val trimSpaces = minOf(over - trimMarks, spaces)
        val trimGaps = minOf(over - trimMarks - trimSpaces, gaps)
        val used = natural + extra * opportunities - trimMarks - trimSpaces - trimGaps
        val x0 = left + p.left + first + when (p.alignment) {
            DocAlign.RIGHT -> width - used
            DocAlign.CENTER -> (width - used) / 2
            else -> 0f
        }
        val out = mutableListOf<PaperInk>()
        val background = (p.parts.firstOrNull() as? DocBlock.Paragraph)?.backgroundArgb
        if (background != null) out.add(PaperInk.Box(left, top, measure, row, background, fill = true))
        fun tracking(i: Int): Float = if (i >= adjustFrom && extra > 0f && expandable(i, limit)) extra else 0f
        fun separate(i: Int): Boolean {
            val a = atoms[i]
            // A Latin fallback can supply a narrow quote for a full-width cell.
            // Keep it separate so its bearings do not change adjacent characters.
            return a.soft || a.char == '\t' || a.pairTrim > 0f || (a.punctuation && a.char in "“”‘’") ||
                (a.char == ' ' && section.balanceCharacterWidths && a.width >= a.size * .49f) || i >= adjustFrom && (
                (a.punctuation && trimMarks > 0f) || (a.char == ' ' && (extra > 0f || trimSpaces > 0f))
            )
        }
        var cursor = x0
        var i = from
        while (i < limit) {
            val a = atoms[i]
            val distance = gap(i, from)
            cursor += pad(i)
            cursor += if (i >= adjustFrom && trimGaps > 0f) distance * (1f - .5f * trimGaps / gaps) else distance
            val image = a.image
            if (image != null) {
                val h = image.heightPt ?: 72f
                out.add(PaperInk.Picture(
                    cursor + image.effects.left, top + max(0f, (row + tall) / 2 - h - image.effects.bottom),
                    image.widthPt ?: 96f, h, image,
                ))
                cursor += a.width
                i++
            } else if (a.run == null || a.char == '\t' || (a.soft && (i != end - 1 || hyphen == 0f))) {
                cursor += span(i, p.left + first + cursor - x0)
                i++
            } else {
                val start = i
                val track = tracking(start)
                var len = 0f
                var trim = 0f
                val text = if (separate(i)) {
                    if (i >= adjustFrom && a.punctuation && trimMarks > 0f) trim = a.markSpace * trimMarks / marks
                    val spaceCut = if (a.char == ' ' && trimSpaces > 0f) a.stretch * trimSpaces / spaces else 0f
                    len = if (a.soft) hyphen else a.width + track - trim - spaceCut
                    i++
                    if (a.soft) "-" else a.text
                } else buildString {
                    while (i < limit) {
                        val next = atoms[i]
                        if (a.run !== next.run || separate(i)) break
                        if (i != start && (gap(i, from) > 0f || pad(i) > 0f || tracking(i) != track)) break
                        append(next.text)
                        len += next.width + track
                        i++
                    }
                }
                val baseline = top + (row + type) / 2f
                val script = if (a.run.isSuperscript) -0.35f * a.size else if (a.run.isSubscript) .2f * a.size else 0f
                val size = if (script == 0f) a.size else a.size * .67f
                val run = a.run.copy(text = text, spacingPt = a.run.spacingPt + track)
                out.add(PaperInk.Text(cursor, baseline - size + script - run.baselineShiftPt, len, size, run,
                    trimStart = if (a.char in OPENING) trim else 0f,
                    trimEnd = a.pairTrim + if (a.char !in OPENING) trim else 0f))
                cursor += len
            }
        }
        return PaperLine(end, row, out, last.control, textHeight = height)
    }
}

private fun isWordControl(code: Int): Boolean = when (code) {
    9, 10, 13, 0xad, 0x200b, 0x200c, 0x200d, 0x2060, 0xfeff -> true
    else -> Character.getType(code) == Character.NON_SPACING_MARK.toInt() ||
        code in 0xfe00..0xfe0f || code in 0xe0100..0xe01ef || code in 0x1f3fb..0x1f3ff
}

/** Keep combining marks, variation selectors, flags and emoji sequences on the same line. */
internal fun wordClusterEnd(text: String, start: Int): Int {
    val initial = text.codePointAt(start)
    var i = start + Character.charCount(initial)
    if (initial < 32) return i
    var join = false
    var regional = initial in 0x1f1e6..0x1f1ff
    while (i < text.length) {
        val c = text.codePointAt(i)
        if (c < 32) break
        val type = Character.getType(c)
        if (!join && c != 0x200d && type != Character.NON_SPACING_MARK.toInt() &&
            type != Character.COMBINING_SPACING_MARK.toInt() && type != Character.ENCLOSING_MARK.toInt() &&
            c !in 0x1f3fb..0x1f3ff && !(regional && c in 0x1f1e6..0x1f1ff)
        ) break
        join = c == 0x200d
        regional = false
        i += Character.charCount(c)
    }
    return i
}
