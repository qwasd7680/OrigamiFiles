package com.origami.files.data

import java.io.File

enum class VideoMediaType {
    MOVIE, TV;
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

object VideoTitleParser {
    private val GENERIC_FOLDER_NAMES = setOf(
        "movies", "movie", "films", "film", "videos", "video", "tv", "tv shows", "tvshows",
        "series", "shows", "anime", "animes", "bangumi", "download", "downloads", "dcim",
        "camera", "media", "shared", "public", "temp", "tmp", "incoming", "complete",
        "电影", "剧集", "电视剧", "视频", "番剧", "动漫", "动画", "下载", "影音", "媒体", "影视",
    )
    private val GENERIC_VIDEO_STEMS = setOf(
        "movie", "film", "video", "main", "disc1", "disc 1", "cd1", "cd 1", "part1", "part 1",
    )
    private val ANIME_FOLDER_HINTS = setOf(
        "anime", "animes", "bangumi", "donghua", "ova", "番剧", "动漫", "动画", "新番", "アニメ",
    )
    private val PERSONAL_RECORDING_REGEX = Regex(
        """^(?:VID|IMG|MOV|PXL|DSC|MVI|CIMG|DCIM|REC|SCREEN|SCREENREC|SCREENRECORD|SCREENRECORDER|""" +
            """RPReplay|QQVideo|WX_CAMERA|MMEXPORT|TIM_VIDEO|BILI_REC|DOUYIN|KUAISHOU)[_\-\s]?\d{4,}.*""",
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
        """(?i)(?:^|[\s._\-\[\(（【])(?:S(\d{1,2})\s*E(?:P)?\d{1,4}|Season\s*[._\-]?\s*(\d{1,2})|""" +
            """S(\d{1,2})(?=$|[\s._\-\]\)）】])|第\s*([0-9一二三四五六七八九十]{1,3})\s*[季部期])""",
    )
    private val SEASON_EP_SPLIT_REGEX = Regex("""(?i)(?:^|[\s._\-\[\(（【])S\d{1,2}\s*E(?:P)?\d{1,4}.*$""")
    private val CJK_EP_SPLIT_REGEX = Regex("""第\s*\d{1,4}(?:\.\d)?\s*[话話集回章].*$""")
    private val EP_PREFIX_SPLIT_REGEX = Regex("""(?i)(?:^|[\s._\-\[\(（【])(?:EP|E)\d{1,4}(?:\.\d)?(?=$|[\s._\-\]\)）】vV]).*$""")
    private val DASH_EP_SPLIT_REGEX = Regex("""\s+[-–—]\s*\d{1,3}(?:\.\d)?(?:[vV]\d+)?(?:\s|$|[\[\(（【]).*$""")
    private val BRACKET_GROUP_REGEX = Regex("""[\[\(（【]([^\]\)）】]+)[\]\)）】]""")
    private val YEAR_IN_BRACKETS_REGEX = Regex("""[\[\(（【]\s*((?:19|20)\d{2})\s*[\]\)）】]""")
    private val YEAR_DELIMITED_REGEX = Regex("""(?:^|[\s._\-])((?:19|20)\d{2})(?=$|[\s._\-\[\(（【])""")
    private val TECH_CUT_REGEX = Regex(
        """(?i)(?:^|[\s._\-\[\(（【])(?:2160p|1080p|1080i|720p|576p|480p|4k|8k|uhd|fhd|hd|sd|""" +
            """bdrip|bdremux|blu[\-\s]?ray|web[\-\s]?dl|webrip|hdrip|dvdrip|remux|hdtv|""" +
            """h\.?264|h\.?265|x264|x265|hevc|avc|av1|vp9|xvid|divx|10bit|8bit|ma10p|hi10p|""" +
            """hdr10\+?|hdr|dovi|dolby[\s._]?vision|sdr|aac|flac|ac3|eac3|ddp\d?(?:\.\d)?|dd\d?(?:\.\d)?|""" +
            """dts(?:[\-\s]?hd)?|truehd|atmos|opus|mp3|2audio|dualaudio|multi[\-\s]?sub|multisub|""" +
            """chs|cht|jpsc|jptc|gb|big5|sub|subs|raw|raws|proper|repack|extended|uncut|unrated|""" +
            """directors?[\s._]?cut|imax|nf|amzn|dsnp|atvp|hmax|baha|bilibili|vcb[\-\s]?studio|""" +
            """简日|繁日|简繁|双语|中字|内封|内嵌|国语|粤语|日语|无删减|完整版|蓝光|超清|高清)(?=$|[\s._\-\]\)）】+])""",
    )
    private val PURE_NOISE_BRACKET_REGEX = Regex(
        """(?i)^(?:\d{1,4}p|\d{3,4}x\d{3,4}|4k|8k|uhd|bd|bdrip|blu[\-\s]?ray|web[\-\s]?dl|webrip|""" +
            """hevc|avc|av1|x264|x265|h\.?264|h\.?265|10bit|8bit|ma10p|hi10p|hdr|hdr10\+?|dv|dovi|""" +
            """flac|aac|ac3|eac3|dts|opus|chs|cht|sc|tc|gb|big5|jpsc|jptc|简日|繁日|简繁|双语|中字|""" +
            """内封|内嵌|简中|繁中|国语|粤语|日语|raw|raws|v\d+|fin|end|final|ova|oad|sp|ncop|nced|""" +
            """\d{1,3}(?:\.\d)?(?:v\d+)?|[0-9a-f]{8})$""",
    )
    private val RELEASE_GROUP_HINT_REGEX = Regex(
        """(?i)(?:sub|subs|raw|raws|studio|rip|fansub|team|group|字幕|压制|搬运|汉化|动漫|番组|""" +
            """喵萌|樱都|悠哈|千夏|极影|幻樱|澄空|华盟|诸神|北宇治|漫猫|爱恋|雪飘|风车|动漫国|""" +
            """vcb|lilith|lolihouse|sweetsub|ank|dbd|reinforce|erai|subsplease|horriblesubs|judas|ember|nyaa)""",
    )
    private val TRAILING_SEASON_CLEAN_REGEX = Regex(
        """(?i)[\s._\-]+(?:season\s*\d{1,2}|s\d{1,2}|第\s*[0-9一二三四五六七八九十]{1,3}\s*[季部期])$""",
    )
    private val CJK_CHAR_REGEX = Regex("""[\u3040-\u30FF\u3400-\u4DBF\u4E00-\u9FFF\uAC00-\uD7AF]""")
    internal val SEASON_EPISODE = Regex("""(?i)(?:^|[\s._\-\[\(（【])S(\d{1,2})\s*E(?:P)?\d{1,4}""")
    private val ANIME_EPISODE = Regex("""第\s*\d{1,3}\s*[话話]""")
    private val LEADING_BRACKETS = Regex("""^(?:[\[\(（【][^\]\)）】]{1,40}[\]\)）】]\s*)+""")
    private val YEAR_ONLY = Regex("""^(?:19|20)\d{2}$""")
    private val TRAILING_SEPARATOR = Regex("""\s*[-–—|·/]+\s*$""")
    private val LEADING_SEPARATOR = Regex("""^\s*[-–—|·/]+\s*""")
    private val WHITESPACE = Regex("""\s+""")
    private val EXPLICIT_TV_EPISODE_REGEX = Regex(
        """(?i)(?:(?:^|[\s._\-\[\(（【])S(\d{1,2})\s*E(?:P)?(\d{1,4})|第\s*(\d{1,4})\s*[话話集回章]|""" +
            """(?:^|[\s._\-\[\(（【])(?:EP|E)(\d{1,4})(?=$|[\s._\-\]\)）】vV])|""" +
            """[\[\(（【]\s*(\d{1,3})(?:[vV]\d+)?\s*[\]\)）】])""",
    )

    fun isLikelyPersonalRecording(fileName: String): Boolean {
        val stem = fileName.substringBeforeLast('.', fileName).trim()
        return stem.isEmpty() || PERSONAL_RECORDING_REGEX.matches(stem) || PURE_TIMESTAMP_REGEX.matches(stem)
    }

    fun isGenericFolderName(name: String?): Boolean =
        name?.trim()?.lowercase().let { it.isNullOrEmpty() || it in GENERIC_FOLDER_NAMES }

    fun isSeasonSubfolder(folderName: String?): Boolean = folderName?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { SEASON_FOLDER_REGEX.matches(it) || SPECIALS_FOLDER_REGEX.matches(it) } == true

    fun extractSeasonFromFolderName(folderName: String?): Int? {
        val clean = folderName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (SPECIALS_FOLDER_REGEX.matches(clean)) return 0
        val m = SEASON_FOLDER_REGEX.matchEntire(clean) ?: return null
        return parseChineseOrArabicInt(m.groupValues[1].ifBlank { m.groupValues[2] })
    }

    fun extractYear(text: String): Int? {
        YEAR_IN_BRACKETS_REGEX.findAll(text).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
            ?.takeIf { it in 1920..2035 }
            ?.let { return it }
        return YEAR_DELIMITED_REGEX.findAll(text).toList().asReversed().firstNotNullOfOrNull { m ->
            val y = m.groupValues[1].toIntOrNull()
            if (y != null && y in 1920..2035 && !(m.range.first == 0 && text.trim().length > 4)) y else null
        }
    }

    fun hasExplicitEpisodeMarker(fileName: String): Boolean {
        val m = EXPLICIT_TV_EPISODE_REGEX.find(fileName.substringBeforeLast('.', fileName)) ?: return false
        val bracketOnly = m.groupValues[5]
        return bracketOnly.isEmpty() || bracketOnly.toIntOrNull()?.let { it != 264 && it != 265 && it != 720 && it != 480 } == true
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
        val candidate = if (explicit) fileName else {
            val cut = TECH_CUT_REGEX.find(base)
            if (cut != null && cut.range.first > 0) base.substring(0, cut.range.first) + ".mkv" else fileName
        }
        val key = FileSorter.extractEpisodeKey(candidate) ?: return null
        return if (SEASON_EPISODE.containsMatchIn(fileName)) {
            key
        } else {
            key.copy(season = extractSeasonFromFolderName(parentFolderName) ?: defaultSeason)
        }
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
        val epKey = extractEpisodeForVideo(fileName, parentFolderName, folderSeason ?: 1, isSeriesContext || isSeasonDir)
        val season = epKey?.season
            ?: folderSeason
            ?: extractSeasonFromText(stem)
            ?: extractSeasonFromText(effectiveFolder.orEmpty())
        val episode = epKey?.episode
        val isPersonal = !isSeriesContext && !hasMeaningfulFolder && isLikelyPersonalRecording(fileName)

        val bracketCount = BRACKET_GROUP_REGEX.findAll(stem).count()
        val hasAnimeFolder = listOfNotNull(parentFolderName, grandParentFolderName).any { d ->
            ANIME_FOLDER_HINTS.any { d.lowercase().contains(it) }
        }
        val isAnimeHint = hasAnimeFolder || (
            (bracketCount >= 2 || RELEASE_GROUP_HINT_REGEX.containsMatchIn(stem) || ANIME_EPISODE.containsMatchIn(stem)) &&
                (CJK_CHAR_REGEX.containsMatchIn(stem) || CJK_CHAR_REGEX.containsMatchIn(effectiveFolder.orEmpty()) || bracketCount >= 3)
            )
        val isTv = isSeriesContext || isSeasonDir || episode != null || season != null

        val cleanedStem = cleanTitleString(stem)
        val cleanedFolder = effectiveFolder?.takeIf { !isGenericFolderName(it) }?.let(::cleanTitleString).orEmpty()
        val chosenTitle = when {
            isTv && cleanedFolder.isNotBlank() -> cleanedFolder
            !isTv && cleanedStem.length >= 2 && cleanedStem.lowercase() !in GENERIC_VIDEO_STEMS -> cleanedStem
            cleanedFolder.isNotBlank() -> cleanedFolder
            else -> cleanedStem.ifBlank { stem }
        }
        val year = extractYear(effectiveFolder.orEmpty().takeIf { isTv && cleanedFolder.isNotBlank() } ?: stem)
            ?: extractYear(stem) ?: extractYear(effectiveFolder.orEmpty())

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

    fun cleanTitleString(raw: String): String {
        var s = raw.trim().ifEmpty { return "" }
        if (s.replace(BRACKET_GROUP_REGEX, " ").trim().length <= 2) {
            val segments = BRACKET_GROUP_REGEX.findAll(s).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toList()
            pickBestTitleFromBrackets(segments)?.takeIf { it.isNotBlank() }?.let { s = it }
        } else {
            s = BRACKET_GROUP_REGEX.replace(s.replace(LEADING_BRACKETS, "")) { m ->
                val inner = m.groupValues[1].trim()
                if (inner.isEmpty() || PURE_NOISE_BRACKET_REGEX.matches(inner) || YEAR_ONLY.matches(inner) ||
                    TECH_CUT_REGEX.containsMatchIn(inner) || RELEASE_GROUP_HINT_REGEX.containsMatchIn(inner)
                ) " " else " $inner "
            }
        }
        s = SEASON_EP_SPLIT_REGEX.replace(s, "")
        s = CJK_EP_SPLIT_REGEX.replace(s, "")
        s = EP_PREFIX_SPLIT_REGEX.replace(s, "")
        s = DASH_EP_SPLIT_REGEX.replace(s, "")
        YEAR_DELIMITED_REGEX.findAll(s).firstOrNull { m ->
            m.groupValues[1].toIntOrNull() in 1920..2035 && m.range.first > 0
        }?.let { m -> s.substring(0, m.range.first).trim().takeIf { it.length >= 2 }?.let { s = it } }
        TECH_CUT_REGEX.find(s)?.takeIf { it.range.first > 0 }?.let { m ->
            s.substring(0, m.range.first).trim().takeIf { it.length >= 2 }?.let { s = it }
        }
        TRAILING_SEASON_CLEAN_REGEX.replace(s, "").trim().takeIf { it.length >= 2 }?.let { s = it }
        s = s.replace('_', ' ')
        return buildString(s.length) {
            for (i in s.indices) {
                val isDecimalDot = s[i] == '.' && !(i > 0 && i + 1 < s.length && s[i - 1].isDigit() && s[i + 1].isDigit())
                append(if (isDecimalDot) ' ' else s[i])
            }
        }.replace(TRAILING_SEPARATOR, "").replace(LEADING_SEPARATOR, "").replace(WHITESPACE, " ").trim()
    }

    private fun pickBestTitleFromBrackets(segments: List<String>): String? {
        val filtered = segments.filterNot {
            PURE_NOISE_BRACKET_REGEX.matches(it) || YEAR_ONLY.matches(it) || TECH_CUT_REGEX.containsMatchIn(it)
        }.ifEmpty { return null }
        val candidates = when {
            filtered.size >= 2 && (
                RELEASE_GROUP_HINT_REGEX.containsMatchIn(filtered.first()) ||
                    (!CJK_CHAR_REGEX.containsMatchIn(filtered.first()) && CJK_CHAR_REGEX.containsMatchIn(filtered[1]))
                ) -> filtered.drop(1)
            filtered.size >= 2 -> listOf(filtered[1]) + filtered.drop(2) + filtered[0]
            else -> filtered
        }
        return candidates.firstOrNull { it.length >= 2 } ?: filtered.firstOrNull()
    }

    private fun extractSeasonFromText(text: String): Int? = text.takeIf { it.isNotBlank() }?.let {
        SEASON_IN_TITLE_REGEX.find(it)
            ?.groupValues
            ?.drop(1)
            ?.firstOrNull { g -> g.isNotBlank() }
            ?.let(::parseChineseOrArabicInt)
    }

    private fun parseChineseOrArabicInt(raw: String): Int? = raw.toIntOrNull() ?: when (raw.trim()) {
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

object VideoLibraryGrouper {
    fun dirKeyFor(item: FileItem): String = if (item.isRemoteSmb) {
        val relDir = item.smbRelativePath.orEmpty().substringBeforeLast('/', "")
        "r:${item.remoteProtocol?.name.orEmpty()}:${item.smbConnectionId.orEmpty()}:$relDir"
    } else "l:${File(item.path).parent.orEmpty()}"

    fun parentDirKeyOf(dirKey: String): String? = when {
        dirKey.startsWith("r:") -> {
            val parts = dirKey.split(":", limit = 4)
            if (parts.size < 4 || parts[3].isEmpty()) {
                null
            } else {
                "${parts[0]}:${parts[1]}:${parts[2]}:${parts[3].substringBeforeLast('/', "")}"
            }
        }
        dirKey.startsWith("l:") -> File(dirKey.removePrefix("l:")).parent?.let { "l:$it" }
        else -> null
    }

    fun parentFolderNameOf(item: FileItem): String? = if (item.isRemoteSmb) {
        item.smbRelativePath.orEmpty()
            .substringBeforeLast('/', "")
            .substringAfterLast('/')
            .takeIf { it.isNotBlank() }
    } else File(item.path).parentFile?.name?.takeIf { it.isNotBlank() }

    fun grandParentFolderNameOf(item: FileItem): String? = if (item.isRemoteSmb) {
        item.smbRelativePath.orEmpty()
            .substringBeforeLast('/', "")
            .substringBeforeLast('/', "")
            .substringAfterLast('/')
            .takeIf { it.isNotBlank() }
    } else File(item.path).parentFile?.parentFile?.name?.takeIf { it.isNotBlank() }

    fun group(
        videos: List<FileItem>,
        sidecars: List<FileItem> = emptyList(),
        fallbackName: String = "Videos",
    ): List<VideoLibraryGroup> {
        if (videos.isEmpty()) return emptyList()
        val nfoDirs = sidecars.filter { it.name.equals("tvshow.nfo", true) }.mapTo(mutableSetOf()) { dirKeyFor(it) }
        val byBucket = linkedMapOf<String, MutableList<FileItem>>()
        val bucketNames = mutableMapOf<String, String>()
        val seasonMerged = mutableSetOf<String>()

        for (video in videos) {
            val rawDir = dirKeyFor(video)
            val parent = parentFolderNameOf(video)
            val grand = grandParentFolderNameOf(video)
            if (VideoTitleParser.isSeasonSubfolder(parent) && !VideoTitleParser.isGenericFolderName(grand)) {
                val showDir = parentDirKeyOf(rawDir) ?: rawDir
                byBucket.getOrPut(showDir) { mutableListOf() }.add(video)
                bucketNames[showDir] = grand.orEmpty().ifBlank { fallbackName }
                seasonMerged.add(showDir)
            } else {
                byBucket.getOrPut(rawDir) { mutableListOf() }.add(video)
                bucketNames.putIfAbsent(rawDir, parent.orEmpty().ifBlank { fallbackName })
            }
        }

        return buildList {
            for ((dirKey, rawVideos) in byBucket) {
                val folderName = bucketNames[dirKey] ?: fallbackName
                val epKeys = rawVideos.associate {
                    it.path to VideoTitleParser.extractEpisodeForVideo(it.name, parentFolderNameOf(it))
                }
                if (isSeriesBucket(epKeys, folderName, rawVideos, dirKey in seasonMerged, dirKey in nfoDirs)) {
                    val sorted = rawVideos.sortedWith { a, b ->
                        val ea = epKeys[a.path]
                        val eb = epKeys[b.path]
                        when {
                            ea != null && eb != null -> ea.compareTo(eb).takeIf { it != 0 }
                                ?: FileSorter.compareFileNamesNaturally(a.name, b.name)
                            ea != null -> -1
                            eb != null -> 1
                            else -> FileSorter.compareFileNamesNaturally(a.name, b.name)
                        }
                    }
                    val first = sorted.first()
                    val seasons = sorted.mapNotNull { v ->
                        epKeys[v.path]?.season ?: VideoTitleParser.extractSeasonFromFolderName(parentFolderNameOf(v))
                    }.distinct().sorted().ifEmpty { listOf(1) }
                    val query = VideoTitleParser.parse(
                        first.name,
                        if (dirKey in seasonMerged) parentFolderNameOf(first) else folderName,
                        if (dirKey in seasonMerged) folderName else grandParentFolderNameOf(first),
                        isSeriesContext = true,
                    )
                    add(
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
                    val dedicated = rawVideos.size == 1 && !VideoTitleParser.isGenericFolderName(folderName)
                    for (video in rawVideos) {
                        val query = VideoTitleParser.parse(
                            video.name,
                            if (dedicated) folderName else null,
                            if (dedicated) grandParentFolderNameOf(video) else null,
                            false,
                        )
                        add(
                            VideoLibraryGroup(
                                key = "file:${video.path}",
                                isSeries = false,
                                displayName = query.cleanTitle.ifBlank {
                                    video.name.substringBeforeLast('.').ifBlank { video.name }
                                },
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
        }.sortedWith { a, b -> FileSorter.naturalCompare(a.displayName, b.displayName) }
    }

    private fun isSeriesBucket(
        epKeys: Map<String, EpisodeKey?>,
        folderName: String,
        videos: List<FileItem>,
        isSeasonMerged: Boolean,
        hasTvShowNfo: Boolean,
    ): Boolean {
        if (hasTvShowNfo || isSeasonMerged) return true
        if (videos.size < 2) {
            return videos.firstOrNull()?.let { VideoTitleParser.SEASON_EPISODE.containsMatchIn(it.name) } == true &&
                !VideoTitleParser.isGenericFolderName(folderName)
        }
        val epMatches = epKeys.values.count { it != null }
        val isGeneric = VideoTitleParser.isGenericFolderName(folderName)
        if (!isGeneric && epMatches * 2 >= videos.size) return true
        if (isGeneric && epMatches * 2 < videos.size) return false
        val topFreq = videos.map { VideoTitleParser.cleanTitleString(it.name.substringBeforeLast('.')).lowercase() }
            .filter { it.length >= 2 }
            .groupingBy { it }
            .eachCount()
            .values
            .maxOrNull() ?: 0
        return topFreq >= 2 && topFreq * 2 >= videos.size
    }

    private fun parentHintFor(item: FileItem): String = if (item.isRemoteSmb) {
        item.smbRelativePath.orEmpty()
            .substringBeforeLast('/', "")
            .substringBeforeLast('/', "")
            .ifBlank { item.remoteProtocol?.label.orEmpty() }
    } else File(item.path).parentFile?.name.orEmpty()
}
