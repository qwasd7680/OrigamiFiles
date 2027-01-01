package com.origami.files.data.office

/** Lay out cell contents against the actual Word grid before deciding which rows fit. */
internal object WordTableLayout {
    private data class Cell(
        val style: DocTableCell,
        val left: Float,
        val width: Float,
        val height: Float,
        val ink: List<PaperInk>,
        val lastRow: Int,
    )

    fun groups(
        table: DocBlock.Table,
        width: Float,
        section: WordSection,
        metrics: WordMetrics,
        checkpoint: () -> Unit,
    ): List<PaperLine> {
        val cols = table.rows.maxOfOrNull { row -> row.cells.sumOf { it.colSpan.coerceIn(1, 256) } } ?: return emptyList()
        val widths = table.columnWidthsPt.takeIf { it.size >= cols } ?: List(cols) { 1f }
        val unit = width / widths.sum().coerceAtLeast(1f)
        val heights = FloatArray(table.rows.size) { 14f }
        val rows = table.rows.mapIndexed { rowIndex, row ->
            checkpoint()
            var index = 0
            var x = 0f
            buildList {
                for (cell in row.cells) {
                    val end = (index + cell.colSpan.coerceIn(1, 256)).coerceAtMost(widths.size)
                    val w = widths.subList(index, end).sum() * unit
                    index = end
                    if (!cell.isVerticalMergeContinuation) {
                        val last = rowIndex + cell.rowSpan.coerceIn(1, table.rows.size - rowIndex) - 1
                        val measured = measure(cell, x, w, section, metrics, last, checkpoint)
                        if (last == rowIndex) heights[rowIndex] = maxOf(heights[rowIndex], measured.height)
                        add(measured)
                    }
                    x += w
                }
            }
        }
        for ((r, cells) in rows.withIndex()) for (cell in cells) {
            if (cell.lastRow == r) continue
            val total = (r..cell.lastRow).sumOf { heights[it].toDouble() }.toFloat()
            heights[cell.lastRow] += (cell.height - total).coerceAtLeast(0f)
        }
        val offsets = FloatArray(rows.size + 1)
        for (i in heights.indices) offsets[i + 1] = offsets[i] + heights[i]
        val groups = mutableListOf<PaperLine>()
        var first = 0
        while (first < rows.size) {
            var last = first
            var row = first
            val commands = mutableListOf<PaperInk>()
            while (row <= last) {
                checkpoint()
                val y = offsets[row] - offsets[first]
                for (cell in rows[row]) {
                    last = maxOf(last, cell.lastRow)
                    val h = offsets[cell.lastRow + 1] - offsets[row]
                    val border = cell.style.borderColorArgb ?: table.borderColorArgb ?: 0xFF444444.toInt()
                    cell.style.backgroundArgb?.let { commands.add(PaperInk.Box(cell.left, y, cell.width, h, it, true)) }
                    commands.add(PaperInk.Box(cell.left, y, cell.width, h, border))
                    val align = when (cell.style.verticalAlign) {
                        DocVerticalAlign.TOP -> 0f
                        DocVerticalAlign.CENTER -> (h - cell.height) / 2
                        DocVerticalAlign.BOTTOM -> h - cell.height
                    }
                    for (item in cell.ink) commands.add(item.move(0f, y + align))
                }
                row++
            }
            groups.add(PaperLine(0, offsets[last + 1] - offsets[first], commands))
            first = last + 1
        }
        return groups
    }

    private fun measure(
        cell: DocTableCell, left: Float, width: Float, section: WordSection,
        metrics: WordMetrics, last: Int, checkpoint: () -> Unit,
    ): Cell {
        val ink = mutableListOf<PaperInk>()
        val inner = (width - 8f).coerceAtLeast(1f)
        var y = 3f
        for (block in cell.blocks) {
            if (block is DocBlock.Table) {
                for (line in groups(block, inner, section, metrics, checkpoint)) {
                    for (part in line.ink) ink.add(part.move(left + 4f, y))
                    y += line.height
                }
                continue
            }
            val text = WordLineLayout(simpleParagraph(block), section, metrics)
            var from = 0
            while (from < text.length) {
                checkpoint()
                val line = text.line(from, left + 4f, y, inner)
                ink.addAll(line.ink)
                y += line.height
                from = line.end
            }
        }
        return Cell(cell, left, width, y + 3f, ink, last)
    }
}
