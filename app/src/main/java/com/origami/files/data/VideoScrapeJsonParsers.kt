package com.origami.files.data

object VideoScrapeJsonParsers {
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val YEAR_TAG_REGEX = Regex("""^\d{4}年?.*""")

    fun tmdbImageUrl(imageBaseUrl: String, size: String, path: String?): String? {
        val clean = path?.trim().orEmpty()
        if (clean.isEmpty() || clean == "null") return null
        if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
        return "${imageBaseUrl.trimEnd('/')}/$size${if (clean.startsWith('/')) clean else "/$clean"}"
    }

    fun parseTmdbSearch(
        json: String,
        forcedMediaType: VideoMediaType?,
        imageBaseUrl: String,
        targetTitle: String,
        targetYear: Int?,
        targetMediaType: VideoMediaType?,
    ): List<VideoScrapeCandidate> {
        val root = SimpleJson.parse(json) as? Map<*, *> ?: error("Unexpected search response")
        val results = root["results"] as? List<*> ?: error("Missing search results")
        return results.take(15).mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            val rawType = (obj["media_type"] as? String)?.lowercase()
            if (forcedMediaType == null && rawType != null && rawType != "movie" && rawType != "tv") {
                return@mapNotNull null
            }
            val mediaType = forcedMediaType ?: when (rawType) {
                "tv" -> VideoMediaType.TV
                "movie" -> VideoMediaType.MOVIE
                else -> if (obj.containsKey("first_air_date") || obj.containsKey("name")) {
                    VideoMediaType.TV
                } else {
                    VideoMediaType.MOVIE
                }
            }
            val id = numberToId(obj["id"]) ?: return@mapNotNull null
            val title = str(obj["title"]) ?: str(obj["name"]) ?: return@mapNotNull null
            val orig = (str(obj["original_title"]) ?: str(obj["original_name"]))
                .orEmpty()
                .takeIf { !it.equals(title, true) }
                .orEmpty()
            val year = parseYearFromDate(str(obj["release_date"]) ?: str(obj["first_air_date"]))
            val rating = doubleOrNull(obj["vote_average"])?.takeIf { it > 0.0 }
            val overview = str(obj["overview"]).orEmpty()
            val poster = tmdbImageUrl(imageBaseUrl, "w500", str(obj["poster_path"]))
            val backdrop = tmdbImageUrl(imageBaseUrl, "w1280", str(obj["backdrop_path"]))
            VideoScrapeCandidate(
                provider = VideoMetadataProvider.TMDB,
                providerId = id,
                mediaType = mediaType,
                title = title,
                originalTitle = orig,
                year = year,
                rating = rating,
                overview = overview,
                posterRef = poster,
                backdropRef = backdrop,
                score = VideoMatchScorer.scoreCandidate(
                    targetTitle = targetTitle,
                    targetYear = targetYear,
                    targetMediaType = targetMediaType,
                    candidateTitle = title,
                    candidateOriginalTitle = orig,
                    candidateYear = year,
                    candidateMediaType = mediaType,
                    hasPoster = poster != null,
                    hasOverview = overview.isNotBlank(),
                    rating = rating,
                    preferProviderBonus = 4,
                ),
            )
        }
    }

    fun parseTmdbDetail(
        json: String,
        targetKey: String,
        mediaType: VideoMediaType,
        imageBaseUrl: String,
        isManualMatch: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): ScrapedVideoMetadata? {
        val obj = runCatching { SimpleJson.parse(json) as? Map<*, *> }.getOrNull() ?: return null
        val id = numberToId(obj["id"]) ?: return null
        val title = str(obj["title"]) ?: str(obj["name"]) ?: return null
        val orig = (str(obj["original_title"]) ?: str(obj["original_name"]))
            .orEmpty()
            .takeIf { !it.equals(title, true) }
            .orEmpty()
        val runtime = intOrNull(obj["runtime"])?.takeIf { it > 0 }
            ?: (obj["episode_run_time"] as? List<*>)?.firstNotNullOfOrNull { intOrNull(it)?.takeIf { r -> r > 0 } }
        val cast = ((obj["credits"] as? Map<*, *>)?.get("cast") as? List<*>)
            ?.mapNotNull { str((it as? Map<*, *>)?.get("name")) }
            ?.distinct()
            ?.take(10)
            .orEmpty()
        return ScrapedVideoMetadata(
            targetKey = targetKey,
            provider = VideoMetadataProvider.TMDB,
            providerId = id,
            mediaType = mediaType,
            title = title,
            originalTitle = orig,
            year = parseYearFromDate(str(obj["release_date"]) ?: str(obj["first_air_date"])),
            rating = doubleOrNull(obj["vote_average"])?.takeIf { it > 0.0 },
            voteCount = intOrNull(obj["vote_count"])?.takeIf { it > 0 },
            genres = (obj["genres"] as? List<*>)
                ?.mapNotNull { str((it as? Map<*, *>)?.get("name")) }
                ?.distinct()
                ?.take(6)
                .orEmpty(),
            overview = str(obj["overview"]).orEmpty(),
            posterRef = tmdbImageUrl(imageBaseUrl, "w500", str(obj["poster_path"])),
            backdropRef = tmdbImageUrl(imageBaseUrl, "w1280", str(obj["backdrop_path"])),
            runtimeMinutes = runtime,
            cast = cast,
            seasonCount = intOrNull(obj["number_of_seasons"])?.takeIf { it > 0 },
            updatedAtMs = nowMs,
            isManualMatch = isManualMatch,
        )
    }

    fun parseTmdbSeasonEpisodes(json: String, imageBaseUrl: String): List<ScrapedEpisodeInfo> {
        val obj = runCatching { SimpleJson.parse(json) as? Map<*, *> }.getOrNull() ?: return emptyList()
        val defaultSeason = intOrNull(obj["season_number"]) ?: 1
        return (obj["episodes"] as? List<*>)?.mapNotNull { entry ->
            val e = entry as? Map<*, *> ?: return@mapNotNull null
            val ep = intOrNull(e["episode_number"]) ?: return@mapNotNull null
            ScrapedEpisodeInfo(
                season = intOrNull(e["season_number"]) ?: defaultSeason,
                episode = ep,
                title = str(e["name"]).orEmpty(),
                overview = str(e["overview"]).orEmpty(),
                stillRef = tmdbImageUrl(imageBaseUrl, "w500", str(e["still_path"])),
                airDate = str(e["air_date"]),
                runtimeMinutes = intOrNull(e["runtime"])?.takeIf { it > 0 },
                rating = doubleOrNull(e["vote_average"])?.takeIf { it > 0.0 },
            )
        }.orEmpty()
    }

    fun parseBangumiSearchV0(
        json: String,
        targetTitle: String,
        targetYear: Int?,
        targetMediaType: VideoMediaType?,
        isAnimeHint: Boolean = false,
    ): List<VideoScrapeCandidate> {
        val root = SimpleJson.parse(json) as? Map<*, *> ?: error("Unexpected search response")
        val data = root["data"] as? List<*> ?: error("Missing search results")
        return parseBangumiList(data, targetTitle, targetYear, targetMediaType, isAnimeHint)
    }

    fun parseBangumiSearchLegacy(
        json: String,
        targetTitle: String,
        targetYear: Int?,
        targetMediaType: VideoMediaType?,
        isAnimeHint: Boolean = false,
    ): List<VideoScrapeCandidate> {
        val root = SimpleJson.parse(json) as? Map<*, *> ?: error("Unexpected search response")
        if (intOrNull(root["results"]) == 0 && root["list"] == null) return emptyList()
        val list = root["list"] as? List<*> ?: error("Missing search results")
        return parseBangumiList(list, targetTitle, targetYear, targetMediaType, isAnimeHint)
    }

    private fun parseBangumiList(
        list: List<*>,
        tTitle: String,
        tYear: Int?,
        tType: VideoMediaType?,
        isAnimeHint: Boolean,
    ) = list.take(12).mapNotNull { entry ->
        val obj = entry as? Map<*, *> ?: return@mapNotNull null
        val id = numberToId(obj["id"]) ?: return@mapNotNull null
        val origName = str(obj["name"]).orEmpty()
        val title = str(obj["name_cn"]).orEmpty().ifBlank { origName }.ifBlank { return@mapNotNull null }
        val orig = origName.takeIf { !it.equals(title, true) }.orEmpty()
        val year = parseYearFromDate(str(obj["date"]) ?: str(obj["air_date"]))
        val rating = doubleOrNull((obj["rating"] as? Map<*, *>)?.get("score"))?.takeIf { it > 0.0 }
            ?: doubleOrNull(obj["score"])?.takeIf { it > 0.0 }
        val overview = str(obj["summary"]).orEmpty()
        val poster = imageFromMap(obj["images"], "large", "common", "medium") ?: str(obj["image"])
        val platform = str(obj["platform"]).orEmpty().lowercase()
        val eps = intOrNull(obj["eps"]) ?: intOrNull(obj["eps_count"]) ?: 0
        val mediaType = if (platform.contains("剧场") || platform.contains("movie") || eps == 1) {
            VideoMediaType.MOVIE
        } else {
            VideoMediaType.TV
        }
        VideoScrapeCandidate(
            provider = VideoMetadataProvider.BANGUMI,
            providerId = id,
            mediaType = mediaType,
            title = title,
            originalTitle = orig,
            year = year,
            rating = rating,
            overview = overview,
            posterRef = poster,
            backdropRef = poster,
            score = VideoMatchScorer.scoreCandidate(
                targetTitle = tTitle,
                targetYear = tYear,
                targetMediaType = tType,
                candidateTitle = title,
                candidateOriginalTitle = orig,
                candidateYear = year,
                candidateMediaType = mediaType,
                hasPoster = poster != null,
                hasOverview = overview.isNotBlank(),
                rating = rating,
                preferProviderBonus = if (isAnimeHint) 6 else 0,
            ),
        )
    }

    fun parseBangumiSubjectDetail(
        json: String,
        targetKey: String,
        fallbackMediaType: VideoMediaType,
        isManualMatch: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): ScrapedVideoMetadata? {
        val obj = runCatching { SimpleJson.parse(json) as? Map<*, *> }.getOrNull() ?: return null
        val id = numberToId(obj["id"]) ?: return null
        val origName = str(obj["name"]).orEmpty()
        val title = str(obj["name_cn"]).orEmpty().ifBlank { origName }.ifBlank { return null }
        val ratingMap = obj["rating"] as? Map<*, *>
        val poster = imageFromMap(obj["images"], "large", "common", "medium")
        val platform = str(obj["platform"]).orEmpty().lowercase()
        val epsCount = intOrNull(obj["eps"]) ?: 0
        val mediaType = when {
            platform.contains("剧场") || platform.contains("movie") -> VideoMediaType.MOVIE
            epsCount > 1 -> VideoMediaType.TV
            else -> fallbackMediaType
        }
        val genres = (obj["tags"] as? List<*>)
            ?.mapNotNull { str((it as? Map<*, *>)?.get("name")) }
            ?.filter { !YEAR_TAG_REGEX.matches(it) }
            ?.distinct()
            ?.take(6)
            .orEmpty()
        return ScrapedVideoMetadata(
            targetKey = targetKey,
            provider = VideoMetadataProvider.BANGUMI,
            providerId = id,
            mediaType = mediaType,
            title = title,
            originalTitle = origName.takeIf { !it.equals(title, true) }.orEmpty(),
            year = parseYearFromDate(str(obj["date"])),
            rating = doubleOrNull(ratingMap?.get("score"))?.takeIf { it > 0.0 },
            voteCount = intOrNull(ratingMap?.get("total"))?.takeIf { it > 0 },
            genres = genres,
            overview = str(obj["summary"]).orEmpty(),
            posterRef = poster,
            backdropRef = poster,
            seasonCount = if (mediaType == VideoMediaType.TV) 1 else null,
            updatedAtMs = nowMs,
            isManualMatch = isManualMatch,
        )
    }

    fun parseBangumiEpisodes(json: String): List<ScrapedEpisodeInfo> {
        val data = (runCatching { SimpleJson.parse(json) as? Map<*, *> }.getOrNull()?.get("data") as? List<*>)
            ?: return emptyList()
        return data.mapNotNull { entry ->
            val e = entry as? Map<*, *> ?: return@mapNotNull null
            val ep = (intOrNull(e["ep"])?.takeIf { it > 0 } ?: intOrNull(e["sort"]))?.takeIf { it > 0 }
                ?: return@mapNotNull null
            ScrapedEpisodeInfo(
                season = if ((intOrNull(e["type"]) ?: 0) == 0) 1 else 0,
                episode = ep,
                title = str(e["name_cn"]) ?: str(e["name"]).orEmpty(),
                overview = str(e["desc"]).orEmpty(),
                stillRef = null,
                airDate = str(e["airdate"]),
                runtimeMinutes = intOrNull(e["duration_seconds"])?.takeIf { it > 0 }?.let { (it + 30) / 60 },
                rating = null,
            )
        }
    }

    fun parseTvMazeSearch(
        json: String,
        targetTitle: String,
        targetYear: Int?,
        targetMediaType: VideoMediaType?,
    ): List<VideoScrapeCandidate> {
        val arr = SimpleJson.parse(json) as? List<*> ?: error("Unexpected search response")
        return arr.take(10).mapNotNull { entry ->
            val show = (entry as? Map<*, *>)?.get("show") as? Map<*, *> ?: return@mapNotNull null
            val id = numberToId(show["id"]) ?: return@mapNotNull null
            val title = str(show["name"]) ?: return@mapNotNull null
            val year = parseYearFromDate(str(show["premiered"]))
            val rating = doubleOrNull((show["rating"] as? Map<*, *>)?.get("average"))?.takeIf { it > 0.0 }
            val overview = stripHtml(str(show["summary"]).orEmpty())
            val poster = imageFromMap(show["image"], "original", "medium")
            VideoScrapeCandidate(
                provider = VideoMetadataProvider.TVMAZE,
                providerId = id,
                mediaType = VideoMediaType.TV,
                title = title,
                originalTitle = "",
                year = year,
                rating = rating,
                overview = overview,
                posterRef = poster,
                backdropRef = poster,
                score = VideoMatchScorer.scoreCandidate(
                    targetTitle = targetTitle,
                    targetYear = targetYear,
                    targetMediaType = targetMediaType,
                    candidateTitle = title,
                    candidateOriginalTitle = "",
                    candidateYear = year,
                    candidateMediaType = VideoMediaType.TV,
                    hasPoster = poster != null,
                    hasOverview = overview.isNotBlank(),
                    rating = rating,
                    preferProviderBonus = -2,
                ),
            )
        }
    }

    fun parseTvMazeShowDetail(
        json: String,
        targetKey: String,
        isManualMatch: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): ScrapedVideoMetadata? {
        val show = runCatching { SimpleJson.parse(json) as? Map<*, *> }.getOrNull() ?: return null
        val id = numberToId(show["id"]) ?: return null
        val title = str(show["name"]) ?: return null
        val poster = imageFromMap(show["image"], "original", "medium")
        return ScrapedVideoMetadata(
            targetKey = targetKey,
            provider = VideoMetadataProvider.TVMAZE,
            providerId = id,
            mediaType = VideoMediaType.TV,
            title = title,
            year = parseYearFromDate(str(show["premiered"])),
            rating = doubleOrNull((show["rating"] as? Map<*, *>)?.get("average"))?.takeIf { it > 0.0 },
            genres = (show["genres"] as? List<*>)?.mapNotNull(::str)?.take(6).orEmpty(),
            overview = stripHtml(str(show["summary"]).orEmpty()),
            posterRef = poster,
            backdropRef = poster,
            runtimeMinutes = (intOrNull(show["averageRuntime"]) ?: intOrNull(show["runtime"]))?.takeIf { it > 0 },
            updatedAtMs = nowMs,
            isManualMatch = isManualMatch,
        )
    }

    fun parseTvMazeEpisodes(json: String): List<ScrapedEpisodeInfo> =
        (runCatching { SimpleJson.parse(json) as? List<*> }.getOrNull())?.mapNotNull { entry ->
            val e = entry as? Map<*, *> ?: return@mapNotNull null
            ScrapedEpisodeInfo(
                season = intOrNull(e["season"]) ?: return@mapNotNull null,
                episode = intOrNull(e["number"]) ?: return@mapNotNull null,
                title = str(e["name"]).orEmpty(),
                overview = stripHtml(str(e["summary"]).orEmpty()),
                stillRef = imageFromMap(e["image"], "original", "medium"),
                airDate = str(e["airdate"]),
                runtimeMinutes = intOrNull(e["runtime"])?.takeIf { it > 0 },
                rating = doubleOrNull((e["rating"] as? Map<*, *>)?.get("average"))?.takeIf { it > 0.0 },
            )
        }.orEmpty()

    internal fun stripHtml(raw: String): String = raw
        .replace(HTML_TAG_REGEX, "")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace(WHITESPACE_REGEX, " ")
        .trim()

    private fun imageFromMap(raw: Any?, vararg keys: String): String? =
        (raw as? Map<*, *>)?.let { m -> keys.firstNotNullOfOrNull { str(m[it]) } }

    private fun str(value: Any?): String? =
        (value as? String)?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }

    private fun intOrNull(value: Any?): Int? = when (value) {
        is Number -> value.toInt()
        is String -> value.trim().toIntOrNull()
        else -> null
    }

    private fun doubleOrNull(value: Any?): Double? = when (value) {
        is Number -> value.toDouble()
        is String -> value.trim().toDoubleOrNull()
        else -> null
    }

    private fun numberToId(value: Any?): String? = when (value) {
        is Number -> value.toLong().takeIf { it > 0L }?.toString()
        is String -> value.trim().takeIf { it.isNotEmpty() }
        else -> null
    }

    private fun parseYearFromDate(date: String?): Int? =
        date?.trim()?.take(4)?.toIntOrNull()?.takeIf { it in 1900..2099 }
}
