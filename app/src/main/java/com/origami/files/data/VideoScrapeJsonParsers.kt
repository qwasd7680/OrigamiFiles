package com.origami.files.data


/**
 * Pure-Kotlin JSON parsers for TMDB v3, Bangumi (v0 + legacy), and TVMaze APIs.
 * Uses [SimpleJson] so every parser is directly JVM unit-testable without Android stubs.
 */
object VideoScrapeJsonParsers {

    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")

    fun tmdbImageUrl(imageBaseUrl: String, size: String, path: String?): String? {
        val clean = path?.trim().orEmpty()
        if (clean.isEmpty() || clean == "null") return null
        if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
        val normalizedPath = if (clean.startsWith('/')) clean else "/$clean"
        return "${imageBaseUrl.trimEnd('/')}/$size$normalizedPath"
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
        val out = mutableListOf<VideoScrapeCandidate>()
        for (entry in results.take(15)) {
            val obj = entry as? Map<*, *> ?: continue
            val rawType = (obj["media_type"] as? String)?.lowercase()
            if (forcedMediaType == null && rawType != null && rawType != "movie" && rawType != "tv") continue
            val mediaType = forcedMediaType ?: when (rawType) {
                "tv" -> VideoMediaType.TV
                "movie" -> VideoMediaType.MOVIE
                else -> if (obj.containsKey("first_air_date") || obj.containsKey("name")) VideoMediaType.TV else VideoMediaType.MOVIE
            }
            val id = numberToId(obj["id"]) ?: continue
            val title = str(obj["title"]) ?: str(obj["name"]) ?: continue
            val originalTitle = (str(obj["original_title"]) ?: str(obj["original_name"])).orEmpty()
                .takeIf { !it.equals(title, ignoreCase = true) }.orEmpty()
            val dateStr = str(obj["release_date"]) ?: str(obj["first_air_date"])
            val year = parseYearFromDate(dateStr)
            val rating = doubleOrNull(obj["vote_average"])?.takeIf { it > 0.0 }
            val overview = str(obj["overview"]).orEmpty()
            val poster = tmdbImageUrl(imageBaseUrl, "w500", str(obj["poster_path"]))
            val backdrop = tmdbImageUrl(imageBaseUrl, "w1280", str(obj["backdrop_path"]))

            val score = VideoMatchScorer.scoreCandidate(
                targetTitle = targetTitle,
                targetYear = targetYear,
                targetMediaType = targetMediaType,
                candidateTitle = title,
                candidateOriginalTitle = originalTitle,
                candidateYear = year,
                candidateMediaType = mediaType,
                hasPoster = poster != null,
                hasOverview = overview.isNotBlank(),
                rating = rating,
                preferProviderBonus = 4,
            )
            out.add(
                VideoScrapeCandidate(
                    provider = VideoMetadataProvider.TMDB,
                    providerId = id,
                    mediaType = mediaType,
                    title = title,
                    originalTitle = originalTitle,
                    year = year,
                    rating = rating,
                    overview = overview,
                    posterRef = poster,
                    backdropRef = backdrop,
                    score = score,
                ),
            )
        }
        return out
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
        val originalTitle = (str(obj["original_title"]) ?: str(obj["original_name"])).orEmpty()
            .takeIf { !it.equals(title, ignoreCase = true) }.orEmpty()
        val year = parseYearFromDate(str(obj["release_date"]) ?: str(obj["first_air_date"]))
        val rating = doubleOrNull(obj["vote_average"])?.takeIf { it > 0.0 }
        val voteCount = intOrNull(obj["vote_count"])?.takeIf { it > 0 }
        val genres = (obj["genres"] as? List<*>)
            ?.mapNotNull { (it as? Map<*, *>)?.get("name") as? String }
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.take(6)
            .orEmpty()
        val overview = str(obj["overview"]).orEmpty()
        val poster = tmdbImageUrl(imageBaseUrl, "w500", str(obj["poster_path"]))
        val backdrop = tmdbImageUrl(imageBaseUrl, "w1280", str(obj["backdrop_path"]))
        val runtime = intOrNull(obj["runtime"])?.takeIf { it > 0 }
            ?: (obj["episode_run_time"] as? List<*>)?.firstNotNullOfOrNull { intOrNull(it)?.takeIf { r -> r > 0 } }
        val seasonCount = intOrNull(obj["number_of_seasons"])?.takeIf { it > 0 }
        val cast = ((obj["credits"] as? Map<*, *>)?.get("cast") as? List<*>)
            ?.mapNotNull { (it as? Map<*, *>)?.get("name") as? String }
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.take(10)
            .orEmpty()

        return ScrapedVideoMetadata(
            targetKey = targetKey,
            provider = VideoMetadataProvider.TMDB,
            providerId = id,
            mediaType = mediaType,
            title = title,
            originalTitle = originalTitle,
            year = year,
            rating = rating,
            voteCount = voteCount,
            genres = genres,
            overview = overview,
            posterRef = poster,
            backdropRef = backdrop,
            runtimeMinutes = runtime,
            cast = cast,
            seasonCount = seasonCount,
            episodes = emptyMap(),
            updatedAtMs = nowMs,
            isManualMatch = isManualMatch,
        )
    }

    fun parseTmdbSeasonEpisodes(
        json: String,
        imageBaseUrl: String,
    ): List<ScrapedEpisodeInfo> {
        val obj = runCatching { SimpleJson.parse(json) as? Map<*, *> }.getOrNull() ?: return emptyList()
        val defaultSeason = intOrNull(obj["season_number"]) ?: 1
        val eps = obj["episodes"] as? List<*> ?: return emptyList()
        val out = mutableListOf<ScrapedEpisodeInfo>()
        for (entry in eps) {
            val e = entry as? Map<*, *> ?: continue
            val epNum = intOrNull(e["episode_number"]) ?: continue
            val seasonNum = intOrNull(e["season_number"]) ?: defaultSeason
            val title = str(e["name"]).orEmpty()
            val overview = str(e["overview"]).orEmpty()
            val still = tmdbImageUrl(imageBaseUrl, "w500", str(e["still_path"]))
            val airDate = str(e["air_date"])
            val runtime = intOrNull(e["runtime"])?.takeIf { it > 0 }
            val rating = doubleOrNull(e["vote_average"])?.takeIf { it > 0.0 }
            out.add(
                ScrapedEpisodeInfo(
                    season = seasonNum,
                    episode = epNum,
                    title = title,
                    overview = overview,
                    stillRef = still,
                    airDate = airDate,
                    runtimeMinutes = runtime,
                    rating = rating,
                ),
            )
        }
        return out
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
        return parseBangumiSubjectList(data, targetTitle, targetYear, targetMediaType, isAnimeHint)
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
        return parseBangumiSubjectList(list, targetTitle, targetYear, targetMediaType, isAnimeHint)
    }

    private fun parseBangumiSubjectList(
        list: List<*>,
        targetTitle: String,
        targetYear: Int?,
        targetMediaType: VideoMediaType?,
        isAnimeHint: Boolean,
    ): List<VideoScrapeCandidate> {
        val out = mutableListOf<VideoScrapeCandidate>()
        for (entry in list.take(12)) {
            val obj = entry as? Map<*, *> ?: continue
            val id = numberToId(obj["id"]) ?: continue
            val nameOrig = str(obj["name"]).orEmpty()
            val nameCn = str(obj["name_cn"]).orEmpty()
            val title = nameCn.ifBlank { nameOrig }
            if (title.isBlank()) continue
            val originalTitle = nameOrig.takeIf { !it.equals(title, ignoreCase = true) }.orEmpty()
            val dateStr = str(obj["date"]) ?: str(obj["air_date"])
            val year = parseYearFromDate(dateStr)
            val ratingMap = obj["rating"] as? Map<*, *>
            val rating = doubleOrNull(ratingMap?.get("score"))?.takeIf { it > 0.0 }
                ?: doubleOrNull(obj["score"])?.takeIf { it > 0.0 }
            val overview = str(obj["summary"]).orEmpty()
            val images = obj["images"] as? Map<*, *>
            val poster = str(images?.get("large"))
                ?: str(images?.get("common"))
                ?: str(images?.get("medium"))
                ?: str(obj["image"])
            val platform = str(obj["platform"]).orEmpty().lowercase()
            val epsCount = intOrNull(obj["eps"]) ?: intOrNull(obj["eps_count"]) ?: 0
            val mediaType = if (platform.contains("剧场") || platform.contains("movie") || epsCount == 1) {
                VideoMediaType.MOVIE
            } else {
                VideoMediaType.TV
            }
            val score = VideoMatchScorer.scoreCandidate(
                targetTitle = targetTitle,
                targetYear = targetYear,
                targetMediaType = targetMediaType,
                candidateTitle = title,
                candidateOriginalTitle = originalTitle,
                candidateYear = year,
                candidateMediaType = mediaType,
                hasPoster = poster != null,
                hasOverview = overview.isNotBlank(),
                rating = rating,
                preferProviderBonus = if (isAnimeHint) 6 else 0,
            )
            out.add(
                VideoScrapeCandidate(
                    provider = VideoMetadataProvider.BANGUMI,
                    providerId = id,
                    mediaType = mediaType,
                    title = title,
                    originalTitle = originalTitle,
                    year = year,
                    rating = rating,
                    overview = overview,
                    posterRef = poster,
                    backdropRef = poster,
                    score = score,
                ),
            )
        }
        return out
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
        val nameOrig = str(obj["name"]).orEmpty()
        val nameCn = str(obj["name_cn"]).orEmpty()
        val title = nameCn.ifBlank { nameOrig }
        if (title.isBlank()) return null
        val originalTitle = nameOrig.takeIf { !it.equals(title, ignoreCase = true) }.orEmpty()
        val year = parseYearFromDate(str(obj["date"]))
        val ratingMap = obj["rating"] as? Map<*, *>
        val rating = doubleOrNull(ratingMap?.get("score"))?.takeIf { it > 0.0 }
        val voteCount = intOrNull(ratingMap?.get("total"))?.takeIf { it > 0 }
        val overview = str(obj["summary"]).orEmpty()
        val images = obj["images"] as? Map<*, *>
        val poster = str(images?.get("large")) ?: str(images?.get("common")) ?: str(images?.get("medium"))
        val genres = (obj["tags"] as? List<*>)
            ?.mapNotNull { (it as? Map<*, *>)?.get("name") as? String }
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && !it.matches(Regex("""^\d{4}年?.*""")) }
            ?.distinct()
            ?.take(6)
            .orEmpty()
        val platform = str(obj["platform"]).orEmpty().lowercase()
        val epsCount = intOrNull(obj["eps"]) ?: 0
        val mediaType = when {
            platform.contains("剧场") || platform.contains("movie") -> VideoMediaType.MOVIE
            epsCount > 1 -> VideoMediaType.TV
            else -> fallbackMediaType
        }

        return ScrapedVideoMetadata(
            targetKey = targetKey,
            provider = VideoMetadataProvider.BANGUMI,
            providerId = id,
            mediaType = mediaType,
            title = title,
            originalTitle = originalTitle,
            year = year,
            rating = rating,
            voteCount = voteCount,
            genres = genres,
            overview = overview,
            posterRef = poster,
            backdropRef = poster,
            runtimeMinutes = null,
            cast = emptyList(),
            seasonCount = if (mediaType == VideoMediaType.TV) 1 else null,
            episodes = emptyMap(),
            updatedAtMs = nowMs,
            isManualMatch = isManualMatch,
        )
    }

    fun parseBangumiEpisodes(json: String): List<ScrapedEpisodeInfo> {
        val root = runCatching { SimpleJson.parse(json) as? Map<*, *> }.getOrNull() ?: return emptyList()
        val data = root["data"] as? List<*> ?: return emptyList()
        val out = mutableListOf<ScrapedEpisodeInfo>()
        for (entry in data) {
            val e = entry as? Map<*, *> ?: continue
            val epType = intOrNull(e["type"]) ?: 0
            val season = if (epType == 0) 1 else 0
            val epNum = intOrNull(e["ep"])?.takeIf { it > 0 } ?: intOrNull(e["sort"]) ?: continue
            if (epNum <= 0) continue
            val title = str(e["name_cn"]) ?: str(e["name"]) ?: ""
            val overview = str(e["desc"]).orEmpty()
            val airDate = str(e["airdate"])
            val durationMin = intOrNull(e["duration_seconds"])?.takeIf { it > 0 }?.let { (it + 30) / 60 }
            out.add(
                ScrapedEpisodeInfo(
                    season = season,
                    episode = epNum,
                    title = title,
                    overview = overview,
                    stillRef = null,
                    airDate = airDate,
                    runtimeMinutes = durationMin,
                    rating = null,
                ),
            )
        }
        return out
    }

    fun parseTvMazeSearch(
        json: String,
        targetTitle: String,
        targetYear: Int?,
        targetMediaType: VideoMediaType?,
    ): List<VideoScrapeCandidate> {
        val arr = SimpleJson.parse(json) as? List<*> ?: error("Unexpected search response")
        val out = mutableListOf<VideoScrapeCandidate>()
        for (entry in arr.take(10)) {
            val wrap = entry as? Map<*, *> ?: continue
            val show = wrap["show"] as? Map<*, *> ?: continue
            val id = numberToId(show["id"]) ?: continue
            val title = str(show["name"]) ?: continue
            val year = parseYearFromDate(str(show["premiered"]))
            val rating = doubleOrNull((show["rating"] as? Map<*, *>)?.get("average"))?.takeIf { it > 0.0 }
            val overview = stripHtml(str(show["summary"]).orEmpty())
            val images = show["image"] as? Map<*, *>
            val poster = str(images?.get("original")) ?: str(images?.get("medium"))
            val score = VideoMatchScorer.scoreCandidate(
                targetTitle = targetTitle,
                targetYear = targetYear,
                targetMediaType = targetMediaType,
                candidateTitle = title,
                candidateYear = year,
                candidateMediaType = VideoMediaType.TV,
                hasPoster = poster != null,
                hasOverview = overview.isNotBlank(),
                rating = rating,
                preferProviderBonus = -2,
            )
            out.add(
                VideoScrapeCandidate(
                    provider = VideoMetadataProvider.TVMAZE,
                    providerId = id,
                    mediaType = VideoMediaType.TV,
                    title = title,
                    year = year,
                    rating = rating,
                    overview = overview,
                    posterRef = poster,
                    backdropRef = poster,
                    score = score,
                ),
            )
        }
        return out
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
        val year = parseYearFromDate(str(show["premiered"]))
        val rating = doubleOrNull((show["rating"] as? Map<*, *>)?.get("average"))?.takeIf { it > 0.0 }
        val genres = (show["genres"] as? List<*>)
            ?.mapNotNull { it as? String }
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.take(6)
            .orEmpty()
        val overview = stripHtml(str(show["summary"]).orEmpty())
        val images = show["image"] as? Map<*, *>
        val poster = str(images?.get("original")) ?: str(images?.get("medium"))
        val runtime = intOrNull(show["averageRuntime"]) ?: intOrNull(show["runtime"])

        return ScrapedVideoMetadata(
            targetKey = targetKey,
            provider = VideoMetadataProvider.TVMAZE,
            providerId = id,
            mediaType = VideoMediaType.TV,
            title = title,
            year = year,
            rating = rating,
            genres = genres,
            overview = overview,
            posterRef = poster,
            backdropRef = poster,
            runtimeMinutes = runtime?.takeIf { it > 0 },
            seasonCount = null,
            episodes = emptyMap(),
            updatedAtMs = nowMs,
            isManualMatch = isManualMatch,
        )
    }

    fun parseTvMazeEpisodes(json: String): List<ScrapedEpisodeInfo> {
        val arr = runCatching { SimpleJson.parse(json) as? List<*> }.getOrNull() ?: return emptyList()
        val out = mutableListOf<ScrapedEpisodeInfo>()
        for (entry in arr) {
            val e = entry as? Map<*, *> ?: continue
            val season = intOrNull(e["season"]) ?: continue
            val epNum = intOrNull(e["number"]) ?: continue
            val title = str(e["name"]).orEmpty()
            val overview = stripHtml(str(e["summary"]).orEmpty())
            val images = e["image"] as? Map<*, *>
            val still = str(images?.get("original")) ?: str(images?.get("medium"))
            val airDate = str(e["airdate"])
            val runtime = intOrNull(e["runtime"])?.takeIf { it > 0 }
            val rating = doubleOrNull((e["rating"] as? Map<*, *>)?.get("average"))?.takeIf { it > 0.0 }
            out.add(
                ScrapedEpisodeInfo(
                    season = season,
                    episode = epNum,
                    title = title,
                    overview = overview,
                    stillRef = still,
                    airDate = airDate,
                    runtimeMinutes = runtime,
                    rating = rating,
                ),
            )
        }
        return out
    }

    internal fun stripHtml(raw: String): String =
        raw.replace(HTML_TAG_REGEX, "")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun str(value: Any?): String? =
        (value as? String)?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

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
