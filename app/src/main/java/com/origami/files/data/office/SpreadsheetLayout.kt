package com.origami.files.data.office

/**
 * Pure helper utilities for spreadsheet zoom clamping and merged-cell layout lookup (JVM unit-testable).
 */
object SpreadsheetLayout {
    const val MIN_ZOOM = 0.5f
    const val MAX_ZOOM = 2.5f

    fun clampZoom(zoom: Float): Float = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)

    data class MergeLookup(
        val spanAt: Map<Pair<Int, Int>, Pair<Int, Int>>, // (row, col) -> (colSpan, rowSpan)
        val hiddenCells: Set<Pair<Int, Int>>,
    )

    fun buildMergeLookup(merges: List<MergedCellRange>): MergeLookup {
        if (merges.isEmpty()) return MergeLookup(emptyMap(), emptySet())
        val spans = mutableMapOf<Pair<Int, Int>, Pair<Int, Int>>()
        val hidden = mutableSetOf<Pair<Int, Int>>()
        val occupied = Array(OfficeXmlUtils.MAX_SHEET_ROWS) { BooleanArray(OfficeXmlUtils.MAX_SHEET_COLS) }
        for (m in merges) {
            val sr = minOf(m.startRow, m.endRow)
            val er = maxOf(m.startRow, m.endRow).coerceAtMost(OfficeXmlUtils.MAX_SHEET_ROWS - 1)
            val sc = minOf(m.startCol, m.endCol)
            val ec = maxOf(m.startCol, m.endCol).coerceAtMost(OfficeXmlUtils.MAX_SHEET_COLS - 1)
            if (sr !in 0..er || sc !in 0..ec || occupied[sr][sc]) continue
            val colSpan = (ec - sc + 1).coerceAtLeast(1)
            val rowSpan = (er - sr + 1).coerceAtLeast(1)
            if (colSpan == 1 && rowSpan == 1) continue
            // Each row keeps a placeholder at the anchor column so later columns stay aligned.
            for (row in sr..er) {
                if (occupied[row][sc]) break
                spans[row to sc] = colSpan to (if (row == sr) rowSpan else -(er - row + 1))
                for (c in sc..ec) {
                    occupied[row][c] = true
                    if (c != sc) hidden.add(row to c)
                }
            }
        }
        return MergeLookup(spans, hidden)
    }
}
