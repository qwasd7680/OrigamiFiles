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
    private val AUDIO_CHANNEL_PREFIX = Regex("""(?i)(?:^|[\s._-])(?:ddp?|aac|dts|e?ac3|truehd|flac)[._ -]?[257]$""")
    private val DOTTED_CODEC = Regex("""(?i)\b[hx]\.26[45]\b""")
    private val CODEC_TOKEN = Regex("""(?i)(?:^|[\s._-])(?:x|h|v|ddp?|aac|dts|e?ac3)$""")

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
        val loose = DOTTED_CODEC.replace(base, " ")
        DELIMITED_NUM_REGEX.findAll(loose).forEach { m ->
            val numStr = m.groupValues[1]
            val ep = numStr.toIntOrNull() ?: return@forEach
            val afterIdx = m.range.last + 1
            val prefix = loose.take(m.range.first).trimEnd('.', '_', '-', ' ')
            if (CODEC_TOKEN.containsMatchIn(prefix)) return@forEach
            if (loose[m.range.first] == '.' && AUDIO_CHANNEL_PREFIX.containsMatchIn(prefix)) return@forEach
            val rest = if (afterIdx < loose.length) loose.substring(afterIdx).lowercase() else ""
            if (rest.startsWith("p") || rest.startsWith("bit") || rest.startsWith("fps") ||
                rest.startsWith("k") || rest.startsWith("m") || rest.startsWith("g") ||
                rest.startsWith("x") || rest.startsWith("年")
            ) {
                return@forEach
            }
            val sub = m.groupValues[2].toIntOrNull() ?: 0
            // Skip standalone audio channel specs like `5.1`, `7.1`, `2.0`
            if (m.groupValues[2].isNotEmpty() && ((ep == 5 && sub == 1) || (ep == 7 && sub == 1) || (ep == 2 && (sub == 0 || sub == 1)))) {
                return@forEach
            }
            if (ep == 264 || ep == 265 || ep == 720 || ep == 480) return@forEach
            return EpisodeKey(1, ep, sub)
        }
        return null
    }

    /**
     * Arbitrary-length natural string comparator (case-insensitive for text, numeric value for digits).
     * Never overflows on very long digit sequences and guarantees strict total ordering.
     */
    fun naturalCompare(a: String, b: String): Int =
        naturalCompareRange(a, 0, a.length, b, 0, b.length)

    fun naturalCompareRange(a: String, startA: Int, endA: Int, b: String, startB: Int, endB: Int): Int {
        var ia = startA
        var ib = startB

        while (ia < endA && ib < endB) {
            val ca = a[ia]
            val cb = b[ib]
            val da = ca.isDigit()
            val db = cb.isDigit()

            if (da && db) {
                var runEndA = ia
                while (runEndA < endA && a[runEndA].isDigit()) runEndA++
                var runEndB = ib
                while (runEndB < endB && b[runEndB].isDigit()) runEndB++

                var startSigA = ia
                while (startSigA < runEndA && Character.digit(a[startSigA], 10) == 0) startSigA++
                var startSigB = ib
                while (startSigB < runEndB && Character.digit(b[startSigB], 10) == 0) startSigB++

                val sigLenA = runEndA - startSigA
                val sigLenB = runEndB - startSigB
                if (sigLenA != sigLenB) return sigLenA.compareTo(sigLenB)

                for (k in 0 until sigLenA) {
                    val diff = Character.digit(a[startSigA + k], 10).compareTo(Character.digit(b[startSigB + k], 10))
                    if (diff != 0) return diff
                }

                // Equal numeric value: prefer shorter leading-zero padding first (e.g. "1" before "01")
                val padLenA = runEndA - ia
                val padLenB = runEndB - ib
                if (padLenA != padLenB) return padLenA.compareTo(padLenB)

                ia = runEndA
                ib = runEndB
            } else {
                // Keep Unicode and ASCII digit runs in one ordering class, even against text.
                val left = if (da) '0' else ca.lowercaseChar()
                val right = if (db) '0' else cb.lowercaseChar()
                val lowerDiff = left.compareTo(right)
                if (lowerDiff != 0) return lowerDiff
                ia++
                ib++
            }
        }

        val lenA = endA - startA
        val lenB = endB - startB
        if (lenA != lenB) return lenA.compareTo(lenB)
        var k = 0
        while (k < lenA) {
            val d = a[startA + k].compareTo(b[startB + k])
            if (d != 0) return d
            k++
        }
        return 0
    }

    /**
     * Compares filenames by base name naturally first, then extension naturally (zero allocations).
     */
    fun compareFileNamesNaturally(a: String, b: String): Int {
        val dotA = a.lastIndexOf('.')
        val dotB = b.lastIndexOf('.')
        val baseEndA = if (dotA > 0) dotA else a.length
        val baseEndB = if (dotB > 0) dotB else b.length
        val baseCmp = naturalCompareRange(a, 0, baseEndA, b, 0, baseEndB)
        if (baseCmp != 0) return baseCmp
        val extStartA = if (dotA > 0) dotA + 1 else a.length
        val extStartB = if (dotB > 0) dotB + 1 else b.length
        val extCmp = naturalCompareRange(a, extStartA, a.length, b, extStartB, b.length)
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
                NUMERIC_NAME_REGEX.matches(base)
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
        val smart = smartNumericSort && (field == SortField.NAME || field == SortField.DATE)
        val numericCats = if (smartNumericSort && field != SortField.SIZE) numericCategoriesIn(items) else emptySet()
        val episodeCache = if (smart) {
            items.asSequence()
                .filter {
                    !it.isDirectory && it.category in numericCats &&
                        (it.category == FileCategory.VIDEO || it.category == FileCategory.AUDIO)
                }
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
                    SortField.SIZE -> a.sizeBytes.compareTo(b.sizeBytes).takeIf { it != 0 } ?: naturalNameComparator.compare(a, b)
                    SortField.NAME, SortField.TYPE -> naturalNameComparator.compare(a, b)
                }
                return@Comparator if (ascending) c else -c
            }

            val cmp = when {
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

        // A pair-dependent comparator (date across categories, episode within one)
        // can form cycles. Sort globally first, then permute only each category's slots.
        val episodeOrderComparator = nullsLast<EpisodeKey>()
        val result = items.toMutableList()
        result.sortWith(itemComparator)
        if (smart) {
            for (category in numericCats) {
                val positions = result.indices.filter { !result[it].isDirectory && result[it].category == category }
                val useEpisodes = positions.count { episodeCache[result[it].path] != null } * 2 >= positions.size
                if (!useEpisodes && field == SortField.NAME) continue
                val ordered = positions.map { result[it] }.sortedWith { a, b ->
                    val episodeOrder = if (useEpisodes) {
                        episodeOrderComparator.compare(episodeCache[a.path], episodeCache[b.path])
                    } else 0
                    val cmp = if (episodeOrder != 0) episodeOrder else naturalNameComparator.compare(a, b)
                    if (ascending) cmp else -cmp
                }
                positions.forEachIndexed { index, slot -> result[slot] = ordered[index] }
            }
        }
        return SortResult(result, numericCats.isNotEmpty())
    }
}
