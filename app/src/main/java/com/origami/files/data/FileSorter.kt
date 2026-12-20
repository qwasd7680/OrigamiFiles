package com.origami.files.data

import com.origami.files.ui.theme.FileCategory

data class SortResult(
    val items: List<FileItem>,
    val usedNumericSequence: Boolean,
)

object FileSorter {
    private val NUMERIC_NAME_REGEX = Regex(""".*\d+.*""")
    private val PURE_DIGITS_REGEX = Regex("""^\d+$""")

    /**
     * Arbitrary-length natural string comparator (case-insensitive for text, numeric value for digits).
     * Never overflows on very long digit sequences and guarantees strict total ordering.
     */
    fun naturalCompare(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        val la = a.length
        val lb = b.length

        while (ia < la && ib < lb) {
            val ca = a[ia]
            val cb = b[ib]
            val da = ca.isDigit()
            val db = cb.isDigit()

            if (da && db) {
                var endA = ia
                while (endA < la && a[endA].isDigit()) endA++
                var endB = ib
                while (endB < lb && b[endB].isDigit()) endB++

                var startSigA = ia
                while (startSigA < endA && a[startSigA] == '0') startSigA++
                var startSigB = ib
                while (startSigB < endB && b[startSigB] == '0') startSigB++

                val sigLenA = endA - startSigA
                val sigLenB = endB - startSigB
                if (sigLenA != sigLenB) return sigLenA.compareTo(sigLenB)

                for (k in 0 until sigLenA) {
                    val diff = a[startSigA + k].compareTo(b[startSigB + k])
                    if (diff != 0) return diff
                }

                // Equal numeric value: prefer shorter leading-zero padding first (e.g. "1" before "01")
                val padLenA = endA - ia
                val padLenB = endB - ib
                if (padLenA != padLenB) return padLenA.compareTo(padLenB)

                ia = endA
                ib = endB
            } else {
                val lowerDiff = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (lowerDiff != 0) return lowerDiff
                ia++
                ib++
            }
        }

        if (la != lb) return la.compareTo(lb)
        return a.compareTo(b)
    }

    /**
     * Compares filenames by base name naturally first, then extension naturally.
     * Ensures `2.jpg` < `10.jpg`, `1.jpg` < `1.png`, and `page_2.png` < `page_10.png`.
     */
    fun compareFileNamesNaturally(a: String, b: String): Int {
        val dotA = a.lastIndexOf('.')
        val dotB = b.lastIndexOf('.')
        val baseA = if (dotA > 0) a.substring(0, dotA) else a
        val baseB = if (dotB > 0) b.substring(0, dotB) else b
        val extA = if (dotA > 0) a.substring(dotA + 1) else ""
        val extB = if (dotB > 0) b.substring(dotB + 1) else ""

        val baseCmp = naturalCompare(baseA, baseB)
        if (baseCmp != 0) return baseCmp
        val extCmp = naturalCompare(extA, extB)
        if (extCmp != 0) return extCmp
        return a.compareTo(b)
    }

    /**
     * Detects folders containing a group of same-category files (>= 2) where at least half
     * have numeric filenames (pure numbers like `1.jpg`, `02.jpg`, `10.jpg`, or numbered sequences
     * like `page_1.png`, `第2话.jpg`).
     */
    fun numericCategoriesIn(items: List<FileItem>): Set<FileCategory> {
        val filesByCategory = items.filter { !it.isDirectory }.groupBy { it.category }
        val result = mutableSetOf<FileCategory>()
        for ((cat, group) in filesByCategory) {
            if (group.size < 2) continue
            val numericCount = group.count { item ->
                val base = item.name.substringBeforeLast('.', item.name)
                PURE_DIGITS_REGEX.matches(base) || NUMERIC_NAME_REGEX.matches(base)
            }
            if (numericCount * 2 >= group.size) {
                result.add(cat)
            }
        }
        return result
    }

    fun hasNumericNamedGroup(items: List<FileItem>): Boolean = numericCategoriesIn(items).isNotEmpty()

    fun sort(
        items: List<FileItem>,
        field: SortField,
        ascending: Boolean,
        smartNumericSort: Boolean = true,
    ): SortResult {
        val numericCats = if (smartNumericSort) numericCategoriesIn(items) else emptySet()
        val usedNumeric = numericCats.isNotEmpty() &&
            (field == SortField.NAME || field == SortField.TYPE || field == SortField.DATE)

        val naturalNameComparator = Comparator<FileItem> { a, b ->
            compareFileNamesNaturally(a.name, b.name)
        }

        val itemComparator = Comparator<FileItem> { a, b ->
            if (a.isDirectory != b.isDirectory) {
                return@Comparator if (a.isDirectory) -1 else 1
            }
            if (a.isDirectory && b.isDirectory) {
                val c = when (field) {
                    SortField.DATE -> a.lastModifiedMs.compareTo(b.lastModifiedMs)
                    SortField.SIZE -> a.sizeBytes.compareTo(b.sizeBytes)
                    SortField.NAME, SortField.TYPE -> naturalNameComparator.compare(a, b)
                }
                return@Comparator if (ascending) c else -c
            }

            val bothNumericSameCategory = usedNumeric &&
                a.category == b.category &&
                a.category in numericCats &&
                (field == SortField.NAME || field == SortField.DATE)

            val cmp = when {
                bothNumericSameCategory -> naturalNameComparator.compare(a, b)
                field == SortField.NAME -> naturalNameComparator.compare(a, b)
                field == SortField.TYPE -> {
                    val extCmp = naturalCompare(a.extension, b.extension)
                    if (extCmp != 0) extCmp else naturalNameComparator.compare(a, b)
                }
                field == SortField.DATE -> {
                    val d = a.lastModifiedMs.compareTo(b.lastModifiedMs)
                    if (d != 0) d else naturalNameComparator.compare(a, b)
                }
                field == SortField.SIZE -> {
                    val s = a.sizeBytes.compareTo(b.sizeBytes)
                    if (s != 0) s else naturalNameComparator.compare(a, b)
                }
                else -> naturalNameComparator.compare(a, b)
            }
            if (ascending) cmp else -cmp
        }

        return SortResult(
            items = items.sortedWith(itemComparator),
            usedNumericSequence = usedNumeric,
        )
    }
}
