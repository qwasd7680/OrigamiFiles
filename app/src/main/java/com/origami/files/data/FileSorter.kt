package com.origami.files.data

import com.origami.files.ui.theme.FileCategory

data class SortResult(
    val items: List<FileItem>,
    val usedNumericSequence: Boolean,
)

data class EpisodeKey(
    val season: Int,
    val episode: Int,
    val subEpisode: Int = 0,
) : Comparable<EpisodeKey> {
    override fun compareTo(other: EpisodeKey): Int {
        val s = season.compareTo(other.season)
        if (s != 0) return s
        val e = episode.compareTo(other.episode)
        if (e != 0) return e
        return subEpisode.compareTo(other.subEpisode)
    }
}

object FileSorter {
    private val NUMERIC_NAME_REGEX = Regex(""".*\d+.*""")
    private val PURE_DIGITS_REGEX = Regex("""^\d+$""")

    // Anime / series episode patterns (ordered from most specific to most general)
    private val SEASON_EP_REGEX = Regex("""(?i)(?:^|[\s._\-\[\(（【])S(\d{1,2})\s*E(?:P)?(\d{1,4})(?:\.(\d))?(?=$|[\s._\-\]\)）】vV])""")
    private val CJK_EP_REGEX = Regex("""第\s*(\d{1,4})(?:\.(\d))?\s*[话話集回章期]""")
    private val EP_PREFIX_REGEX = Regex("""(?i)(?:^|[\s._\-\[\(（【])(?:EP|E)(\d{1,4})(?:\.(\d))?(?=$|[\s._\-\]\)）】vV])""")
    private val BRACKET_NUM_REGEX = Regex("""[\[\(（【]\s*(\d{1,3})(?:\.(\d))?(?:[vV]\d+)?\s*[\]\)）】]""")
    private val DELIMITED_NUM_REGEX = Regex("""(?i)(?:^|[\s._\-])(\d{1,3})(?:\.(\d))?(?:[vV]\d+)?(?=$|[\s._\-\[\(（【])""")

    /**
     * Extracts a structured anime/series episode number from release-group filenames such as:
     * `[DBD-Raws][Title][01][1080p].mkv`, `Title - 02 [HEVC].mkv`, `Show S01E10.mkv`,
     * `EP03.mp4`, `第12话.mkv`, `01.mkv`.
     * Deliberately ignores resolutions (1080p/2160p), codecs (x265/H264), bit-depths (10bit), and years (2025).
     */
    fun extractEpisodeKey(fileName: String): EpisodeKey? {
        val base = fileName.substringBeforeLast('.', fileName)
        if (base.isBlank()) return null

        SEASON_EP_REGEX.find(base)?.let { m ->
            val season = m.groupValues[1].toIntOrNull() ?: return@let
            val ep = m.groupValues[2].toIntOrNull() ?: return@let
            val sub = m.groupValues[3].toIntOrNull() ?: 0
            return EpisodeKey(season, ep, sub)
        }
        CJK_EP_REGEX.find(base)?.let { m ->
            val ep = m.groupValues[1].toIntOrNull() ?: return@let
            val sub = m.groupValues[2].toIntOrNull() ?: 0
            return EpisodeKey(1, ep, sub)
        }
        EP_PREFIX_REGEX.find(base)?.let { m ->
            val ep = m.groupValues[1].toIntOrNull() ?: return@let
            val sub = m.groupValues[2].toIntOrNull() ?: 0
            return EpisodeKey(1, ep, sub)
        }
        BRACKET_NUM_REGEX.findAll(base).forEach { m ->
            val ep = m.groupValues[1].toIntOrNull() ?: return@forEach
            val sub = m.groupValues[2].toIntOrNull() ?: 0
            // Exclude common codec/bit/res numbers if alone inside brackets (e.g. [264], [265], [720], [480])
            if (ep == 264 || ep == 265 || ep == 720 || ep == 480) return@forEach
            return EpisodeKey(1, ep, sub)
        }
        DELIMITED_NUM_REGEX.findAll(base).forEach { m ->
            val numStr = m.groupValues[1]
            val ep = numStr.toIntOrNull() ?: return@forEach
            val afterIdx = m.range.last + 1
            val beforeIdx = (m.range.first - 1).coerceAtLeast(0)
            val prevToken = base.substring(0, beforeIdx + 1).lowercase()
            // Skip codec prefixes like x265 / h264 / ma10p
            if (prevToken.endsWith("x") || prevToken.endsWith("h") || prevToken.endsWith("v")) return@forEach
            val rest = if (afterIdx < base.length) base.substring(afterIdx).lowercase() else ""
            if (rest.startsWith("p") || rest.startsWith("bit") || rest.startsWith("fps") ||
                rest.startsWith("k") || rest.startsWith("m") || rest.startsWith("g") ||
                rest.startsWith("x") || rest.startsWith("年")
            ) {
                return@forEach
            }
            if (ep == 264 || ep == 265 || ep == 720 || ep == 480) return@forEach
            val sub = m.groupValues[2].toIntOrNull() ?: 0
            return EpisodeKey(1, ep, sub)
        }
        return null
    }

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
     * have numeric filenames (pure numbers like `1.jpg`, `02.jpg`, `10.jpg`, numbered sequences
     * like `page_1.png`, or anime episodes like `[01]`, `02`, `S01E03`, `第2话`).
     */
    fun numericCategoriesIn(items: List<FileItem>): Set<FileCategory> {
        val filesByCategory = items.filter { !it.isDirectory }.groupBy { it.category }
        val result = mutableSetOf<FileCategory>()
        for ((cat, group) in filesByCategory) {
            if (group.size < 2) continue
            val numericCount = group.count { item ->
                val base = item.name.substringBeforeLast('.', item.name)
                PURE_DIGITS_REGEX.matches(base) || NUMERIC_NAME_REGEX.matches(base) ||
                    ((cat == FileCategory.VIDEO || cat == FileCategory.AUDIO) && extractEpisodeKey(item.name) != null)
            }
            if (numericCount * 2 >= group.size) {
                result.add(cat)
            }
        }
        return result
    }

    fun episodeCategoriesIn(items: List<FileItem>): Set<FileCategory> {
        val result = mutableSetOf<FileCategory>()
        for (cat in listOf(FileCategory.VIDEO, FileCategory.AUDIO)) {
            val group = items.filter { !it.isDirectory && it.category == cat }
            if (group.size < 2) continue
            val epCount = group.count { extractEpisodeKey(it.name) != null }
            if (epCount * 2 >= group.size) {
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
        val episodeCats = if (smartNumericSort) episodeCategoriesIn(items) else emptySet()
        val usedNumeric = numericCats.isNotEmpty() &&
            (field == SortField.NAME || field == SortField.TYPE || field == SortField.DATE)

        val episodeCache = if (episodeCats.isNotEmpty()) {
            items.asSequence()
                .filter { !it.isDirectory && it.category in episodeCats }
                .associate { it.path to extractEpisodeKey(it.name) }
        } else emptyMap()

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

            val bothEpisodeSameCategory = smartNumericSort &&
                a.category == b.category &&
                a.category in episodeCats &&
                (field == SortField.NAME || field == SortField.DATE)

            val bothNumericSameCategory = usedNumeric &&
                a.category == b.category &&
                a.category in numericCats &&
                (field == SortField.NAME || field == SortField.DATE)

            val cmp = when {
                bothEpisodeSameCategory -> {
                    val ea = episodeCache[a.path]
                    val eb = episodeCache[b.path]
                    when {
                        ea != null && eb != null -> {
                            val ec = ea.compareTo(eb)
                            if (ec != 0) ec else naturalNameComparator.compare(a, b)
                        }
                        ea != null -> -1
                        eb != null -> 1
                        else -> naturalNameComparator.compare(a, b)
                    }
                }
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
