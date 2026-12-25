package com.origami.files.data

import com.origami.files.BuildConfig
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

internal data class VideoSearchResult(
    val candidates: List<VideoScrapeCandidate>,
    val complete: Boolean,
)

internal class VideoMetadataProviders(
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {
    companion object {
        private val USER_AGENT = "OrigamiFiles/${BuildConfig.VERSION_NAME} (https://github.com/qwasd7680/OrigamiFiles)"
        private const val MAX_SEASONS_PER_FETCH = 5

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun testTmdbConnection(config: VideoScrapeConfig): Result<Unit> = withContext(Dispatchers.IO) {
        if (!config.hasTmdbKey) {
            return@withContext Result.failure(IllegalArgumentException("TMDB API Key is empty"))
        }
        runCatching {
            val url = buildTmdbUrl(config, "/configuration", emptyMap())
            val req = buildTmdbRequest(config, url)
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    Unit
                } else {
                    val code = resp.code
                    val msg = when (code) {
                        401 -> "HTTP 401: Invalid TMDB API Key or Read Access Token"
                        404 -> "HTTP 404: Check TMDB API base URL"
                        else -> "HTTP $code"
                    }
                    throw IllegalStateException(msg)
                }
            }
        }
    }

    suspend fun searchCandidates(
        query: String,
        year: Int? = null,
        mediaTypeFilter: VideoMediaType? = null,
        isAnimeHint: Boolean = false,
        config: VideoScrapeConfig,
    ): List<VideoScrapeCandidate> = withContext(Dispatchers.IO) {
        search(
            query = query,
            year = year,
            mediaTypeFilter = mediaTypeFilter,
            preferredType = mediaTypeFilter,
            isAnimeHint = isAnimeHint,
            config = config,
        ).candidates
    }

    suspend fun search(
        query: String,
        year: Int?,
        mediaTypeFilter: VideoMediaType?,
        preferredType: VideoMediaType?,
        isAnimeHint: Boolean,
        config: VideoScrapeConfig,
    ): VideoSearchResult = coroutineScope {
        val clean = query.trim()
        if (clean.isEmpty()) return@coroutineScope VideoSearchResult(emptyList(), true)

        val searches = mutableListOf<suspend () -> List<VideoScrapeCandidate>>()
        if (config.hasTmdbKey) {
            searches += { searchTmdb(clean, year, mediaTypeFilter, preferredType, config) }
        }
        if (config.bangumiEnabled) {
            searches += { searchBangumi(clean, year, mediaTypeFilter, preferredType, isAnimeHint) }
        }
        if (config.tvmazeEnabled && mediaTypeFilter != VideoMediaType.MOVIE) {
            searches += { searchTvMaze(clean, year, preferredType) }
        }
        val results = searches.map { request ->
            async {
                try {
                    request()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    null
                }
            }
        }.awaitAll()
        val ranked = results.filterNotNull().flatten()
            .filter { mediaTypeFilter == null || it.mediaType == mediaTypeFilter }
            .distinctBy { it.uniqueId }
            .sortedByDescending { it.score }
            .take(24)
        VideoSearchResult(ranked, complete = results.none { it == null })
    }

    suspend fun fetchFullDetails(
        targetKey: String,
        candidate: VideoScrapeCandidate,
        neededSeasons: List<Int>,
        config: VideoScrapeConfig,
        isManualMatch: Boolean,
    ): ScrapedVideoMetadata? = withContext(Dispatchers.IO) {
        when (candidate.provider) {
            VideoMetadataProvider.TMDB -> fetchTmdbDetails(targetKey, candidate, neededSeasons, config, isManualMatch)
            VideoMetadataProvider.BANGUMI -> fetchBangumiDetails(targetKey, candidate, isManualMatch)
            VideoMetadataProvider.TVMAZE -> fetchTvMazeDetails(targetKey, candidate, isManualMatch)
            VideoMetadataProvider.LOCAL_NFO -> ScrapedVideoMetadata(
                targetKey = targetKey,
                provider = VideoMetadataProvider.LOCAL_NFO,
                providerId = candidate.providerId,
                mediaType = candidate.mediaType,
                title = candidate.title,
                originalTitle = candidate.originalTitle,
                year = candidate.year,
                rating = candidate.rating,
                overview = candidate.overview,
                posterRef = candidate.posterRef,
                backdropRef = candidate.backdropRef,
                updatedAtMs = System.currentTimeMillis(),
                isManualMatch = isManualMatch,
            )
        }
    }

    // ─── TMDB v3 Provider ───

    private suspend fun searchTmdb(
        query: String,
        year: Int?,
        mediaTypeFilter: VideoMediaType?,
        preferredType: VideoMediaType?,
        config: VideoScrapeConfig,
    ): List<VideoScrapeCandidate> {
        val lang = config.resolvedLanguageCode()
        val path = when (mediaTypeFilter) {
            VideoMediaType.MOVIE -> "/search/movie"
            VideoMediaType.TV -> "/search/tv"
            null -> "/search/multi"
        }
        val params = linkedMapOf(
            "query" to query,
            "language" to lang,
            "include_adult" to "false",
        )
        if (year != null && mediaTypeFilter == VideoMediaType.MOVIE) {
            params["year"] = year.toString()
        } else if (year != null && mediaTypeFilter == VideoMediaType.TV) {
            params["first_air_date_year"] = year.toString()
        }

        val firstHits = requestBody(buildTmdbRequest(config, buildTmdbUrl(config, path, params)))
            .let { body ->
                VideoScrapeJsonParsers.parseTmdbSearch(
                    json = body,
                    forcedMediaType = mediaTypeFilter,
                    imageBaseUrl = config.effectiveImageBaseUrl,
                    targetTitle = query,
                    targetYear = year,
                    targetMediaType = preferredType,
                )
            }

        // Retry without year constraint if strict year filter returned nothing
        if (firstHits.isEmpty() && year != null && mediaTypeFilter != null) {
            params.remove("year")
            params.remove("first_air_date_year")
            return requestBody(buildTmdbRequest(config, buildTmdbUrl(config, path, params)))
                .let { body ->
                    VideoScrapeJsonParsers.parseTmdbSearch(
                        json = body,
                        forcedMediaType = mediaTypeFilter,
                        imageBaseUrl = config.effectiveImageBaseUrl,
                        targetTitle = query,
                        targetYear = year,
                        targetMediaType = preferredType,
                    )
                }
        }
        return firstHits
    }

    private suspend fun fetchTmdbDetails(
        targetKey: String,
        candidate: VideoScrapeCandidate,
        neededSeasons: List<Int>,
        config: VideoScrapeConfig,
        isManualMatch: Boolean,
    ): ScrapedVideoMetadata? {
        if (!config.hasTmdbKey) return null
        val lang = config.resolvedLanguageCode()
        val path = if (candidate.mediaType == VideoMediaType.TV) {
            "/tv/${candidate.providerId}"
        } else {
            "/movie/${candidate.providerId}"
        }
        val params = linkedMapOf(
            "language" to lang,
            "append_to_response" to "credits",
        )
        val detailJson = executeGet(buildTmdbRequest(config, buildTmdbUrl(config, path, params)))
            ?: return fallbackFromCandidate(targetKey, candidate, isManualMatch)
        val base = VideoScrapeJsonParsers.parseTmdbDetail(
            json = detailJson,
            targetKey = targetKey,
            mediaType = candidate.mediaType,
            imageBaseUrl = config.effectiveImageBaseUrl,
            isManualMatch = isManualMatch,
        ) ?: return fallbackFromCandidate(targetKey, candidate, isManualMatch)

        if (candidate.mediaType != VideoMediaType.TV) return base

        val seasonsToFetch = neededSeasons.distinct().take(MAX_SEASONS_PER_FETCH).ifEmpty { listOf(1) }
        val episodeMap = linkedMapOf<String, ScrapedEpisodeInfo>()
        coroutineScope {
            seasonsToFetch.map { seasonNum ->
                async {
                    val sUrl = buildTmdbUrl(
                        config,
                        "/tv/${candidate.providerId}/season/$seasonNum",
                        mapOf("language" to lang),
                    )
                    val sJson = executeGet(buildTmdbRequest(config, sUrl)) ?: return@async emptyList()
                    VideoScrapeJsonParsers.parseTmdbSeasonEpisodes(sJson, config.effectiveImageBaseUrl)
                }
            }.awaitAll().flatten().forEach { ep ->
                episodeMap[ep.key] = ep
            }
        }
        return base.copy(episodes = episodeMap)
    }

    private fun buildTmdbUrl(config: VideoScrapeConfig, endpointPath: String, params: Map<String, String>): String {
        val base = config.effectiveApiBaseUrl.trimEnd('/')
        val cleanPath = if (endpointPath.startsWith('/')) endpointPath else "/$endpointPath"
        val allParams = LinkedHashMap(params)
        if (!config.isBearerToken && config.hasTmdbKey) {
            allParams["api_key"] = config.cleanTmdbKey
        }
        if (allParams.isEmpty()) return "$base$cleanPath"
        val qs = allParams.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return "$base$cleanPath?$qs"
    }

    private fun buildTmdbRequest(config: VideoScrapeConfig, url: String): Request {
        val b = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
        if (config.isBearerToken && config.hasTmdbKey) {
            b.header("Authorization", "Bearer ${config.cleanTmdbKey}")
        }
        return b.build()
    }

    // ─── Bangumi Provider (Zero-Key Anime & Drama) ───

    private suspend fun searchBangumi(
        query: String,
        year: Int?,
        mediaTypeFilter: VideoMediaType?,
        preferredType: VideoMediaType?,
        isAnimeHint: Boolean,
    ): List<VideoScrapeCandidate> {
        val escaped = org.json.JSONObject.quote(query)
        // type 2 = Anime, type 6 = Live-action TV/Movie
        val payload = """{"keyword":$escaped,"filter":{"type":[2,6]}}"""
        val postReq = Request.Builder()
            .url("https://api.bgm.tv/v0/search/subjects?limit=10")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val v0Body = executeGet(postReq)
        val v0Hits = v0Body?.let {
            VideoScrapeJsonParsers.parseBangumiSearchV0(it, query, year, preferredType, isAnimeHint)
        }.orEmpty()
        if (v0Hits.isNotEmpty()) return v0Hits

        // Fallback to legacy search endpoint
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        val legacyReq = Request.Builder()
            .url("https://api.bgm.tv/search/subject/$encoded?type=2&responseGroup=large&max_results=10")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .build()
        val legacy = VideoScrapeJsonParsers.parseBangumiSearchLegacy(
            requestBody(legacyReq, emptyOnNotFound = true), query, year, preferredType, isAnimeHint,
        )
        if (v0Body == null && legacy.isEmpty()) throw IOException("Bangumi search unavailable")
        return legacy
    }

    private suspend fun fetchBangumiDetails(
        targetKey: String,
        candidate: VideoScrapeCandidate,
        isManualMatch: Boolean,
    ): ScrapedVideoMetadata? = coroutineScope {
        val detailDef = async {
            val req = Request.Builder()
                .url("https://api.bgm.tv/v0/subjects/${candidate.providerId}")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .build()
            executeGet(req)?.let {
                VideoScrapeJsonParsers.parseBangumiSubjectDetail(it, targetKey, candidate.mediaType, isManualMatch)
            }
        }
        val epsDef = async {
            val req = Request.Builder()
                .url("https://api.bgm.tv/v0/episodes?subject_id=${candidate.providerId}&limit=100&offset=0")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .build()
            executeGet(req)?.let { VideoScrapeJsonParsers.parseBangumiEpisodes(it) }.orEmpty()
        }
        val base = detailDef.await() ?: fallbackFromCandidate(targetKey, candidate, isManualMatch)
        val epMap = linkedMapOf<String, ScrapedEpisodeInfo>()
        epsDef.await().forEach { ep -> epMap[ep.key] = ep }
        base.copy(episodes = epMap)
    }

    // ─── TVMaze Provider (Zero-Key Western TV) ───

    private suspend fun searchTvMaze(
        query: String,
        year: Int?,
        preferredType: VideoMediaType?,
    ): List<VideoScrapeCandidate> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://api.tvmaze.com/search/shows?q=$encoded")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .build()
        return requestBody(req).let {
            VideoScrapeJsonParsers.parseTvMazeSearch(it, query, year, preferredType)
        }
    }

    private suspend fun fetchTvMazeDetails(
        targetKey: String,
        candidate: VideoScrapeCandidate,
        isManualMatch: Boolean,
    ): ScrapedVideoMetadata? = coroutineScope {
        val showDef = async {
            val req = Request.Builder()
                .url("https://api.tvmaze.com/shows/${candidate.providerId}")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .build()
            executeGet(req)?.let {
                VideoScrapeJsonParsers.parseTvMazeShowDetail(it, targetKey, isManualMatch)
            }
        }
        val epsDef = async {
            val req = Request.Builder()
                .url("https://api.tvmaze.com/shows/${candidate.providerId}/episodes")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .build()
            executeGet(req)?.let { VideoScrapeJsonParsers.parseTvMazeEpisodes(it) }.orEmpty()
        }
        val base = showDef.await() ?: fallbackFromCandidate(targetKey, candidate, isManualMatch)
        val epMap = linkedMapOf<String, ScrapedEpisodeInfo>()
        epsDef.await().forEach { ep -> epMap[ep.key] = ep }
        val seasonsCount = epMap.values.map { it.season }.filter { it > 0 }.distinct().size.takeIf { it > 0 }
        base.copy(
            seasonCount = seasonsCount ?: base.seasonCount,
            episodes = epMap,
        )
    }

    private fun fallbackFromCandidate(
        targetKey: String,
        candidate: VideoScrapeCandidate,
        isManualMatch: Boolean,
    ): ScrapedVideoMetadata = ScrapedVideoMetadata(
        targetKey = targetKey,
        provider = candidate.provider,
        providerId = candidate.providerId,
        mediaType = candidate.mediaType,
        title = candidate.title,
        originalTitle = candidate.originalTitle,
        year = candidate.year,
        rating = candidate.rating,
        overview = candidate.overview,
        posterRef = candidate.posterRef,
        backdropRef = candidate.backdropRef,
        updatedAtMs = System.currentTimeMillis(),
        isManualMatch = isManualMatch,
    )

    // Detail endpoints are optional. Search failures must reach the caller.
    private suspend fun executeGet(request: Request): String? = try {
        requestBody(request)
    } catch (_: IOException) {
        null
    }

    private suspend fun requestBody(request: Request, emptyOnNotFound: Boolean = false): String = suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWith(Result.failure(e))
            }

            override fun onResponse(call: Call, response: Response) {
                continuation.resumeWith(runCatching {
                    response.use {
                        if (emptyOnNotFound && it.code == 404) return@runCatching """{"results":0,"list":[]}"""
                    if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                        it.body?.string()?.takeIf(String::isNotBlank) ?: throw IOException("Empty response")
                    }
                })
            }
        })
    }
}
