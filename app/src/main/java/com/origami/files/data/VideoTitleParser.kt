package com.origami.files.data

import java.io.File

enum class VideoMediaType {
    MOVIE,
    TV;

    companion object {
        fun fromName(raw: String?): VideoMediaType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MOVIE
    }
}

data class ParsedVideoQuery(
    val cleanTitle: String,
    val year: Int?,
    val mediaTypeHint: VideoMediaType,
    val season: Int?,
    val episode: Int?,
    val isAnimeHint: Boolean,
    val rawTitle: String,
    val skipAutoScrape: Boolean = false,
)

data class VideoLibraryGroup(
    val key: String,
    val isSeries: Boolean,
    val displayName: String,
    val parentPathHint: String,
    val query: ParsedVideoQuery,
    val coverItem: FileItem,
    val videos: List<FileItem>,
    val seasons: List<Int>,
    val totalBytes: Long,
    val folderDirKey: String,
)

/**
 * Pure-Kotlin video filename & folder-name parser for TMDB / Bangumi / TVMaze scraping.
 * Handles Western scene releases (`Dune.Part.Two.2024.2160p.WEB-DL.DDP5.1.H265.mkv`),
 * TV shows (`Breaking.Bad.S01E02.1080p.BluRay.mkv`, `Show/Season 02/E03.mkv`),
 * and anime fansub conventions (`[SweetSub][葬送的芙莉莲][01][1080p][CHS].mkv`, `第12话.mp4`).
 */
object VideoTitleParser {

    private val GENERIC_FOLDER_NAMES = setOf(
        "movies", "movie", "films", "film", "videos", "video", "tv", "tv shows", "tvshows",
        "series", "shows", "anime", "animes", "bangumi", "download", "downloads", "dcim",
        "camera", "media", "shared", "public", "temp", "tmp", "incoming", "complete",
        "电影", "剧集", "电视剧", "视频", "番剧", "动漫", "动画", "下载", "影音", "媒体", "影视",
    )

    private val ANIME_FOLDER_HINTS = setOf(
        "anime", "animes", "bangumi", "donghua", "ova", "番剧", "动漫", "动画", "新番", "アニメ",
    )

    private val PERSONAL_RECORDING_REGEX = Regex(
        """^(?:VID|IMG|MOV|PXL|DSC|MVI|CIMG|DCIM|REC|SCREEN|SCREENREC|SCREENRECORD|SCREENRECORDER|RPReplay|QQVideo|WX_CAMERA|MMEXPORT|TIM_VIDEO|BILI_REC|DOUYIN|KUAISHOU)[_\-\s]?\d{4,}.*""",
        RegexOption.IGNORE_CASE,
    )
    private val PURE_TIMESTAMP_REGEX = Regex("""^(?:19|20)\d{2}[-_.]?\d{2}[-_.]?\d{2}[_\-\sT]?\d{4,6}.*""")

    private val SEASON_FOLDER_REGEX = Regex(
        """^(?:(?:season|series|s|cour)\s*[._\-]?\s*(\d{1,2})|第\s*([0-9一二三四五六七八九十]{1,3})\s*[季部期])$""",
        RegexOption.IGNORE_CASE,
    )
    private val SPECIALS_FOLDER_REGEX = Regex(
        """^(?:specials?|sps?|ovas?|oads?|extras?|bonus|特别篇|特典|番外)$""",
        RegexOption.IGNORE_CASE,
    )

    private val SEASON_IN_TITLE_REGEX = Regex(
        """(?i)(?:^|[\s._\-\[\(（【])(?:S(\d{1,2})\s*E(?:P)?\d{1,4}|Season\s*[._\-]?\s*(\d{1,2})|S(\d{1,2})(?=$|[\s._\-\]\)）】])|第\s*([0-9一二三四五六七八九十]{1,3})\s*[季部期])""",
    )
    private val SEASON_EP_SPLIT_REGEX = Regex(
        """(?i)(?:^|[\s._\-\[\(（【])S\d{1,2}\s*E(?:P)?\d{1,4}.*$""",
    )
    private val CJK_EP_SPLIT_REGEX = Regex("""第\s*\d{1,4}(?:\.\d)?\s*[话話集回章].*$""")
    private val EP_PREFIX_SPLIT_REGEX = Regex("""(?i)(?:^|[\s._\-\[\(（【])(?:EP|E)\d{1,4}(?:\.\d)?(?=$|[\s._\-\]\)）】vV]).*$""")
    private val DASH_EP_SPLIT_REGEX = Regex("""\s+[-–—]\s*\d{1,3}(?:\.\d)?(?:[vV]\d+)?(?:\s|$|[\[\(（【]).*$""")
    private val BRACKET_GROUP_REGEX = Regex("""[\[\(（【]([^\]\)）】]+)[\]\)）】]""")

    private val YEAR_IN_BRACKETS_REGEX = Regex("""[\[\(（【]\s*((?:19|20)\d{2})\s*[\]\)）】]""")
    private val YEAR_DELIMITED_REGEX = Regex("""(?:^|[\s._\-])((?:19|20)\d{2})(?=$|[\s._\-\[\(（【])""")

    // Technical / release tags that mark the end of the real title
    private val TECH_CUT_REGEX = Regex(
        """(?i)(?:^|[\s._\-\[\(（【])(?:2160p|1080p|1080i|720p|576p|480p|4k|8k|uhd|fhd|hd|sd|bdrip|bdremux|blu[\-\s]?ray|web[\-\s]?dl|webrip|hdrip|dvdrip|remux|hdtv|h\.?264|h\.?265|x264|x265|hevc|avc|av1|vp9|xvid|divx|10bit|8bit|ma10p|hi10p|hdr10\+?|hdr|dovi|dolby[\s._]?vision|sdr|aac|flac|ac3|eac3|ddp\d?(?:\.\d)?|dd\d?(?:\.\d)?|dts(?:[\-\s]?hd)?|truehd|atmos|opus|mp3|2audio|dualaudio|multi[\-\s]?sub|multisub|chs|cht|jpsc|jptc|gb|big5|sub|subs|raw|raws|proper|repack|extended|uncut|unrated|directors?[\s._]?cut|imax|nf|amzn|dsnp|atvp|hmax|baha|bilibili|vcb[\-\s]?studio|简日|繁日|简繁|双语|中字|内封|内嵌|国语|粤语|日语|无删减|完整版|蓝光|超清|高清)(?=$|[\s._\-\]\)）】+])""",
    )

    private val PURE_NOISE_BRACKET_REGEX = Regex(
        """(?i)^(?:\d{1,4}p|\d{3,4}x\d{3,4}|4k|8k|uhd|bd|bdrip|blu[\-\s]?ray|web[\-\s]?dl|webrip|hevc|avc|av1|x264|x265|h\.?264|h\.?265|10bit|8bit|ma10p|hi10p|hdr|hdr10\+?|dv|dovi|flac|aac|ac3|eac3|dts|opus|chs|cht|sc|tc|gb|big5|jpsc|jptc|简日|繁日|简繁|双语|中字|内封|内嵌|简中|繁中|国语|粤语|日语|raw|raws|v\d+|fin|end|final|ova|oad|sp|ncop|nced|\d{1,3}(?:\.\d)?(?:v\d+)?|[0-9a-f]{8})$""",
    )

    private val RELEASE_GROUP_HINT_REGEX = Regex(
        """(?i)(?:sub|subs|raw|raws|studio|rip|fansub|team|group|字幕|压制|搬运|汉化|动漫|番组|喵萌|樱都|悠哈|千夏|极影|幻樱|澄空|华盟|诸神|北宇治|漫猫|爱恋|雪飘|风车|动漫国|vcb|lilith|lolihouse|sweetsub|ank|dbd|reinforce|erai|subsplease|horriblesubs|judas|ember|nyaa)""",
    )

    private val TRAILING_SEASON_CLEAN_REGEX = Regex(
        """(?i)[\s._\-]+(?:season\s*\d{1,2}|s\d{1,2}|第\s*[0-9一二三四五六七八九十]{1,3}\s*[季部期])$""",
    )

    private val CJK_CHAR_REGEX = Regex("""[\u3040-\u30FF\u3400-\u4DBF\u4E00-\u9FFF\uAC00-\uD7AF]""")

    private val SEASON_EPISODE = Regex("""(?i)(?:^|[\s._\-\[\(（【])S(\d{1,2})\s*E(?:P)?\d""")
    private val ANIME_EPISODE = Regex("""第\s*\d{1,3}\s*[话話]""")
    private val LEADING_BRACKETS = Regex("""^(?:[\[\(（【][^\]\)）】]{1,40}[\]\)）】]\s*)+""")
    private val YEAR_ONLY = Regex("""^(?:19|20)\d{2}$""")
    private val TRAILING_SEPARATOR = Regex("""\s*[-–—|·/]+\s*$""")
    private val LEADING_SEPARATOR = Regex("""^\s*[-–—|·/]+\s*""")
    private val WHITESPACE = Regex("""\s+""")

    fun isLikelyPersonalRecording(fileName: String): Boolean {
        val stem = fileName.substringBeforeLast('.', fileName).trim()
        if (stem.isEmpty()) return true
        return PERSONAL_RECORDING_REGEX.matches(stem) || PURE_TIMESTAMP_REGEX.matches(stem)
    }

    fun isGenericFolderName(name: String?): Boolean {
        val clean = name?.trim()?.lowercase().orEmpty()
        if (clean.isEmpty()) return true
        return clean in GENERIC_FOLDER_NAMES
    }

    fun isSeasonSubfolder(folderName: String?): Boolean {
        val clean = folderName?.trim().orEmpty()
        if (clean.isEmpty()) return false
        return SEASON_FOLDER_REGEX.matches(clean) || SPECIALS_FOLDER_REGEX.matches(clean)
    }

    fun extractSeasonFromFolderName(folderName: String?): Int? {
        val clean = folderName?.trim().orEmpty()
        if (clean.isEmpty()) return null
        if (SPECIALS_FOLDER_REGEX.matches(clean)) return 0
        val m = SEASON_FOLDER_REGEX.matchEntire(clean) ?: return null
        val digitStr = m.groupValues[1].ifBlank { m.groupValues[2] }
        return parseChineseOrArabicInt(digitStr)
    }

    fun extractYear(text: String): Int? {
        YEAR_IN_BRACKETS_REGEX.findAll(text).lastOrNull()?.let { m ->
            val y = m.groupValues[1].toIntOrNull()
            if (y != null && y in 1920..2035) return y
        }
        // Avoid treating the leading title like "2001 A Space Odyssey" or "1917" as only a year
        val matches = YEAR_DELIMITED_REGEX.findAll(text).toList()
        for (m in matches.asReversed()) {
            val y = m.groupValues[1].toIntOrNull() ?: continue
            if (y !in 1920..2035) continue
            // If the year is at index 0 and there's more title text after it, skip unless there's another year
            if (m.range.first == 0 && text.trim().length > 4) continue
            return y
        }
        return null
    }

    private val EXPLICIT_TV_EPISODE_REGEX = Regex(
        """(?i)(?:(?:^|[\s._\-\[\(（【])S(\d{1,2})\s*E(?:P)?(\d{1,4})|第\s*(\d{1,4})\s*[话話集回章]|(?:^|[\s._\-\[\(（【])(?:EP|E)(\d{1,4})(?=$|[\s._\-\]\)）】vV])|[\[\(（【]\s*(\d{1,3})(?:[vV]\d+)?\s*[\]\)）】])""",
    )

    fun hasExplicitEpisodeMarker(fileName: String): Boolean {
        val base = fileName.substringBeforeLast('.', fileName)
        val m = EXPLICIT_TV_EPISODE_REGEX.find(base) ?: return false
        val bracketOnly = m.groupValues[5]
        if (bracketOnly.isNotEmpty()) {
            val n = bracketOnly.toIntOrNull() ?: return false
            if (n == 264 || n == 265 || n == 720 || n == 480) return false
        }
        return true
    }

    fun extractEpisodeForVideo(
        fileName: String,
        parentFolderName: String? = null,
        defaultSeason: Int = 1,
        allowLooseNumber: Boolean = true,
    ): EpisodeKey? {
        val explicit = hasExplicitEpisodeMarker(fileName)
        if (!allowLooseNumber && !explicit) return null
        val base = fileName.substringBeforeLast('.', fileName)
        // Strip technical suffix (2160p, DDP5.1, H265, etc.) when parsing loose episode numbers
        val candidateName = if (explicit) {
            fileName
        } else {
            val cut = TECH_CUT_REGEX.find(base)
            if (cut != null && cut.range.first > 0) base.substring(0, cut.range.first) + ".mkv" else fileName
        }
        val baseKey = FileSorter.extractEpisodeKey(candidateName) ?: return null
        // If filename already specified explicit SxxExx, trust it; otherwise apply folder season if available.
        val hasExplicitSeason = SEASON_EPISODE.containsMatchIn(fileName)
        if (hasExplicitSeason) return baseKey
        val folderSeason = extractSeasonFromFolderName(parentFolderName)
        return baseKey.copy(season = folderSeason ?: defaultSeason)
    }

    fun parse(
        fileName: String,
        parentFolderName: String? = null,
        grandParentFolderName: String? = null,
        isSeriesContext: Boolean = false,
    ): ParsedVideoQuery {
        val stem = fileName.substringBeforeLast('.', fileName).trim()
        val isSeasonDir = isSeasonSubfolder(parentFolderName)
        val folderSeason = extractSeasonFromFolderName(parentFolderName)
        val effectiveFolder = if (isSeasonDir) grandParentFolderName else parentFolderName
        val hasMeaningfulFolder = !isGenericFolderName(effectiveFolder)

        val epKey = extractEpisodeForVideo(
            fileName = fileName,
            parentFolderName = parentFolderName,
            defaultSeason = folderSeason ?: 1,
            allowLooseNumber = isSeriesContext || isSeasonDir,
        )
        val titleSeason = extractSeasonFromText(stem) ?: extractSeasonFromText(effectiveFolder.orEmpty())
        val season = epKey?.season ?: folderSeason ?: titleSeason
        val episode = epKey?.episode

        val isPersonal = !isSeriesContext && !hasMeaningfulFolder && isLikelyPersonalRecording(fileName)

        // Anime hint detection
        val bracketCount = BRACKET_GROUP_REGEX.findAll(stem).count()
        val hasAnimeFolder = listOfNotNull(parentFolderName, grandParentFolderName).any { dir ->
            val lower = dir.lowercase()
            ANIME_FOLDER_HINTS.any { lower.contains(it) }
        }
        val hasAnimePattern = bracketCount >= 2 ||
            RELEASE_GROUP_HINT_REGEX.containsMatchIn(stem) ||
            ANIME_EPISODE.containsMatchIn(stem)
        val isAnimeHint = hasAnimeFolder || (hasAnimePattern && (CJK_CHAR_REGEX.containsMatchIn(stem) || CJK_CHAR_REGEX.containsMatchIn(effectiveFolder.orEmpty()) || bracketCount >= 3))

        val isTv = isSeriesContext || isSeasonDir || episode != null || season != null

        // Choose best source string for title extraction:
        // - For series/anime inside a dedicated show folder, folder name is dramatically cleaner than `[Sub][Show][01][1080p].mkv`!
        // - For a standalone movie inside a generic folder (`/Movies/Dune.2021.mkv`), use filename stem.
        // - For a standalone movie inside a dedicated movie folder (`/Movies/Dune (2021)/movie.mkv`), prefer cleaned filename unless stem is too short/generic, then folder.
        val cleanedStem = cleanTitleString(stem)
        val cleanedFolder = effectiveFolder?.takeIf { !isGenericFolderName(it) }?.let(::cleanTitleString).orEmpty()

        val chosenTitle = when {
            isTv && cleanedFolder.isNotBlank() -> cleanedFolder
            !isTv && cleanedStem.length >= 2 && !isGenericVideoStem(cleanedStem) -> cleanedStem
            cleanedFolder.isNotBlank() -> cleanedFolder
            else -> cleanedStem.ifBlank { stem }
        }

        val year = extractYear(effectiveFolder.orEmpty().takeIf { isTv && cleanedFolder.isNotBlank() } ?: stem)
            ?: extractYear(stem)
            ?: extractYear(effectiveFolder.orEmpty())

        return ParsedVideoQuery(
            cleanTitle = chosenTitle.trim(),
            year = year,
            mediaTypeHint = if (isTv) VideoMediaType.TV else VideoMediaType.MOVIE,
            season = if (isTv) (season ?: 1) else null,
            episode = if (isTv) episode else null,
            isAnimeHint = isAnimeHint,
            rawTitle = if (isTv && hasMeaningfulFolder) effectiveFolder.orEmpty() else stem,
            skipAutoScrape = isPersonal || chosenTitle.length < 2,
        )
    }

    /**
     * Cleans release-group brackets, technical tags, episode numbers, years, and separators
     * to leave a crisp searchable movie/series/anime title.
     */
    fun cleanTitleString(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""

        // Step 1: Handle anime bracket-segmented filenames like `[SweetSub][葬送的芙莉莲][01][1080p][CHS]`
        // If most of the string is inside brackets, extract the best non-group, non-tech bracket segment!
        val outsideBrackets = s.replace(BRACKET_GROUP_REGEX, " ").trim()
        if (outsideBrackets.length <= 2) {
            val segments = BRACKET_GROUP_REGEX.findAll(s)
                .map { it.groupValues[1].trim() }
                .filter { it.isNotEmpty() }
                .toList()
            val candidate = pickBestTitleFromBrackets(segments)
            if (!candidate.isNullOrBlank()) {
                s = candidate
            }
        } else {
            // Strip leading release-group tag `[GroupName]` or `【字幕组】`
            s = s.replace(LEADING_BRACKETS, "")
            // Strip trailing/inline noise brackets (resolutions, codecs, episode numbers, checksums, years)
            s = BRACKET_GROUP_REGEX.replace(s) { m ->
                val inner = m.groupValues[1].trim()
                when {
                    inner.isEmpty() -> " "
                    PURE_NOISE_BRACKET_REGEX.matches(inner) -> " "
                    YEAR_ONLY.matches(inner) -> " "
                    TECH_CUT_REGEX.containsMatchIn(inner) -> " "
                    RELEASE_GROUP_HINT_REGEX.containsMatchIn(inner) -> " "
                    else -> " $inner "
                }
            }
        }

        // Step 2: Cut trailing episode markers (S01E02, EP03, 第01话, " - 02")
        s = SEASON_EP_SPLIT_REGEX.replace(s, "")
        s = CJK_EP_SPLIT_REGEX.replace(s, "")
        s = EP_PREFIX_SPLIT_REGEX.replace(s, "")
        s = DASH_EP_SPLIT_REGEX.replace(s, "")

        // Step 3: Cut trailing year + everything after it (e.g. `Dune.Part.Two.2024.2160p...` -> `Dune.Part.Two`)
        val yearMatch = YEAR_DELIMITED_REGEX.findAll(s).firstOrNull { m ->
            val y = m.groupValues[1].toIntOrNull()
            y != null && y in 1920..2035 && m.range.first > 0
        }
        if (yearMatch != null) {
            val prefix = s.substring(0, yearMatch.range.first).trim()
            if (prefix.length >= 2) {
                s = prefix
            }
        }

        // Step 4: Cut at first technical tag (`1080p`, `BluRay`, `WEB-DL`, `HEVC`, `CHS`, etc.)
        val techMatch = TECH_CUT_REGEX.find(s)
        if (techMatch != null && techMatch.range.first > 0) {
            val prefix = s.substring(0, techMatch.range.first).trim()
            if (prefix.length >= 2) {
                s = prefix
            }
        }

        // Step 5: Strip trailing season suffix for series search (`Title Season 2`, `标题 第二季`)
        val withoutSeason = TRAILING_SEASON_CLEAN_REGEX.replace(s, "").trim()
        if (withoutSeason.length >= 2) {
            s = withoutSeason
        }

        // Step 6: Normalize separators (`_` and `.` to spaces, preserving decimal numbers like `3.0` / `2.22`)
        s = s.replace('_', ' ')
        s = buildString(s.length) {
            for (i in s.indices) {
                val ch = s[i]
                if (ch == '.' && !(i > 0 && i + 1 < s.length && s[i - 1].isDigit() && s[i + 1].isDigit())) {
                    append(' ')
                } else {
                    append(ch)
                }
            }
        }
            .replace(TRAILING_SEPARATOR, "")
            .replace(LEADING_SEPARATOR, "")
            .replace(WHITESPACE, " ")
            .trim()

        return s
    }

    private fun pickBestTitleFromBrackets(segments: List<String>): String? {
        if (segments.isEmpty()) return null
        val filtered = segments.filterNot { seg ->
            PURE_NOISE_BRACKET_REGEX.matches(seg) ||
                YEAR_ONLY.matches(seg) ||
                TECH_CUT_REGEX.containsMatchIn(seg)
        }
        if (filtered.isEmpty()) return null
        // Skip first segment if it looks like a fansub/release group and another segment exists
        val candidates = if (filtered.size >= 2 && RELEASE_GROUP_HINT_REGEX.containsMatchIn(filtered.first())) {
            filtered.drop(1)
        } else if (filtered.size >= 2 && !CJK_CHAR_REGEX.containsMatchIn(filtered.first()) && CJK_CHAR_REGEX.containsMatchIn(filtered[1])) {
            // e.g. `[LoliHouse][葬送的芙莉莲]` -> prefer the title segment over group name
            filtered.drop(1)
        } else if (filtered.size >= 2) {
            // In `[Group][Title][Ep]`, index 1 is almost always the title
            listOf(filtered[1]) + filtered.drop(2) + listOf(filtered[0])
        } else {
            filtered
        }
        return candidates.firstOrNull { it.length >= 2 } ?: filtered.firstOrNull()
    }

    private fun extractSeasonFromText(text: String): Int? {
        if (text.isBlank()) return null
        val m = SEASON_IN_TITLE_REGEX.find(text) ?: return null
        val raw = m.groupValues.drop(1).firstOrNull { it.isNotBlank() } ?: return null
        return parseChineseOrArabicInt(raw)
    }

    private fun parseChineseOrArabicInt(raw: String): Int? {
        raw.toIntOrNull()?.let { return it }
        return when (raw.trim()) {
            "一" -> 1
            "二", "两", "兩" -> 2
            "三" -> 3
            "四" -> 4
            "五" -> 5
            "六" -> 6
            "七" -> 7
            "八" -> 8
            "九" -> 9
            "十" -> 10
            else -> null
        }
    }

    private fun isGenericVideoStem(cleaned: String): Boolean {
        val lower = cleaned.lowercase()
        return lower in setOf("movie", "film", "video", "main", "disc1", "disc 1", "cd1", "cd 1", "part1", "part 1")
    }
}

/**
 * Smartly groups indexed videos into Poster Wall / Library entries:
 * - Multi-episode anime/TV folders (including `Season 01` + `Season 02` subfolders under a show folder)
 *   collapse into 1 Series entry so TMDB/Bangumi is queried once per show and episodes are listed neatly.
 * - Flat folders holding standalone movies (`/Movies/Dune.2021.mkv`, `/Movies/Inception.2010.mkv`)
 *   expand into individual Movie entries so every movie gets its own poster!
 */
object VideoLibraryGrouper {

    fun dirKeyFor(item: FileItem): String = if (item.isRemoteSmb) {
        val parentRel = item.smbRelativePath.orEmpty().substringBeforeLast('/', "")
        "r:${item.remoteProtocol?.name.orEmpty()}:${item.smbConnectionId.orEmpty()}:$parentRel"
    } else {
        "l:${File(item.path).parent.orEmpty()}"
    }

    fun parentDirKeyOf(dirKey: String): String? {
        if (dirKey.startsWith("r:")) {
            val parts = dirKey.split(":", limit = 4)
            if (parts.size < 4) return null
            val rel = parts[3]
            if (rel.isEmpty()) return null
            val parentRel = rel.substringBeforeLast('/', "")
            return "${parts[0]}:${parts[1]}:${parts[2]}:$parentRel"
        }
        if (dirKey.startsWith("l:")) {
            val path = dirKey.removePrefix("l:")
            val parent = File(path).parent ?: return null
            return "l:$parent"
        }
        return null
    }

    fun parentFolderNameOf(item: FileItem): String? = if (item.isRemoteSmb) {
        item.smbRelativePath.orEmpty().substringBeforeLast('/', "").substringAfterLast('/').takeIf { it.isNotBlank() }
    } else {
        File(item.path).parentFile?.name?.takeIf { it.isNotBlank() }
    }

    fun grandParentFolderNameOf(item: FileItem): String? = if (item.isRemoteSmb) {
        val parentRel = item.smbRelativePath.orEmpty().substringBeforeLast('/', "")
        parentRel.substringBeforeLast('/', "").substringAfterLast('/').takeIf { it.isNotBlank() }
    } else {
        File(item.path).parentFile?.parentFile?.name?.takeIf { it.isNotBlank() }
    }

    fun group(
        videos: List<FileItem>,
        sidecars: List<FileItem> = emptyList(),
        fallbackName: String = "Videos",
    ): List<VideoLibraryGroup> {
        if (videos.isEmpty()) return emptyList()

        val nfoDirsWithTvShow = sidecars
            .filter { it.name.equals("tvshow.nfo", ignoreCase = true) }
            .mapTo(mutableSetOf()) { dirKeyFor(it) }

        // Group initially by logical show folder (collapsing `Show/Season 01` -> `Show`)
        val byBucketKey = linkedMapOf<String, MutableList<FileItem>>()
        val bucketDisplayName = mutableMapOf<String, String>()
        val bucketIsSeasonMerged = mutableSetOf<String>()

        for (video in videos) {
            val rawDirKey = dirKeyFor(video)
            val parentName = parentFolderNameOf(video)
            val grandParentName = grandParentFolderNameOf(video)
            if (VideoTitleParser.isSeasonSubfolder(parentName) && !VideoTitleParser.isGenericFolderName(grandParentName)) {
                val showDirKey = parentDirKeyOf(rawDirKey) ?: rawDirKey
                byBucketKey.getOrPut(showDirKey) { mutableListOf() }.add(video)
                bucketDisplayName[showDirKey] = grandParentName.orEmpty().ifBlank { fallbackName }
                bucketIsSeasonMerged.add(showDirKey)
            } else {
                byBucketKey.getOrPut(rawDirKey) { mutableListOf() }.add(video)
                bucketDisplayName.putIfAbsent(rawDirKey, parentName.orEmpty().ifBlank { fallbackName })
            }
        }

        val groups = mutableListOf<VideoLibraryGroup>()

        for ((dirKey, rawVideos) in byBucketKey) {
            val folderName = bucketDisplayName[dirKey] ?: fallbackName
            val episodeKeys = rawVideos.associate { it.path to
                VideoTitleParser.extractEpisodeForVideo(it.name, parentFolderNameOf(it))
            }
            val isSeries = isSeriesBucket(
                episodeKeys = episodeKeys,
                folderName = folderName,
                videos = rawVideos,
                isSeasonMerged = dirKey in bucketIsSeasonMerged,
                hasTvShowNfo = dirKey in nfoDirsWithTvShow,
            )

            if (isSeries) {
                val sorted = sortSeriesVideos(rawVideos, episodeKeys)
                val first = sorted.first()
                val seasons = sorted.mapNotNull { v ->
                    episodeKeys[v.path]?.season
                        ?: VideoTitleParser.extractSeasonFromFolderName(parentFolderNameOf(v))
                }.distinct().sorted().ifEmpty { listOf(1) }

                val query = VideoTitleParser.parse(
                    fileName = first.name,
                    parentFolderName = if (dirKey in bucketIsSeasonMerged) parentFolderNameOf(first) else folderName,
                    grandParentFolderName = if (dirKey in bucketIsSeasonMerged) folderName else grandParentFolderNameOf(first),
                    isSeriesContext = true,
                )
                groups.add(
                    VideoLibraryGroup(
                        key = "series:$dirKey",
                        isSeries = true,
                        displayName = query.cleanTitle.ifBlank { folderName },
                        parentPathHint = parentHintFor(first),
                        query = query,
                        coverItem = first,
                        videos = sorted,
                        seasons = seasons,
                        totalBytes = sorted.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                        folderDirKey = dirKey,
                    ),
                )
            } else {
                // Standalone movie(s) — each video gets its own Movie poster card!
                val dedicatedSingleFolder = rawVideos.size == 1 && !VideoTitleParser.isGenericFolderName(folderName)
                for (video in rawVideos) {
                    val query = VideoTitleParser.parse(
                        fileName = video.name,
                        parentFolderName = if (dedicatedSingleFolder) folderName else null,
                        grandParentFolderName = if (dedicatedSingleFolder) grandParentFolderNameOf(video) else null,
                        isSeriesContext = false,
                    )
                    val fallbackTitle = video.name.substringBeforeLast('.').ifBlank { video.name }
                    groups.add(
                        VideoLibraryGroup(
                            key = "file:${video.path}",
                            isSeries = false,
                            displayName = query.cleanTitle.ifBlank { fallbackTitle },
                            parentPathHint = parentHintFor(video),
                            query = query,
                            coverItem = video,
                            videos = listOf(video),
                            seasons = emptyList(),
                            totalBytes = video.sizeBytes.coerceAtLeast(0L),
                            folderDirKey = dirKey,
                        ),
                    )
                }
            }
        }

        return groups.sortedWith(Comparator { a, b -> FileSorter.naturalCompare(a.displayName, b.displayName) })
    }

    private fun isSeriesBucket(
        episodeKeys: Map<String, EpisodeKey?>,
        folderName: String,
        videos: List<FileItem>,
        isSeasonMerged: Boolean,
        hasTvShowNfo: Boolean,
    ): Boolean {
        if (hasTvShowNfo || isSeasonMerged) return true
        if (videos.size < 2) {
            // Single episode file explicitly named S01E01 inside a dedicated folder
            val only = videos.firstOrNull() ?: return false
            val hasExplicitSeasonEp = Regex("""(?i)(?:^|[\s._\-\[\(（【])S\d{1,2}\s*E(?:P)?\d{1,4}""").containsMatchIn(only.name)
            return hasExplicitSeasonEp && !VideoTitleParser.isGenericFolderName(folderName)
        }
        // Generic root folder like `/Movies/` or `/Download/` should not merge unrelated movies unless they look like episodes of one show
        val epMatches = episodeKeys.values.count { it != null }
        if (VideoTitleParser.isGenericFolderName(folderName)) {
            if (epMatches * 2 < videos.size) return false
            // Check whether at least half share the same cleaned title prefix
            val titles = videos.map { VideoTitleParser.cleanTitleString(it.name.substringBeforeLast('.')).lowercase() }
                .filter { it.length >= 2 }
            val topFreq = titles.groupingBy { it }.eachCount().values.maxOrNull() ?: 0
            return topFreq >= 2 && topFreq * 2 >= videos.size
        }
        // Dedicated non-generic folder with >= 2 videos: treat as series if >= half have episode numbers or share a common title
        if (epMatches * 2 >= videos.size) return true
        val cleanedTitles = videos.map { VideoTitleParser.cleanTitleString(it.name.substringBeforeLast('.')).lowercase() }
            .filter { it.length >= 2 }
        val commonCount = cleanedTitles.groupingBy { it }.eachCount().values.maxOrNull() ?: 0
        return commonCount >= 2 && commonCount * 2 >= videos.size
    }

    private fun sortSeriesVideos(videos: List<FileItem>, episodeKeys: Map<String, EpisodeKey?>): List<FileItem> {
        if (videos.size <= 1) return videos
        return videos.sortedWith(
            Comparator { a, b ->
                val ea = episodeKeys[a.path]
                val eb = episodeKeys[b.path]
                when {
                    ea != null && eb != null -> {
                        val cmp = ea.compareTo(eb)
                        if (cmp != 0) cmp else FileSorter.compareFileNamesNaturally(a.name, b.name)
                    }
                    ea != null -> -1
                    eb != null -> 1
                    else -> FileSorter.compareFileNamesNaturally(a.name, b.name)
                }
            },
        )
    }

    private fun parentHintFor(item: FileItem): String = if (item.isRemoteSmb) {
        val rel = item.smbRelativePath.orEmpty().substringBeforeLast('/', "")
        val parentOfFolder = rel.substringBeforeLast('/', "")
        parentOfFolder.ifBlank { item.remoteProtocol?.label.orEmpty() }
    } else {
        File(item.path).parentFile?.name.orEmpty()
    }
}
