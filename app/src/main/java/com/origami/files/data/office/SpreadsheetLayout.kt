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
        for (m in merges) {
            val sr = minOf(m.startRow, m.endRow)
            val er = maxOf(m.startRow, m.endRow)
            val sc = minOf(m.startCol, m.endCol)
            val ec = maxOf(m.startCol, m.endCol)
            val colSpan = (ec - sc + 1).coerceAtLeast(1)
            val rowSpan = (er - sr + 1).coerceAtLeast(1)
            if (colSpan == 1 && rowSpan == 1) continue
            spans[sr to sc] = colSpan to rowSpan
            for (c in (sc + 1)..ec) {
                hidden.add(sr to c)
            }
        }
        return MergeLookup(spans, hidden)
    }
}
